package work.velox.launcher.trip

import javax.crypto.KeyGenerator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.sync.*

class TracksTest {
    @Test fun savedSearchShowsOnlyMatchesInInstalledRegionWithoutChangingOrder() {
        fun saved(name: String, lat: Double, lon: Double) = work.velox.launcher.sync.SavedPlace(
            name, name, work.velox.launcher.sync.Sample(lat, lon, 1000L))
        val places = listOf(saved("Park West", 31.0, 74.0), saved("Park North", 32.5, 74.1),
            saved("Home", 31.5, 74.1), saved("Bus Park", 31.2, 75.0), saved("Park East", 31.1, 75.1))
        fun search(q: String) = work.velox.launcher.navigation.savedMatches(places, q,
            listOf(74.0, 31.0, 75.0, 32.0)).map { it.name }
        assertEquals(listOf("Park West", "Bus Park"), search(" pArk "))
        assertEquals(listOf("Park West", "Home", "Bus Park"), search(""))
        assertTrue(search("missing").isEmpty())
    }

    private class Disk(var copy: Journal = Journal()) : JournalStore {
        override suspend fun load() = copy
        override suspend fun write(journal: Journal) { copy = readJournal(journal.slots()) }
    }
    private suspend fun Trips.idle() = withTimeout(5000) { screen.first { it.journal != null && !it.pending } }
    private fun recordingTest(test: suspend CoroutineScope.(Trips, Disk) -> Unit) = runBlocking {
        val disk = Disk()
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val trips = Trips(disk, scope)
            trips.open()
            trips.idle()
            trips.start(0, 1000)
            scope.test(trips, disk)
        } finally { scope.cancel() }
    }
    private fun Trips.sample(at: Long, speed: Float? = 4f, now: Long = at, lat: Double = 31.55) =
        fix(at, speed, now, track = Position(lat, 74.3, at), epoch = 1000 + now)

    @Test fun optInRequiresActivePersonalTripAndNeverRestarts() = recordingTest { trips, disk ->
        trips.sample(500)
        trips.finish(600)
        trips.idle()
        assertTrue(disk.copy.tracks.isEmpty())
        assertFalse(trips.record(true, 700))
        trips.start(800, 1800)
        assertTrue(trips.record(true, 900))
        trips.sample(1000)
        trips.lost(1200)
        trips.idle()
        assertFalse(trips.recording)
        val restored = Trips(disk, this)
        restored.open()
        restored.idle()
        restored.resume(10)
        restored.sample(20000)
        restored.finish(21000)
        restored.idle()
        assertEquals(1, disk.copy.tracks.single().chunk.points.size)
        assertEquals(disk.copy.history.first().id, disk.copy.tracks.single().tripId)
        assertTrue(disk.copy.remove(disk.copy.history.first().id).tracks.isEmpty())
    }

    @Test fun collectionSkipsBadAndOldFixesAndStopsImmediately() = recordingTest { trips, disk ->
        assertTrue(trips.record(true, 1000))
        trips.sample(900)
        trips.sample(1000, null)
        trips.sample(1001, now = 5000)
        trips.sample(6000, lat = Double.NaN)
        trips.sample(7000)
        trips.sample(7000)
        trips.sample(8000)
        trips.sample(20000)
        assertTrue(trips.record(false, 21000))
        trips.sample(40000)
        trips.finish(43000)
        trips.idle()
        val points = disk.copy.tracks.single().chunk.points
        assertEquals(listOf(8000L, 21000L), points.map { it.at })
        assertNull(disk.copy.parking)
        assertFalse(PortableSettings.summaries(disk.copy.history).single().value!!.toString().contains("31.55"))
        assertTrue(disk.copy.remove(null).tracks.isEmpty())
    }

    @Test fun guestCanUseTemporaryPlacesButCannotRecordOrPersist() = runBlocking {
        val guest = Trips(null, this)
        guest.open()
        guest.idle()
        guest.start(0, 1000)
        assertFalse(guest.record(true, 0))
        assertTrue(guest.savePlace("Hotel", 0.0, 0.0))
        assertFalse(guest.savePlace(" ", 0.0, 0.0))
        assertFalse(guest.savePlace("Hotel", 91.0, 0.0))
        assertFalse(guest.savePlace("Hotel", 8.0, Double.NaN))
        val journal = guest.idle().journal!!
        assertEquals("Hotel", journal.places.single().name)
        assertThrows(IllegalStateException::class.java) { journal.slots() }
        guest.removePlace(journal.places.single().id)
        assertTrue(guest.idle().journal!!.places.isEmpty())
        assertTrue(Journal.guest().places.isEmpty())
    }

    @Test fun privatePositionsHaveOpaqueAuthenticatedSlotsAndIndependentCloudCategories() = recordingTest { trips, disk ->
        assertTrue(trips.savePlace("School", 31.55, 74.3))
        trips.record(true, 0)
        trips.sample(0)
        trips.finish(900)
        trips.idle()
        val journal = disk.copy
        val cipher = JournalCipher(KeyGenerator.getInstance("AES").generateKey(), "local")
        val slots = journal.slots().mapValues { (slot, raw) ->
            assertFalse("School" in slot || "31.55" in slot)
            val row = cipher.seal(slot, raw)
            assertFalse("School" in String(row.value) || "31.55" in String(row.value))
            cipher.read(row)
        }
        val loaded = readJournal(slots)
        val place = loaded.portable(Category.Places).single()
        val track = loaded.portable(Category.Tracks).single()
        assertEquals("School", place.value!!.getString("name"))
        assertFalse(track.value!!.has("tripId"))
        assertFalse(track.value!!.has("name"))
        val restored = Journal().restore(Category.Tracks, listOf(RemoteRecord(track.id, 1, track.value)))
        assertNull(restored.tracks.single().tripId)
        assertTrue(restored.places.isEmpty())
        val noPlace = loaded.restore(Category.Places, listOf(RemoteRecord(place.id, 2, null)))
        assertTrue(noPlace.places.isEmpty())
        assertEquals(1, noPlace.tracks.size)
        val noSummary = loaded.restore(Category.Summaries, listOf(RemoteRecord(loaded.history.single().id, 2, null)))
        assertTrue(noSummary.history.isEmpty())
        assertNull(noSummary.tracks.single().tripId)
        trips.removeTrack(track.id)
        trips.idle()
        assertTrue(disk.copy.tracks.isEmpty())
        assertEquals(1, disk.copy.history.size)
    }
    @Test fun largeTrackSplitsAtAStableBoundaryAndTheRecorderPreservesTheOldPart() = recordingTest { trips, disk ->
        assertTrue(trips.record(true, 0))
        repeat(129) { trips.sample(10_000L * it) }
        trips.finish(1_300_000)
        trips.idle()
        val tracks = disk.copy.tracks
        assertEquals(listOf(1, 128), tracks.map { it.chunk.points.size })
        assertEquals(2, tracks.distinctBy { it.chunk.id }.size)
        assertTrue(tracks.all { it.tripId == disk.copy.history.single().id })
        assertEquals(2, disk.copy.portable(Category.Tracks).size)
        trips.saving(false)
        trips.start(1_310_000, 1_320_000)
        assertFalse(trips.record(true, 1_310_000))
        trips.finish(1_315_000)
        trips.idle()
        assertEquals(2, disk.copy.tracks.size)
    }

    @Test fun deniedRestoreAndCloudTombstonesRespectLocalConsent() = recordingTest { trips, disk ->
        trips.savePlace("Station", 25.4, 67.1)
        trips.finish(1000)
        trips.idle()
        val id = disk.copy.places.single().id
        val tombstone = listOf(RemoteRecord(id, 1, null))
        assertTrue(runCatching { trips.restore(Category.Places, tombstone) { false } }.isFailure)
        assertEquals(1, disk.copy.places.size)
        trips.restore(Category.Places, tombstone) { true }
        trips.idle()
        assertTrue(disk.copy.places.isEmpty())
        assertEquals(1, disk.copy.history.size)
    }

    @Test fun equalPendingSavesCannotStrandTheWriter() = recordingTest { trips, disk ->
        trips.record(true, 0)
        trips.record(false, 0)
        assertNotNull(trips.idle().journal!!.interrupted)
        assertNotNull(disk.copy.interrupted)
    }
}
