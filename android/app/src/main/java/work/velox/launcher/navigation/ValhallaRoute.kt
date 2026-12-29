package work.velox.launcher.navigation

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

// Only the verified, immutable archive path is supplied at runtime. No region
// configuration, raw request or remote tile URL is accepted from another app.
internal fun localConfig(archive: File): String {
    val config = JSONObject("""
        {
          "mjolnir":{"max_cache_size":64000000,"tile_dir":"","tile_url":"","traffic_extract":"","admin":"","timezone":""},
          "loki":{"actions":["route"],"use_connectivity":true,"logging":{"type":"","long_request":100},
            "service_defaults":{"radius":0,"minimum_reachability":8,"search_cutoff":100,"node_snap_tolerance":5,
              "street_side_tolerance":5,"street_side_max_distance":1000,"heading_tolerance":60}},
          "thor":{"logging":{"type":"","long_request":100},"max_reserved_labels_count_astar":100000,
            "max_reserved_labels_count_bidir_astar":100000,"clear_reserved_memory":true},
          "meili":{"mode":"auto","auto":{"turn_penalty_factor":200,"search_radius":50},
            "default":{"sigma_z":4.07,"gps_accuracy":5,"beta":3,"max_route_distance_factor":5,"max_route_time_factor":5,
              "max_search_radius":100,"breakage_distance":2000,"interpolation_distance":10,"search_radius":50,
              "geometry":false,"route":true,"turn_penalty_factor":0}},
          "service_limits":{
            "auto":{"max_distance":1000000,"max_locations":10,"max_matrix_distance":400000,"max_matrix_location_pairs":2500},
            "pedestrian":{"max_distance":250000,"max_locations":10,"max_matrix_distance":200000,
              "max_matrix_location_pairs":2500,"min_transit_walking_distance":1,"max_transit_walking_distance":10000},
            "skadi":{"max_shape":750000,"min_resample":10},
            "isochrone":{"max_contours":4,"max_time_contour":120,"max_distance":25000,"max_locations":1,"max_distance_contour":200},
            "trace":{"max_distance":200000,"max_gps_accuracy":100,"max_search_radius":100,"max_shape":16000,
              "max_alternates":3,"max_alternates_shape":100},
            "max_exclude_locations":50,"max_reachability":100,"max_radius":200,"max_timedep_distance":500000,
            "max_timedep_distance_matrix":0,"max_alternates":2,"max_exclude_polygons_length":10000,
            "max_distance_disable_hierarchy_culling":0,"allow_hard_exclusions":true}
        }
    """)
    config.getJSONObject("mjolnir").put("tile_extract", archive.absolutePath)
    return config.toString()
}

internal fun routeRequest(itinerary: Itinerary, bounds: List<Double>): String {
    checkRoute(itinerary.stops.size <= 8, NavigationProblem.Invalid)
    val points = itinerary.points
    checkRoute(points.all(GeoPoint::valid), NavigationProblem.Invalid)
    checkRoute(points.all { it.inside(bounds) }, NavigationProblem.Coverage)
    checkRoute(points.zipWithNext().all { (a, b) -> a.distanceTo(b) >= 1 }, NavigationProblem.Invalid)
    val locations = JSONArray()
    points.forEach {
        locations.put(JSONObject().put("lat", it.lat).put("lon", it.lon).put("type", "break").put("search_cutoff", 100))
    }
    val rules = itinerary.avoid
    val auto = JSONObject().put("exclude_tolls", rules.tolls).put("exclude_ferries", rules.ferries)
        .put("exclude_highways", rules.highways)
    return JSONObject().put("locations", locations).put("costing", "auto")
        .put("costing_options", JSONObject().put("auto", auto))
        .put("format", "osrm").put("shape_format", "geojson").put("units", "kilometers")
        .put("language", "en-US").put("voice_instructions", true)
        .put("alternates", if (points.size == 2) 1 else 0).toString()
}

private fun JSONObject.measure(field: String): Double {
    val number = get(field) as? Number ?: throw NavigationFailure(NavigationProblem.Data)
    return number.toDouble().also { checkRoute(it.isFinite() && it >= 0.0) }
}

private fun JSONArray.point(region: Region): GeoPoint {
    checkRoute(length() == 2 && get(0) is Number && get(1) is Number)
    val point = GeoPoint(getDouble(1), getDouble(0))
    checkRoute(point.valid())
    checkRoute(point.inside(region.bounds), NavigationProblem.Coverage)
    return point
}

private fun String.safeLabel(): Boolean = isNotBlank() && length <= 512 && none {
    it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' || it == '<' || it == '>'
}

