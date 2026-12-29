package work.velox.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.scenes.DriveScene
import work.velox.launcher.sync.Category
import work.velox.launcher.sync.PortableSettings

class AppearanceTest {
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
                check(onSecondaryContainer, secondaryContainer)
            }
        }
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
