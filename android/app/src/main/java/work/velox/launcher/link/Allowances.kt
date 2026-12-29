package work.velox.launcher.link

import kotlin.math.roundToLong
import java.time.Instant
import java.time.Duration
import java.time.ZoneOffset
import org.json.JSONObject

internal data class UsageSnapshot(val at: Instant, val services: List<Allowance>) {
    val validForMs = Duration.between(at, services.flatMap { listOfNotNull(it.reset, it.overrideUntil) }
        .minOrNull() ?: at).toMillis().coerceIn(0, 300_000)
}

internal data class Allowance(
    val title: String, val unit: String, val period: String, val status: String,
    val used: String, val limit: String, val remaining: String, val reset: Instant?, val overrideUntil: Instant?
)

private const val MIB = 1_048_576L

// Service storage counts are exact multiples of a byte, encoded as fractional MiB.
private fun JSONObject.amount(name: String, fractional: Boolean): Long {
    val number = get(name)
    require(number is Number)
    val value = number.toDouble()
    require(value in 0.0..Int.MAX_VALUE.toDouble())
    val units = if (fractional) value * MIB else value
    return units.roundToLong().also { require(it.toDouble() == units) }
}

private fun amountLabel(value: Long, storage: Boolean): String {
    if (!storage || value % MIB == 0L) return (if (storage) value / MIB else value).toString()
    val mib = value.toBigDecimal().divide(MIB.toBigDecimal())
    return if (mib.scale() <= 3) mib.toPlainString() else if (value < MIB / 1000) "<0.001" else
        "≈" + mib.setScale(3, java.math.RoundingMode.HALF_UP).toPlainString()
}

private fun JSONObject.optionalTime(key: String): Instant? =
    if (get(key) === JSONObject.NULL) null else Instant.parse(getString(key))

// A snapshot is informational only. The service always checks its own limits at operation time.
internal fun readUsage(body: JSONObject): UsageSnapshot {
    val at = Instant.parse(body.getString("asOf"))
    val date = at.atZone(ZoneOffset.UTC).toLocalDate()
    val daily = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
    val monthly = date.withDayOfMonth(1).plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant()
    val services = body.getJSONObject("services")
    val titles = mapOf("traffic" to "Traffic", "weather" to "Weather",
        "passenger" to "Passenger hosting", "storage" to "Cloud backup")
    return UsageSnapshot(at, titles.map { (id, title) ->
        val item = services.getJSONObject(id)
        val storage = id == "storage"
        val unit = when (id) {
            "storage" -> "MiB"
            "passenger" -> "sessions"
            else -> "requests"
        }
        require(item.get("unit") == unit)
        val period = item.getString("period")
        require(if (storage) period == "storage" else period == "daily" || period == "monthly")
        val used = item.amount("used", storage)
        val limit = item.amount("limit", false) * if (storage) MIB else 1L
        val remaining = item.amount("remaining", storage)
        require(remaining == (limit - used).coerceAtLeast(0L))
        val status = item.getString("status")
        require(status == "paused" || status == if (used >= limit) "exhausted" else "available")
        val reset = item.optionalTime("resetAt")
        require(reset == when (period) { "daily" -> daily; "monthly" -> monthly; else -> null })
        val expiry = item.optionalTime("overrideExpiresAt")
        require(expiry == null || expiry > at)
        Allowance(title, unit, period, status, amountLabel(used, storage), amountLabel(limit, storage),
            amountLabel(remaining, storage), reset, expiry)
    })
}
