package work.velox.launcher.diagnostics

import android.app.Application
import android.app.KeyguardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.media.AudioManager
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import work.velox.launcher.Cockpit
import work.velox.launcher.GrantReceiver
import work.velox.launcher.Page
import work.velox.launcher.durableCopy
import work.velox.launcher.profile.Driver
import work.velox.launcher.profile.DriverHost
import work.velox.launcher.profile.DriverStore
import work.velox.launcher.profile.Drivers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class DiagnosticStorageTest {
    @get:Rule internal val receiver = GrantReceiver()

    private lateinit var app: Application
    private val hosts = mutableListOf<DriverHost>()
    private val fortnight = 14L * 24 * 60 * 60 * 1000
    private var clock = 1_800_000_000_000L

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        hosts.clear()
        DiagnosticStorage.resetForTest()
        app.noBackupFilesDir.listFiles().orEmpty()
            .filter { it.name.startsWith("velox.diagnostics.v1.") }
            .forEach { it.deleteRecursively() }
        ExportTestProvider.reset()
    }

    @After fun tearDown() {
        val clear = DriverHost::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }
        hosts.forEach { runCatching { clear.invoke(it) } }
        hosts.clear()
        shadowOf(Looper.getMainLooper()).idle()
        DiagnosticStorage.resetForTest()
        ExportTestProvider.reset()
    }

    private fun newHost(): DriverHost {
        val host = DriverHost(app)
        hosts.add(host)
        waitUntil(5000) { !host.busy }
        return host
    }

    @Test fun oversizedFileIsRejectedByPreflightAndCleared() {
        val base = DiagnosticStorage.fileFor(app, "driver-oversized")
        base.writeText("$clock|Crash\n" + "x".repeat(Diagnostics.MAX_BYTES + 2048))
        assertTrue(base.length() > Diagnostics.MAX_BYTES)
        val storage = DiagnosticStorage(AtomicFile(base), { clock })
        val report = storage.review()
        assertEquals(DiagnosticReport(0, 0), report)
        assertNull(base.durableCopy())
    }

    @Test fun missingOrPartialBaseRecoversFromBackupAndOversizedBackupIsCleared() {
        val base = DiagnosticStorage.fileFor(app, "driver-recovery")
        val backup = base.resolveSibling("${base.name}.bak")

        // Missing base with valid backup.
        backup.writeText("$clock|Crash\n${clock - 1000}|PerformanceFailure")
        assertFalse(base.exists())
        val storage = DiagnosticStorage(AtomicFile(base), { clock })
        assertEquals(DiagnosticReport(1, 1), storage.review())

        // Partial/oversized base with valid backup must prefer the durable backup.
        base.writeText("corrupt-partial-" + "z".repeat(Diagnostics.MAX_BYTES + 512))
        backup.writeText("$clock|PerformanceFailure")
        assertEquals(DiagnosticReport(0, 1), storage.review())

        // Oversized backup with small base must preflight the backup and clear both.
        base.writeText("$clock|Crash")
        backup.writeText("$clock|Crash\n" + "y".repeat(Diagnostics.MAX_BYTES + 512))
        assertEquals(DiagnosticReport(0, 0), storage.review())
        assertNull(base.durableCopy())
    }

    @Test fun cancellationDuringStorageReadRevokesReview() {
        val base = DiagnosticStorage.fileFor(app, "driver-cancel")
        base.writeText("$clock|Crash")
        lateinit var storage: DiagnosticStorage
        var shouldCancel = true
        storage = DiagnosticStorage(AtomicFile(base), { clock }, onRead = {
            if (shouldCancel) storage.cancel()
        })
        assertThrows(CancellationException::class.java) { storage.review() }
        shouldCancel = false
        val valid = storage.review()
        assertEquals(DiagnosticReport(1, 0), valid)
        shouldCancel = true
        assertFalse(storage.export(valid, { true }) { fail("Cancelled review must not write") })
    }

    @Test fun writeFailureRejectsReviewWithoutLeakingCounts() {
        val base = DiagnosticStorage.fileFor(app, "driver-unwritable")
        // Place a non-empty directory at the base path so preflight fails and File.delete() cannot remove it.
        assertTrue(base.mkdirs())
        File(base, "sentinel").writeText("locked")
        val storage = DiagnosticStorage(AtomicFile(base), { clock })
        assertThrows(IOException::class.java) { storage.review() }
        assertTrue(base.deleteRecursively())
    }

    @Test fun driverIsolationDeletionAndGuestBoundary() {
        val aliceId = "00000000-0000-0000-0000-000000000001"
        val bobId = "00000000-0000-0000-0000-000000000002"
        val alice = DiagnosticStorage.forDriver(app, aliceId) { clock }
        val bob = DiagnosticStorage.forDriver(app, bobId) { clock }
        alice.record(DiagnosticKind.Crash)
        alice.record(DiagnosticKind.Crash)
        bob.record(DiagnosticKind.PerformanceFailure)

        assertEquals(DiagnosticReport(2, 0), alice.review())
        assertEquals(DiagnosticReport(0, 1), bob.review())
        assertTrue(DiagnosticStorage.fileFor(app, aliceId).exists())
        assertTrue(DiagnosticStorage.fileFor(app, bobId).exists())

        // Erase Alice (as invoked by DriverStore.cleanup) without affecting Bob.
        assertTrue(DiagnosticStorage.erase(app, aliceId))
        assertNull(DiagnosticStorage.fileFor(app, aliceId).durableCopy())
        assertEquals(DiagnosticReport(0, 1), DiagnosticStorage.forDriver(app, bobId) { clock }.review())

        // Guest cockpit never allocates storage or exposes diagnostics.
        val host = newHost()
        val replaceMethod = DriverHost::class.java.getDeclaredMethod("replace", Driver::class.java, Page::class.java)
            .apply { isAccessible = true }
        replaceMethod.invoke(host, null, null)
        val guest = host.cockpit
        assertNull(guest.diagnostics)
        assertFalse(guest.diagnosticsAllowed())
        guest.recordPerformanceFailure()
        guest.reviewDiagnostics()
        assertNull(guest.diagnosticReport)
    }

    @Test fun expiredRecordsPrunedWithoutOpeningSettings() {
        val alice = DiagnosticStorage.forDriver(app, "alice-prune") { clock }
        alice.record(DiagnosticKind.Crash)
        assertTrue(DiagnosticStorage.fileFor(app, "alice-prune").exists())

        // Advance time past 14-day retention and invoke startup background prune.
        clock += fortnight + 1
        DiagnosticStorage.pruneAll(app) { clock }
        assertNull(DiagnosticStorage.fileFor(app, "alice-prune").durableCopy())
    }

    @Test fun uiReviewReconfirmsAfterPickerAndCleansUpCancelledOrIncompleteExports() {
        val authority = "${app.packageName}.diagtest"
        Robolectric.buildContentProvider(ExportTestProvider::class.java).create(authority)

        val host = newHost()
        val cockpit = host.cockpit
        val storage = cockpit.diagnostics!!
        storage.record(DiagnosticKind.Crash)
        storage.record(DiagnosticKind.PerformanceFailure)

        cockpit.resume {}
        cockpit.open(Page.Settings)
        assertTrue(cockpit.diagnosticsAllowed())

        // 1. Initial review displays counts.
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        assertEquals(DiagnosticReport(1, 1), cockpit.diagnosticReport)

        // 2. Document picker pauses foreground session and revokes pre-picker review.
        cockpit.pause()
        assertNull(cockpit.diagnosticReport)

        // 3. Picker returns destination URI; driver must return to Settings and reconfirm.
        val goodUri = ExportTestProvider.prepareFile(app, authority, "export-good.json")
        cockpit.receiveDiagnosticDestination(goodUri)
        assertEquals(goodUri, cockpit.diagnosticDestination)
        assertNull(cockpit.diagnosticReport)

        // Resume and open Settings -> re-review -> confirm export.
        cockpit.resume {}
        cockpit.open(Page.Settings)
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        val freshReport = cockpit.diagnosticReport!!
        cockpit.confirmDiagnosticExport(freshReport)
        waitUntil { !cockpit.diagnosticBusy && cockpit.diagnosticDestination == null }
        assertEquals("Redacted diagnostics saved.", cockpit.diagnosticMessage)
        assertEquals(
            """{"schema":1,"crashes":1,"performanceFailures":1}""",
            ExportTestProvider.readText(goodUri)
        )
        assertFalse(goodUri in ExportTestProvider.deletedUris)

        // 4. Picker denial (null URI) cancels cleanly.
        cockpit.receiveDiagnosticDestination(null)
        assertNull(cockpit.diagnosticDestination)
        assertEquals("Diagnostic export cancelled.", cockpit.diagnosticMessage)

        // 5. Cancellation cleans up unused destination file.
        val cancelledUri = ExportTestProvider.prepareFile(app, authority, "export-cancel.json")
        cockpit.receiveDiagnosticDestination(cancelledUri)
        cockpit.open(Page.Settings)
        cockpit.cancelDiagnostics(clearDestination = true, message = "Diagnostic export cancelled.")
        waitUntil { cancelledUri in ExportTestProvider.deletedUris }
        assertNull(cockpit.diagnosticDestination)

        // 6. Lock cancels pending export and cleans up destination file.
        val lockedUri = ExportTestProvider.prepareFile(app, authority, "export-lock.json")
        cockpit.receiveDiagnosticDestination(lockedUri)
        val keyguard = app.getSystemService(KeyguardManager::class.java)!!
        shadowOf(keyguard).setIsDeviceLocked(true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        waitUntil { lockedUri in ExportTestProvider.deletedUris }
        assertNull(cockpit.diagnosticDestination)
        shadowOf(keyguard).setIsDeviceLocked(false)

        // 7. Incoming call cancels pending export and cleans up destination file.
        val callUri = ExportTestProvider.prepareFile(app, authority, "export-call.json")
        cockpit.receiveDiagnosticDestination(callUri)
        val audio = app.getSystemService(AudioManager::class.java)!!
        audio.mode = AudioManager.MODE_IN_CALL
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        waitUntil { callUri in ExportTestProvider.deletedUris }
        assertNull(cockpit.diagnosticDestination)
        audio.mode = AudioManager.MODE_NORMAL

        // 8. Incomplete/failing write cleans up destination file.
        val failingUri = ExportTestProvider.prepareFile(app, authority, "export-fail.json", failOnWrite = true)
        cockpit.receiveDiagnosticDestination(failingUri)
        cockpit.open(Page.Settings)
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        cockpit.confirmDiagnosticExport(cockpit.diagnosticReport!!)
        waitUntil { !cockpit.diagnosticBusy && cockpit.diagnosticDestination == null }
        assertTrue(failingUri in ExportTestProvider.deletedUris)
        assertTrue(cockpit.diagnosticMessage.orEmpty().contains("removed"))

        // 9. SecurityException during write is rethrown, deletes file and surfaces denial message.
        val deniedUri = ExportTestProvider.prepareFile(app, authority, "export-denied.json", denyOnWrite = true)
        cockpit.receiveDiagnosticDestination(deniedUri)
        cockpit.open(Page.Settings)
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        cockpit.confirmDiagnosticExport(cockpit.diagnosticReport!!)
        waitUntil { !cockpit.diagnosticBusy && cockpit.diagnosticDestination == null }
        assertTrue(deniedUri in ExportTestProvider.deletedUris)
        assertEquals("Export destination denied. Incomplete file removed.", cockpit.diagnosticMessage)
    }

    @Test fun leavingSettingsAndDriverChangeCancelPendingExportAndDeleteUri() {
        val authority = "${app.packageName}.diagnav"
        Robolectric.buildContentProvider(ExportTestProvider::class.java).create(authority)

        val host = newHost()
        val firstDriver = Driver("00000000-0000-0000-0000-000000000011", "Alice")
        val secondDriver = Driver("00000000-0000-0000-0000-000000000012", "Bob")
        val replaceMethod = DriverHost::class.java.getDeclaredMethod("replace", Driver::class.java, Page::class.java)
            .apply { isAccessible = true }
        replaceMethod.invoke(host, firstDriver, null)
        val first = host.cockpit

        first.diagnostics!!.record(DiagnosticKind.Crash)
        first.resume {}
        first.open(Page.Settings)

        // Leaving Page.Settings for another non-Drive page cancels review and deletes pending URI.
        val navUri = ExportTestProvider.prepareFile(app, authority, "export-nav.json")
        first.receiveDiagnosticDestination(navUri)
        first.open(Page.Settings)
        first.reviewDiagnostics()
        waitUntil { first.diagnosticReport != null }
        first.open(Page.Garage)
        assertEquals(Page.Garage, first.screen.value.page)
        assertNull(first.diagnosticReport)
        assertNull(first.diagnosticDestination)
        waitUntil { navUri in ExportTestProvider.deletedUris }

        // Driver change cancels pending export via DriverHost.replace() and deletes destination URI.
        first.open(Page.Settings)
        val switchUri = ExportTestProvider.prepareFile(app, authority, "export-switch.json")
        first.receiveDiagnosticDestination(switchUri)
        assertEquals(switchUri, first.diagnosticDestination)
        replaceMethod.invoke(host, secondDriver, null)
        assertNotSame(first, host.cockpit)
        assertNull(first.diagnosticDestination)
        waitUntil { switchUri in ExportTestProvider.deletedUris }

        // Picker returning after Cockpit replacement deletes orphaned URI without accepting it.
        val orphanUri = ExportTestProvider.prepareFile(app, authority, "export-orphan.json")
        first.receiveDiagnosticDestination(orphanUri)
        assertNull(first.diagnosticDestination)
        waitUntil { orphanUri in ExportTestProvider.deletedUris }
    }

    @Test fun crashHandlerRecordsForActivePersonalOwnerIgnoresGuestAndDelegates() {
        val original = Thread.getDefaultUncaughtExceptionHandler()
        val delegated = CopyOnWriteArrayList<Throwable>()
        val prior = Thread.UncaughtExceptionHandler { _, throwable -> delegated.add(throwable) }
        try {
            DiagnosticStorage.resetCrashHandlerForTest(prior)
            DiagnosticStorage.installCrashHandler(app)
            val handler = Thread.getDefaultUncaughtExceptionHandler()
            assertNotNull(handler)

            // Active personal driver records a Crash and delegates to prior handler.
            DiagnosticStorage.setActiveOwner("crash-driver")
            val firstError = IllegalStateException("panel-crash-1")
            handler!!.uncaughtException(Thread.currentThread(), firstError)
            assertEquals(listOf<Throwable>(firstError), delegated)
            assertEquals(DiagnosticReport(1, 0), DiagnosticStorage.forDriver(app, "crash-driver").review())

            // Guest (null owner) records nothing and still delegates to prior handler.
            val beforeFiles = app.noBackupFilesDir.listFiles().orEmpty()
                .filter { it.name.startsWith("velox.diagnostics.v1.") }
                .map { it.name }.toSet()
            DiagnosticStorage.setActiveOwner(null)
            val secondError = IllegalStateException("guest-crash-2")
            handler.uncaughtException(Thread.currentThread(), secondError)
            assertEquals(listOf<Throwable>(firstError, secondError), delegated)
            assertEquals(DiagnosticReport(1, 0), DiagnosticStorage.forDriver(app, "crash-driver").review())
            val afterFiles = app.noBackupFilesDir.listFiles().orEmpty()
                .filter { it.name.startsWith("velox.diagnostics.v1.") }
                .map { it.name }.toSet()
            assertEquals(beforeFiles, afterFiles)
        } finally {
            DiagnosticStorage.resetCrashHandlerForTest(original)
        }
    }

    @Test fun staleConfirmExportDoesNotClobberOrDeleteNewerDestination() {
        val authority = "${app.packageName}.diagrace"
        Robolectric.buildContentProvider(ExportTestProvider::class.java).create(authority)

        val host = newHost()
        val cockpit = host.cockpit
        cockpit.diagnostics!!.record(DiagnosticKind.Crash)
        cockpit.resume {}
        cockpit.open(Page.Settings)

        // 1. Stale IOException path: cancel + new destination while prior writeExport is in flight.
        val uri1 = ExportTestProvider.prepareFile(app, authority, "export-stale-io.json", failOnWrite = true)
        val gate1 = ExportTestProvider.blockWrite(uri1)
        cockpit.receiveDiagnosticDestination(uri1)
        cockpit.open(Page.Settings)
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        cockpit.confirmDiagnosticExport(cockpit.diagnosticReport!!)
        assertTrue(gate1.entered.await(5, TimeUnit.SECONDS))

        cockpit.cancelDiagnostics(clearDestination = true)
        val uri2 = ExportTestProvider.prepareFile(app, authority, "export-fresh-after-io.json")
        cockpit.receiveDiagnosticDestination(uri2)
        assertEquals(uri2, cockpit.diagnosticDestination)

        gate1.release.countDown()
        assertTrue(gate1.exited.await(5, TimeUnit.SECONDS))
        waitUntil { uri1 in ExportTestProvider.deletedUris }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(uri2, cockpit.diagnosticDestination)
        assertFalse(uri2 in ExportTestProvider.deletedUris)
        assertNull(cockpit.diagnosticMessage)
        assertFalse(cockpit.diagnosticBusy)

        // 2. Stale exported == false path: storage.export returns false after cancel + newer destination.
        cockpit.open(Page.Settings)
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        val report2 = cockpit.diagnosticReport!!
        cockpit.diagnostics!!.cancel()
        cockpit.confirmDiagnosticExport(report2)
        cockpit.cancelDiagnostics(clearDestination = true)
        val uri3 = ExportTestProvider.prepareFile(app, authority, "export-fresh-after-false.json")
        cockpit.receiveDiagnosticDestination(uri3)
        assertEquals(uri3, cockpit.diagnosticDestination)

        waitUntil { uri2 in ExportTestProvider.deletedUris }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(uri3, cockpit.diagnosticDestination)
        assertFalse(uri3 in ExportTestProvider.deletedUris)
        assertNull(cockpit.diagnosticMessage)
        assertFalse(cockpit.diagnosticBusy)
    }

    @Test fun pauseDuringInFlightExportDeletesDestinationAndNeverReportsSaved() {
        val authority = "${app.packageName}.diagpause"
        Robolectric.buildContentProvider(ExportTestProvider::class.java).create(authority)

        val host = newHost()
        val cockpit = host.cockpit
        cockpit.diagnostics!!.record(DiagnosticKind.Crash)
        cockpit.resume {}
        cockpit.open(Page.Settings)

        val uri = ExportTestProvider.prepareFile(app, authority, "export-pause-inflight.json")
        val gate = ExportTestProvider.blockWrite(uri)
        cockpit.receiveDiagnosticDestination(uri)
        cockpit.open(Page.Settings)
        cockpit.reviewDiagnostics()
        waitUntil { cockpit.diagnosticReport != null }
        cockpit.confirmDiagnosticExport(cockpit.diagnosticReport!!)
        assertTrue(gate.entered.await(5, TimeUnit.SECONDS))

        // Interruption during active writeExport must cancel, serialize delete, and never report saved.
        cockpit.pause()
        gate.release.countDown()
        assertTrue(gate.exited.await(5, TimeUnit.SECONDS))
        waitUntil { uri in ExportTestProvider.deletedUris }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(uri in ExportTestProvider.deletedUris)
        assertFalse(ExportTestProvider.existsOnDisk(uri))
        assertNotEquals("Redacted diagnostics saved.", cockpit.diagnosticMessage)
        assertNull(cockpit.diagnosticDestination)
        assertFalse(cockpit.diagnosticBusy)
    }

    @Test fun navigatingFromDriveToGarageCancelsPendingDestinationAndDeletesUri() {
        val authority = "${app.packageName}.diagdrive"
        Robolectric.buildContentProvider(ExportTestProvider::class.java).create(authority)

        val host = newHost()
        val cockpit = host.cockpit
        cockpit.resume {}
        cockpit.drive()
        assertEquals(Page.Drive, cockpit.screen.value.page)

        val uri = ExportTestProvider.prepareFile(app, authority, "export-drive-garage.json")
        cockpit.receiveDiagnosticDestination(uri)
        assertEquals(uri, cockpit.diagnosticDestination)
        assertEquals(Page.Drive, cockpit.screen.value.page)

        cockpit.open(Page.Garage)
        assertEquals(Page.Garage, cockpit.screen.value.page)
        assertNull(cockpit.diagnosticDestination)
        waitUntil { uri in ExportTestProvider.deletedUris }
    }

    private fun waitUntil(timeoutMs: Long = 3000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", condition())
    }

    internal class ExportTestProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri) = "application/json"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val gate = gates[uri]
            if (gate != null) {
                gate.entered.countDown()
                gate.release.await(5, TimeUnit.SECONDS)
            }
            try {
                if (uri in deniedUris) throw SecurityException("Simulated permission denial")
                if (uri in failingUris) throw IOException("Simulated write failure")
                val file = files[uri] ?: throw IOException("Missing test file")
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE)
            } finally {
                gate?.exited?.countDown()
            }
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deletedUris.add(uri)
            val file = files.remove(uri)
            return if (file != null && file.delete()) 1 else 1
        }

        internal class WriteGate(
            val entered: CountDownLatch = CountDownLatch(1),
            val release: CountDownLatch = CountDownLatch(1),
            val exited: CountDownLatch = CountDownLatch(1)
        )

        companion object {
            private val files = ConcurrentHashMap<Uri, File>()
            private val failingUris = ConcurrentHashMap.newKeySet<Uri>()
            private val deniedUris = ConcurrentHashMap.newKeySet<Uri>()
            private val gates = ConcurrentHashMap<Uri, WriteGate>()
            val deletedUris = CopyOnWriteArrayList<Uri>()

            fun reset() {
                files.values.forEach { it.delete() }
                files.clear()
                failingUris.clear()
                deniedUris.clear()
                gates.clear()
                deletedUris.clear()
            }

            fun prepareFile(
                app: Application,
                authority: String,
                name: String,
                failOnWrite: Boolean = false,
                denyOnWrite: Boolean = false
            ): Uri {
                val file = File(app.cacheDir, name).apply { writeText("") }
                val uri = Uri.parse("content://$authority/doc/$name")
                files[uri] = file
                if (failOnWrite) failingUris.add(uri)
                if (denyOnWrite) deniedUris.add(uri)
                return uri
            }

            fun blockWrite(uri: Uri): WriteGate = WriteGate().also { gates[uri] = it }

            fun readText(uri: Uri): String = files[uri]?.readText().orEmpty()

            fun existsOnDisk(uri: Uri): Boolean = files[uri]?.exists() == true
        }
    }
}
