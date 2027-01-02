package work.velox.launcher.sync

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import work.velox.launcher.Cockpit
import work.velox.launcher.Layout
import work.velox.launcher.Page
import work.velox.launcher.link.LinkFailure

private val Category.usesJournal get() = this == Category.Summaries || this == Category.Places || this == Category.Tracks

private fun Category.disclosure() = when (this) {
    Category.Appearance -> "Theme, light mode, brightness and startup animation. Reduced motion and spoken greetings stay here."
    Category.Controls -> "Button order, driver side and distance units. App shortcuts stay here."
    Category.Scenes -> "Custom scene names, colors, brightness, trip start and suggested hour. Check names for private details. App and sound links stay here."
    Category.Summaries -> "Trip date, duration, distance, completeness and favorites. No parking location or route coordinates."
    Category.Places -> "Place names, exact coordinates and save times. These can identify your home and work."
    Category.Tracks -> "Precise coordinates and times for every recorded segment, including endpoints. This does not turn on recording."
}

private fun Category.preview(value: JSONObject?): String {
    if (value == null) return if (this == Category.Appearance || this == Category.Controls)
        "Deleted · restore defaults" else "Deleted · remove the matching item"
    return when (this) {
        Category.Appearance -> listOf(value.getString("theme"), value.getString("light"),
            value.opt("brightness")?.let { "$it%" } ?: "Panel brightness",
            if (value.has("skipStartupAnimation")) "Startup off" else "Startup on").joinToString(" · ")
        Category.Controls -> {
            val order = value.getJSONArray("order")
            (if (value.getBoolean("rightDriver")) "Right" else "Left") +
                (if (value.getBoolean("miles")) " · mph · " else " · km/h · ") +
                List(order.length()) { order.getString(it) }.joinToString(" / ")
        }
        Category.Scenes -> listOfNotNull(value.getString("name"), value.opt("theme"), value.opt("light"),
            value.opt("brightness")?.let { "$it%" }, value.opt("suggestHour")?.let { "Suggest at $it:00" },
            "Start trip".takeIf { value.getBoolean("startTrip") }).joinToString(" · ")
        Category.Summaries -> listOfNotNull(
            DateFormat.getDateTimeInstance().format(Date(value.getLong("startedAt"))),
            "${value.getDouble("meters").toLong()} m", "${value.getLong("elapsed") / 1000} s",
            "Partial".takeIf { value.getBoolean("partial") }, "Favorite".takeIf { value.getBoolean("favorite") }
        ).joinToString(" · ")
        Category.Places -> value.getString("name") + " · " + value.location()
        Category.Tracks -> {
            val points = value.getJSONArray("points")
            (0 until points.length()).joinToString("\n", prefix = "${points.length()} GPS samples\n") {
                points.getJSONObject(it).location()
            }
        }
    }
}

private fun JSONObject.location() = "${getDouble("lat")}, ${getDouble("lon")} · " +
    DateFormat.getDateTimeInstance().format(Date(getLong("at")))

private suspend fun Cockpit.project(category: Category): List<Portable> {
    require(backupsAllowed())
    return when (category) {
        Category.Appearance -> listOf(PortableSettings.appearance(screen.value.layout))
        Category.Controls -> listOf(PortableSettings.controls(screen.value.layout))
        Category.Scenes -> PortableSettings.scenes(requireNotNull(scenes.state.value.book))
        Category.Summaries, Category.Places, Category.Tracks -> {
            val trip = trips.screen.value
            val journal = requireNotNull(trip.journal)
            require(!journal.guest && !trip.pending && trip.error == null)
            withContext(Dispatchers.Default) { journal.portable(category) }.also {
                require(backupsAllowed() && trips.screen.value.journal === journal)
            }
        }
    }
}

