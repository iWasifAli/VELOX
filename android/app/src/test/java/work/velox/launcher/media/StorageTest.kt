package work.velox.launcher.media

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StorageTest {
    @Test fun interruptedImportsReleaseOnlyUnreferencedMusicRootsOnRestart() {
        val retained = Folder("content://panel/tree/1", "primary", "Music")
        val stale = Folder("content://panel/tree/2", "usb", "Music")
        assertEquals(listOf(stale), abandonedRoots(listOf(retained.copy(label = "Renamed")), listOf(retained, stale)))
        assertEquals(listOf(stale), abandonedRoots(emptyList(), listOf(stale)))
        assertTrue(abandonedRoots(listOf(retained), emptyList()).isEmpty())
    }

    @Test fun firstImportFailureReleasesOnlyANewReadGrant() = runBlocking {
        for (newGrant in listOf(true, false)) {
            var releases = 0
            try {
                scanWithGrant({ newGrant }, { throw IOException() }, { fail("Unexpected adoption") }, { releases++ })
                fail("Expected scan failure")
            } catch (_: IOException) { }
            assertEquals(if (newGrant) 1 else 0, releases)
        }
    }

    @Test fun cancelledScanReleasesOnlyNewAccess() = runBlocking {
        for (newGrant in listOf(true, false)) {
            val reading = CompletableDeferred<Unit>()
            var releases = 0
            val job = launch {
                scanWithGrant({ newGrant }, {
                    reading.complete(Unit)
                    awaitCancellation()
                }, { fail("Unexpected adoption") }, { releases++ })
            }
            reading.await()
            job.cancelAndJoin()
            assertEquals(if (newGrant) 1 else 0, releases)
        }
    }

    @Test fun successfulScanRetainsAccessUntilExplicitForget() = runBlocking {
        var accepted = false
        scanWithGrant({ true }, { emptyList() }, { accepted = true }, { fail("Released a successful grant") })
        assertTrue(accepted)
    }
}
