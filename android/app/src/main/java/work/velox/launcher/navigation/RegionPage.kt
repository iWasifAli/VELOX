package work.velox.launcher.navigation

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.Page

@Composable
internal fun RegionPage(cockpit: Cockpit) {
    val app = LocalContext.current.applicationContext
    var maps by remember { mutableStateOf<MapStore?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(app) {
        try { maps = MapStore.open(app) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = true }
    }
    val store = maps
    var showTerms by remember { mutableStateOf(false) }
    val notices by produceState("", showTerms) {
        if (showTerms) value = withContext(Dispatchers.IO) {
            try { app.assets.open("navigation/NOTICE.txt").bufferedReader().use { it.readText() } }
            catch (_: java.io.IOException) { "License information unavailable." }
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Offline maps", style = MaterialTheme.typography.headlineSmall)
            Text("Maps are shared on this panel. No sign-in required. Downloads wait for unmetered internet and enough free space.")
            when {
                error -> Text("The map catalog could not be verified. Existing data has been left untouched.")
                store == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                store.offers.isEmpty() -> Text("No verified regions in this build. Choose an installed navigator for now.")
            }
            OutlinedButton(onClick = { cockpit.open(Page.Navigator) }) { Text("Choose external map app") }
        }
        if (store != null) items(store.offers, key = { it.id }) { offer ->
            RegionControls(offer, cockpit, store)
        }
        item {
            TextButton(onClick = { showTerms = !showTerms }) {
                Text(if (showTerms) "Hide map licenses" else "Map software licenses")
            }
            if (showTerms) Text(notices, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegionControls(offer: MapOffer, cockpit: Cockpit, maps: MapStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val work = remember { WorkManager.getInstance(context) }
    val name = maps.unique(offer.id)
    val tasks by remember(name) { work.getWorkInfosForUniqueWorkFlow(name) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val task = tasks.firstOrNull { !it.state.isFinished }
    var installed by remember { mutableStateOf<MapOffer?>(null) }
    var files by remember { mutableStateOf(false) }
    var read by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val pack = offer.region
    LaunchedEffect(tasks, removing) {
        if (!removing) {
            val snapshot = withContext(Dispatchers.IO) {
                maps.installed(offer.id) to maps.storage.hasFiles(offer.id)
            }
            installed = snapshot.first
            files = snapshot.second
            read = true
        }
    }
    HorizontalDivider()
    Text(offer.label, style = MaterialTheme.typography.titleLarge)
    Text("Edition ${pack.edition} · ${Formatter.formatFileSize(context, pack.bytes)} · Map, search and routing")
    Text((if (pack.lanes) "Lane information where mapped" else "No lane information") +
        " · Offline time estimates only")
    Text("${pack.attribution} · ${pack.license}")
    installed?.let { Text("Installed · Edition ${it.region.edition}") }
    if (message.isNotBlank()) Text(message)
    if (!read || removing) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (task != null) {
        Text(if (task.state == WorkInfo.State.RUNNING) "Downloading and verifying…" else "Waiting to download…")
        OutlinedButton(onClick = { cockpit.parked {
            work.cancelUniqueWork(name)
            message = "Stopped. Resume to reuse verified parts."
        } }) { Text("Pause download") }
        return
    }
    if (tasks.any { it.state == WorkInfo.State.FAILED } && installed != offer)
        Text("Could not install. Check space, connectivity and access to the map server.")
    if (confirm) {
        Text("Remove this region and partial downloads for every driver on this panel?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { confirm = false }) { Text("Cancel") }
            Button(onClick = { cockpit.parked {
                if (!cockpit.regionsAllowed()) return@parked
                removing = true
                confirm = false
                scope.launch {
                    try {
                        val removed = withContext(Dispatchers.IO) {
                            maps.storage.remove(offer.id) {
                                withContext(Dispatchers.Main.immediate) { cockpit.regionsAllowed() }
                            }
                        }
                        message = if (removed) "Region removed."
                            else "Region busy or unavailable. End guidance or wait for the download to stop."
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { message = "Could not remove map files." }
                    finally { removing = false }
                }
            } }) { Text("Confirm removal") }
        }
    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (installed != offer) Button(onClick = { cockpit.parked {
            message = ""
            maps.download(work, offer)
        } }) { Text(if (installed == null) "Download or resume" else "Update region") }
        if (files)
            OutlinedButton(onClick = { confirm = true }) { Text("Remove files") }
    }
}
