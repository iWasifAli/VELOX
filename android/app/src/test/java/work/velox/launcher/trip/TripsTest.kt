package work.velox.launcher.trip

import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class TripsTest {
    private class Disk(var data: Journal = Journal()) : JournalStore {
        var fail = false
        override suspend fun load() = data
        override suspend fun write(journal: Journal) {
            if (fail) throw IOException()
            data = journal
        }
    }

    private suspend fun Trips.committed() = withTimeout(5_000) {
        screen.first { it.journal != null && !it.pending }
    }

    @Test fun restartingRequiresExplicitResumeAndRetainsOneIdentity() = runBlocking {
        val disk = Disk()
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val first = Trips(disk, scope)
            first.open()
            first.committed()
            first.start(500, 1000)
            first.fix(500, 5f, 500)
            first.fix(1500, 5f, 1500)
            first.lost(2500)
            val draft = first.committed().journal!!.interrupted!!
            val second = Trips(disk, scope)
            second.open()
            second.committed()
            second.start(100, 2000)
            assertFalse(second.running)
            second.resume(100)
            assertTrue(second.running)
            second.finish(2100)
            second.finish(2200)
            val trip = second.committed().journal!!.history.single()
            assertEquals(5.0, trip.meters, .001)
            assertEquals(4000, trip.durationMs)
            assertEquals(draft.id, trip.id)
            assertTrue(trip.partial)
            assertNull(disk.data.interrupted)
        } finally { scope.cancel() }
    }

    @Test fun writeFailureIsVisibleAndCanRetryFinalState() = runBlocking {
        val disk = Disk()
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val trips = Trips(disk, scope)
            trips.open()
            trips.committed()
            disk.fail = true
            trips.start(1000, 2000)
            trips.finish(1500)
            assertNotNull(trips.committed().error)
            assertTrue(disk.data.history.isEmpty())
            disk.fail = false
            trips.retry()
            assertNull(trips.committed().error)
            assertEquals(500L, disk.data.history.single().durationMs)
        } finally { scope.cancel() }
    }

    @Test fun withoutSavingOnlyTheArrivalIsShown() = runBlocking {
        val trips = Trips(null, this)
        trips.open()
        trips.committed()
        trips.start(300, 1000)
        trips.finish(1100)
        val result = trips.committed()
        assertNull(result.journal!!.interrupted)
        assertNotNull(result.arrival)
        assertTrue(result.journal.history.isEmpty())
    }
}
