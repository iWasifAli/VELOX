package work.velox.launcher.updates

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.system.ErrnoException
import android.system.OsConstants
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPackageInstaller
import work.velox.launcher.BuildConfig

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30, 31, 32, 33, 34, 35])
class InstallerRecoveryTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("stable_updates", Context.MODE_PRIVATE)
    private val packages get() = app.packageManager.packageInstaller

    @Test fun startupConsumesTheInstalledVersionOnlyOnceAndDropsStaleSubmission() {
        prefs.edit().putLong("submittedVersion", BuildConfig.VERSION_CODE.toLong())
            .putInt("session", 67).putString("message", "Waiting for confirmation").commit()
        assertFalse(UpdateController(app).installer.busy)
        assertFalse(prefs.contains("submittedVersion"))
        assertFalse(prefs.contains("session"))
        assertFalse(prefs.contains("message"))

        val current = "Checked for updates"
        prefs.edit().putString("message", current).commit()
        assertFalse(UpdateController(app).installer.busy)
        assertEquals(current, prefs.getString("message", null))
    }

    @Test fun aLostSystemCallbackCannotPermanentlyBlockSoftwareUpdates() {
        prefs.edit().putLong("submittedVersion", 999999L).putInt("session", 99).commit()
        val updates = UpdateController(app)
        assertFalse(updates.installer.busy)
        assertFalse(prefs.contains("session"))
        assertFalse(prefs.contains("submittedVersion"))
    }

    private fun pendingPrompt(installerPackage: String): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.packageName)
        // Robolectric copies this field verbatim instead of inferring the caller.
        params.setInstallerPackageName(installerPackage)
        val id = packages.createSession(params)
        prefs.edit().putInt("session", id).putLong("submittedVersion", 999999L).commit()
        return id
    }

    @Test fun anUnrelatedInstallerSessionIsForgottenWithoutCancellingIt() {
        val id = pendingPrompt("example.unrelated")
        val installer = UpdateController(app).installer
        assertFalse(installer.busy)
        installer.cancelPending { true }
        assertNotNull(packages.getSessionInfo(id))
        assertFalse(prefs.contains("session"))
        assertFalse(prefs.contains("submittedVersion"))
    }

    @Test fun onlyAnAuthorizedDriverCanCancelAnOrphanedPrompt() {
        val id = pendingPrompt(app.packageName)
        val installer = UpdateController(app).installer
        assertTrue(installer.busy)
        installer.cancelPending { false }
        assertTrue(installer.busy)
        assertNotNull(packages.getSessionInfo(id))
        installer.cancelPending { true }
        assertFalse(installer.busy)
        assertNull(packages.getSessionInfo(id))
        assertFalse(prefs.contains("session"))
    }

    @Implements(PackageInstaller::class)
    class RefusingInstaller : ShadowPackageInstaller() {
        @Implementation
        override fun createSession(params: PackageInstaller.SessionParams): Int {
            params.setInstallerPackageName(RuntimeEnvironment.getApplication().packageName)
            return super.createSession(params)
        }

        @Implementation
        override fun abandonSession(sessionId: Int) {
            throw SecurityException("Android still owns this session")
        }
    }

    private val payload = "synthetic payload".toByteArray()

    @Test fun diskFullDuringTransferIsReportedAsStorageLow() = runBlocking {
        val folder = app.cacheDir.resolve("updates")
        val offer = UpdateOffer("fixture", 999999L, 1L, "", "", "", 29)
        val feed = object : ReleaseFeed {
            override fun matches(offer: UpdateOffer, apk: AppIdentity?) = true
            override suspend fun check(assets: Assets, onCurrent: (UpdateOffer) -> Unit) =
                UpdateStatus.Available(offer)
        }
        val client = PanelUpdates({ feed }, { folder }, { null }, Assets { _, _ ->
            throw IOException(ErrnoException("write", OsConstants.ENOSPC))
        })
        assertEquals(UpdateStatus.StorageLow(offer), client.download(offer))
        assertFalse(folder.resolve("velox.partial.apk").exists())
    }

    @Test fun androidStorageFailureRevokesTheReadyStateForThisSubmission() {
        val id = pendingPrompt(app.packageName)
        val controller = UpdateController(app)
        val offer = UpdateOffer("fixture", 999999L, 1L, "", "", "", 29)
        controller.ui.value = controller.ui.value.copy(result = UpdateStatus.Downloaded(offer))
        controller.installer.receive(result(id + 1, PackageInstaller.STATUS_FAILURE_STORAGE))
        assertEquals(UpdateStatus.Downloaded(offer), controller.ui.value.result)
        controller.installer.receive(result(id, PackageInstaller.STATUS_FAILURE_STORAGE))
        assertEquals(UpdateStatus.StorageLow(offer), controller.ui.value.result)
        assertEquals(STORAGE_LOW_MESSAGE, controller.ui.value.message)
        assertFalse(controller.installer.busy)
        assertFalse(prefs.contains("session"))
    }

    private val packageFailures = mapOf(
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE to UpdateStatus.Incompatible,
        PackageInstaller.STATUS_FAILURE_INVALID to UpdateStatus.Rejected,
        PackageInstaller.STATUS_FAILURE_CONFLICT to UpdateStatus.PackageConflict
    )

    @Test fun androidPackageRejectionRevokesOnlyTheMatchingSubmission() {
        val offer = UpdateOffer("fixture", 999999L, 1L, "", "", "", 29)
        val ready = UpdateStatus.Downloaded(offer)
        for ((status, reason) in packageFailures) {
            val id = pendingPrompt(app.packageName)
            val controller = UpdateController(app)
            controller.ui.value = controller.ui.value.copy(result = ready)
            controller.installer.receive(result(id + 1, status))
            assertEquals(ready, controller.ui.value.result)
            assertTrue(controller.installer.busy)
            controller.installer.receive(result(id, status))
            assertEquals(reason, controller.ui.value.result)
            assertEquals(reason.description(), controller.ui.value.message)
            assertFalse(controller.installer.busy)
            assertFalse(prefs.contains("submittedVersion"))
        }
    }

    @Test fun anOlderInstallationCannotRevokeANewerOffer() {
        val offer = UpdateOffer("new", 1_000_000L, 1L, "", "", "", 29)
        for (status in packageFailures.keys) {
            for (newer in listOf(UpdateStatus.Downloaded(offer), UpdateStatus.Available(offer))) {
                val id = pendingPrompt(app.packageName)
                val controller = UpdateController(app)
                controller.ui.value = controller.ui.value.copy(result = newer, message = newer.description())
                controller.installer.receive(result(id, status))
                assertEquals(newer, controller.ui.value.result)
                assertEquals(newer.description(), controller.ui.value.message)
                assertFalse(controller.installer.busy)
            }
        }
    }

    @Test fun lowSpaceDuringInstallerRecheckClearsTheReadyStateBeforeCopying() = runBlocking {
        val controller = UpdateController(app)
        val (installer, offer) = stagedUpdate(controller) { UpdateStatus.StorageLow(it) }
        controller.ui.value = controller.ui.value.copy(result = UpdateStatus.Downloaded(offer))
        installer.submit(offer) { true }
        assertEquals(UpdateStatus.StorageLow(offer), controller.ui.value.result)
        assertTrue(packages.mySessions.isEmpty())
        assertFalse(installer.busy)
        assertArrayEquals(payload, app.cacheDir.resolve("updates/velox.apk").readBytes())
    }

    @Test fun missingCacheOffersADownloadInsteadOfAnotherInstallation() = runBlocking {
        val controller = UpdateController(app)
        val (installer, offer) = stagedUpdate(controller) { UpdateStatus.Available(it) }
        controller.ui.value = controller.ui.value.copy(result = UpdateStatus.Downloaded(offer))
        assertTrue(app.cacheDir.resolve("updates/velox.apk").delete())
        installer.submit(offer) { true }
        assertEquals(UpdateStatus.Available(offer), controller.ui.value.result)
        assertFalse(installer.busy)
        assertTrue(packages.mySessions.isEmpty())
    }

    @Test fun failedRechecksRevokeApprovalAndLeaveRetryableBytesIntact() = runBlocking {
        val controller = UpdateController(app)
        for (failure in listOf(UpdateStatus.Rejected, UpdateStatus.Unavailable, UpdateStatus.OfferChanged)) {
            var checks = 0
            val (installer, offer) = stagedUpdate(controller) { current ->
                when {
                    failure == UpdateStatus.Rejected -> failure
                    ++checks == 1 -> UpdateStatus.Available(current)
                    failure == UpdateStatus.OfferChanged -> UpdateStatus.Available(current.copy(versionCode = 1_000_000L))
                    else -> failure
                }
            }
            controller.ui.value = controller.ui.value.copy(result = UpdateStatus.Downloaded(offer))
            installer.submit(offer) { true }
            assertEquals(failure, controller.ui.value.result)
            assertFalse(installer.busy)
            assertFalse(prefs.contains("submittedVersion"))
            assertTrue(packages.mySessions.isEmpty())
            assertArrayEquals(payload, app.cacheDir.resolve("updates/velox.apk").readBytes())
        }
    }

    @Test fun cacheLossOrSubstitutionDuringTheInstallerCopyRequiresAFreshCheck() = runBlocking {
        val controller = UpdateController(app)
        for (evicted in listOf(true, false)) {
            var checks = 0
            val (installer, offer) = stagedUpdate(controller, afterHash = { file ->
                if (evicted) assertTrue(file.delete()) else file.writeBytes(ByteArray(payload.size))
            }) {
                checks++
                UpdateStatus.Available(it)
            }
            controller.ui.value = controller.ui.value.copy(result = UpdateStatus.Downloaded(offer))
            installer.submit(offer) { true }
            assertEquals(1, checks)
            assertEquals(UpdateStatus.Rejected, controller.ui.value.result)
            assertFalse(installer.busy)
            assertFalse(prefs.contains("submittedVersion"))
            assertTrue(packages.mySessions.isEmpty())
        }
    }

    private fun stagedUpdate(
        controller: UpdateController = UpdateController(app),
        afterHash: (java.io.File) -> Unit = {},
        answer: suspend (UpdateOffer) -> UpdateStatus
    ): Pair<PrivateInstaller, UpdateOffer> {
        val directory = app.cacheDir.resolve("updates").apply { mkdirs() }
        directory.resolve("velox.apk").writeBytes(payload)
        val hash = MessageDigest.getInstance("SHA-256").digest(payload).hex()
        val offer = UpdateOffer("fixture", 999999L, payload.size.toLong(), "", "", hash, 29)
        val feed = object : ReleaseFeed {
            override fun matches(offer: UpdateOffer, apk: AppIdentity?) = true
            override suspend fun check(assets: Assets, onCurrent: (UpdateOffer) -> Unit) = answer(offer)
        }
        val client = PanelUpdates({ feed }, { directory }, { afterHash(it); null })
        return PrivateInstaller(app, client, prefs, {}, controller.ui, allowUnattended = false) to offer
    }

    @Test
    @Config(shadows = [RefusingInstaller::class])
    fun preparationIsRecoverableBeforeTheLastNetworkCheckAndAfterFailedCleanup() = runBlocking {
        var checks = 0
        val (installer, offer) = stagedUpdate { current ->
            if (++checks == 1) return@stagedUpdate UpdateStatus.Available(current)
            val id = prefs.getInt("session", -1)
            assertNotNull(packages.getSessionInfo(id))
            assertFalse(prefs.contains("submittedVersion"))
            assertTrue(UpdateController(app).installer.waiting.value)
            UpdateStatus.Unavailable
        }
        installer.submit(offer) { true }
        assertEquals(2, checks)
        assertTrue(installer.busy)
        assertTrue(installer.waiting.value)
        assertFalse(prefs.contains("submittedVersion"))
        assertNotNull(packages.getSessionInfo(prefs.getInt("session", -1)))
    }

    private fun result(id: Int, status: Int) = Intent("${app.packageName}.INSTALL_RESULT")
        .putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
        .putExtra(PackageInstaller.EXTRA_STATUS, status)

    @Test fun cancellationDuringRecheckKeepsTheStagedFileForManualRetry() = runBlocking {
        val rechecking = CompletableDeferred<Int>()
        var checks = 0
        val controller = UpdateController(app)
        val (installer, offer) = stagedUpdate(controller) { current ->
            when (++checks) {
                1, 3 -> UpdateStatus.Available(current)
                2 -> {
                    rechecking.complete(prefs.getInt("session", -1))
                    awaitCancellation()
                }
                else -> UpdateStatus.Unavailable
            }
        }
        controller.ui.value = controller.ui.value.copy(result = UpdateStatus.Downloaded(offer))
        val job = launch { installer.submit(offer) { true } }
        val id = withTimeout(10_000) { rechecking.await() }
        assertNotNull(packages.getSessionInfo(id))
        installer.receive(result(id, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals(id, prefs.getInt("session", -1))
        assertTrue(installer.busy)
        assertFalse(installer.waiting.value)
        job.cancelAndJoin()
        assertNull(packages.getSessionInfo(id))
        assertFalse(prefs.contains("session"))
        assertFalse(prefs.contains("submittedVersion"))
        assertFalse(installer.busy)
        assertFalse(installer.waiting.value)
        assertArrayEquals(payload, app.cacheDir.resolve("updates/velox.apk").readBytes())
        assertEquals(UpdateStatus.Downloaded(offer), controller.ui.value.result)
        assertEquals(2, checks)
        installer.submit(offer) { true }
        assertEquals(4, checks)
        assertFalse(installer.busy)
        assertTrue(packages.mySessions.isEmpty())
    }

    @Test fun decliningAnOpenedPromptClearsTheSessionAndIgnoresLateApproval() {
        val id = pendingPrompt(app.packageName)
        val installer = PanelUpdater.get(app).installer
        val receiver = InstallReceiver()
        val prompt = result(id, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, Intent("fixture.approval"))
        val prompts = mutableListOf<String?>()
        installer.confirm = { prompts.add(it.action) }
        try {
            receiver.onReceive(app, prompt)
            assertTrue(installer.waiting.value)
            assertEquals(999999L, prefs.getLong("submittedVersion", -1))
            receiver.onReceive(app, result(id, PackageInstaller.STATUS_FAILURE_ABORTED))
            receiver.onReceive(app, prompt)
            receiver.onReceive(app, result(id, PackageInstaller.STATUS_SUCCESS))
            assertEquals(listOf("fixture.approval"), prompts)
            assertFalse(installer.busy)
            assertFalse(installer.waiting.value)
            assertFalse(prefs.contains("session"))
            assertFalse(prefs.contains("submittedVersion"))
        } finally {
            installer.confirm = null
        }
    }

    @Test
    @Config(shadows = [RefusingInstaller::class])
    fun deferredApprovalTracksARefusedCancellationUntilAndroidReportsTheOutcome() {
        val id = pendingPrompt(app.packageName)
        val installer = UpdateController(app).installer
        installer.receive(result(id, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, Intent()))
        installer.receive(result(id + 1, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals(id, prefs.getInt("session", -1))
        assertEquals(999999L, prefs.getLong("submittedVersion", -1))
        assertTrue(installer.busy)
        assertTrue(installer.waiting.value)
        installer.receive(result(id, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertFalse(installer.busy)
        assertFalse(installer.waiting.value)
        assertFalse(prefs.contains("session"))
        assertFalse(prefs.contains("submittedVersion"))
    }

    @Test fun approvalWithoutAnAuthorizedScreenCancelsTheMatchingSession() {
        val id = pendingPrompt(app.packageName)
        val installer = UpdateController(app).installer
        installer.confirm = { false }
        installer.receive(result(id, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, Intent()))
        assertNull(packages.getSessionInfo(id))
        assertFalse(installer.busy)
        assertFalse(prefs.contains("submittedVersion"))
    }
}
