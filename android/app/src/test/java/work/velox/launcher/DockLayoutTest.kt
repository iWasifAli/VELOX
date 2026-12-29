package work.velox.launcher

import org.junit.Assert.*
import org.junit.Test

class DockLayoutTest {
    @Test fun everySupportedWidthPreservesEightReachableActionsAndDriverOrder() {
        for (width in 202..1840) for (height in listOf(200, 250, 320, 480, 760)) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                val size = dockLayout(width, height, scale)
                assertTrue(size.rows in 1..2)
                assertTrue(size.keyHeight >= 48)
                assertTrue(size.keyWidth >= 48)
                assertTrue(size.height <= height - 88)
                if (size.labels) assertTrue(size.keyWidth >= 64 * scale)
                val order = Dock.entries.reversed()
                val left = Layout(order = order)
                assertEquals(order, left.displayedDock(size.rows))
                assertEquals(order.chunked(size.columns).map { it.reversed() },
                    left.copy(rightDriver = true).displayedDock(size.rows).chunked(size.columns))
            }
        }
    }

    @Test fun shallowPortraitAndWideScreensReserveControlsBeforeOptionalRows() {
        assertEquals(1, dockLayout(464, 232, 1f).rows)
        assertEquals(2, dockLayout(344, 632, 1f).rows)
        assertEquals(4, dockLayout(188, 640, 1f).rows)
        assertFalse(dockLayout(464, 232, 1f).labels)
        assertTrue(dockLayout(784, 472, 1f).labels)
        assertFalse(dockLayout(784, 472, 2f).labels)
        assertFalse(fitFavorites(784, 278))
        assertTrue(fitFavorites(784, 318))
        assertFalse(fitFavorites(344, 182))
        assertTrue(fitFavorites(344, 440))
    }

    @Test fun sharedAndVoicePromptsCannotConsumeTheLastManeuverRow() {
        for (width in 202..1024) for (height in 200..350) {
            val dock = dockLayout(width, height, 1.2f)
            assertTrue(height - dock.height >= 96)
        }
        assertFalse(canFitRouteReview(344, 2, true, 1f))
        assertFalse(canFitRouteReview(420, 1, false, 1.5f))
        assertTrue(canFitRouteReview(640, 2, true, 1f))
    }

    @Test fun replacingOneUnavailableFavoriteDoesNotReorderOtherSlots() {
        val layout = Layout(theme = Theme.Sport, rightDriver = true, pins = listOf("a", "b", "c"),
            miles = true, navigator = "d", order = Dock.entries.reversed(), reducedMotion = true)
        assertEquals(listOf("a", "d", "c"), layout.replacePin("b", "d").pins)
        assertEquals(layout, layout.replacePin("b", "a"))
        assertEquals(layout, layout.replacePin("gone", "d"))
        assertEquals(layout, layout.replacePin("b", ""))
        assertEquals(layout.copy(order = Dock.entries, pins = emptyList()), layout.restoreDock())
    }

    @Test fun shortcutsAlwaysNeedTheSameActiveDriverAndExplicitLatestSelection() {
        fun enabled(editable: Boolean = true, unlocked: Boolean = true, current: Boolean = true,
            page: Page = Page.Apps, listening: Boolean = false) =
            mayLaunchApp(page, editable, unlocked, current, listening)
        assertTrue(enabled())
        assertFalse(enabled(false))
        assertFalse(enabled(unlocked = false))
        assertFalse(enabled(current = false))
        assertFalse(enabled(page = Page.Drive))
        assertFalse(enabled(page = Page.Location))
        assertFalse(enabled(listening = true))
    }
}
