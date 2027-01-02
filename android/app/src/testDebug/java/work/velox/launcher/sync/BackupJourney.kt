package work.velox.launcher.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import work.velox.launcher.Dock
import work.velox.launcher.Layout
import work.velox.launcher.LightMode
import work.velox.launcher.Theme
import work.velox.launcher.scenes.LayoutChange

// Host-only entry point for tools/test-connected --backup. The Rust test creates
// the two registrations and sends the disposable fixture credentials over stdin.
private val category = Category.Appearance

private class TestApi(private val port: Int) {
    fun call(method: String, path: String, token: String, body: JSONObject? = null): SyncReply {
        val url = URL("http://127.0.0.1:$port/v1/$path")
        val connection = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (method == "DELETE") connection.setRequestProperty("Origin", "https://site.velox.test")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            if (code != 200) return SyncReply(code)
            return SyncReply(code, JSONObject(connection.inputStream.bufferedReader().use { it.readText() }))
        } finally {
            connection.disconnect()
        }
    }
}

private class TestPanel(private val api: TestApi) : BackupStore, SyncTransport {
    val device = UUID.fromString(readln())
    private val token = readln()
    private val disk = mutableMapOf<Pair<Binding, Category>, String>()
    private var now = System.currentTimeMillis()
    var client = BackupClient(this, this) { now }
        private set
    var offline = false
    var loseNextReceipt = false
    var uploads = 0
    var pulls = 0
    var rejections = 0
    private var requests = 0
    private var revisionChecks = 0
    private var lastStatus = 0
    private var lastFullAppearance = 0

    override fun binding(device: UUID) = disk.keys.map { it.first }.distinct().singleOrNull { it.device == device }
    override fun read(binding: Binding, category: Category) = disk[binding to category]
    override fun write(binding: Binding, category: Category, value: String) { disk[binding to category] = value }
    override fun discard(binding: Binding, category: Category) { disk.remove(binding to category) }

    override suspend fun request(deviceId: UUID, path: String, body: JSONObject?): SyncReply {
        requests++
        check(deviceId == device)
        if (offline) throw IOException()
        val method = if (body == null) "GET" else "POST"
        if (path == "sync/revisions") {
            check(method == "GET")
            revisionChecks++
        }
        if (path == "sync" && body == null) lastStatus = requests
        if (path == "sync/pull" && body != null && body.getString("category") == category.key &&
            body.getLong("cursor") == 0L) lastFullAppearance = requests
        val write = path == "sync" && body != null
        if (write) uploads++
        if (path == "sync/pull") pulls++
        val result = api.call(method, path, token, body)
        if (result.code == 401) rejections++
        if (write && loseNextReceipt && result.code == 200) {
            loseNextReceipt = false
            throw IOException()
        }
        return result
    }

    suspend fun enable(kind: Category = category) {
        check(client.refresh(device).deviceId == device)
        check(client.consent(kind, true).categories.getValue(kind).enabled)
    }

    suspend fun checkNewer(expected: Set<Category>?, calls: Int = 1): Map<Category, Long>? {
        client.detach()
        val before = requests
        val checks = revisionChecks
        val saved = disk.toMap()
        val revisions = client.newerSettings(device, this)
        check(revisions?.keys == expected)
        // A passive check cannot discover, pull, upload, change consent or advance local state.
        check(requests - before == calls && revisionChecks - checks == calls)
        check(disk == saved)
        return revisions
    }

    suspend fun reviewNew(kind: Category = category): RemoteRecord {
        checkNewer(setOf(kind))
        check(client.refresh(device).deviceId == device)
        return review(kind)
    }

    suspend fun recordRestore(kind: Category, row: RemoteRecord, layout: Layout) {
        val calls = requests
        check(client.recordRestore(kind, row.revision, layout))
        check(requests == calls)
        val cache = Cache.read(kind, read(requireNotNull(binding(device)), kind))
        check(cache.agreed?.revision == row.revision && cache.pendingCount == 0)
    }

    suspend fun checkAppearanceRead(action: suspend () -> Unit) {
        val before = requests
        action()
        // A live grant check followed by one full pull. No consent request or upload.
        check(lastStatus == before + 1 && lastFullAppearance == before + 2 && requests == before + 2)
    }

    suspend fun send(theme: Theme): CategoryState {
        val record = PortableSettings.appearance(Layout(theme = theme, light = LightMode.Day))
        return client.upload(category, listOf(record)).categories.getValue(category)
    }

    suspend fun editOffline(before: Theme, after: Theme) {
        client.detach()
        offline = true
        val current = Layout(theme = before, light = LightMode.Day)
        client.capture(LayoutChange(current, current.copy(theme = after))) { device }
        val saved = client.refresh(device)
        check(saved.localOnly && saved.categories.getValue(category).pending == 1)
    }

