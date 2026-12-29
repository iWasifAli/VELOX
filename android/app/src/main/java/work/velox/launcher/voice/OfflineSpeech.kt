package work.velox.launcher.voice

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import android.content.pm.PackageManager
import android.media.*
import android.net.Uri
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import org.vosk.LibVosk
import org.vosk.Model
import org.vosk.Recognizer

private const val RATE = 16_000
private const val MIB = 1_048_576
// Protect the panel-wide, read-only model across profile changes. Never queue microphone requests.
private val engine = Mutex()
internal fun speechPack(context: android.content.Context) = File(context.noBackupFilesDir, "vosk-us-a5e58ec")

internal class OfflineSpeech(private val app: Application, private val scope: CoroutineScope) {
    private val folder = speechPack(app)
    var installed by mutableStateOf(folder.isDirectory)
        private set
    var preparing by mutableStateOf(false)
        private set
    var importing by mutableStateOf(false)
        private set
    var pending by mutableStateOf<Uri?>(null)
    var status by mutableStateOf<String?>(null)
    private var setup: Job? = null
    private var listening: Job? = null
    private var microphone: AudioRecord? = null
    private var focus: AudioFocusRequest? = null
    private val audio = app.getSystemService(AudioManager::class.java)

    fun cancelSetup() { setup?.cancel() }

    fun update(remove: Boolean, allowed: () -> Boolean) {
        val uri = pending
        if (!allowed() || importing || (!remove && uri?.scheme != "content")) return
        pending = null
        status = null
        importing = true
        setup = scope.launch {
            val stage = File(app.noBackupFilesDir, "speech-staging")
            if (!engine.tryLock()) {
                status = "Speech busy. Try again when idle."
                importing = false
                return@launch
            }
            try {
                withContext(Dispatchers.IO) { if (stage.exists()) check(stage.deleteRecursively()) }
                if (!allowed()) return@launch
                if (remove) {
                    if (folder.exists()) check(folder.renameTo(stage))
                    installed = false
                } else {
                    withContext(Dispatchers.IO) {
                        check(!folder.exists() && app.noBackupFilesDir.usableSpace > 85L * MIB)
                        val job = currentCoroutineContext().job
                        requireNotNull(app.contentResolver.openInputStream(requireNotNull(uri))).use {
                            EnglishModel.extract(it, stage, job::ensureActive)
                        }
                    }
                    if (!allowed()) return@launch
                    check(stage.renameTo(folder))
                    installed = true
                }
                status = if (installed) "Verified English model installed." else "English model removed."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "No change. Check the original ZIP and free space."
            } finally {
                try {
                    withContext(NonCancellable + Dispatchers.IO) { stage.deleteRecursively() }
                } finally {
                    engine.unlock()
                    importing = false
                }
            }
        }
    }

    // Main thread. Stop synchronously on focus, foreground, permission or driver loss.
    fun stop() {
        listening?.cancel()
        listening = null
        preparing = false
        releaseInput()
    }

    private fun releaseInput() {
        microphone?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        microphone = null
        focus?.let { runCatching { audio?.abandonAudioFocusRequest(it) } }
        focus = null
    }

    private fun enoughMemory(): Boolean {
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        return speechHeadroom(info.availMem / MIB, info.threshold / MIB, info.lowMemory)
    }

    private fun startMic(allowed: () -> Boolean, interrupted: () -> Unit): AudioRecord {
        check(allowed())
        lateinit var request: AudioFocusRequest
        request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { if (it < 0 && focus === request) interrupted() }
            .build()
        check(audio?.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        focus = request
        check(allowed() && app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        val input = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(RATE).build()
        microphone = input
        input.startRecording()
        check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        preparing = false
        return input
    }

    private suspend fun recognize(allowed: () -> Boolean, interrupted: () -> Unit): String? {
        val job = currentCoroutineContext().job
        check(enoughMemory() && EnglishModel.valid(folder, job::ensureActive))
        LibVosk.vosk_set_log_level(-1)
        Model(folder.absolutePath).use { model ->
            job.ensureActive()
            Recognizer(model, RATE.toFloat()).use { recognizer ->
                recognizer.setWords(true)
                val samples = ShortArray(1_280)
                try {
                    val input = withContext(Dispatchers.Main.immediate) { startMic(allowed, interrupted) }
                    var remaining = RATE * 7
                    while (remaining > 0) {
                        job.ensureActive()
                        val n = input.read(samples, 0, minOf(remaining, samples.size))
                        check(n > 0)
                        remaining -= n
                        job.ensureActive()
                        if (recognizer.acceptWaveForm(samples, n)) return offlineCommand(recognizer.result)
                    }
                    return null // No finalized utterance. Never act on a partial phrase.
                } finally { samples.fill(0) }
            }
        }
    }

    fun listen(allowed: () -> Boolean, interrupted: () -> Unit, result: (String?) -> Unit) {
        preparing = true
        listening = scope.launch(start = CoroutineStart.LAZY) {
            if (!engine.tryLock()) return@launch result(null)
            try {
                val phrase = try {
                    withContext(Dispatchers.IO) { recognize(allowed, interrupted) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: LinkageError) { null } catch (_: Exception) { null }
                releaseInput()
                if (allowed()) result(phrase) else interrupted()
            } finally {
                if (listening === coroutineContext.job) stop()
                engine.unlock()
            }
        }
        listening?.start()
    }
}
