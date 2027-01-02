package work.velox.launcher

import android.app.KeyguardManager
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30, 31, 32, 33, 34, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class DashboardJourneyTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) internal val driverData = IsolatedDriverPreferences()
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>()

    // Bound Espresso's interruptible idle wait on each Robolectric SDK main thread.
    @Test(timeout = 60_000) fun firstLaunchKeepsTheDockAndOpensSettingsAndAppsWithoutGps() {
        panel.onNodeWithText("Settings").assertIsDisplayed()
        panel.onNodeWithTag("idle-voice-orb", useUnmergedTree = true).assertIsDisplayed()
        panel.onNodeWithContentDescription("Voice command")
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        for (label in listOf("Home", "Maps", "Voice command", "Raise media volume",
            "Lower media volume", "Mute media", "Play media", "Next track")) {
            panel.onNodeWithContentDescription(label).assertIsDisplayed().assertHasClickAction()
        }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("Done").assertIsDisplayed()
        panel.onNodeWithText("Allow GPS").assertDoesNotExist()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        panel.onNodeWithText("Done").assertIsDisplayed()
        panel.onNodeWithText("Done").performClick()
        // Settings is also the outgoing title. Finish the Home layout before
        // Espresso looks up the next touch target on the paused Android looper.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        panel.mainClock.advanceTimeByFrame()
        panel.onNode(hasText("Settings") and hasClickAction()).assertIsDisplayed()
        panel.onNode(hasText("Apps") and hasClickAction()).assertIsDisplayed().performClick()
        // The drive shortcut and the app grid heading have the same text.
        // Wait for the destination frame before checking its close control.
        val heading = panel.onNode(hasText("Apps") and !hasClickAction())
        panel.waitUntil(2_000) { heading.isDisplayed() }
        panel.onNodeWithText("Done").assertIsDisplayed()
        panel.onNodeWithText("Allow GPS").assertDoesNotExist()
        panel.onNodeWithText("Done").performClick()
        panel.onNodeWithText("Apps").assertIsDisplayed()
    }

    @Test(timeout = 60_000) fun lockTransitionClosesSettingsAndBlocksNewEditors() {
        panel.showSavedDesign()
        val keyguard = panel.activity.getSystemService(KeyguardManager::class.java)!!
        val shadow = shadowOf(keyguard)
        panel.onNodeWithText("Settings").performClick()
        // Apply the lock only once the editor is visible.
        val done = panel.onNodeWithText("Done")
        panel.waitUntil(2_000) { done.isDisplayed() }
        panel.runOnUiThread { shadow.setIsDeviceLocked(true) }
        // The cockpit polls the keyguard every 250 ms on Dispatchers.Main.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        panel.onNodeWithText("Done").assertDoesNotExist()
        panel.onNodeWithText("Apps").performClick()
        panel.onNodeWithText("Done").assertDoesNotExist()
        panel.runOnUiThread {
            shadow.setIsDeviceLocked(false)
            shadow.setKeyguardLocked(true)
        }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("Done").assertDoesNotExist()
        panel.runOnUiThread { shadow.setKeyguardLocked(false) }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("Done").assertIsDisplayed()
    }
}
