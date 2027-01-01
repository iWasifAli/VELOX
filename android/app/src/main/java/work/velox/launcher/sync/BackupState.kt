package work.velox.launcher.sync

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

// The adapter must re-read the panel grant and reject any different registration on every call.
fun interface SyncTransport {
    suspend fun request(deviceId: UUID, path: String, body: JSONObject?): SyncReply
}

class SyncReply(val code: Int, val json: JSONObject = JSONObject(), val retryAfterMs: Long? = null)

internal const val DAY_MS = 86_400_000L

data class DailyWrites(val used: Long, val limit: Long, val resetAtMs: Long) {
    init {
        require(limit > 0 && used in 0..limit && resetAtMs > 0 && resetAtMs % DAY_MS == 0L)
    }

    val resetTime: String = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm 'UTC'", Locale.ROOT)
        .withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(resetAtMs))
}

data class ConsentChange(val enabled: Boolean, val erase: Boolean) {
    init { require(!enabled || !erase) }
}

class CategoryState(
    val enabled: Boolean = false,
    val pending: Int = 0,
    val blocked: Boolean = false,
    val records: List<RemoteRecord> = emptyList(),
    val retryAt: Long = 0,
    val localPending: List<Portable> = emptyList(),
    val pendingConsent: ConsentChange? = null
) {
    val conflicting get() = records.any { it.alternatives.isNotEmpty() }
}

class BackupState(
    val accountId: UUID? = null,
    val deviceId: UUID? = null,
    val usedBytes: Long = 0,
    val limitBytes: Long = 0,
    val paused: Boolean = false,
    val categories: Map<Category, CategoryState> = Category.entries.associateWith { CategoryState() },
    val message: String = "",
    val loaded: Category? = null,
    val dailyWrites: DailyWrites? = null
) {
    val localOnly get() = deviceId != null && accountId == null
    val freeBytes get() = (limitBytes - usedBytes).coerceAtLeast(0)
}

internal fun JSONObject.snapshot() = JSONObject(toString())
internal fun JSONObject.valueOrNull(): JSONObject? {
    require(has("value"))
    return if (isNull("value")) null else requireNotNull(optJSONObject("value"))
}

internal fun RemoteRecord.encode() = JSONObject().put("recordId", id).put("revision", revision)
    .put("value", value ?: JSONObject.NULL).put("alternatives", JSONArray(alternatives.map { it ?: JSONObject.NULL }))

internal fun remote(category: Category, row: JSONObject): RemoteRecord {
    val id = row.text("recordId")
    val revision = row.count("revision")
    val value = row.valueOrNull()
    val choices = row.getJSONArray("alternatives")
    require(revision > 0 && choices.length() <= 4)
    validate(category, id, value)
    val alternatives = List(choices.length()) { index ->
        val choice = if (choices.isNull(index)) null else choices.getJSONObject(index)
        validate(category, id, choice)
        choice
    }
    return RemoteRecord(id, revision, value, alternatives)
}

internal data class Cache(
    val version: Long = 0,
    val enabled: Boolean = false,
    val cursor: Long = 0,
    val records: Map<String, RemoteRecord> = emptyMap(),
    val mutations: List<JSONObject> = emptyList(),
    val blocked: Boolean = false,
    val failures: Int = 0,
    val retryAt: Long = 0,
    val pendingConsent: ConsentChange? = null
) {
    fun view() = CategoryState(enabled, mutations.size, blocked, records.values.map { record ->
        RemoteRecord(record.id, record.revision, record.value?.snapshot(), record.alternatives.map { it?.snapshot() })
    }, retryAt, mutations.map { Portable(it.text("recordId"), it.valueOrNull()?.snapshot()) }, pendingConsent)

    fun encode(): String = JSONObject().put("version", version).put("enabled", enabled)
        .put("cursor", cursor).put("records", JSONArray(records.values.map { it.encode() }))
        .put("mutations", JSONArray(mutations)).put("blocked", blocked).put("failures", failures)
        .put("retryAt", retryAt).put("consent", pendingConsent?.let {
            JSONObject().put("enabled", it.enabled).put("erase", it.erase)
        }).toString()

    companion object {
        fun read(category: Category, raw: String?): Cache {
            if (raw == null) return Cache()
            val json = JSONObject(raw)
            val version = json.count("version")
            val rows = json.getJSONArray("records")
            val records = List(rows.length()) { remote(category, rows.getJSONObject(it)) }
            val changes = json.getJSONArray("mutations")
            val pending = List(changes.length()) { i ->
                val mutation = changes.getJSONObject(i)
                require(mutation.text("category") == category.key && mutation.count("version") == version)
                uuid(mutation.text("mutationId"))
                mutation.count("baseRevision")
                mutation.flag("resolve")
                validate(category, mutation.text("recordId"), mutation.valueOrNull())
                mutation
            }
            require(records.distinctBy { it.id }.size == records.size)
            require(pending.distinctBy { it.text("recordId") }.size == pending.size)
            val consent = if (json.has("consent")) json.getJSONObject("consent").let {
                ConsentChange(it.flag("enabled"), it.flag("erase"))
            } else null
            val enabled = json.flag("enabled")
            require(enabled || (pending.isEmpty() && records.isEmpty()))
            require(consent == null || !enabled)
            return Cache(version, enabled, json.count("cursor"), records.associateBy { it.id },
                pending, json.flag("blocked"), json.count("failures", 8).toInt(), json.count("retryAt"), consent)
        }
    }
}
