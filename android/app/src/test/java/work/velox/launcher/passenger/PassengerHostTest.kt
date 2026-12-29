package work.velox.launcher.passenger

import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.link.*
import work.velox.launcher.media.Folder
import work.velox.launcher.media.MusicBook
import work.velox.launcher.media.Track

class PassengerHostTest {
    private val track = Track("content://private/a", "root", "Title", "Artist")
    private val book = MusicBook().scanned(Folder("root", "primary", "Local"), listOf(track)).favorite(track.id)
    private val catalog = SharedCatalog(book, book.choices()[1])
    private val session = UUID.randomUUID()
    private val guest = UUID.randomUUID()
    private val request = UUID.randomUUID()
    private val clock = Instant.now()
    private val expires = clock.plusSeconds(20000)
    private val saved = Credential(LinkedPanel(UUID.randomUUID(), expires), "vpx_" + "a".repeat(43))
    private val calls = CopyOnWriteArrayList<String>()
    private var editing = true
    private var trip = true
    private var unlocked = true
    private var noCall = true
    private var elapsed = 0L
    private var decisions = book
    private var cleared = false
    private var storageBlocked = false
    private var playerReady = true
    private var beforeAppend: () -> Unit = {}
    private var tracks = catalog.tracks.single().id
    @Volatile private var status = "pending"
    @Volatile private var revoked = false
    @Volatile private var rejectReceipt = false
    @Volatile private var offlineClose = false
    @Volatile private var rejectGuest = false
    @Volatile private var lockVault = false
    @Volatile private var lostStart = false

    private var awaitSession: CompletableDeferred<Unit>? = null
    private var awaitClosure: CompletableDeferred<Unit>? = null
    private var accessRevoked = false

    private val vault = object : Vault {
        override fun prepare() { if (lockVault) throw LinkFailure(LinkProblem.UnlockRequired) }
        override fun read(): Credential { prepare(); return saved }
        override fun write(credential: Credential) = error("Unexpected write")
        override fun clear() { check(accessRevoked) }
    }

    private val link = PanelLink("https://test.velox.com", Transport { method, path, json, bearer ->
        assertEquals(saved.bearer, bearer)
        val route = path.removePrefix("passenger/sessions")
        calls.add("$method $route")
        if (route.isEmpty()) awaitSession?.await()
        if (method == "DELETE") awaitClosure?.await()
        if (accessRevoked) return@Transport Reply(401)
        val created = JSONObject().put("sessionId", session.toString()).put("expiresAt", expires.toString())
        when {
            route == "" -> if (lostStart) Reply(503) else Reply(201, created)
            route == "/current" -> Reply(200, created)
            method == "DELETE" -> if (offlineClose) Reply(503) else Reply(204)
            route.endsWith("invitations") -> Reply(201, JSONObject().put("token", "b".repeat(43))
                .put("expiresAt", clock.plusSeconds(120).toString()))
            route.endsWith("/guests/$guest") -> {
                if (rejectGuest) Reply(503) else {
                    revoked = json!!.getString("status") == "revoked"
                    Reply(204)
                }
            }
            route.endsWith("/songs/$request") -> {
                if (rejectReceipt) Reply(503) else {
                    status = json!!.getString("status")
                    Reply(204)
                }
            }
            method == "GET" -> {
                val guests = JSONArray()
                val requests = JSONArray()
                if (!revoked) {
                    guests.put(JSONObject().put("requestId", guest.toString())
                        .put("status", "approved").put("label", "Guest 123456"))
                    requests.put(JSONObject().put("id", request.toString()).put("trackId", tracks).put("status", status))
                }
                Reply(200, created.put("guests", guests).put("requests", requests))
            }
            else -> error("Unexpected call")
        }
    }, vault, { clock })

    private fun CoroutineScope.host() = PassengerHost(
        link, this, { trip }, { editing }, { unlocked }, { noCall },
        { id, song, file, active ->
            beforeAppend()
            if (!active()) null else {
                decisions = decisions.decide(id, song, file.takeIf { playerReady })
                if (storageBlocked) null else decisions.outcome(id, song)
            }
        }, { cleared = true }, { elapsed }, { clock }
    )

    private suspend fun waitFor(ready: () -> Boolean) {
        withTimeout(10000L) { while (!ready()) delay(10) }
    }

    @Test fun requiresEditorTripAndDeviceSecurityBeforeMakingANetworkCall() = runBlocking {
        val host = host()
        editing = false
        host.start(catalog)
        editing = true
        trip = false
        host.start(catalog)
        trip = true
        unlocked = false
        host.start(catalog)
        assertEquals(LinkProblem.LockRequired, host.screen.value.problem)
        assertTrue(calls.isEmpty())
    }

    @Test fun activeTripKeepsOnlyQueueAccessAfterVaultTimeoutAndDefersDuringACall() = runBlocking {
        val host = host()
        noCall = false
        host.start(catalog)
        waitFor { host.screen.value.invitation != null && host.screen.value.status != null }
        lockVault = true
        assertTrue(decisions.queue.isEmpty())
        host.invite()
        waitFor { host.screen.value.problem == LinkProblem.UnlockRequired }
        editing = false
        noCall = true
        waitFor { status == "queued" }
        assertEquals(listOf(track.id), decisions.queue)
        host.stop()
        assertTrue(cleared)
        assertNull(host.screen.value.session)
        waitFor { calls.contains("DELETE /$session") }
    }

