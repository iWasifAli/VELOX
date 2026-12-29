package work.velox.launcher.trip

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import work.velox.launcher.navigation.Avoidances
import work.velox.launcher.navigation.GeoPoint
import work.velox.launcher.navigation.Place
import work.velox.launcher.sync.uuid

internal const val MAX_ROUTES = 32

/** A reusable plan has no previous origin, journey time, address, trace or map identifier. */
class FavoriteRoute private constructor(
    val id: String, val name: String, val waypoints: List<Place>, val avoid: Avoidances
) {
    init {
        require(name.length in 1..48 && name.isNotBlank() && name.none { it.isISOControl() || it.category == CharCategory.FORMAT })
        require(waypoints.size in 1..9 && waypoints.all { it.point.valid() && it.name.length <= 512 })
    }

    fun inside(bounds: List<Double>) = waypoints.all { it.point.inside(bounds) }

    internal fun encode() = JSONObject().put("name", name)
        .put("tolls", avoid.tolls).put("highways", avoid.highways).put("ferries", avoid.ferries)
        .put("points", JSONArray().apply {
            for (place in waypoints) put(JSONObject().put("name", place.name)
                .put("lat", place.point.lat).put("lon", place.point.lon))
        }).toString()

    companion object {
        private fun waypoint(name: String, point: GeoPoint) = Place(0L, name, "", "Favorite", point)
        fun create(name: String, stops: List<Place>, finish: Place, avoid: Avoidances) =
            FavoriteRoute(UUID.randomUUID().toString(), name.trim(),
                (stops + finish).map { waypoint(it.name, it.point) }, avoid)

        internal fun decode(id: String, data: String): FavoriteRoute {
            val row = JSONObject(data)
            val points = row.getJSONArray("points")
            require(points.length() in 1..9)
            return FavoriteRoute(uuid(id).toString(), row.getString("name"), List(points.length()) {
                val item = points.getJSONObject(it)
                waypoint(item.getString("name"), GeoPoint(item.getDouble("lat"), item.getDouble("lon")))
            }, Avoidances(row.getBoolean("tolls"), row.getBoolean("highways"), row.getBoolean("ferries")))
        }
    }
}

internal fun Journal.milestones(miles: Boolean): List<String> {
    val units = totalMeters / if (miles) 1609.344 else 1000.0
    return listOfNotNull(
        listOf(5, 10, 25, 50, 100, 250, 500, 1000).lastOrNull { history.size >= it }?.let { "$it trips" },
        listOf(50, 100, 500, 1000, 5000, 10000, 50000, 100000).lastOrNull { units >= it }
            ?.let { "$it " + if (miles) "mi" else "km" }
    )
}