    suspend fun review(kind: Category = category): RemoteRecord {
        val view = client.pull(kind)
        check(view.loaded == kind)
        return view.categories.getValue(kind).records.single()
    }

    suspend fun restartOnline() {
        client.detach()
        offline = false
        now += 6_000L
        client = BackupClient(this, this) { now }
        check(client.reconnect(device, this) == null)
    }
}

// The browser harness passes only a disposable panel registration on stdin.
// Exercise the Android client's consent and decoding before the simulated restore.
object BrowserRestore {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking {
        val panel = TestPanel(TestApi(readln().toInt()))
        val revision = readln().toLong()
        val controlsRevision = readln().toLong()
        // The simulated panel already has both server grants, but this client has no local approval.
        panel.checkNewer(null, calls = 0)
        panel.enable()
        val copy = panel.reviewNew()
        check(copy.id == "default" && copy.revision == revision && copy.alternatives.isEmpty())
        val local = Layout(
            theme = Theme.Sport, light = LightMode.Day, brightness = 50,
            rightDriver = true, miles = true, reducedMotion = true,
            pins = listOf("local.music"), navigator = "local.maps"
        )
        check(panel.client.verifySetting(category, copy).loaded == category)
        val applied = PortableSettings.restoreLayout(category, local, checkNotNull(copy.value))
        check(applied == local.copy(theme = Theme.Clean, light = LightMode.Night, brightness = 85,
            startupAnimation = false))
        panel.recordRestore(category, copy, applied)

        panel.enable(Category.Controls)
        val controls = panel.reviewNew(Category.Controls)
        check(controls.id == "default" && controls.revision == controlsRevision && controls.alternatives.isEmpty())
        val left = applied.copy(miles = false, rightDriver = false)
        check(panel.client.verifySetting(Category.Controls, controls).loaded == Category.Controls)
        val restored = PortableSettings.restoreLayout(Category.Controls, left, checkNotNull(controls.value))
        val order = listOf(Dock.Home, Dock.Voice, Dock.Maps, Dock.Softer, Dock.Louder, Dock.Mute, Dock.Play, Dock.Next)
        check(restored == left.copy(miles = true, rightDriver = true, order = order))
        panel.recordRestore(Category.Controls, controls, restored)
        check(restored.displayedDock() == order.reversed())
        check(restored.displayedDock(rows = 2) == listOf(
            Dock.Softer, Dock.Maps, Dock.Voice, Dock.Home, Dock.Next, Dock.Play, Dock.Mute, Dock.Louder
        ))
        panel.checkNewer(emptySet())
        check(panel.uploads == 0 && panel.pulls == 4)
        // Keep this registration and its two agreements alive while Chromium edits both copies.
        check(panel.client.refresh(panel.device).deviceId == panel.device)
        panel.checkAppearanceRead {
            val state = panel.client.setReceiving(category, true, restored)
            check(state.categories.getValue(category).receiving)
            check(!state.categories.getValue(Category.Controls).receiving)
        }
        panel.client.detach()
        println("ready")
        check(readln() == "inspect")
        val both = setOf(category, Category.Controls)
        val seen = requireNotNull(panel.checkNewer(both))
        val unapproved = SyncTransport { _, _, _ -> throw AssertionError("Unapproved controls read") }
        val units = seen.getValue(Category.Controls)
        check(!panel.client.receiveSetting(panel.device, Category.Controls, restored, unapproved, units) {
            throw AssertionError("Unapproved controls applied")
        })

        // The browser supersedes the announced theme before the first full pull.
        println("seen")
        check(readln() == "apply")
        panel.checkAppearanceRead {
            check(!panel.client.receiveSetting(panel.device, category, restored, panel, seen.getValue(category)) {
                throw AssertionError("Stale appearance applied")
            })
        }
        val latest = requireNotNull(panel.checkNewer(both)).getValue(category)
        check(latest > seen.getValue(category))
        val atWrite = restored.copy(pins = restored.pins + "local.radio")
        var received: Layout? = null
        panel.checkAppearanceRead {
            check(panel.client.receiveSetting(panel.device, category, restored, panel, latest) { apply ->
                check(received == null)
                received = requireNotNull(apply(atWrite))
                true
            })
        }
        check(received == atWrite.copy(light = LightMode.Day, startupAnimation = true))
        check(panel.checkNewer(setOf(Category.Controls)) == mapOf(Category.Controls to units))
        val binding = requireNotNull(panel.binding(panel.device))
        val look = Cache.read(category, panel.read(binding, category))
        val dock = Cache.read(Category.Controls, panel.read(binding, Category.Controls))
        check(look.agreed?.revision == latest && dock.agreed?.revision == controlsRevision)
        check(look.pendingCount == 0 && dock.pendingCount == 0 && panel.uploads == 0)
        println("restored appearance and controls")
    }
}

