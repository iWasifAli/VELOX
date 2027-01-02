package work.velox.launcher

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.garage.headlightPower
import work.velox.launcher.garage.startupTurns

class OpeningLightTest {
    @Test(timeout = 5_000) fun aLateBadgeCannotHoldTheSweepOrReplaceTheFallback() = runBlocking {
        val ready = CompletableDeferred("Honda")
        assertEquals("Honda", ready.openingArtwork(1_450L))
        for (age in listOf(0L, 1_380L, 1_433L, 1_500L)) {
            val pending = CompletableDeferred<String>()
            assertNull(pending.openingArtwork(age))
            assertTrue(pending.isCancelled)
            assertFalse(pending.complete("Late artwork"))
        }
    }

    @Test(timeout = 10_000) fun theFallbackDoesNotJoinABlockedImageDecoder() = runBlocking {
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val image = async(Dispatchers.IO) {
            reading.countDown()
            check(release.await(8, TimeUnit.SECONDS))
            "Honda"
        }
        try {
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            assertNull(image.openingArtwork(1_380L))
            assertTrue(image.isCancelled)
            assertFalse(image.isCompleted)
        } finally {
            release.countDown()
        }
    }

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
            val frames = (500L..2_000L step step).map { openingFraction(it).vehicleLight }
            assertTrue(frames.first() < .2f)
            assertEquals(1f, frames.last(), 0f)
            assertTrue(frames.zipWithNext().all { (a, b) -> a <= b })
        }
    }

    @Test fun theCarRevealsMostOfOneWheelTurnAndTwoDistinctHeadlightPeaks() {
        assertEquals(0f, .68f.headlightPower, 0f)
        assertTrue(.56f.startupTurns < .5f)
        for (step in listOf(16L, 42L, 67L)) {
            val frames = (0L..OPENING_MS step step).map(::openingFraction)
            val turns = frames.map { it.startupTurns }
            assertEquals(0f, turns.first(), 0f)
            assertEquals(1f, turns.last(), 0f)
            assertTrue(turns.zipWithNext().all { (a, b) -> a <= b })
            val peaks = frames.filter { it.headlightPower == 1f }
            assertTrue(peaks.any { it < .68f })
            assertTrue(peaks.any { it > .68f })
            assertTrue(frames.any { it in peaks.first()..peaks.last() && it.headlightPower == 0f })
            assertTrue(peaks.all { it.markLight == 0f && it.vehicleLight == 1f })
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

    @Test fun aTemporaryGuestDoesNotStartAnotherRendererDuringDriverSelection() {
        val ready = Screen(unlocked = true, layoutLoaded = true, liveHome = true)
        assertFalse(ready.renderHomeCar(driverBusy = true))
        assertFalse(ready.copy(layoutLoaded = false).renderHomeCar(driverBusy = false))
        assertTrue(ready.renderHomeCar(driverBusy = false))
        assertFalse(ready.copy(unlocked = false).renderHomeCar(false))
        assertFalse(ready.copy(liveHome = false).renderHomeCar(false))
        assertFalse(ready.copy(layout = Layout(reducedMotion = true)).renderHomeCar(false))
        assertFalse(ready.copy(listening = true).renderHomeCar(false))
        assertFalse(ready.copy(audioBusy = true).renderHomeCar(false))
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
