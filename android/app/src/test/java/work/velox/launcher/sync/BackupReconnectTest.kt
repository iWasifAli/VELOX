package work.velox.launcher.sync

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.Page
import work.velox.launcher.Screen

class BackupReconnectTest {
    @Test fun savingAnEditWakesAnAlreadyConnectedPanelAndWaitsWhenOffline() = runBlocking {
        val network = MutableStateFlow<Int?>(null)
        val edits = MutableStateFlow(0L)
        val calls = Channel<Long>(Channel.UNLIMITED)
        val offline = Channel<Unit>(Channel.UNLIMITED)
        val job = launch {
            val events = network.withEdits(edits).onEach { if (it == null) offline.send(Unit) }
            retryOnConnection(events) {
                calls.send(edits.value)
                null
            }
        }
        withTimeout(5_000) {
            offline.receive()
            edits.value = 1
            offline.receive()
            assertTrue(calls.tryReceive().isFailure)
            network.value = 1
            assertEquals(1L, calls.receive())
            edits.value = 2
            assertEquals(2L, calls.receive())
            job.cancelAndJoin()
        }
    }

    @Test fun lockCallsVoiceAndManualAccountWorkCloseTheWindow() {
        val ready = Screen(unlocked = true)
        assertTrue(ready.retryWindow())
        assertTrue(ready.copy(page = Page.Backups).captureWindow())
        assertFalse(ready.copy(page = Page.Backups, unlocked = false).captureWindow())
        assertFalse(ready.copy(page = Page.Backups, audioBusy = true).captureWindow())
        assertFalse(ready.copy(page = Page.Backups, listening = true).captureWindow())
        for (page in listOf(Page.Account, Page.Profiles))
            assertFalse(ready.copy(page = page).captureWindow())
        assertFalse(ready.copy(unlocked = false).retryWindow())
        assertFalse(ready.copy(listening = true).retryWindow())
        assertFalse(ready.copy(audioBusy = true).retryWindow())
        for (page in listOf(Page.Account, Page.Backups, Page.Profiles))
            assertFalse(ready.copy(page = page).retryWindow())
    }

    @Test fun duplicateSignalsDoNotResubmitAndLosingConnectivityCancelsTheActiveRequest() = runBlocking {
        val signals = Channel<Int?>(Channel.UNLIMITED)
        val calls = Channel<String>(Channel.UNLIMITED)
        var attempt = 0
        val job = launch {
            retryOnConnection(signals.receiveAsFlow()) {
                val current = ++attempt
                calls.send("start $current")
                try { awaitCancellation() } finally { calls.trySend("stop $current") }
            }
        }
        withTimeout(5_000) {
            signals.send(null)
            signals.send(1)
            assertEquals("start 1", calls.receive())
            signals.send(1)
            signals.send(null)
            assertEquals("stop 1", calls.receive())
            signals.send(2)
            assertEquals("start 2", calls.receive())
            signals.send(3)
            assertEquals("stop 2", calls.receive())
            assertEquals("start 3", calls.receive())
            job.cancelAndJoin()
            assertEquals("stop 3", calls.receive())
        }
        assertEquals(3, attempt)
    }

    @Test fun connectionSurvivesStorageFailureAndAllowsOnlyOneDelayedAttempt() = runBlocking {
        val networks = Channel<Int?>()
        val calls = Channel<Int>(Channel.UNLIMITED)
        var count = 0
        val job = launch {
            retryOnConnection(networks.receiveAsFlow()) {
                calls.send(++count)
                if (count == 1) error("Storage inaccessible")
                1L
            }
        }
        withTimeout(5_000) {
            networks.send(1)
            assertEquals(1, calls.receive())
            networks.send(2)
            assertEquals(2, calls.receive())
            assertEquals(3, calls.receive())
            networks.send(null)
            networks.close()
            job.join()
        }
        assertEquals(3, count)
    }
}
