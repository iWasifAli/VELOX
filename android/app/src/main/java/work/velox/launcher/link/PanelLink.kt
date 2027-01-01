package work.velox.launcher.link

import android.content.Context
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import work.velox.launcher.BuildConfig
import work.velox.launcher.navigation.CatalogEntry
import work.velox.launcher.navigation.ConditionService
import work.velox.launcher.sync.SyncReply

private val tokenFormat = Regex("[A-Za-z0-9_-]{43}")
private val trackFormat = Regex("[A-Za-z0-9_-]{1,64}")
private const val SESSIONS = "passenger/sessions"

class ScanCode internal constructor(
    val url: String, val expiresAt: Instant, private val deadline: Long
) {
    fun remainingSeconds(now: Instant = Instant.now(), nanos: Long = System.nanoTime()): Long {
        val remaining = minOf(expiresAt.toEpochMilli() - now.toEpochMilli(),
            TimeUnit.NANOSECONDS.toMillis(deadline - nanos))
        return ((remaining + 999) / 1000).coerceIn(0, 120)
    }
}

class EmailChallenge internal constructor(
    internal val address: String, internal val name: String,
    private val expires: Instant, private val deadline: Long
) {
    fun valid(now: Instant = Instant.now(), nanos: Long = System.nanoTime()) =
        now.isBefore(expires) && deadline - nanos > 0
}

class Pairing internal constructor(
    val scan: ScanCode, internal val invitation: String, internal val proof: String
)

internal class ConditionLimit(val reset: Instant?, val paused: Boolean) : Exception()

data class LinkedPanel(val deviceId: UUID, val expiresAt: Instant)
data class SharedTrack(val id: String, val title: String, val artist: String)
data class HostSession(val sessionId: UUID, val expiresAt: Instant)
data class Guest(val requestId: UUID, val label: String, val approved: Boolean)
enum class SongStatus { Pending, Queued, Unavailable }
data class SongRequest(val id: UUID, val trackId: String, val status: SongStatus)
data class HostState(val guests: List<Guest>, val requests: List<SongRequest>, val expiresAt: Instant)

internal class Credential(val panel: LinkedPanel, val bearer: String) {
    init { validate(bearer.startsWith("vpx_") && tokenFormat.matches(bearer.drop(4))) }
}

internal interface Vault {
    fun prepare()
    fun read(): Credential?
    fun write(credential: Credential)
    fun clear()
}

private fun JSONObject.text(key: String) = get(key) as? String ?: fail(LinkProblem.Invalid)
private fun JSONObject.id(key: String): UUID {
    val raw = text(key)
    val uuid = UUID.fromString(raw)
    validate(uuid.toString() == raw && uuid != UUID(0L, 0L))
    return uuid
}

private fun String.validLabel(limit: Int) = isNotBlank() && trim() == this &&
    codePointCount(0, length) <= limit && none {
        it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069'
    }

private fun <T> JSONArray.items(parse: (JSONObject) -> T) = List(length()) { parse(getJSONObject(it)) }

