package work.velox.launcher

import org.junit.Assert.*
import org.junit.Test

class OpeningLightTest {
    @Test fun theMeterReachesItsStopOnceAndReturnsEvenAtLowFrameRates() {
        for (step in listOf(1L, 16L, 33L, 67L, 123L)) {
            val samples = (0L..2_000L step step).map { openingFraction(it).meterSweep }
            assertEquals(0f, samples.first(), 0f)
            assertEquals(0f, samples.last(), 0f)
            assertTrue(samples.all { it in 0f..1f })
            val peak = samples.indexOf(1f)
            assertTrue(peak > 0)
            assertTrue(samples.take(peak + 1).zipWithNext().all { (a, b) -> a <= b })
            assertTrue(samples.drop(peak).zipWithNext().all { (a, b) -> a >= b })
        }
        assertEquals(.5f, openingFraction(370).meterSweep, .01f)
        assertEquals(1f, openingFraction(840).meterSweep, 0f)
        assertEquals(.5f, openingFraction(1_260).meterSweep, .01f)
        assertEquals(0f, openingFraction(1_680).meterSweep, 0f)
    }

    @Test fun elapsedTimeControlsTheWholeRevealEvenAcrossDroppedFrames() {
        assertEquals(0f, openingFraction(-1), 0f)
        assertEquals(.5f, openingFraction(840), 0f)
        assertEquals(1f, openingFraction(1_680), 0f)
        assertEquals(1f, openingFraction(20_000), 0f)
        for (step in listOf(16L, 33L, 67L, 123L)) {
            val frames = (0L..2_000L step step).map { openingFraction(it).phase(.44f, .79f) }
            assertEquals(0f, frames.first(), 0f)
            assertEquals(1f, frames.last(), 0f)
            assertTrue(frames.zipWithNext().all { (a, b) -> a <= b })
        }
    }

    @Test fun aLateEmblemNeverMakesTheVisibleCarBlinkOrDisappear() {
        for (edge in listOf(0f, 1f)) {
            assertEquals(1f, edge.vehicleLight, 0f)
            assertEquals(0f, edge.markLight, 0f)
        }
        val timeline = (0L..1_700L step 16L).map { openingFraction(it) }
        assertTrue(timeline.all { it.vehicleLight in .15f..1f && it.markLight in 0f..1f })
        assertTrue(timeline.zipWithNext().all { (a, b) -> kotlin.math.abs(a.vehicleLight - b.vehicleLight) < .08f })
        assertEquals(1f, openingFraction(480).markLight, 0f)
        assertTrue(openingFraction(480).vehicleLight < .2f)
    }

    @Test fun onlyTheIntroductionYieldsToTravelCallsVoiceAndNavigation() {
        val initial = Screen(unlocked = true, layoutLoaded = true, liveHome = true)
        fun stops(s: Screen) = s.interruptsOpening(guidance = false, assistant = false)
        assertFalse(stops(initial))
        assertFalse(stops(initial.copy(motion = Motion(.2f))))
        assertTrue(stops(initial.copy(motion = Motion(.21f))))
        assertTrue(stops(initial.copy(listening = true)))
        assertTrue(stops(initial.copy(audioBusy = true)))
        assertTrue(stops(initial.copy(catalogFailed = true)))
        assertTrue(stops(initial.copy(layout = Layout(reducedMotion = true))))
        assertTrue(initial.interruptsOpening(guidance = true, assistant = false))
        assertTrue(initial.interruptsOpening(guidance = false, assistant = true))
        for (page in Page.entries - Page.Drive) assertTrue(stops(initial.copy(page = page)))
    }
}
