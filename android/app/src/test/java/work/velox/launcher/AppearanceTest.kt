package work.velox.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.garage.*
import work.velox.launcher.scenes.DriveScene
import work.velox.launcher.sync.Category
import work.velox.launcher.sync.PortableSettings

class AppearanceTest {
    @Test fun anAppearanceOptOutRoundTripsAndOnlyStopsTheOpening() {
        val original = Layout(miles = true, pins = listOf("local/player"))
        val legacy = PortableSettings.appearance(original).value!!
        assertFalse(legacy.has("skipStartupAnimation"))
        val disabled = PortableSettings.appearance(original).value!!.put("skipStartupAnimation", true)
        fun restore(current: Layout, value: org.json.JSONObject?) =
            PortableSettings.restoreLayout(Category.Appearance, current, value)
        val saved = restore(original, disabled)
        assertTrue(Screen(layout = saved).interruptsOpening(guidance = false, assistant = false))
        assertFalse(saved.reducedMotion)
        assertTrue(PortableSettings.appearance(saved).value!!.getBoolean("skipStartupAnimation"))
        assertFalse(PortableSettings.unchanged(Category.Appearance, original, saved))
        assertTrue(PortableSettings.unchanged(Category.Controls, original, saved))
        assertEquals(original, restore(saved, legacy))
        assertEquals(original.copy(light = LightMode.System), restore(saved, null))
        for (invalid in listOf(false, "true", 1, org.json.JSONObject.NULL)) {
            assertThrows(IllegalArgumentException::class.java) {
                restore(original, disabled.put("skipStartupAnimation", invalid))
            }
        }
    }

    @Test fun lockedDashboardNeverRendersTheSavedCarOrPlate() {
        val car = Choice(
            Series("Toyota", "Corolla", "X", "local", 2011, 2011, emptyList(), emptyList(), "sedan"),
            2011, plate = NumberPlate("ABC 123", PlateRegion.Punjab)
        )
        val dashboard = Screen(garage = Garage().save(car), unlocked = true)
        assertEquals(car, dashboard.displayCar)
        assertNull(dashboard.copy(unlocked = false).displayCar)
    }

    @Test fun textAndControlPairsMeetContrastAcrossAllTwelvePalettes() {
        fun check(a: Color, b: Color) {
            val x = a.luminance() + .05f
            val y = b.luminance() + .05f
            assertTrue("$a over $b", maxOf(x, y) / minOf(x, y) >= 4.5f)
        }
        for (theme in Theme.entries) for (night in listOf(true, false)) {
            with(theme.colors(night)) {
                check(onSurface, surface)
                check(onSurfaceVariant, surface)
                check(onBackground, background)
                check(primary, background)
                check(primary, surface)
                check(onPrimary, primary)
                check(secondary, background)
                check(onSecondary, secondary)
                check(onSecondaryContainer, secondaryContainer)
                check(onSurfaceVariant, surfaceContainerHighest)
                check(onSurface, surfaceContainerLowest)
                check(onSurface, surfaceContainerHighest)
            }
        }
    }

    @Test fun scalePositionsUseTheSelectedUnitAndNeverInventAMissingReading() {
        assertNull(DialScale.Metric.position(Motion()))
        assertEquals(0f, DialScale.Metric.position(Motion(0f))!!, 0f)
        // Halfway around the dial is 120 km/h or 60 mph, respectively.
        assertEquals(.5f, DialScale.Metric.position(Motion(33.33333f))!!, .0001f)
        assertEquals(.5f, DialScale.Imperial.position(Motion(26.8224f))!!, .0001f)
        // A value beyond the printed scale has a digital readout only.
        assertNull(DialScale.Imperial.position(Motion(70f)))
        assertEquals("157", Motion(70f).displaySpeed(true))
    }

    @Test fun applyingOnlyTouchesTheDesignOnTheLatestLayout() {
        val current = Layout(
            rightDriver = true, miles = true, navigator = "maps/Main",
            pins = listOf("music/Main"), order = Dock.entries.reversed()
        )
        for (theme in Theme.entries) for (light in LightMode.entries) {
            val draft = Layout().appearance.copy(theme = theme, light = light, brightness = 70, reducedMotion = true)
            val next = draft.applyTo(current)
            assertEquals(draft, next.appearance)
            assertEquals(current, current.appearance.applyTo(next))
            for (rows in 1..2) assertEquals(current.displayedDock(rows), next.displayedDock(rows))
        }
    }

    @Test fun resetIsStagedAndRetainsMotionAccessibility() {
        val current = Layout(Theme.Sport, LightMode.Night, brightness = 50, reducedMotion = true)
        val reset = current.appearance.reset()
        assertEquals(Theme.Sport, current.theme)
        assertEquals(Layout(reducedMotion = true), reset.applyTo(current))
    }

    @Test fun scenesAndRemoteChangesPreserveLocalMotionChoice() {
        val layout = Layout(reducedMotion = true)
        val updated = DriveScene("Drive", theme = Theme.Clean).layout(layout, true)
        assertTrue(updated.reducedMotion)
        val remote = PortableSettings.appearance(layout).value!!
        assertFalse(remote.has("reducedMotion"))
        for (value in listOf(remote, null)) {
            assertTrue(PortableSettings.restoreLayout(Category.Appearance, updated, value).reducedMotion)
        }
    }
}
