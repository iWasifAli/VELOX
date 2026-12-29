package work.velox.launcher.diagnostics

import java.io.IOException
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    private val fortnight = 14L * 24 * 60 * 60 * 1000
    private var now = 1_800_000_000_000L
    private var stored = ""
    private val events = Diagnostics({ now }, { stored }, { stored = it })

    @Test fun discardAtExactlyFourteenDaysAndPruneTheLocalCopy() {
        val boundary = now - fortnight
        stored = "${boundary - 1}|Crash\n$boundary|Crash\n${boundary + 1}|PerformanceFailure"
        val current = events.review()
        assertEquals(0, current.crashes)
        assertEquals(1, current.performanceFailures)
        assertEquals("${boundary + 1}|PerformanceFailure", stored)
        now++
        assertEquals(0, events.review().performanceFailures)
        assertEquals("", stored)
    }

    @Test fun manualReportContainsOnlyCountsAndItsSchemaVersion() {
        val privateValues = listOf(
            "api-token-seed", "street-address-seed", "route-seed", "phone-contact-seed",
            "track-title-seed", "conversation-seed", "scanner-token-seed", "driver@example.test"
        )
        stored = privateValues.joinToString("\n") { "$now|Crash|$it" }
        events.record(DiagnosticKind.Crash)
        events.record(DiagnosticKind.PerformanceFailure)
        events.record(DiagnosticKind.Crash)
        val reviewed = events.review()
        var output = ""
        assertTrue(events.export(reviewed, { true }) { output = it.decodeToString() })
        assertEquals("""{"schema":1,"crashes":2,"performanceFailures":1}""", output)
        for (sentinel in privateValues + now.toString()) assertFalse(output.contains(sentinel))
        for (sentinel in privateValues) assertFalse(stored.contains(sentinel))
    }

    @Test fun rejectInvalidOrFutureTimesAndBoundRetainedRecords() {
        stored = "-1|Crash\n${now + 1}|Crash\n${Long.MIN_VALUE}|Crash\n$now|Unknown\n$now|Crash"
        assertEquals(1, events.review().crashes)
        repeat(128) { events.record(DiagnosticKind.PerformanceFailure) }
        assertEquals(0, events.review().crashes)
        assertEquals(128, stored.lines().size)
        now -= 1
        assertEquals(0, events.review().performanceFailures)
        assertEquals("", stored)
    }

    @Test fun recheckPermissionAfterReadingAndConsumeEachReviewOnce() {
        val report = events.review()
        var checks = 0
        assertFalse(events.export(report, { ++checks == 1 }) { fail() })
        assertEquals(2, checks)
        assertFalse(events.export(report, { true }) { fail() })
        val fresh = events.review()
        assertTrue(events.export(fresh, { true }) {})
        assertFalse(events.export(fresh, { true }) { fail() })
    }

    @Test fun cancelledForeignSupersededAndExpiredReviewsCannotBeSaved() {
        val foreign = Diagnostics({ now }, { "" }, {}).review()
        assertFalse(events.export(foreign, { true }) { fail() })
        val cancelled = events.review()
        events.cancel()
        assertFalse(events.export(cancelled, { true }) { fail() })
        val superseded = events.review()
        events.record(DiagnosticKind.Crash)
        assertFalse(events.export(superseded, { true }) { fail() })
        val stale = events.review()
        now += fortnight
        assertFalse(events.export(stale, { true }) { fail() })
        assertEquals("", stored)
    }

    @Test fun cancellingDuringPrivateStorageAccessCannotRearmAReview() {
        lateinit var history: Diagnostics
        var interrupt = true
        history = Diagnostics({ now }, {
            if (interrupt) history.cancel()
            ""
        }, {})
        assertThrows(CancellationException::class.java) { history.review() }
        interrupt = false
        val uninterrupted = history.review()
        interrupt = true
        assertFalse(history.export(uninterrupted, { true }) { fail() })
    }

    @Test fun oversizedOrUnwritableHistoryCannotLeakIntoAReport() {
        stored = "$now|Crash\n" + "x".repeat(Diagnostics.MAX_BYTES)
        assertEquals(0, events.review().crashes)
        assertEquals("", stored)
        val blocked = Diagnostics({ now }, { "0|Crash" }, { throw IOException() })
        assertThrows(IOException::class.java) { blocked.review() }
    }

    @Test fun storageFailuresNeverCauseAutomaticRetryOrWriteWithoutReview() {
        var failed = false
        val history = Diagnostics({ now }, {
            if (failed) throw IOException()
            ""
        }, {})
        val reviewed = history.review()
        failed = true
        assertThrows(IOException::class.java) { history.export(reviewed, { true }) { fail() } }
        failed = false
        assertFalse(history.export(reviewed, { true }) { fail() })
        val retry = history.review()
        assertThrows(IOException::class.java) { history.export(retry, { true }) { throw IOException() } }
        assertFalse(history.export(retry, { true }) { fail() })
    }
}
