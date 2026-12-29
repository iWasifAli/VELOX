package work.velox.launcher

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30], qualifiers = "w1024dp-h600dp-land-mdpi")
class LegacyVoiceJourneyTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    @Test fun missingPackNeverFallsThroughToNetworkSpeechOrHidesTouchControls() {
        shadowOf(panel.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        panel.onNodeWithContentDescription("Voice command").performClick()
        panel.onNodeWithText("Install offline English in parked Settings or use the dock").assertIsDisplayed()
        panel.onNodeWithContentDescription("Lower media volume").assertIsDisplayed()
        panel.onNodeWithTag("voice-orb").assertDoesNotExist()
        assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }
}
