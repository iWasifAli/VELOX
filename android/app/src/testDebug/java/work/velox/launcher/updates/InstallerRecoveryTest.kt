package work.velox.launcher.updates

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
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

    @Test
    @Config(shadows = [RefusingInstaller::class])
    fun preparationIsRecoverableBeforeTheLastNetworkCheckAndAfterFailedCleanup() = runBlocking {
        val directory = app.cacheDir.resolve("updates").apply { mkdirs() }
        val bytes = "synthetic payload".toByteArray()
        directory.resolve("velox.apk").writeBytes(bytes)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        val offer = UpdateOffer("fixture", 999999L, bytes.size.toLong(), "", "", hash, 29)
        var checks = 0
        val feed = object : ReleaseFeed {
            override fun matches(offer: UpdateOffer, apk: AppIdentity?) = true
            override suspend fun check(assets: Assets): UpdateStatus {
                if (++checks == 1) return UpdateStatus.Available(offer)
                val id = prefs.getInt("session", -1)
                assertNotNull(packages.getSessionInfo(id))
                assertFalse(prefs.contains("submittedVersion"))
                assertTrue(UpdateController(app).installer.waiting.value)
                return UpdateStatus.Unavailable
            }
        }
        val client = PanelUpdates({ feed }, { directory }, { null })
        val installer = PrivateInstaller(app, client, prefs, {}, allowUnattended = false)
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
