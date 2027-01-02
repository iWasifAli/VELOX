package work.velox.launcher.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.IOException
import java.util.UUID
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.rules.TemporaryFolder
import work.velox.launcher.Dock
import work.velox.launcher.Layout
import work.velox.launcher.LightMode
import work.velox.launcher.Preferences
import work.velox.launcher.Theme
import work.velox.launcher.link.LinkFailure
import work.velox.launcher.link.LinkProblem
import work.velox.launcher.scenes.DriveScene
import work.velox.launcher.scenes.SceneBook
import work.velox.launcher.scenes.LayoutChange
import work.velox.launcher.trip.Summary

private val target = Category.Appearance
private fun appearance(theme: Theme = Theme.Clean) = PortableSettings.appearance(Layout(theme = theme))
private fun BackupState.category() = categories.getValue(target)
private fun page(record: RemoteRecord, more: Boolean = false) = SyncReply(200, JSONObject()
    .put("records", JSONArray().put(record.encode())).put("nextCursor", record.revision).put("more", more))
private fun ack(revision: Long, status: String = "complete") =
    SyncReply(200, JSONObject().put("revision", revision).put("status", status))

internal class Panel(private val target: Category = Category.Appearance) : BackupStore, SyncTransport {
    private val disk = mutableMapOf<Pair<Binding, Category>, String>()
    var clock = 1_000L
    val device = UUID.randomUUID()
    var account = UUID.randomUUID()
    var version = 0L
    var enabled = false
    var offline = false
    var paused = false
    var revoked = false
    var storageFail = false
    var discardFail = false
    var dailyWrites: JSONObject? = null
    var visits = 0
    @Volatile var revisions: suspend () -> SyncReply = { SyncReply(200) }
    var changes = mutableListOf<JSONObject>()
    val consents = mutableListOf<JSONObject>()
    var pull: suspend (JSONObject) -> SyncReply = { error("Unexpected pull") }
    var mutation: suspend (JSONObject) -> SyncReply = { ack(3) }

    override fun binding(device: UUID) = disk.keys.map { it.first }.filter { it.device == device }.distinct().singleOrNull()
    override fun discard(binding: Binding, category: Category) {
        if (discardFail) throw IOException()
        disk.remove(binding to category)
    }
    override fun read(binding: Binding, category: Category) = disk[binding to category]
    override fun write(binding: Binding, category: Category, value: String) {
        if (storageFail) throw IOException()
        disk[binding to category] = value
    }

    override suspend fun request(deviceId: UUID, path: String, body: JSONObject?): SyncReply {
        visits++
        if (offline) throw IOException()
        if (revoked) return SyncReply(401)
        if (path == "sync/revisions") {
            assertNull(body)
            return revisions()
        }
        if (body == null) {
            assertEquals("sync", path)
            val categories = JSONObject()
            for (cat in Category.entries) categories.put(cat.key, JSONObject()
                .put("enabled", enabled && cat == target).put("version", if (cat == target) version else 0L))
            return SyncReply(200, JSONObject().put("accountId", account.toString()).put("categories", categories)
                .put("paused", paused).put("usedBytes", 10L).put("limitBytes", 100L)
                .put("dailyWrites", dailyWrites))
        }
        assertEquals(version, body.getLong("version"))
        assertEquals(target.key, body.getString("category"))
        return when (path) {
            "sync/consent" -> {
                consents.add(body)
                enabled = body.getBoolean("enabled")
                SyncReply(200, JSONObject().put("version", ++version).put("enabled", enabled))
            }
            "sync/pull" -> pull(body)
            "sync" -> {
                val cache = Cache.read(target, read(Binding(account, deviceId), target))
                assertTrue(cache.enabled)
                assertEquals(cache.mutations.first().toString(), body.toString())
                changes.add(body)
                mutation(body)
            }
            else -> error("Unexpected endpoint")
        }
    }

    fun client() = BackupClient(this, this) { clock }
    suspend fun connected() = client().also {
        assertEquals(account, it.refresh(device).accountId)
        assertTrue(it.consent(target, true).categories.getValue(target).enabled)
    }
}

class BackupTest {
    @Test fun aContradictoryConflictReceiptCannotDiscardTheQueuedChange() = runBlocking {
        for (variants in listOf(emptyList(), listOf(appearance(Theme.Elegant).value))) {
            val panel = Panel()
            val client = panel.connected()
            panel.mutation = { ack(5, "conflict") }
            panel.pull = { page(RemoteRecord("default", 5, appearance().value, variants)) }
            val result = client.upload(target, listOf(appearance(Theme.Sport)))
            assertEquals(1, result.category().pending)
            assertEquals(panel.changes.single().toString(), panel.saved().mutations.single().toString())
            assertNull(panel.saved().agreed)
        }
    }

    @Test fun aReplayAfterAnotherDeviceResolvedTheConflictCannotClaimTheLocalEditWon() = runBlocking {
        val panel = Panel()
        val client = panel.connected()
        client.enableAutomatic(target)
        client.detach()
        client.edited(panel, Layout(), Layout(theme = Theme.Sport))
        panel.mutation = { ack(5, "conflict") }
        client.reconnect(panel.device, panel)
        val first = panel.changes.single().toString()
        assertTrue(panel.saved().blocked)
        val winner = RemoteRecord("default", 6, appearance(Theme.Elegant).value)
        panel.pull = { page(winner) }
        val retry = panel.client()
        retry.refresh(panel.device)
        val result = retry.retry(target)
        assertEquals(listOf(first, first), panel.changes.map { it.toString() })
        assertEquals("Another panel settled this conflict. Review cloud copies before continuing.", result.message)
        assertEquals(0, result.category().pending)
        assertEquals(6L, result.category().records.single().revision)
        assertNull(panel.saved().agreed)
        assertEquals(target, retry.verifySetting(target, winner).loaded)
        assertTrue(retry.recordRestore(target, 6L, Layout(theme = Theme.Elegant)))
        assertEquals(6L, panel.saved().agreed?.revision)
    }

    @Test fun thePanelMustRecordTheInterruptionGuardBeforeChangingPreferences() = runBlocking {
        val panel = Panel()
        val client = panel.connected()
        val local = Layout(theme = Theme.Clean)
        client.upload(target, listOf(appearance()))
        panel.pull = { page(RemoteRecord("default", 3, appearance().value)) }
        assertTrue(client.setReceiving(target, true, local).category().receiving)
        client.detach()
        val before = panel.saved().encode()
        panel.pull = { page(RemoteRecord("default", 4, appearance(Theme.Elegant).value)) }
        panel.storageFail = true
        assertFalse(client.receiveSetting(panel.device, target, local, panel, 4) {
            throw AssertionError("Attempted a preference edit with unwritable backup storage")
        })
        panel.storageFail = false
        assertEquals(before, panel.saved().encode())
        assertFalse(client.receiveSetting(panel.device, target, local, panel, 4) { true })
        assertEquals(before, panel.saved().encode())
        assertFalse(client.receiveSetting(panel.device, target, local, panel, 4) { apply ->
            assertTrue(panel.saved().interrupted)
            assertEquals(Theme.Elegant, apply(local)?.theme)
            throw IOException("Preference commit uncertain")
        })
        val next = panel.client()
        assertTrue(next.refresh(panel.device).category().interrupted)
        val record = next.pull(target).category().records.single()
        assertEquals(target, next.verifySetting(target, record).loaded)
        assertTrue(next.recordRestore(target, 4L, Layout(theme = Theme.Elegant)))
        assertFalse(panel.saved().interrupted)
        assertTrue(panel.saved().receiving)
    }

    @Test fun aLocalReversalSurvivesAnInterruptedIncomingCommitAndRestart() = runBlocking {
        for (kind in listOf(target, Category.Controls)) for (sending in listOf(true, false)) {
            val panel = Panel(kind)
            val client = panel.connected()
            val previous = Layout(theme = Theme.Clean)
            val next = if (kind == target) previous.copy(theme = Theme.Elegant) else previous.copy(miles = true)
            fun item(layout: Layout) = if (kind == target) PortableSettings.appearance(layout)
                else PortableSettings.controls(layout)
            client.upload(kind, listOf(item(previous)))
            if (sending) client.enableAutomatic(kind)
            panel.pull = { page(RemoteRecord("default", 3, item(previous).value)) }
            assertTrue(client.setReceiving(kind, true, previous).categories.getValue(kind).receiving)
            client.detach()
            panel.pull = { page(RemoteRecord("default", 4, item(next).value)) }
            var local = previous
            assertFalse(client.receiveSetting(panel.device, kind, previous, panel, 4) { apply ->
                local = requireNotNull(apply(local))
                panel.storageFail = true
                true
            })
            assertEquals(next, local)
            panel.storageFail = false
            panel.offline = true
            val restart = panel.client()
            restart.edited(panel, local, previous)
            local = previous
            val saved = panel.saved(kind)
            assertEquals(if (sending) 1 else 0, saved.pendingCount)
            if (sending) assertEquals(0L, saved.edit?.baseRevision)
            panel.offline = false
            val unexpected = SyncTransport { _, _, _ -> throw AssertionError("Interrupted update retried") }
            assertFalse(restart.receiveSetting(panel.device, kind, local, unexpected, 4) {
                throw AssertionError("Replaced a manual reversal")
            })
            assertEquals(1, panel.changes.size)
        }
    }

