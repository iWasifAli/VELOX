package work.velox.launcher.link

import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.common.BitMatrix
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.navigation.ConditionService
import work.velox.launcher.Layout
import work.velox.launcher.Theme
import work.velox.launcher.scenes.LayoutChange
import work.velox.launcher.sync.Panel
import work.velox.launcher.sync.Binding
import work.velox.launcher.sync.Cache
import work.velox.launcher.sync.Category
import work.velox.launcher.navigation.CatalogEntry

class PanelLinkTest {
    private val site = "https://account.velox.test"
    private val invitation = "a".repeat(43)
    private val proof = "b".repeat(43)
    private val device = UUID.randomUUID()
    private val session = UUID.randomUUID()
    private val guest = UUID.randomUUID()
    private val song = UUID.randomUUID()
    private val bearer = "vpx_" + "C".repeat(43)
    private val clock = Instant.parse("2026-12-15T15:15:15Z")
    private var now = clock
    private var nanos = 0L
    private val expiry = clock.plusSeconds(120)
    private val panel = LinkedPanel(device, clock.plusSeconds(3000))
    private var saved: Credential? = null
    private var blocked: LinkProblem? = null
    private var preparations = 0
    private var failedWrite = false
    private var afterWrite: () -> Unit = {}
    private val vault = object : Vault {
        override fun prepare() { preparations++; blocked?.let { fail(it) } }
        override fun read(): Credential? { blocked?.let { fail(it) }; return saved }
        override fun write(credential: Credential) {
            if (failedWrite) fail(LinkProblem.Storage)
            saved = credential
            afterWrite()
        }
        override fun clear() { saved = null }
    }
    private class Call(val path: String, val body: JSONObject?, val auth: String?)
    private val calls = mutableListOf<Call>()
    private val responses = ArrayDeque<Reply>()
    private var duringRequest: (String) -> Unit = {}
    private val client = PanelLink(site, Transport { method, path, body, access ->
        duringRequest(path)
        currentCoroutineContext().ensureActive()
        calls.add(Call("$method $path", body, access))
        responses.removeFirst()
    }, vault, { now }, { nanos }, Transport { method, path, body, access ->
        check(path in setOf("otp", "verify", "logout?scope=local"))
        duringRequest(path)
        currentCoroutineContext().ensureActive()
        calls.add(Call("$method $path", body, access))
        responses.removeFirst()
    })

    private fun reply(status: Int, vararg data: Pair<String, Any>) {
        responses.add(Reply(status, JSONObject(data.toMap())))
    }

    @Test fun reconnectCannotPrepareCredentialsOrSelectAnExpiredOrLockedPanel() = runBlocking {
        assertNull(client.backupDevice { true })
        saved = Credential(panel, bearer)
        assertEquals(device, client.backupDevice { true })
        var checks = 0
        assertNull(client.backupDevice { ++checks == 1 })
        blocked = LinkProblem.Denied
        assertNull(client.backupDevice { false })
        blocked = null
        now = panel.expiresAt
        assertNull(client.backupDevice { true })
        assertEquals(0, preparations)
        assertNull(saved)
        assertTrue(calls.isEmpty())
    }

    @Test fun onlyTheActivePanelReceivesTheBackupRetryDate() = runBlocking {
        saved = Credential(panel, bearer)
        val reset = Instant.parse("2026-12-16T00:00:00Z").toEpochMilli()
        responses.add(Reply(429, retryAfterMs = reset))
        val other = client.sync(UUID.randomUUID(), "sync", JSONObject()) { true }
        assertEquals(401, other.code)
        assertNull(other.retryAfterMs)
        assertTrue(calls.isEmpty())
        val reply = client.sync(device, "sync", JSONObject()) { true }
        assertEquals(429, reply.code)
        assertEquals(reset, reply.retryAfterMs)
        assertEquals("POST sync", calls.single().path)
    }

    private fun quotaSample(): JSONObject {
        val services = JSONObject()
        for (key in listOf("traffic", "weather", "passenger", "storage")) {
            val storage = key == "storage"
            services.put(key, JSONObject().put("status", if (storage) "paused" else "available")
                .put("unit", when (key) { "storage" -> "MiB"; "passenger" -> "sessions"; else -> "requests" })
                .put("period", if (storage) "storage" else "daily")
                .put("used", if (storage) 0.125 else 3).put("limit", 5)
                .put("remaining", if (storage) 4.875 else 2)
                .put("resetAt", if (storage) JSONObject.NULL else "2026-12-16T00:00:00Z")
                .put("overrideExpiresAt", if (key == "traffic") expiry.toString() else JSONObject.NULL))
        }
        return services
    }

