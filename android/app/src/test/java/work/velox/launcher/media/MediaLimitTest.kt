package work.velox.launcher.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MediaLimitTest {
    private val keys = mediaKeys("local")!!
    private val one = Folder("one", "primary", "Music")
    private val two = Folder("two", "usb", "More")
    private val song = Track("1", one.uri, "Morning")

    @Test fun directoryQueueDeduplicatesAtDiscoveryAndCountsPendingAndCompleted() {
        val budget = ScanBudget()
        val queue = ScanQueue("root", budget)
        repeat(10_000) { queue.add("root") }
        assertEquals("root", queue.next())
        assertNull(queue.next())
        repeat(MAX_DIRECTORIES - 1) { queue.add(it.toString()) }
        queue.add("0")
        assertThrows(ScanLimit::class.java) { queue.add("extra") }
        assertThrows(ScanLimit::class.java) { ScanQueue("another root", budget) }
    }

    @Test fun totalRowFileAndAudioLimitsAreIndependent() {
        val budget = ScanBudget()
        repeat(MAX_ROWS) { budget.row() }
        assertThrows(ScanLimit::class.java) { budget.row() }
        repeat(MAX_FILES) { budget.file() }
        assertThrows(ScanLimit::class.java) { budget.file() }
        repeat(MAX_TRACKS) { budget.audio() }
        assertThrows(ScanLimit::class.java) { budget.audio() }
    }

    @Test fun fullCatalogAllowsRescanningKnownSongsButDoesNotReplaceMissingOnes() {
        val tracks = (1..MAX_TRACKS).map { song.copy(id = it.toString()) }
        val book = MusicBook().scanned(one, tracks).favorite(song.id).queued(listOf(song.id))
        val missing = book.scanned(one, emptyList())
        assertEquals(book, missing.scanned(one, tracks))
        assertThrows(ScanLimit::class.java) { missing.scanned(two, listOf(Track("new", two.uri, "Night"))) }
        assertThrows(ScanLimit::class.java) { book.scanned(one, listOf(song.copy(id = "changed"))) }
        assertThrows(ScanLimit::class.java) {
            book.scanned(mapOf(one to emptyList(), two to listOf(Track("new", two.uri, "Night"))))
        }
        assertTrue(book.tracks.getValue(song.id).available)
        assertEquals(listOf(song.id), book.favorites)
        assertEquals(listOf(song.id), book.queue)
        assertEquals(MAX_TRACKS, book.tracks.size)
        assertFalse(missing.tracks.getValue(song.id).available)
    }

    @Test fun refusedAdoptionReleasesOnlyNewGrant() = runBlocking {
        for (granted in listOf(true, false)) {
            var released = false
            try {
                scanWithGrant({ granted }, { listOf(song) }, { throw ScanLimit() }, { released = true })
                fail("Expected a scan limit")
            } catch (_: ScanLimit) { }
            assertEquals(granted, released)
        }
    }

    @Test fun migrationRetainsPlaybackAcrossRestartAndNeverRevivesAClearedTrack() {
        val old = mapOf(keys.last to "1", keys.position to 5421L, keys.shuffle to true, keys.loop to 1)
        val expected = Cursor("1", 5421L, true, Loop.All)
        val queue = listOf("1", "2")
        var removed: List<String>? = null
        val cursor = keys.restoreCursor(queue, emptyMap<String, Any>(), old,
            { assertEquals(expected, it); true }, { removed = it })
        assertEquals(expected, cursor)
        assertEquals(keys.playback, removed)
        assertFalse(keys.book in removed!!)
        removed = null
        assertEquals(expected, keys.restoreCursor(queue, emptyMap<String, Any>(), old,
            { false }, { removed = it }))
        assertNull(removed)
        assertEquals(Cursor(), keys.restoreCursor(queue, mapOf(keys.position to 0L), old,
            { true }, { removed = it }))
        assertEquals(keys.playback, removed)
        val other = mediaKeys("774b4455-5202-4203-83bb-5a653689a305")!!
        assertEquals(Cursor(), other.restoreCursor(queue, old, old,
            { fail("Unexpected migration"); false }, { fail("Unexpected removal") }))
    }
}
