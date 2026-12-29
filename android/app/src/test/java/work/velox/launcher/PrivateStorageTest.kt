package work.velox.launcher

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateStorageTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun legacyAtomicFilesFavorTheBackupOverAnIncompleteOrMissingBase() {
        val base = File(folder.root, "credential")
        assertNull(base.durableCopy())
        val backup = folder.newFile("credential.bak")
        assertEquals(backup, base.durableCopy())
        base.writeText("partial")
        assertEquals(backup, base.durableCopy())
        assertTrue(backup.delete())
        assertEquals(base, base.durableCopy())
    }

    @Test fun cancellationDisconnectsBeforeTheBlockedReaderReturns() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val disconnected = CountDownLatch(1)
        val client = object : HttpURLConnection(URL("https://example.invalid")) {
            override fun connect() = error("No real network")
            override fun disconnect() = disconnected.countDown()
            override fun usingProxy() = false
        }
        val task = launch(Dispatchers.IO) {
            client.readCancellable {
                started.complete(Unit)
                check(disconnected.await(10, TimeUnit.SECONDS))
            }
        }
        started.await()
        withTimeout(5000) { task.cancelAndJoin() }
        assertTrue(task.isCancelled)
        assertEquals(0L, disconnected.count)
    }
}