    @Test fun usageIsReadOnlyAndScopedToTheLinkedDevice() = runBlocking {
        saved = Credential(panel, bearer)
        expect(LinkProblem.Denied) { client.usage(device) { false } }
        expect(LinkProblem.NotLinked) { client.usage(UUID.randomUUID()) { true } }
        assertTrue(calls.isEmpty())
        val sample = quotaSample()
        sample.getJSONObject("weather").put("period", "monthly").put("resetAt", "2027-01-01T00:00:00Z")
            .put("used", 8).put("remaining", 0).put("status", "exhausted")
        reply(200, "services" to sample, "asOf" to clock.toString())
        val snapshot = client.usage(device) { true }
        val request = calls.single()
        assertEquals("GET usage", request.path)
        assertNull(request.body)
        assertEquals(bearer, request.auth)
        assertEquals(clock, snapshot.at)
        assertEquals(120_000L, snapshot.validForMs)
        val byName = snapshot.services.associateBy { it.title }
        assertEquals(4, byName.size)
        assertEquals(expiry, byName.getValue("Traffic").overrideUntil)
        assertEquals("exhausted", byName.getValue("Weather").status)
        assertEquals("4.875", byName.getValue("Cloud backup").remaining)
        assertNull(byName.getValue("Cloud backup").reset)
        assertEquals("paused", byName.getValue("Cloud backup").status)
        assertEquals("sessions", byName.getValue("Passenger hosting").unit)
    }

    @Test fun bytePrecisionSurvivesStorageRoundingAndCapReductions() = runBlocking {
        saved = Credential(panel, bearer)
        for (bytes in listOf(1, 3_482_625, 5_242_879, 5_242_881)) {
            val sample = quotaSample()
            sample.getJSONObject("storage").put("used", bytes / 1048576.0)
                .put("remaining", (5.0 - bytes / 1048576.0).coerceAtLeast(0.0))
            reply(200, "services" to sample, "asOf" to clock.toString())
            val item = client.usage(device) { true }.services.last()
            if (bytes == 1) assertEquals("<0.001", item.used)
            if (bytes == 5_242_879) assertEquals("<0.001", item.remaining)
            if (bytes == 5_242_881) assertEquals("0", item.remaining)
        }
    }

    @Test fun invalidReportsAndInterruptedAccountChecksDoNotExposeQuota() = runBlocking {
        saved = Credential(panel, bearer)
        for ((key, bad) in listOf("remaining" to -1, "used" to 0.5, "limit" to "5",
            "resetAt" to JSONObject.NULL, "resetAt" to expiry.toString(), "status" to "exhausted", "period" to "storage", "unit" to "MiB",
            "overrideExpiresAt" to clock.toString())) {
            val sample = quotaSample()
            sample.getJSONObject("traffic").put(key, bad)
            reply(200, "services" to sample, "asOf" to clock.toString())
            expect(LinkProblem.Invalid) { client.usage(device) { true } }
        }
        reply(200, "services" to quotaSample(), "asOf" to clock.toString())
        val before = calls.size
        expect(LinkProblem.Denied) { client.usage(device) { calls.size == before } }
        reply(401)
        expect(LinkProblem.NotLinked) { client.usage(device) { true } }
        assertNull(saved)
    }

    private val region = CatalogEntry("sample", 3, "a".repeat(64))

    @Test fun explicitBriefChecksSendOnlyOneSelectedServiceAndBroadRegion() = runBlocking {
        saved = Credential(panel, bearer)
        expect(LinkProblem.NotLinked) { client.conditions(UUID.randomUUID(), ConditionService.Weather, region) { true } }
        expect(LinkProblem.Denied) { client.conditions(device, ConditionService.Traffic, region) { false } }
        assertTrue(calls.isEmpty())
        val ids = mutableSetOf<String>()
        for (kind in ConditionService.entries) {
            reply(200)
            client.conditions(device, kind, region) { true }
            val call = calls.last()
            assertEquals("POST conditions", call.path)
            assertEquals(bearer, call.auth)
            val body = requireNotNull(call.body)
            assertEquals(5, body.length())
            assertEquals(kind.key, body.getString("service"))
            assertEquals(region.region, body.getString("region"))
            assertEquals(region.digest, body.getString("editionDigest"))
            assertTrue(body.getBoolean("consent"))
            val id = body.getString("requestId")
            assertTrue(ids.add(id))
            assertEquals(4, UUID.fromString(id).version())
        }
    }