/** This client keeps credentials out of UI state. Only active-trip status, receipts and closure can reuse an unlocked grant. */
class PanelLink internal constructor(
    private val site: String,
    private val network: Transport,
    private val vault: Vault,
    private val now: () -> Instant = Instant::now,
    private val nanos: () -> Long = System::nanoTime,
    private val auth: Transport? = null
) {
    init { require(origin(site)) }

    private suspend fun <T> operation(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                block()
            } catch (limit: ConditionLimit) {
                throw limit
            } catch (failure: LinkFailure) {
                throw failure
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fail(LinkProblem.Invalid)
            }
        }
    }

    private fun expiration(json: JSONObject): Instant {
        val expiry = Instant.parse(json.text("expiresAt"))
        if (!expiry.isAfter(now())) fail(LinkProblem.Expired)
        return expiry
    }

    private fun code(json: JSONObject, purpose: String, start: Long): ScanCode {
        val token = json.text("token")
        validate(tokenFormat.matches(token))
        val expiry = expiration(json)
        return ScanCode("$site/scan#$purpose=$token", expiry, start + TimeUnit.SECONDS.toNanos(120))
    }

    private fun active(): Credential? {
        val saved = vault.read() ?: return null
        if (saved.panel.expiresAt.isAfter(now())) return saved
        vault.clear()
        return null
    }

    internal suspend fun backupDevice(allowed: suspend () -> Boolean): UUID? = operation {
        if (!allowed()) return@operation null
        active()?.panel?.deviceId?.takeIf { allowed() }
    }

    suspend fun saved(): LinkedPanel? = operation {
        vault.prepare()
        active()?.panel
    }

    internal suspend fun usage(expected: UUID, allowed: suspend () -> Boolean): UsageSnapshot = operation {
        if (!allowed()) fail(LinkProblem.Denied)
        val key = active()?.takeIf { it.panel.deviceId == expected } ?: fail(LinkProblem.NotLinked)
        if (!allowed()) fail(LinkProblem.Denied)
        currentCoroutineContext().ensureActive()
        val report = usageReply(key, allowed)
        readUsage(report.requireCode(200))
    }

    private suspend fun usageReply(key: Credential, allowed: suspend () -> Boolean): Reply {
        val reply = network.request("GET", "usage", null, key.bearer)
        if (reply.code == 401) {
            tripAccess = null
            vault.clear()
            fail(LinkProblem.NotLinked)
        }
        currentCoroutineContext().ensureActive()
        if (!allowed() || !key.panel.expiresAt.isAfter(now())) fail(LinkProblem.Denied)
        return reply
    }

    // One explicit check, with no coordinates or route labels in the request.
    internal suspend fun conditions(expected: UUID, service: ConditionService, edition: CatalogEntry,
                                    allowed: suspend () -> Boolean): JSONObject = operation {
        if (!allowed()) fail(LinkProblem.Denied)
        val key = active()?.takeIf { it.panel.deviceId == expected } ?: fail(LinkProblem.NotLinked)
        val body = JSONObject().put("service", service.key).put("region", edition.region)
            .put("editionDigest", edition.digest).put("consent", true)
            .put("requestId", UUID.randomUUID().toString())
        if (!allowed()) fail(LinkProblem.Denied)
        currentCoroutineContext().ensureActive()
        val reply = network.request("POST", "conditions", body, key.bearer)
        if (reply.code == 401) {
            tripAccess = null
            vault.clear()
        }
        currentCoroutineContext().ensureActive()
        if (!allowed() || !key.panel.expiresAt.isAfter(now())) fail(LinkProblem.Denied)
        if (reply.code == 429) {
            val quota = usageReply(key, allowed)
            val info = quota.json.optJSONObject("services")?.optJSONObject(service.key)
            if (quota.code == 200 && info != null) {
                when (info.optString("status")) {
                    "paused" -> throw ConditionLimit(null, true)
                    "exhausted" -> throw ConditionLimit(
                        runCatching { Instant.parse(info.getString("resetAt")) }.getOrNull(), false)
                }
            }
        }
        reply.requireCode(200)
    }

    private suspend fun backupCredential(expected: UUID, allowed: suspend () -> Boolean): Credential? {
        if (!allowed()) fail(LinkProblem.Denied)
        val saved = active()?.takeIf { it.panel.deviceId == expected } ?: return null
        if (!allowed()) fail(LinkProblem.Denied)
        currentCoroutineContext().ensureActive()
        return saved
    }

    private suspend fun syncResult(reply: Reply, allowed: suspend () -> Boolean): SyncReply {
        if (reply.code == 401) {
            tripAccess = null
            vault.clear()
        }
        currentCoroutineContext().ensureActive()
        if (!allowed()) fail(LinkProblem.Denied)
        return SyncReply(reply.code, reply.json, reply.retryAfterMs)
    }

    // The backup queue cannot choose a different HTTP operation, account or credential.
    internal suspend fun sync(
        expected: UUID, path: String, body: JSONObject?, allowed: suspend () -> Boolean
    ): SyncReply {
        val read = when (path) {
            "sync/revisions", "sync" -> body == null
            "sync/pull" -> body != null
            else -> false
        }
        if (read) {
            // A slow passive read must not block the registration lookup for a
            // local edit. Recheck before accepting data or clearing a rejected key.
            val saved = operation { backupCredential(expected, allowed) } ?: return SyncReply(401)
            val reply = withContext(Dispatchers.IO) {
                if (!allowed()) fail(LinkProblem.Denied)
                network.request(if (body == null) "GET" else "POST", path, body, saved.bearer)
            }
            return operation {
                val current = active()
                if (current?.panel != saved.panel || current.bearer != saved.bearer) return@operation SyncReply(401)
                syncResult(reply, allowed)
            }
        }
        return operation {
            validate(body != null && (path == "sync" || path == "sync/consent"))
            val saved = backupCredential(expected, allowed) ?: return@operation SyncReply(401)
            val reply = network.request("POST", path, body, saved.bearer)
            syncResult(reply, allowed)
        }
    }

    suspend fun begin(panelName: String): Pairing = operation {
        validate(panelName.validLabel(64))
        vault.prepare()
        if (active() != null) fail(LinkProblem.Conflict)
        val start = nanos()
        val body = JSONObject().put("panelName", panelName)
        val result = network.request("POST", "auth/pairing", body, null).requireCode(201)
        val proof = result.text("proof")
        val scan = code(result, "pair", start)
        validate(tokenFormat.matches(proof) && proof != result.text("token"))
        Pairing(scan, result.text("token"), proof)
    }


    val emailAvailable get() = auth != null

    suspend fun sendCode(email: String, panelName: String, allowed: suspend () -> Boolean): EmailChallenge = operation {
        val provider = auth ?: fail(LinkProblem.Offline)
        validate(panelName.validLabel(64) && email.length <= 254 &&
            Regex("""[^@\s]+@[^@\s]+\.[^@\s]+""").matches(email) && email.validLabel(254))
        vault.prepare()
        if (active() != null) fail(LinkProblem.Conflict)
        if (!allowed()) fail(LinkProblem.Denied)
        val pending = EmailChallenge(email, panelName, now().plusSeconds(600), nanos() + TimeUnit.MINUTES.toNanos(10))
        val body = JSONObject().put("email", email).put("create_user", false)
        val status = provider.request("POST", "otp", body, null)
        // The same prompt is shown for an unregistered address.
        if (status.code !in listOf(200, 400, 422)) status.requireCode(200)
        pending
    }

    suspend fun confirmCode(challenge: EmailChallenge, code: String, allowed: suspend () -> Boolean): LinkedPanel = operation {
        val provider = auth ?: fail(LinkProblem.Offline)
        validate(code.matches(Regex("[0-9]{6,10}")))
        suspend fun checkAccess() {
            currentCoroutineContext().ensureActive()
            if (!allowed()) fail(LinkProblem.Denied)
            if (!challenge.valid(now(), nanos())) fail(LinkProblem.Expired)
        }
        vault.prepare()
        if (active() != null) fail(LinkProblem.Conflict)
        checkAccess()
        val body = JSONObject().put("email", challenge.address).put("type", "email").put("token", code)
        // Once a grant may have been issued, receive the result even if the screen
        // closes. The original job must still authorize persistence after each reply.
        val json = withContext(NonCancellable) {
            provider.request("POST", "verify", body, null).requireCode(200)
        }
        val jwt = json.text("access_token")
        validate(jwt.length <= 16384 && jwt.split('.').let { parts ->
            parts.size == 3 && parts.all { it.matches(Regex("[a-zA-Z0-9_-]+")) }
        })
        try {
            checkAccess()
            val device = withContext(NonCancellable) {
                network.request("POST", "devices", JSONObject().put("panelName", challenge.name), jwt)
            }
            saveDevice(device.requireCode(201)) { checkAccess() }
        } finally {
            // Drop this one short-lived login without affecting the driver's phone or other panels.
            withContext(NonCancellable) {
                runCatching { provider.request("POST", "logout?scope=local", null, jwt) }
            }
        }
    }

    // Check the active screen before and after network IO. An abandoned exchange can
    // still return a credential, which must be revoked rather than saved off-screen.
    suspend fun exchange(pairing: Pairing, allowed: suspend () -> Boolean): LinkedPanel? = operation {
        if (pairing.scan.remainingSeconds(now(), nanos()) == 0L) fail(LinkProblem.Expired)
        vault.prepare()
        if (active() != null) fail(LinkProblem.Conflict)
        if (!allowed()) fail(LinkProblem.Denied)
        val job = currentCoroutineContext().job
        job.ensureActive()
        val reply = withContext(NonCancellable) {
            network.request("POST", "auth/pairing/${pairing.invitation}/exchange",
                JSONObject().put("proof", pairing.proof), null)
        }
        if (reply.code == 202) {
            validate(reply.json.text("status") == "pending")
            return@operation null
        }
        saveDevice(reply.requireCode(200)) {
            job.ensureActive()
            if (!allowed()) fail(LinkProblem.Denied)
            if (pairing.scan.remainingSeconds(now(), nanos()) == 0L) fail(LinkProblem.Expired)
        }
    }

    private suspend fun saveDevice(json: JSONObject, checkAccess: suspend () -> Unit): LinkedPanel {
        val credential = Credential(LinkedPanel(json.id("deviceId"), expiration(json)), json.text("accessToken"))
        var writing = false
        try {
            checkAccess()
            writing = true
            vault.write(credential)
            checkAccess()
            return credential.panel
        } catch (e: Exception) {
            withContext(NonCancellable) {
                if (writing) runCatching { vault.clear() }
                runCatching { revoke(credential) }
            }
            throw e
        }
    }

    private suspend fun revoke(credential: Credential) {
        val result = network.request("DELETE", "devices/${credential.panel.deviceId}", null, credential.bearer)
        if (result.code == 401) fail(LinkProblem.Rejected)
        if (result.code != 410) result.requireCode(204)
    }

    suspend fun signOut() = operation {
        vault.read()?.let { revoke(it) }
        tripAccess = null
        vault.clear()
    }

    suspend fun forgetHere() = operation { tripAccess = null; vault.clear() }

    // Only status, queue receipts and closure may continue during an admitted trip.
    // Invitations and guest decisions still require fresh access to the credential vault.
    private var tripAccess: Pair<HostSession, Credential>? = null
    private suspend fun host(method: String, path: String, body: JSONObject? = null, code: Int,
                     ongoing: UUID? = null): JSONObject {
        val existing = tripAccess?.takeIf {
            it.first.sessionId == ongoing && it.first.expiresAt.isAfter(now()) && it.second.panel.expiresAt.isAfter(now())
        }
        val saved = existing?.second ?: active() ?: fail(LinkProblem.NotLinked)
        val reply = network.request(method, SESSIONS + path, body, saved.bearer)
        if (reply.code == 401) {
            tripAccess = null
            if (existing == null) vault.clear()
        }
        return reply.requireCode(code)
    }

    private fun session(json: JSONObject) = HostSession(json.id("sessionId"), expiration(json))

    suspend fun start(
        panelName: String, tracks: List<SharedTrack>, allowed: suspend () -> Boolean = { true }
    ): HostSession = operation {
        validate(panelName.validLabel(64) && tracks.size in 1..250 && tracks.distinctBy { it.id }.size == tracks.size)
        val catalog = JSONArray()
        tracks.forEach {
            validate(trackFormat.matches(it.id) && it.title.validLabel(160) && it.artist.validLabel(160))
            catalog.put(JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist))
        }
        val saved = active() ?: fail(LinkProblem.NotLinked)
        val body = JSONObject().put("panelName", panelName).put("tracks", catalog)
        if (!allowed()) fail(LinkProblem.Denied)
        val reply = network.request("POST", SESSIONS, body, saved.bearer)
        if (reply.code == 401) vault.clear()
        session(reply.requireCode(201)).also { tripAccess = it to saved }
    }

    suspend fun current(): HostSession? = operation {
        try {
            session(host("GET", "/current", code = 200))
        } catch (e: LinkFailure) {
            if (e.problem == LinkProblem.Expired) null else throw e
        }
    }

    suspend fun invite(sessionId: UUID, allowed: suspend () -> Boolean = { true }): ScanCode = operation {
        if (!allowed()) fail(LinkProblem.Denied)
        val start = nanos()
        code(host("POST", "/$sessionId/invitations", code = 201), "join", start)
    }

    suspend fun status(sessionId: UUID): HostState = operation {
        val json = host("GET", "/$sessionId", code = 200, ongoing = sessionId)
        val guests = json.getJSONArray("guests").items {
            val status = it.text("status")
            val label = it.text("label")
            validate(status in setOf("approved", "pending") && label.validLabel(64))
            Guest(it.id("requestId"), label, status == "approved")
        }
        val songs = json.getJSONArray("requests").items {
            val track = it.text("trackId")
            validate(trackFormat.matches(track))
            val state = when (it.text("status")) {
                "pending" -> SongStatus.Pending
                "queued" -> SongStatus.Queued
                "unavailable" -> SongStatus.Unavailable
                else -> fail(LinkProblem.Invalid)
            }
            SongRequest(it.id("id"), track, state)
        }
        HostState(guests, songs, expiration(json))
    }

    suspend fun guest(
        sessionId: UUID, requestId: UUID, approve: Boolean, allowed: suspend () -> Boolean = { true }
    ) = operation {
        if (!allowed()) fail(LinkProblem.Denied)
        val body = JSONObject().put("status", if (approve) "approved" else "revoked")
        host("POST", "/$sessionId/guests/$requestId", body, 204)
        Unit
    }

    suspend fun receipt(sessionId: UUID, songId: UUID, queued: Boolean) = operation {
        val body = JSONObject().put("status", if (queued) "queued" else "unavailable")
        host("POST", "/$sessionId/songs/$songId", body, 204, ongoing = sessionId)
        Unit
    }

    suspend fun close(sessionId: UUID) = operation {
        try {
            host("DELETE", "/$sessionId", code = 204, ongoing = sessionId)
        } finally {
            if (tripAccess?.first?.sessionId == sessionId) tripAccess = null
        }
        Unit
    }

    companion object {
        private val lock = Mutex()

        internal suspend fun clearProfile(context: Context, owner: String) = lock.withLock {
            AndroidVault(context.applicationContext, "", owner).clear()
        }

        fun create(context: Context, owner: String?): PanelLink? {
            if (owner == null) return null
            val api = BuildConfig.VELOX_API_ORIGIN
            val site = BuildConfig.VELOX_SITE_ORIGIN
            if (!origin(api) || !origin(site)) return null
            val provider = BuildConfig.VELOX_SUPABASE_ORIGIN.takeIf(::origin)?.let {
                HttpsTransport(it, BuildConfig.VELOX_SUPABASE_PUBLISHABLE_KEY)
            }
            return PanelLink(site, HttpsTransport(api), AndroidVault(context.applicationContext, "$api|$site", owner),
                auth = provider)
        }
    }
}
