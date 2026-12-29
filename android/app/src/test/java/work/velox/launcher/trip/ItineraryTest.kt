package work.velox.launcher.trip

import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.navigation.*
import work.velox.launcher.sync.Category

class ItineraryTest {
    private val first = Place(321, "Stop", "not kept", "Area", GeoPoint(31.1, 74.1))
    private val last = first.copy(name = "Library", point = GeoPoint(31.2, 74.2))
    private val avoid = Avoidances(tolls = true, ferries = true)

    @Test fun onlyChosenWaypointsAndConstraintsSurviveRecovery() {
        val route = FavoriteRoute.create("School run", listOf(first), last, avoid)
        val journal = Journal(routes = listOf(route))
        val slots = journal.slots()
        val encoded = slots.values.joinToString()
        for (field in listOf("origin", "not kept", "Area", "timestamp", "shape", "track"))
            assertFalse(field in encoded)
        val loaded = readJournal(slots).routes.single()
        assertEquals(route.id, loaded.id)
        assertEquals(avoid, loaded.avoid)
        assertEquals(listOf(first.point, last.point), loaded.waypoints.map { it.point })
        assertTrue(loaded.inside(listOf(74.0,31.0,75.0,32.0)))
        assertFalse(loaded.inside(listOf(74.15,31.0,75.0,32.0)))
        for (category in listOf(Category.Places, Category.Tracks, Category.Summaries))
            assertTrue(journal.portable(category).isEmpty())
        assertEquals(route.id, journal.remove(null).routes.single().id)
        assertTrue(readJournal(journal.copy(routes = emptyList()).slots()).routes.isEmpty())
    }

    @Test fun invalidOrExcessiveItinerariesAndGuestPersistenceAreRejected() {
        fun create(name: String, stops: List<Place>) = FavoriteRoute.create(name, stops, last, avoid)
        assertThrows(IllegalArgumentException::class.java) { create(" ", emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { create("Home", List(9) { first }) }
        assertThrows(IllegalArgumentException::class.java) { create("Home", listOf(first.copy(point = GeoPoint(91.0, 30.0)))) }
        assertThrows(IllegalArgumentException::class.java) {
            Journal.guest().copy(routes = listOf(create("Home", emptyList())))
        }
        assertTrue(readJournal(emptyMap()).routes.isEmpty())
    }

    @Test fun milestonesUseRetainedSummariesAndRespondToUnitChoice() {
        val summary = Summary("first", 1, 2, 11_000.0, true)
        val entries = (1..10).map { summary.copy(id = it.toString()) }
        val journal = Journal(history = entries)
        assertEquals(listOf("10 trips", "100 km"), journal.milestones(false))
        assertEquals(listOf("10 trips", "50 mi"), journal.milestones(true))
        assertEquals(listOf("5 trips", "50 km"), journal.remove("1").milestones(false))
        assertTrue(journal.remove(null).milestones(false).isEmpty())
    }
}
