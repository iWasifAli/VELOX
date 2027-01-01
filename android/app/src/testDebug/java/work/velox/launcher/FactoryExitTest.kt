package work.velox.launcher

import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.provider.Settings
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import work.velox.launcher.profile.DriverHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class FactoryExitTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    @Suppress("DEPRECATION")
    private fun home(pkg: String, system: Boolean = true, exported: Boolean = true) {
        val target = ResolveInfo().apply {
            nonLocalizedLabel = pkg
            activityInfo = ActivityInfo().apply {
                packageName = pkg
                name = "$pkg.Home"
                this.exported = exported
                applicationInfo = ApplicationInfo().apply {
                    packageName = pkg
                    flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
                }
            }
        }
        shadowOf(panel.activity.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), target)
    }

    private fun exit() = panel.onNodeWithContentDescription("Exit to factory Home")
        .assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()

    @Test fun guestAndSubsequentCockpitsReuseTheBundledCatalog() {
        val host = panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] }
        panel.waitUntil(15_000) { host.cockpit.screen.value.catalog != null }
        val loaded = host.cockpit.screen.value.catalog
        assertSame(loaded, runBlocking { host.vehicleCatalog() })
    }

    @Test fun defaultHomeNeedsAnExplicitRequestAndTheSystemPickerStaysAvailable() {
        val app = panel.activity.application
        val controls = Panel(app)
        val roles = shadowOf(app.getSystemService(RoleManager::class.java))
        roles.addAvailableRole(RoleManager.ROLE_HOME)
        assertEquals(Settings.ACTION_HOME_SETTINGS, controls.homeSettings().action)
        val request = controls.homeSettings(request = true)
        // Let the SDK supply its own private role extra name.
        val expected = app.getSystemService(RoleManager::class.java)!!.createRequestRoleIntent(RoleManager.ROLE_HOME)
        assertTrue(expected.filterEquals(request))
        val roleKey = expected.extras!!.keySet().single { expected.getStringExtra(it) == RoleManager.ROLE_HOME }
        assertEquals(RoleManager.ROLE_HOME, request.getStringExtra(roleKey))
        roles.addHeldRole(RoleManager.ROLE_HOME)
        assertEquals(Settings.ACTION_HOME_SETTINGS, controls.homeSettings(request = true).action)
    }

    @Test fun choosingVeloxStartsAndroidConfirmationForResult() {
        val activity = panel.activity
        val app = activity.application
        shadowOf(app.getSystemService(RoleManager::class.java)).addAvailableRole(RoleManager.ROLE_HOME)
        val host = panel.runOnIdle { ViewModelProvider(activity)[DriverHost::class.java] }
        panel.waitUntil(15_000) { !host.busy && host.cockpit.screen.value.unlocked }
        panel.onNodeWithText("Settings").performClick()
        panel.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Use VELOX as Home"))
        panel.onNodeWithText("Use VELOX as Home").performClick()
        val launch = shadowOf(activity).nextStartedActivityForResult
        assertTrue(launch.requestCode >= 0)
        assertEquals("android.app.role.action.REQUEST_ROLE", launch.intent.action)
    }

    @Test fun returningFromAFactoryInterruptionInvalidatesAnEarlierExitLookup() {
        val activity = panel.activity
        panel.runOnIdle {
            val epoch = activity.focusEpoch
            assertTrue(activity.canReturnToFactory(epoch))
            activity.onWindowFocusChanged(false)
            activity.onWindowFocusChanged(true)
            assertFalse(activity.canReturnToFactory(epoch))
            assertTrue(activity.canReturnToFactory(activity.focusEpoch))
        }
    }

    @Test fun exitLaunchesOnlyTheFactoryHomeAndClosesTheCockpit() {
        val activity = panel.activity
        home(activity.packageName)
        home("third.party", system = false)
        home("private.home", exported = false)
        home("factory.home")
        exit()
        panel.waitUntil(5_000) { activity.isFinishing }
        val launch = shadowOf(activity).nextStartedActivity
        assertEquals("factory.home", launch.component?.packageName)
        assertTrue(launch.hasCategory(Intent.CATEGORY_HOME))
        assertTrue(launch.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun multipleFactoryLaunchersRequireAChoiceThatCanBeCancelled() {
        home("factory.one")
        home("factory.two")
        exit()
        panel.waitUntil(5_000) { panel.onNodeWithText("Exit VELOX").isDisplayed() }
        panel.onNodeWithText("factory.one").assertIsDisplayed()
        panel.onNodeWithText("factory.two").assertIsDisplayed()
        panel.onNodeWithText("Cancel").performClick()
        panel.onNodeWithText("Settings").assertIsDisplayed()
        assertFalse(panel.activity.isFinishing)
    }

    @Test fun aHiddenLauncherStillAllowsClosingAndDoesNotStartAnotherApp() {
        val activity = panel.activity
        home("third.party", system = false)
        exit()
        panel.waitUntil(5_000) { panel.onNodeWithText("Close VELOX").isDisplayed() }
        panel.onNodeWithText("Android Home settings").assertIsDisplayed()
        panel.onNodeWithText("Close VELOX").performClick()
        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
    }
}
