package work.velox.launcher.navigation

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

enum class NavigationProblem { Coverage, NoRoute, Invalid, Data, Unsupported, Closed }
class NavigationFailure(val problem: NavigationProblem) : Exception(problem.name)

internal fun checkRoute(condition: Boolean, problem: NavigationProblem = NavigationProblem.Data) {
    if (!condition) throw NavigationFailure(problem)
}

data class GeoPoint(val lat: Double, val lon: Double) {
    internal fun valid() = lat in -90.0..90.0 && lon in -180.0..180.0
    internal fun inside(bounds: List<Double>) =
        lat in bounds[1]..bounds[3] && lon in bounds[0]..bounds[2]

    // Local distances only. Regional editions must not cross the antimeridian.
    fun distanceTo(other: GeoPoint) = METERS * hypot(
        (lon - other.lon) * cos((lat + other.lat) * PI / 360), lat - other.lat
    )
}

private const val METERS = 111_195.08
data class Place(val id: Long, val name: String, val address: String, val locality: String, val point: GeoPoint)
internal fun savedMatches(places: List<work.velox.launcher.sync.SavedPlace>, query: String,
                          bounds: List<Double>): List<Place> {
    val term = query.trim()
    return places.mapNotNull { saved ->
        val point = GeoPoint(saved.point.lat, saved.point.lon)
        if (point.inside(bounds) && saved.name.contains(term, ignoreCase = true))
            Place(0L, saved.name, "", "Saved", point)
        else null
    }
}

data class Avoidances(val tolls: Boolean = false, val highways: Boolean = false, val ferries: Boolean = false)

