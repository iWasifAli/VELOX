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
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    @Test fun firstLaunchKeepsTheDockAvailableAndProtectsParkedSettingsWithoutGps() {
        panel.onNodeWithText("Settings").assertIsDisplayed()
        panel.onNodeWithTag("idle-voice-orb", useUnmergedTree = true).assertIsDisplayed()
        panel.onNodeWithContentDescription("Voice command")
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        for (label in listOf("Home", "Maps", "Voice command", "Raise media volume",
            "Lower media volume", "Mute media", "Play media", "Next track")) {
            panel.onNodeWithContentDescription(label).assertIsDisplayed().assertHasClickAction()
        }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("GPS speed and parking").assertIsDisplayed()
        panel.onNodeWithText("Allow GPS").assertHasClickAction()
        panel.onNodeWithText("Appearance").assertDoesNotExist()
        panel.onNodeWithText("Done").performClick()
        panel.onNodeWithText("Settings").assertIsDisplayed()
        panel.onNodeWithText("Apps").performClick()
        panel.onNodeWithText("GPS speed and parking").assertIsDisplayed()
        panel.onNodeWithContentDescription("Home").performClick()
        panel.onNodeWithText("Apps").assertIsDisplayed()
    }

    @Test fun lockTransitionDismissesThePermissionPageAndRejectsNewParkedTools() {
        val keyguard = panel.activity.getSystemService(KeyguardManager::class.java)!!
        val shadow = shadowOf(keyguard)
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("GPS speed and parking").assertIsDisplayed()
        panel.runOnUiThread { shadow.setIsDeviceLocked(true) }
        // The cockpit polls the keyguard every 250 ms on Dispatchers.Main.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        panel.onNodeWithText("GPS speed and parking").assertDoesNotExist()
        panel.onNodeWithText("Apps").performClick()
        panel.onNodeWithText("GPS speed and parking").assertDoesNotExist()
        panel.runOnUiThread {
            shadow.setIsDeviceLocked(false)
            shadow.setKeyguardLocked(true)
        }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("GPS speed and parking").assertDoesNotExist()
        panel.runOnUiThread { shadow.setKeyguardLocked(false) }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("GPS speed and parking").assertIsDisplayed()
    }
}
