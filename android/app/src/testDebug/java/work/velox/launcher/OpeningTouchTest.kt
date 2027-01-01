package work.velox.launcher

import java.io.PrintWriter
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class OpeningTouchTest {
    @Test fun onlyADrawnSweepQualifiesAndReturningCannotEraseAReplay() {
        val probe = OpeningTouch()
        assertEquals("waiting", probe.status(true, 101))
        probe.drawn(100, 123)
        assertEquals("active", probe.status(true, 125))
        probe.down(130, 155, true)
        assertEquals("interrupted 30", probe.status(false, 200))
        probe.down(2_000, 2_000, false)
        assertEquals("interrupted 30", probe.status(false, 3_000))
        probe.drawn(3_000, 3_010)
        assertEquals("replay", probe.status(false, 9_000))
    }

    @Test fun earlyLateQueuedOrUnconsumedDownCannotBeRepairedByAnotherTap() {
        for ((stamp, dispatch, consumed) in listOf(
            Triple(109L, 129L, true), Triple(1_780L, 1_780L, true),
            Triple(120L, 1_781L, true), Triple(151L, 130L, true), Triple(120L, 120L, false)
        )) {
            val probe = OpeningTouch()
            probe.drawn(100, 110)
            probe.down(stamp, dispatch, consumed)
            probe.down(180, 190, true)
            assertEquals("missed", probe.status(false, 2_000))
        }
    }

    @Test fun expiredOrCancelledOpeningsDoNotAuthorizeAnInput() {
        val probe = OpeningTouch()
        probe.drawn(100, 123)
        assertEquals("missed", probe.status(false, 150))
        assertEquals("missed", probe.status(true, 1_780))
        val early = OpeningTouch()
        early.down(40, 50, true)
        early.drawn(100, 123)
        assertEquals("missed", early.status(false, 150))
    }

    @Test fun explicitDumpBeforeLaunchReportsOnlyAnIneligibleState() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        val output = StringWriter()
        activity.dump("    ", null, PrintWriter(output), arrayOf("velox-opening"))
        assertEquals("    VELOX_OPENING_V1 missed\n", output.toString())
    }
}
