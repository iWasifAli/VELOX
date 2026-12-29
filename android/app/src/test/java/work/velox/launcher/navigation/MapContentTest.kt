package work.velox.launcher.navigation

import java.io.File
import java.net.URI
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.maplibre.android.http.HttpRequest
import org.maplibre.android.http.HttpResponder

class MapContentTest {
    private val digest = "a".repeat(64)
    private val bounds = listOf(.095, .095, .125, .115)
    private val a = GeoPoint(.10, .1001)
    private val b = GeoPoint(.11, .11)
    private val c = GeoPoint(.10, .1199)

    private fun area(style: String = ROADS_V1, id: String = digest) = Region(
        CatalogEntry("synthetic-harbour", 1, id), "Test attribution", "Fixture", bounds,
        listOf(Component("style.json", 301, style), Component("map.pmtiles", 354, digest)),
        byteArrayOf(), true, false, false
    )

    private fun lease(region: Region) = Lease(region, File("/private/tiles #1/edition")) {}

    @Test fun onlyPinnedStyleAndOnePrivateSourceAreAccepted() {
        assertNull(approvedMapStyle(lease(area(style = "b".repeat(64)))))
        val pack = lease(area())
        val text = requireNotNull(approvedMapStyle(pack))
        val style = JSONObject(text)
        assertEquals(8, style.getInt("version"))
        assertFalse(style.has("sprite"))
        assertFalse(style.has("glyphs"))
        val sources = style.getJSONObject("sources")
        assertEquals(3, sources.length())
        val url = sources.getJSONObject("region").getString("url")
        assertTrue(url.startsWith("pmtiles://file:///"))
        assertEquals(File(pack.directory, "map.pmtiles"), File(URI(url.removePrefix("pmtiles://"))))
        for (id in listOf("route", "fix")) {
            val source = sources.getJSONObject(id)
            assertEquals("geojson", source.getString("type"))
            assertFalse(source.has("url"))
            assertEquals(0, source.getJSONObject("data").getJSONArray("features").length())
        }
        assertFalse(text.contains("http", true))
    }

    @Test fun allHttpRequestsFailLocallyWithoutEchoingSensitiveUrls() {
        val blocked = LocalMaps.createHttpRequest()
        var failures = 0
        val response = object : HttpResponder {
            override fun onResponse(
                code: Int, etag: String?, modified: String?, cache: String?, expires: String?,
                retry: String?, limit: String?, body: ByteArray?
            ) = fail("Must never send a request")
            override fun handleFailure(type: Int, message: String?) {
                assertEquals(HttpRequest.PERMANENT_ERROR, type)
                assertEquals("Network maps disabled", message)
                failures++
            }
        }
        for (offline in listOf(false, true)) {
            blocked.executeRequest(response, 0L, "https://invalid.example/private", "", "", "", offline)
            blocked.cancelRequest()
        }
        assertEquals(2, failures)
    }

    @Test fun fixIsClearedOnSignalLossOrCoverageGap() {
        assertNull(area().visibleFix(null))
        assertNull(area().visibleFix(GeoPoint(.09, .12)))
        assertNull(area().visibleFix(GeoPoint(Double.NaN, .12)))
        val point = JSONObject(requireNotNull(area().visibleFix(a)).fixData())
        assertEquals("Point", point.getString("type"))
        assertEquals(a.lon, point.getJSONArray("coordinates").getDouble(0), 0.0)
        assertEquals(a.lat, point.getJSONArray("coordinates").getDouble(1), 0.0)
    }

    @Test fun routeIncludesOrderedStopsAndDestinationOnlyForItsOwnEdition() {
        val trip = Itinerary(a, listOf(b), c)
        val steps = listOf(
            Maneuver("private", "private", 1000.0, 60.0, 0, 0),
            Maneuver("stop", "stop", 0.0, 0.0, 1, 0),
            Maneuver("depart", "depart", 1000.0, 60.0, 1, 1),
            Maneuver("finish", "finish", 0.0, 0.0, 2, 1)
        )
        val plan = RoutePlan(trip, trip.points, steps, 2000.0, 120.0, digest)
        val drawing = requireNotNull(area().drawRoute(plan))
        assertEquals(listOf(a.lon, a.lat, c.lon, b.lat), drawing.bounds)
        assertFalse(drawing.data.contains("private"))
        val features = JSONObject(drawing.data).getJSONArray("features")
        assertEquals(3, features.length())
        val shape = features.getJSONObject(0).getJSONObject("geometry")
        assertEquals("LineString", shape.getString("type"))
        assertEquals(3, shape.getJSONArray("coordinates").length())
        assertEquals(b.lat, features.getJSONObject(1).getJSONObject("geometry")
            .getJSONArray("coordinates").getDouble(1), 0.0)
        assertEquals(c.lon, features.getJSONObject(2).getJSONObject("geometry")
            .getJSONArray("coordinates").getDouble(0), 0.0)
        assertNull(area(id = "b".repeat(64)).drawRoute(plan))
    }
}