private fun laneAdvice(step: JSONObject): List<Lane> {
    val nodes = step.optJSONArray("intersections") ?: return emptyList()
    for (n in nodes.length() - 1 downTo 0) {
        val advice = nodes.getJSONObject(n).optJSONArray("lanes") ?: continue
        if (advice.length() !in 1..16) continue
        val lanes = List(advice.length()) { index ->
            val lane = advice.getJSONObject(index)
            val moves = lane.optJSONArray("indications") ?: return emptyList()
            if (moves.length() !in 1..8) return emptyList()
            val directions = List(moves.length()) { moves.getString(it) }
            if (directions.any { !it.safeLabel() || it.length > 32 }) return emptyList()
            Lane(directions, lane.optBoolean("valid", false), lane.optBoolean("active", false))
        }
        if (lanes.any(Lane::valid)) return lanes
    }
    return emptyList()
}

private fun decodePlan(route: JSONObject, region: Region, itinerary: Itinerary): RoutePlan {
    val shape = mutableListOf<GeoPoint>()
    val instructions = mutableListOf<Maneuver>()
    val meters = route.measure("distance")
    val seconds = route.measure("duration")
    checkRoute(meters > 0 && seconds > 0, NavigationProblem.NoRoute)
    val legs = route.getJSONArray("legs")
    checkRoute(legs.length() == itinerary.stops.size + 1)
    val requested = itinerary.points
    for (legIndex in 0 until legs.length()) {
        val steps = legs.getJSONObject(legIndex).getJSONArray("steps")
        checkRoute(steps.length() in 2..4096)
        var endLanes = emptyList<Lane>()
        var announcement: String? = null
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            val maneuver = step.getJSONObject("maneuver")
            val kind = maneuver.getString("type")
            val arrival = i == steps.length() - 1
            checkRoute((i != 0 || kind == "depart") && (arrival == (kind == "arrive")))
            val line = step.getJSONObject("geometry")
            val coordinates = line.getJSONArray("coordinates")
            checkRoute(line.getString("type") == "LineString" && coordinates.length() > 0)
            val start = coordinates.getJSONArray(0).point(region)
            if (shape.isEmpty()) shape.add(start)
            checkRoute(shape.last().distanceTo(start) < 3.0)
            val shapeIndex = shape.lastIndex
            if (i == 0 || arrival) {
                val endpoint = requested[legIndex + if (arrival) 1 else 0]
                checkRoute(endpoint.distanceTo(start) <= 100.0, NavigationProblem.Coverage)
            }
            for (k in 1 until coordinates.length()) {
                val point = coordinates.getJSONArray(k).point(region)
                if (shape.last() != point) shape.add(point)
                checkRoute(shape.size <= 100_000)
            }
            val intermediate = arrival && legIndex < legs.length() - 1
            val text = if (intermediate) "Arrive at stop ${legIndex + 1}." else maneuver.getString("instruction")
            checkRoute(text.safeLabel())
            instructions.add(Maneuver(text, if (intermediate) text else announcement ?: text,
                step.measure("distance"), step.measure("duration"), shapeIndex, legIndex, endLanes,
                cue(kind, maneuver.optString("modifier"), intermediate)))
            if (region.lanes) endLanes = laneAdvice(step)
            // Valhalla puts the next turn's approach prompts on the preceding step.
            announcement = step.optJSONArray("voiceInstructions")?.let { prompts ->
                prompts.optJSONObject(prompts.length() - 1)?.optString("announcement")?.takeIf { it.safeLabel() }
            }
        }
    }
    return RoutePlan(itinerary, shape, instructions, meters, seconds, region.entry.digest)
}

internal fun decodeRoutes(raw: String, region: Region, itinerary: Itinerary): List<RoutePlan> {
    checkRoute(raw.length in 2..4_000_000)
    val reply = JSONObject(raw)
    val status = reply.optString("code")
    if (status != "Ok") {
        throw NavigationFailure(when {
            status == "NoSegment" || reply.optInt("error_code") == 171 -> NavigationProblem.Coverage
            status == "NoRoute" || reply.optInt("error_code") in listOf(170, 442) -> NavigationProblem.NoRoute
            else -> NavigationProblem.Data
        })
    }
    checkRoute((reply.optJSONArray("warnings")?.length() ?: 0) == 0, NavigationProblem.Unsupported)
    val stops = reply.getJSONArray("waypoints")
    val points = itinerary.points
    checkRoute(stops.length() == points.size)
    for (i in points.indices) {
        val stop = stops.getJSONObject(i)
        val snapped = stop.getJSONArray("location").point(region)
        checkRoute(stop.measure("distance") <= 100 && points[i].distanceTo(snapped) <= 100, NavigationProblem.Coverage)
    }
    val routes = reply.getJSONArray("routes")
    checkRoute(routes.length() in 1..3, NavigationProblem.NoRoute)
    return List(routes.length()) { decodePlan(routes.getJSONObject(it), region, itinerary) }
}
