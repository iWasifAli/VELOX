package work.velox.launcher.greeting

import android.app.KeyguardManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.Closeable
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Voice.describe() = LocalVoice(
    name, locale.language, quality, latency,
    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty(),
    isNetworkConnectionRequired
)

private fun attributes(content: Int) = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(content)
    .apply {
        if (Build.VERSION.SDK_INT >= 29) setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
    }.build()

private fun configureSpeech(engine: TextToSpeech, speech: AudioAttributes): String? {
    val voices = engine.voices.orEmpty()
    val chosen = bestVoice(voices.map { it.describe() }) ?: return null
    val voice = voices.singleOrNull { it.name == chosen } ?: return null
    // A measured pace and a small pitch lift. Timbre belongs to the installed offline voice.
    if (engine.setAudioAttributes(speech) != TextToSpeech.SUCCESS ||
        engine.setVoice(voice) != TextToSpeech.SUCCESS ||
        engine.setSpeechRate(.94f) != TextToSpeech.SUCCESS ||
        engine.setPitch(1.02f) != TextToSpeech.SUCCESS) return null
    return chosen
}

private fun prepareBed(): AudioTrack {
    val pcm = greetingBed()
    val track = AudioTrack.Builder()
        .setAudioAttributes(attributes(AudioAttributes.CONTENT_TYPE_MUSIC))
        .setAudioFormat(AudioFormat.Builder().setSampleRate(BED_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(pcm.size * Short.SIZE_BYTES).build()
    try {
        check(track.write(pcm, 0, pcm.size) == pcm.size && track.state == AudioTrack.STATE_INITIALIZED)
        return track
    } catch (failure: RuntimeException) {
        runCatching { track.release() }
        throw failure
    }
}

// Main-thread owner. Each attempt gets its own engine, buffer and focus request. Neither a
// late callback nor regained audio focus can restart an interrupted greeting.
internal class GreetingPlayer(context: Context) : Closeable {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var current by mutableStateOf<Attempt?>(null)
    private var closed = false
    val active: Boolean get() = current != null

    fun start(
        choice: GreetingChoice,
        allowed: () -> Boolean,
        lastLine: Int? = null,
        onSpoken: (Int) -> Unit = {},
        finished: (GreetingResult) -> Unit = {}
    ) {
        if (closed || !choice.enabled || choice.normalized() == null) return finished(GreetingResult.Interrupted)
        if (active) return finished(GreetingResult.Busy)
        if (Build.VERSION.SDK_INT < 29 || audio == null) return finished(GreetingResult.Unavailable)
        val attempt = Attempt(choice, allowed, selectGreeting(lastLine), onSpoken, finished)
        current = attempt
        attempt.prepare()
    }

    fun stop() { current?.finish(GreetingResult.Interrupted) }

    override fun close() {
        closed = true
        stop()
    }

    private inner class Attempt(
        private val choice: GreetingChoice,
        private val allowed: () -> Boolean,
        private val line: Int,
        private val onSpoken: (Int) -> Unit,
        private val finished: (GreetingResult) -> Unit
    ) {
        private val window = GreetingWindow(SystemClock.elapsedRealtime())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var engine: TextToSpeech? = null
        private var bed: AudioTrack? = null
        private var focus: AudioFocusRequest? = null
        private var issued = false

        private fun checkNow(): Boolean {
            if (current !== this) return false
            val manager = audio ?: return false
            val eligible = runCatching {
                !closed && allowed() && keyguard?.isDeviceLocked == false && !keyguard.isKeyguardLocked &&
                    manager.mode == AudioManager.MODE_NORMAL
            }.getOrDefault(false)
            val result = window.end(SystemClock.elapsedRealtime(), eligible)
            if (result != null) {
                finish(result)
                return false
            }
            val quiet = runCatching {
                // isMusicActive may include this very greeting once speech is issued.
                manager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0 &&
                    !manager.isStreamMute(AudioManager.STREAM_MUSIC) &&
                    (issued || !manager.isMusicActive) &&
                    manager.activePlaybackConfigurations.all {
                        issued && it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANT
                    }
            }.getOrDefault(false)
            if (!quiet) finish(GreetingResult.Busy)
            return quiet && current === this
        }

        fun prepare() {
            if (!checkNow()) return
            scope.launch {
                while (checkNow()) delay(100)
            }
            scope.launch {
                var pending: AudioTrack? = null
                try {
                    val ready = CompletableDeferred<Int>()
                    val tts = TextToSpeech(app) { ready.complete(it) }
                    engine = tts
                    if (ready.await() != TextToSpeech.SUCCESS) return@launch finish(GreetingResult.NoVoice)
                    if (!checkNow()) return@launch
                    val speech = attributes(AudioAttributes.CONTENT_TYPE_SPEECH)
                    val selected = withContext(Dispatchers.IO) { configureSpeech(tts, speech) }
                        ?: return@launch finish(GreetingResult.NoVoice)
                    if (!checkNow()) return@launch
                    // Keep a handle across dispatcher cancellation until ownership transfers.
                    withContext(Dispatchers.IO) { pending = prepareBed() }
                    bed = pending
                    pending = null
                    if (!checkNow()) return@launch
                    val voice = tts.voice?.describe()
                    if (voice == null || voice.id != selected || voice.network || !voice.installed ||
                        voice.language != "en" || tts.setOnUtteranceProgressListener(listener) != TextToSpeech.SUCCESS)
                        return@launch finish(GreetingResult.NoVoice)

                    val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(speech).setWillPauseWhenDucked(true)
                        .setOnAudioFocusChangeListener({ change ->
                            if (change < 0) finish(GreetingResult.Interrupted)
                        }, main).build()
                    if (!checkNow()) return@launch
                    if (audio?.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                        return@launch finish(GreetingResult.Busy)
                    focus = request
                    if (!checkNow()) return@launch
                    val words = choice.phrase(LocalTime.now().hour, line) ?: return@launch finish(GreetingResult.Interrupted)
                    val options = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, .78f) }
                    if (!window.queue(SystemClock.elapsedRealtime())) return@launch finish(GreetingResult.TimedOut)
                    issued = true
                    if (tts.speak(words, TextToSpeech.QUEUE_FLUSH, options, "welcome") != TextToSpeech.SUCCESS)
                        finish(GreetingResult.Unavailable)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    finish(GreetingResult.Unavailable)
                } finally {
                    runCatching { pending?.release() }
                }
            }
        }

        private val listener = object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                main.post {
                    if (id != "welcome" || !checkNow() || !window.started(SystemClock.elapsedRealtime())) return@post
                    try {
                        onSpoken(line)
                        if (checkNow()) bed?.play()
                    } catch (_: RuntimeException) { finish(GreetingResult.Unavailable) }
                }
            }

            override fun onDone(id: String?) {
                main.post {
                    if (id != "welcome" || current !== this@Attempt) return@post
                    window.speechDone = true
                    checkNow()
                }
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String?) {
                main.post { if (id == "welcome") finish(GreetingResult.Unavailable) }
            }

            override fun onStop(id: String?, interrupted: Boolean) {
                main.post { if (id == "welcome") finish(GreetingResult.Interrupted) }
            }
        }

        fun finish(result: GreetingResult) {
            if (current !== this) return
            current = null
            scope.cancel()
            runCatching { bed?.stop() }
            runCatching { bed?.release() }
            bed = null
            runCatching { engine?.stop() }
            runCatching { engine?.shutdown() }
            engine = null
            focus?.let { runCatching { audio?.abandonAudioFocusRequest(it) } }
            focus = null
            finished(result)
        }
    }
}
