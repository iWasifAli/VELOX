package work.velox.launcher.audio

import android.app.Application
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import work.velox.launcher.media.mediaKeys
import kotlinx.coroutines.withContext

data class TuningState(
    val presets: List<SoundPreset> = emptyList(),
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val attached: Boolean = false,
    val levels: Map<Int, Int> = emptyMap(),
    val range: IntRange = IntRange.EMPTY,
    val activeId: String? = null,
    val skippedBands: Int = 0,
    val previewing: Boolean = false,
    val message: String = "",
    val revision: Int = 0
)

// A confirmed setting follows local playback only for this driver.
class SoundTuning private constructor(app: Application, private val driver: String?) {
    companion object {
        @Volatile private var instance: SoundTuning? = null
        private val storage = Mutex()

        fun get(app: Application, owner: String?): SoundTuning {
            val driver = owner?.takeIf { mediaKeys(it) != null }
            instance?.let { if (it.driver == driver) return it }
            instance?.leave()
            return SoundTuning(app, driver).also { instance = it }
        }

        internal fun active(driver: String) = instance?.takeIf { it.driver == driver }

        private fun preferences(app: Application) = app.getSharedPreferences("local-sound", Application.MODE_PRIVATE)

        suspend fun erase(app: Application, owner: String): Boolean = withContext(Dispatchers.IO) {
            val key = mediaKeys(owner)?.presets ?: return@withContext false
            storage.withLock {
                if (active(owner) != null) return@withLock false
                try { preferences(app).edit().remove(key).commit() } catch (_: RuntimeException) { false }
            }
        }
    }

    private val key = mediaKeys(driver)?.presets
    private val audio = app.getSystemService(AudioManager::class.java)
    private val prefs by lazy { preferences(app) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val live = MutableStateFlow(TuningState())
    val state = live.asStateFlow()
    private var current: TuningState
        get() = live.value
        set(value) { live.value = value }
    private var owner: Any? = null
    private var sessionId: Int? = null
    private var effect: LocalBands? = null
    private var listening: ListeningSession? = null
    private var outputs: Set<Int>? = null

    private val changes = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = checkOutputs()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = checkOutputs()
    }

