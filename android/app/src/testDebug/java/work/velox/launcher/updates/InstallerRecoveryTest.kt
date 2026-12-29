package work.velox.launcher.updates

import android.app.Application
import android.content.Context
import android.content.pm.PackageInstaller
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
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

        val current = "Checked for updates while parked"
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

    @Test fun aParkedDriverCanCancelAnOrphanedPromptButCannotCancelFromTheRoad() {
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
}
