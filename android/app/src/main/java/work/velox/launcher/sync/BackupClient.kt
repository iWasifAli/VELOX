package work.velox.launcher.sync

import android.content.Context
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import work.velox.launcher.Layout
import work.velox.launcher.link.LinkFailure
import work.velox.launcher.link.LinkProblem
import work.velox.launcher.scenes.LayoutChange

// Object key order can differ across Android, PostgreSQL and the JVM test runtime.
private fun equivalent(left: Any?, right: Any?): Boolean = when {
    left is JSONObject && right is JSONObject -> left.length() == right.length() &&
        left.keys().asSequence().all { key -> right.has(key) && equivalent(left.opt(key), right.opt(key)) }
    left is JSONArray && right is JSONArray -> left.length() == right.length() &&
        (0 until left.length()).all { equivalent(left.opt(it), right.opt(it)) }
    left is Number && right is Number -> left.toDouble() == right.toDouble()
    else -> left == right
}

internal fun RemoteRecord.includes(value: JSONObject?) =
    equivalent(this.value, value) || alternatives.any { equivalent(it, value) }

// A restored deletion represents the category defaults on this panel.
private fun RemoteRecord.matchesSetting(category: Category, layout: Layout) =
    PortableSettings.unchanged(category, layout, PortableSettings.restoreLayout(category, layout, value))

private fun Cache.matchingSetting(category: Category, layout: Layout): RemoteRecord? {
    val base = agreed ?: return null
    val latest = records["default"] ?: return null
    return base.takeIf {
        enabled && !blocked && !interrupted && pendingConsent == null && pendingCount == 0 &&
            base.value != null && latest.revision == base.revision && latest.alternatives.isEmpty() &&
            equivalent(latest.value, base.value) && base.matchesSetting(category, layout)
    }
}

private fun JSONObject.settingCopy(category: Category, revision: Long): RemoteRecord? {
    val rows = getJSONArray("records")
    if (rows.length() != 1 || flag("more") || count("nextCursor") != revision) return null
    return remote(category, rows.getJSONObject(0)).takeIf { it.revision == revision }
}

private fun JSONObject.uploadsSetting() = !flag("resolve") && !isNull("value")

private fun Cache.resumable() = enabled && !blocked && pendingConsent == null && pendingCount > 0 &&
    mutations.none { it.flag("resolve") || it.isNull("value") } && records.values.none { it.alternatives.isNotEmpty() }

private class Failure(val code: Int, val note: String, val resetAtMs: Long? = null) : Exception(note)
private class Session(val binding: Binding, val cache: MutableMap<Category, Cache>) {
    var verified: Cache? = null
    var localOnly = false
    var used = 0L
    var limit = 0L
    var paused = false
    var dailyWrites: DailyWrites? = null
    fun view(message: String, loaded: Category?): BackupState {
        if (localOnly) return BackupState(deviceId = binding.device, message = message,
            categories = cache.mapValues { (_, c) ->
                CategoryState(c.enabled, c.pendingCount, c.blocked, pendingConsent = c.pendingConsent,
                    automatic = c.automatic, receiving = c.receiving)
            })
        return BackupState(binding.account, binding.device, used, limit, paused,
            cache.mapValues { it.value.view() }, message, loaded, dailyWrites)
    }
}