data class Itinerary(
    val origin: GeoPoint,
    val stops: List<GeoPoint>,
    val destination: GeoPoint,
    val avoid: Avoidances = Avoidances()
) {
    val points get() = listOf(origin) + stops + destination

    fun reordered(from: Int, to: Int): Itinerary {
        checkRoute(from in stops.indices && to in stops.indices, NavigationProblem.Invalid)
        return copy(stops = stops.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun remaining(position: GeoPoint, completedStops: Int): Itinerary {
        checkRoute(completedStops in 0..stops.size, NavigationProblem.Invalid)
        return copy(origin = position, stops = stops.drop(completedStops))
    }
}

data class Lane(val indications: List<String>, val valid: Boolean, val active: Boolean)
data class Maneuver(
    val instruction: String, val spoken: String, val meters: Double, val seconds: Double,
    val shapeIndex: Int, val legIndex: Int, val lanes: List<Lane> = emptyList(),
    val prompt: Prompt = Prompt.Maneuver
)

data class RouteProgress(
    val positionIndex: Int,
    val maneuverIndex: Int,
    val completedStops: Int,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val maneuverMeters: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
    val lanes: List<Lane>
)

class RoutePlan internal constructor(
    val itinerary: Itinerary, val shape: List<GeoPoint>, val steps: List<Maneuver>,
    val meters: Double, val seconds: Double, internal val regionDigest: String
) {
    private val length = DoubleArray(shape.size)
    private val time = DoubleArray(shape.size)
    private val ends = steps.filterIndexed { i, s -> steps.getOrNull(i + 1)?.legIndex != s.legIndex }
        .map { it.shapeIndex }

    init {
        checkRoute(shape.size >= 2 && ends.size == itinerary.stops.size + 1 &&
            ends.last() == shape.lastIndex && ends.first() > 0 && ends.zipWithNext().all { it.first < it.second })
        for (i in 1..shape.lastIndex) {
            length[i] = length[i - 1] + shape[i - 1].distanceTo(shape[i])
        }
        checkRoute(length.last() > 0)
        val scale = meters / length.last()
        for (i in length.indices) length[i] *= scale

        // Interpolate along each road segment, so a short, slow leg contributes
        // its actual planned time rather than the speed of the entire route.
        var elapsed = 0.0
        for (i in steps.indices) {
            val begin = steps[i].shapeIndex
            val end = steps.getOrNull(i + 1)?.shapeIndex ?: shape.lastIndex
            if (end > begin) {
                val span = length[end] - length[begin]
                for (at in begin + 1..end) {
                    time[at] = elapsed + steps[i].seconds * (length[at] - length[begin]) / span
                }
            }
            elapsed += steps[i].seconds
        }
        checkRoute(elapsed > 0.0)
        for (i in time.indices) time[i] *= seconds / elapsed
    }

    // Rank only the untraveled part of the current leg. A nearer road behind us,
    // another leg, or a point beyond the end of this leg must not appear ahead.
    internal fun fuelAhead(point: GeoPoint, progress: RouteProgress): Double? {
        val end = ends.getOrNull(progress.completedStops) ?: return null
        val traveled = meters - progress.remainingMeters
        val scale = METERS * cos(point.lat * PI / 180)
        var nearest = Double.POSITIVE_INFINITY
        var ahead = 0.0
        for (i in progress.positionIndex until end) {
            if (length[i] - traveled > 10_000) break
            val a = shape[i]
            val b = shape[i + 1]
            val dx = (b.lon - a.lon) * scale
            val dy = (b.lat - a.lat) * METERS
            val x = (point.lon - a.lon) * scale
            val y = (point.lat - a.lat) * METERS
            val t = (x * dx + y * dy) / (dx * dx + dy * dy)
            if (!t.isFinite()) continue
            val fraction = t.coerceIn(0.0, 1.0)
            val distance = hypot(x - fraction * dx, y - fraction * dy)
            if (distance < nearest) {
                nearest = distance
                // An earlier segment's clamped endpoint may also be within
                // range of a station beyond the next planned stop.
                ahead = if (i + 1 == end && t > 1) 0.0
                    else length[i] + (length[i + 1] - length[i]) * fraction - traveled
            }
        }
        return ahead.takeIf { nearest <= 1000 && ahead in 300.0..10_000.0 }
    }

    /**
     * Supply a fresh reliable fix and the previous positionIndex. A projection
     * cannot skip across the next unvisited stop, even on a road used twice.
     * offRoute is a suggestion. Require sustained misses before recalculating.
     */
    internal fun progress(position: GeoPoint, fromIndex: Int = 0, limitMeters: Double = meters): RouteProgress {
        checkRoute(position.valid() && fromIndex in shape.indices, NavigationProblem.Invalid)
        val leg = ends.take(itinerary.stops.size).count { it <= fromIndex }
        val end = ends[leg]
        var nearest = Double.POSITIVE_INFINITY
        var index = fromIndex
        var fraction = 0.0
        val lonScale = METERS * cos(position.lat * PI / 180)
        for (i in minOf(fromIndex, end - 1) until end) {
            // A parallel return road can be closer than the outbound lane. Only
            // match points reachable since the last reliable projection.
            if (length[i] > limitMeters) break
            val a = shape[i]
            val b = shape[i + 1]
            val x = (position.lon - a.lon) * lonScale
            val y = (position.lat - a.lat) * METERS
            val dx = (b.lon - a.lon) * lonScale
            val dy = (b.lat - a.lat) * METERS
            val span = dx * dx + dy * dy
            if (span == 0.0) continue
            val t = ((x * dx + y * dy) / span).coerceIn(0.0, 1.0)
            if (length[i] + t * (length[i + 1] - length[i]) > limitMeters) continue
            val distance = hypot(x - t * dx, y - t * dy)
            if (distance < nearest) {
                nearest = distance
                index = i
                fraction = t
            }
        }
        val missed = nearest > 40.0
        // An off-route fix must not advance the cursor or consume a stop.
        if (missed) {
            index = fromIndex
            fraction = 0.0
        }
        fun interpolate(values: DoubleArray) = values[index] +
            fraction * (values[minOf(index + 1, end)] - values[index])
        val reached = !missed && length[end] - interpolate(length) <= 25.0 &&
            position.distanceTo(shape[end]) <= 20.0
        if (reached) {
            index = end
            fraction = 0.0
        } else if (!missed && fraction >= 1.0 && index + 1 < end) {
            index++
            fraction = 0.0
        }
        val traveled = interpolate(length)
        val next = steps.indexOfFirst { it.shapeIndex > index }.let { if (it == -1) steps.lastIndex else it }
        val arrived = reached && end == shape.lastIndex
        return RouteProgress(
            index, next, leg + if (reached && !arrived) 1 else 0,
            (meters - traveled).coerceAtLeast(0.0),
            (seconds - interpolate(time)).coerceAtLeast(0.0),
            (length[steps[next].shapeIndex] - traveled).coerceAtLeast(0.0),
            missed, arrived, if (missed || arrived) emptyList() else steps[next].lanes
        )
    }
}
