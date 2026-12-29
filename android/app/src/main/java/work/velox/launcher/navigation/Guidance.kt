package work.velox.launcher.navigation

/** Fixed maneuver cues contain no coordinates, names or road text. */
enum class Prompt(val phrase: String) {
    Quiet(""),
    Left("Prepare to turn left."),
    Right("Prepare to turn right."),
    KeepLeft("Keep left ahead."),
    KeepRight("Keep right ahead."),
    ExitLeft("Take the exit on the left."),
    ExitRight("Take the exit on the right."),
    Roundabout("Roundabout ahead."),
    UTurn("U-turn ahead."),
    Continue("Continue straight ahead."),
    StopAhead("Your next stop is ahead."),
    Destination("Your destination is ahead."),
    Arrived("You have arrived."),
    Maneuver("Maneuver ahead.")
}

internal fun cue(kind: String, modifier: String, stop: Boolean): Prompt = when (kind) {
    "arrive" -> if (stop) Prompt.StopAhead else Prompt.Destination
    "rotary", "roundabout", "roundabout turn" -> Prompt.Roundabout
    "turn", "end of road", "fork", "off ramp", "on ramp", "merge", "continue" -> when {
        modifier == "uturn" -> Prompt.UTurn
        modifier == "straight" -> Prompt.Continue
        modifier in listOf("left", "slight left", "sharp left") -> when (kind) {
            "off ramp" -> Prompt.ExitLeft
            "turn", "end of road" -> Prompt.Left
            "fork" -> Prompt.KeepLeft
            else -> Prompt.Maneuver
        }
        modifier in listOf("right", "slight right", "sharp right") -> when (kind) {
            "off ramp" -> Prompt.ExitRight
            "turn", "end of road" -> Prompt.Right
            "fork" -> Prompt.KeepRight
            else -> Prompt.Maneuver
        }
        else -> Prompt.Maneuver
    }
    else -> Prompt.Maneuver
}

class Reroute internal constructor(
    val plan: RoutePlan, val position: GeoPoint, val completedStops: Int, internal val started: Long
)

data class GuidanceUpdate(val prompt: Prompt? = null, val reroute: Reroute? = null)

/**
 * Main-thread session for one confirmed itinerary. Times use Android elapsedRealtime.
 * The caller supplies permitted, non-mock fixes only. Silence consumes the cue, so
 * a missed maneuver cannot play later when the driver returns from a call.
 */
class Guidance(plan: RoutePlan) {
    var plan = plan
        private set
    var position: GeoPoint? = null
        private set
    var progress: RouteProgress? = null
        private set
    var pending: Reroute? = null
        private set

    private var cursor = 0
    private var traveled = 0.0
    private var measured = -1L
    private var precision = 0f
    private var spoken = -1
    private var misses = 0
    private var firstMiss = 0L
    private var retryAt = 0L

    private fun lost(): GuidanceUpdate {
        position = null
        progress = null
        pending = null
        misses = 0
        return GuidanceUpdate(Prompt.Quiet)
    }

    fun tick(nowMs: Long): GuidanceUpdate {
        if (position == null || nowMs - measured !in 0L..2_000L) return lost()
        if (pending?.let { nowMs - it.started > 8_000 } == true) pending = null
        return GuidanceUpdate()
    }

    fun fix(point: GeoPoint?, measuredMs: Long, accuracyMeters: Float, nowMs: Long): GuidanceUpdate {
        if (point == null || !point.valid() || measuredMs < 0 || nowMs - measuredMs !in 0L..2_000L ||
            accuracyMeters !in 0.01f..25f) return lost()
        if (measuredMs <= measured) return tick(nowMs)
        val elapsed = measuredMs - measured
        if (elapsed > 2_000L) lost()
        val previous = position
        val distance = previous?.distanceTo(point) ?: 0.0
        if (distance > 0.125 * elapsed + accuracyMeters + precision) return lost()
        val speed = (distance * 1000.0 / elapsed).coerceAtMost(50.0)
        measured = measuredMs
        precision = accuracyMeters
        position = point
        // After a GPS gap retain the last matched distance. A sustained miss
        // can trigger recovery without ever skipping the rest of the leg.
        val horizon = if (previous == null) 120.0 else distance * 1.6 + 45.0
        val step = plan.progress(point, cursor, traveled + horizon)
        if (!step.offRoute) return follow(step, speed)
        progress = step
        if (misses++ == 0) firstMiss = measuredMs
        tick(nowMs)
        if (pending == null && misses >= 3 && measuredMs - firstMiss >= 2_000 && nowMs >= retryAt) {
            val request = Reroute(plan, point, step.completedStops, nowMs)
            pending = request
            retryAt = nowMs + 12_000
            return GuidanceUpdate(Prompt.Quiet, request)
        }
        return GuidanceUpdate(Prompt.Quiet)
    }

    private fun follow(next: RouteProgress, speed: Double): GuidanceUpdate {
        misses = 0
        pending = null
        cursor = next.positionIndex
        traveled = plan.meters - next.remainingMeters
        val before = progress
        progress = next
        val index = next.maneuverIndex
        val cue = when {
            next.arrived && before?.arrived != true -> Prompt.Arrived
            next.arrived -> null
            spoken != index && next.maneuverMeters in 10.0..maxOf(80.0, speed * 7.0) -> {
                spoken = index
                plan.steps[index].prompt
            }
            before?.maneuverIndex != index -> Prompt.Quiet
            else -> null
        }
        return GuidanceUpdate(cue)
    }

    /** Apply only the reviewed plan, from a current fix still on its approach. */
    internal fun addFuelStop(offer: FuelOffer, now: Long): Boolean {
        val here = position ?: return false
        val step = progress ?: return false
        if (pending != null || now - measured !in 0..2000 || !offer.current(plan, step, now)) return false
        val pick = offer.pick
        val remaining = plan.itinerary.remaining(pick.search.origin, step.completedStops)
        if (pick.route.regionDigest != plan.regionDigest ||
            pick.route.itinerary != remaining.copy(stops = listOf(pick.station.point) + remaining.stops)) return false
        val traveled = (pick.search.progress.remainingMeters - step.remainingMeters).coerceAtLeast(0.0)
        val next = pick.route.progress(here, limitMeters = 120.0 + traveled * 1.6)
        if (next.offRoute || next.arrived || next.completedStops != 0 || next.maneuverMeters < 200 ||
            next.maneuverIndex != pick.route.progress(pick.search.origin, limitMeters = 100.0).maneuverIndex ||
            next.remainingSeconds - step.remainingSeconds > pick.minutes * 60) return false
        plan = pick.route
        spoken = -1
        follow(next, 0.0)
        return true
    }

    /** A failed, late or elective alternative never replaces the selected route. */
    fun complete(request: Reroute, replacement: RoutePlan?, nowMs: Long): GuidanceUpdate {
        val update = tick(nowMs)
        if (pending !== request) return update
        pending = null
        val origin = position ?: return update
        if (replacement == null || request.plan !== plan || progress?.offRoute != true ||
            replacement.regionDigest != plan.regionDigest ||
            replacement.itinerary != plan.itinerary.remaining(request.position, request.completedStops)) return update
        val next = replacement.progress(origin, limitMeters = 120.0 + request.position.distanceTo(origin) * 1.6)
        if (next.offRoute) return update
        plan = replacement
        spoken = -1
        return follow(next, 0.0)
    }
}
