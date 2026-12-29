package work.velox.launcher.navigation

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlannerTest {
    private val a = GeoPoint(0.1, 0.1001)
    private val b = GeoPoint(0.1, 0.11)
    private val c = GeoPoint(0.11, 0.11)
    private val d = GeoPoint(0.1, 0.1199)
    private val bounds = listOf(.095, .095, .125, .115)
    private val trip = Itinerary(a, listOf(b, c), d, Avoidances(true, true, true))
    private val releases = AtomicInteger()

    private fun region(digest: String = "a".repeat(64), lanes: Boolean = false) = Region(
        CatalogEntry("synthetic-harbour", 1, digest), "Test grid", "Fixture",
        bounds, emptyList(), byteArrayOf(), true, lanes, false
    )

    private fun lease(area: Region = region()) = Lease(area, File("fixture")) { releases.incrementAndGet() }

    private fun GeoPoint.xy() = JSONArray().put(lon).put(lat)

    // A fictional OSRM response with return visits and distinct leg boundaries.
    private fun response(journey: Itinerary): JSONObject {
        val waypoints = JSONArray()
        val legs = JSONArray()
        var distance = 0.0
        val points = journey.points
        points.forEach { waypoints.put(JSONObject().put("location", it.xy()).put("distance", 0.0)) }
        points.zipWithNext().forEach { (start, end) ->
            val span = start.distanceTo(end)
            distance += span
            fun step(at: GeoPoint, arrival: Boolean): JSONObject {
                val maneuver = JSONObject().put("type", if (arrival) "arrive" else "depart")
                    .put("instruction", if (arrival) "Arrive." else "Drive on Pilot Road.")
                val shape = JSONObject().put("type", "LineString")
                    .put("coordinates", JSONArray().put(at.xy()).put(end.xy()))
                return JSONObject().put("maneuver", maneuver).put("geometry", shape)
                    .put("distance", if (arrival) 0.0 else span).put("duration", if (arrival) 0.0 else span / 10)
            }
            legs.put(JSONObject().put("steps", JSONArray().put(step(start, false)).put(step(end, true))))
        }
        val route = JSONObject().put("distance", distance).put("duration", distance / 10).put("legs", legs)
        return JSONObject().put("code", "Ok").put("waypoints", waypoints).put("routes", JSONArray().put(route))
    }

    private suspend fun expect(problem: NavigationProblem, work: suspend () -> Unit) {
        try {
            work()
            fail("Expected $problem")
        } catch (error: NavigationFailure) { assertEquals(problem, error.problem) }
    }

    @Test fun literalSearchNeverAcceptsFtsOperatorsOrUnboundedTerms() = runBlocking {
        assertEquals("\"Pilot*\" \"Road*\"", literalQuery("Pilot Road"))
        assertEquals("\"Market*\" \"OR*\" \"Stop*\"", literalQuery("\"Market\"* OR -Stop"))
        assertEquals("\"لاہور*\"", literalQuery("لاہور"))
        for (text in listOf("  ", "''--***", "x".repeat(65), "a ".repeat(11))) {
            expect(NavigationProblem.Invalid) { literalQuery(text) }
        }
        assertEquals(9, LOCAL_SEARCH.count { it == '?' })
    }

    @Test fun configUsesOnlyOneLocalTileExtractAndNoEndpoint() {
        val archive = File("fixture/my edition/valhalla.tar")
        val config = localConfig(archive)
        assertFalse(config.contains("://"))
        val graph = JSONObject(config).getJSONObject("mjolnir")
        assertEquals(archive.absolutePath, graph.getString("tile_extract"))
        for (key in listOf("tile_dir", "tile_url", "traffic_extract", "admin", "timezone")) {
            assertEquals("", graph.getString(key))
        }
    }

    @Test fun avoidsSelectedRoadTypesAndPreservesStopOrder() {
        val edited = trip.reordered(0, 1)
        assertEquals(listOf(c, b), edited.stops)
        assertEquals(listOf(b, c), trip.stops)
        val query = JSONObject(routeRequest(edited, bounds))
        assertEquals("osrm", query.getString("format"))
        assertEquals("geojson", query.getString("shape_format"))
        val flags = query.getJSONObject("costing_options").getJSONObject("auto")
        assertTrue(listOf("exclude_tolls", "exclude_highways", "exclude_ferries").all(flags::getBoolean))
        val locations = query.getJSONArray("locations")
        assertEquals(4, locations.length())
        assertEquals(c.lat, locations.getJSONObject(1).getDouble("lat"), 0.000001)
        assertEquals(b.lat, locations.getJSONObject(2).getDouble("lat"), 0.000001)
        assertEquals("break", locations.getJSONObject(1).getString("type"))
    }

    @Test fun invalidAndUncoveredPointsNeverReachTheRouter() = runBlocking {
        val planner = OfflinePlanner(lease()) { _, _ -> error("Router invoked") }
        expect(NavigationProblem.Invalid) { planner.routes(trip.copy(origin = GeoPoint(Double.NaN, 0.0))) }
        expect(NavigationProblem.Invalid) { planner.routes(trip.copy(stops = List(9) { b })) }
        expect(NavigationProblem.Invalid) { planner.routes(trip.copy(stops = listOf(a))) }
        expect(NavigationProblem.Coverage) { planner.routes(trip.copy(destination = GeoPoint(.1, .13))) }
        planner.close()
    }

    @Test fun missingRoadsAndBrokenShapesAreDistinctAndDoNotExposeRequests() = runBlocking {
        var raw = """{"code":"NoRoute","message":"private test location"}"""
        val planner = OfflinePlanner(lease()) { _, _ -> raw }
        expect(NavigationProblem.NoRoute) { planner.routes(trip) }
        raw = """{"code":"NoSegment"}"""
        expect(NavigationProblem.Coverage) { planner.routes(trip) }
        raw = """{"code":"Ok"}"""
        expect(NavigationProblem.Data) { planner.routes(trip) }
        val reply = response(trip)
        reply.getJSONArray("waypoints").getJSONObject(1).put("distance", 101.0)
        raw = reply.toString()
        expect(NavigationProblem.Coverage) { planner.routes(trip) }
        reply.getJSONArray("waypoints").getJSONObject(1).put("distance", 0.0)
        reply.getJSONArray("routes").getJSONObject(0).getJSONArray("legs").getJSONObject(1)
            .getJSONArray("steps").getJSONObject(0).getJSONObject("geometry")
            .getJSONArray("coordinates").put(GeoPoint(.1, .13).xy())
        raw = reply.toString()
        expect(NavigationProblem.Coverage) { planner.routes(trip) }
        planner.close()
    }

    @Test fun missedTurnKeepsEveryUnvisitedStopWithoutReplacingCurrentRoute() = runBlocking {
        val remaining = trip.remaining(GeoPoint(.105, .11), 1)
        var request = JSONObject()
        val planner = OfflinePlanner(lease()) { _, body ->
            request = JSONObject(body)
            response(remaining).toString()
        }
        val original = decodeRoutes(response(trip).toString(), region(), trip).single()
        val newPlan = planner.reroute(original, remaining.origin, 1)
        assertEquals(trip, original.itinerary)
        assertEquals(remaining, newPlan.itinerary)
        assertEquals(3, request.getJSONArray("locations").length())
        assertEquals(c, newPlan.itinerary.stops.single())
        assertEquals(d, newPlan.itinerary.destination)
        assertEquals(trip.avoid, newPlan.itinerary.avoid)
        expect(NavigationProblem.Invalid) { planner.reroute(original, remaining.origin, 3) }
        val different = OfflinePlanner(lease(region("b".repeat(64)))) { _, _ -> error("Wrong edition") }
        expect(NavigationProblem.Coverage) { different.reroute(original, remaining.origin, 1) }
        different.close()
        planner.close()
    }

    @Test fun progressInterpolatesAndDoesNotSkipAnUnvisitedStop() {
        val plan = decodeRoutes(response(trip).toString(), region(), trip).single()
        assertEquals(listOf(a, b, c, d), plan.shape)
        val first = plan.progress(GeoPoint(.1, .10505))
        assertEquals(0, first.positionIndex)
        assertEquals(0, first.completedStops)
        assertEquals(a.distanceTo(b) / 2, first.maneuverMeters, 1.0)
        assertEquals("Arrive at stop 1.", plan.steps[first.maneuverIndex].spoken)
        assertEquals(first.remainingMeters / 10, first.remainingSeconds, 0.1)
        val missed = plan.progress(d)
        assertTrue(missed.offRoute)
        assertFalse(missed.arrived)
        assertEquals(0, missed.completedStops)
        val stop = plan.progress(b)
        assertEquals(1, stop.completedStops)
        val second = plan.progress(c, stop.positionIndex)
        assertEquals(2, second.completedStops)
        val arrival = plan.progress(d, second.positionIndex)
        assertTrue(arrival.arrived)
        assertEquals(0.0, arrival.remainingMeters, .001)
        assertEquals(0.0, arrival.remainingSeconds, .001)
    }

    @Test fun laneHintsRequireAnEditionThatSupportsThem() {
        val reply = response(trip)
        val step = reply.getJSONArray("routes").getJSONObject(0).getJSONArray("legs")
            .getJSONObject(0).getJSONArray("steps").getJSONObject(0)
        step.put("intersections", JSONArray("""[{"lanes":[{"indications":["left"],"valid":true,"active":true}]}]"""))
        assertTrue(decodeRoutes(reply.toString(), region(), trip).single().progress(a).lanes.isEmpty())
        val lanes = decodeRoutes(reply.toString(), region(lanes = true), trip).single().progress(a).lanes
        assertTrue(lanes.single().active)
    }

    @Test fun closingDuringARequestHoldsLeaseThenDiscardsTheLateResult() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val planner = OfflinePlanner(lease()) { _, _ ->
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            response(trip).toString()
        }
        val pending = async(Dispatchers.Default) { expect(NavigationProblem.Closed) { planner.routes(trip) } }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        planner.close()
        assertEquals(0, releases.get())
        release.countDown()
        pending.await()
        assertEquals(1, releases.get())
        expect(NavigationProblem.Closed) { planner.search("market") }
        planner.close()
        assertEquals(1, releases.get())
    }
}
