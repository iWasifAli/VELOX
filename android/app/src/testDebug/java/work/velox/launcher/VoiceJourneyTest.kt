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
@Config(sdk = [35], qualifiers = "w1024dp-h600dp-land-mdpi")
class VoiceJourneyTest {
    @get:Rule val panel = createAndroidComposeRule<MainActivity>()

    @Test fun listeningShowsAnOrbUntilCancelOrKeyguardInterruption() {
        shadowOf(panel.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val orb = panel.onNodeWithTag("voice-orb")
        orb.assertDoesNotExist()
        for (lock in listOf(false, true)) {
            panel.onNodeWithContentDescription("Voice command").performClick()
            panel.onNodeWithText("Listening… Tap Voice to stop").assertIsDisplayed()
            orb.assertIsDisplayed()
            val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
            panel.runOnIdle { recognizer.triggerOnRmsChanged(8f) }
            panel.onNodeWithContentDescription("Cancel voice").assertHasClickAction()
            panel.onNodeWithContentDescription("Lower media volume").assertIsDisplayed()
            if (lock) {
                val keyguard = shadowOf(panel.activity.getSystemService(KeyguardManager::class.java)!!)
                panel.runOnUiThread { keyguard.setKeyguardLocked(true) }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            } else panel.onNodeWithContentDescription("Cancel voice").performClick()
            orb.assertDoesNotExist()
            panel.onNodeWithContentDescription("Voice command").assertIsDisplayed()
            assertTrue(recognizer.isDestroyed)
        }
    }
}