    @Test fun staleRevokedAndDuplicateRequestsNeverPublishABrief() = runBlocking {
        saved = Credential(panel, bearer)
        reply(200)
        expect(LinkProblem.Denied) { client.conditions(device, ConditionService.Weather, region) { calls.isEmpty() } }
        reply(409)
        expect(LinkProblem.Conflict) { client.conditions(device, ConditionService.Weather, region) { true } }
        reply(401)
        expect(LinkProblem.NotLinked) { client.conditions(device, ConditionService.Weather, region) { true } }
        assertNull(saved)
        assertEquals(3, calls.size)
    }

    @Test fun exhaustedBriefShowsTheAccountResetWithoutRetryingTheRequest() = runBlocking {
        saved = Credential(panel, bearer)
        reply(429)
        reply(200, "services" to JSONObject().put("traffic", JSONObject()
            .put("status", "exhausted").put("resetAt", expiry.toString())))
        try {
            client.conditions(device, ConditionService.Traffic, region) { true }
            org.junit.Assert.fail("Expected a quota wait")
        } catch (limit: ConditionLimit) {
            assertEquals(expiry, limit.reset)
            assertFalse(limit.paused)
        }
        assertEquals(listOf("POST conditions", "GET usage"), calls.map { it.path })
    }

    private suspend fun begin(): Pairing {
        reply(201, "token" to invitation, "proof" to proof, "expiresAt" to expiry.toString())
        return client.begin("Family car")
    }

    private fun approve() = reply(200, "accessToken" to bearer, "deviceId" to device.toString(),
        "expiresAt" to panel.expiresAt.toString())

    private suspend fun expect(problem: LinkProblem, block: suspend () -> Unit) {
        try {
            block()
            org.junit.Assert.fail("Expected $problem")
        } catch (failure: LinkFailure) {
            assertEquals(problem, failure.problem)
            assertFalse(failure.toString().contains(bearer))
        }
    }

    @Test fun backupNeverFollowsANewRegistrationOrAnUnapprovedEndpoint() = runBlocking {
        saved = Credential(panel, bearer)
        assertEquals(401, client.sync(UUID.randomUUID(), "sync", null) { true }.code)
        assertEquals(device, client.saved()?.deviceId)
        for (bad in listOf("sync/consent", "sync/pull", "sync?private", "../devices", "auth/pairing")) {
            expect(LinkProblem.Invalid) { client.sync(device, bad, null) { true } }
        }
        expect(LinkProblem.Invalid) { client.sync(device, "devices", JSONObject()) { true } }
        var checks = 0
        expect(LinkProblem.Denied) { client.sync(device, "sync", null) { ++checks == 1 } }
        assertTrue(calls.isEmpty())
    }

    @Test fun portableRevisionsRequireABodylessGetAndTheSameActiveRegistration() = runBlocking {
        saved = Credential(panel, bearer)
        val path = "sync/revisions"
        expect(LinkProblem.Invalid) { client.sync(device, path, JSONObject()) { true } }
        expect(LinkProblem.Invalid) { client.sync(device, "$path?other", null) { true } }
        assertEquals(401, client.sync(UUID.randomUUID(), path, null) { true }.code)
        expect(LinkProblem.Denied) { client.sync(device, path, null) { false } }
        assertTrue(calls.isEmpty())
        reply(200, "controls" to "9007199254740993")
        assertEquals("9007199254740993", client.sync(device, path, null) { true }.json.getString("controls"))
        assertEquals("GET $path", calls.single().path)
        assertNull(calls.single().body)
        assertEquals(bearer, calls.single().auth)
        reply(401)
        assertEquals(401, client.sync(device, path, null) { true }.code)
        assertNull(saved)
    }

