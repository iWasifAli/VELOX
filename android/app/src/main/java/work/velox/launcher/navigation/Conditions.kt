package work.velox.launcher.navigation

import java.time.Instant
import kotlin.math.cos
import kotlin.math.hypot
import org.json.JSONArray
import org.json.JSONObject

internal enum class ConditionService(val key: String) { Weather("weather"), Traffic("traffic") }

internal class Conditions(
    val summary: String,
    val observedAt: Instant? = null,
    private val expiresAt: Instant? = null,
    private val received: Long = 0L,
    private val remainingMs: Long = 0L,
    val credit: String = "",
    val closed: Boolean = false,
    val delaySeconds: Long? = null,
    private val rain: Boolean? = null
) {
    fun currentRain(now: Instant, elapsed: Long): Boolean? = rain?.takeIf { fresh(now, elapsed) }

    // Revocation removes the linked report. Keep only a local warning with the original deadline.
    fun afterUnlink(now: Instant, elapsed: Long): Conditions? =
        if (closed && fresh(now, elapsed)) Conditions(
            "Earlier closure warning. Choose another route.", observedAt, expiresAt, received, remainingMs,
            closed = true
        ) else null

    fun retainClosure(update: Conditions, now: Instant, elapsed: Long) =
        closed && fresh(now, elapsed) && (!update.fresh(now, elapsed) || update.observedAt!! < observedAt!!)

    fun fresh(now: Instant, elapsed: Long) = observedAt != null && expiresAt != null &&
        !now.isBefore(observedAt) && now.isBefore(expiresAt) && elapsed - received in 0L until remainingMs
}

private fun JSONObject.exact(vararg fields: String) {
    require(length() == fields.size && fields.all { has(it) && !isNull(it) })
}

private fun JSONObject.visible(field: String, size: Int): String {
    val text = get(field)
    require(text is String && text.isNotBlank() && text.codePointCount(0, text.length) <= size)
    require(text.none { it.isISOControl() || it.category == CharCategory.FORMAT })
    return text
}

private fun JSONObject.utc(field: String): Instant {
    val raw = visible(field, 20)
    val time = runCatching { Instant.parse(raw) }.getOrNull()
    require(time != null && time.nano == 0 && time.toString() == raw)
    return time
}

private fun JSONArray.point(bounds: List<Double>): GeoPoint {
    require(length() == 2 && get(0) is Number && get(1) is Number)
    return GeoPoint(getDouble(1), getDouble(0)).also { require(it.inside(bounds)) }
}

// Signed-distance projections are local. Skip ambiguous points on loops and parallel roads.
// This work runs off the UI thread and never sends the route to a service.
private class RouteDistance(val shape: List<GeoPoint>) {
    private val lengths = DoubleArray(shape.size)
    init {
        for (i in 1 until shape.size) lengths[i] = lengths[i-1] + shape[i-1].distanceTo(shape[i])
    }

    fun locate(point: GeoPoint): Double? {
        val scale = 111195.08 * cos(Math.toRadians(point.lat))
        var along: Double? = null
        var best = 12.0
        for (index in 1 until shape.size) {
            val a = shape[index - 1]
            val b = shape[index]
            if (point.lat < minOf(a.lat, b.lat) - .00012 || point.lat > maxOf(a.lat, b.lat) + .00012) continue
            val x = (point.lon - a.lon) * scale
            val y = (point.lat - a.lat) * 111195.08
            val dx = (b.lon - a.lon) * scale
            val dy = (b.lat - a.lat) * 111195.08
            val span = dx*dx + dy*dy
            if (span == 0.0) continue
            val t = ((x*dx + y*dy) / span).coerceIn(0.0, 1.0)
            val distance = hypot(x - t * dx, y - t * dy)
            if (distance > 12.0) continue
            val at = lengths[index - 1] + t * (lengths[index] - lengths[index - 1])
            if (along != null && kotlin.math.abs(along - at) > 30.0) return null
            if (distance <= best) { best = distance; along = at }
        }
        return along
    }
}

