package work.velox.launcher.sync

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.util.ReflectionHelpers
import work.velox.launcher.Dock
import work.velox.launcher.GrantReceiver
import work.velox.launcher.Layout
import work.velox.launcher.IsolatedDriverPreferences
import work.velox.launcher.MainActivity
import work.velox.launcher.Theme
import work.velox.launcher.link.*
import work.velox.launcher.profile.DriverHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class ConnectedSettingsTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) internal val driverData = IsolatedDriverPreferences()
    // Queue Compose work on the test clock. An unconfined IO completion can
    // otherwise run a second measure pass while the panel is laying out.
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>(
        effectContext = StandardTestDispatcher()
    )

    private val host by lazy { panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] } }
    private val cockpit get() = host.cockpit
    private val layout get() = cockpit.screen.value.layout
    private val network get() = shadowOf(requireNotNull(host.getApplication<android.app.Application>()
        .getSystemService(ConnectivityManager::class.java)))
    private lateinit var existing: Set<ConnectivityManager.NetworkCallback>
    private val requests = ConcurrentLinkedQueue<String>()
    @Volatile private var offline = false
    @Volatile private var clearAttempts = 0
    @Volatile private var readGrant: () -> Unit = {}
    @Volatile private var stored = Cache()

    // Keep the real activity, account checks, DataStore, screen and retry collector.
    // Only the registration, protected queue and server are simulated. No app hooks.
    private fun connect(remote: Panel, kind: Category, beforeWrite: (Cache) -> Unit = {}) {
        // Driver selection can finish before its foreground layout accepts input.
        awaitPanel { panel.runOnUiThread { cockpit.retryAllowed() && cockpit.screen.value.layoutLoaded } }
        panel.runOnIdle {
            val owner = cockpit
            val vault = object : Vault {
                override fun prepare() = Unit
                override fun clear() {
                    clearAttempts++
                    throw LinkFailure(LinkProblem.Storage)
                }
                override fun write(credential: Credential) = error("Unexpected pairing")
                override fun read(): Credential {
                    readGrant()
                    return Credential(LinkedPanel(remote.device, Instant.MAX), "vpx_" + "0".repeat(43))
                }
            }
            val api = Transport { method, path, body, _ ->
                if (offline) throw LinkFailure(LinkProblem.Offline)
                requests.add("$method $path")
                val result = remote.request(remote.device, path, body)
                Reply(result.code, result.json, result.retryAfterMs)
            }
            val link = PanelLink("https://test.invalid", api, vault)
            val queue = object : BackupStore by remote {
                override fun write(binding: Binding, category: Category, value: String) {
                    val snapshot = if (category == kind) Cache.read(category, value) else null
                    if (snapshot != null) beforeWrite(snapshot)
                    remote.write(binding, category, value)
                    if (snapshot != null) stored = snapshot
                }
            }
            val client = BackupClient(queue, { id, path, body ->
                link.sync(id, path, body) {
                    withContext(Dispatchers.Main.immediate) { owner.backupsAllowed() }
                }
            })
            ReflectionHelpers.setField(owner, "backupLink", link)
            ReflectionHelpers.setField(owner, "backups", client)
        }
    }

    private fun awaitPanel(condition: () -> Boolean) {
        // Account checks return from IO to the Android main looper between frames.
        panel.waitUntil(10_000) {
            panel.waitForIdle()
            condition()
        }
    }

    private fun scrollTo(matcher: SemanticsMatcher) {
        // performScrollToNode can search the same viewport indefinitely with
        // queued effects. Yield a frame per overlapping page under the usual bound.
        val list = panel.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(0)
        val page = list.fetchSemanticsNode().boundsInRoot.height * .65f
        awaitPanel {
            panel.mainClock.advanceTimeByFrame()
            if (panel.onNode(matcher).isDisplayed()) true else {
                list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, page) }
                false
            }
        }
    }

    private fun tap(text: String) {
        val node = panel.onNodeWithText(text)
        if (!node.isDisplayed() && panel.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().size == 1) {
            scrollTo(hasText(text))
        }
        node.assertIsDisplayed().assertIsEnabled().performClick()
        panel.mainClock.advanceTimeByFrame()
        panel.waitForIdle()
    }

    private fun displayed(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        val node = panel.onNode(matcher)
        // Let the returning Home frame finish before sending the next input.
        // Screen state can change before the paused Android and Compose frames.
        awaitPanel {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            panel.mainClock.advanceTimeByFrame()
            node.isDisplayed()
        }
        return node
    }

    private fun openSettings() {
        // The page heading also says Settings. Only tap the actual Home button, once.
        displayed(hasText("Settings") and hasClickAction()).assertIsEnabled().performClick()
        displayed(hasText("Done"))
    }

    private fun settings(tool: String) {
        openSettings()
        tap(tool)
    }

    private fun reconnectInSettings() {
        // The approved upload already satisfies reconnect's queue condition.
        // Validate only after this visit can receive settings, before the first poll.
        openSettings()
        awaitPanel { panel.runOnUiThread { cockpit.receiveAllowed() } }
        validateNetwork()
    }

    private fun allow(kind: Category) {
        settings("Cloud backup")
        awaitPanel { visible("${kind.label} · Off") }
        // The backup screen has no background retry collector.
        existing = network.networkCallbacks.toSet()
        tap("${kind.label} · Off")
        tap("Allow ${kind.label.lowercase()} backup")
        val auto = "Back up future changes automatically"
        awaitPanel { visible(auto) }
        tap(auto)
        tap("Cancel")
        assertFalse(stored.automatic)
        tap(auto)
        panel.onNode(hasText("Automatically back up future manual changes to ${kind.label.lowercase()}?", substring = true)
            and hasText("Changes saved offline will upload when this driver is unlocked and connected.", substring = true))
            .assertIsDisplayed()
        tap("Confirm")
        awaitPanel { visible("Automatic backup is on. Turn off this category to stop and clear its queue.") }
        assertTrue(stored.automatic)
        assertEquals(0, stored.pendingCount)
        tap("Done")
    }

    private fun visible(text: String) = panel.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun theme(value: Theme) {
        settings("Appearance")
        tap(value.name)
        tap("Apply")
        awaitPanel { layout.theme == value }
    }

    private fun validateNetwork() {
        awaitPanel { (network.networkCallbacks - existing).size == 1 }
        offline = false
        val callback = (network.networkCallbacks - existing).single()
        val wifi = ShadowNetwork.newInstance(77)
        callback.onAvailable(wifi)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        callback.onCapabilitiesChanged(wifi, caps)
    }

    private fun reconnect() {
        validateNetwork()
        awaitPanel { stored.pendingCount == 0 && stored.records.isNotEmpty() }
    }

    private fun fullSetting(request: JSONObject, revision: Long, value: JSONObject?): SyncReply {
        assertEquals(0L, request.getLong("cursor"))
        val row = RemoteRecord("default", revision, value)
        return SyncReply(200, JSONObject().put("records", JSONArray().put(row.encode()))
            .put("nextCursor", revision).put("more", false))
    }

    private fun approveIncomingControls(): Panel {
        val kind = Category.Controls
        val remote = Panel(kind)
        connect(remote, kind)
        settings("Cloud backup")
        awaitPanel { visible("Driving controls · Off") }
        existing = network.networkCallbacks.toSet()
        tap("Driving controls · Off")
        tap("Allow driving controls backup")
        awaitPanel { visible("Preview local backup") }
        tap("Preview local backup")
        tap("Upload these 1 items")
        val receive = "Receive future changes automatically"
        awaitPanel { stored.agreed?.revision == 3L && visible(receive) }
        val uploaded = remote.changes.single().getJSONObject("value")
        remote.pull = { fullSetting(it, 3L, uploaded) }
        tap(receive)
        tap("Confirm")
        awaitPanel { stored.receiving && visible("Stop automatic updates") }
        assertFalse(stored.automatic)
        requests.clear()
        tap("Done")
        remote.revisions = { SyncReply(200, JSONObject().put("controls", "4")) }
        return remote
    }

    @Test(timeout = 90_000) fun approvedControlsMirrorTheDockAndPreserveLocalShortcutsWithoutSending() {
        val remote = approveIncomingControls()
        val pin = "test.player/.Music"
        openSettings()
        panel.runOnIdle { cockpit.save { it.pin(pin, true) } }
        awaitPanel { pin in layout.pins && cockpit.pendingLayoutSaves == 0 }
        tap("Done")
        val order = listOf(Dock.Home, Dock.Voice, Dock.Maps, Dock.Softer, Dock.Louder, Dock.Mute, Dock.Play, Dock.Next)
        val expected = layout.copy(rightDriver = true, miles = true, order = order)
        remote.pull = { fullSetting(it, 4L, PortableSettings.controls(expected).value) }
        reconnect()
        openSettings()
        awaitPanel { layout == expected && stored.agreed?.revision == 4L && visible("Settings updated") }
        // Find the same row throughout the change, then check its rendered value.
        val speed = hasText("Speed in km/h") or hasText("Speed in mph")
        scrollTo(speed)
        displayed(hasText("Speed in mph"))
        panel.onNodeWithText("Driver on right").assertIsDisplayed()
        panel.onNodeWithText("Speed in mph").assertIsDisplayed()
        tap("Done")
        val positions = listOf("Next track", "Play media", "Mute media", "Raise media volume",
            "Lower media volume", "Maps", "Voice command", "Home").map {
            panel.onNodeWithContentDescription(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left
        }
        assertTrue(positions.zipWithNext().all { (a, b) -> a < b })
        assertEquals(listOf(pin), layout.pins)
        assertEquals(0, stored.pendingCount)
        assertEquals(0L, requireNotNull(cockpit.backups).queuedEdits.value)
        assertEquals(1, remote.changes.size)
    }

    @Test(timeout = 90_000) fun changingUnitsDuringADownloadKeepsTheNewControlsForReview() {
        val remote = approveIncomingControls()
        val before = layout
        val value = PortableSettings.controls(before.copy(rightDriver = true)).value
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        remote.pull = { request ->
            started.countDown()
            assertTrue(release.await(15, TimeUnit.SECONDS))
            fullSetting(request, 4L, value)
        }
        try {
            reconnectInSettings()
            awaitPanel { started.count == 0L }
            tap("Speed in km/h")
            awaitPanel { layout.miles && cockpit.pendingLayoutSaves == 0 }
        } finally {
            release.countDown()
        }
        awaitPanel { visible("New controls") }
        assertEquals(before.copy(miles = true), layout)
        assertEquals(3L, stored.agreed?.revision)
        assertEquals(0, stored.pendingCount)
        tap("Cloud backup")
        awaitPanel { visible("Driving controls · Receive") }
        tap("Driving controls · Receive")
        remote.pull = { fullSetting(it, 4L, value) }
        tap("Review cloud copies")
        awaitPanel { stored.cursor == 4L && visible("Review cloud copies") }
        tap("Restore on this panel")
        tap("Confirm")
        awaitPanel { layout == before.copy(rightDriver = true) && stored.agreed?.revision == 4L }
        assertEquals(0L, requireNotNull(cockpit.backups).queuedEdits.value)
        assertEquals(1, remote.changes.size)
    }

    private fun approveIncomingAppearance(remote: Panel, beforeWrite: (Cache) -> Unit = {}) {
        connect(remote, Category.Appearance, beforeWrite)
        theme(Theme.Clean)
        awaitPanel { cockpit.pendingLayoutSaves == 0 }
        allow(Category.Appearance)
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Automatic") }
        tap("Appearance · Automatic")
        tap("Preview local backup")
        tap("Upload these 1 items")
        val receive = "Receive future changes automatically"
        awaitPanel { stored.agreed?.revision == 3L && visible(receive) }
        val uploaded = remote.changes.single().getJSONObject("value")
        assertEquals("Clean", uploaded.getString("theme"))
        assertTrue(stored.automatic)
        assertFalse(stored.receiving)
        remote.pull = { fullSetting(it, 3L, uploaded) }
        requests.clear()
        tap(receive)
        tap("Cancel")
        assertFalse(stored.receiving)
        assertTrue(requests.isEmpty())
        tap(receive)
        tap("Confirm")
        awaitPanel { stored.receiving && visible("Stop automatic updates") }
        assertEquals(listOf("GET sync", "POST sync/pull"), requests.toList())
        assertTrue(stored.automatic)
        requests.clear()
        tap("Done")
    }

    @Test(timeout = 90_000) fun separatelyApprovedAppearanceAppliesInSettingsWithoutEchoingAnUpload() {
        val remote = Panel()
        approveIncomingAppearance(remote)
        val expected = layout.copy(theme = Theme.Elegant)
        remote.pull = { fullSetting(it, 4L, PortableSettings.appearance(expected).value) }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "4")) }
        reconnect()
        assertEquals(Theme.Clean, layout.theme)
        tap("Settings")
        awaitPanel { layout == expected && stored.agreed?.revision == 4L && visible("Settings updated") }
        assertEquals(listOf("GET sync/revisions", "GET sync", "POST sync/pull"), requests.take(3))
        assertEquals(4L, stored.records["default"]?.revision)
        assertEquals(0, stored.pendingCount)
        assertEquals(0L, requireNotNull(cockpit.backups).queuedEdits.value)
        assertEquals(1, remote.changes.size)
    }

    // Hold a valid server response until this connection or foreground session ends.
    private fun interruptIncoming(remote: Panel, interrupt: () -> Unit): Layout {
        approveIncomingAppearance(remote)
        val before = layout
        val late = PortableSettings.appearance(before.copy(theme = Theme.Sport)).value
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val returned = AtomicBoolean()
        remote.pull = { request ->
            val reply = fullSetting(request, 4L, late)
            started.countDown()
            returned.set(release.await(15, TimeUnit.SECONDS))
            reply
        }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "4")) }
        try {
            reconnectInSettings()
            awaitPanel { started.count == 0L }
            interrupt()
        } finally {
            release.countDown()
        }
        awaitPanel { returned.get() }
        assertEquals(before, layout)
        assertEquals(3L, stored.agreed?.revision)
        assertEquals(1, requests.count { it == "POST sync/pull" })
        return before
    }

    @Test(timeout = 90_000) fun changingNetworksRequiresFreshValidationAndANewDownload() {
        val remote = Panel()
        val replacement = ShadowNetwork.newInstance(78)
        val before = interruptIncoming(remote) {
            (network.networkCallbacks - existing).single().onAvailable(replacement)
            // Deliver the loss of validation before releasing the old response.
            panel.mainClock.advanceTimeByFrame()
            panel.waitForIdle()
        }
        val fresh = before.copy(theme = Theme.Elegant)
        remote.pull = { fullSetting(it, 5L, PortableSettings.appearance(fresh).value) }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "5")) }
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        (network.networkCallbacks - existing).single().onCapabilitiesChanged(replacement, caps)
        awaitPanel { layout == fresh && stored.agreed?.revision == 5L }
        assertEquals(0, stored.pendingCount)
        assertEquals(1, remote.changes.size)
    }

    @Test(timeout = 90_000) fun rejectedCredentialsEndPollingEvenWhenClearingTheVaultFails() {
        val remote = Panel()
        approveIncomingAppearance(remote)
        val before = layout
        remote.pull = { fullSetting(it, 4L, null) }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "4")) }
        reconnect()
        tap("Settings")
        awaitPanel { visible("New appearance") }
        remote.pull = { SyncReply(401) }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "5")) }
        panel.mainClock.advanceTimeBy(15_100L)
        awaitPanel { clearAttempts > 0 && !visible("New appearance") }
        val denied = requests.size
        panel.mainClock.advanceTimeBy(30_100L)
        panel.waitForIdle()
        assertEquals(1, clearAttempts)
        assertEquals(denied, requests.size)
        assertEquals(before, layout)
        assertEquals(3L, stored.agreed?.revision)
    }

    @Test(timeout = 90_000) fun losingFocusDiscardsALateThemeAndTheNextDeletionNeedsManualReview() {
        val remote = Panel()
        val before = interruptIncoming(remote) {
            panel.runOnUiThread { panel.activity.onWindowFocusChanged(false) }
        }
        awaitPanel { (network.networkCallbacks - existing).isEmpty() }

        remote.pull = { fullSetting(it, 5L, null) }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "5")) }
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(true) }
        reconnectInSettings()
        awaitPanel { visible("New appearance") && requests.count { it == "POST sync/pull" } == 2 }
        val checks = requests.count { it == "GET sync/revisions" }
        awaitPanel {
            panel.mainClock.advanceTimeBy(15_100L)
            requests.count { it == "GET sync/revisions" } > checks + 1
        }
        assertTrue(visible("New appearance"))
        assertEquals(2, requests.count { it == "POST sync/pull" })
        assertEquals(before, layout)
        assertEquals(3L, stored.agreed?.revision)
        assertEquals(0, stored.pendingCount)
        assertEquals(1, remote.changes.size)
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "6")) }
        remote.pull = { SyncReply(403) }
        awaitPanel {
            panel.mainClock.advanceTimeBy(15_100L)
            requests.count { it == "POST sync/pull" } == 3 && !visible("New appearance")
        }
        val denied = requests.size
        panel.mainClock.advanceTimeBy(15_100L)
        panel.waitForIdle()
        assertEquals(denied, requests.size)
        assertEquals(before, layout)
    }

    @Test(timeout = 90_000) fun aNewCloudCopyShowsOnlyInOnlineSettingsAndNeverChangesTheLayout() {
        val kind = Category.Appearance
        val remote = Panel(kind)
        connect(remote, kind)
        // Manual permission is enough for a revision check, never for an upload.
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Off") }
        existing = network.networkCallbacks.toSet()
        tap("Appearance · Off")
        tap("Allow appearance backup")
        awaitPanel { visible("Back up future changes automatically") }
        assertFalse(stored.automatic)
        val before = stored.encode()
        val previous = layout
        val hint = "New appearance"
        val checks = java.util.concurrent.atomic.AtomicInteger()
        remote.revisions = {
            checks.incrementAndGet()
            SyncReply(200, JSONObject().put("appearance", "9007199254740993"))
        }
        tap("Done")
        awaitPanel { (network.networkCallbacks - existing).size == 1 }
        val callback = (network.networkCallbacks - existing).single()
        val wifi = ShadowNetwork.newInstance(44)
        val caps = ShadowNetworkCapabilities.newInstance()
        callback.onAvailable(wifi)
        callback.onCapabilitiesChanged(wifi, caps)
        tap("Settings")
        assertFalse(visible(hint))
        assertEquals(0, checks.get())
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        callback.onCapabilitiesChanged(wifi, caps)
        awaitPanel { visible(hint) }
        // A successful later check can clear an outdated hint without a network switch.
        val newer = remote.revisions
        remote.revisions = { SyncReply(200) }
        panel.mainClock.advanceTimeBy(15_100L)
        awaitPanel { !visible(hint) }
        remote.revisions = newer
        panel.mainClock.advanceTimeBy(15_100L)
        awaitPanel { visible(hint) }
        callback.onLost(wifi)
        awaitPanel { !visible(hint) }
        callback.onAvailable(wifi)
        callback.onCapabilitiesChanged(wifi, caps)
        awaitPanel { visible(hint) }
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(false) }
        awaitPanel { !visible(hint) && (network.networkCallbacks - existing).isEmpty() }
        assertEquals(previous, layout)
        assertEquals(before, stored.encode())
        assertTrue(remote.changes.isEmpty())
    }

    @Test(timeout = 90_000) fun interruptedReceiptRequiresReviewAfterTheDriverRevertsOffline() {
        val kind = Category.Appearance
        val remote = Panel(kind)
        val rejected = AtomicBoolean()
        approveIncomingAppearance(remote) { snapshot ->
            if (snapshot.agreed?.revision == 4L) {
                rejected.set(true)
                throw java.io.IOException("Protected storage unavailable")
            }
        }
        val original = layout
        val next = original.copy(theme = Theme.Elegant)
        val incoming = PortableSettings.appearance(next).value
        remote.pull = { fullSetting(it, 4L, incoming) }
        remote.revisions = { SyncReply(200, JSONObject().put("appearance", "4")) }
        reconnect()
        tap("Settings")
        awaitPanel { layout == next && rejected.get() && visible("New appearance") }
        assertTrue(stored.interrupted)
        assertEquals(3L, stored.agreed?.revision)
        assertEquals(0, stored.pendingCount)
        tap("Done")

        // Switching through Guest creates a new cockpit and backup client in this process.
        val first = cockpit
        settings("Drivers")
        tap("Switch to guest")
        awaitPanel { !host.busy && cockpit.owner == null && cockpit.screen.value.unlocked }
        assertNull(cockpit.backups)
        settings("Drivers")
        tap("Switch to Driver")
        connect(remote, kind)
        assertNotSame(first, cockpit)
        awaitPanel { layout == next }
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Review update") }
        tap("Done")
        offline = true
        theme(original.theme)
        awaitPanel { cockpit.pendingLayoutSaves == 0 && stored.edit != null }
        assertEquals(0L, stored.edit?.baseRevision)
        assertEquals(1, remote.changes.size)

        remote.mutation = { SyncReply(200, JSONObject().put("status", "conflict").put("revision", 5L)) }
        validateNetwork()
        awaitPanel { stored.blocked }
        assertEquals(2, remote.changes.size)
        val edit = remote.changes.last()
        assertEquals(0L, edit.getLong("baseRevision"))
        assertEquals("Clean", edit.getJSONObject("value").getString("theme"))
        assertEquals(original, layout)
        val conflict = RemoteRecord("default", 5, incoming, listOf(edit.getJSONObject("value")))
        remote.pull = { SyncReply(200, JSONObject().put("records", JSONArray().put(conflict.encode()))
            .put("nextCursor", 5L).put("more", false)) }
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Blocked") }
        tap("Appearance · Blocked")
        tap("Review cloud copies")
        awaitPanel { stored.cursor == 5L && visible("Review cloud copies") }
        tap("Keep current · Elegant · Night · Panel brightness · Startup on")
        remote.mutation = { SyncReply(200, JSONObject().put("status", "complete").put("revision", 6L)) }
        tap("Confirm")
        awaitPanel { stored.pendingCount == 0 && visible("Review cloud copies") }
        assertTrue(remote.changes.last().getBoolean("resolve"))
        assertEquals(5L, remote.changes.last().getLong("baseRevision"))
        assertTrue(stored.interrupted)
        assertEquals(original, layout)

        remote.pull = { request ->
            if (request.getLong("cursor") == 6L)
                SyncReply(200, JSONObject().put("records", JSONArray()).put("nextCursor", 6L).put("more", false))
            else {
                val row = RemoteRecord("default", 6, incoming)
                SyncReply(200, JSONObject().put("records", JSONArray().put(row.encode()))
                    .put("nextCursor", 6L).put("more", false))
            }
        }
        tap("Review cloud copies")
        awaitPanel { stored.cursor == 6L && visible("Review cloud copies") }
        tap("Restore on this panel")
        tap("Confirm")
        awaitPanel { layout == next && stored.agreed?.revision == 6L && !stored.interrupted }
        awaitPanel { visible("Settings restored on this panel.") }
        assertFalse(visible("Restore on this panel"))
        assertTrue(visible("New cloud settings can apply while this driver has Settings open."))
        assertTrue(stored.receiving && stored.automatic)
        assertEquals(3, remote.changes.size)
        assertEquals(0, stored.pendingCount)
    }

    @Test(timeout = 90_000) fun offlineThemeSurvivesGuestAndReturnsOnlyToItsDriver() {
        val kind = Category.Appearance
        val remote = Panel(kind)
        connect(remote, kind)
        allow(kind)
        offline = true
        settings("Speed in km/h")
        awaitPanel { layout.miles && cockpit.pendingLayoutSaves == 0 }
        tap("Done")
        assertEquals(0L, requireNotNull(cockpit.backups).queuedEdits.value)
        assertEquals(0, stored.pendingCount)
        theme(Theme.Elegant)
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Automatic · 1 pending") }
        tap("Done")
        val original = cockpit
        settings("Drivers")
        tap("Switch to guest")
        awaitPanel { !host.busy && cockpit.owner == null && cockpit.screen.value.unlocked }
        assertNull(cockpit.backups)
        assertEquals(Theme.Modern, layout.theme)
        theme(Theme.Simple)
        settings("Drivers")
        tap("Switch to Driver")
        connect(remote, kind)
        assertNotSame(original, cockpit)
        awaitPanel { layout.theme == Theme.Elegant && layout.miles }
        assertTrue(remote.changes.isEmpty())
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Automatic · 1 pending") }
        tap("Done")
        reconnect()
        val edit = remote.changes.single()
        assertEquals("appearance", edit.getString("category"))
        assertEquals("Elegant", edit.getJSONObject("value").getString("theme"))
        assertEquals(setOf("theme", "light"), edit.getJSONObject("value").keys().asSequence().toSet())
    }

    @Test(timeout = 90_000) fun controlsIgnoreInterruptedSavesShortcutsAndExplicitRestores() {
        val kind = Category.Controls
        val remote = Panel(kind)
        connect(remote, kind)
        allow(kind)
        offline = true
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val resumed = AtomicBoolean()
        readGrant = {
            reading.countDown()
            resumed.set(resume.await(15, TimeUnit.SECONDS))
        }
        try {
            settings("Speed in km/h")
            awaitPanel { layout.miles && reading.count == 0L }
            panel.runOnUiThread { panel.activity.onWindowFocusChanged(false) }
        } finally {
            readGrant = {}
            resume.countDown()
        }
        awaitPanel { cockpit.pendingLayoutSaves == 0 }
        assertTrue("Registration lookup timed out", resumed.get())
        assertTrue(layout.miles)
        assertEquals(0, stored.pendingCount)
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(true) }
        tap("Settings")
        val shortcut = "test.player/.Music"
        panel.runOnIdle { cockpit.save { it.pin(shortcut, true) } }
        awaitPanel { shortcut in layout.pins && cockpit.pendingLayoutSaves == 0 }
        val client = requireNotNull(cockpit.backups)
        assertEquals(0L, client.queuedEdits.value)
        assertEquals(0, stored.pendingCount)
        tap("Driver on left")
        awaitPanel { layout.rightDriver && stored.pendingCount == 1 }
        tap("Done")
        reconnect()
        val change = remote.changes.single()
        assertEquals("controls", change.getString("category"))
        val value = change.getJSONObject("value")
        assertTrue(value.getBoolean("rightDriver"))
        assertTrue(value.getBoolean("miles"))
        assertEquals(setOf("order", "miles", "rightDriver"), value.keys().asSequence().toSet())
        remote.pull = {
            val record = RemoteRecord("default", 6, PortableSettings.controls(Layout()).value)
            SyncReply(200, JSONObject().put("records", JSONArray().put(record.encode()))
                .put("nextCursor", 6L).put("more", false))
        }
        settings("Cloud backup")
        awaitPanel { visible("Driving controls · Automatic") }
        tap("Driving controls · Automatic")
        tap("Review cloud copies")
        awaitPanel { stored.cursor == 6L && visible("Review cloud copies") }
        assertTrue(layout.rightDriver)
        tap("Restore on this panel")
        tap("Confirm")
        awaitPanel { !layout.rightDriver && !layout.miles && stored.agreed?.revision == 6L }
        tap("Done")
        assertEquals(listOf(shortcut), layout.pins)
        assertEquals(0, stored.pendingCount)
        assertEquals(1L, client.queuedEdits.value)
        assertEquals(1, remote.changes.size)
    }

    @Test(timeout = 90_000) fun aNewerCloudCopyNeedsReviewAgainBeforeApplyingSettings() {
        val kind = Category.Appearance
        val remote = Panel(kind)
        connect(remote, kind)
        settings("Cloud backup")
        awaitPanel { visible("Appearance · Off") }
        tap("Appearance · Off")
        tap("Allow appearance backup")
        awaitPanel { visible("Back up future changes automatically") }
        val previous = layout
        val version = java.util.concurrent.atomic.AtomicLong(6L)
        remote.pull = { body ->
            val revision = version.get()
            val rows = JSONArray()
            if (body.getLong("cursor") < revision) {
                val theme = if (revision == 6L) Theme.Sport else Theme.Elegant
                val value = PortableSettings.appearance(Layout(theme = theme)).value
                rows.put(RemoteRecord("default", revision, value).encode())
            }
            SyncReply(200, JSONObject().put("records", rows).put("nextCursor", revision).put("more", false))
        }
        tap("Review cloud copies")
        awaitPanel { stored.cursor == 6L && visible("Review cloud copies") }
        tap("Restore on this panel")
        version.set(7L)
        tap("Confirm")
        awaitPanel { visible("Cloud settings changed. Review the latest copy before restoring.") }
        assertEquals(previous, layout)
        assertFalse(visible("Restore on this panel"))
        assertEquals(6L, stored.cursor)
        assertNull(stored.agreed)

        // A second writer can commit a local edit while the final cloud read is in flight.
        tap("Review cloud copies")
        awaitPanel { stored.cursor == 7L && visible("Review cloud copies") }
        val prefs = work.velox.launcher.Preferences(panel.activity, cockpit.owner)
        val server = remote.pull
        remote.pull = { request ->
            prefs.save { it.copy(theme = Theme.Clean) }
            server(request)
        }
        tap("Restore on this panel")
        tap("Confirm")
        awaitPanel { visible("Settings changed on this panel. Review the copy again before restoring.") }
        awaitPanel { layout.theme == Theme.Clean }
        assertNull(stored.agreed)
        assertFalse(visible("Restore on this panel"))

        // Review again. An empty incremental response is valid for review.
        // Confirm must read the full record again, from cursor zero.
        remote.pull = server
        tap("Review cloud copies")
        awaitPanel { visible("Review cloud copies") }
        tap("Restore on this panel")
        tap("Confirm")
        awaitPanel { layout.theme == Theme.Elegant && visible("Settings restored on this panel.") }
        assertEquals(7L, stored.agreed?.revision)
        assertFalse(visible("Restore on this panel"))
        assertEquals(0, stored.pendingCount)
        assertTrue(remote.changes.isEmpty())
    }
}
