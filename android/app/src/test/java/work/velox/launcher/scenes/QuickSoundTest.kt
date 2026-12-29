package work.velox.launcher.scenes

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import work.velox.launcher.sync.PortableSettings
import org.junit.Test
import work.velox.launcher.*
import work.velox.launcher.audio.SoundPreset
import work.velox.launcher.audio.TuningState

class QuickSoundTest {
    @get:Rule val files = TemporaryFolder()
    private val dawn = SoundPreset("Dawn", mapOf(60_000 to -30))
    private val night = SoundPreset("Night", mapOf(60_000 to -70))
    private val tuning = TuningState(listOf(dawn, night), loaded = true, attached = true, revision = 4)
    private val scene = DriveScene.examples.first().id
    private val state = SceneState(SceneBook(scenePin = scene, presetPin = dawn.id))

    @Test fun soundPinSurvivesRenameAndNeverPicksASameNameReplacement() {
        val renamed = dawn.copy(name = "Morning")
        assertEquals(renamed, state.pinnedSound(tuning.copy(presets = listOf(renamed))))
        assertNull(state.pinnedSound(tuning.copy(presets = listOf(night.copy(name = dawn.name)))))
        assertNull(state.pinnedSound(TuningState()))
        assertNull(SceneState().pinnedSound(tuning))
    }

    @Test fun switchingAndClearingKeepTheSceneAndRejectStaleOrInvalidSelections() {
        val initial = state.book!!
        val switched = initial.pinSound(dawn.id, night.id, tuning)
        assertEquals(SceneBook(scenePin = scene, presetPin = night.id), SceneBook.decode(switched.encode()))
        assertEquals(switched, switched.pinSound(dawn.id, null, tuning))
        assertEquals(switched, switched.pinSound(night.id, "missing", tuning))
        assertEquals(switched, switched.pinSound(night.id, dawn.id, tuning.copy(saving = true)))
        assertEquals(switched, switched.pinSound(night.id, null, TuningState()))
        assertEquals(SceneBook(scenePin = scene), switched.pinSound(night.id, null, tuning.copy(presets = emptyList())))
    }

    @Test fun privatePinLeavesDockAndPortableScenesUntouched() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { files.root.resolve("$name.preferences_pb") }
        try {
            val local = store("driver")
            val prefs = Preferences(local)
            val layout = Layout(rightDriver = true, order = Dock.entries.reversed(), pins = listOf("maps"))
            prefs.save { layout }
            prefs.editScenes { it.save(DriveScene("Morning", theme = Theme.Simple, preset = dawn.id))
                .pinSound(null, dawn.id, tuning) }
            val reopened = Preferences(local).scenes.first()
            assertEquals(dawn.id, reopened.presetPin)
            assertEquals(layout, prefs.layouts.first())
            assertNull(Preferences(store("other")).scenes.first().presetPin)
            val exported = PortableSettings.scenes(reopened).single().value.toString()
            assertFalse(exported.contains(dawn.id))
            prefs.editScenes { it.pinSound(dawn.id, null, tuning) }
            assertNull(Preferences(local).scenes.first().presetPin)
        } finally { job.cancelAndJoin() }
    }

    @Test fun aTapCannotCrossAChangedSessionOrPin() {
        fun valid(s: SceneState = state, t: TuningState = tuning) =
            s.currentSoundPin(dawn.id, tuning.revision, t)
        assertTrue(valid())
        assertFalse(valid(t = tuning.copy(revision = 5)))
        assertFalse(valid(t = tuning.copy(previewing = true)))
        assertFalse(valid(t = tuning.copy(attached = false)))
        assertFalse(valid(t = tuning.copy(saving = true)))
        assertFalse(valid(t = tuning.copy(presets = listOf(night))))
        assertFalse(valid(state.copy(pending = true)))
        assertFalse(valid(SceneState(SceneBook(presetPin = night.id))))
        assertFalse(valid(SceneState(), TuningState()))
    }

    @Test fun driveRowKeepsRoomForInstrumentsAndThreeTouchTargets() {
        assertFalse(fitDriveActions(201, 340, 1f))
        assertFalse(fitDriveActions(520, 184, 1f))
        assertFalse(fitDriveActions(340, 190, 1f))
        assertFalse(fitDriveActions(620, 204, 2f))
        assertTrue(fitDriveActions(620, 204, 1f))
        assertTrue(fitDriveActions(340, 216, 1f))
        assertTrue(fitDriveActions(620, 312, 2f))
        for (width in 202..900) {
            if (fitDriveActions(width, 300, 1f)) assertTrue((width - 72 - 12) / 2 >= 48)
        }
    }
}