    @Test fun revisionCheckRechecksAuthorizationBeforeDispatchAndAfterExpiry() = runBlocking {
        saved = Credential(panel, bearer)
        var checks = 0
        expect(LinkProblem.Denied) { client.sync(device, "sync/revisions", null) { ++checks < 3 } }
        assertTrue(calls.isEmpty())
        reply(200, "appearance" to "9")
        duringRequest = { now = panel.expiresAt }
        assertEquals(401, client.sync(device, "sync/revisions", null) { true }.code)
        assertNull(saved)
    }

    @Test fun stalledRevisionChecksCannotBlockAnEditOrAffectAReplacementRegistration() = runBlocking {
        val remote = Panel()
        val initial = LinkedPanel(remote.device, panel.expiresAt)
        val binding = Binding(remote.account, remote.device)
        val kind = Category.Appearance
        val backup = remote.client()
        for (code in listOf(200, 401)) {
            remote.write(binding, kind, Cache(version = 1, enabled = true, automatic = true).encode())
            saved = Credential(initial, bearer)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val link = PanelLink(site, Transport { _, path, _, _ ->
                assertEquals("sync/revisions", path)
                started.complete(Unit)
                release.await()
                Reply(code, JSONObject().put("appearance", "5"))
            }, vault, { now })
            val checking = async {
                backup.newerSettings(remote.device) { id, path, body -> link.sync(id, path, body) { true } }
            }
            assertNotNull(withTimeoutOrNull(5_000) { started.await() })
            val layout = Layout()
            val captured = withTimeoutOrNull(3_000) {
                backup.capture(LayoutChange(layout, layout.copy(theme = Theme.Elegant))) {
                    link.backupDevice { true }
                }
                Cache.read(kind, remote.read(binding, kind)).pendingCount
            }
            val replacement = Credential(initial, "vpx_" + "D".repeat(43))
            saved = replacement
            release.complete(Unit)
            assertEquals("Record the edit before the GET returns", 1, captured)
            assertNull(checking.await())
            assertSame(replacement, saved)
        }
    }

    @Test fun passiveDiscoveryAndPullReleaseTheRegistrationLockAndDiscardLateReplies() = runBlocking {
        for (path in listOf("sync", "sync/pull")) {
            saved = Credential(panel, bearer)
            val start = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val link = PanelLink(site, Transport { method, endpoint, _, _ ->
                assertEquals(path, endpoint)
                assertEquals(if (path == "sync") "GET" else "POST", method)
                start.complete(Unit)
                release.await()
                Reply(401, JSONObject())
            }, vault, { now })
            val reply = async { link.sync(device, path, if (path == "sync") null else JSONObject()) { true } }
            val replacement = Credential(panel, "vpx_" + "D".repeat(43))
            try {
                assertNotNull(withTimeoutOrNull(5_000) { start.await() })
                assertEquals(device, withTimeoutOrNull(3_000) { link.backupDevice { true } })
                saved = replacement
            } finally {
                release.complete(Unit)
            }
            assertEquals(401, reply.await().code)
            assertSame(replacement, saved)
        }
    }

    @Test fun backupChecksForRevocationAndLossOfAccessBeforeReturningData() = runBlocking {
        saved = Credential(panel, bearer)
        reply(200, "accountId" to guest)
        assertEquals(guest.toString(), client.sync(device, "sync", null) { true }.json.getString("accountId"))
        reply(200)
        expect(LinkProblem.Denied) {
            client.sync(device, "sync/pull", JSONObject()) { calls.none { it.path == "POST sync/pull" } }
        }
        reply(401)
        assertEquals(401, client.sync(device, "sync/consent", JSONObject()) { true }.code)
        assertNull(client.saved())
        assertEquals(401, client.sync(device, "sync", JSONObject()) { true }.code)
        assertEquals(listOf("GET sync", "POST sync/pull", "POST sync/consent"), calls.map { it.path })
        assertTrue(calls.all { it.auth == bearer })
    }

    @Test fun validatesFixedHttpsOrigins() {
        assertTrue(origin(site))
        listOf("", "http://api.example.com", "https://x@y.net", "https://api.example.org/",
            "https://api.velox.test?x", "https://foo.bar#x", "https://example.org:8080",
            "https://foo.invalid/a", "https://foo.invalid\n").forEach { assertFalse(origin(it)) }
    }

