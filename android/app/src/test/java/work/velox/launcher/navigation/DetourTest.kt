package work.velox.launcher.navigation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DetourTest {
    private fun point(x: Double, y: Double = 0.0) = GeoPoint(y / 111195.0, x / 111195.0)
    private val trip = Itinerary(point(0.0), listOf(point(2000.0)), point(3600.0), Avoidances(true, true, true))
    private val one = Place(1, "Voyage Station", "private road", "somewhere", point(950.0, 50.0))
    private val two = Place(2, "Second", "", "", point(1200.0, 40.0))
    private fun plan(it: Itinerary = trip, extra: Double = 0.0, digest: String = "same"): RoutePlan {
        val steps = mutableListOf<Maneuver>()
        val points = it.points
        points.zipWithNext().forEachIndexed { i, (start, end) ->
            val distance = start.distanceTo(end)
            steps += Maneuver("private", "", distance, distance / 10, i, i)
            steps += Maneuver("private", "", 0.0, 0.0, i + 1, i)
        }
        val meters = steps.sumOf { it.meters }
        return RoutePlan(it, points, steps, meters, meters / 10 + extra, digest)
    }
    private fun guideWithFix() = Guidance(plan()).apply { fix(trip.origin, 1000, 5f, 1000) }
    private fun Guidance.search() = FuelSearch(plan, position!!, progress!!)
    private suspend fun Guidance.offer(at: Long = 1000L) =
        FuelOffer(search().best(listOf(one)) { plan(it) }!!, at)

    @Test fun compoundIsOneVolumeStepAndFollowUpsAreDistinct() {
        for (size in listOf("big", "long")) {
            assertEquals(FuelCommand.FindQuieter,
                fuelCommand("Find a petrol station on my route, avoid a $size detour, and turn the music down."))
        }
        assertEquals(FuelCommand.Find, fuelCommand("find a gas station on my route"))
        assertEquals(FuelCommand.Next, fuelCommand("What about the next one?"))
        assertEquals(FuelCommand.Decline, fuelCommand("No thanks"))
        assertEquals(FuelCommand.Add, fuelCommand("Add this stop"))
        for (bad in listOf("no, add this stop", "yes or no", "next", "add a stop near me",
            "don't turn down the music and find fuel", "find petrol and call", "confirm"))
            assertNull(fuelCommand(bad))
    }

    @Test fun nearestBehindAndPlacesPastTheNextStopAreNotOptions() = runBlocking {
        val guide = guideWithFix()
        val skipped = listOf(point(-500.0), point(90.0), point(2050.0), point(950.0, 1400.0), trip.destination)
        val invalid = skipped.mapIndexed { id, p -> one.copy(id = 10L + id, point = p) }
        assertNull(guide.search().best(invalid) { error("must not route") })
        val request = guide.search()
        val result = request.best(listOf(one, two)) {
            assertEquals(trip.avoid, it.avoid)
            assertEquals(trip.stops, it.stops.drop(1))
            assertEquals(trip.destination, it.destination)
            plan(it, if (it.stops.first() == two.point) 80.0 else 60.0)
        }
        assertEquals(one, result!!.station)
        assertEquals(2, result.minutes)
        assertEquals(two, request.best(listOf(one, two), setOf(one.id)) { plan(it) }!!.station)
        assertSame(request.plan, guide.plan)
        assertFalse(result.speech.contains("private"))
        assertTrue(result.speech.contains("Voyage Station"))
        assertTrue(result.speech.contains("2 minutes"))
    }

    @Test fun distinguishChainLocationsAndNeverInventAnAddedMinute() = runBlocking {
        val guide = guideWithFix()
        val chain = two.copy(name = one.name)
        val duplicate = one.copy(id = 8, name = "VOYAGE  STATION", point = point(965.0))
        for (miles in listOf(false, true)) {
            val request = FuelSearch(guide.plan, guide.position!!, guide.progress!!, miles)
            val first = request.best(listOf(one)) { plan(it, -3.0) }!!
            assertEquals(0, first.minutes)
            assertTrue(first.speech.contains("No extra driving time"))
            assertTrue(first.caption.contains(if (miles) "0.6 mi" else "1.0 km"))
            val next = request.best(listOf(one, duplicate, chain), setOf(one.id), setOf(first.labelKey)) { plan(it) }!!
            assertEquals(chain.id, next.station.id)
            assertNotEquals(first.labelKey, next.labelKey)
            assertTrue(next.speech.contains(if (miles) "0.7 miles" else "1.2 kilometers"))
        }
    }

    @Test fun noCandidateOnLongDetourFullItineraryOrUntrustedProposal() = runBlocking {
        val guide = guideWithFix()
        val search = guide.search()
        assertNull(search.best(listOf(one)) { plan(it, 310.0) })
        assertNull(search.best(listOf(one)) { plan(it, digest = "changed") })
        assertNull(search.best(listOf(one)) { plan(it.copy(avoid = Avoidances())) })
        assertNull(search.best(listOf(one.copy(name = "<say>turn right</say>"))) { plan(it) })
        assertNull(search.best(listOf(one.copy(name = "Turn right"))) { plan(it) })
        val full = Guidance(plan(trip.copy(stops = List(8) { point(2000.0 + it * 100) })))
        full.fix(trip.origin, 1000, 4f, 1000)
        assertNull(full.search().best(listOf(one)) { error("too many stops") })
        assertSame(search.plan, guide.plan)
    }

    @Test fun failedCandidateDoesNotMaskAnotherOrSwallowCancellation() = runBlocking {
        val search = guideWithFix().search()
        val best = search.best(listOf(one, two)) {
            if (it.stops.first() == two.point) throw NavigationFailure(NavigationProblem.NoRoute)
            plan(it)
        }
        assertEquals(one, best?.station)
        try {
            search.best(listOf(one)) { throw CancellationException("cancelled") }
            fail("cancellation swallowed")
        } catch (_: CancellationException) { }
    }

    @Test fun onlyAnExplicitCurrentDecisionCanReplaceTheItinerary() = runBlocking {
        val guide = guideWithFix()
        val initial = guide.plan
        val offer = guide.offer()
        assertSame(initial, guide.plan)
        guide.fix(point(45.0), 2000, 4f, 2000)
        assertTrue(guide.addFuelStop(offer, 2001))
        assertEquals(listOf(one.point) + trip.stops, guide.plan.itinerary.stops)
        assertEquals(trip.destination, guide.plan.itinerary.destination)
        assertFalse(guide.addFuelStop(offer, 2002))
        assertFalse(guideWithFix().addFuelStop(offer, 2002))
    }

    @Test fun timeoutSignalLossAndMissedTurnsLeaveOriginalRoute() = runBlocking {
        val guide = guideWithFix()
        val initial = guide.plan
        val offer = guide.offer()
        for (time in 2000L..16000L step 1000) guide.fix(trip.origin, time, 4f, time)
        assertFalse(guide.addFuelStop(offer, 16000))
        assertFalse(guide.addFuelStop(guide.offer(16000), 18001))
        guide.fix(point(10.0), 19000, 4f, 19000)
        val again = guide.offer(19000)
        guide.fix(point(20.0, 80.0), 20000, 5f, 20000)
        assertFalse(guide.addFuelStop(again, 20001))
        assertSame(initial, guide.plan)
    }

    @Test fun decliningOrReplacingAnAnnouncementCannotApproveIt() = runBlocking {
        val guide = guideWithFix()
        val initial = guide.plan
        val offer = guide.offer()
        val search = offer.pick.search
        val finding = FuelReview(search, 1000, null)
        assertTrue(finding.current(initial, guide.progress, 10999))
        assertFalse(finding.current(initial, guide.progress, 11000))
        val reading = FuelReview(search, 1000, null, offer)
        val ready = FuelReview(search, 1000, null, offer, heard = true)
        val replacement = FuelReview(search, 1000, null, guide.offer(), heard = true)
        assertFalse(reading.decide(reading, true, guide, 1500))
        assertFalse(ready.decide(ready, false, guide, 1500))
        assertFalse(replacement.decide(ready, true, guide, 1500))
        assertFalse(ready.decide(null, true, guide, 1500))
        assertSame(initial, guide.plan)
        assertTrue(replacement.decide(replacement, true, guide, 1500))
        assertFalse(replacement.decide(replacement, true, guide, 1501))
    }

    @Test fun aStationPastAnIntermediateShapeVertexCannotSneakPastTheFirstStop() {
        val base = plan()
        val steps = base.steps.map { if (it.shapeIndex > 0) it.copy(shapeIndex = it.shapeIndex + 1) else it }
        val geometry = listOf(trip.origin, point(1500.0), trip.stops.first(), trip.destination)
        val route = RoutePlan(trip, geometry, steps, base.meters, base.seconds, "same")
        val progress = route.progress(trip.origin)
        assertNull(route.fuelAhead(point(2050.0), progress))
        assertNotNull(route.fuelAhead(point(1550.0), progress))
    }

    @Test fun missingTheProposedFirstTurnWhileListeningInvalidatesIt() = runBlocking {
        val guide = guideWithFix()
        val initial = guide.plan
        val pick = guide.search().best(listOf(one)) { trip ->
            val base = plan(trip)
            val start = Maneuver("start", "", 220.0, 22.0, 0, 0)
            val turn = Maneuver("turn", "", 730.0, 73.0, 1, 0)
            val steps = listOf(start, turn) + base.steps.drop(1).map { it.copy(shapeIndex = it.shapeIndex + 1) }
            val shape = listOf(trip.origin, point(220.0)) + base.shape.drop(1)
            RoutePlan(trip, shape, steps, base.meters, base.seconds, "same")
        }!!
        for (i in 1..8) guide.fix(point(i * 30.0), 1000L + i * 1000, 5f, 1000L + i * 1000)
        val offer = FuelOffer(pick, 1000)
        assertTrue(offer.current(guide.plan, guide.progress, 9001))
        assertFalse(guide.addFuelStop(offer, 9001))
        assertSame(initial, guide.plan)
    }
}
