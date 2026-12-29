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
import org.junit.Test
import org.junit.rules.TemporaryFolder
import work.velox.launcher.*
import work.velox.launcher.audio.SoundPreset

class SceneTest {
    @get:Rule val temp = TemporaryFolder()
    private val night = DriveScene.examples.first()
    private val scene = DriveScene("Star drive", theme = Theme.Simple, light = LightMode.Night,
        brightness = 50, preset = "sound", playlist = "songs", shortcut = "maps", startTrip = true, suggestHour = 20)

    @Test fun persistedSceneAndPinsRemainIndependentOfLayoutAndRemoval() = runBlocking {
        val job = SupervisorJob()
        val storage = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            temp.root.resolve("scenes.preferences_pb")
        }
        val prefs = Preferences(storage)
        try {
            prefs.editScenes { it.save(scene).copy(scenePin = scene.id, presetPin = "sound") }
            val change = prefs.save { scene.layout(it, true) }
            val reopened = Preferences(storage)
            assertEquals(scene, reopened.scenes.first().custom.single())
            assertEquals(scene.id, reopened.scenes.first().scenePin)
            assertEquals(50, reopened.layouts.first().brightness)
            reopened.save { it.copy(brightness = 85) }
            reopened.save(change::restore)
            assertEquals(Layout(brightness = 85), reopened.layouts.first())
            reopened.editScenes { it.remove(scene.id) }
            assertEquals(SceneBook(presetPin = "sound"), reopened.scenes.first())
        } finally { job.cancelAndJoin() }
    }

    @Test fun builtInsAreReadOnlyAndNamesMustBeDistinct() {
        val book = SceneBook().save(scene)
        assertEquals(scene, SceneBook.decode(book.encode()).custom.single())
        for (bad in listOf(night, DriveScene("Empty"), scene.copy(name = "  NIGHT   DRIVE  "),
            scene.copy(brightness = 0), scene.copy(suggestHour = 24), scene.copy(name = " "))) {
            assertThrows(IllegalArgumentException::class.java) { book.save(bad) }
        }
        assertEquals(1, book.save(scene.copy(name = "Evening")).custom.size)
        assertEquals(night, book.all.first())
    }

    @Test fun reversibleActionsLeaveEssentialControlsAndIndependentManualEditsAlone() {
        val before = Layout(rightDriver = true, miles = true, order = Dock.entries.reversed())
        val after = scene.layout(before, true)
        assertEquals(before.order, after.order)
        assertTrue(after.rightDriver && after.miles)
        assertEquals(listOf("maps"), after.pins)
        val adjusted = after.copy(brightness = 85, pins = listOf("maps", "music"), miles = false)
        val undo = LayoutChange(before, after)
        assertEquals(before.copy(brightness = 85, pins = adjusted.pins, miles = false), undo.restore(adjusted))
    }

    @Test fun manualEditThatReturnsToTheSameValueStillTakesPrecedence() {
        val after = scene.layout(Layout(), true)
        val changed = after.copy(theme = Theme.Sport)
        val undo = LayoutChange(Layout(), after).excluding(LayoutChange(after, changed))
            .excluding(LayoutChange(changed, after))
        assertEquals(Layout(theme = scene.theme!!), undo.restore(after))
    }

    @Test fun missingOrFullFavoriteDoesNotRemoveOtherPins() {
        val full = Layout(pins = listOf("a", "b", "c"))
        assertEquals(full.pins, scene.layout(full, true).pins)
        assertTrue(scene.layout(Layout(), false).pins.isEmpty())
        assertEquals(Theme.Simple, scene.layout(Layout(), false).theme)
    }

    @Test fun onlyExactUnambiguousNamesCanActivate() {
        val presets = listOf(SoundPreset("Bass boost", mapOf(1000 to 5)))
        val entries = listOf(scene)
        fun command(text: String) = spoken(text, entries, presets)
        assertEquals(Spoken.Scene(scene.id), command(" apply  SCENE star drive! "))
        assertEquals(Spoken.Preset(presets.first().id), command("Preset bass boost"))
        assertEquals(Spoken.Undo, command("Undo scene"))
        for (phrase in listOf("Don't apply scene Star drive", "scene star", "scene Star drive and play",
            "cancel preset bass boost", "preset bass", "do not undo scene", "Star drive", "preset Star drive")) {
            assertNull(command(phrase))
        }
        assertNull(spoken("scene not now", listOf(scene.copy(name = "Not now")), emptyList()))
        assertEquals(Spoken.Clarify, spoken("scene star drive", entries + scene.copy(id = "other"), presets))
        assertEquals(Spoken.Clarify, spoken("preset bass boost", entries,
            presets + SoundPreset("Bass  boost", emptyMap())))
    }

    @Test fun offersNeedExplicitOptInAndDismissalSurvivesClockChanges() {
        val hours = SceneSuggestions()
        assertNull(hours.offer(20, listOf(night)))
        val choices = listOf(scene, scene.copy(id = "second"))
        assertNull(hours.offer(19, choices))
        assertEquals(scene, hours.offer(20, choices))
        assertNull(hours.offer(20, choices))
        hours.dismiss(scene.id)
        assertNull(hours.offer(20, choices))
        assertNull(hours.offer(22, choices))
        assertNull(hours.offer(20, listOf(scene)))
        hours.endTrip()
        assertEquals(scene, hours.offer(20, choices))
    }

    @Test fun losingMotionEvidenceOrReceivingACallClosesTheEditor() {
        assertTrue(Page.Scenes.mustReturnToDrive(stationary = false, audioBusy = false))
        assertTrue(Page.Scenes.mustReturnToDrive(stationary = true, audioBusy = true))
        assertFalse(Page.Scenes.mustReturnToDrive(stationary = true, audioBusy = false))
    }
}
