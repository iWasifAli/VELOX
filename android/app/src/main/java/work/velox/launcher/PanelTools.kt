package work.velox.launcher

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PermissionCard(
    title: String, explanation: String, action: String, enabled: Boolean,
    accept: () -> Unit, cancel: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
        Text(explanation, modifier = Modifier.widthIn(max = 480.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = cancel) { Text("Skip") }
            Button(onClick = accept, enabled = enabled) { Text(action) }
        }
    }
}

@Composable
private fun Choice(title: String, action: () -> Unit) {
    FilledTonalButton(
        onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) { Text(title) }
}

private data class Tool(val title: String, val icon: Symbol, val page: Page, val hint: String? = null)

@Composable
private fun ToolGrid(s: Screen, cockpit: Cockpit, backupHint: String?) {
    val owner = cockpit.owner != null
    val tools = buildList {
        add(Tool("My garage", Symbol.Garage, Page.Garage, s.garage.main?.title ?: "Choose your car"))
        add(Tool("Appearance", Symbol.Theme, Page.Appearance, "${s.layout.theme} · ${s.layout.light}"))
        add(Tool("Drivers", Symbol.Driver, Page.Profiles, cockpit.driver?.name ?: "Guest"))
        if (owner) {
            add(Tool("Music library", Symbol.Music, Page.Library))
            add(Tool("Sound presets", Symbol.Sound, Page.Sound))
            add(Tool("Voice providers", Symbol.Voice, Page.Assistant))
            add(Tool("Phone and Bluetooth", Symbol.Phone, Page.Phone))
        }
        add(Tool("Drive scenes and pins", Symbol.Controls, Page.Scenes))
        add(Tool("Installed apps and factory launchers", Symbol.Apps, Page.Apps))
        add(Tool("Reorder controls", Symbol.Controls, Page.Layout))
        add(Tool("Plan an offline route", Symbol.Maps, Page.Route))
        add(Tool("Offline maps", Symbol.Maps, Page.Regions))
        add(Tool("Trips and parking", Symbol.Gps, Page.Trips))
        add(Tool("Map app", Symbol.Maps, Page.Navigator, s.preferredMaps?.title ?:
            if (s.layout.navigator == null) "Android default" else "Unavailable"))
        if (owner) {
            add(Tool("Link driver account", Symbol.Driver, Page.Account))
            add(Tool("Cloud backup", Symbol.Theme, Page.Backups, backupHint))
            add(Tool("Passenger requests", Symbol.Music, Page.Passengers))
            add(Tool("Welcome and setup", Symbol.Driver, Page.Welcome))
        }
        add(Tool("Panel check", Symbol.Controls, Page.PanelCheck))
        add(Tool("App updates", Symbol.Apps, Page.Updates))
    }
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val count = (maxWidth.value / (258f * scale)).toInt().coerceIn(1, 4)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tools.chunked(count).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { tool ->
                        Row(Modifier.weight(1f).fillMaxHeight().panelGlass(14.dp)
                            .clickable(role = Role.Button) { cockpit.open(tool.page) }
                            .heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LineIcon(tool.icon.path, 24.dp, c.secondary)
                            Column(Modifier.weight(1f)) {
                                Text(tool.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                if (tool.hint != null) Text(tool.hint, color = c.onSurfaceVariant,
                                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            LineIcon(Symbol.Forward.path, 16.dp, c.onSurfaceVariant)
                        }
                    }
                    repeat(count - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticControls(cockpit: Cockpit, pickExport: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Local diagnostics", style = MaterialTheme.typography.titleMedium)
        Text("Crash and performance counts stay on this panel for 14 days and are never sent automatically. " +
            "No credentials, routes, contacts, conversations or media titles are stored.")
        if (cockpit.diagnosticBusy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val report = cockpit.diagnosticReport
        val destination = cockpit.diagnosticDestination
        when {
            destination != null && report != null -> {
                Text("Last 14 days · Crashes: ${report.crashes} · Performance failures: ${report.performanceFailures}")
                Text("Confirm saving only these two redacted counts to the selected file.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !cockpit.diagnosticBusy, onClick = { cockpit.confirmDiagnosticExport(report) }) {
                        Text("Confirm and save report")
                    }
                    TextButton(enabled = !cockpit.diagnosticBusy, onClick = {
                        cockpit.cancelDiagnostics(clearDestination = true, message = "Diagnostic export cancelled.")
                    }) { Text("Cancel export") }
                }
            }
            destination != null -> {
                Text("Export file chosen. Review current counts before saving.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !cockpit.diagnosticBusy, onClick = cockpit::reviewDiagnostics) {
                        Text("Review before saving")
                    }
                    TextButton(enabled = !cockpit.diagnosticBusy, onClick = {
                        cockpit.cancelDiagnostics(clearDestination = true, message = "Diagnostic export cancelled.")
                    }) { Text("Cancel export") }
                }
            }
            report != null -> {
                Text("Last 14 days · Crashes: ${report.crashes} · Performance failures: ${report.performanceFailures}")
                Text("Manual export saves only these two counts as JSON.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !cockpit.diagnosticBusy, onClick = pickExport) {
                        Text("Choose export file")
                    }
                    TextButton(enabled = !cockpit.diagnosticBusy, onClick = {
                        cockpit.cancelDiagnostics(clearDestination = false)
                    }) { Text("Cancel review") }
                }
            }
            else -> {
                OutlinedButton(enabled = !cockpit.diagnosticBusy, onClick = cockpit::reviewDiagnostics) {
                    Text("Review local diagnostics")
                }
            }
        }
        cockpit.diagnosticMessage?.let { Text(it) }
    }
}

@Composable
fun PanelTools(
    s: Screen, cockpit: Cockpit, requestVoice: () -> Unit, pickSpeech: () -> Unit,
    pickDiagnosticExport: () -> Unit = {}, backupHint: String? = null
) {
    if (s.page == Page.Appearance) return AppearanceEditor(s, cockpit)
    val layout = s.layout
    if (s.page == Page.Apps) return ApplicationGrid(s, cockpit)
    var resetting by remember(s.page) { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                s.page.name, color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold, fontSize = 24.sp
            )
        }
        when (s.page) {
            Page.Settings -> {
                item {
                    val version = if (BuildConfig.PARKED_PREVIEW) "Parked test only  ·  ${BuildConfig.VERSION_NAME}  ·  " else ""
                    Text("${version}Android ${Build.VERSION.RELEASE}  ·  ${Build.MODEL}",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("GPS speed is supplemental. Always follow the vehicle instruments.", fontSize = 14.sp)
                }
                if (s.offerSetup && cockpit.owner != null) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { cockpit.open(Page.Welcome) }) { Text("Set up this panel") }
                        TextButton(onClick = cockpit::dismissSetup) { Text("Dismiss") }
                    }
                }
                item { ToolGrid(s, cockpit, backupHint) }
                if (!BuildConfig.PARKED_PREVIEW) item { HomeChoice(cockpit) }
                item { Text("Panel preferences", style = MaterialTheme.typography.titleLarge) }
                item {
                    Choice(if (layout.rightDriver) "Driver on right" else "Driver on left") {
                        cockpit.save { it.copy(rightDriver = !it.rightDriver) }
                    }
                }
                item {
                    Choice(if (layout.miles) "Speed in mph" else "Speed in km/h") {
                        cockpit.save { it.copy(miles = !it.miles) }
                    }
                }
                if (cockpit.owner != null && Build.VERSION.SDK_INT >= 29) item {
                    val choice = cockpit.greeting
                    if (choice == null) Text(cockpit.greetingMessage ?: "Loading greeting…")
                    else work.velox.launcher.greeting.GreetingControls(
                        choice, cockpit.greetingPlayer.active, cockpit.greetingMessage,
                        cockpit::saveGreeting, { cockpit.playGreeting(it) }, cockpit.greetingPlayer::stop
                    )
                }
                if (cockpit.owner != null) item {
                    work.velox.launcher.voice.SpeechSettings(cockpit, pickSpeech)
                }
                item { Choice("Allow microphone for local commands") {
                    if (cockpit.speechSettingsAllowed()) requestVoice()
                    else cockpit.notify("Select and unlock a driver to grant microphone access")
                } }
                if (cockpit.owner != null) item {
                    val problem = remember(cockpit, cockpit.offline.installed) { cockpit.wheelProblem() }
                    Text("Steering-wheel voice button", style = MaterialTheme.typography.titleMedium)
                    Text("Optional for this driver. A short press starts the same microphone as Voice. " +
                        "Press again to cancel. Android or the factory system may keep this button.")
                    if (problem != null) Text(problem)
                    if (s.wheelSaveFailed) Text("Off for now. Retry saving before restarting the panel.")
                    val enabled = s.wheelVoice == true
                    Button(enabled = s.wheelVoice != null && (enabled || problem == null || s.wheelSaveFailed),
                        onClick = { cockpit.changeWheelVoice(!enabled && !s.wheelSaveFailed) }) {
                        Text(when {
                            s.wheelSaveFailed -> "Save button as off"
                            s.wheelVoice == null -> "Checking button settings…"
                            enabled -> "Disable wheel voice button"
                            else -> "Enable wheel voice button"
                        })
                    }
                }
                if (cockpit.owner != null && s.unlocked) item {
                    DiagnosticControls(cockpit, pickDiagnosticExport)
                }
            }
            Page.Navigator -> {
                item {
                    Text("Choose an external map app", style = MaterialTheme.typography.titleLarge)
                    Text("Maps and the “open maps” voice command open that app without sending a destination. " +
                        "During offline guidance, end the active route before starting external directions.")
                    if (layout.navigator != null && s.preferredMaps == null)
                        Text("The previous selection is unavailable. Choose a replacement or Android default.")
                }
                item {
                    Choice(if (layout.navigator == null) "✓  Android default" else "Android default") {
                        cockpit.save { it.copy(navigator = null) }
                    }
                }
                val maps = s.applications.filter { it.navigator && !it.home }
                if (maps.isEmpty()) item { Text("No compatible navigation apps were detected.") }
                items(maps, key = { it.component }) { app ->
                    Choice((if (app == s.preferredMaps) "✓  " else "") + app.title +
                        "  ·  " + app.component.substringBefore('/')) {
                        cockpit.save { it.copy(navigator = app.component) }
                    }
                }
            }
            Page.Layout -> {
                item { Text("Arrange from the driver's edge toward the passenger.") }
                itemsIndexed(layout.order) { index, dock ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dock.label, Modifier.weight(1f))
                        TextButton(
                            enabled = index > 0, onClick = { cockpit.save { it.move(dock, -1) } }
                        ) { Text("Earlier") }
                        TextButton(
                            enabled = index < layout.order.lastIndex,
                            onClick = { cockpit.save { it.move(dock, 1) } }
                        ) { Text("Later") }
                    }
                }
                item { Choice("Restore order") { cockpit.save { it.copy(order = Dock.entries) } } }
                if (layout.pins.isNotEmpty()) item {
                    if (resetting) {
                        Text("Restore the default driving controls and remove app favorites for this driver? Other settings stay the same.")
                        Button(onClick = {
                            resetting = false
                            cockpit.save { it.restoreDock() }
                        }) { Text("Confirm reset") }
                        TextButton(onClick = { resetting = false }) { Text("Cancel") }
                    } else OutlinedButton(onClick = { resetting = true }) { Text("Restore dock defaults") }
                }
            }
            else -> Unit
        }
    }
}

