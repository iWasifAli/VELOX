package work.velox.launcher.scenes

import java.io.IOException
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import work.velox.launcher.*
import work.velox.launcher.audio.TuningState

data class SceneState(
    val book: SceneBook? = null,
    val pending: Boolean = false,
    val message: String = "",
    val canUndo: Boolean = false,
    val suggestion: DriveScene? = null,
    val editVersion: Int = 0
) {
    internal fun pinnedSound(tuning: TuningState) = if (tuning.loaded)
        tuning.presets.find { it.id == book?.presetPin } else null

    // Replacing the player or losing its output changes the tuning revision.
    internal fun currentSoundPin(id: String, revision: Int, tuning: TuningState) =
        !pending && tuning.attached && !tuning.saving && !tuning.previewing &&
            tuning.revision == revision && pinnedSound(tuning)?.id == id
}

internal fun SceneBook.pinSound(expected: String?, next: String?, tuning: TuningState): SceneBook {
    if (presetPin != expected || !tuning.loaded || tuning.saving || tuning.previewing) return this
    if (next != null && tuning.presets.none { it.id == next }) return this
    return copy(presetPin = next)
}

private data class Undo(
    val layout: LayoutChange,
    val audio: TuningState? = null,
    val soundRevision: Int? = null
)

class SceneControls internal constructor(
    private val cockpit: Cockpit, private val preferences: Preferences, private val scope: CoroutineScope
) {
    private val live = MutableStateFlow(SceneState())
    val state = live.asStateFlow()
    private var current: SceneState
        get() = live.value
        set(value) { live.value = value }
    private val suggestions = SceneSuggestions()
    private var undo: Undo? = null
    private var activation = 0

    init {
        scope.launch {
            try {
                current = current.copy(book = preferences.scenes.first())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                current = current.copy(message = "Saved scenes unavailable. Previous settings kept.")
            }
        }
    }

    internal fun tick() {
        val scenes = current.book ?: return
        suggestions.trip(cockpit.trips.screen.value.active?.id)
        val eligible = cockpit.trips.running && !current.pending && cockpit.suggestionAllowed(Page.Scenes)
        if (!eligible) {
            if (current.suggestion != null) current = current.copy(suggestion = null)
            return
        }
        val hour = LocalTime.now().hour
        val existing = current.suggestion
        if (existing != null && existing.suggestHour == hour && existing in scenes.custom) return
        val next = suggestions.offer(hour, scenes.custom)
        if (next != existing) current = current.copy(suggestion = next)
    }

    internal fun acceptHour(scene: DriveScene) {
        if (current.suggestion == scene && scene.suggestHour == LocalTime.now().hour &&
            cockpit.trips.running && cockpit.suggestionAllowed(Page.Scenes) &&
            scene in current.book?.custom.orEmpty()) activate(scene.id)
    }

    internal fun rainOffer(raining: Boolean?): DriveScene? {
        if (current.pending || !cockpit.suggestionAllowed(Page.Route)) return null
        return suggestions.rain(raining, current.book?.custom.orEmpty())
    }

    internal fun dismissRain(scene: DriveScene) { suggestions.dismiss(scene.id) }

    internal fun acceptRain(scene: DriveScene, stillCurrent: () -> Boolean) {
        if (!scene.suggestRain || !scene.briefActions || scene !in current.book?.custom.orEmpty()) return
        activate(scene.id) { stillCurrent() && cockpit.suggestionAllowed(Page.Route) }
    }

    fun dismiss() {
        current.suggestion?.let { suggestions.dismiss(it.id) }
        current = current.copy(suggestion = null)
    }

    internal fun cancelRequests() { activation++ }

    internal fun manual(change: LayoutChange) {
        undo?.let { undo = it.copy(layout = it.layout.excluding(change)) }
    }

    internal suspend fun restore(change: (SceneBook) -> SceneBook) {
        require(cockpit.backupsAllowed() && !current.pending && current.book != null)
        current = current.copy(pending = true)
        try {
            val saved = preferences.editScenes(change)
            undo = null
            current = SceneState(book = saved, editVersion = current.editVersion + 1)
        } finally { current = current.copy(pending = false) }
    }

    fun edit(change: (SceneBook) -> SceneBook) {
        if (cockpit.sceneEditorAllowed()) save(change)
    }

    internal fun pinSound(origin: Page, expected: String?, next: String?) {
        if (!cockpit.soundPinEditorAllowed(origin)) return
        val tuning = cockpit.tuning.state.value
        val book = current.book ?: return
        if (book.pinSound(expected, next, tuning) == book) return
        save({
            if (cockpit.soundPinEditorAllowed(origin)) it.pinSound(expected, next, cockpit.tuning.state.value)
            else it
        }, origin, next)
    }

    private fun save(change: (SceneBook) -> SceneBook, origin: Page? = null, pin: String? = null) {
        if (current.pending || current.book == null) return
        current = current.copy(pending = true)
        scope.launch {
            try {
                val saved = preferences.editScenes(change)
                val message = when {
                    origin == null -> "Scenes saved on this panel."
                    saved.presetPin != pin -> "Sound pin unchanged. Check your presets."
                    saved.presetPin == null -> "Sound pin removed."
                    else -> "Sound pinned on Home."
                }
                current = current.copy(book = saved, message = message, editVersion = current.editVersion + 1)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                current = current.copy(message = "Use a unique scene name and choose at least one action.")
            } catch (_: Exception) {
                current = current.copy(message = "Could not save scenes. Check panel storage.")
            } finally { current = current.copy(pending = false) }
            if (origin == Page.Sound && cockpit.soundPinEditorAllowed(origin)) cockpit.notify(current.message)
        }
    }

    internal fun hear(phrase: String): Boolean {
        if (!cockpit.canUseScene()) return false
        val book = current.book
        val presets = cockpit.tuning.state.value.presets
        when (val action = spoken(phrase, book?.all.orEmpty(), presets)) {
            is Spoken.Scene -> activate(action.id)
            is Spoken.Preset -> cockpit.notify(cockpit.recallPreset(action.id))
            Spoken.Undo -> undo()
            Spoken.Clarify -> cockpit.notify("Which one? Use a unique scene or preset name.")
            null -> return false
        }
        return true
    }

    private fun applyChange(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                undo = null
                current = current.copy(message = "Scene interrupted. Check the current settings.", canUndo = false)
            } finally {
                current = current.copy(pending = false)
            }
        }
    }

    fun activate(id: String) = activate(id, cockpit::canUseScene)

    private fun activate(id: String, allowed: () -> Boolean) {
        if (current.pending || !allowed()) return
        val scene = current.book?.all?.find { it.id == id } ?: return cockpit.notify("Scene unavailable")
        val parked = cockpit.sceneEditorAllowed()
        val shortcut = cockpit.screen.value.applications.any { it.component == scene.shortcut }
        val key = ++activation
        current = current.copy(pending = true, suggestion = null)
        applyChange {
            if (key != activation || !allowed()) return@applyChange
            val changed = mutableListOf<String>()
            val skipped = mutableListOf<String>()
            val requested = mutableListOf<String>()
            val layout = try {
                val saved = preferences.save { if (cockpit.unlocked()) scene.layout(it, shortcut) else it }
                if (scene.theme != null) changed += "theme"
                if (scene.light != null) changed += "light"
                if (scene.brightness != null) requested += "brightness"
                if (scene.shortcut != null) {
                    if (shortcut && scene.shortcut in saved.after.pins) changed += "shortcut"
                    else skipped += "shortcut"
                }
                saved
            } catch (_: IOException) {
                skipped += "layout"
                null
            }
            val sound = cockpit.tuning.state.value
            var appliedRevision: Int? = null
            scene.preset?.let { preset ->
                if (activation == key && allowed()) cockpit.recallPreset(preset)
                val applied = cockpit.tuning.state.value
                if (applied.activeId == preset && applied.revision != sound.revision) {
                    changed += "sound"
                    appliedRevision = applied.revision
                    if (applied.skippedBands > 0) skipped += "${applied.skippedBands} bands"
                } else skipped += "sound"
            }
            if (scene.startTrip) {
                when {
                    cockpit.trips.running -> skipped += "trip already active"
                    activation == key && parked && cockpit.sceneTripAllowed() -> {
                        cockpit.trips.start()
                        if (cockpit.trips.running) changed += "trip" else skipped += "trip unavailable"
                    }
                    else -> skipped += "trip (open Scenes while parked)"
                }
            }
            scene.playlist?.let { playlist ->
                val music = cockpit.music.screen.value
                val list = music.book.lists.find { it.id == playlist }
                val first = list?.songs?.firstNotNullOfOrNull { music.book.tracks[it]?.takeIf { track -> track.available } }
                when {
                    list == null || first == null || music.connecting || music.scanning -> skipped += "playlist unavailable"
                    activation != key || !parked || !cockpit.sceneEditorAllowed() -> skipped += "playlist (open Scenes while parked)"
                    else -> {
                        cockpit.music.play(first, list.songs) { key == activation && cockpit.sceneEditorAllowed() }
                        requested += "playlist"
                    }
                }
            }
            val snapshot = cockpit.screen.value.layout
            undo = if (layout != null && layout.before != layout.after || appliedRevision != null)
                Undo(layout ?: LayoutChange(snapshot, snapshot), sound.takeIf { appliedRevision != null }, appliedRevision)
            else null
            val feedback = buildList {
                if (changed.isNotEmpty()) add("Applied " + changed.joinToString())
                if (requested.isNotEmpty()) add("Requested " + requested.joinToString())
                if (skipped.isNotEmpty()) add("Skipped " + skipped.joinToString())
            }.joinToString(" · ")
            current = current.copy(message = feedback, canUndo = undo != null)
            if (allowed()) cockpit.notify(feedback)
        }
    }

    fun undo() {
        if (!cockpit.canUseScene() || current.pending) return
        val change = undo ?: return cockpit.notify("No scene to undo")
        activation++
        current = current.copy(pending = true)
        applyChange {
            if (!cockpit.canUseScene()) return@applyChange
            val layout = try {
                preferences.save { if (cockpit.unlocked()) change.layout.restore(it) else it }
            } catch (_: IOException) {
                current = current.copy(message = "Could not undo. Check panel storage.")
                cockpit.notify("Could not undo. Check storage")
                return@applyChange
            }
            val audio = change.audio
            val restoredSound = audio != null && change.soundRevision != null &&
                cockpit.canUseScene() && cockpit.music.screen.value.local &&
                cockpit.tuning.restore(audio, change.soundRevision)
            undo = null
            val restored = layout.before != layout.after || restoredSound
            val feedback = when {
                !restored -> "No unchanged settings to restore."
                audio != null && !restoredSound -> "Restored layout. Skipped sound."
                else -> "Restored unchanged scene settings."
            }
            current = current.copy(message = feedback, canUndo = false)
            if (cockpit.canUseScene()) cockpit.notify(feedback)
        }
    }
}