// One client per unlocked owner. The caller supplies only an already verified panel registration.
class BackupClient internal constructor(
    private val store: BackupStore,
    private val api: SyncTransport,
    private val clock: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context, owner: String, api: SyncTransport) :
        this(AndroidBackupStore(context.applicationContext, owner), api)

    companion object {
        // A replacement cockpit may open before the outgoing driver's local
        // withdrawal finishes. Serialize both clients and profile removal.
        private val lock = Mutex()
        // If storage went read-only, keep the local discard pending across
        // cockpit replacements. Reopen the category only after it succeeds.
        private val pendingDiscards = mutableSetOf<Pair<Binding, Category>>()
        private val receiveStops = mutableSetOf<Pair<Binding, Category>>()

        suspend fun clearProfile(context: Context, owner: String): Boolean = withContext(Dispatchers.IO) {
            lock.withLock {
                try { AndroidBackupStore(context, owner).clear() } catch (_: Exception) { false }
            }
        }
    }

    private var idleDevice: UUID? = null
    private val edits = Mutex()
    internal val queuedEdits = MutableStateFlow(0L)
    private val generation = AtomicLong()
    @Volatile private var session: Session? = null
    @Volatile private var inFlight: Job? = null

    private fun interrupt() {
        generation.incrementAndGet()
        inFlight?.cancel()
    }

    fun detach() {
        interrupt()
        session = null
    }

    private fun read(binding: Binding, category: Category): Cache {
        val key = binding to category
        if (key in pendingDiscards) {
            store.discard(binding, category)
            pendingDiscards.remove(key)
        }
        val cache = Cache.read(category, store.read(binding, category))
        if (key !in receiveStops) return cache
        // Persist an interrupted stop before any client can reuse this cache or
        // rewrite the old receiving flag along with a newly queued manual edit.
        val stopped = cache.copy(receiving = false)
        if (cache.receiving) store.write(binding, category, stopped.encode())
        receiveStops.remove(key)
        return stopped
    }

    // A withdrawn grant must not be reused if the protected reset failed.
    // Retry deletion on the next read if storage is temporarily read-only.
    private fun discardOrDefer(binding: Binding, category: Category) {
        try { store.discard(binding, category) }
        catch (_: Exception) { pendingDiscards.add(binding to category) }
    }

    private fun open(binding: Binding) =
        Session(binding, Category.entries.associateWith { read(binding, it) }.toMutableMap())

    // Only manual, successfully saved settings reach this path. Serialize rapid taps in
    // commit order, but never hold up the next local save while waiting for the queue.
    internal suspend fun capture(change: LayoutChange, registration: suspend () -> UUID?) {
        val epoch = generation.get()
        val changes = buildMap {
            if (!PortableSettings.unchanged(Category.Appearance, change.before, change.after))
                put(Category.Appearance, PortableSettings.appearance(change.after))
            if (!PortableSettings.unchanged(Category.Controls, change.before, change.after))
                put(Category.Controls, PortableSettings.controls(change.after))
        }
        if (changes.isEmpty()) return
        edits.withLock {
            if (generation.get() != epoch) return
            val device = registration() ?: return
            withContext(Dispatchers.IO) {
                lock.withLock {
                    if (generation.get() != epoch || session != null) return@withContext
                    val binding = store.binding(device) ?: return@withContext
                    for ((category, item) in changes) {
                        val cache = read(binding, category)
                        if (!cache.automatic) continue
                        val prior = cache.mutations.singleOrNull()
                        val record = cache.records["default"]
                        // A review cannot rebase an edit, even if the two themes happen to match.
                        val base = cache.edit?.baseRevision ?: prior?.takeIf { it.uploadsSetting() }?.count("baseRevision")
                            ?: cache.agreed?.takeIf { !cache.interrupted && it.matchesSetting(category, change.before) }
                                ?.revision ?: 0L
                        val value = requireNotNull(item.value)
                        val unchanged = if (prior != null)
                            (record == null || record.revision <= base) && equivalent(prior.valueOrNull(), value)
                        else (record?.revision == base && equivalent(record.value, value)) || cache.agreed?.let {
                            // Undoing an unsent edit to a restored reset must leave the cloud deletion intact.
                            it.value == null && it.revision == base && it.matchesSetting(category, change.after)
                        } == true
                        val edit = if (unchanged) null else SettingEdit(base, value)
                        if (epoch != generation.get()) return@withContext
                        currentCoroutineContext().ensureActive()
                        store.write(binding, category, cache.copy(edit = edit).encode())
                        idleDevice = null
                        queuedEdits.value++
                    }
                }
            }
        }
    }

    private inner class Work(private val epoch: Long, private val transport: SyncTransport = api) {
        var loaded: Category? = null

        private suspend fun checkActive() {
            currentCoroutineContext().ensureActive()
            if (epoch != generation.get()) throw CancellationException()
        }

        private suspend fun request(device: UUID, path: String, body: JSONObject? = null): JSONObject {
            checkActive()
            val reply = try {
                coroutineScope {
                    val call = async(start = CoroutineStart.LAZY) {
                        checkActive()
                        transport.request(device, path, body?.snapshot())
                    }
                    inFlight = call
                    try { call.await() } finally { inFlight = null }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (error is IOException || error is LinkFailure && error.problem == LinkProblem.Offline)
                    throw Failure(503, "Cannot reach backup. Retry when connected.")
                // Reading or clearing a credential can fail even after the server
                // denied access. Close the view without deleting pending records.
                session = null
                throw Failure(401, "Check the Android screen lock and this driver's account link.")
            }
            checkActive()
            return when (reply.code) {
                200 -> reply.json.snapshot()
                401 -> { session = null; throw Failure(401, "Panel access expired. Link the panel again.") }
                403 -> throw Failure(403, "Backup consent changed. Review permissions.")
                409 -> throw Failure(409, "Backup changed elsewhere. Review the latest choices.")
                429 -> {
                    val daily = session?.dailyWrites
                    // Only a refused write with the same UTC reset as discovery can extend backoff.
                    if (path == "sync" && body != null && daily != null && reply.retryAfterMs == daily.resetAtMs &&
                        daily.resetAtMs - clock() in 1L..DAY_MS) {
                        session?.dailyWrites = daily.copy(used = daily.limit)
                        throw Failure(429, "Daily backup limit reached. Retry at ${daily.resetTime}.", daily.resetAtMs)
                    }
                    throw Failure(429, "Backup is paused or a usage limit was reached.")
                }
                in 500..599 -> throw Failure(reply.code, "Backup unavailable. Retry when connected.")
                else -> throw Failure(reply.code, "Backup rejected this request. Review your selection.")
            }
        }

        suspend fun save(s: Session, category: Category, next: Cache) {
            checkActive()
            if (s.cache[category] == next) return
            try {
                idleDevice = null
                store.write(s.binding, category, next.encode())
            } catch (_: Exception) {
                session = null
                if (!next.enabled && s.cache.getValue(category).enabled) discardOrDefer(s.binding, category)
                throw IOException()
            }
            checkActive()
            s.cache[category] = next
        }

        suspend fun refreshStatus(device: UUID, previous: Session?): String {
            try {
                discover(device, previous).localOnly = false
                return "Backup status refreshed."
            } catch (failure: Failure) {
                session = null
                if (failure.code !in 500..599) throw failure
                // A stored binding can authorize only local withdrawal. Never turn a
                // denied registration or an ambiguous filename into an offline session.
                val binding = store.binding(device) ?: throw failure
                if (previous != null && binding != previous.binding) throw failure
                val local = open(binding)
                if (local.cache.values.none { it.enabled || it.pendingConsent != null }) throw failure
                checkActive()
                local.localOnly = true
                session = local
                return "Offline · Only saved permissions and pending counts are available."
            }
        }

        suspend fun discover(device: UUID, expected: Session?): Session {
            require(device != UUID(0, 0))
            val info = request(device, "sync")
            val binding = Binding(uuid(info.text("accountId")), device)
            if (expected != null && binding != expected.binding) {
                session = null
                throw Failure(401, "Account changed. Reopen backup for this driver.")
            }
            val s = expected ?: open(binding)
            val flags = info.getJSONObject("categories")
            s.used = info.count("usedBytes")
            s.limit = info.count("limitBytes")
            s.paused = info.flag("paused")
            s.dailyWrites = info.optJSONObject("dailyWrites")?.let {
                DailyWrites(it.count("used"), it.count("limit"), it.count("resetAtMs"))
            }
            var resetFailed = false
            for (category in Category.entries) {
                val flag = flags.getJSONObject(category.key)
                val version = flag.count("version")
                val local = s.cache.getValue(category)
                val granted = flag.flag("enabled")
                // A remote erase or replacement grant cannot authorize replay of this old queue.
                if (local.version != version || !granted && local.enabled) {
                    // A grant may have committed just before its reply was lost.
                    // Keep a later local stop for manual retry against the live grant.
                    val stop = local.pendingConsent?.takeIf { granted && !it.enabled && !it.erase }
                    try {
                        save(s, category, Cache(version = version, pendingConsent = stop))
                    } catch (_: IOException) {
                        // Still invalidate the other categories in this response.
                        resetFailed = true
                    }
                }
            }
            if (resetFailed) throw IOException()
            checkActive()
            session = s
            return s
        }

        suspend fun choose(s: Session, category: Category, enabled: Boolean, erase: Boolean): String {
            require(!enabled || !erase)
            val old = s.cache.getValue(category)
            // Local withdrawal is effective first, even if the network is unavailable.
            if (old.enabled && enabled) return "Backup already enabled."
            val change = ConsentChange(enabled, erase)
            if (old.pendingConsent != change) save(s, category, Cache(version = old.version, pendingConsent = change))
            discover(s.binding.device, s)
            val current = s.cache.getValue(category)
            if (current.version != old.version) return "Consent changed. Review and choose again."
            val body = JSONObject().put("category", category.key).put("version", current.version)
                .put("enabled", enabled).put("erase", erase)
            val reply = request(s.binding.device, "sync/consent", body)
            val version = reply.count("version")
            require(reply.flag("enabled") == enabled && version >= current.version)
            val next = Cache(version = version, enabled = enabled)
            save(s, category, next)
            return when {
                enabled -> "Backup enabled. Choose what to upload or restore."
                erase -> "Cloud copies removed for this category."
                else -> "Backup stopped. Existing cloud copies kept."
            }
        }

        private suspend fun page(s: Session, category: Category, cursor: Long) =
            request(s.binding.device, "sync/pull", JSONObject()
                .put("category", category.key).put("version", selected(s, category).version).put("cursor", cursor))

        // A successful incremental pull can be empty. A restore needs positive
        // confirmation of the exact copy the driver saw, including a deletion.
        suspend fun stillCurrent(s: Session, category: Category, reviewed: RemoteRecord): Boolean {
            require(category.supportsAutomatic)
            fun matches(row: RemoteRecord) = row.id == "default" && row.id == reviewed.id &&
                row.revision == reviewed.revision && row.alternatives.isEmpty() &&
                reviewed.alternatives.isEmpty() && equivalent(row.value, reviewed.value)

            val cached = selected(s, category)
            if (cached.pendingCount != 0 || cached.pendingConsent != null ||
                cached.records["default"]?.let(::matches) != true) return false
            discover(s.binding.device, s)
            val current = s.cache.getValue(category)
            if (!current.enabled || current.version != cached.version) return false
            return page(s, category, 0).settingCopy(category, reviewed.revision)?.let(::matches) == true
        }

        suspend fun pages(s: Session, category: Category) {
            do {
                val cache = selected(s, category)
                val reply = page(s, category, cache.cursor)
                val rows = reply.getJSONArray("records")
                require(rows.length() <= 16)
                val records = cache.records.toMutableMap()
                var cursor = cache.cursor
                for (index in 0 until rows.length()) {
                    val next = remote(category, rows.getJSONObject(index))
                    require(next.revision > cursor)
                    cursor = next.revision
                    if ((records[next.id]?.revision ?: 0) <= cursor) records[next.id] = next
                }
                val more = reply.flag("more")
                require(cursor == reply.count("nextCursor") && (!more || cursor > cache.cursor))
                // No cursor survives a failed write of the records it covers.
                save(s, category, cache.copy(cursor = cursor, records = records))
            } while (more)
        }

        private fun mutation(category: Category, version: Long, id: String, base: Long, value: JSONObject?, resolve: Boolean) =
            JSONObject().put("category", category.key).put("version", version)
                .put("mutationId", UUID.randomUUID().toString()).put("recordId", id)
                .put("baseRevision", base).put("value", value ?: JSONObject.NULL).put("resolve", resolve)

        suspend fun queue(s: Session, category: Category, changes: List<Portable>, resolve: Boolean = false) {
            val cache = selected(s, category)
            require(changes.isNotEmpty() && changes.distinctBy { it.id }.size == changes.size)
            val pending = cache.mutations.associateBy { it.text("recordId") }.toMutableMap()
            for (item in changes) {
                val value = item.value?.snapshot()
                validate(category, item.id, value)
                val previous = cache.records[item.id]
                val prior = pending[item.id]
                if (resolve && prior != null && prior.flag("resolve") &&
                    prior.count("baseRevision") == previous?.revision && equivalent(prior.valueOrNull(), value)) continue
                if (!resolve) {
                    if (prior != null) {
                        require(equivalent(prior.valueOrNull(), value))
                        continue
                    }
                    if (previous != null && previous.alternatives.isNotEmpty()) {
                        throw Failure(409, "Choose a saved alternative first.")
                    }
                    if (!cache.interrupted && equivalent(previous?.value, value)) continue
                }
                pending[item.id] = mutation(category, cache.version, item.id, previous?.revision ?: 0L, value, resolve)
            }
            // A blocked edit for another record must not starve the chosen resolution.
            // Keep its mutation ID stable on retry, including after process restart.
            val queue = if (resolve) {
                val winner = pending.remove(changes.single().id)
                listOf(requireNotNull(winner)) + pending.values
            } else pending.values.toList()
            // Re-queuing a value or choosing a conflict winner cannot reset the account's write window.
            save(s, category, cache.copy(mutations = queue, blocked = dailyBlock(s, cache) != null,
                edit = if (resolve) null else cache.edit))
        }

        private fun dailyBlock(s: Session, cache: Cache) = s.dailyWrites?.takeIf {
            cache.blocked && it.used == it.limit && cache.retryAt == it.resetAtMs &&
                cache.retryAt - clock() in 1L..DAY_MS
        }

        fun deferRetry(s: Session, cache: Cache): String? {
            dailyBlock(s, cache)?.let {
                return "Daily backup limit reached. Retry at ${it.resetTime}."
            }
            return if (cache.retryAt - clock() in 1L..128_000L) "Retry later. Changes remain pending." else null
        }

        suspend fun flush(s: Session, category: Category): String {
            val cache = selected(s, category)
            if (cache.pendingCount == 0) return "No pending changes."
            deferRetry(s, cache)?.let { return it }
            discover(s.binding.device, s)
            return sendPending(s, category, automatic = false)
        }

        suspend fun sendPending(s: Session, category: Category, automatic: Boolean): String {
            while (true) {
                val current = selected(s, category)
                if (automatic && !current.resumable()) break
                if (current.mutations.isEmpty() && current.edit != null) {
                    if (current.records.values.any { it.alternatives.isNotEmpty() }) break
                    val next = mutation(category, current.version, "default", current.edit.baseRevision,
                        current.edit.value, false)
                    // Freeze the body and retry ID before dispatch, even when the reply is lost.
                    save(s, category, current.copy(mutations = listOf(next), edit = null))
                    continue
                }
                val body = current.mutations.firstOrNull() ?: break
                val id = body.text("recordId")
                val reply = try {
                    request(s.binding.device, "sync", body)
                } catch (failure: Failure) {
                    if (!automatic && failure.code == 409) {
                        pages(s, category)
                        val latest = selected(s, category)
                        val record = latest.records[id]
                        // A rejected resolution can never apply once another panel
                        // has already settled that conflict. Keep all other edits.
                        if (body.flag("resolve") && record != null &&
                            record.revision > body.count("baseRevision") && record.alternatives.isEmpty()) {
                            save(s, category, latest.copy(mutations = latest.mutations.drop(1),
                                blocked = false, failures = 0, retryAt = 0))
                            return "Another panel settled this conflict. Review cloud copies before continuing."
                        }
                    }
                    throw failure
                }
                val revision = reply.count("revision")
                require(revision > 0)
                when (reply.text("status")) {
                    "complete" -> {
                        val known = current.records[id]
                        val records = if (known != null && known.revision > revision) current.records else
                            current.records + (id to RemoteRecord(id, revision, body.valueOrNull()))
                        // A resolution or cloud deletion never applies a setting on this panel.
                        // A replay may acknowledge an older upload than the latest reviewed copy.
                        val uploaded = category.supportsAutomatic && body.uploadsSetting()
                        val edit = current.edit?.let {
                            if (uploaded && revision > it.baseRevision) it.copy(baseRevision = revision) else it
                        }
                        val agreed = if (uploaded && revision > (current.agreed?.revision ?: 0L))
                            RemoteRecord(id, revision, body.valueOrNull()) else current.agreed
                        save(s, category, current.copy(records = records, mutations = current.mutations.drop(1),
                            edit = edit, agreed = agreed, interrupted = current.interrupted && !uploaded,
                            blocked = false, failures = 0, retryAt = 0))
                    }
                    "conflict" -> {
                        if (automatic) throw Failure(409, "Review cloud copies before continuing.")
                        pages(s, category)
                        val latest = selected(s, category)
                        val record = requireNotNull(latest.records[id])
                        require(record.revision >= revision)
                        if (record.revision == revision)
                            require(record.alternatives.isNotEmpty() && record.includes(body.valueOrNull()))
                        save(s, category, latest.copy(mutations = latest.mutations.drop(1),
                            blocked = false, failures = 0, retryAt = 0))
                        // The server replays the original receipt even after another
                        // device has settled that conflict. Never claim this edit won.
                        if (record.revision > revision && record.alternatives.isEmpty() &&
                            !record.includes(body.valueOrNull()))
                            return "Another panel settled this conflict. Review cloud copies before continuing."
                    }
                    else -> throw Failure(422, "Unexpected backup response.")
                }
            }
            return if (selected(s, category).records.values.any { it.alternatives.isNotEmpty() })
                "Choose which saved version to keep." else "Backup complete."
        }

        suspend fun failed(s: Session, category: Category, error: Failure) {
            val cache = s.cache.getValue(category)
            if (error.code == 403) {
                save(s, category, Cache(version = cache.version, blocked = true))
            } else if (cache.enabled || cache.pendingConsent != null) {
                // A failed review must not replace the write deadline with a short network retry.
                if (dailyBlock(s, cache) != null) return
                val transient = error.code == 429 || error.code >= 500
                val attempts = if (transient) (cache.failures + 1).coerceAtMost(8) else 0
                save(s, category, cache.copy(blocked = cache.blocked || !transient || error.code == 429, failures = attempts,
                    retryAt = error.resetAtMs ?: if (transient) clock() + (1000L shl (attempts - 1)) else 0))
            }
        }
    }

    private fun selected(s: Session, category: Category) = s.cache.getValue(category).also {
        if (!it.enabled) throw Failure(400, "Select this category before transferring it.")
    }

    private suspend fun run(category: Category?, action: suspend Work.(Session?) -> String): BackupState {
        val epoch = generation.get()
        val previous = session
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val work = Work(epoch)
                try {
                    if (generation.get() != epoch || previous !== session) return@withLock BackupState(message = "Session changed.")
                    if (category != null && previous?.localOnly == true)
                        return@withLock previous.view("Offline · Refresh status when connected to continue.", null)
                    val message = try {
                        work.action(previous)
                    } catch (failure: Failure) {
                        if (previous != null && session === previous && category != null)
                            work.failed(previous, category, failure)
                        failure.note
                    }
                    if (generation.get() != epoch) BackupState(message = "Backup stopped.")
                    else session?.view(message, work.loaded) ?: BackupState(message = message)
                } catch (cancelled: CancellationException) {
                    if (epoch == generation.get()) throw cancelled
                    BackupState(message = "Backup stopped.")
                } catch (_: IOException) {
                    BackupState(message = "Cannot save protected backup state. Check the device lock and storage.")
                } catch (_: Exception) {
                    session?.view("Invalid or unsupported backup data. No further transfer.", null)
                        ?: BackupState(message = "Could not open this protected backup.")
                }
            }
        }
    }

    // Read just the two portable caches. Never open a journal or treat a
    // revision as approval to download, advance a cursor or replay an edit.
    internal suspend fun newerSettings(deviceId: UUID, transport: SyncTransport): Map<Category, Long>? {
        val epoch = generation.get()
        return withContext(Dispatchers.IO) {
            suspend fun snapshot() = lock.withLock {
                if (session != null || generation.get() != epoch) return@withLock null
                val binding = store.binding(deviceId) ?: return@withLock null
                val enabled = Category.entries.filter { it.supportsAutomatic }
                    .filterNot { (binding to it) in pendingDiscards || (binding to it) in receiveStops }
                    .associateWith { read(binding, it) }.filterValues { it.enabled }
                if (enabled.isEmpty()) null else binding to enabled
            }
            try {
                val (binding, before) = snapshot() ?: return@withContext null
                // Release the storage lock before waiting for the server.
                currentCoroutineContext().ensureActive()
                if (generation.get() != epoch) return@withContext null
                val reply = transport.request(deviceId, "sync/revisions", null)
                if (reply.code != 200) return@withContext null
                val revisions = reply.json.keys().asSequence().associateWith { key ->
                    require(key == Category.Appearance.key || key == Category.Controls.key)
                    val text = reply.json.text(key)
                    text.toLong().also { require(it > 0 && it.toString() == text) }
                }
                val (current, after) = snapshot() ?: return@withContext null
                if (current != binding || before.mapValues { it.value.version } != after.mapValues { it.value.version })
                    return@withContext null
                after.filter { (category, cache) ->
                    (revisions[category.key] ?: 0L) > (cache.records["default"]?.revision ?: 0L)
                }.mapValues { (category, _) -> revisions.getValue(category.key) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A lost reply, inaccessible cache or older server leaves manual review available.
                null
            }
        }
    }

    // A driver may pause incoming settings without losing pending uploads, even offline.
    internal suspend fun setReceiving(category: Category, enabled: Boolean, layout: Layout): BackupState {
        require(category.supportsAutomatic)
        if (!enabled) {
            val current = session ?: return BackupState(message = "Link this driver first.")
            val binding = current.binding
            return withContext(NonCancellable) {
                lock.withLock {
                    val key = binding to category
                    try {
                        val stopped = withContext(Dispatchers.IO) {
                            read(binding, category).copy(receiving = false).also {
                                store.write(binding, category, it.encode())
                            }
                        }
                        current.cache[category] = stopped
                        current.view("Automatic updates stopped on this panel.", null)
                    } catch (_: Exception) {
                        receiveStops.add(key)
                        session = null
                        BackupState(message = "Stop could not be saved. Check storage and retry before restarting.")
                    }
                }
            }
        }
        return run(category) { s ->
            if (s == null) return@run "Link this driver first."
            val base = selected(s, category).matchingSetting(category, layout)
            if (base == null || !stillCurrent(s, category, base) || s.paused)
                return@run "Upload or restore the latest settings before turning on automatic updates."
            save(s, category, selected(s, category).copy(receiving = true))
            "Future changes can apply while Settings is open."
        }
    }

    // No lock spans the passive network calls. Recheck the protected agreement before
    // a conditional preferences edit, then advance the cursor only for a committed copy.
    internal suspend fun receiveSetting(
        deviceId: UUID, category: Category, layout: Layout, transport: SyncTransport, expectedRevision: Long,
        apply: suspend ((Layout) -> Layout?) -> Boolean
    ): Boolean {
        if (!category.supportsAutomatic) return false
        val epoch = generation.get()
        return withContext(Dispatchers.IO) {
            fun current() = generation.get() == epoch && session == null
            fun snapshot(): Pair<Binding, Cache>? {
                if (!current()) return null
                val binding = store.binding(deviceId) ?: return null
                if ((binding to category) in receiveStops) return null
                val cache = read(binding, category)
                if (!cache.receiving || cache.matchingSetting(category, layout) == null) return null
                return binding to cache
            }
            try {
                val (binding, before) = lock.withLock { snapshot() } ?: return@withContext false
                val base = requireNotNull(before.agreed)
                if (expectedRevision <= maxOf(before.cursor, base.revision)) return@withContext false
                fun unchanged(): Cache? {
                    val (owner, cache) = snapshot() ?: return null
                    return cache.takeIf { owner == binding && it.version == before.version &&
                        it.agreed?.revision == base.revision && it.cursor == before.cursor }
                }
                currentCoroutineContext().ensureActive()
                val status = transport.request(deviceId, "sync", null)
                if (!current() || status.code != 200 || status.json.flag("paused") ||
                    uuid(status.json.text("accountId")) != binding.account) return@withContext false
                val grant = status.json.getJSONObject("categories").getJSONObject(category.key)
                if (!grant.flag("enabled") || grant.count("version") != before.version) return@withContext false
                if (lock.withLock { unchanged() } == null) return@withContext false
                currentCoroutineContext().ensureActive()
                val reply = transport.request(deviceId, "sync/pull", JSONObject()
                    .put("category", category.key).put("version", before.version).put("cursor", 0))
                if (reply.code != 200) return@withContext false
                val row = reply.json.settingCopy(category, expectedRevision) ?: return@withContext false
                if (row.value == null || row.alternatives.isNotEmpty()) return@withContext false
                lock.withLock {
                    val cache = unchanged() ?: return@withLock false
                    currentCoroutineContext().ensureActive()
                    // DataStore and the protected cache commit separately. Mark the gap
                    // before editing preferences so process loss cannot revive the old base.
                    store.write(binding, category, cache.copy(interrupted = true).encode())
                    var prepared = false
                    val written = try {
                        apply { local ->
                            if (!current() || !PortableSettings.unchanged(category, layout, local)) null
                            else PortableSettings.restoreLayout(category, local, row.value).also { prepared = true }
                        }
                    } finally {
                        // A refused transform could not have reached the preference file.
                        if (!prepared) store.write(binding, category, cache.encode())
                    }
                    if (!prepared || !written || !current()) return@withLock false
                    store.write(binding, category, cache.copy(cursor = row.revision,
                        records = mapOf(row.id to row), agreed = row).encode())
                    true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the old agreement and the manual review hint.
                false
            }
        }
    }

    // Only send durable approved items. Never read new preferences, resolve
    // conflicts or repeat a permission change in the background.
    internal suspend fun reconnect(deviceId: UUID, transport: SyncTransport): Long? {
        val epoch = generation.get()
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (epoch != generation.get() || session != null || idleDevice == deviceId)
                    return@withLock null
                val binding = store.binding(deviceId) ?: return@withLock null
                val saved = open(binding)
                val pending = saved.cache.filterValues { it.resumable() }
                if (pending.isEmpty()) {
                    // Skip large private journals on later network changes until a local write.
                    idleDevice = deviceId
                    return@withLock null
                }
                // One cancellable wakeup for the whole queue. Don't hold the lock while waiting.
                val now = clock()
                val wait = pending.values.map { it.retryAt - now }.filter { it in 1L..128_000L }.maxOrNull()
                if (wait != null) return@withLock wait
                val work = Work(epoch, transport)
                try {
                    work.discover(deviceId, saved)
                    if (saved.paused) return@withLock null
                    for (category in pending.keys) {
                        if (!saved.cache.getValue(category).resumable()) continue
                        try {
                            work.sendPending(saved, category, automatic = true)
                        } catch (failure: Failure) {
                            if (session === saved) work.failed(saved, category, failure)
                            break
                        }
                    }
                } catch (_: Failure) {
                    // Discovery failed or the registration changed. No write is authorized.
                } finally {
                    session = null
                }
                null
            }
        }
    }

    internal suspend fun refreshLinked(registration: suspend () -> UUID?): BackupState {
        val device = try {
            registration()
        } catch (_: LinkFailure) {
            detach()
            return BackupState(message = "Check the Android screen lock and this driver's account link.")
        }
        if (device != null) return refresh(device)
        detach()
        return BackupState(message = "Link this driver account to use cloud backup.")
    }

    suspend fun refresh(deviceId: UUID): BackupState {
        if (session?.binding?.device != deviceId) detach()
        return run(null) { previous -> refreshStatus(deviceId, previous) }
    }

    suspend fun consent(category: Category, enabled: Boolean, erase: Boolean = false): BackupState {
        if (!enabled && !(erase && session?.localOnly == true)) {
            val current = session ?: return BackupState(message = "Link this driver first.")
            interrupt()
            val epoch = generation.get()
            // Queue this local stop on the mutex before yielding to the UI. Leaving
            // the page can cancel the server request, never the local withdrawal.
            val saved = withContext(NonCancellable) {
                lock.withLock {
                    val next = Cache(version = current.cache.getValue(category).version,
                        pendingConsent = ConsentChange(false, erase))
                    withContext(Dispatchers.IO) {
                        try {
                            store.write(current.binding, category, next.encode())
                            current.cache[category] = next
                            true
                        } catch (_: Exception) {
                            // The user explicitly discarded this category. A failed
                            // protected write must not leave its old uploads eligible.
                            session = null
                            discardOrDefer(current.binding, category)
                            false
                        }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (!saved) return BackupState(message = "Could not save this stop. Check private storage and review cloud permissions.")
            if (epoch != generation.get() || session !== current) return BackupState(message = "Backup stopped.")
        }
        return run(category) { s -> if (s == null) "Link this driver first." else choose(s, category, enabled, erase) }
    }

    internal suspend fun enableAutomatic(category: Category) = run(category) { s ->
        if (s == null) return@run "Link this driver first."
        require(category.supportsAutomatic)
        discover(s.binding.device, s)
        val current = selected(s, category)
        if (current.pendingCount > 0 || current.records.values.any { it.alternatives.isNotEmpty() })
            return@run "Review pending changes first."
        save(s, category, current.copy(automatic = true))
        "Future manual changes will back up automatically."
    }

    suspend fun upload(category: Category, records: List<Portable>) = run(category) { s ->
        if (s == null) return@run "Link this driver first."
        if (s.cache.getValue(category).edit != null) return@run "Review pending changes first."
        if (records.isEmpty()) return@run "No portable records selected."
        queue(s, category, records)
        flush(s, category)
    }

    suspend fun retry(category: Category) = run(category) { s ->
        if (s == null) return@run "Link this driver first."
        val cache = s.cache.getValue(category)
        val change = cache.pendingConsent
        if (change == null) flush(s, category)
        else deferRetry(s, cache) ?: choose(s, category, change.enabled, change.erase)
    }

    suspend fun pull(category: Category) = run(category) { s ->
        if (s == null) return@run "Link this driver first."
        selected(s, category)
        discover(s.binding.device, s)
        pages(s, category)
        loaded = category
        "Cloud copies ready for review."
    }

    internal suspend fun verifySetting(category: Category, reviewed: RemoteRecord) = run(category) { s ->
        if (s == null) return@run "Link this driver first."
        s.verified = null
        if (!stillCurrent(s, category, reviewed))
            return@run "Cloud settings changed. Review the latest copy before restoring."
        s.verified = s.cache.getValue(category)
        loaded = category
        "Cloud copy verified."
    }

    // The preference write is outside the backup lock. Consume only the verified
    // snapshot in this session, and never overwrite a concurrent withdrawal or edit.
    internal suspend fun recordRestore(category: Category, revision: Long, applied: Layout): Boolean {
        val expected = session ?: return false
        val epoch = generation.get()
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (session !== expected || generation.get() != epoch) return@withLock false
                val checked = expected.verified ?: return@withLock false
                expected.verified = null
                if (expected.cache[category] !== checked) return@withLock false
                try {
                    val binding = expected.binding
                    if (store.binding(binding.device) != binding) return@withLock false
                    val current = read(binding, category)
                    val row = current.records["default"] ?: return@withLock false
                    if (!current.enabled || current.version != checked.version || current.pendingCount != 0 ||
                        row.revision != revision || row.revision != checked.records.getValue("default").revision ||
                        row.alternatives.isNotEmpty() || !row.matchesSetting(category, applied)) return@withLock false
                    Work(epoch).save(expected, category, current.copy(agreed = row, interrupted = false))
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            }
        }
    }

    // Consume the old review and show the persisted recovery state without a network refresh.
    internal suspend fun afterRestore(message: String) = run(null) { message }

    suspend fun resolve(
        category: Category, recordId: String, choice: Int, expectedRevision: Long? = null,
        discardPending: List<Portable> = emptyList()
    ) = run(category) { s ->
        if (s == null) return@run "Link this driver first."
        val cache = selected(s, category)
        val record = requireNotNull(cache.records[recordId])
        require(expectedRevision == null || record.revision == expectedRevision)
        require(record.alternatives.isNotEmpty() && choice in 0..record.alternatives.size)
        // A full cloud conflict may have rejected this panel's offline edit.
        // Replacing that queued mutation requires a separate, matching acknowledgement.
        val unsent = cache.pendingValues(recordId).filterNot { record.includes(it.value) }
        if (unsent.isNotEmpty() && (expectedRevision == null || unsent.size != discardPending.size ||
            unsent.zip(discardPending).any { (pending, reviewed) ->
                reviewed.id != recordId || !equivalent(pending.value, reviewed.value)
            })) {
            return@run "An unsent change is missing from the cloud versions. Review it before choosing."
        }
        val selected = if (choice == 0) record.value else record.alternatives[choice - 1]
        queue(s, category, listOf(Portable(recordId, selected)), resolve = true)
        flush(s, category)
    }
}
