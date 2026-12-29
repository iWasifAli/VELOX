package work.velox.launcher.media

import org.junit.Assert.*
import org.junit.Test

class MusicBookTest {
    private val local = Folder("panel", "primary", "Local")
    private val usb = Folder("card", "A12B-89EF", "Card")
    private val one = Track("a", local.uri, "Track one", "Artist Q", "Album M")
    private val two = Track("b", usb.uri, "Second track", "Artist W", "Album N")
    private val bad = Track("c", usb.uri, "Damaged", available = false)
    private val list = Playlist("Road", listOf(one.id, two.id))
    private val book = MusicBook().scanned(local, listOf(one)).scanned(usb, listOf(two, bad))
        .queued(listOf("a", "b", "c")).save(list).favorite(two.id)

    @Test fun titlesArtistAlbumAndSourceFilterLocally() {
        assertTrue(one.matches("TRACK ONE"))
        assertTrue(one.matches("Artist Q"))
        assertTrue(one.matches("Album M"))
        assertFalse(two.matches("Album M"))
        assertEquals("Panel", book.folder(one)!!.source)
        assertEquals("Removable", book.folder(two)!!.source)
    }

    @Test fun queueSurvivesDriveLossAndReconnectWithoutDuplicates() {
        val absent = book.scanned(usb, emptyList())
        assertEquals(listOf(one), absent.playable())
        assertEquals(book.queue, absent.queue)
        assertEquals(book.lists, absent.lists)
        assertEquals(book.favorites, absent.favorites)
        val back = absent.scanned(usb, listOf(two, bad)).scanned(usb, listOf(two, bad))
        assertEquals(listOf(one, two), back.playable())
        assertEquals(3, back.tracks.size)
        assertTrue(back.unavailable("b").unavailable("a").playable().isEmpty())
    }

    @Test fun processRestartWaitsForAvailabilityAndRestoresPlaylistEdits() {
        val changed = book.save(list.copy(name = "Travel", songs = list.songs.move("b", -1)))
            .queued(book.queue.move("a", 1))
        val restored = MusicBook.decode(changed.encode())
        assertTrue(restored.playable().isEmpty())
        assertEquals(changed.queue, restored.queue)
        assertEquals(listOf("b", "a"), restored.lists.single().songs)
        assertEquals("Travel", restored.lists.single().name)
        assertEquals(listOf("b"), restored.favorites)
        assertEquals(listOf(two), restored.scanned(usb, listOf(two)).playable())
        assertEquals(MusicBook(), MusicBook.decode("{"))
    }

    @Test fun forgottenFoldersLoseOnlyTheirOwnPrivateReferences() {
        val next = book.forget(usb)
        assertEquals(listOf(local), next.folders)
        assertTrue(next.favorites.isEmpty())
        assertEquals(listOf("a"), next.queue)
        assertEquals(listOf("a"), next.lists.single().songs)
        assertEquals(listOf(one), next.playable())
    }

    @Test fun queueEditsKeepExistingOrderAndRejectUnknownItems() {
        assertEquals(book, book.queued(book.queue + listOf("b", "unknown")))
        assertEquals(book.queue, book.queue.move("a", -1))
        assertEquals(book.queue, book.queue.move("missing", 1))
        assertEquals(emptyList<String>(), book.favorite("b").favorites)
        assertEquals(book, book.save(list.copy(name = " ")))
        assertEquals(book, book.save(list.copy(songs = listOf("missing"))))
    }

    @Test fun explicitSkipCanRecoverAfterMissingMediaWithoutChoosingAnotherSourceAutomatically() {
        val lost = book.unavailable("a")
        assertEquals(two, lost.adjacent("a", true))
        assertNull(lost.adjacent("b", true))
        assertNull(lost.adjacent("b", false))
        assertNull(lost.adjacent("unknown", true))
        assertEquals(one, book.adjacent("b", false))
    }

    @Test fun requestingPlaybackIsNotEvidenceOfPlaying() {
        assertEquals("Waiting", MusicState(playRequested = true).playback)
        assertEquals("Paused", MusicState().playback)
        assertEquals("Playing", MusicState(playing = true, playRequested = true).playback)
    }

    @Test fun deliberatePauseSurvivesAnInterruption() {
        assertTrue(Transport.Toggle.shouldPause(busy = true, wantsPlay = true))
        assertTrue(Transport.Toggle.shouldPause(busy = true, wantsPlay = false))
        assertTrue(Transport.Pause.shouldPause(busy = false, wantsPlay = false))
        assertFalse(Transport.Toggle.shouldPause(busy = false, wantsPlay = false))
    }
}