    @Test fun qrUsesOnlyTheShortLivedInvitationAndApprovalIsSinglePurpose() = runBlocking {
        val pairing = begin()
        assertEquals(120, pairing.scan.remainingSeconds(clock, 0))
        val grid = qr(pairing.scan)
        val cells = BitMatrix(grid.width - 8)
        for (y in 0 until cells.height) for (x in 0 until cells.width) {
            if (grid[x + 4, y + 4]) cells.set(x, y)
        }
        assertEquals("$site/scan#pair=$invitation", Decoder().decode(cells).text)
        assertFalse(pairing.toString().contains(proof))
        reply(202, "status" to "pending")
        assertNull(client.exchange(pairing) { true })
        assertNull(client.saved())
        assertEquals("POST auth/pairing", calls.first().path)
        assertEquals("Family car", calls.first().body?.getString("panelName"))
        assertEquals("POST auth/pairing/$invitation/exchange", calls.last().path)
        assertEquals(proof, calls.last().body?.getString("proof"))
        assertTrue(calls.all { it.auth == null })
        approve()
        assertEquals(panel, client.exchange(pairing) { true })
        assertEquals(panel, client.saved())
        expect(LinkProblem.Conflict) { client.begin("Other driver") }
        reply(204)
        client.signOut()
        assertEquals("DELETE devices/$device", calls.last().path)
        assertEquals(bearer, calls.last().auth)
        assertNull(saved)
    }

    @Test fun monotonicExpiryPreventsClockRollbackExtendingApproval() = runBlocking {
        val pending = begin()
        now = clock.minusSeconds(3600)
        nanos = TimeUnit.SECONDS.toNanos(120)
        expect(LinkProblem.Expired) { client.exchange(pending) { true } }
        now = expiry
        nanos = 0
        expect(LinkProblem.Expired) { client.exchange(pending) { true } }
        assertEquals(1, calls.size)
    }

    @Test fun missingLockOrHardwareNeverStartsPairing() = runBlocking {
        for (error in listOf(LinkProblem.LockRequired, LinkProblem.UnlockRequired, LinkProblem.ProtectionUnavailable)) {
            blocked = error
            expect(error) { client.begin("Family car") }
        }
        assertTrue(calls.isEmpty())
    }

    @Test fun editorExitOrStorageFailureRevokesBeforeSaving() = runBlocking {
        val pending = begin()
        approve()
        reply(204)
        var allowed = true
        expect(LinkProblem.Denied) { client.exchange(pending) { allowed.also { allowed = false } } }
        assertEquals("DELETE devices/$device", calls.last().path)
        assertNull(saved)
        val other = begin()
        failedWrite = true
        approve()
        reply(204)
        expect(LinkProblem.Storage) { client.exchange(other) { true } }
        assertEquals("DELETE devices/$device", calls.last().path)
        assertNull(saved)
    }

    @Test fun losingApprovalDuringTheWriteRemovesBothCopies() = runBlocking {
        val pending = begin()
        var allowed = true
        afterWrite = { allowed = false }
        approve()
        reply(204)
        expect(LinkProblem.Denied) { client.exchange(pending) { allowed } }
        assertNull(saved)
        assertEquals("DELETE devices/$device", calls.last().path)
    }

    @Test fun failedReadBackClearsPersistedBytesEvenIfRevocationIsOffline() = runBlocking {
        val pending = begin()
        afterWrite = { fail(LinkProblem.Storage) }
        approve()
        reply(503)
        expect(LinkProblem.Storage) { client.exchange(pending) { true } }
        assertNull(saved)
        assertEquals("DELETE devices/$device", calls.last().path)
    }

    @Test fun explicitSignOutRequiresServerConfirmationEvenIfTheClockJumps() = runBlocking {
        saved = Credential(panel, bearer)
        now = panel.expiresAt.plusSeconds(300)
        reply(401)
        expect(LinkProblem.Rejected) { client.signOut() }
        assertEquals(bearer, saved?.bearer)
        reply(410)
        client.signOut()
        assertNull(saved)
        assertEquals(List(2) { "DELETE devices/$device" }, calls.map { it.path })
    }

    @Test fun cancelledDeviceGrantReceivesTheResponseForRevocationAndLogsOut() = runBlocking {
        reply(200)
        val challenge = client.sendCode("driver@example.test", "Family car") { true }
        reply(200, "access_token" to "part.payload.signature")
        reply(201, "accessToken" to bearer, "deviceId" to device.toString(), "expiresAt" to panel.expiresAt.toString())
        reply(204)
        reply(204)
        val task = launch {
            val caller = currentCoroutineContext().job
            duringRequest = { if (it == "devices") caller.cancel() }
            client.confirmCode(challenge, "012345") { true }
        }
        task.join()
        assertTrue(task.isCancelled)
        assertNull(saved)
        assertEquals(listOf("POST otp", "POST verify", "POST devices", "DELETE devices/$device",
            "POST logout?scope=local"), calls.map { it.path })
    }