fun main() = runBlocking {
    val api = TestApi(readln().toInt())
    val owner = readln()
    val first = TestPanel(api)
    val second = TestPanel(api)
    first.enable()
    second.enable()

    // Drop a committed receipt, then reopen the queue with the same registration.
    val initial = checkNotNull(first.client.refresh(first.device).dailyWrites)
    first.loseNextReceipt = true
    check(first.send(Theme.Elegant).pending == 1 && !first.loseNextReceipt)
    val original = second.reviewNew()
    check(second.client.verifySetting(category, original).loaded == category)
    val applied = PortableSettings.restoreLayout(category, Layout(), original.value)
    check(applied.theme == Theme.Elegant && applied.light == LightMode.Day)
    second.recordRestore(category, original, applied)
    val charged = checkNotNull(second.client.refresh(second.device).dailyWrites)
    // The account window can roll over at midnight UTC during either transfer.
    check(charged.used == 1L || charged.resetAtMs > initial.resetAtMs && charged.used == 0L)
    first.restartOnline()
    val recovered = first.client.refresh(first.device)
    check(first.uploads == 2 && recovered.categories.getValue(category).pending == 0)
    val after = checkNotNull(recovered.dailyWrites)
    check(after.used == if (after.resetAtMs == charged.resetAtMs) charged.used else 0L)
    check(original.value!!.getString("theme") == "Elegant" && first.review().revision == original.revision)

    // Only the second panel approves incoming changes. Neither panel has enabled automatic uploads.
    second.checkAppearanceRead {
        val approval = second.client.setReceiving(category, true, applied).categories.getValue(category)
        check(approval.enabled && approval.receiving && !approval.automatic)
    }
    val updated = first.send(Theme.Modern).records.single()
    check(updated.revision > original.revision && updated.alternatives.isEmpty())
    // Detach the interactive session and bind the pull to the revision announced by the service.
    val announced = requireNotNull(second.checkNewer(setOf(category))).getValue(category)
    check(announced == updated.revision)
    val atWrite = applied.copy(miles = true, reducedMotion = true, navigator = "local.maps")
    var received: Layout? = null
    second.checkAppearanceRead {
        check(second.client.receiveSetting(second.device, category, applied, second, expectedRevision = announced) { apply ->
            check(received == null)
            received = requireNotNull(apply(atWrite))
            true
        })
    }
    check(received == atWrite.copy(theme = Theme.Modern))
    val cache = Cache.read(category, second.read(requireNotNull(second.binding(second.device)), category))
    check(cache.agreed?.revision == updated.revision && cache.pendingCount == 0 && second.uploads == 0)
    second.checkNewer(emptySet())
    check(second.client.refresh(second.device).deviceId == second.device)

    // Both panels opt in separately and edit the same revision without connectivity.
    check(first.client.enableAutomatic(category).categories.getValue(category).automatic)
    check(second.client.enableAutomatic(category).categories.getValue(category).automatic)
    first.editOffline(Theme.Modern, Theme.Clean)
    first.editOffline(Theme.Clean, Theme.Sport)
    second.editOffline(requireNotNull(received).theme, Theme.Simple)
    second.restartOnline()
    second.checkNewer(emptySet())
    check(second.client.refresh(second.device).categories.getValue(category).pending == 0)
    val beforeConflict = second.review()
    check(second.uploads == 1 && beforeConflict.value!!.getString("theme") == "Simple")
    val pulls = first.pulls
    first.restartOnline()
    check(first.pulls == pulls)
    first.checkNewer(setOf(category))
    val blocked = first.client.refresh(first.device).categories.getValue(category)
    check(blocked.pending == 1 && blocked.blocked)
    // The second panel is still looking at its initial review.
    val secondPulls = second.pulls
    check(second.client.verifySetting(category, beforeConflict).loaded == null)
    check(second.pulls == secondPulls + 1)
    val conflict = first.review()
    val versions = listOf(conflict.value, conflict.alternatives.single())
    check(versions.map { it!!.getString("theme") }.toSet() == setOf("Sport", "Simple"))
    val resolved = first.client.resolve(category, "default", 1, conflict.revision)
    check(resolved.categories.getValue(category).pending == 0)
    val winner = second.reviewNew()
    check(winner.alternatives.isEmpty())
    check(second.client.verifySetting(category, winner).loaded == category)
    check(winner.value!!.getString("theme") == versions[1]!!.getString("theme"))

    first.editOffline(Theme.valueOf(requireNotNull(winner.value).getString("theme")), Theme.Clean)
    val before = first.uploads
    check(api.call("DELETE", "devices/${first.device}", owner).code == 204)
    first.restartOnline()
    check(first.rejections == 1 && first.uploads == before)
    check(second.review().revision == winner.revision)
}
