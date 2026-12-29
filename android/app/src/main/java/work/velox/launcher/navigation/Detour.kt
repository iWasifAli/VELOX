package work.velox.launcher.navigation

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.ceil

internal enum class FuelCommand { Find, FindQuieter, Next, Decline, Add }

// Match the whole on-device transcript. A provider cannot construct this action.
private val fuelRequest = Regex(
    "(?:find|show) (?:me )?(?:a )?(?:petrol station|gas station|fuel station|petrol pump|fuel)" +
        "(?: (?:on|along) (?:my|the) route)?(?: avoid a (?:big|long) detour)?" +
        "(?: and (turn (?:the )?music down|lower the volume|turn it down|volume down))?"
)

internal fun fuelCommand(phrase: String): FuelCommand? {
    if (phrase.length > 160) return null
    val text = phrase.lowercase().trim().trimEnd('.', '?', '!').replace(Regex("[ ,]+"), " ")
    return when (text) {
        "what about the next one", "another station", "next station" -> FuelCommand.Next
        "decline the stop", "decline this stop", "no", "no thanks", "skip this stop" -> FuelCommand.Decline
        "add this stop", "add this station", "confirm this stop" -> FuelCommand.Add
        else -> fuelRequest.matchEntire(text)?.let {
            if (it.groups[1] == null) FuelCommand.Find else FuelCommand.FindQuieter
        }
    }
}

private val shortLabel = Regex("[\\p{L}][\\p{L}\\p{M}0-9&.' -]{0,21}")

private val directive = Regex("""\b(turn|exit|drive|left|right|follow|call|confirm|cancel|stop)\b""", RegexOption.IGNORE_CASE)

internal class FuelSearch(
    val plan: RoutePlan, val origin: GeoPoint, val progress: RouteProgress, val miles: Boolean = false
) {
    private val remaining = plan.itinerary.remaining(origin, progress.completedStops)

    fun current(route: RoutePlan, step: RouteProgress?) = route === plan && step != null &&
        !step.arrived && !step.offRoute && step.completedStops == progress.completedStops &&
        step.maneuverIndex == progress.maneuverIndex && step.maneuverMeters >= 200.0

    // Bound CPU and memory even in a dense city. Check real travel time, not just
    // straight-line distance, and preserve every remaining stop and avoidance.
    suspend fun best(
        places: List<Place>, excluded: Set<Long> = emptySet(), skippedLabels: Set<String> = emptySet(),
        route: suspend (Itinerary) -> RoutePlan
    ): FuelPick? {
        if (!current(plan, progress) || remaining.stops.size >= 8) return null
        val candidates = places.mapNotNull { station ->
            if (station.id in excluded || !shortLabel.matches(station.name) ||
                directive.containsMatchIn(station.name) || !station.point.valid() ||
                remaining.points.any { it.distanceTo(station.point) < 100 }) return@mapNotNull null
            plan.fuelAhead(station.point, progress)?.let { station to it }
        }.sortedBy { it.second }.distinctBy { it.first.point }.take(3)
        var best: FuelPick? = null
        for ((station, ahead) in candidates) {
            currentCoroutineContext().ensureActive()
            val request = remaining.copy(stops = listOf(station.point) + remaining.stops)
            val next = try { route(request) } catch (_: NavigationFailure) { continue }
            if (next.itinerary != request || next.regionDigest != plan.regionDigest) continue
            val added = next.seconds - progress.remainingSeconds
            if (!added.isFinite() || added > 300.0 || next.seconds >= (best?.route?.seconds ?: Double.MAX_VALUE)) continue
            val start = next.progress(origin, limitMeters = 100.0)
            if (start.offRoute || start.completedStops != 0 || start.maneuverMeters < 200.0) continue
            val pick = FuelPick(this, station, ahead, next, ceil(added / 60.0).toInt().coerceAtLeast(0))
            if (pick.labelKey !in skippedLabels) best = pick
        }
        return best
    }
}

internal class FuelPick(
    val search: FuelSearch, val station: Place, val ahead: Double, val route: RoutePlan, val minutes: Int
) {
    private val range = String.format(java.util.Locale.ROOT, "%.1f",
        ahead / if (search.miles) 1609.344 else 1000.0)
    val labelKey = station.name.lowercase().filter { it.isLetterOrDigit() } + "|" + range
    private val extra = when (minutes) {
        0 -> "No extra driving time"
        1 -> "Adds up to 1 minute"
        else -> "Adds $minutes minutes"
    }
    val caption = range + (if (search.miles) " mi" else " km") +
        (if (minutes == 0) " · No delay" else " · +$minutes min") + " · " + station.name
    val speech = station.name + ". About " + range +
        (if (search.miles) " miles" else " kilometers") + " ahead. $extra. Add stop?"
}

internal class FuelOffer(
    val pick: FuelPick, val shown: Long, val skipped: Set<Long> = emptySet(),
    val skippedLabels: Set<String> = emptySet()
) {
    fun current(route: RoutePlan, step: RouteProgress?, now: Long): Boolean =
        now - shown in 0L until 15_000 && pick.search.current(route, step) &&
            pick.ahead - (pick.search.progress.remainingMeters - step!!.remainingMeters) >= 200.0
}

// One object per search / announcement / decision. UI and on-device recognition
// callbacks must still hold precisely that object when their result arrives.
internal class FuelReview(
    val search: FuelSearch, val started: Long, val volume: String?,
    val offer: FuelOffer? = null, val heard: Boolean = false
) {
    fun current(route: RoutePlan, step: RouteProgress?, now: Long): Boolean =
        offer?.current(route, step, now)
            ?: (now - started in 0L until 10_000 && search.current(route, step))

    fun permits(expected: FuelReview?, route: RoutePlan, step: RouteProgress?, now: Long): Boolean =
        expected === this && offer != null && heard && current(route, step, now)

    fun decide(expected: FuelReview?, add: Boolean, guide: Guidance, now: Long): Boolean =
        add && offer != null && permits(expected, guide.plan, guide.progress, now) &&
            guide.addFuelStop(offer, now)
}