    @Test fun cancellationOfAnInFlightRedemptionNeverStoresTheToken() = runBlocking {
        val pending = begin()
        approve()
        reply(204)
        var count = 0
        try {
            client.exchange(pending) { if (count++ == 1) throw CancellationException() else true }
            org.junit.Assert.fail("cancellation swallowed")
        } catch (_: CancellationException) {
            assertEquals("DELETE devices/$device", calls.last().path)
            assertNull(saved)
        }
    }

    @Test fun revocationExpiryAndOfflineSignOutStayDistinct() = runBlocking {
        saved = Credential(panel, bearer)
        reply(503)
        expect(LinkProblem.Offline) { client.signOut() }
        assertEquals(panel, client.saved())
        reply(401)
        expect(LinkProblem.NotLinked) { client.status(session) }
        assertNull(saved)
        saved = Credential(panel, bearer)
        now = panel.expiresAt
        expect(LinkProblem.NotLinked) { client.current() }
        assertNull(saved)
        saved = Credential(panel, bearer)
        client.forgetHere()
        assertNull(saved)
        assertEquals(2, calls.size)
    }

    @Test fun serverRejectionAndMismatchedProofAreNotRetried() = runBlocking {
        reply(201, "token" to invitation, "proof" to invitation, "expiresAt" to expiry.toString())
        expect(LinkProblem.Invalid) { client.begin("Car") }
        val pending = begin()
        reply(410)
        expect(LinkProblem.Expired) { client.exchange(pending) { true } }
        reply(302)
        expect(LinkProblem.Rejected) { client.begin("Car") }
        assertEquals(4, calls.size)
        assertNull(saved)
    }

    @Test fun encryptedBytesBindToTheConfiguredService() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val data = Credential(panel, bearer)
        val binding = site.toByteArray()
        val sealed = encode(data, key, binding)
        assertFalse(sealed.toString(Charsets.ISO_8859_1).contains(bearer))
        assertFalse(sealed.contentEquals(encode(data, key, binding)))
        val restored = decode(sealed, key, binding)
        assertEquals(panel, restored.panel)
        assertEquals(bearer, restored.bearer)
        assertThrows(AEADBadTagException::class.java) { decode(sealed, key, "different".toByteArray()) }
        sealed[14] = (sealed[14].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { decode(sealed, key, binding) }
    }

    @Test fun authenticatedHostRequestsOnlySendExplicitTitlesAndOpaqueIds() = runBlocking {
        saved = Credential(panel, bearer)
        val tracks = listOf(SharedTrack("item_1","Song","Artist"))
        val base = "passenger/sessions"
        val path = "$base/$session"
        reply(201, "sessionId" to session.toString(), "expiresAt" to expiry.toString())
        assertEquals(session, client.start("Family car", tracks).sessionId)
        val shared = calls.last().body!!.getJSONArray("tracks").getJSONObject(0)
        assertEquals(setOf("id", "title", "artist"), shared.keys().asSequence().toSet())
        reply(200, "sessionId" to session.toString(), "expiresAt" to expiry.toString())
        assertEquals(session, client.current()?.sessionId)
        reply(201, "token" to invitation, "expiresAt" to expiry.toString())
        assertEquals("$site/scan#join=$invitation", client.invite(session).url)
        val visitors = JSONArray().put(JSONObject().put("requestId", guest.toString()).put("status","pending").put("label","Guest 123456"))
        val requests = JSONArray().put(JSONObject().put("id", song.toString()).put("status","pending").put("trackId","item_1"))
        reply(200,"guests" to visitors,"requests" to requests,"expiresAt" to expiry.toString())
        val status = client.status(session)
        assertFalse(status.guests.single().approved)
        assertEquals(SongStatus.Pending, status.requests.single().status)
        listOf(true, false).forEach {
            reply(204)
            client.guest(session, guest, it)
            assertEquals("POST $path/guests/$guest", calls.last().path)
            assertEquals(if (it) "approved" else "revoked", calls.last().body?.getString("status"))
            reply(204)
            client.receipt(session, song, it)
            assertEquals("POST $path/songs/$song", calls.last().path)
            assertEquals(if (it) "queued" else "unavailable", calls.last().body?.getString("status"))
        }
        reply(204)
        client.close(session)
        assertEquals("DELETE $path", calls.last().path)
        reply(410)
        assertNull(client.current())
        assertEquals(listOf("POST $base", "GET $base/current", "POST $path/invitations", "GET $path"), calls.take(4).map { it.path })
        assertTrue(calls.all { it.auth == bearer })
    }

