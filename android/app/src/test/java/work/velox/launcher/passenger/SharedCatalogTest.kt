package work.velox.launcher.passenger

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.media.*

class SharedCatalogTest {
    private val folder = Folder("content://private/music", "primary", "Private folder")
    private val source = Track("content://private/song", folder.uri, "A song", "Singer", "Hidden album")
    private val second = source.copy(id = "other", title = "Not shared")
    private val book = MusicBook().scanned(folder, listOf(source, second))
        .favorite(source.id).queued(listOf(second.id)).save(Playlist("One", listOf(source.id)))
    private val session = UUID.randomUUID()

    @Test fun onlyExplicitAvailableTitlesAndArtistsGetRandomSessionIdentifiers() {
        val choices = book.choices()
        assertEquals(listOf("Current queue", "Favorites", "One"), choices.map { it.name })
        val selection = SharedCatalog(book, choices.last())
        val entry = selection.tracks.single()
        assertEquals("A song", entry.title)
        assertEquals(source.id, selection.local(entry.id))
        assertNull(selection.local(second.id))
        assertFalse(entry.toString().contains("private"))
        assertFalse(entry.toString().contains("album"))
        assertNotEquals(entry.id, SharedCatalog(book, choices.last()).tracks.single().id)
        assertFalse(SharedCatalog(book.unavailable(source.id), choices.last()).eligible)
    }

    @Test fun limitsDuplicatesMetadataAndUnsupportedSizes() {
        val dirty = source.copy(title = "content://private/song", artist = "  \u202e\u0001 ")
        val filtered = SharedCatalog(book.scanned(folder, listOf(dirty)),
            CollectionChoice("One", listOf(source.id, source.id))).tracks.single()
        assertEquals("Unknown title", filtered.title)
        assertEquals("Unknown artist", filtered.artist)
        val tracks = (0..250).map { source.copy(id = "music$it", title = "🎼".repeat(160)) }
        val large = book.scanned(folder, tracks)
        val selection = CollectionChoice("Large", tracks.map(Track::id))
        assertFalse(SharedCatalog(large, selection).eligible)
        val valid = SharedCatalog(large, selection.copy(ids = selection.ids.take(250)))
        assertTrue(valid.eligible)
        assertTrue(valid.tracks.all { it.title.toByteArray().size <= 190 && it.title.endsWith("🎼") })
    }

    @Test fun tenIndependentRequestsAllowRepeatsAndLostReceiptsNeverDuplicate() {
        val requests = List(10) { UUID.randomUUID() }
        var state = book
        requests.forEach {
            state = state.decide(session, it, source.id)
            assertSame(state, state.decide(session, it, source.id))
            assertTrue(state.outcome(session, it) == true)
        }
        val restored = MusicBook.decode(state.encode())
        assertEquals(listOf(second.id) + List(10) { source.id }, restored.queue)
        requests.forEach {
            assertSame(restored, restored.decide(session, it, source.id))
            assertTrue(restored.outcome(session, it) == true)
        }
    }

    @Test fun editsAndForgettingSourcesDoNotMakeAnOldRequestPlayableAgain() {
        val request = UUID.randomUUID()
        val accepted = book.decide(session, request, source.id)
        val edited = accepted.queued(listOf(second.id))
        assertSame(edited, edited.decide(session, request, source.id))
        assertEquals(listOf(second.id), edited.queue)
        val forgotten = MusicBook.decode(edited.forget(folder).encode())
        assertSame(forgotten, forgotten.decide(session, request, source.id))
        assertTrue(forgotten.queue.isEmpty())
        assertTrue(forgotten.outcome(session, request) == true)
    }

    @Test fun unavailableIsFinalWithinASessionEvenAfterReconnection() {
        val request = UUID.randomUUID()
        val failed = book.unavailable(source.id).decide(session, request, source.id)
        val restored = MusicBook.decode(failed.encode()).scanned(folder, listOf(source, second))
        assertFalse(restored.outcome(session, request)!!)
        assertSame(restored, restored.decide(session, request, source.id))
        val next = UUID.randomUUID()
        assertNull(restored.outcome(next, request))
        assertEquals(book.queue + source.id, restored.decide(next, request, source.id).queue)
    }

    @Test fun filterPathsAfterCleaningMetadata() {
        val dirty = source.copy(title = "   /storage/emulated/0/private.mp3", artist = "content:\u202e//private")
        val clean = SharedCatalog(book.scanned(folder, listOf(dirty)), book.choices().last()).tracks.single()
        assertEquals("Unknown title", clean.title)
        assertEquals("Unknown artist", clean.artist)
    }

    @Test fun queueEditsKeepTheRepeatedOccurrenceAndSkipUnavailableSlots() {
        val third = source.copy(id = "third")
        val blocked = source.copy(id = "missing", available = false)
        val songs = listOf(source, blocked, second, source, third)
        val library = book.copy(queue = songs.map { it.id }, tracks = songs.associateBy { it.id })
        assertEquals(2, QueueEdit(4, null).newIndex(library, 2))
        assertEquals(1, QueueEdit(0, null).newIndex(library, 2))
        assertEquals(1, QueueEdit(3, -1).newIndex(library, 2))
        assertEquals(-1, QueueEdit(3, null).newIndex(library, 2))
    }

    @Test fun queueEditingTargetsOnlyOneRepeatedItem() {
        val once = book.decide(session, UUID.randomUUID(), source.id)
        val twice = once.decide(session, UUID.randomUUID(), source.id)
        assertEquals(listOf(second.id, source.id, source.id), twice.queue)
        val moved = twice.queued(twice.queue.moveAt(1, -1))
        assertEquals(listOf(source.id, second.id, source.id), moved.queue)
        assertEquals(moved.queue, moved.queued(moved.queue + source.id).queue)
        assertEquals(listOf(source.id, second.id), moved.queued(moved.queue.dropLast(1)).queue)
    }
}
