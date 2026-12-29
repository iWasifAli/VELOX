package work.velox.launcher.media

import org.junit.Assert.*
import org.junit.Test

class MediaKeysTest {
    private val first = "9e1d5936-8f22-4479-a512-00f31ef3b174"
    private val second = "49f2e392-86c6-4317-a929-1c7158f104b9"
    private val root = Folder("content://panel/tree/music", "primary", "Music")
    private val usb = Folder("content://panel/tree/usb", "drive", "Music")

    @Test fun guestHasNoStorageAndDriversNeverShareKeys() {
        val original = listOf("book", "last", "position", "shuffle", "loop")
        assertNull(mediaKeys(null))
        assertNull(mediaKeys(""))
        assertNull(mediaKeys("invalid"))
        val local = mediaKeys("local")!!
        assertEquals(original, local.music)
        assertEquals("presets", local.presets)
        val all = listOf(local, mediaKeys(first)!!, mediaKeys(second)!!)
        assertEquals(18, all.flatMap { it.music + it.presets }.distinct().size)
    }

    @Test fun forgettingOrErasingKeepsEverySurvivingRootIncludingSharedTrees() {
        val local = mediaKeys("local")!!
        val other = mediaKeys(second)!!
        val values = mapOf(local.book to MusicBook(listOf(root, usb)).encode(),
            other.book to MusicBook(listOf(usb)).encode(), other.last to "song")
        val orphan = Folder("content://panel/tree/aborted", "usb", "Interrupted scan")
        val grants = listOf(root, usb, orphan)
        assertEquals(listOf(orphan), abandonedRoots(savedMusicRoots(values)!!, grants))
        val remaining = values - local.music.toSet()
        assertEquals(listOf(root, orphan), abandonedRoots(savedMusicRoots(remaining)!!, grants))
        assertEquals(grants, abandonedRoots(savedMusicRoots(emptyMap<String, String>())!!, grants))
    }

    @Test fun unreadableLibraryBlocksAutomaticGrantCleanup() {
        val other = mediaKeys(second)!!
        assertNull(savedMusicRoots(mapOf("book" to MusicBook().encode(), other.book to "broken")))
        assertNull(savedMusicRoots(mapOf(other.book to 17)))
    }

    @Test fun erasureDependsOnTargetStorageAndPreservesUnknownSharedGrants() {
        val target = mediaKeys(first)!!
        val other = mediaKeys(second)!!
        val files = mutableMapOf(target.book to MusicBook(listOf(root)).encode(), other.book to "broken")
        var reconciled = false
        assertFalse(target.erase({ false }, { fail("Playback not erased"); false }) { reconciled = true; true })
        assertFalse(target.erase({ true }, { false }) { reconciled = true; true })
        assertFalse(reconciled)
        val positions = mutableMapOf(target.last to "song", other.last to "other", target.position to "10")
        assertTrue(target.erase({ positions.keys.removeAll(it.toSet()) }, { keys -> files.keys.removeAll(keys.toSet()) }) {
            reconciled = true
            assertFalse(target.book in files)
            savedMusicRoots(files) != null
        })
        assertTrue(reconciled)
        assertEquals(mapOf(other.book to "broken"), files)
        assertEquals(mapOf(other.last to "other"), positions)
        assertTrue(target.erase({ true }, { true }) { throw SecurityException() })
    }
}
