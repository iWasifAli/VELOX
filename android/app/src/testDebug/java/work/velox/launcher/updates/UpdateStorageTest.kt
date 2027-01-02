package work.velox.launcher.updates

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.work.Configuration
import androidx.work.WorkManager
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import work.velox.launcher.GrantReceiver
import work.velox.launcher.IsolatedDriverPreferences
import work.velox.launcher.MainActivity
import work.velox.launcher.Page
import work.velox.launcher.Preferences
import work.velox.launcher.Theme
import work.velox.launcher.showSavedDesign
import work.velox.launcher.profile.DriverHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class UpdateStorageTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) internal val isolated = IsolatedDriverPreferences()
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>(
        effectContext = StandardTestDispatcher()
    )

    private fun withUpdates(controller: UpdateController, test: (DriverHost) -> Unit) {
        val host = panel.showSavedDesign()
        // Robolectric can reuse a process singleton across different Applications.
        // Keep simulated update state out of the install receiver's next cold start.
        val instance = PanelUpdater::class.java.getDeclaredField("instance").apply { isAccessible = true }
        val previous = instance.get(null)
        try {
            instance.set(null, controller)
            test(host)
        } finally {
            instance.set(null, previous)
        }
    }

    @Test(timeout = 60_000) fun interruptedDownloadChecksTheOfferAgainAndKeepsTheSavedDriver() {
        val app = panel.activity.application
        // Robolectric does not run the package's AndroidX startup provider here.
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        val bytes = ByteArray(70_000) { it.toByte() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        val first = UpdateOffer("1.2.3", 1_002_003, bytes.size.toLong(), "", "first", digest, 29)
        val next = first.copy(versionName = "1.2.4", versionCode = 1_002_004, apkUrl = "next")
        val requests = ConcurrentLinkedQueue<String>()
        val feed = object : ReleaseFeed {
            @Volatile var current = first
            override suspend fun check(assets: Assets, onCurrent: (UpdateOffer) -> Unit) = UpdateStatus.Available(current)
            override fun matches(offer: UpdateOffer, apk: AppIdentity?) = offer == current
        }
        val folder = app.cacheDir.resolve("transfers")
        val client = PanelUpdates({ feed }, { folder }, { null }, Assets { url, consume ->
            requests.add(url)
            val size = if (requests.size < 3) bytes.size - 1 else bytes.size
            bytes.inputStream(0, size).use(consume)
        })
        val controller = UpdateController(app, client)
        withUpdates(controller) { host ->
            val approval = panel.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            fun waitFor(status: UpdateStatus) {
                panel.waitUntil(10_000) {
                    panel.mainClock.advanceTimeByFrame()
                    panel.waitForIdle()
                    val state = controller.ui.value
                    !state.busy && state.result == status && state.progress == null
                }
                panel.mainClock.advanceTimeByFrame()
                assertTrue(app.packageManager.packageInstaller.mySessions.isEmpty())
                assertEquals("local", host.cockpit.owner)
                assertEquals(Theme.Clean, runBlocking { Preferences(app, "local").layouts.first().theme })
                assertFalse(folder.resolve("velox.partial.apk").exists())
            }
            fun tap(label: String) = panel.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
            panel.runOnIdle {
                // A paused manual download lost its reviewed offer when the process stopped.
                controller.ui.value = controller.ui.value.copy(policy = UpdatePolicy(automatic = false, paused = true))
                host.cockpit.open(Page.Updates)
            }
            panel.mainClock.advanceTimeByFrame()
            tap("Resume download")
            waitFor(UpdateStatus.Available(first))
            assertTrue(requests.isEmpty())
            tap("Download update")
            waitFor(UpdateStatus.Interrupted(first))
            approval.assertDoesNotExist()
            feed.current = next
            tap("Retry download")
            waitFor(UpdateStatus.Available(next))
            assertEquals(listOf("first"), requests.toList())
            panel.onNodeWithText("VELOX 1.2.4  ·  1 MiB").assertExists()
            tap("Download update")
            waitFor(UpdateStatus.Interrupted(next))
            approval.assertDoesNotExist()
            tap("Retry download")
            waitFor(UpdateStatus.Downloaded(next))
            approval.assertIsOff()
            assertArrayEquals(bytes, folder.resolve("velox.apk").readBytes())
            assertEquals(listOf("first", "next", "next"), requests.toList())
        }
    }

    @Test(timeout = 60_000) fun lowStorageKeepsReleaseDetailsAndResetsRestartApproval() {
        val controller = UpdateController(panel.activity.application)
        val ui = controller.ui
        val original = ui.value
        val offer = UpdateOffer("1.2.3", 1_002_003, 2_000_000, "", "", "", 29)
        fun show(status: UpdateStatus) {
            panel.runOnIdle { ui.value = original.copy(result = status, message = status.description(), busy = false) }
            panel.mainClock.advanceTimeByFrame()
        }
        val approval = panel.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        withUpdates(controller) { host ->
            show(UpdateStatus.Downloaded(offer))
            panel.runOnIdle { host.cockpit.open(Page.Updates) }
            panel.mainClock.advanceTimeByFrame()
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
            show(UpdateStatus.Interrupted(offer))
            panel.onNodeWithText("VELOX 1.2.3  ·  2 MiB").assertExists()
            panel.onNodeWithText("Release notes").assertExists()
            panel.onNodeWithText("Retry download").assertIsEnabled()
            approval.assertDoesNotExist()
            panel.onNodeWithText("Install verified update").assertDoesNotExist()
            panel.onNodeWithText("Open Android approval").assertDoesNotExist()
            show(UpdateStatus.Unavailable)
            panel.onNodeWithText("Retry download").assertDoesNotExist()
            panel.onNodeWithText("Release notes").assertDoesNotExist()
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
        }
    }
}
