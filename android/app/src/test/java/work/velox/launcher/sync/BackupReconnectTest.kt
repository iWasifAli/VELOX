package work.velox.launcher.sync

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.Page
import work.velox.launcher.Screen
import work.velox.launcher.Layout
import work.velox.launcher.Theme
import work.velox.launcher.scenes.LayoutChange

class BackupReconnectTest {
    @Test fun revisionCheckRequiresLocalPermissionAndComparesExactRecordsWithoutWriting() = runBlocking {
        val panel = Panel()
        val client = panel.client()
        val binding = Binding(panel.account, panel.device)
        val kind = Category.Appearance
        val other = Category.Controls
        val never = SyncTransport { _, _, _ -> fail("Unexpected transfer"); SyncReply(500) }
        assertNull(client.newerSettings(panel.device, never))
        panel.write(binding, Category.Places, Cache(enabled = true, version = 1).encode())
        panel.write(binding, kind, Cache(version = 2, pendingConsent = ConsentChange(false, false)).encode())
        assertNull(client.newerSettings(panel.device, never))
        val record = RemoteRecord("default", 9007199254740992L, null)
        val saved = Cache(enabled = true, version = 3, records = mapOf("default" to record)).encode()
        panel.write(binding, kind, saved)
        assertNull(client.newerSettings(UUID.randomUUID(), never))
        suspend fun checkCopies(look: String?) = client.newerSettings(panel.device) { id, path, body ->
            assertEquals(panel.device, id)
            assertEquals("sync/revisions", path)
            assertNull(body)
            SyncReply(200, JSONObject().put("controls", Long.MAX_VALUE.toString()).put("appearance", look))
        }
        assertEquals(emptyMap<Category, Long>(), checkCopies(null))
        assertEquals(emptyMap<Category, Long>(), checkCopies("9007199254740992"))
        assertEquals(mapOf(kind to 9007199254740993L), checkCopies("9007199254740993"))
        panel.write(binding, other, Cache(enabled = true, version = 4).encode())
        assertEquals(mapOf(other to Long.MAX_VALUE), checkCopies("1"))
        assertEquals(mapOf(kind to Long.MAX_VALUE, other to Long.MAX_VALUE), checkCopies(Long.MAX_VALUE.toString()))
        assertEquals(saved, panel.read(binding, kind))
        assertTrue(panel.changes.isEmpty())
    }

    @Test fun invalidRevisionsLostRepliesAndOldServersNeverDiscardOfflineEdits() = runBlocking {
        val panel = Panel()
        val client = panel.client()
        val binding = Binding(panel.account, panel.device)
        val kind = Category.Appearance
        val edit = SettingEdit(2, JSONObject().put("theme", "Clean").put("light", "Day"))
        val saved = Cache(version = 1, enabled = true, automatic = true, edit = edit).encode()
        panel.write(binding, kind, saved)
        for (bad in listOf(4L, JSONObject.NULL, false, "0", "+1", "-2", "01", "3.0", " 4", "9223372036854775808")) {
            assertNull(client.newerSettings(panel.device) { _, _, _ ->
                SyncReply(200, JSONObject().put("appearance", bad))
            })
        }
        assertNull(client.newerSettings(panel.device) { _, _, _ ->
            SyncReply(200, JSONObject().put("appearance", "3").put("places", "1"))
        })
        for (status in listOf(401, 403, 404, 429, 503)) {
            assertNull(client.newerSettings(panel.device) { _, _, _ -> SyncReply(status) })
        }
        assertNull(client.newerSettings(panel.device) { _, _, _ -> throw IOException() })
        assertEquals(mapOf(kind to 4L), client.newerSettings(panel.device) { _, _, _ ->
            SyncReply(200, JSONObject().put("appearance", "4"))
        })
        assertEquals(saved, panel.read(binding, kind))
    }

    @Test fun staleRepliesCannotOutliveTheLocalGrantOrDelayAnEdit() = runBlocking {
        val panel = Panel()
        val client = panel.client()
        val binding = Binding(panel.account, panel.device)
        val kind = Category.Appearance
        val enabled = Cache(version = 1, enabled = true, automatic = true)
        val newer = SyncReply(200, JSONObject().put("appearance", "3"))
        for (event in listOf("stop", "replace", "detach", "edit", "cancel")) {
            panel.write(binding, kind, enabled.encode())
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val result = async {
                client.newerSettings(panel.device) { _, _, _ ->
                    started.complete(Unit)
                    release.await()
                    newer
                }
            }
            withTimeout(5_000) {
                started.await()
                when (event) {
                    "stop" -> panel.write(binding, kind, Cache(version = 1).encode())
                    "replace" -> panel.write(binding, kind, enabled.copy(version = 2).encode())
                    "detach" -> client.detach()
                    "cancel" -> result.cancelAndJoin()
                    "edit" -> {
                        val layout = Layout()
                        client.capture(LayoutChange(layout, layout.copy(theme = Theme.Elegant))) { panel.device }
                    }
                }
                release.complete(Unit)
                when (event) {
                    "edit" -> {
                        assertEquals(mapOf(kind to 3L), result.await())
                        assertEquals(1, Cache.read(kind, panel.read(binding, kind)).pendingCount)
                    }
                    "cancel" -> assertTrue(result.isCancelled)
                    else -> assertNull(result.await())
                }
            }
        }
    }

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
