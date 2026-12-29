package work.velox.launcher.garage

import org.junit.Assert.*
import org.junit.Test

class HomePreviewTest {
    private fun allowed(
        visible: Boolean = true, unlocked: Boolean = true, busy: Boolean = false,
        listening: Boolean = false, guidance: Boolean = false, reduced: Boolean = false
    ) = homePreview(visible, unlocked, busy, listening, guidance, reduced)

    @Test fun visibleUnlockedHomeAllowsPreviewWithoutLocation() {
        assertTrue(allowed())
    }

    @Test fun guidanceCallsVoiceLifecycleAndUserPreferencePreemptThePreview() {
        assertFalse(allowed(visible = false))
        assertFalse(allowed(unlocked = false))
        assertFalse(allowed(guidance = true))
        assertFalse(allowed(busy = true))
        assertFalse(allowed(listening = true))
        assertFalse(allowed(reduced = true))
    }

    @Test fun twoGigabytePanelsKeepTheSameModelWithBoundedFrameCost() {
        assertEquals(RenderTier.Compact, renderTier(false, 2048))
        assertEquals(RenderTier.Compact, renderTier(true, 4096))
        assertEquals(RenderTier.Full, renderTier(false, 4096))
        assertEquals(640, RenderTier.Compact.longEdge)
        assertEquals(1280, RenderTier.Full.longEdge)
        for (tier in RenderTier.entries) {
            val frames = (0..tier.steps).map(tier::yaw)
            assertTrue(frames.first() < frames.last())
            assertTrue(frames.zipWithNext().all { (a,b) -> a < b })
            assertTrue(frames.last() - frames.first() <= .15)
            assertEquals(-.735, frames.last(), .0001)
            assertEquals(frames.last(), tier.yaw(500), .0001)
            assertTrue(tier.steps * tier.intervalMs <= 1000L)
        }
    }

    @Test fun severeResourcePressureNeverStartsNativeRendering() {
        assertTrue(permitRendering(false, false, 0, true))
        assertFalse(permitRendering(true, false, 0, true))
        assertFalse(permitRendering(false, true, 0, true))
        assertFalse(permitRendering(false, false, 2, true))
        assertFalse(permitRendering(false, false, 0, false))
    }
}