private class Decision(val text: String, val action: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupPage(cockpit: Cockpit) {
    val activity = LocalActivity.current ?: return
    val link = cockpit.backupLink
    val client = cockpit.backups
    if (link == null || client == null) {
        Text("Backup service unavailable on this build. Your changes stay on this panel.")
        return
    }
    if (!cockpit.backupsAllowed()) return
    // Starting this session detaches the previous client. Let existing local
    // writes finish first so a quick trip here cannot cancel the latest edit.
    if (cockpit.pendingLayoutSaves > 0) {
        Text("Saving your settings…")
        return
    }
    val scope = rememberCoroutineScope()
    var operation by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(BackupState()) }
    var reviewedLayout by remember(status) { mutableStateOf<Layout?>(cockpit.screen.value.layout) }
    var category by remember { mutableStateOf<Category?>(null) }
    var draft by remember { mutableStateOf<List<Portable>>(emptyList()) }
    var decision by remember { mutableStateOf<Decision?>(null) }
    var note by remember { mutableStateOf("") }
    val busy = operation != null
    val trip by cockpit.trips.screen.collectAsStateWithLifecycle()
    val scenes by cockpit.scenes.state.collectAsStateWithLifecycle()

    fun runTask(stop: Boolean = false, action: suspend () -> Unit) {
        if (!cockpit.backupsAllowed() || operation != null && !stop) return
        val id = ++generation
        note = ""
        draft = emptyList()
        decision = null
        if (stop) operation?.cancel()
        // Set the job before starting it, even for an immediately completed local action.
        val job = scope.launch(Dispatchers.Main.immediate, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkFailure) {
                note = "Check the Android screen lock and this driver's account link."
            } catch (_: IllegalArgumentException) {
                note = "Cannot apply this selection. Check for duplicate names, invalid values or unfinished trips."
            } catch (_: Exception) {
                note = "Backup unavailable. Check private storage and try again."
            } finally {
                if (id == generation) operation = null
            }
        }
        operation = job
        job.start()
    }

    fun transfer(stop: Boolean = false, action: suspend () -> BackupState) {
        runTask(stop) {
            val id = generation
            val next = action()
            if (id == generation && cockpit.backupsAllowed()) status = next
        }
    }

    fun refresh() = transfer { client.refreshLinked { link.saved()?.deviceId } }

    DisposableEffect(activity, client) {
        client.detach()
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        val alreadySecure = activity.window.attributes.flags and secure != 0
        activity.window.addFlags(secure)
        onDispose {
            client.detach()
            if (!alreadySecure) activity.window.clearFlags(secure)
        }
    }
    LaunchedEffect(client) { refresh() }
    LaunchedEffect(category) {
        if (category?.usesJournal == true && cockpit.backupsAllowed()) cockpit.trips.open()
    }
    val selected = category
    val question = decision
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(selected?.label ?: "Cloud backup", style = MaterialTheme.typography.headlineSmall)
            Text("Approved uploads and automatic settings can sync while this driver is unlocked and online. " +
                "Permission changes, deletions and conflicts need your review.")
            if (status.accountId != null) {
                Text("Last storage check · ${status.usedBytes} of ${status.limitBytes} bytes used · ${status.freeBytes} free" +
                    if (status.paused) " · Uploads paused" else "")
                status.dailyWrites?.let {
                    Text("Daily changes at last check · ${it.used} of ${it.limit} used · Resets ${it.resetTime}")
                }
                if (status.freeBytes == 0L && status.usedBytes > 0L) {
                    Text("Review cloud copies and delete unneeded items to free space. Local originals stay on this panel.")
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            else (note.ifBlank { status.message }).takeIf { it.isNotBlank() }?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (question != null) {
            item {
                Text(question.text)
                OutlinedButton(onClick = { decision = null }) { Text("Cancel") }
                Button(enabled = !busy, onClick = {
                    if (cockpit.backupsAllowed() && decision === question) {
                        decision = null
                        question.action()
                    }
                }) { Text("Confirm") }
            }
            return@LazyColumn
        }
        if (status.localOnly) {
            item {
                Text("Saved on this panel. You can stop a category now. Reconnect and refresh to finish any permission changes.")
                OutlinedButton(enabled = !busy, onClick = ::refresh) { Text("Refresh status") }
            }
            items(Category.entries) { kind ->
                val data = status.categories.getValue(kind)
                if (data.pendingConsent?.enabled == false) {
                    Text("${kind.label} · Off on this panel · Permission pending")
                } else if (data.enabled || data.pendingConsent != null) {
                    val mode = if (data.automatic) "Automatic · " else ""
                    Text("${kind.label} · " + if (data.enabled) "$mode${data.pending} pending" else "Permission pending")
                    if (data.receiving) OutlinedButton(enabled = !busy, onClick = {
                        transfer { client.setReceiving(kind, false, cockpit.screen.value.layout) }
                    }) { Text("Stop automatic ${kind.label.lowercase()} updates") }
                    OutlinedButton(enabled = !busy, onClick = {
                        transfer(stop = true) { client.consent(kind, false) }
                    }) { Text("Turn off ${kind.label.lowercase()} and discard pending changes") }
                }
            }
            return@LazyColumn
        }
        if (selected == null || status.deviceId == null) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = ::refresh) { Text("Refresh status") }
                    if (status.deviceId == null) Button(enabled = !busy, onClick = { cockpit.open(Page.Account) }) {
                        Text("Driver account")
                    }
                }
            }
            if (status.deviceId != null) items(Category.entries) { kind ->
                val data = status.categories.getValue(kind)
                val label = when {
                    data.pendingConsent != null -> "Permission pending"
                    data.conflicting -> "Review versions"
                    data.blocked -> "Blocked"
                    data.pending > 0 -> "${data.pending} pending"
                    data.interrupted -> "Review update"
                    data.receiving -> if (data.automatic) "Send and receive" else "Receive"
                    data.automatic -> "Automatic"
                    data.enabled -> "On"
                    else -> "Off"
                }
                OutlinedButton(enabled = !busy, onClick = { category = kind; note = "" },
                    modifier = Modifier.fillMaxWidth()) { Text("${kind.label} · $label") }
            }
            return@LazyColumn
        }
        val data = status.categories.getValue(selected)
        val baseline = reviewedLayout
        val review = status.loaded == selected && draft.isEmpty()
        val localReady = when (selected) {
            Category.Scenes -> scenes.book != null && !scenes.pending
            Category.Summaries, Category.Places, Category.Tracks -> trip.journal?.guest == false &&
                !trip.pending && trip.error == null && trip.active == null && trip.journal?.interrupted == null
            else -> true
        }
        item {
            Text(selected.disclosure())
            if (selected == Category.Scenes && scenes.book?.custom.orEmpty().any {
                    !portableName(it.name, 36, scene = true)
                }) Text("Rename older scenes with unsupported names in Drive scenes before backup.")
            if (!localReady) Text("Finish interrupted or active trips and check local storage before transferring.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = {
                    category = null
                    draft = emptyList()
                    refresh()
                }) { Text("All categories") }
                if (data.enabled || data.pendingConsent?.enabled == true) {
                    OutlinedButton(onClick = { transfer(stop = true) { client.consent(selected, false) } }) {
                        Text("Turn off and discard pending changes")
                    }
                } else if (data.pendingConsent == null) {
                    Button(enabled = !busy, onClick = { transfer { client.consent(selected, true) } }) {
                        Text("Allow ${selected.label.lowercase()} backup")
                    }
                }
                if (!data.enabled) TextButton(enabled = !busy, onClick = {
                    decision = Decision("Erase all ${selected.label.lowercase()} cloud copies and conflicts for this account? This disables this category on every panel. Local originals stay on each panel.") {
                        transfer { client.consent(selected, false, erase = true) }
                    }
                }) { Text("Erase cloud copies") }
            }
            if (busy) return@item
            data.pendingConsent?.let { change ->
                val label = when {
                    change.erase -> "Retry permanent cloud erasure"
                    change.enabled -> "Retry enabling backup"
                    else -> "Retry stopping backup"
                }
                Button(onClick = { decision = Decision("$label for ${selected.label.lowercase()}?") {
                    transfer { client.retry(selected) }
                } }) { Text(label) }
            }
            if (!data.enabled || data.pendingConsent != null) return@item
            if (selected.supportsAutomatic) {
                if (data.interrupted && !review && note.isBlank())
                    Text("Update interrupted. Review cloud copies and restore your choice, or back up this panel’s settings.")
                if (data.automatic) {
                    Text("Automatic backup is on. Turn off this category to stop and clear its queue.")
                } else {
                    OutlinedButton(enabled = data.pending == 0 && !data.conflicting, onClick = {
                        decision = Decision("Automatically back up future manual changes to ${selected.label.lowercase()}? " +
                            selected.disclosure() + " Changes saved offline will upload when this driver is unlocked " +
                            "and connected. Your current settings will not upload now.") {
                            transfer { client.enableAutomatic(selected) }
                        }
                    }) { Text("Back up future changes automatically") }
                }
                if (data.receiving) {
                    if (!data.interrupted) Text("New cloud settings can apply while this driver has Settings open.")
                    OutlinedButton(enabled = !busy, onClick = {
                        transfer { client.setReceiving(selected, false, cockpit.screen.value.layout) }
                    }) { Text("Stop automatic updates") }
                } else {
                    OutlinedButton(enabled = !busy && !status.paused && !data.interrupted && data.pending == 0 && !data.conflicting, onClick = {
                        decision = Decision("Receive future changes to ${selected.label.lowercase()} on this panel? " +
                            selected.disclosure() + " First upload or restore a matching copy. When you open Settings, " +
                            "new cloud changes can apply automatically. Conflicts and deletions still need review.") {
                            transfer { client.setReceiving(selected, true, cockpit.screen.value.layout) }
                        }
                    }) { Text("Receive future changes automatically") }
                }
            }
            if (data.pending > 0) {
                Text("${data.pending} changes waiting. Retry sends the saved changes shown below.")
                Button(onClick = { transfer { client.retry(selected) } }) { Text("Retry pending changes") }
            }
            if (data.blocked && data.retryAt != status.dailyWrites?.resetAtMs) {
                Text("Blocked · check space and review cloud copies before retrying.")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = localReady && !status.paused && data.pending == 0 && !data.conflicting, onClick = {
                    runTask {
                        draft = cockpit.project(selected)
                        note = if (draft.isEmpty()) "No portable records to share." else "Review ${draft.size} items before uploading."
                    }
                }) { Text("Preview local backup") }
                OutlinedButton(onClick = { transfer { client.pull(selected) } }) { Text("Review cloud copies") }
            }
        }
        if (busy || !data.enabled || data.pendingConsent != null) return@LazyColumn
        items(data.localPending) { Text("Pending · " + selected.preview(it.value)) }
        if (draft.isNotEmpty()) {
            items(draft) { Text(selected.preview(it.value)) }
            item {
                Button(onClick = {
                    val snapshot = draft
                    transfer { client.upload(selected, snapshot) }
                }) { Text("Upload these ${draft.size} items") }
            }
        } else if (review && baseline != null) {
            items(data.records) { row ->
                Text("Revision ${row.revision} · " + selected.preview(row.value))
                if (row.alternatives.isNotEmpty()) {
                    Text("Conflicting edits. Choose one cloud version.")
                    (listOf(row.value) + row.alternatives).forEachIndexed { index, value ->
                        val summary = selected.preview(value)
                        OutlinedButton(onClick = {
                            val unsent = data.localPending.filter { it.id == row.id && !row.includes(it.value) }
                            val prompt = if (unsent.isEmpty()) "Keep this version and discard its cloud alternatives? $summary"
                            else "Keep this cloud version? $summary\n\nThis discards the other cloud versions " +
                                "and removes these pending changes from the backup queue. " +
                                "Your data on this panel stays unchanged.\n\n" +
                                unsent.joinToString("\n") { selected.preview(it.value) }
                            decision = Decision(prompt) {
                                transfer { client.resolve(selected, row.id, index, row.revision, discardPending = unsent) }
                            }
                        }) { Text(if (index == 0) "Keep current · $summary" else "Use alternative · $summary") }
                    }
                }
                if (row.value != null && row.alternatives.isEmpty() && data.pending == 0) {
                    TextButton(onClick = {
                        decision = Decision("Delete this cloud item? A later restore can remove the matching local item. " +
                            selected.preview(row.value)) {
                            transfer { client.upload(selected, listOf(Portable(row.id, null))) }
                        }
                    }) { Text("Delete cloud item") }
                }
            }
            item {
                if (data.records.isEmpty()) Text("No items in this cloud category.")
                else if (!data.conflicting && data.pending == 0) {
                    Button(enabled = localReady, onClick = {
                        decision = Decision("Apply ${data.records.size} reviewed cloud items? Matching local values will be replaced. Deleted items will be removed or reset.") {
                            runTask {
                                val id = generation
                                if (selected.supportsAutomatic) {
                                    reviewedLayout = null
                                    val fresh = client.verifySetting(selected, data.records.single())
                                    if (id != generation || !cockpit.backupsAllowed()) return@runTask
                                    if (fresh.loaded != selected) {
                                        status = fresh
                                        return@runTask
                                    }
                                }
                                val message = cockpit.restoreBackup(selected, data.records, baseline)
                                if (selected.supportsAutomatic) {
                                    val saved = client.afterRestore(message)
                                    if (id == generation && cockpit.backupsAllowed()) status = saved
                                } else note = message
                            }
                        }
                    }) { Text("Restore on this panel") }
                }
            }
        }
    }
}