    @Test fun onlySeparateIncomingPermissionAllowsAValidatedSettingToBeApplied() = runBlocking {
        for (kind in listOf(Category.Appearance, Category.Controls)) {
            val panel = Panel(kind)
            val client = panel.connected()
            val original = Layout(theme = Theme.Clean, pins = listOf("local.app"))
            val next = original.copy(theme = Theme.Elegant, miles = true, startupAnimation = false)
            fun item(layout: Layout) = if (kind == target) PortableSettings.appearance(layout) else PortableSettings.controls(layout)
            client.upload(kind, listOf(item(original)))
            client.enableAutomatic(kind)
            client.detach()
            var local = original
            var reads = 0
            val pull: suspend (JSONObject) -> SyncReply = { body ->
                reads++
                assertEquals(0L, body.getLong("cursor"))
                page(RemoteRecord("default", 4, item(next).value))
            }
            panel.pull = pull
            suspend fun receive(revision: Long = 4) = panel.client().receiveSetting(panel.device, kind, local, panel, revision) { transform ->
                local = requireNotNull(transform(local))
                true
            }
            assertFalse(receive())
            assertEquals(0, reads)
            val fresh = panel.client()
            fresh.refresh(panel.device)
            panel.pull = { page(RemoteRecord("default", 3, item(original).value)) }
            assertFalse(fresh.setReceiving(kind, true, next).categories.getValue(kind).receiving)
            assertTrue(fresh.setReceiving(kind, true, original).categories.getValue(kind).receiving)
            fresh.detach()
            panel.pull = pull
            assertTrue(receive())
            assertEquals(if (kind == target) original.copy(theme = Theme.Elegant, startupAnimation = false)
                else original.copy(miles = true), local)
            val cache = panel.saved(kind)
            assertEquals(4L, cache.agreed?.revision)
            assertEquals(4L, cache.records["default"]?.revision)
            assertEquals(0, cache.pendingCount)
            assertEquals(1, panel.changes.size)
            panel.offline = true
            val retry = panel.client()
            assertTrue(retry.refresh(panel.device).localOnly)
            val before = panel.visits
            assertFalse(retry.setReceiving(kind, false, local).categories.getValue(kind).receiving)
            assertEquals(before, panel.visits)
            assertTrue(panel.saved(kind).automatic)
            retry.detach()
            panel.offline = false
            assertFalse(receive(5))
            assertEquals(before, panel.visits)
            assertEquals(1, reads)
        }
    }

    @Test fun aLateCloudResponseCannotReplacePendingWorkOrAnotherDriversSettings() = runBlocking {
        for (event in listOf("session", "grant", "edit", "driver", "local", "storage", "disable")) {
            val panel = Panel()
            val client = panel.connected()
            val local = Layout(theme = Theme.Clean)
            val binding = Binding(panel.account, panel.device)
            client.upload(target, listOf(appearance()))
            client.enableAutomatic(target)
            panel.pull = { page(RemoteRecord("default", 3, appearance().value)) }
            client.setReceiving(target, true, local)
            client.detach()
            val requested = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            panel.pull = {
                requested.complete(Unit)
                finish.await()
                page(RemoteRecord("default", 5, appearance(Theme.Sport).value))
            }
            val task = async {
                client.receiveSetting(panel.device, target, local, panel, 5) { transform ->
                    when (event) {
                        "local" -> { assertNull(transform(Layout())); false }
                        "storage" -> throw IOException()
                        else -> throw AssertionError("Unexpected preference write after $event")
                    }
                }
            }
            withTimeout(2_000) { requested.await() }
            when (event) {
                "session" -> client.detach()
                "grant" -> panel.write(binding, target, panel.saved().copy(version = 2).encode())
                "edit" -> withTimeout(2_000) { client.edited(panel, local, Layout(theme = Theme.Elegant)) }
                "driver" -> panel.write(Binding(UUID.randomUUID(), panel.device), target, panel.saved().encode())
                "disable" -> panel.client().also {
                    it.refresh(panel.device)
                    it.setReceiving(target, false, local)
                }
            }
            val before = panel.read(binding, target)
            finish.complete(Unit)
            assertFalse(event, task.await())
            assertEquals(before, panel.read(binding, target))
            if (event == "edit") assertEquals(1, panel.saved().pendingCount)
        }
    }

    @Test fun deletionConflictStaleOrInvalidIncomingDataAlwaysNeedsManualReview() = runBlocking {
        val panel = Panel()
        val client = panel.connected()
        val local = Layout(theme = Theme.Clean)
        client.upload(target, listOf(appearance()))
        panel.pull = { page(RemoteRecord("default", 3, appearance().value)) }
        client.setReceiving(target, true, local)
        client.detach()
        val binding = Binding(panel.account, panel.device)
        val before = panel.read(binding, target)
        val item = RemoteRecord("default", 4, appearance(Theme.Sport).value)
        for (reply in listOf(
            SyncReply(401), SyncReply(403), SyncReply(409), SyncReply(500), page(item, true),
            page(RemoteRecord("default", 3, item.value)), page(RemoteRecord("default", 4, null)),
            page(RemoteRecord("default", 4, item.value, listOf(null))),
            page(RemoteRecord("default", 4, JSONObject().put("secret", true))),
            SyncReply(200, page(item).json.put("nextCursor", 9)),
            page(RemoteRecord("default", 5, item.value))
        )) {
            panel.pull = { reply }
            assertFalse(client.receiveSetting(panel.device, target, local, panel, 4) { throw AssertionError("Unexpected write") })
            assertEquals(before, panel.read(binding, target))
        }
        assertEquals(1, panel.changes.size)
    }

    @Test fun aFailedLocalStopBlocksIncomingCopiesAcrossClientsUntilRetry() = runBlocking {
        val panel = Panel()
        val local = Layout(theme = Theme.Clean)
        val client = panel.connected()
        client.upload(target, listOf(appearance()))
        panel.pull = { page(RemoteRecord("default", 3, appearance().value)) }
        assertTrue(client.setReceiving(target, true, local).category().receiving)
        client.enableAutomatic(target)
        panel.storageFail = true
        assertNull(client.setReceiving(target, false, local).deviceId)
        panel.storageFail = false
        val replacement = panel.client()
        val before = panel.visits
        assertFalse(replacement.receiveSetting(panel.device, target, local, panel, 4) {
            throw AssertionError("Unexpected write after stop")
        })
        assertEquals(before, panel.visits)
        replacement.edited(panel, local, local.copy(theme = Theme.Sport))
        assertFalse(panel.saved().receiving)
        assertEquals(1, panel.saved().pendingCount)
        replacement.refresh(panel.device)
        replacement.setReceiving(target, false, local)
        val saved = panel.saved()
        assertFalse(saved.receiving)
        assertTrue(saved.automatic)
        assertEquals(1, saved.pendingCount)
    }

    @Test fun incomingUpdatesRequireAnActiveMatchingAccountAndGrantBeforePulling() = runBlocking {
        val panel = Panel()
        val client = panel.connected()
        val local = Layout(theme = Theme.Clean)
        client.upload(target, listOf(appearance()))
        panel.pull = { page(RemoteRecord("default", 3, appearance().value)) }
        assertTrue(client.setReceiving(target, true, local).category().receiving)
        client.detach()
        panel.pull = { throw AssertionError("Pulled without permission") }
        for (reason in listOf("account", "grant", "stop", "pause", "revoke", "denied", "offline")) {
            val transport = SyncTransport { id, path, body ->
                val reply = panel.request(id, path, body)
                val json = reply.json
                val grant = json.getJSONObject("categories").getJSONObject(target.key)
                when (reason) {
                    "account" -> json.put("accountId", UUID.randomUUID().toString())
                    "grant" -> grant.put("version", panel.version + 1)
                    "stop" -> grant.put("enabled", false)
                    "pause" -> json.put("paused", true)
                    "revoke" -> return@SyncTransport SyncReply(401)
                    "denied" -> return@SyncTransport SyncReply(403)
                    "offline" -> throw IOException()
                }
                reply
            }
            val before = panel.visits
            assertFalse(client.receiveSetting(panel.device, target, local, transport, 4) {
                throw AssertionError("Applied a setting after $reason")
            })
            assertEquals(before + 1, panel.visits)
        }
    }

    @Test fun reviewedButUnappliedChangesCannotBeOverwrittenByLaterIncomingChanges() = runBlocking {
        val panel = Panel()
        val local = Layout(theme = Theme.Clean)
        val client = panel.connected()
        client.upload(target, listOf(appearance()))
        panel.pull = { page(RemoteRecord("default", 3, appearance().value)) }
        client.setReceiving(target, true, local)
        panel.pull = { page(RemoteRecord("default", 4, appearance(Theme.Elegant).value)) }
        assertEquals(4L, client.pull(target).category().records.single().revision)
        client.detach()
        val before = panel.visits
        assertFalse(client.receiveSetting(panel.device, target, local, panel, 5) {
            throw AssertionError("Applied over a pending review")
        })
        assertEquals(before, panel.visits)
        assertEquals(3L, panel.saved().agreed?.revision)
    }

    @Test fun restoreNeedsAFreshMatchingCopyIncludingDeletedSettings() = runBlocking {
        for (value in listOf(appearance().value, null)) {
            val remote = Panel()
            val client = remote.connected()
            val row = RemoteRecord("default", 7, value)
            remote.pull = { page(row) }
            val seen = client.pull(target).category().records.single()
            val binding = Binding(remote.account, remote.device)
            val before = remote.read(binding, target)
            val other = appearance(Theme.Sport).value
            val empty = SyncReply(200, JSONObject().put("records", JSONArray()).put("nextCursor", 0L).put("more", false))
            for (answer in listOf(
                page(RemoteRecord("default", 8, value)),
                page(RemoteRecord("default", 7, other)),
                page(RemoteRecord("default", 7, value, listOf(other))),
                page(row, more = true), empty
            )) {
                remote.pull = { request ->
                    assertEquals(0L, request.getLong("cursor"))
                    answer
                }
                assertNull(client.verifySetting(target, seen).loaded)
                assertEquals(before, remote.read(binding, target))
            }
            remote.pull = { request ->
                assertEquals(0L, request.getLong("cursor"))
                page(row)
            }
            assertEquals(target, client.verifySetting(target, seen).loaded)
            assertEquals(before, remote.read(binding, target))
            assertTrue(remote.changes.isEmpty())
        }
    }

    @Test fun restoreRejectsAnOfflinePanelExpiredAccountOldGrantOrPendingEdit() = runBlocking {
        for (event in listOf("offline", "revoke", "account", "grant", "pending", "denied", "detach")) {
            val remote = Panel()
            val client = remote.connected()
            val row = RemoteRecord("default", 7, appearance().value)
            remote.pull = { page(row) }
            val seen = client.pull(target).category().records.single()
            remote.pull = { fail("Unexpected restore pull for $event"); page(row) }
            when (event) {
                "offline" -> remote.offline = true
                "revoke" -> remote.revoked = true
                "account" -> remote.account = UUID.randomUUID()
                "grant" -> remote.version++
                "pending" -> {
                    remote.offline = true
                    assertEquals(1, client.upload(target, listOf(appearance(Theme.Sport))).category().pending)
                    remote.offline = false
                }
                "denied" -> remote.pull = { SyncReply(403) }
                "detach" -> {
                    val started = CompletableDeferred<Unit>()
                    remote.pull = { started.complete(Unit); awaitCancellation() }
                    val verifying = async { client.verifySetting(target, seen) }
                    withTimeout(3000) {
                        started.await()
                        client.detach()
                        assertNull(verifying.await().loaded)
                    }
                    continue
                }
            }
            val result = client.verifySetting(target, seen)
            assertNull(event, result.loaded)
            if (event == "pending") assertEquals(1, result.category().pending)
            assertTrue(remote.changes.isEmpty())
        }
    }