@Composable
internal fun HomeChoice(cockpit: Cockpit) {
    // The system role activity verifies the calling package via a result launch.
    val request = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {}
    Choice("Use VELOX as Home") { cockpit.homeSettings { request.launch(it) } }
    Text("Approve in Android to open VELOX with Home. Exit returns to the factory screen. Change the default in Apps → Change Android Home.")
}

@Composable
private fun ApplicationGrid(s: Screen, cockpit: Cockpit) {
    val layout = s.layout
    var replacing by remember(s.page) { mutableStateOf<String?>(null) }
    val missing = replacing?.takeIf { pin -> pin in layout.pins && s.applications.none { it.component == pin } }
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(262.dp * scale), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Apps", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        if (s.applications.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("No launchable apps found") }
        gridItems(layout.pins, key = { "pin:$it" }, span = { GridItemSpan(maxLineSpan) }) { pin ->
            val app = s.applications.find { it.component == pin }
            val selected = s.reviewedFavorite == pin
            Row(Modifier.fillMaxWidth().panelGlass(12.dp, selected).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (selected) Text("Selected favorite", Modifier.weight(.5f), color = MaterialTheme.colorScheme.primary)
                if (app != null) Button(
                    modifier = Modifier.weight(1f), enabled = missing == null,
                    onClick = { cockpit.select(app) }
                ) { Text("Open " + app.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                else OutlinedButton(
                    modifier = Modifier.weight(1f), onClick = { replacing = pin }
                ) { Text("Unavailable · Replace shortcut") }
                TextButton(onClick = {
                    replacing = null
                    cockpit.save { it.pin(pin, false) }
                }) { Text("Unpin") }
            }
        }
        if (missing != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Choose a replacement for favorite ${layout.pins.indexOf(missing) + 1}. Other favorites stay in place.")
                TextButton(onClick = { replacing = null }) { Text("Cancel replacement") }
            }
        } else if (!BuildConfig.PARKED_PREVIEW) item(span = { GridItemSpan(maxLineSpan) }) { Choice("Change Android Home") { cockpit.homeSettings() } }
        val choices = if (missing == null) s.applications else s.applications.filter { it.component !in layout.pins }
        gridItems(choices, key = { it.component }) { link ->
            Row(Modifier.fillMaxWidth().panelGlass(14.dp).padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 72.dp).clickable(role = Role.Button) {
                    if (missing != null) {
                        replacing = null
                        cockpit.save { it.replacePin(missing, link.component) }
                    } else cockpit.select(link)
                }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(link.component, 32.dp)
                    val title = when {
                        missing != null -> "Use " + link.title
                        link.home -> "Home  ·  " + link.title
                        else -> link.title
                    }
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (missing == null && link.component !in layout.pins) {
                    TextButton(
                        enabled = layout.pins.size < Layout.MAX_PINS,
                        onClick = { cockpit.save { it.pin(link.component, true) } }
                    ) { Text("Pin") }
                }
            }
        }
    }
}
