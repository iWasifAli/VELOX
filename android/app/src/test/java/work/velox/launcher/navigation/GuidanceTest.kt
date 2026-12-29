package work.velox.launcher.navigation

import org.junit.Assert.*
import org.junit.Test

class GuidanceTest {
    private val start = GeoPoint(.1, .1001)
    private val first = GeoPoint(.1, .101)
    private val second = GeoPoint(.1, .102)
    private val destination = GeoPoint(.1, .103)
    private val missed = GeoPoint(.1006, .1013)
    private val route = Itinerary(start, listOf(first, second), destination, Avoidances(true, true, true))

    private fun plan(trip: Itinerary = route, digest: String = "region"): RoutePlan {
        val points = trip.points
        val instructions = mutableListOf<Maneuver>()
        var meters = 0.0
        for (i in 0 until points.lastIndex) {
            val distance = points[i].distanceTo(points[i + 1])
            meters += distance
            instructions.add(Maneuver("Private Road", "Private Road", distance, distance / 10, i, i))
            instructions.add(Maneuver("Private place", "Private place", 0.0, 0.0, i + 1, i,
                prompt = cue("arrive", "", i + 1 < points.lastIndex)))
        }
        return RoutePlan(trip, points, instructions, meters, meters / 10, digest)
    }

    private fun Guidance.at(point: GeoPoint, now: Long) = fix(point, now, 4f, now)
    private fun Guidance.departed(): Reroute {
        at(first, 1_000)
        assertNull(at(missed, 2_000).reroute)
        assertNull(at(missed, 3_000).reroute)
        return requireNotNull(at(missed, 4_000).reroute)
    }

    @Test fun nearbyReturnRoadCannotConsumeTheWholeOutboundLeg() {
        val finish = GeoPoint(.10012, start.lon)
        val bend = GeoPoint(.1, .11)
        val back = GeoPoint(finish.lat, bend.lon)
        val shape = listOf(start, bend, back, finish)
        val meters = shape.zipWithNext().sumOf { (a, b) -> a.distanceTo(b) }
        val plan = RoutePlan(Itinerary(start, emptyList(), finish), shape, listOf(
            Maneuver("Depart", "", meters, 240.0, 0, 0),
            Maneuver("Finish", "", 0.0, 0.0, 3, 0)
        ), meters, 240.0, "loop")
        val guide = Guidance(plan)
        val drift = GeoPoint(.10009, start.lon)
        guide.fix(drift, 1_000, 12f, 1_000)
        assertFalse(guide.progress!!.arrived)
        assertTrue(guide.progress!!.remainingMeters > 2_000)
        guide.tick(5_000)
        guide.fix(drift, 6_000, 12f, 6_000)
        assertFalse(guide.progress!!.arrived)
        // Sparse shape points on a long straight must still allow normal travel.
        for (i in 1..11) guide.at(GeoPoint(.1, start.lon + (bend.lon - start.lon) * i / 11), 6_000L + i * 1000)
        guide.at(back, 18_000)
        for (i in 1..11) guide.at(GeoPoint(back.lat, bend.lon - (bend.lon - start.lon) * i / 11), 18_000L + i * 1000)
        assertTrue(guide.progress!!.arrived)
    }

    @Test fun promptsUseStructuredTurnsAndNeverStreetNames() {
        assertEquals(Prompt.Left, cue("turn", "sharp left", false))
        assertEquals(Prompt.KeepRight, cue("fork", "slight right", false))
        assertEquals(Prompt.ExitLeft, cue("off ramp", "left", false))
        assertEquals(Prompt.UTurn, cue("turn", "uturn", false))
        assertEquals(Prompt.Roundabout, cue("roundabout", "left", false))
        assertEquals(Prompt.Maneuver, cue("unknown", "turn right", false))
        assertTrue(Prompt.entries.all { !it.phrase.contains("Private") && it.phrase.none(Char::isDigit) })
    }

