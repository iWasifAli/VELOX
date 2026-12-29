package work.velox.launcher.trip

import java.util.Locale
import java.util.UUID
import org.json.JSONObject
import work.velox.launcher.MotionWindow

fun distance(meters: Double, miles: Boolean): String =
    if (miles) String.format(Locale.ROOT, "%.2f mi", meters / 1609.344)
    else String.format(Locale.ROOT, "%.2f km", meters / 1000)

fun duration(ms: Long): String {
    val seconds = ms / 1000
    return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

data class Position(val latitude: Double, val longitude: Double, val elapsedMs: Long) {
    fun usable(now: Long, parked: Boolean) = parked && fresh(now)
    internal fun fresh(now: Long) = now - elapsedMs in 0..MotionWindow.FRESH_MS &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0
}

data class Summary(
    val id: String, val startedAt: Long, val durationMs: Long, val meters: Double,
    val partial: Boolean, val favorite: Boolean = false
) {
    fun resume(now: Long) = Drive(id, startedAt, now, durationMs, meters, true)
    fun card(miles: Boolean) =
        "VELOX drive · " + distance(meters, miles) + (if (partial) " (partial)" else "") + " · " + duration(durationMs)

    fun encode(): String = JSONObject().put("id", id).put("startedAt", startedAt)
        .put("elapsed", durationMs).put("meters", meters).put("partial", partial)
        .put("favorite", favorite).toString()

    companion object {
        fun decode(raw: String) = JSONObject(raw).run {
            Summary(getString("id"), getLong("startedAt"), getLong("elapsed"), getDouble("meters"),
                getBoolean("partial"), getBoolean("favorite"))
        }
    }
}

// Monotonic time is valid only within this run. Recovery starts a new segment.
// Integrating consecutive confirmed GPS speeds needs no stored route or endpoints.
data class Drive(
    val id: String, val startedAt: Long, private val since: Long,
    private val previousDuration: Long = 0, val meters: Double = 0.0,
    val partial: Boolean = false, private val last: Long? = null, private val speed: Float = 0f
) {
    companion object {
        fun start(epochMs: Long, now: Long) = Drive(UUID.randomUUID().toString(), epochMs, now)
    }

    fun elapsed(now: Long): Long = previousDuration + (now - since).coerceAtLeast(0)
    fun summary(now: Long) = Summary(id, startedAt, elapsed(now), meters, partial)
    fun lost() = if (partial && last == null) this else copy(last = null, speed = 0f, partial = true)
    fun tick(now: Long) = if (now - (last ?: since) > MotionWindow.FRESH_MS) lost() else this

    fun measure(at: Long, mps: Float?, now: Long): Drive {
        // The receiver may deliver an otherwise valid sample taken just before Start.
        if (last == null && at < since && now >= since && now - at in 0..MotionWindow.FRESH_MS &&
            mps != null && mps in 0f..125f) return this
        if (mps == null || mps !in 0f..125f || at < since || now - at !in 0..MotionWindow.FRESH_MS ||
            last != null && at <= last) return lost()
        val segment = tick(at)
        val step = if (mps <= .2f) 0f else mps
        val added = segment.last?.let { (at - it) * (segment.speed + step).toDouble() / 2000.0 } ?: 0.0
        return segment.copy(meters = meters + added, last = at, speed = step)
    }
}
