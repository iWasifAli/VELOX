package work.velox.launcher.sync

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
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
import work.velox.launcher.GrantReceiver
import work.velox.launcher.Layout
import work.velox.launcher.MainActivity
import work.velox.launcher.Theme
import work.velox.launcher.link.*
import work.velox.launcher.profile.DriverHost
import work.velox.launcher.profile.driverPreferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class ConnectedSettingsTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    // DriverStore caches DataStores by owner for the life of the process.
    // Keep real persistence across driver switches, but isolate each journey.
    @get:Rule(order = 1) val driverData = object : org.junit.rules.ExternalResource() {
        private fun reset() {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            kotlinx.coroutines.runBlocking {
                app.driverPreferences("local").updateData { androidx.datastore.preferences.core.emptyPreferences() }
            }
        }
        override fun before() = reset()
        override fun after() = reset()
    }
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>()

    private val host by lazy { panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] } }
    private val cockpit get() = host.cockpit
    private val layout get() = cockpit.screen.value.layout
    private val network get() = shadowOf(requireNotNull(host.getApplication<android.app.Application>()
        .getSystemService(ConnectivityManager::class.java)))
    private lateinit var existing: Set<ConnectivityManager.NetworkCallback>
    @Volatile private var offline = false
    @Volatile private var readGrant: () -> Unit = {}
    @Volatile private var stored = Cache()

    // Keep the real activity, account checks, DataStore, screen and retry collector.
    // Only the registration, protected queue and server are simulated. No app hooks.
    private fun connect(remote: Panel, kind: Category) {
        awaitPanel { !host.busy && cockpit.owner != null && cockpit.screen.value.unlocked }
        panel.runOnIdle {
            val owner = cockpit
            val vault = object : Vault {
                override fun prepare() = Unit
                override fun clear() = error("Unexpected sign out")
                override fun write(credential: Credential) = error("Unexpected pairing")
                override fun read(): Credential {
                    readGrant()
                    return Credential(LinkedPanel(remote.device, Instant.MAX), "vpx_" + "0".repeat(43))
                }
            }
            val api = Transport { _, path, body, _ ->
                if (offline) throw LinkFailure(LinkProblem.Offline)
                val result = remote.request(remote.device, path, body)
                Reply(result.code, result.json, result.retryAfterMs)
            }
            val link = PanelLink("https://test.invalid", api, vault)
            val queue = object : BackupStore by remote {
                override fun write(binding: Binding, category: Category, value: String) {
                    remote.write(binding, category, value)
                    if (category == kind) stored = Cache.read(category, value)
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

    private fun tap(text: String) {
        val node = panel.onNodeWithText(text)
        if (!node.isDisplayed() && panel.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().size == 1) {
            panel.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        }
        node.assertIsDisplayed().assertIsEnabled().performClick()
    }

    private fun settings(tool: String) {
        tap("Settings")
        tap(tool)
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

    private fun reconnect() {
        awaitPanel { (network.networkCallbacks - existing).size == 1 }
        offline = false
        val callback = (network.networkCallbacks - existing).single()
        val wifi = ShadowNetwork.newInstance(77)
        callback.onAvailable(wifi)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        callback.onCapabilitiesChanged(wifi, caps)
        awaitPanel { stored.pendingCount == 0 && stored.records.isNotEmpty() }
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
