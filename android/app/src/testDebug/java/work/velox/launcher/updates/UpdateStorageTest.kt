package work.velox.launcher.updates

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import work.velox.launcher.GrantReceiver
import work.velox.launcher.MainActivity
import work.velox.launcher.Page
import work.velox.launcher.profile.DriverHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class UpdateStorageTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    @Test(timeout = 60_000) fun lowStorageKeepsReleaseDetailsAndResetsRestartApproval() {
        val host = panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] }
        panel.waitUntil(10_000) {
            panel.waitForIdle()
            !host.busy && host.cockpit.screen.value.unlocked
        }
        // Robolectric can reuse a process singleton across different Applications.
        // Keep simulated update state out of the install receiver's next cold start.
        val instance = PanelUpdater::class.java.getDeclaredField("instance").apply { isAccessible = true }
        val previous = instance.get(null)
        val controller = UpdateController(panel.activity.application)
        val ui = controller.ui
        val original = ui.value
        val offer = UpdateOffer("1.2.3", 1_002_003, 2_000_000, "", "", "", 29)
        fun show(status: UpdateStatus) = panel.runOnIdle {
            ui.value = original.copy(result = status, message = status.description(), busy = false)
        }
        val approval = panel.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        try {
            instance.set(null, controller)
            show(UpdateStatus.Downloaded(offer))
            panel.runOnIdle { host.cockpit.open(Page.Updates) }
            approval.assertIsOff().performClick().assertIsOn()
            show(UpdateStatus.StorageLow(offer))
            panel.onNodeWithText("VELOX 1.2.3  ·  2 MiB").assertExists()
            panel.onNodeWithText("Release notes").assertExists()
            panel.onNodeWithText(STORAGE_LOW_MESSAGE).assertExists()
            panel.onNodeWithText("Check for updates").assertExists()
            approval.assertDoesNotExist()
            panel.onNodeWithText("Install verified update").assertDoesNotExist()
            panel.onNodeWithText("Open Android approval").assertDoesNotExist()
            show(UpdateStatus.Downloaded(offer))
            approval.assertIsOff().performClick().assertIsOn()
            show(UpdateStatus.Incompatible)
            panel.onNodeWithText(UpdateStatus.Incompatible.description()).assertExists()
            panel.onNodeWithText("Check for updates").assertExists()
            approval.assertDoesNotExist()
            panel.onNodeWithText("Install verified update").assertDoesNotExist()
            panel.onNodeWithText("Open Android approval").assertDoesNotExist()
            show(UpdateStatus.Downloaded(offer))
            approval.assertIsOff()
            show(UpdateStatus.Rejected)
            panel.onNodeWithText("Release notes").assertDoesNotExist()
            approval.assertDoesNotExist()
        } finally {
            instance.set(null, previous)
        }
    }
}
