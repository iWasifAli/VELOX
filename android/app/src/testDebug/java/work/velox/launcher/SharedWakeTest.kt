package work.velox.launcher

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import work.velox.launcher.profile.Driver
import work.velox.launcher.profile.DriverHost
import work.velox.launcher.profile.DriverStore
import work.velox.launcher.profile.Drivers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class SharedWakeTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    private val host by lazy { panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] } }
    private val app get() = host.getApplication<Application>()

    // AndroidViewModelFactory can reuse its Application across simulated activities.
    @After fun clearSyntheticRoster() {
        DriverStore(app).write(Drivers.fresh())
    }

    private fun ready() {
        val drivers = host
        panel.waitUntil(10_000) {
            panel.waitForIdle()
            !drivers.busy && drivers.cockpit.screen.value.unlocked && !drivers.cockpit.trips.screen.value.pending
        }
    }

    private fun share(): String {
        ready()
        panel.runOnIdle {
            host.cockpit.open(Page.Profiles)
            host.add("LabPilot", "")
        }
        ready()
        assertEquals(2, host.choices.size)
        assertEquals("LabPilot", host.cockpit.driver?.name)
        return requireNotNull(host.cockpit.owner)
    }

    private fun signal(action: String) {
        app.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun lock(locked: Boolean) {
        val keyguard = shadowOf(requireNotNull(app.getSystemService(KeyguardManager::class.java)))
        panel.runOnUiThread { keyguard.setKeyguardLocked(locked) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
    }

    @Test(timeout = 60_000) fun observedLockWithoutScreenOffRequiresExplicitReselection() {
        val id = share()
        lock(true)
        assertNull(host.cockpit.owner)
        lock(false)
        ready()
        panel.runOnIdle {
            assertNull(host.cockpit.owner)
            host.cockpit.open(Page.Profiles)
            host.select(id, "")
        }
        ready()
        assertEquals(id, host.cockpit.owner)
    }

    @Test(timeout = 60_000) fun screenOnWithoutScreenOffEndsTheSharedSession() {
        share()
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertNull(host.cockpit.owner)
    }

    @Test(timeout = 60_000) fun screenOnAloneClearsTheGuestDriverForm() {
        share()
        panel.runOnIdle {
            host.cockpit.open(Page.Profiles)
            host.guest()
        }
        ready()
        val guest = host.cockpit
        assertNull(guest.owner)
        panel.runOnIdle { guest.open(Page.Profiles) }
        assertEquals(Page.Profiles, guest.screen.value.page)
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertNotSame(guest, host.cockpit)
        assertNull(host.cockpit.owner)
        assertEquals(Page.Drive, host.cockpit.screen.value.page)
    }

    @Test(timeout = 60_000) fun aMissedEarlierWakeCannotKeepANewGuestFormOpen() {
        share()
        signal(Intent.ACTION_SCREEN_OFF)
        // The panel becomes interactive without delivering the first SCREEN_ON.
        ready()
        val guest = host.cockpit
        assertNull(guest.owner)
        panel.runOnIdle { guest.open(Page.Profiles) }
        assertEquals(Page.Profiles, guest.screen.value.page)
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertNull(host.cockpit.owner)
        assertEquals(Page.Drive, host.cockpit.screen.value.page)
    }

    @Test(timeout = 60_000) fun aSoloDriverKeepsTheirSelectionButLosesThePinFormOnWake() {
        ready()
        val driver = requireNotNull(host.cockpit.owner)
        panel.runOnIdle { host.cockpit.open(Page.Profiles) }
        assertEquals(Page.Profiles, host.cockpit.screen.value.page)
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertEquals(driver, host.cockpit.owner)
        assertEquals(Page.Drive, host.cockpit.screen.value.page)
    }

    @Test(timeout = 60_000) fun lockingJustBeforeFocusLossCannotRestoreThePreviousDriver() {
        share()
        val keyguard = shadowOf(requireNotNull(app.getSystemService(KeyguardManager::class.java)))
        val activity = panel.activity
        panel.runOnUiThread {
            keyguard.setIsDeviceLocked(true)
            activity.onWindowFocusChanged(false)
            keyguard.setIsDeviceLocked(false)
            activity.onWindowFocusChanged(true)
        }
        ready()
        assertNull(host.cockpit.owner)
    }

    @Test(timeout = 60_000) fun aSingleProtectedDriverAlsoRequiresReselection() {
        ready()
        // Simulate an already unlocked PIN profile without depending on Android Keystore.
        val driver = Driver("local", "Driver").withPin("654321") { ByteArray(32) }
        panel.runOnIdle {
            DriverHost::class.java.getDeclaredMethod("replace", Driver::class.java, Page::class.java)
                .apply { isAccessible = true }.invoke(host, driver, null)
        }
        ready()
        assertEquals(1, host.choices.size)
        assertTrue(host.cockpit.driver?.protected == true)
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertNull(host.cockpit.owner)
    }

    @Test(timeout = 60_000) fun theSelectedSharedDashboardStaysSecureBetweenEditors() {
        share()
        for (page in listOf(Page.Drive, Page.Settings, Page.Drive, Page.Garage, Page.Drive)) {
            panel.runOnIdle { host.cockpit.open(page) }
            panel.runOnIdle {
                assertEquals(page, host.cockpit.screen.value.page)
                val flags = panel.activity.window.attributes.flags
                assertTrue(page.name, flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
        }
    }

    @Test(timeout = 60_000) fun ordinaryFocusChangesKeepTheDriverButScreenOffAndOnEndTheSession() {
        val id = share()
        panel.runOnIdle {
            panel.activity.onWindowFocusChanged(false)
            panel.activity.onWindowFocusChanged(true)
        }
        ready()
        assertEquals(id, host.cockpit.owner)
        signal(Intent.ACTION_SCREEN_OFF)
        assertNull(host.cockpit.owner)
        val guest = host.cockpit
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertSame(guest, host.cockpit)
        assertNull(host.cockpit.owner)
    }

    @Test(timeout = 60_000) fun aSingleUnprotectedDriverKeepsTheirAutomaticSelection() {
        ready()
        assertEquals(1, host.choices.size)
        val id = requireNotNull(host.cockpit.owner)
        lock(true)
        lock(false)
        signal(Intent.ACTION_SCREEN_ON)
        ready()
        assertEquals(id, host.cockpit.owner)
    }
}
