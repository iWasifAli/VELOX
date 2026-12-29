package work.velox.launcher.garage

import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.Motion

class HomePreviewTest {
    private fun allowed(
        confirmed: Boolean = true, visible: Boolean = true, unlocked: Boolean = true,
        motion: Motion = Motion(0f, true), busy: Boolean = false, listening: Boolean = false,
        guidance: Boolean = false, reduced: Boolean = false
    ) = parkedPreview(confirmed, visible, unlocked, motion, busy, listening, guidance, reduced)

    @Test fun aStationaryReadingAloneNeverStartsHomeMotion() {
        assertTrue(allowed())
        assertFalse(allowed(confirmed = false))
        assertFalse(allowed(motion = Motion()))
        assertFalse(allowed(motion = Motion(.1f)))
        assertFalse(allowed(motion = Motion(null, true)))
        assertFalse(allowed(motion = Motion(.21f, true)))
        assertFalse(allowed(motion = Motion(Float.NaN, true)))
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
