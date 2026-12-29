package work.velox.launcher.trip

import org.junit.Assert.*
import org.junit.Test

class TripTest {
    private val zero = Drive.start(1_700_000_000_000L, 1000L)
    private fun Drive.fix(ms: Long, speed: Float = 10f) = measure(ms, speed, ms)

    @Test fun freshPreStartSampleCannotAddDistanceOrMarkTheTripPartial() {
        val delayed = zero.measure(800, 10f, 1080)
        assertEquals(zero, delayed)
        assertFalse(delayed.fix(1500).fix(2500).partial)
        assertEquals(10.0, delayed.fix(1500).fix(2500).meters, .001)
        assertTrue(zero.measure(800, 10f, 10000).partial)
        assertTrue(zero.fix(1200).measure(800, 10f, 1300).partial)
    }

    @Test fun replayIntegratesOnlyAdjacentReliableSpeeds() {
        val smooth = zero.fix(1000).fix(2000).fix(3000).fix(4000, 0f).fix(5000, 0f)
        assertEquals(25.0, smooth.meters, .001)
        assertFalse(smooth.partial)
        val tunnel = smooth.tick(7001)
        assertTrue(tunnel.partial)
        assertEquals(25.0, tunnel.meters, .001)
        val arrived = tunnel.fix(100_000).fix(101_000)
        assertEquals(35.0, arrived.meters, .001)
        assertEquals(100_000, arrived.elapsed(101_000))
        assertEquals("0.04 km", distance(arrived.meters, false))
        assertEquals("0.02 mi", distance(arrived.meters, true))
    }

    @Test fun missingInvalidAndReorderedReadingsBreakTheSegment() {
        val measured = zero.fix(1000).fix(2000)
        val invalid = listOf(measured.fix(1999), measured.fix(2000), measured.fix(2100, Float.NaN),
            measured.fix(2300, -1f), measured.fix(2300, 200f), measured.measure(2100, null, 2100),
            measured.measure(2200, 30f, 2199), measured.measure(2200, 10f, 5200))
        invalid.forEach {
            assertEquals(10.0, it.fix(3000).meters, .001)
            assertTrue(it.partial)
        }
        assertTrue(measured.fix(4001).partial)
        assertTrue(zero.tick(3001).partial)
        assertFalse(zero.tick(3000).partial)
    }

    @Test fun stopsDoNotFinishAndDriftBelowTheParkingThresholdAddsNothing() {
        val drive = (1..3600).fold(zero) { d, i -> d.fix(i * 1000L, .15f) }
        assertEquals(0.0, drive.meters, .001)
        assertEquals("0:59:59", duration(drive.elapsed(3_600_000)))
        assertEquals("30:00:00", duration(108_000_000L))
    }

    @Test fun checkpointsSurviveRebootWithoutAddingWallClockOrStaleSpeed() {
        val moving = zero.fix(1000).fix(2000)
        val pending = moving.summary(2200)
        val restored = Summary.decode(pending.encode())
        assertEquals(pending, restored)
        val resumed = restored.resume(100)
        assertEquals(1200, resumed.elapsed(100))
        assertEquals(10.0, resumed.fix(600).meters, .001)
        assertEquals(moving.id, resumed.id)
        assertTrue(resumed.partial)
        assertEquals(3200L, resumed.summary(2100).durationMs)
    }

    @Test fun cardHasOnlyMeasuredDistanceAndDurationWithoutOwnerOrTiming() {
        val summary = zero.fix(1000).fix(2000).lost().summary(62000)
        assertEquals("VELOX drive · 0.01 km (partial) · 0:01:01", summary.card(false))
        assertFalse(summary.card(true).contains(summary.id))
        assertFalse(summary.card(false).contains(summary.startedAt.toString()))
        assertEquals("1.00 mi", distance(1609.344, true))
    }

    @Test fun parkingRequiresAFreshAndUsableConfirmedStationaryFix() {
        val point = Position(32.1, 74.1, 1000)
        assertTrue(point.usable(3000, true))
        assertFalse(point.usable(3001, true))
        assertFalse(point.usable(950, true))
        assertFalse(point.usable(1050, false))
        assertFalse(point.copy(latitude = Double.NaN).usable(1050, true))
        assertFalse(point.copy(longitude = -182.0).usable(1050, true))
    }
}
