package work.velox.launcher

import android.Manifest
import android.app.KeyguardManager
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 34, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class VoiceJourneyTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(sdk = [31, 32], shadows = [Voice12Shadow::class])
    fun androidTwelveOnDeviceRecognition() = verifyListening()

    @Test fun listeningShowsAnOrbUntilCancelOrKeyguardInterruption() = verifyListening()

    private fun verifyListening() {
        shadowOf(panel.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val orbs = panel.onAllNodesWithTag("voice-orb")
        orbs.assertCountEquals(0)
        for (lock in listOf(false, true)) {
            panel.onNodeWithContentDescription("Voice command").assertHasClickAction()
            panel.onNodeWithTag("idle-voice-orb", useUnmergedTree = true)
                .assertIsDisplayed().performTouchInput { click() }
            panel.onNodeWithText("Listening… Tap Voice to stop").assertIsDisplayed()
            // The header and the car stage both visualize the current voice session.
            orbs.assertCountEquals(2)
            orbs[0].assertIsDisplayed()
            orbs[1].assertIsDisplayed()
            panel.onNodeWithTag("idle-voice-orb", useUnmergedTree = true).assertDoesNotExist()
            val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
            panel.runOnIdle { recognizer.triggerOnRmsChanged(8f) }
            panel.onNodeWithContentDescription("Cancel voice").assertHasClickAction()
            panel.onNodeWithContentDescription("Lower media volume").assertIsDisplayed()
            if (lock) {
                val keyguard = shadowOf(panel.activity.getSystemService(KeyguardManager::class.java)!!)
                panel.runOnUiThread { keyguard.setKeyguardLocked(true) }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            } else panel.onNodeWithContentDescription("Cancel voice").performClick()
            orbs.assertCountEquals(0)
            panel.onNodeWithContentDescription("Voice command").assertIsDisplayed()
            panel.onNodeWithTag("idle-voice-orb", useUnmergedTree = true).assertIsDisplayed()
            assertTrue(recognizer.isDestroyed)
        }
    }
}