    @Test fun delayedGuestActionsRecheckEligibilityBeforeUsingTheConnection() = runBlocking {
        saved = Credential(panel, bearer)
        val catalog = listOf(SharedTrack("item_1", "Song", "Artist"))
        expect(LinkProblem.Denied) { client.start("Car", catalog) { false } }
        expect(LinkProblem.Denied) { client.invite(session) { false } }
        expect(LinkProblem.Denied) { client.guest(session, guest, true) { false } }
        assertTrue(calls.isEmpty())
    }

    @Test fun refusesPathsEmptyOrDuplicateCatalogAndHandlesLimits() = runBlocking {
        saved = Credential(panel, bearer)
        val track = SharedTrack("song_01","Song","Artist")
        for (invalid in listOf(emptyList(), listOf(track,track), listOf(track.copy(id = "content://demo")),
            listOf(track.copy(artist = "")), listOf(track.copy(title = "x".repeat(161))))) {
            expect(LinkProblem.Invalid) { client.start("Car",invalid) }
        }
        assertTrue(calls.isEmpty())
        reply(429)
        expect(LinkProblem.Limited) { client.start("Car",listOf(track)) }
        assertEquals(panel, client.saved())
    }

    @Test fun emailFallbackNeverCreatesAnAccountAndStoresOnlyThePanelCredential() = runBlocking {
        reply(200)
        val challenge = client.sendCode("driver@example.test", "Family car") { true }
        assertEquals("POST otp", calls.single().path)
        assertEquals(false, calls.single().body!!.getBoolean("create_user"))
        assertFalse(challenge.toString().contains("driver@example"))
        reply(200, "access_token" to "part.payload.signature", "refresh_token" to "sensitive")
        reply(201, "accessToken" to bearer, "deviceId" to device.toString(), "expiresAt" to panel.expiresAt.toString())
        reply(204)
        assertEquals(panel, client.confirmCode(challenge, "012345") { true })
        assertEquals("POST verify", calls[1].path)
        assertEquals("012345", calls[1].body!!.getString("token"))
        assertEquals("POST devices", calls[2].path)
        assertEquals("part.payload.signature", calls[2].auth)
        assertEquals("Family car", calls[2].body!!.getString("panelName"))
        assertEquals("POST logout?scope=local", calls[3].path)
        assertEquals(bearer, saved!!.bearer)
        assertFalse(calls.any { it.body.toString().contains("sensitive") })
    }

    @Test fun codeExpiryAndLossOfAccessPreventRegistration() = runBlocking {
        expect(LinkProblem.Denied) { client.sendCode("driver@example.test", "Car") { false } }
        reply(200)
        val pending = client.sendCode("driver@example.test", "Car") { true }
        expect(LinkProblem.Invalid) { client.confirmCode(pending, "123 56") { true } }
        expect(LinkProblem.Denied) { client.confirmCode(pending, "123456") { false } }
        nanos = TimeUnit.MINUTES.toNanos(10)
        now = clock.minusSeconds(120)
        expect(LinkProblem.Expired) { client.confirmCode(pending, "123456") { true } }
        assertEquals(1, calls.size)
        assertNull(saved)
    }

    @Test fun interruptionAfterEmailVerificationDoesNotLinkThePanel() = runBlocking {
        reply(200)
        val pending = client.sendCode("driver@example.test", "Car") { true }
        reply(200, "access_token" to "part.payload.signature")
        reply(204)
        var allowed = true
        expect(LinkProblem.Denied) {
            client.confirmCode(pending, "123456") { allowed.also { allowed = false } }
        }
        assertNull(saved)
        assertEquals(listOf("POST otp", "POST verify", "POST logout?scope=local"), calls.map { it.path })
    }
}
