package work.velox.launcher.navigation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.Closeable
import work.velox.launcher.R

private fun Prompt.clip() = when (this) {
    Prompt.Quiet -> 0
    Prompt.Left -> R.raw.guide_left
    Prompt.Right -> R.raw.guide_right
    Prompt.KeepLeft -> R.raw.guide_keepleft
    Prompt.KeepRight -> R.raw.guide_keepright
    Prompt.ExitLeft -> R.raw.guide_exitleft
    Prompt.ExitRight -> R.raw.guide_exitright
    Prompt.Roundabout -> R.raw.guide_roundabout
    Prompt.UTurn -> R.raw.guide_uturn
    Prompt.Continue -> R.raw.guide_continue
    Prompt.StopAhead -> R.raw.guide_stopahead
    Prompt.Destination -> R.raw.guide_destination
    Prompt.Arrived -> R.raw.guide_arrived
    Prompt.Maneuver -> R.raw.guide_maneuver
}

private fun Voice.installed() = locale.language == "en" && !isNetworkConnectionRequired &&
    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty()

/**
 * Main thread only. Stop on pause, mute, loss of location, external navigation,
 * microphone use or a call. Nothing is queued to resume after an interruption.
 * The renderer and progress cursor remain independent of audio availability.
 */
class GuidanceSpeaker(context: Context) : Closeable {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var pool: SoundPool? = null
    private val clips = mutableMapOf<Prompt, Int>()
    private var stream = 0
    private var tts: TextToSpeech? = null
    private var offline: Voice? = null
    private var focus: AudioFocusRequest? = null
    internal val speaking get() = focus != null
    private var closed = false
    internal val reviewPulse = work.velox.launcher.voice.VoicePulse()
    private var fuelDone: ((Boolean) -> Unit)? = null
    private var serial = 0L
    private val timeout = Runnable { stop() }

    init {
        try {
            val player = SoundPool.Builder().setAudioAttributes(attributes).setMaxStreams(1).build()
            pool = player
            for (prompt in Prompt.entries) {
                if (prompt != Prompt.Quiet) clips[prompt] = player.load(app, prompt.clip(), 1)
            }
        } catch (_: RuntimeException) { /* Speech and visual guidance still work. */ }
        try {
            tts = TextToSpeech(app) { result ->
                if (result == TextToSpeech.SUCCESS) main.post { selectVoice() }
            }
        } catch (_: RuntimeException) { /* Use the bundled prompts. */ }
    }

    private fun selectVoice() {
        val engine = tts ?: return
        try {
            val selected = engine.voices.orEmpty().filter { it.installed() }
                .minByOrNull { it.latency } ?: return
            if (engine.setAudioAttributes(attributes) != TextToSpeech.SUCCESS ||
                engine.setVoice(selected) != TextToSpeech.SUCCESS) return
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = pulse(id)
                override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) = pulse(id)
                private fun pulse(id: String?) {
                    main.post {
                        if (id == serial.toString() && fuelDone != null && !closed) reviewPulse.sample(.85f)
                    }
                }
                override fun onDone(id: String?) = finish(id)
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(id: String?) = finish(id, failed = true)
            })
            offline = selected
        } catch (_: RuntimeException) { offline = null }
    }

    private fun finish(id: String?, failed: Boolean = false) {
        main.post {
            if (id == serial.toString() && !closed) {
                if (failed) offline = null
                val completed = fuelDone
                fuelDone = null
                stop()
                completed?.invoke(!failed)
            }
        }
    }

    private fun speak(phrase: String, id: Long): Boolean {
        val engine = tts ?: return false
        val chosen = offline ?: return false
        return try {
            val voice = engine.voice
            voice != null && voice.name == chosen.name && voice.installed() &&
                engine.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, id.toString()) == TextToSpeech.SUCCESS
        } catch (_: RuntimeException) { false }
    }

    /** Call on every update, including ticks with a null prompt when speech becomes unsafe. */
    fun update(prompt: Prompt?, allowed: Boolean) {
        if (closed) return
        if (!allowed || prompt == Prompt.Quiet) return stop()
        play(prompt, prompt?.phrase)
    }

    // Never interrupt a maneuver or substitute a stock turn clip. Only the
    // completed, locally spoken review may unlock the matching confirmation.
    internal fun review(pick: FuelPick, volume: String?, done: (Boolean) -> Unit) {
        if (closed || focus != null || offline == null) return done(false)
        play(null, if (volume != null) "$volume. ${pick.speech}" else pick.speech)
        if (focus == null) done(false) else fuelDone = done
    }

    internal fun stopReview() {
        if (fuelDone != null) stop()
    }

    private fun play(prompt: Prompt?, phrase: String?) {
        if (phrase == null && focus == null) return
        val manager = audio ?: return
        try {
            if (manager.mode != AudioManager.MODE_NORMAL) return stop()
            if (phrase == null) return
            stop()
            val id = ++serial
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener({ event ->
                    if (event < 0 && id == serial) stop()
                }, main).build()
            if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            focus = request
            if (!speak(phrase, id)) {
                if (prompt == null) return stop()
                val clip = clips[prompt] ?: return stop()
                stream = pool?.play(clip, 1f, 1f, 1, 0, 1f) ?: 0
                if (stream == 0) return stop()
            }
            main.postDelayed(timeout, if (prompt == null) 9_000 else if (stream != 0) 2_500 else 4_500)
        } catch (_: RuntimeException) { stop() }
    }

    fun stop() {
        val request = focus ?: return
        focus = null
        serial++
        main.removeCallbacks(timeout)
        try {
            if (stream != 0) pool?.stop(stream) else tts?.stop()
        } catch (_: RuntimeException) { /* A disappearing engine cannot be resumed. */ }
        stream = 0
        try { audio?.abandonAudioFocusRequest(request) } catch (_: RuntimeException) { }
        val interrupted = fuelDone
        fuelDone = null
        interrupted?.invoke(false)
    }

    override fun close() {
        if (closed) return
        closed = true
        stop()
        try { tts?.shutdown() } catch (_: RuntimeException) { }
        tts = null
        try { pool?.release() } catch (_: RuntimeException) { }
        pool = null
    }
}
