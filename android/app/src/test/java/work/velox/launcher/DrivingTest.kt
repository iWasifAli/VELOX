package work.velox.launcher

import org.junit.Assert.*
import org.junit.Test

class DrivingTest {
    private val window = MotionWindow()
    private fun fix(second: Int) = Fix(second * 1000L, 0f, 5f, .15f, 0f)
    private fun record(second: Int) = window.accept(fix(second), second * 1000L)

    @Test fun stationaryRequiresIndependentSamplesAndDuration() {
        for (i in 0..14) assertFalse(record(i).stationary)
        assertTrue(record(15).stationary)
        assertTrue(window.current(17_000).stationary)
        assertEquals(Motion(), window.current(17_001))
        assertFalse(record(18).stationary)
    }

    @Test fun staleFrozenAndFutureReadingsAreUnknown() {
        assertNull(window.accept(fix(0), 2_001L).speedMps)
        assertNull(window.accept(fix(10), 9_999L).speedMps)
        assertEquals("0", record(11).displaySpeed(false))
        assertEquals("—", record(11).displaySpeed(false))
        assertFalse(window.observing)
    }

    @Test fun movementOrConflictingLocationResetsStationaryIndicator() {
        for (i in 0..15) record(i)
        val moving = window.accept(fix(16).copy(speedMps = 10f), 16_000L)
        assertFalse(moving.stationary)
        assertEquals(36f, moving.speed(false))
        assertNull(Motion().speed(true))
        assertEquals("36", moving.displaySpeed(false))
        assertEquals("22", moving.displaySpeed(true))
        for (i in 17..32) record(i)
        assertFalse(window.accept(fix(33).copy(distanceFromFirstMeters = 10f), 33_000).stationary)
    }

    @Test fun invalidSignalAndSparseSamplesCannotShowStationary() {
        assertEquals(Motion(), window.accept(fix(0).copy(speedMps = Float.NaN), 0L))
        assertEquals(Motion(), window.accept(fix(1).copy(accuracyMeters = 80f), 1_000L))
        for (i in 2..18 step 2) assertFalse(record(i).stationary)
        assertFalse(window.accept(fix(19).copy(speedAccuracyMps = 1f), 19_000L).stationary)
    }

    @Test fun dockSurvivesThemeAndDriverSideChanges() {
        val custom = Layout().move(Dock.Voice, 1)
        assertEquals(Dock.Home, custom.order.first())
        assertEquals(custom.order.size, custom.order.distinct().size)
        val encoded = custom.order.joinToString(",") { it.name }
        assertEquals(custom.order, Layout.parseDock(encoded))
        assertEquals(custom.order, custom.copy(theme = Theme.Sport).displayedDock())
        assertEquals(custom.order.reversed(), custom.copy(rightDriver = true).displayedDock())
        assertEquals(custom.order.first(), custom.copy(rightDriver = true).displayedDock(2)[3])
        assertEquals(custom, custom.move(Dock.Home, -1))
    }

    @Test fun invalidLayoutsRestoreAllEssentials() {
        assertEquals(Dock.entries, Layout.parseDock(null))
        assertEquals(Dock.entries, Layout.parseDock("Home,Maps"))
        assertEquals(Dock.entries, Layout.parseDock("Voice,Home,Maps,Mute,Louder,Mute,Play,Next"))
    }

    @Test fun pinsPreserveOrderAndRespectCapacity() {
        val pinned = Layout().pin("a", true).pin("b", true).pin("c", true)
        assertEquals(pinned, pinned.pin("extra", true))
        assertEquals(pinned, pinned.pin("a", true))
        assertEquals(pinned, pinned.pin("unavailable", false))
        assertEquals(listOf("a", "c"), pinned.pin("b", false).pins)
    }

    @Test fun localVoiceMatchesOnlyExplicitWhitelistedPhrases() {
        assertEquals(LocalCommand.Mute, localCommand(" Mute! "))
        assertEquals(LocalCommand.Unmute, localCommand("UNMUTE"))
        assertEquals(LocalCommand.Next, localCommand("Next track"))
        assertNull(localCommand("do not mute"))
        assertNull(localCommand("call mum"))
        assertNull(localCommand("open settings"))
        assertNull(localCommand("next track and mute"))
    }

    @Test fun firstDriverLoadTransfersOnlyOnePublicDestinationAndPauseCanCancelIt() {
        val publicPages = setOf(Page.Apps, Page.Settings, Page.Garage, Page.Appearance)
        for (page in Page.entries) {
            val first = InitialPage(page)
            assertEquals(page.takeIf { it in publicPages }, first.take())
            assertNull(first.take())
            val interrupted = InitialPage(page)
            interrupted.cancel()
            assertNull(interrupted.take())
        }
        assertNull(InitialPage(null).take())
    }

    @Test fun onlyCallAudioForcesToolsBackToDrivingControls() {
        for (page in Page.entries) {
            assertEquals(page != Page.Drive, page.mustReturnToDrive(audioBusy = true))
            assertFalse(page.mustReturnToDrive(audioBusy = false))
        }
        assertTrue(Page.Location.showDock)
        assertTrue(Page.Drive.showDock)
    }

    @Test fun onlyTheExpectedEditableAndUnlockedScreenCanOpenOrStartAJournal() {
        for (page in listOf(Page.Scenes, Page.Trips, Page.Backups)) {
            assertTrue(page.journalAccess(page, true, false))
            assertFalse(page.journalAccess(page, true, true))
            assertFalse(page.journalAccess(page, true, null))
            assertFalse(page.journalAccess(page, false, false))
            assertFalse(Page.Drive.journalAccess(page, true, false))
        }
        assertFalse(Page.Scenes.journalAccess(Page.Trips, true, false))
        assertFalse(Page.Trips.journalAccess(Page.Scenes, true, false))
        assertFalse(Page.Settings.journalAccess(Page.Settings, true, false))
    }

    @Test fun externalNavigationRequiresTheSelectedInstalledNavigationComponent() {
        val maps = AppLink("maps/Start", "Maps", false, false, navigator = true)
        val preferred = Screen(Layout(navigator = maps.component), applications = listOf(maps))
        assertEquals(maps, preferred.preferredMaps)
        assertNull(preferred.copy(applications = listOf(maps.copy(navigator = false))).preferredMaps)
        assertNull(preferred.copy(applications = listOf(maps.copy(home = true))).preferredMaps)
        assertNull(preferred.copy(applications = listOf(maps.copy(component = "other/Start"))).preferredMaps)
        assertNull(preferred.copy(applications = emptyList()).preferredMaps)
        assertNull(preferred.copy(layout = Layout()).preferredMaps)
    }

    @Test fun factoryShortcutNeedsExactlyOneSystemHomeWithoutGps() {
        val factory = AppLink("factory/Home", "Factory", home = true, system = true)
        val other = factory.copy(component = "third/Home", system = false)
        val regular = factory.copy(component = "factory/Apps", home = false)
        assertNull(Screen(applications = listOf(other, regular)).systemHome)
        assertEquals(factory, Screen(applications = listOf(factory, other, regular)).systemHome)
        assertNull(Screen(applications = listOf(factory, other.copy(system = true))).systemHome)
    }
}
