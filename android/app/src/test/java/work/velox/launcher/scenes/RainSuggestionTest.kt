package work.velox.launcher.scenes

import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.Theme
import work.velox.launcher.sync.PortableSettings

class RainSuggestionTest {
    private val scene = DriveScene("Rain drive", theme = Theme.Elegant, suggestHour = 20, suggestRain = true)
    private val scenes = listOf(scene, scene.copy(name = "Second", id = "second"))

    @Test fun rainIsAPanelLocalChoiceAndAbsentFromBackups() {
        val book = SceneBook().save(scene)
        assertEquals(scene, SceneBook.decode(book.encode()).custom.single())
        assertFalse(PortableSettings.scenes(book).single().value!!.has("suggestRain"))
        val old = org.json.JSONObject(book.encode())
        old.getJSONArray("scenes").getJSONObject(0).remove("suggestRain")
        assertFalse(SceneBook.decode(old.toString()).custom.single().suggestRain)
        assertTrue(book.remove(scene.id).custom.isEmpty())
    }

    @Test fun repeatReportsAndUnknownGapsCannotReplayAnUnansweredOffer() {
        val cues = SceneSuggestions()
        assertNull(cues.rain(null, scenes))
        assertNull(cues.rain(true, listOf(scene.copy(suggestRain = false))))
        assertNull(cues.rain(true, listOf(scene.copy(theme = null, startTrip = true))))
        assertEquals(scene, cues.rain(true, scenes))
        assertNull(cues.rain(true, scenes))
        assertNull(cues.rain(null, scenes))
        assertNull(cues.rain(true, scenes.reversed()))
        assertNull(cues.rain(false, scenes))
        assertEquals(scene, cues.rain(true, scenes))
    }

    @Test fun dismissalBeforeDepartureSpansTripAndBothTriggerTypes() {
        val cues = SceneSuggestions()
        assertEquals(scene, cues.rain(true, scenes))
        cues.dismiss(scene.id)
        cues.trip(null)
        cues.trip("drive")
        cues.rain(false, scenes)
        assertNull(cues.rain(true, listOf(scene)))
        assertNull(cues.offer(20, listOf(scene)))
        cues.trip(null)
        assertEquals(scene, cues.rain(true, scenes))
        val anotherDriver = SceneSuggestions()
        assertEquals(scene, anotherDriver.rain(true, scenes))
    }

    @Test fun hourDismissalAlsoSilencesRainForThisTripOnly() {
        val cues = SceneSuggestions()
        cues.trip("driver-trip")
        cues.dismiss(requireNotNull(cues.offer(20, scenes)).id)
        assertNull(cues.rain(true, listOf(scene)))
        cues.trip("another-trip")
        assertEquals(scene, cues.rain(true, scenes))
    }
}
