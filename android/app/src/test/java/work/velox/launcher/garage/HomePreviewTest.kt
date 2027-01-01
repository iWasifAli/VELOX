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
            val frames = (0..8).map { tier.yaw(it * 100L) }
            assertTrue(frames.first() < frames.last())
            assertTrue(frames.zipWithNext().all { (a,b) -> a < b })
            assertTrue(frames.last() - frames.first() <= .15)
            assertEquals(-.735, frames.last(), .0001)
            assertEquals(frames.last(), tier.yaw(2_000), .0001)
            assertTrue(frames[1] - frames[0] < frames[4] - frames[3])
            assertTrue(frames[8] - frames[7] < frames[4] - frames[3])
            assertEquals(if (tier == RenderTier.Compact) 67L else 42L, tier.intervalMs)
        }
    }

    @Test fun lateSurfacesJoinTheWelcomeClockAndSleepAtItsEnd() {
        val late = HomeMotion()
        val early = HomeMotion()
        assertTrue(early.advance(100L, null, 0f))
        for (motion in listOf(late, early)) {
            assertTrue(motion.advance(1_158L, null, .63f))
            assertEquals(.63f.startupTurns, motion.turns, 0f)
            assertTrue(motion.turns in .5f..1f)
            assertTrue(motion.lampPower > 0f)
            assertEquals(.63f.headlightPower, motion.lampPower, 0f)
            assertEquals(-.735, RenderTier.Compact.yaw(motion.elapsedMs), .0001)
            assertFalse(motion.advance(1_160L, null, 1f))
            assertEquals(0f, motion.turns, 0f)
            assertEquals(0f, motion.lampPower, 0f)
            assertEquals(0.0, motion.metres, 0.0)
        }
        assertFalse(HomeMotion().advance(20_000L, null, 1f))
    }

    @Test fun frozenOpeningClockClearsTheLampsAndStopsSchedulingFrames() {
        val motion = HomeMotion()
        assertTrue(motion.advance(5_000L, null, .76f))
        assertTrue(motion.lampPower > 0f)
        assertFalse(motion.advance(6_680L, null, .76f))
        assertEquals(0f, motion.lampPower, 0f)
        assertEquals(0f, motion.turns, 0f)
        assertFalse(motion.advance(7_000L, null, .80f))
        assertTrue(motion.advance(7_100L, 8f, .80f))
    }

    @Test fun travelPreemptsOrnamentalSpinAndRollsFromRealDistance() {
        val motion = HomeMotion()
        assertTrue(motion.advance(100L, 0f, .63f))
        assertTrue(motion.advance(150L, 12f, .63f))
        assertEquals(0f, motion.turns, 0f)
        assertEquals(0f, motion.lampPower, 0f)
        assertEquals(0.0, motion.metres, 0.0)
        assertTrue(motion.advance(250L, 12f))
        assertEquals(1.2, motion.metres, .00001)
        for (radius in listOf(.284f, .424f)) {
            val pose = WheelPose(-1.5f, radius, radius)
            val quarter = pose.transform(0.0, .25f).copyOf()
            assertArrayEquals(quarter, pose.transform(radius * Math.PI / 2), .00001f)
            assertArrayEquals(pose.transform(1.2).copyOf(), pose.transform(1.2, 1f), .00001f)
        }
    }

    @Test fun rollingDistanceUsesMetresPerSecondAndElapsedTimeInsteadOfCountingFrames() {
        for (interval in listOf(20L, 40L, 100L)) {
            val motion = HomeMotion()
            for (ms in 0L..1_000L step interval) assertTrue(motion.advance(ms, 12f))
            assertEquals(12.0, motion.metres, .00001)
            assertTrue(motion.advance(1_100L, 16f))
            assertEquals(13.4, motion.metres, .00001)
        }
    }

    @Test fun invalidStaleAndStoppedMotionSleepAfterSettlingAndNeverCatchUp() {
        for (stopped in listOf(null, 0f, 0.1f, 0.2f, -1f, Float.NaN, 126f, Float.POSITIVE_INFINITY)) {
            val motion = HomeMotion()
            assertTrue(motion.advance(140L, stopped))
            assertFalse(motion.advance(940L, stopped))
            assertTrue(motion.advance(1_140L, 10f))
            assertTrue(motion.advance(1_240L, 10f))
            assertFalse(motion.advance(1_340L, stopped))
            assertTrue(motion.advance(50_000L, 20f))
            assertTrue(motion.advance(53_000L, 20f))
            assertEquals(1.0, motion.metres, .00001)
            assertTrue(motion.advance(53_100L, 20f))
            assertEquals(3.0, motion.metres, .00001)
        }
    }

    @Test fun wheelRollsForwardAroundItsOwnHubAndDoesNotTranslateTheAxle() {
        val x = -1.27f
        val y = .32f
        val wheel = WheelPose(x, y, .32f)
        val matrix = wheel.transform(0.0)
        assertSame(matrix, wheel.transform(Math.PI * .32 / 2))
        fun px(u: Float, v: Float) = matrix[0] * u + matrix[4] * v + matrix[12]
        fun py(u: Float, v: Float) = matrix[1] * u + matrix[5] * v + matrix[13]
        assertEquals(x, px(x, y), .00001f)
        assertEquals(y, py(x, y), .00001f)
        assertEquals(x - .32f, px(x, y + .32f), .00001f)
        assertEquals(y, py(x, y + .32f), .00001f)
        assertEquals(1f, matrix[10], 0f)
        assertEquals(0f, matrix[14], 0f)
        wheel.transform(Math.PI * .32 * 2)
        assertEquals(x, px(x, y + .32f), .00001f)
        assertEquals(y + .32f, py(x, y + .32f), .00001f)
    }

    @Test fun severeResourcePressureNeverStartsNativeRendering() {
        assertTrue(permitRendering(false, false, 0, true))
        assertFalse(permitRendering(true, false, 0, true))
        assertFalse(permitRendering(false, true, 0, true))
        assertFalse(permitRendering(false, false, 2, true))
        assertFalse(permitRendering(false, false, 0, false))
    }
}