    @Test fun staleLostInvalidAndImpossibleFixesSuppressDirections() {
        val guidance = Guidance(plan())
        guidance.at(start, 1_000)
        assertNotNull(guidance.progress)
        guidance.tick(3_000)
        assertEquals(start, guidance.position)
        assertEquals(Prompt.Quiet, guidance.tick(3_001).prompt)
        assertNull(guidance.progress)
        assertNull(guidance.position)
        guidance.fix(start, 4_010, 4f, 4_000)
        assertNull(guidance.position)
        guidance.fix(start, 4_000, 26f, 4_000)
        assertNull(guidance.position)
        guidance.at(start, 5_000)
        guidance.at(destination, 5_050)
        assertNull(guidance.progress)
        guidance.at(start, 6_000)
        guidance.fix(null, 6_001, 4f, 6_001)
        assertNull(guidance.position)
    }

    @Test fun eachApproachSpeaksOnceAndSkippingACallCueDoesNotReplay() {
        val guidance = Guidance(plan())
        val near = GeoPoint(.1, .1005)
        guidance.at(start, 1_000)
        assertEquals(Prompt.StopAhead, guidance.at(near, 2_000).prompt)
        assertNull(guidance.at(near, 3_000).prompt)
        guidance.tick(5_001)
        assertNotEquals(Prompt.StopAhead, guidance.at(near, 6_000).prompt)
        guidance.at(first, 7_000)
        assertEquals(1, guidance.progress?.completedStops)
        guidance.at(second, 8_000)
        assertEquals(2, guidance.progress?.completedStops)
        assertEquals(Prompt.Arrived, guidance.at(destination, 9_000).prompt)
        assertTrue(guidance.progress!!.arrived)
        assertNull(guidance.at(destination, 10_000).prompt)
    }

    @Test fun onlyConsecutiveDistinctMissesStartASingleRequest() {
        val guidance = Guidance(plan())
        guidance.at(missed, 100)
        guidance.at(missed, 100)
        guidance.at(missed, 200)
        assertNull(guidance.at(missed, 300).reroute)
        guidance.at(first, 1_000)
        assertNull(guidance.at(missed, 2_000).reroute)
        assertNull(guidance.at(missed, 3_000).reroute)
        val request = requireNotNull(guidance.at(missed, 4_000).reroute)
        assertSame(request, guidance.pending)
        assertNull(guidance.at(missed, 5_000).reroute)
        guidance.complete(request, null, 5_000)
        for (t in 6..15) assertNull(guidance.at(missed, t * 1000L).reroute)
        assertNotNull(guidance.at(missed, 16_000).reroute)
    }

    @Test fun recoveryKeepsEveryRemainingStopAvoidanceAndEdition() {
        val guidance = Guidance(plan())
        val request = guidance.departed()
        assertEquals(1, request.completedStops)
        val remaining = request.plan.itinerary.remaining(request.position, request.completedStops)
        val result = plan(remaining)
        guidance.complete(request, result, 4_100)
        assertSame(result, guidance.plan)
        assertEquals(listOf(second), guidance.plan.itinerary.stops)
        assertEquals(route.avoid, guidance.plan.itinerary.avoid)
        assertEquals(destination, guidance.plan.itinerary.destination)
        assertFalse(guidance.progress!!.offRoute)
        assertNull(guidance.pending)
    }

    @Test fun reroutingCannotApplyAnElectiveEdit() {
        val remaining = route.remaining(missed, 1)
        for (wrong in listOf(plan(remaining, "different"), plan(remaining.copy(avoid = Avoidances())),
            plan(remaining.copy(stops = emptyList())), plan(remaining.copy(destination = start)))) {
            val original = plan()
            val guidance = Guidance(original)
            val request = guidance.departed()
            guidance.complete(request, wrong, 4_500)
            assertSame(original, guidance.plan)
        }
    }

    @Test fun discardLateRepliesWhenGpsIsLostOrTheDriverHasRejoined() {
        for (rejoin in listOf(false, true)) {
            val original = plan()
            val guidance = Guidance(original)
            val request = guidance.departed()
            if (rejoin) guidance.at(first, 5_000)
            val replacement = plan(route.remaining(missed, 1))
            guidance.complete(request, replacement, if (rejoin) 5_010 else 6_001)
            assertNull(guidance.pending)
            assertSame(original, guidance.plan)
            if (!rejoin) assertNull(guidance.position)
        }
    }
}