private data class Impact(val start: Double, val end: Double, val delay: Long, val closed: Boolean)

private fun impacts(data: JSONObject, shape: List<GeoPoint>, bounds: List<Double>): List<Impact> {
    data.exact("incidents")
    val rows = data.getJSONArray("incidents")
    require(rows.length() <= 128)
    val road = RouteDistance(shape)
    return (0 until rows.length()).mapNotNull { i ->
        val row = rows.getJSONObject(i)
        row.exact("kind", "from", "to", "delaySeconds")
        val kind = row.visible("kind", 16)
        require(kind in listOf("closure", "congestion", "construction", "incident"))
        val delay = row.get("delaySeconds")
        require((delay is Int || delay is Long) && row.getLong("delaySeconds") in 0..21600)
        val from = row.getJSONArray("from").point(bounds)
        val to = row.getJSONArray("to").point(bounds)
        require(from != to)
        val begin = road.locate(from) ?: return@mapNotNull null
        val end = road.locate(to) ?: return@mapNotNull null
        if (end - begin !in 5.0..(1.5 * from.distanceTo(to) + 15)) return@mapNotNull null
        Impact(begin, end, row.getLong("delaySeconds"), kind == "closure")
    }.sortedBy { it.start }
}

// Use the largest delay per overlapping cluster. Sums would double-count duplicate reports.
private fun combinedDelay(impacts: List<Impact>): Long {
    var end = -1.0
    var longest = 0L
    var total = 0L
    for (part in impacts) {
        if (part.start >= end) { total += longest; longest = 0L }
        longest = maxOf(longest, part.delay)
        end = maxOf(end, part.end)
    }
    return total + longest
}

internal fun readConditions(reply: JSONObject, service: ConditionService, entry: CatalogEntry,
                            bounds: List<Double>, shape: List<GeoPoint>, now: Instant, elapsed: Long,
                            temperature: (Double) -> String = { "$it °C" }): Conditions {
    require(reply.get("service") == service.key && reply.get("region") == entry.region &&
        reply.get("editionDigest") == entry.digest)
    val common = arrayOf("service", "region", "editionDigest", "status")
    val status = reply.get("status")
    if (status != "available") {
        reply.exact(*common)
        return Conditions(when (status) {
            "uncovered" -> "No verified regional coverage."
            "stale" -> "Reports are out of date."
            "unavailable" -> "Service unavailable."
            else -> throw IllegalArgumentException()
        })
    }
    reply.exact(*common, "observedAt", "expiresAt", "source", "attribution", service.key)
    val observed = reply.utc("observedAt")
    val until = reply.utc("expiresAt")
    val limit = if (service == ConditionService.Weather) 3600L else 300L
    require(!observed.isAfter(now) && until.isAfter(now) && !until.isAfter(observed.plusSeconds(limit)))
    val credit = reply.visible("source", 80) + " · " + reply.visible("attribution", 240)
    val body = reply.getJSONObject(service.key)
    var closed = false
    var delay: Long? = null
    var rain: Boolean? = null
    val summary = if (service == ConditionService.Weather) {
        body.exact("condition", "temperatureC")
        val degrees = body.get("temperatureC")
        require(degrees is Number && degrees.toDouble() in -100.0..65.0)
        val condition = body.visible("condition", 12)
        require(condition in setOf("clear", "cloudy", "rain", "snow", "fog", "storm", "dust", "mixed"))
        rain = condition == "rain"
        "Regional weather · ${temperature(degrees.toDouble())} · $condition"
    } else {
        val relevant = impacts(body, shape, bounds)
        closed = relevant.any { it.closed }
        when {
            closed -> "Road closure reported on this route. Choose another route."
            relevant.isEmpty() -> "No matching reports. Traffic conditions are unknown."
            else -> {
                delay = combinedDelay(relevant)
                if (delay == 0L) "Incident reported. Delay unknown."
                else "Reported delay · about ${(delay + 59) / 60} min"
            }
        }
    }
    return Conditions(summary, observed, until, elapsed, until.toEpochMilli() - now.toEpochMilli(), credit, closed, delay, rain)
}