    init {
        if (key != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                storage.withLock {
                    try { decodePresets(prefs.getString(key, "[]") ?: "[]") } catch (_: Exception) { null }
                }
            }
            current = if (saved == null) current.copy(message = "Could not read saved presets.")
                else current.copy(presets = saved, loaded = true)
        }
    }

    fun leave() {
        if (instance !== this) return
        instance = null
        scope.cancel()
        owner = null
        sessionId = null
        detach("")
        current = TuningState()
    }

    private fun devices(): Set<Int>? = try {
        audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { it.id }?.toSet()
    } catch (_: RuntimeException) { null }

    private fun checkOutputs() {
        val next = devices()
        if (listening != null && next != outputs) {
            detach("Output changed. Check sound options again.")
        }
    }

    // Late callbacks from a previous player cannot disconnect a replacement player.
    internal fun bind(source: Any, session: Int?) {
        if (instance !== this || key == null) return
        val next = session?.takeIf { it > 0 }
        if (next == null && owner !== source) return
        if (sessionId == next && owner === source) return
        sessionId = next
        owner = if (next != null) source else null
        detach(if (next == null) "Local music session closed." else "")
    }

    private fun detach(message: String): Boolean {
        val session = listening
        listening = null
        effect = null
        if (outputs != null) {
            try { audio?.unregisterAudioDeviceCallback(changes) } catch (_: RuntimeException) { }
        }
        outputs = null
        val released = try {
            session?.release()
            true
        } catch (_: RuntimeException) { false }
        val status = if (released) message else "Equalizer control lost."
        current = current.copy(attached = sessionId != null, levels = emptyMap(), range = IntRange.EMPTY,
            activeId = null, skippedBands = 0, previewing = false, message = status, revision = current.revision + 1)
        return released
    }

    internal fun inspect() {
        val id = sessionId ?: return message("Play VELOX music to check equalizer support.")
        if (listening != null) {
            checkOutputs()
            return
        }
        val available = devices()
        if (available.isNullOrEmpty()) return message("No audio output detected.")
        try {
            outputs = available
            audio?.registerAudioDeviceCallback(changes, Handler(Looper.getMainLooper()))
            val handle = LocalEqualizer(id) { lost ->
                if (effect === lost) detach("Another app controls this equalizer.")
            }
            val session = try { ListeningSession(handle) } catch (e: RuntimeException) {
                handle.release()
                throw e
            }
            listening = session
            effect = handle
            current = current.copy(levels = session.baseline, range = session.range, message = "")
        } catch (_: RuntimeException) {
            detach("Local equalizer unavailable or in use. Try the panel sound settings.")
        }
    }

    private fun message(text: String) { current = current.copy(message = text) }

    internal fun recall(id: String): String {
        if (current.previewing) return "Finish the current sound preview first."
        val preset = current.presets.find { it.id == id } ?: return "Sound preset unavailable."
        return apply(preset.levels, preset)
    }

    internal fun preview(levels: Map<Int, Int>) { apply(levels, null) }

    private fun apply(levels: Map<Int, Int>, preset: SoundPreset?): String {
        inspect()
        val session = listening ?: return current.message
        try {
            val result = session.apply(levels, preview = preset == null)
            if (result.matched == 0) message("No compatible bands. Sound unchanged.")
            else {
                val action = if (preset == null) "Preview" else "Applied"
                val skipped = if (result.skipped == 0) "" else "${result.skipped} bands skipped · "
                val name = preset?.let { " · ${it.name}" }.orEmpty()
                current = current.copy(
                    levels = session.baseline, skippedBands = result.skipped,
                    revision = if (preset == null) current.revision else current.revision + 1,
                    activeId = preset?.id ?: current.activeId, previewing = session.previewing,
                    message = "${skipped}$action · VELOX music only$name"
                )
            }
        } catch (_: RuntimeException) {
            detach("Could not verify equalizer settings. Local effect released.")
        }
        return current.message
    }

    internal fun cancelPreview() {
        if (!current.previewing) return
        try {
            listening?.cancel()
            current = current.copy(previewing = false, message = "Preview stopped.")
        } catch (_: RuntimeException) {
            detach("Equalizer unavailable. Check the panel sound settings.")
        }
    }

    internal fun restore(before: TuningState, expectedRevision: Int): Boolean {
        if (current.revision != expectedRevision || current.previewing || !current.attached) return false
        if (before.activeId == null) return detach("Local equalizer off.")
        val saved = current.presets.find { it.id == before.activeId } ?: return false
        apply(before.levels, saved)
        return current.revision != expectedRevision && current.activeId == saved.id && current.skippedBands == 0
    }

    internal fun reset() {
        detach("Local equalizer off.")
    }

    internal fun save(preset: SoundPreset) {
        val next = try { current.presets.replace(preset) } catch (_: IllegalArgumentException) {
            return message("Choose a unique preset name and at least one available band.")
        }
        persist(next)
    }

    internal fun delete(id: String) { persist(current.presets.filterNot { it.id == id }) }

    private fun persist(next: List<SoundPreset>) {
        if (key == null || instance !== this || !current.loaded || current.saving) return
        cancelPreview()
        current = current.copy(saving = true)
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                storage.withLock {
                    if (instance !== this@SoundTuning) return@withLock false
                    try { prefs.edit().putString(key, next.encode()).commit() } catch (_: RuntimeException) { false }
                }
            }
            if (stored) {
                val previous = current.presets.find { it.id == current.activeId }
                val replacement = next.find { it.id == current.activeId }
                if (previous?.levels != replacement?.levels) detach("")
                current = current.copy(presets = next, saving = false, revision = current.revision + 1,
                    message = "Presets saved on this panel.")
            } else current = current.copy(saving = false, message = "Could not save. Check panel storage.")
        }
    }
}
