package work.velox.launcher.navigation

import java.io.File
import java.net.URI
import org.json.JSONObject

// Version 1 of the region builder's exact offline style.json. Regions.acquire
// has verified every byte of this edition. Never evaluate a supplied style,
// tile URL, glyph, sprite, external GeoJSON reference or arbitrary expression.
internal const val ROADS_V1 = "08ce3fc75e10d2f65898cac968167177f2811b0cfc09e60e749ad548e5092f60"
internal const val EMPTY_MAP_DATA = """{"type":"FeatureCollection","features":[]}"""

internal fun approvedMapStyle(lease: Lease): String? {
    val region = lease.region
    val style = region.components.singleOrNull { it.name == "style.json" } ?: return null
    if (style.sha != ROADS_V1 || region.components.none { it.name == "map.pmtiles" }) return null
    if (region.bounds[1] < -85.05112878 || region.bounds[3] > 85.05112878) return null
    val file = File(lease.directory, "map.pmtiles")
    val url = URI("file", "", file.absolutePath, null).toASCIIString()
    return """
        {"version":8,
         "sources":{
           "region":{"type":"vector","url":${JSONObject.quote("pmtiles://$url")}},
           "route":{"type":"geojson","data":$EMPTY_MAP_DATA},
           "fix":{"type":"geojson","data":$EMPTY_MAP_DATA}
         },
         "layers":[
           {"id":"base","type":"background","paint":{"background-color":"#0b1320"}},
           {"id":"roads","type":"line","source":"region","source-layer":"roads",
            "paint":{"line-color":"#99bded","line-width":3}},
           {"id":"edge","type":"line","source":"route","filter":["==","${'$'}type","LineString"],
            "layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#002f48","line-width":11}},
           {"id":"route","type":"line","source":"route","filter":["==","${'$'}type","LineString"],
            "layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#22eed4","line-width":6}},
           {"id":"stops","type":"circle","source":"route","filter":["==","${'$'}type","Point"],
            "paint":{"circle-color":"#ffbd53","circle-radius":7,"circle-stroke-width":2,"circle-stroke-color":"#162134"}},
           {"id":"position","type":"circle","source":"fix",
            "paint":{"circle-color":"#2062e8","circle-radius":9,"circle-stroke-width":3,"circle-stroke-color":"#ffffff"}}
         ]}
    """.trimIndent()
}

internal fun Region.visibleFix(point: GeoPoint?) = point?.takeIf { it.valid() && it.inside(bounds) }
internal fun GeoPoint.fixData() = """{"type":"Point","coordinates":[$lon,$lat]}"""

internal class RouteDrawing(val data: String, val bounds: List<Double>)

// Build only on a route change and off the UI thread. No place names, addresses,
// instructions or trip metadata enter the map renderer.
internal fun Region.drawRoute(plan: RoutePlan): RouteDrawing? {
    if (plan.regionDigest != entry.digest || plan.shape.size !in 2..100_000) return null
    var west = 180.0
    var east = -180.0
    var south = 90.0
    var north = -90.0
    val data = buildString {
        append("""{"type":"FeatureCollection","features":[{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[""")
        plan.shape.forEachIndexed { i, point ->
            if (visibleFix(point) == null) return null
            if (i != 0) append(',')
            append('[').append(point.lon).append(',').append(point.lat).append(']')
            west = minOf(west, point.lon)
            east = maxOf(east, point.lon)
            south = minOf(south, point.lat)
            north = maxOf(north, point.lat)
        }
        append("]}}")
        // Mark each snapped stop and the destination on the road.
        for (i in plan.steps.indices) {
            val step = plan.steps[i]
            if (plan.steps.getOrNull(i + 1)?.legIndex == step.legIndex) continue
            val at = plan.shape[step.shapeIndex]
            append(""",{"type":"Feature","properties":{},"geometry":""").append(at.fixData()).append('}')
        }
        append("]}")
    }
    return RouteDrawing(data, listOf(west, south, east, north))
}