    @Test fun missingQueueSupportNeverAppends() = runBlocking {
        val host = host()
        playerReady = false
        host.start(catalog)
        waitFor { status == "unavailable" }
        assertTrue(decisions.queue.isEmpty())
        host.stop()
    }

    @Test fun confidentialFileNamesAreNeverAcceptedAsNetworkTrackIds() = runBlocking {
        val host = host()
        tracks = "notInCollection"
        host.start(catalog)
        waitFor { status == "unavailable" }
        assertTrue(decisions.queue.isEmpty())
        host.stop()
    }

    @Test fun neverAcknowledgesUnsavedRequestsAndNeverDuplicatesALostAcknowledgment() = runBlocking {
        val host = host()
        storageBlocked = true
        host.start(catalog)
        waitFor { decisions.queue.isNotEmpty() }
        assertTrue(calls.none { it.contains("/songs/") })
        rejectReceipt = true
        storageBlocked = false
        waitFor { host.screen.value.message.startsWith("Connection") }
        rejectReceipt = false
        waitFor { status == "queued" }
        assertEquals(listOf(track.id), decisions.queue)
        assertEquals(2, calls.count { it.endsWith("/songs/$request") })
        host.stop()
    }

    @Test fun expiryAtFourHoursDuringFileOpenCancelsAppend() = runBlocking {
        val host = host()
        beforeAppend = { elapsed = TimeUnit.HOURS.toMillis(4) }
        host.start(catalog)
        waitFor { calls.contains("DELETE /$session") }
        assertTrue(decisions.queue.isEmpty())
        assertEquals("pending", status)
        assertNull(host.screen.value.invitation)
    }

    @Test fun revocationInvalidatesAnInFlightQueueSnapshot() = runBlocking {
        val host = host()
        beforeAppend = { host.guest(host.screen.value.status!!.guests.single(), false) }
        host.start(catalog)
        waitFor { revoked }
        assertTrue(decisions.queue.isEmpty())
        assertEquals("pending", status)
        host.stop()
    }

    @Test fun failureToRevokeStopsTheSessionInsteadOfResumingTheGuest() = runBlocking {
        val host = host()
        noCall = false
        rejectGuest = true
        host.start(catalog)
        waitFor { host.screen.value.status != null && !host.screen.value.busy }
        host.guest(host.screen.value.status!!.guests.single(), false)
        waitFor { calls.contains("DELETE /$session") }
        assertNull(host.screen.value.session)
        assertTrue(decisions.queue.isEmpty())
    }

    @Test fun uncertainStartCanBeClosedWithoutReplayingRequests() = runBlocking {
        val host = host()
        lostStart = true
        host.start(catalog)
        waitFor { host.screen.value.checkClosure }
        host.recover()
        waitFor { !host.screen.value.busy }
        assertEquals(listOf("POST ", "GET /current", "DELETE /$session"), calls)
        assertTrue(decisions.queue.isEmpty())
    }

    @Test fun tripEndStopsLocallyWhenOfflineAndExposesRemoteCleanup() = runBlocking {
        val host = host()
        offlineClose = true
        beforeAppend = { trip = false }
        host.start(catalog)
        waitFor { host.screen.value.checkClosure }
        assertTrue(decisions.queue.isEmpty())
        assertNull(host.screen.value.session)
        offlineClose = false
        host.recover()
        waitFor { !host.screen.value.busy }
        assertFalse(host.screen.value.checkClosure)
    }

    @Test fun aLateStartStaysBusyUntilTheReturnedSessionHasBeenClosed() = runBlocking {
        val host = host()
        val start = CompletableDeferred<Unit>()
        val close = CompletableDeferred<Unit>()
        awaitSession = start
        awaitClosure = close
        host.start(catalog)
        waitFor { calls.contains("POST ") }
        val release = launch(start = CoroutineStart.UNDISPATCHED) { host.stopAndWait() }
        start.complete(Unit)
        try {
            waitFor { calls.contains("DELETE /$session") }
            assertTrue(cleared)
            assertNull(host.screen.value.session)
            assertTrue(host.screen.value.busy)
            assertTrue(release.isActive)
        } finally { close.complete(Unit) }
        release.join()
        assertFalse(host.screen.value.busy)
        assertEquals(listOf("POST ", "DELETE /$session"), calls)
    }

    @Test fun revokedPanelNoLongerBlocksDriverChangesAfterAnOfflineClose() = runBlocking {
        val host = host()
        host.start(catalog)
        waitFor { host.screen.value.invitation != null }
        offlineClose = true
        host.stopAndWait()
        assertTrue(host.screen.value.checkClosure)
        accessRevoked = true
        host.recover()
        waitFor { !host.screen.value.busy }
        assertFalse(host.screen.value.checkClosure)
        assertNull(host.screen.value.session)
        assertTrue(host.screen.value.message.contains("unlinked"))
    }
}