    @Test fun settingsRestorationOnlyComparesTheLocalFieldsItWillReplace() {
        val original = Layout()
        val appearance = Category.Appearance
        val controls = Category.Controls
        val local = original.copy(reducedMotion = true, pins = listOf("test.app/.Music"))
        val unitChange = local.copy(miles = true)
        val lightChange = local.copy(brightness = 85)
        assertTrue(PortableSettings.unchanged(appearance, original, unitChange))
        assertTrue(PortableSettings.unchanged(controls, original, lightChange))
        assertFalse(PortableSettings.unchanged(appearance, original, lightChange))
        assertFalse(PortableSettings.unchanged(controls, original, unitChange))
    }

    @Test fun rapidOfflineSavesReachDiskWhileRegistrationIsBusyAndOnlyTheLastThemeUploads() = runBlocking {
        val folder = TemporaryFolder().apply { create() }
        val file = folder.root.resolve("panel.preferences_pb")
        val writer = SupervisorJob()
        val reader = SupervisorJob()
        fun settings(scope: CoroutineScope) = Preferences(PreferenceDataStoreFactory.create(scope = scope) { file })
        try {
            val remote = Panel()
            val client = remote.connected()
            client.enableAutomatic(target)
            client.detach()
            remote.offline = true
            val local = settings(CoroutineScope(Dispatchers.IO + writer))
            val first = local.save { it.copy(theme = Theme.Clean) }
            val wait = CompletableDeferred<Unit>()
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                client.capture(first) { wait.await(); remote.device }
            }
            val second = local.save { it.copy(theme = Theme.Elegant, navigator = "private", reducedMotion = true) }
            val latest = async(start = CoroutineStart.UNDISPATCHED) {
                client.capture(second) { remote.device }
            }
            assertEquals(second.after, local.layouts.first())
            wait.complete(Unit)
            pending.await()
            latest.await()
            writer.cancelAndJoin()
            assertEquals(second.after, settings(CoroutineScope(Dispatchers.IO + reader)).layouts.first())
            remote.offline = false
            remote.client().reconnect(remote.device, remote)
            val value = remote.changes.single().getJSONObject("value")
            assertEquals("Elegant", value.getString("theme"))
            assertEquals(setOf("theme", "light"), value.keys().asSequence().toSet())
        } finally {
            writer.cancelAndJoin()
            reader.cancelAndJoin()
            folder.delete()
        }
    }

    private suspend fun BackupClient.edited(remote: Panel, before: Layout, after: Layout) =
        capture(LayoutChange(before, after)) { remote.device }

    @Test fun automaticUploadRequiresSeparateConsentAndCapturesOnlyFuturePortableEdits() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        val initial = Layout()
        val look = initial.copy(theme = Theme.Sport)
        client.detach()
        client.edited(remote, initial, look)
        val state = client.refresh(remote.device)
        assertFalse(state.category().automatic)
        assertEquals(0, state.category().pending)
        assertTrue(client.enableAutomatic(target).category().automatic)
        client.detach()
        val calls = remote.visits
        client.edited(remote, look, look.copy(pins = listOf("local"), navigator = "private", reducedMotion = true))
        client.edited(remote, look, look.copy(rightDriver = true))
        assertNull(client.reconnect(remote.device, remote))
        assertEquals(calls, remote.visits)
        assertTrue(remote.changes.isEmpty())
        client.edited(remote, look, look.copy(theme = Theme.Elegant, pins = listOf("local"), navigator = "private"))
        assertNull(client.reconnect(remote.device, remote))
        val value = remote.changes.single().getJSONObject("value")
        assertEquals(setOf("theme", "light"), value.keys().asSequence().toSet())
        assertEquals("Elegant", value.getString("theme"))
    }

    @Test fun onlyAnApprovedStartupEditSurvivesOfflineAndUploadsOnReconnect() = runBlocking {
        val panel = Panel()
        val client = panel.connected()
        val initial = Layout(reducedMotion = true)
        val skipped = initial.copy(startupAnimation = false)
        client.detach()
        client.edited(panel, initial, skipped)
        assertEquals(0, client.refresh(panel.device).category().pending)
        assertTrue(client.enableAutomatic(target).category().automatic)
        client.detach()
        panel.offline = true
        val calls = panel.visits
        client.edited(panel, skipped, initial)
        client.edited(panel, initial, skipped)
        assertEquals(calls, panel.visits)
        assertEquals(1, panel.saved(target).pendingCount)
        panel.offline = false
        panel.client().reconnect(panel.device, panel)
        val value = panel.changes.single().getJSONObject("value")
        assertEquals(setOf("theme", "light", "skipStartupAnimation"), value.keys().asSequence().toSet())
        assertTrue(value.getBoolean("skipStartupAnimation"))
        assertEquals(0, panel.saved(target).pendingCount)
    }

    @Test fun offlineControlsCoalesceAcrossRestartsAndKeepTheOriginalBaseAfterReview() = runBlocking {
        val kind = Category.Controls
        val remote = Panel(kind)
        val client = remote.connected()
        val initial = Layout()
        val first = initial.copy(rightDriver = true)
        val latest = first.copy(miles = true, pins = listOf("local"), navigator = "private")
        client.upload(kind, listOf(PortableSettings.controls(initial)))
        assertTrue(client.enableAutomatic(kind).categories.getValue(kind).automatic)
        client.detach()
        remote.offline = true
        val calls = remote.visits
        client.edited(remote, initial, first)
        assertEquals(calls, remote.visits)
        val second = remote.client()
        val local = second.refresh(remote.device)
        assertTrue(local.localOnly)
        assertEquals(1, local.categories.getValue(kind).pending)
        assertTrue(local.categories.getValue(kind).localPending.isEmpty())
        remote.offline = false
        second.refresh(remote.device)
        remote.pull = { page(RemoteRecord("default", 7, PortableSettings.controls(initial).value)) }
        second.pull(kind)
        second.detach()
        second.edited(remote, first, latest)
        remote.mutation = { ack(8) }
        val restart = remote.client()
        restart.reconnect(remote.device, remote)
        assertEquals(2, remote.changes.size)
        val body = remote.changes.last()
        assertEquals(3L, body.getLong("baseRevision"))
        val value = body.getJSONObject("value")
        assertTrue(value.getBoolean("rightDriver") && value.getBoolean("miles"))
        assertEquals(setOf("rightDriver", "miles", "order"), value.keys().asSequence().toSet())
        assertEquals(0, restart.refresh(remote.device).categories.getValue(kind).pending)
    }

    @Test fun aNewSettingCannotReplaceAnUploadWhoseReceiptWasLost() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        client.enableAutomatic(target)
        client.detach()
        val first = Layout(theme = Theme.Clean)
        client.edited(remote, Layout(), first)
        remote.mutation = { throw IOException() }
        client.reconnect(remote.device, remote)
        val original = remote.changes.single().toString()
        // Another panel saved revision 11 after the first request committed at 10.
        // Reviewing it must not authorize this panel to overwrite it.
        remote.pull = { page(RemoteRecord("default", 11, appearance(Theme.Simple).value)) }
        client.refresh(remote.device)
        assertEquals(11L, client.pull(target).category().records.single().revision)
        client.detach()
        client.edited(remote, first, first.copy(theme = Theme.Elegant))
        val restart = remote.client()
        assertEquals(1_000L, restart.reconnect(remote.device, remote))
        remote.clock += 1_000
        remote.mutation = { if (remote.changes.size == 2) ack(10) else ack(12, "conflict") }
        restart.reconnect(remote.device, remote)
        assertEquals(3, remote.changes.size)
        assertEquals(original, remote.changes[1].toString())
        val newer = remote.changes.last()
        assertEquals(10L, newer.getLong("baseRevision"))
        assertEquals(10L, remote.saved().agreed?.revision)
        assertEquals("Clean", remote.saved().agreed?.value?.getString("theme"))
        assertEquals(11L, remote.saved().records.getValue("default").revision)
        assertEquals("Elegant", newer.getJSONObject("value").getString("theme"))
        assertNotEquals(remote.changes.first().getString("mutationId"), newer.getString("mutationId"))
        assertTrue(restart.refresh(remote.device).category().blocked)
    }

    private fun Panel.saved(kind: Category = target) = Cache.read(kind, read(Binding(account, device), kind))

    @Test fun restoredValuesAndExplicitResetsSurviveRestartAndASecondReview() = runBlocking {
        for (kind in listOf(target, Category.Controls)) {
            val same = Layout(theme = Theme.Elegant, miles = true, rightDriver = true)
            val setting = if (kind == target) PortableSettings.appearance(same) else PortableSettings.controls(same)
            for (value in listOf(setting.value, null)) {
                val remote = Panel(kind)
                val client = remote.connected()
                client.enableAutomatic(kind)
                remote.pull = { page(RemoteRecord("default", 7, value)) }
                val row = client.pull(kind).categories.getValue(kind).records.single()
                val local = PortableSettings.restoreLayout(kind, same, value)
                assertFalse(client.recordRestore(kind, 7, local))
                assertEquals(kind, client.verifySetting(kind, row).loaded)
                assertNull(remote.saved(kind).agreed)
                assertTrue(client.recordRestore(kind, 7, local))
                assertFalse(client.recordRestore(kind, 7, local))
                val agreed = requireNotNull(remote.saved(kind).agreed)
                assertEquals(7L, agreed.revision)
                assertEquals(value == null, agreed.value == null)

                // Reviewing a later copy with the same content cannot advance the base.
                remote.pull = { page(RemoteRecord("default", 9, value)) }
                client.pull(kind)
                client.detach()
                val restart = remote.client()
                val before = local.copy(pins = listOf("private"), reducedMotion = true)
                val after = if (kind == target) before.copy(theme = Theme.Sport) else before.copy(miles = !before.miles)
                restart.edited(remote, before, after)
                val pending = remote.saved(kind)
                assertEquals(7L, pending.edit?.baseRevision)
                assertEquals(9L, pending.records.getValue("default").revision)
                assertFalse(pending.encode().contains("private"))
            }
        }
    }

    @Test fun revertingAnOfflineEditAfterRestoringADeletionCannotRecreateTheCloudCopy() = runBlocking {
        for (restored in listOf(false, true)) {
            val remote = Panel()
            val client = remote.connected()
            client.enableAutomatic(target)
            val defaults = PortableSettings.restoreLayout(target, Layout(), null)
            remote.pull = { page(RemoteRecord("default", 7, null)) }
            val row = client.pull(target).category().records.single()
            if (restored) {
                assertEquals(target, client.verifySetting(target, row).loaded)
                assertTrue(client.recordRestore(target, 7, defaults))
            }
            client.detach()
            val edited = defaults.copy(theme = Theme.Sport)
            client.edited(remote, defaults, edited)
            val restart = remote.client()
            restart.edited(remote, edited, defaults)
            assertEquals(if (restored) 0 else 1, remote.saved().pendingCount)
            remote.mutation = { ack(8, "conflict") }
            restart.reconnect(remote.device, remote)
            if (restored) assertTrue(remote.changes.isEmpty())
            else assertEquals(0L, remote.changes.single().getLong("baseRevision"))
        }
    }

    @Test fun anIncompleteRestoreCannotOverrideAnotherDriverOrNewerLocalWork() = runBlocking {
        for (event in listOf("driver", "grant", "edit", "session", "failed", "mismatch", "revision")) {
            val remote = Panel()
            val client = remote.connected()
            client.enableAutomatic(target)
            val layout = Layout(theme = Theme.Clean)
            remote.pull = { page(RemoteRecord("default", 7, appearance().value)) }
            val row = client.pull(target).category().records.single()
            assertEquals(target, client.verifySetting(target, row).loaded)
            val binding = Binding(remote.account, remote.device)
            when (event) {
                "driver" -> remote.account = UUID.randomUUID().also {
                    remote.write(Binding(it, remote.device), target, remote.saved().encode())
                }
                "grant" -> remote.write(binding, target, remote.saved().copy(version = 2L).encode())
                "edit" -> remote.client().edited(remote, layout, Layout(theme = Theme.Sport))
                "session" -> {
                    client.detach()
                    client.refresh(remote.device)
                }
                "failed" -> remote.storageFail = true
            }
            val before = remote.read(binding, target)
            val applied = if (event == "mismatch") Layout() else layout
            assertFalse(event, client.recordRestore(target, if (event == "revision") 8 else 7, applied))
            assertEquals(before, remote.read(binding, target))
            assertNull(remote.saved().agreed)
            if (event == "edit") assertEquals(1, remote.saved().pendingCount)
        }
    }

    @Test fun aFailedGrantResetCannotLeaveTheOldAgreementEligibleForOfflineEdits() = runBlocking {
        for (deny in listOf(false, true)) for (discardBlocked in listOf(false, true)) {
            val remote = Panel()
            val client = remote.connected()
            client.upload(target, listOf(appearance()))
            client.enableAutomatic(target)
            remote.storageFail = true
            remote.discardFail = discardBlocked
            if (deny) {
                remote.pull = { SyncReply(403) }
                client.pull(target)
            } else {
                remote.version++
                client.refresh(remote.device)
            }
            remote.storageFail = false
            remote.discardFail = false
            remote.offline = true
            val restart = remote.client()
            restart.edited(remote, Layout(theme = Theme.Clean), Layout(theme = Theme.Simple))
            val saved = remote.saved()
            assertFalse(saved.enabled)
            assertNull(saved.agreed)
            assertEquals(0, saved.pendingCount)
            assertEquals(1, remote.changes.size)
        }
    }

    @Test fun losingTwoGrantsDuringAStorageFailureStillStopsBothQueues() = runBlocking {
        val remote = Panel()
        val binding = Binding(remote.account, remote.device)
        val cache = Cache(enabled = true, automatic = true, version = 1)
        for (kind in listOf(target, Category.Controls)) remote.write(binding, kind, cache.encode())
        remote.storageFail = true
        remote.discardFail = true
        assertNull(remote.client().refresh(remote.device).accountId)
        remote.storageFail = false
        remote.discardFail = false
        remote.client().edited(remote, Layout(), Layout(theme = Theme.Clean, miles = true))
        assertNull(remote.read(binding, target))
        assertNull(remote.read(binding, Category.Controls))
    }

    @Test fun ordinaryReceiptsEstablishAgreementAndWithdrawingOrReplacingTheGrantClearsIt() = runBlocking {
        for (event in listOf("withdraw", "replace", "denied")) {
            val remote = Panel()
            val client = remote.connected()
            client.upload(target, listOf(appearance()))
            assertEquals(3L, remote.saved().agreed?.revision)
            when (event) {
                "withdraw" -> {
                    remote.offline = true
                    client.consent(target, false)
                }
                "replace" -> {
                    remote.version++
                    client.refresh(remote.device)
                }
                else -> {
                    remote.pull = { SyncReply(403) }
                    client.pull(target)
                }
            }
            assertNull(remote.saved().agreed)
        }
    }

    @Test fun aCloudDecisionCannotRebaseAnEditMadeWhileTheReceiptIsMissing() = runBlocking {
        for (resolve in listOf(false, true)) {
            val remote = Panel()
            val client = remote.connected()
            client.upload(target, listOf(appearance()))
            client.enableAutomatic(target)
            val choices = if (resolve) listOf(appearance(Theme.Simple).value) else emptyList()
            remote.pull = { page(RemoteRecord("default", 8, appearance(Theme.Elegant).value, choices)) }
            client.pull(target)
            remote.offline = true
            if (resolve) client.resolve(target, "default", 1, 8)
            else client.upload(target, listOf(Portable("default", null)))
            client.detach()
            client.edited(remote, Layout(theme = Theme.Clean), Layout(theme = Theme.Sport))
            assertEquals(3L, remote.saved().edit?.baseRevision)
            remote.offline = false
            remote.clock += 10_000
            remote.mutation = { if (remote.changes.size == 2) ack(9) else throw IOException() }
            val restart = remote.client()
            restart.refresh(remote.device)
            restart.retry(target)
            assertEquals(3L, remote.saved().agreed?.revision)
            assertEquals(3, remote.changes.size)
            assertEquals(3L, remote.changes.last().getLong("baseRevision"))
        }
    }

    @Test fun aReviewAloneCannotRebaseEvenAnIdenticalLocalTheme() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        client.enableAutomatic(target)
        val same = Layout(theme = Theme.Sport)
        remote.pull = { page(RemoteRecord("default", 7, appearance(same.theme).value)) }
        val seen = client.pull(target).category().records.single()
        assertEquals(target, client.verifySetting(target, seen).loaded)
        // Stop before saving to the driver's preferences. The preview was never applied.
        client.detach()
        val restart = remote.client()
        restart.edited(remote, same, same.copy(theme = Theme.Simple))
        remote.mutation = { ack(8, "conflict") }
        restart.reconnect(remote.device, remote)
        assertEquals(0L, remote.changes.single().getLong("baseRevision"))
        assertTrue(restart.refresh(remote.device).category().blocked)
    }

    @Test fun aReviewedButUnrestoredLayoutIsNotTheStartingPointOfAnAutomaticEdit() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        client.enableAutomatic(target)
        remote.pull = { page(RemoteRecord("default", 7, appearance(Theme.Sport).value)) }
        client.pull(target)
        client.detach()
        client.edited(remote, Layout(), Layout(theme = Theme.Simple))
        remote.mutation = { ack(8, "conflict") }
        client.reconnect(remote.device, remote)
        assertEquals(0L, remote.changes.single().getLong("baseRevision"))
        assertTrue(client.refresh(remote.device).category().blocked)
    }

    @Test fun stoppingOrReplacingConsentDropsTheUnsentSnapshotAndFuturePermission() = runBlocking {
        for (local in listOf(false, true)) {
            val remote = Panel()
            val client = remote.connected()
            client.enableAutomatic(target)
            client.detach()
            client.edited(remote, Layout(), Layout(theme = Theme.Simple))
            if (local) {
                remote.offline = true
                assertEquals(1, client.refresh(remote.device).category().pending)
                client.consent(target, false)
                client.detach()
                remote.offline = false
            } else remote.version++
            val other = remote.client()
            other.reconnect(remote.device, remote)
            assertTrue(remote.changes.isEmpty())
            val category = other.refresh(remote.device).category()
            assertFalse(category.automatic)
            assertFalse(category.enabled)
            assertEquals(0, category.pending)
        }
    }


    @Test fun aConflictCannotDiscardAnOlderRejectedChangeOrANewerUnsentSettingWithoutReview() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        client.enableAutomatic(target)
        client.detach()
        val first = Layout(theme = Theme.Sport)
        val last = first.copy(theme = Theme.Elegant)
        client.edited(remote, Layout(), first)
        remote.mutation = { SyncReply(409) }
        client.reconnect(remote.device, remote)
        client.edited(remote, first, last)
        val restart = remote.client()
        restart.reconnect(remote.device, remote)
        assertEquals(1, remote.changes.size)
        assertEquals(2, restart.refresh(remote.device).category().pending)
        remote.pull = { page(RemoteRecord("default", 8, appearance().value, listOf(appearance(Theme.Simple).value))) }
        val edits = restart.pull(target).category().localPending
        assertEquals(listOf("Sport", "Elegant"), edits.map { it.value!!.getString("theme") })
        for (invalid in listOf(edits.take(1), edits.drop(1), edits.reversed()))
            assertEquals(2, restart.resolve(target, "default", 0, 8, invalid).category().pending)
        assertEquals(1, remote.changes.size)
        remote.mutation = { ack(9) }
        assertEquals(0, restart.resolve(target, "default", 0, 8, edits).category().pending)
        assertEquals(2, remote.changes.size)
        assertTrue(remote.changes.last().getBoolean("resolve"))
    }

    @Test fun oldQueuesHaveNoAgreementAndInvalidSettingsCannotCreateOne() {
        val row = RemoteRecord("default", 7, appearance().value)
        val legacy = Cache(version = 2, enabled = true, records = mapOf("default" to row)).encode()
        assertFalse(JSONObject(legacy).has("agreed"))
        assertNull(Cache.read(target, legacy).agreed)
        for (bad in listOf(
            RemoteRecord("default", 8, row.value),
            RemoteRecord("default", 7, row.value, listOf(null)),
            RemoteRecord("default", 7, row.value!!.snapshot().put("pin", "private"))
        )) {
            val malformed = JSONObject(legacy).put("agreed", bad.encode())
            assertThrows(IllegalArgumentException::class.java) { Cache.read(target, malformed.toString()) }
        }
    }

    @Test fun automaticPermissionIsNeverInferredForLegacyCachesOrOtherCategories() = runBlocking<Unit> {
        val original = JSONObject(Cache(version = 2, enabled = true).encode())
        original.remove("automatic")
        original.remove("receiving")
        assertFalse(Cache.read(target, original.toString()).receiving)
        original.put("receiving", true)
        assertThrows(IllegalArgumentException::class.java) { Cache.read(target, original.toString()) }
        original.remove("receiving")
        assertFalse(Cache.read(target, original.toString()).automatic)
        original.put("automatic", true)
        for (kind in Category.entries.filterNot { it.supportsAutomatic }) {
            assertThrows(IllegalArgumentException::class.java) { Cache.read(kind, original.toString()) }
            val client = Panel(kind).connected()
            assertFalse(client.enableAutomatic(kind).categories.getValue(kind).automatic)
        }
        val invalid = appearance().value!!.put("navigator", "local")
        original.put("edit", JSONObject().put("baseRevision", 0).put("value", invalid))
        assertThrows(IllegalArgumentException::class.java) { Cache.read(target, original.toString()) }
    }

    @Test fun detachingDuringCredentialLookupCannotQueueForTheNextDriver() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        client.enableAutomatic(target)
        client.detach()
        val change = LayoutChange(Layout(), Layout(theme = Theme.Simple))
        client.capture(change) {
            client.detach()
            remote.device
        }
        remote.client().reconnect(remote.device, remote)
        assertTrue(remote.changes.isEmpty())
        assertEquals(0, client.refresh(remote.device).category().pending)
    }

    @Test fun offlineRestartShowsOnlyLocalStatusAndAllowsWithdrawalBeforeTheNetworkReturns() = runBlocking {
        val remote = Panel()
        remote.pending()
        remote.offline = true
        val client = remote.client()
        val status = client.refresh(remote.device)
        assertEquals(remote.device, status.deviceId)
        assertNull(status.accountId)
        assertTrue(status.category().enabled)
        assertEquals(1, status.category().pending)
        assertTrue(status.category().localPending.isEmpty())
        assertTrue(status.category().records.isEmpty())
        val visits = remote.visits
        client.retry(target)
        client.pull(target)
        client.consent(Category.Controls, true)
        client.consent(target, false, erase = true)
        val off = client.consent(target, false)
        assertEquals(visits, remote.visits)
        assertFalse(off.category().enabled)
        assertEquals(ConsentChange(false, false), off.category().pendingConsent)
        client.detach()
        remote.offline = false
        remote.clock += 5_000
        val restarted = remote.client()
        assertNull(restarted.reconnect(remote.device, remote))
        assertEquals(visits, remote.visits)
        assertEquals(remote.account, restarted.refresh(remote.device).accountId)
        assertNull(restarted.retry(target).category().pendingConsent)
        assertFalse(remote.enabled)
        assertEquals(1, remote.changes.size)
    }

    @Test fun offlineStatusDoesNotReviveARevokedOrUnrelatedRegistration() = runBlocking {
        val remote = Panel()
        remote.pending()
        val client = remote.client()
        remote.offline = true
        assertNull(client.refresh(UUID.randomUUID()).deviceId)
        assertEquals(remote.device, client.refresh(remote.device).deviceId)
        remote.offline = false
        remote.revoked = true
        assertNull(client.refresh(remote.device).deviceId)
        assertNull(client.retry(target).deviceId)
    }

    @Test fun offlineRefreshHidesAReviewedRecordUntilRegistrationIsCheckedAgain() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        remote.pull = { page(RemoteRecord("default", 2, appearance().value)) }
        assertEquals(target, client.pull(target).loaded)
        remote.offline = true
        val saved = client.refresh(remote.device)
        assertTrue(saved.localOnly)
        assertNull(saved.loaded)
        assertTrue(saved.category().records.isEmpty())
        assertEquals(0L, saved.limitBytes)
        remote.offline = false
        val online = client.refresh(remote.device)
        assertFalse(online.localOnly)
        assertNull(online.loaded)
        assertEquals(2L, online.category().records.single().revision)
    }

    @Test fun permissionDenialClosesAnExistingOfflineView() = runBlocking {
        val remote = Panel()
        remote.pending()
        var response = 503
        val client = BackupClient(remote, SyncTransport { _, _, _ -> SyncReply(response) })
        assertTrue(client.refresh(remote.device).localOnly)
        response = 403
        assertNull(client.refresh(remote.device).deviceId)
    }

    @Test fun onlyNetworkFailuresCanOpenTheOfflineViewWhenLinkAccessThrows() = runBlocking {
        val remote = Panel()
        remote.pending()
        var reason = LinkProblem.Offline
        val client = BackupClient(remote, SyncTransport { _, _, _ -> throw LinkFailure(reason) })
        for (problem in LinkProblem.entries.filterNot { it == LinkProblem.Offline }) {
            reason = LinkProblem.Offline
            assertTrue(client.refresh(remote.device).localOnly)
            reason = problem
            assertNull(client.refresh(remote.device).deviceId)
            assertNull(client.retry(target).deviceId)
        }
        assertEquals(1, remote.client().refresh(remote.device).category().pending)
    }

    @Test fun aFailedCredentialReadClosesThePriorPageWithoutLosingTheQueue() = runBlocking {
        val remote = Panel()
        remote.pending()
        val client = remote.client()
        assertEquals(1, client.refreshLinked { remote.device }.category().pending)
        val expired = client.refreshLinked { throw LinkFailure(LinkProblem.UnlockRequired) }
        assertNull(expired.deviceId)
        assertTrue(expired.category().localPending.isEmpty())
        assertNull(client.retry(target).deviceId)
        assertEquals(1, client.refreshLinked { remote.device }.category().pending)
        assertNull(client.refreshLinked { null }.deviceId)
    }

    @Test fun leavingDuringWithdrawalDiscardsTheQueueButDoesNotSendConsentOffScreen() = runBlocking {
        val remote = Panel()
        remote.pending()
        remote.clock += 1_000
        val client = remote.client()
        client.refresh(remote.device)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        remote.pull = {
            started.complete(Unit)
            try { awaitCancellation() } finally { withContext(NonCancellable) { release.await() } }
        }
        val busy = async { client.pull(target) }
        withTimeout(5_000) {
            started.await()
            val stop = async(start = CoroutineStart.UNDISPATCHED) { client.consent(target, false) }
            stop.cancel()
            client.detach()
            val replacement = async(start = CoroutineStart.UNDISPATCHED) {
                remote.client().reconnect(remote.device, remote)
            }
            release.complete(Unit)
            stop.join()
            busy.join()
            replacement.await()
        }
        val restart = remote.client()
        restart.reconnect(remote.device, remote)
        assertEquals(1, remote.changes.size)
        assertEquals(1, remote.consents.size)
        val local = restart.refresh(remote.device).category()
        assertFalse(local.enabled)
        assertEquals(ConsentChange(false, false), local.pendingConsent)
    }

    @Test fun failingToSaveWithdrawalCannotLeaveAnOldQueueReadyToReplay() = runBlocking {
        val remote = Panel()
        remote.pending()
        val client = remote.client()
        client.refresh(remote.device)
        remote.storageFail = true
        assertNull(client.consent(target, false).accountId)
        client.detach()
        remote.storageFail = false
        remote.clock += 1_000
        val restart = remote.client()
        restart.reconnect(remote.device, remote)
        assertEquals(1, remote.changes.size)
        assertFalse(restart.refresh(remote.device).category().enabled)
    }

    @Test fun readOnlyStorageDefersTheDiscardAcrossCockpitReplacements() = runBlocking {
        val remote = Panel()
        remote.pending()
        val client = remote.client()
        client.refresh(remote.device)
        remote.storageFail = true
        remote.discardFail = true
        assertNull(client.consent(target, false).accountId)
        client.detach()
        remote.clock += 1_000
        val before = remote.visits
        val failed = runCatching { remote.client().reconnect(remote.device, remote) }
        assertTrue(failed.exceptionOrNull() is IOException)
        remote.storageFail = false
        remote.discardFail = false
        remote.client().reconnect(remote.device, remote)
        assertEquals(before, remote.visits)
        assertEquals(1, remote.changes.size)
        assertFalse(remote.client().refresh(remote.device).category().enabled)
    }

    @Test fun automaticConflictsBlockUntilReviewWithoutFetchingOtherPrivateRecords() = runBlocking {
        for (response in listOf(SyncReply(409), ack(7, "conflict"))) {
            val remote = Panel()
            val body = remote.pending()
            remote.clock += 1_000
            remote.mutation = { response }
            remote.pull = { throw AssertionError("No automatic pull") }
            val client = remote.client()
            client.reconnect(remote.device, remote)
            val calls = remote.visits
            client.reconnect(remote.device, remote)
            assertEquals(calls, remote.visits)
            assertEquals(listOf(body, body), remote.changes.map { it.toString() })
            val state = client.refresh(remote.device).category()
            assertEquals(1, state.pending)
            assertTrue(state.blocked)
            remote.offline = true
            assertTrue(client.pull(target).category().blocked)
            remote.offline = false
            client.detach()
            remote.clock += 5_000
            client.reconnect(remote.device, remote)
            assertEquals(2, remote.changes.size)
        }
    }

    @Test fun clockRollbackInOneCategoryCannotShortenAnotherCategoryBackoff() = runBlocking {
        val remote = Panel()
        remote.pending()
        val binding = Binding(remote.account, remote.device)
        val cache = Cache.read(target, remote.read(binding, target))
        val other = Category.Controls
        val item = cache.mutations.single().snapshot().put("category", other.key)
            .put("value", PortableSettings.controls(Layout()).value)
        remote.write(binding, target, cache.copy(retryAt = remote.clock + 5_000).encode())
        remote.write(binding, other, cache.copy(mutations = listOf(item), retryAt = remote.clock + 300_000).encode())
        val calls = remote.visits
        assertEquals(5_000L, remote.client().reconnect(remote.device, remote))
        assertEquals(calls, remote.visits)
    }

    @Test fun aNewOfflineUploadInvalidatesTheSameClientsEmptyQueueHint() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        client.detach()
        client.reconnect(remote.device, remote)
        client.refresh(remote.device)
        remote.offline = true
        client.upload(target, listOf(appearance()))
        remote.offline = false
        client.detach()
        remote.clock += 1_000
        client.reconnect(remote.device, remote)
        assertEquals(1, remote.changes.size)
    }

    @Test fun durableQueueLookupRejectsAmbiguousAccountsAndStrayFiles() {
        val saved = Binding(UUID.randomUUID(), UUID.randomUUID())
        val file = "${saved.account}.${saved.device}.appearance"
        assertEquals(saved, savedBinding(saved.device, listOf("$file.bak")))
        assertEquals(saved, savedBinding(saved.device, listOf(file, "$file.bak")))
        assertNull(savedBinding(UUID.randomUUID(), listOf(file)))
        assertNull(savedBinding(saved.device, listOf("$file.new", "$file.bak.bak", file + "unknown")))
        assertNull(savedBinding(saved.device, listOf(file, "${UUID.randomUUID()}.${saved.device}.scenes")))
    }

    @Test fun fullDailyMeterStillPermitsReceiptRecoveryUntilThisIdIsRefused() = runBlocking {
        val remote = Panel()
        val body = remote.pending()
        remote.dailyWrites = JSONObject().put("used", 3).put("limit", 3).put("resetAtMs", DAY_MS)
        remote.clock += 1_000
        remote.mutation = { SyncReply(429, retryAfterMs = DAY_MS) }
        val client = remote.client()
        client.reconnect(remote.device, remote)
        assertEquals(listOf(body, body), remote.changes.map { it.toString() })
        val visits = remote.visits
        assertNull(client.reconnect(remote.device, remote))
        assertEquals(visits, remote.visits)
        val blocked = client.refresh(remote.device).category()
        assertTrue(blocked.blocked)
        assertEquals(DAY_MS, blocked.retryAt)
    }

    private suspend fun Panel.pending(): String {
        val client = connected()
        mutation = { throw IOException() }
        assertEquals(1, client.upload(target, listOf(appearance())).category().pending)
        client.detach()
        mutation = { ack(7) }
        return changes.single().toString()
    }

    @Test fun reconnectWaitsForBackoffThenRetriesTheExactSavedUploadOnce() = runBlocking {
        val remote = Panel()
        val body = remote.pending()
        val calls = remote.visits
        val client = remote.client()
        assertEquals(1_000L, client.reconnect(remote.device, remote))
        assertEquals(calls, remote.visits)
        remote.clock += 1_000
        assertNull(client.reconnect(remote.device, remote))
        assertEquals(listOf(body, body), remote.changes.map { it.toString() })
        val completed = remote.visits
        assertNull(client.reconnect(remote.device, remote))
        assertEquals(completed, remote.visits)
        // A reconnect must not leave an interactive session open.
        assertNull(client.upload(target, listOf(appearance(Theme.Modern))).accountId)
        assertEquals(0, client.refresh(remote.device).category().pending)
    }

    @Test fun reconnectNeverResumesConsentOrErasureOrInterruptsTheBackupPage() = runBlocking {
        val remote = Panel()
        val client = remote.connected()
        remote.offline = true
        client.upload(target, listOf(appearance()))
        remote.offline = false
        remote.clock += 1_000
        client.reconnect(remote.device, remote)
        assertTrue(remote.changes.isEmpty())
        remote.offline = true
        client.consent(target, false, erase = true)
        client.detach()
        remote.offline = false
        remote.clock += 2_000
        val calls = remote.visits
        client.reconnect(remote.device, remote)
        assertEquals(calls, remote.visits)
        assertEquals(1, remote.consents.size)
        assertTrue(client.refresh(remote.device).category().pendingConsent!!.erase)
    }

    @Test fun reconnectRequiresCurrentConsentDeviceAccountAndServiceAvailability() = runBlocking {
        for (reason in listOf("expired", "account", "device", "withdrawn", "replaced", "paused")) {
            val remote = Panel()
            remote.pending()
            remote.clock += 1_000
            when (reason) {
                "expired" -> remote.revoked = true
                "account" -> remote.account = UUID.randomUUID()
                "withdrawn" -> remote.enabled = false
                "replaced" -> remote.version++
                "paused" -> remote.paused = true
            }
            val id = if (reason == "device") UUID.randomUUID() else remote.device
            remote.client().reconnect(id, remote)
            assertEquals(reason, 1, remote.changes.size)
        }
    }

    @Test fun reconnectStopsOnBlockedOrConflictingChangesAndPreservesLocalWork() = runBlocking {
        val remote = Panel()
        remote.pending()
        remote.clock += 1_000
        val binding = Binding(remote.account, remote.device)
        val initial = Cache.read(target, remote.read(binding, target))
        val conflict = RemoteRecord("default", 3, appearance().value, listOf(appearance(Theme.Modern).value))
        for (cache in listOf(initial.copy(blocked = true), initial.copy(records = mapOf("default" to conflict)),
            initial.copy(mutations = listOf(initial.mutations.single().snapshot().put("value", JSONObject.NULL))),
            initial.copy(mutations = listOf(initial.mutations.single().snapshot().put("resolve", true))))) {
            remote.write(binding, target, cache.encode())
            val before = remote.visits
            remote.client().reconnect(remote.device, remote)
            assertEquals(before, remote.visits)
            assertEquals(cache.encode(), remote.read(binding, target))
        }
    }

    @Test fun interruptedReconnectDetachesWithoutStealingANewSession() = runBlocking {
        val remote = Panel()
        remote.pending()
        remote.clock += 1_000
        val client = remote.client()
        val started = CompletableDeferred<Unit>()
        remote.mutation = { started.complete(Unit); awaitCancellation() }
        val retry = async { client.reconnect(remote.device, remote) }
        withTimeout(5_000) { started.await() }
        client.detach()
        val next = withTimeout(5_000) { client.refresh(remote.device) }
        retry.join()
        assertEquals(1, next.category().pending)
        assertEquals(remote.account, next.accountId)
        assertEquals(2, remote.changes.size)
    }

    @Test fun reconnectDoesNotBypassTransientOrPermanentFailures() = runBlocking {
        val remote = Panel()
        remote.pending()
        remote.clock += 1_000
        val client = remote.client()
        remote.mutation = { SyncReply(503) }
        client.reconnect(remote.device, remote)
        assertEquals(2_000L, client.reconnect(remote.device, remote))
        remote.clock += 2_000
        remote.mutation = { SyncReply(422) }
        client.reconnect(remote.device, remote)
        assertNull(client.reconnect(remote.device, remote))
        assertEquals(3, remote.changes.size)
        assertTrue(client.refresh(remote.device).category().blocked)
    }

    @Test fun registrationAndLocalSelectionRequiredEvenForAnExistingRemoteGrant() = runBlocking {
        val remote = Panel()
        val sync = remote.client()
        sync.upload(target, listOf(appearance()))
        sync.consent(target, true)
        sync.retry(target)
        assertEquals(0, remote.visits)
        remote.enabled = true
        remote.version = 10
        assertFalse(sync.refresh(remote.device).category().enabled)
        sync.upload(target, listOf(appearance()))
        sync.pull(target)
        assertEquals(1, remote.visits)
        assertTrue(sync.consent(target, true).category().enabled)
        assertFalse(sync.refresh(UUID.randomUUID()).category().enabled)
        assertTrue(remote.changes.isEmpty())
    }

    @Test fun changedAccountOrRevokedRegistrationCannotReceiveMutations() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.account = UUID.randomUUID()
        assertNull(sync.upload(target, listOf(appearance())).accountId)
        assertFalse(sync.refresh(remote.device).category().enabled)
        assertTrue(sync.consent(target, true).category().enabled)
        remote.revoked = true
        assertNull(sync.upload(target, listOf(appearance())).deviceId)
        val calls = remote.visits
        sync.retry(target)
        assertEquals(calls, remote.visits)
        assertTrue(remote.changes.isEmpty())
    }

    @Test fun lostReceiptAfterRestartReplaysIdenticalBodyAndAckSkipsDuplicates() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.mutation = { throw IOException() }
        val item = appearance()
        val pending = sync.upload(target, listOf(item)).category()
        assertEquals(1, pending.pending)
        assertTrue(pending.retryAt > remote.clock)
        pending.localPending.single().value!!.put("theme", "Sport")
        val restart = remote.client()
        restart.refresh(remote.device)
        restart.retry(target)
        assertEquals(1, remote.changes.size)
        remote.clock += 5000
        remote.mutation = { ack(5) }
        val done = restart.retry(target)
        assertEquals(0, done.category().pending)
        assertEquals(5L, done.category().records.single().revision)
        assertEquals(remote.changes[0].toString(), remote.changes[1].toString())
        restart.upload(target, listOf(item))
        assertEquals(2, remote.changes.size)
        restart.upload(target, listOf(Portable("default", null)))
        assertEquals(5L, remote.changes.last().getLong("baseRevision"))
        assertTrue(remote.changes.last().isNull("value"))
    }

    @Test fun aDailyLimitSurvivesRestartAndReplaysTheSameMutationAtMidnightUtc() = runBlocking {
        val remote = Panel()
        val reset = 86_400_000L
        remote.dailyWrites = JSONObject().put("used", 5999).put("limit", 6000).put("resetAtMs", reset)
        val sync = remote.connected()
        remote.mutation = { SyncReply(429, retryAfterMs = reset) }
        val denied = sync.upload(target, listOf(appearance()))
        assertEquals(reset, denied.category().retryAt)
        assertTrue(denied.message.contains("1970-01-02 00:00 UTC"))
        assertEquals(6000L, denied.dailyWrites!!.used)
        assertEquals(90L, denied.freeBytes)
        val id = remote.changes.single().getString("mutationId")
        remote.dailyWrites!!.put("used", 6000)
        val restarted = remote.client()
        restarted.refresh(remote.device)
        remote.clock += 300_000
        assertEquals(1, restarted.retry(target).category().pending)
        assertEquals(reset, restarted.upload(target, listOf(appearance())).category().retryAt)
        assertEquals(1, remote.changes.size)
        remote.clock = reset
        remote.dailyWrites!!.put("used", 0).put("resetAtMs", 2 * reset)
        remote.mutation = { ack(5) }
        val done = restarted.retry(target)
        assertEquals(0, done.category().pending)
        assertEquals(2, remote.changes.size)
        assertEquals(id, remote.changes.last().getString("mutationId"))
    }

    @Test fun dailyUsageAllowsLostReceiptsAndNeverBlocksWithdrawal() = runBlocking {
        val remote = Panel()
        val reset = 86_400_000L
        val sync = remote.connected()
        remote.mutation = { throw IOException() }
        assertEquals(1, sync.upload(target, listOf(appearance())).category().pending)
        remote.dailyWrites = JSONObject().put("used", 6000).put("limit", 6000).put("resetAtMs", reset)
        remote.clock += 5000
        remote.mutation = { ack(4) }
        assertEquals(0, sync.retry(target).category().pending)
        assertEquals(remote.changes.first().toString(), remote.changes.last().toString())
        remote.mutation = { SyncReply(429, retryAfterMs = reset) }
        assertEquals(reset, sync.upload(target, listOf(appearance(Theme.Sport))).category().retryAt)
        assertFalse(sync.consent(target, false).category().enabled)
        assertFalse(remote.consents.last().getBoolean("enabled"))
    }

    @Test fun failedCloudReviewCannotShortenTheWriteWindowOrPreventRevocation() = runBlocking {
        val remote = Panel()
        val reset = 86_400_000L
        remote.dailyWrites = JSONObject().put("used", 6000).put("limit", 6000).put("resetAtMs", reset)
        val sync = remote.connected()
        remote.mutation = { SyncReply(429, retryAfterMs = reset) }
        assertEquals(reset, sync.upload(target, listOf(appearance())).category().retryAt)
        remote.offline = true
        assertEquals(reset, sync.pull(target).category().retryAt)
        remote.clock += 5000
        remote.offline = false
        remote.pull = { SyncReply(503) }
        assertEquals(reset, sync.pull(target).category().retryAt)
        remote.clock += 5000
        assertEquals(1, sync.retry(target).category().pending)
        assertEquals(1, remote.changes.size)
        remote.pull = { SyncReply(403) }
        val revoked = sync.pull(target).category()
        assertFalse(revoked.enabled)
        assertEquals(0, revoked.pending)
        assertEquals(0L, revoked.retryAt)
    }

    @Test fun anUnverifiedRetryDateCannotExtendTheNormalBackoff() = runBlocking {
        val remote = Panel()
        remote.dailyWrites = JSONObject().put("used", 3).put("limit", 6000).put("resetAtMs", 86_400_000L)
        val sync = remote.connected()
        remote.mutation = { SyncReply(429, retryAfterMs = Long.MAX_VALUE) }
        val denied = sync.upload(target, listOf(appearance()))
        assertEquals(remote.clock + 1000, denied.category().retryAt)
        assertEquals(3L, denied.dailyWrites!!.used)
        remote.dailyWrites = null
        assertNull(sync.refresh(remote.device).dailyWrites)
    }

    @Test fun versionChangeDropsQueueAndRequiresOptIn() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.mutation = { SyncReply(429) }
        assertTrue(sync.upload(target, listOf(appearance())).category().blocked)
        remote.clock += 2000
        remote.version++
        val after = sync.retry(target).category()
        assertFalse(after.enabled)
        assertEquals(0, after.pending)
        sync.consent(target, true)
        sync.retry(target)
        assertEquals(1, remote.changes.size)
    }

    @Test fun consentRetryKeepsItsExactIntentAndNeverRestoresDiscardedQueue() = runBlocking {
        for (change in listOf(ConsentChange(true, false), ConsentChange(false, false), ConsentChange(false, true))) {
            val remote = Panel()
            val sync = remote.client()
            sync.refresh(remote.device)
            if (!change.enabled) sync.consent(target, true)
            remote.offline = true
            if (!change.enabled) assertEquals(1, sync.upload(target, listOf(appearance())).category().pending)
            val stopped = sync.consent(target, change.enabled, change.erase).category()
            assertEquals(change, stopped.pendingConsent)
            assertFalse(stopped.enabled)
            assertEquals(0, stopped.pending)
            remote.offline = false
            remote.clock += 5000
            val restart = remote.client()
            assertEquals(change, restart.refresh(remote.device).category().pendingConsent)
            assertNull(restart.retry(target).category().pendingConsent)
            assertEquals(change.enabled, remote.consents.last().getBoolean("enabled"))
            assertEquals(change.erase, remote.consents.last().getBoolean("erase"))
            assertTrue(remote.changes.isEmpty())
        }
    }

    @Test fun offlineStopSurvivesALostGrantReceiptWithoutAutomaticPermissionChanges() = runBlocking {
        val remote = Panel()
        val binding = Binding(remote.account, remote.device)
        remote.write(binding, target, Cache(pendingConsent = ConsentChange(true, false)).encode())
        remote.enabled = true
        remote.version = 1
        remote.offline = true
        val client = remote.client()
        assertTrue(client.refresh(remote.device).localOnly)
        val stop = ConsentChange(false, false)
        assertEquals(stop, client.consent(target, false).category().pendingConsent)
        client.detach()
        remote.offline = false
        val restart = remote.client()
        assertNull(restart.reconnect(remote.device, remote))
        assertEquals(stop, restart.refresh(remote.device).category().pendingConsent)
        assertTrue(remote.consents.isEmpty())
        assertTrue(remote.enabled)
        assertNull(restart.retry(target).category().pendingConsent)
        assertFalse(remote.enabled)
        assertFalse(remote.consents.single().getBoolean("erase"))
    }

    @Test fun stopImmediatelyCancelsInFlightPull() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        val started = CompletableDeferred<Unit>()
        remote.pull = { started.complete(Unit); awaitCancellation() }
        val loading = async { sync.pull(target) }
        withTimeout(3000) {
            started.await()
            assertFalse(sync.consent(target, false).category().enabled)
            assertNull(loading.await().loaded)
        }
        assertFalse(remote.enabled)
    }

    @Test fun partialOrInvalidPagesNeverMarkLoadedAndResumeFromLastGoodPage() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        val first = RemoteRecord("default", 3, appearance().value)
        remote.pull = { if (it.getLong("cursor") == 0L) page(first, true) else SyncReply(503) }
        assertNull(sync.pull(target).loaded)
        val restart = remote.client()
        assertNull(restart.refresh(remote.device).loaded)
        remote.pull = {
            assertEquals(3L, it.getLong("cursor"))
            page(RemoteRecord("default", 4, appearance().value!!.put("secret", "x")))
        }
        assertNull(restart.pull(target).loaded)
        remote.pull = {
            assertEquals(3L, it.getLong("cursor"))
            page(RemoteRecord("default", 5, null))
        }
        val done = restart.pull(target)
        assertEquals(target, done.loaded)
        assertNull(done.category().records.single().value)
        assertNull(restart.refresh(remote.device).loaded)
    }

    @Test fun staleEditAndAcceptedConflictBothRequireExplicitWinnerAtLatestRevision() = runBlocking {
        for (accepted in listOf(false, true)) {
            val remote = Panel()
            val sync = remote.connected()
            remote.mutation = { if (accepted) ack(8, "conflict") else SyncReply(409) }
            remote.pull = { page(RemoteRecord("default", 9, appearance().value, listOf(null, appearance(Theme.Sport).value))) }
            val conflict = sync.upload(target, listOf(appearance(Theme.Sport)))
            assertNull(conflict.loaded)
            assertTrue(conflict.category().conflicting)
            assertEquals(if (accepted) 0 else 1, conflict.category().pending)
            sync.resolve(target, "default", 1, 8L)
            assertEquals(1, remote.changes.size)
            remote.mutation = { ack(10) }
            val final = sync.resolve(target, "default", 1, 9L)
            assertFalse(final.category().conflicting)
            assertEquals(0, final.category().pending)
            val body = remote.changes.last()
            assertTrue(body.getBoolean("resolve"))
            assertTrue(body.isNull("value"))
            assertEquals(9L, body.getLong("baseRevision"))
            assertNotEquals(remote.changes.first().getString("mutationId"), body.getString("mutationId"))
        }
    }

    @Test fun aFullCloudConflictCannotSilentlyReplaceAnOfflineEditAfterRestart() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.offline = true
        val pending = sync.upload(target, listOf(appearance(Theme.Sport)))
        assertEquals(1, pending.category().pending)
        remote.clock += 10000
        remote.offline = false
        val restarted = remote.client()
        restarted.refresh(remote.device)
        remote.mutation = { SyncReply(409) }
        val options = listOf(Theme.Modern, Theme.Simple, Theme.Futuristic, Theme.Elegant)
        remote.pull = { page(RemoteRecord("default", 9, appearance().value, options.map { appearance(it).value })) }
        restarted.retry(target)
        val original = remote.changes.single().getString("mutationId")
        remote.mutation = { ack(10) }
        val blocked = restarted.resolve(target, "default", 1, 9L)
        assertEquals(1, remote.changes.size)
        assertEquals("Sport", blocked.category().localPending.single().value!!.getString("theme"))
        val persisted = Cache.read(target, remote.read(Binding(remote.account, remote.device), target))
        assertEquals(original, persisted.mutations.single().getString("mutationId"))
        val reviewed = blocked.category().localPending.single()
        for (other in listOf(appearance(Theme.Clean), Portable("another", reviewed.value), Portable("default", null))) {
            restarted.resolve(target, "default", 1, 9L, discardPending = listOf(other))
        }
        restarted.resolve(target, "default", 1, discardPending = listOf(reviewed))
        assertEquals(1, remote.changes.size)
        val done = restarted.resolve(target, "default", 1, 9L, discardPending = listOf(reviewed))
        assertEquals(0, done.category().pending)
        assertEquals("Modern", done.category().records.single().value!!.getString("theme"))
        assertTrue(remote.changes.last().getBoolean("resolve"))
    }

    @Test fun anUnsentDeletionNeedsExplicitReviewEvenThoughItsPayloadIsNull() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.pull = { page(RemoteRecord("default", 5, appearance().value)) }
        sync.pull(target)
        remote.mutation = { SyncReply(409) }
        remote.pull = { page(RemoteRecord("default", 7, appearance().value, listOf(appearance(Theme.Sport).value))) }
        sync.upload(target, listOf(Portable("default", null)))
        remote.mutation = { ack(8) }
        val review = sync.resolve(target, "default", 0, 7L).category().localPending.single()
        assertNull(review.value)
        sync.resolve(target, "default", 0, 6L, discardPending = listOf(review))
        assertEquals(1, remote.changes.size)
        val done = sync.resolve(target, "default", 0, 7L, discardPending = listOf(review))
        assertEquals(0, done.category().pending)
        assertEquals(2, remote.changes.size)
    }

    @Test fun competingResolutionRetiresOnlyAProvenObsoleteChoice() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.pull = { page(RemoteRecord("default", 5, appearance().value, listOf(null))) }
        assertTrue(sync.pull(target).category().conflicting)
        remote.mutation = { SyncReply(409) }
        // A failed refresh cannot prove that this choice is obsolete.
        remote.pull = { SyncReply(503) }
        val pending = sync.resolve(target, "default", 1, 5L)
        assertEquals(1, pending.category().pending)
        remote.clock += 10000
        remote.pull = { page(RemoteRecord("default", 6, appearance(Theme.Sport).value)) }
        val result = sync.retry(target)
        assertEquals(0, result.category().pending)
        assertFalse(result.category().blocked)
        assertFalse(result.category().conflicting)
        assertNull(result.loaded)
        assertTrue(result.message.contains("Review"))
        val restarted = remote.client().refresh(remote.device)
        assertEquals(0, restarted.category().pending)
        assertEquals("Sport", restarted.category().records.single().value!!.getString("theme"))
        assertEquals(2, remote.changes.size)
    }

    @Test fun retryRecoversFromClockRollbackForEditsAndWithdrawal() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.clock = 1_000_000
        remote.offline = true
        assertEquals(1, sync.upload(target, listOf(appearance())).category().pending)
        remote.offline = false
        remote.clock = 1_000
        assertEquals(0, sync.retry(target).category().pending)
        remote.clock = 1_000_000
        remote.offline = true
        assertNotNull(sync.consent(target, false, true).category().pendingConsent)
        remote.clock = 1_000
        remote.offline = false
        assertNull(sync.retry(target).category().pendingConsent)
        assertTrue(remote.consents.last().getBoolean("erase"))
    }

    @Test fun resolutionGetsAheadOfAnUnrelatedBlockedChange() = runBlocking {
        val category = Category.Scenes
        val remote = Panel(category)
        val sync = remote.connected()
        val first = DriveScene("First", theme = Theme.Clean)
        val second = DriveScene("Second", theme = Theme.Sport)
        val records = PortableSettings.scenes(SceneBook(custom = listOf(first, second)))
        remote.mutation = { if (it.getBoolean("resolve")) ack(11) else SyncReply(409) }
        remote.pull = { page(RemoteRecord(second.id, 10, records.last().value, listOf(null))) }
        sync.upload(category, records)
        val firstMutation = remote.changes.first().getString("mutationId")
        val result = sync.resolve(category, second.id, 0, 10)
        assertEquals(second.id, remote.changes[1].getString("recordId"))
        assertTrue(remote.changes[1].getBoolean("resolve"))
        assertEquals(first.id, result.categories.getValue(category).localPending.single().id)
        assertEquals(firstMutation, remote.changes.last().getString("mutationId"))
    }

    @Test fun editorAndBackupAgreeOnSceneNamesAndKeepOldNamesEditable() {
        for (name in listOf("Spin Class", "Aspin Hill", "Task-1", "Heyjude", "Work & Home/50%_mix")) {
            val book = SceneBook().save(DriveScene(name, theme = Theme.Clean))
            assertEquals(name, PortableSettings.scenes(book).single().value!!.getString("name"))
        }
        for (name in listOf("sk-Example", "Vpx_secret", "API key", "Only 1234567", "🔑")) {
            val scene = DriveScene(name, theme = Theme.Clean)
            assertThrows(IllegalArgumentException::class.java) { SceneBook().save(scene) }
            val legacy = SceneBook.decode(SceneBook(listOf(scene)).encode())
            assertEquals(scene, legacy.custom.single())
            assertThrows(IllegalArgumentException::class.java) { PortableSettings.scenes(legacy) }
            assertEquals("Travel", legacy.save(scene.copy(name = "Travel")).custom.single().name)
        }
        assertFalse(portableName("A/B", 80))
    }

    @Test fun aRemoteWinnerDoesNotDiscardUnrelatedPendingScenes() = runBlocking {
        val category = Category.Scenes
        val remote = Panel(category)
        val sync = remote.connected()
        val first = DriveScene("First", theme = Theme.Clean)
        val second = DriveScene("Second", theme = Theme.Sport)
        val records = PortableSettings.scenes(SceneBook(custom = listOf(first, second)))
        remote.mutation = { SyncReply(409) }
        remote.pull = { page(RemoteRecord(first.id, 10, records.first().value, listOf(null))) }
        sync.upload(category, records)
        remote.pull = { page(RemoteRecord(first.id, 11, null)) }
        val result = sync.resolve(category, first.id, 0, 10)
        assertEquals(second.id, result.categories.getValue(category).localPending.single().id)
        remote.mutation = { ack(12) }
        val retried = sync.retry(category)
        assertEquals(0, retried.categories.getValue(category).pending)
        assertEquals(second.id, remote.changes.last().getString("recordId"))
    }

    @Test fun protectedStateFailurePreventsDispatchAndCiphertextIsBoundToNamespace() = runBlocking {
        val remote = Panel()
        val sync = remote.connected()
        remote.storageFail = true
        assertNull(sync.upload(target, listOf(appearance())).accountId)
        assertTrue(remote.changes.isEmpty())
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val bytes = protectSnapshot(key, "a", "sample")
        assertEquals("sample", openSnapshot(key, "a", bytes))
        assertTrue(runCatching { openSnapshot(key, "b", bytes) }.isFailure)
        bytes[13] = (bytes[13].toInt() xor 1).toByte()
        assertTrue(runCatching { openSnapshot(key, "a", bytes) }.isFailure)
    }
    @Test fun restorePortableSubsetsWithoutExportingLocalPinsAppsOrPresets() {
        val source = Layout(Theme.Elegant, LightMode.Night, true, true, Dock.entries.reversed(),
            listOf("private.pin"), "private.app", 70)
        val display = PortableSettings.appearance(source).value!!
        val controls = PortableSettings.controls(source).value!!
        assertFalse("$display$controls".contains("private"))
        val look = PortableSettings.restoreLayout(target, Layout(), display)
        assertEquals(source.copy(rightDriver = false, miles = false, order = Dock.entries,
            pins = emptyList(), navigator = null), look)
        val configured = PortableSettings.restoreLayout(Category.Controls, look, controls)
        assertEquals(source.copy(pins = emptyList(), navigator = null), configured)
        val scene = DriveScene("Morning", theme = Theme.Clean, preset = "private.preset",
            playlist = "private.library", shortcut = "private.app")
        val existing = SceneBook(listOf(scene, DriveScene("Local", preset = "private.eq")), scene.id)
        val shared = PortableSettings.scenes(existing).single()
        assertFalse(shared.value.toString().contains("private"))
        val copy = RemoteRecord(shared.id, 2, shared.value)
        assertEquals(existing, PortableSettings.restoreScenes(existing, listOf(copy)))
        assertNull(PortableSettings.restoreScenes(SceneBook(), listOf(copy)).custom.single().shortcut)
        assertNull(PortableSettings.restoreScenes(existing, listOf(RemoteRecord(shared.id, 3, null))).scenePin)
        val conflict = RemoteRecord(shared.id, 3, shared.value, listOf(null))
        assertTrue(runCatching { PortableSettings.restoreScenes(existing, listOf(conflict)) }.isFailure)
    }

    @Test fun summariesHaveNoCoordinatesAndLocationCategoriesValidateEverySample() {
        val id = UUID.randomUUID().toString()
        val trip = Summary(id, 5000, 600, 333.0, false, true)
        val summary = PortableSettings.summaries(listOf(trip)).single()
        assertFalse(summary.value!!.has("lat"))
        assertEquals(listOf(trip), PortableSettings.restoreSummaries(emptyList(), listOf(RemoteRecord(id, 1, summary.value))))
        val point = Sample(32.0, 71.0, 10)
        val spot = PortableSettings.places(listOf(SavedPlace(id, "Meet", point))).single()
        assertEquals("Meet", PortableSettings.restorePlaces(emptyList(), listOf(RemoteRecord(id, 1, spot.value))).single().name)
        val track = PortableSettings.tracks(listOf(TrackChunk(id, listOf(point)))).single()
        assertEquals(10L, PortableSettings.restoreTracks(emptyList(), listOf(RemoteRecord(id, 1, track.value)))
            .single().points.single().at)
        val invalid = listOf(listOf(point, Sample(1.0, 1.0, 1)), listOf(Sample(99.0, 0.0, 1)), List(257) { point })
        for (samples in invalid) {
            assertTrue(runCatching { PortableSettings.tracks(listOf(TrackChunk(id, samples))) }.isFailure)
        }
        for (name in listOf("https://invalid.example", "PIN 1234", "sk-test", "Phone 1234567")) {
            assertTrue(runCatching { PortableSettings.places(listOf(SavedPlace(id, name, point))) }.isFailure)
        }
        track.value!!.getJSONArray("points").getJSONObject(0).put("pin", "1234")
        assertTrue(runCatching { validate(Category.Tracks, id, track.value) }.isFailure)
    }
}
