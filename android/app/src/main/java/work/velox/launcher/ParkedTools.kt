package work.velox.launcher

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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

@Composable
fun ParkedTools(s: Screen, cockpit: Cockpit, requestVoice: () -> Unit, pickSpeech: () -> Unit) {
    if (s.page == Page.Appearance) return AppearanceEditor(s, cockpit)
    val layout = s.layout
    var replacing by remember(s.page) { mutableStateOf<String?>(null) }
    val missing = replacing?.takeIf { pin -> pin in layout.pins && s.applications.none { it.component == pin } }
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
                    if (BuildConfig.PARKED_PREVIEW) Text("Parked test only  ·  VELOX ${BuildConfig.VERSION_NAME}")
                    Text("Local panel  ·  Android ${Build.VERSION.RELEASE}  ·  ${Build.MODEL}")
                    Text("GPS speed is supplemental. Always follow the vehicle instruments.")
                }
                item {
                    Choice("Drivers  ·  " + (cockpit.driver?.name ?: "Guest")) { cockpit.open(Page.Profiles) }
                }
                if (cockpit.owner != null) item {
                    Choice("Welcome and setup") { cockpit.open(Page.Welcome) }
                }
                if (cockpit.owner != null) item { Choice("Link driver account") { cockpit.open(Page.Account) } }
                if (cockpit.owner != null) item { Choice("Cloud backup") { cockpit.open(Page.Backups) } }
                if (cockpit.owner != null) item { Choice("Passenger requests") { cockpit.open(Page.Passengers) } }
                if (cockpit.owner != null) item { Choice("Music library") { cockpit.open(Page.Library) } }
                if (cockpit.owner != null) item { Choice("Voice providers") { cockpit.open(Page.Assistant) } }
                item { Choice("Plan an offline route") { cockpit.open(Page.Route) } }
                item { Choice("Offline maps") { cockpit.open(Page.Regions) } }
                item { Choice("Trips and parking") { cockpit.open(Page.Trips) } }
                if (cockpit.owner != null) item { Choice("Sound presets") { cockpit.open(Page.Sound) } }
                item { Choice("Drive scenes and pins") { cockpit.open(Page.Scenes) } }
                item { Choice("Panel check") { cockpit.open(Page.PanelCheck) } }
                item { Choice("My garage") { cockpit.open(Page.Garage) } }
                item { Choice("Map app  ·  " + (s.preferredMaps?.title ?:
                    if (layout.navigator == null) "Android default" else "Unavailable")) { cockpit.open(Page.Navigator) } }
                if (!BuildConfig.PARKED_PREVIEW) item { Choice("Android Home selection") { cockpit.homeSettings() } }
                item { Choice("Installed apps and factory launchers") { cockpit.open(Page.Apps) } }
                item { Choice("Appearance  ·  ${layout.theme.name}") { cockpit.open(Page.Appearance) } }
                item { Choice("Reorder controls") { cockpit.open(Page.Layout) } }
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
                if (cockpit.owner != null) item {
                    Choice("Phone and Bluetooth") { cockpit.open(Page.Phone) }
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
                if (!BuildConfig.PARKED_PREVIEW) item { Choice("App updates") { cockpit.open(Page.Updates) } }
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
            Page.Apps -> {
                if (s.applications.isEmpty()) item { Text("No launchable apps found") }
                items(layout.pins, key = { "pin:$it" }) { pin ->
                    val app = s.applications.find { it.component == pin }
                    val selected = s.reviewedFavorite == pin
                    if (selected) Text("Selected favorite", color = MaterialTheme.colorScheme.primary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                if (missing != null) item {
                    Text("Choose a replacement for favorite ${layout.pins.indexOf(missing) + 1}. Other favorites stay in place.")
                    TextButton(onClick = { replacing = null }) { Text("Cancel replacement") }
                } else if (!BuildConfig.PARKED_PREVIEW) item { Choice("Change Android Home") { cockpit.homeSettings() } }
                items(s.applications, key = { it.component }) { link ->
                    if (missing != null) {
                        if (link.component !in layout.pins) Choice("Use " + link.title) {
                            replacing = null
                            cockpit.save { it.replacePin(missing, link.component) }
                        }
                        return@items
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { cockpit.select(link) },
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                        ) {
                            val title = if (link.home) "Home  ·  ${link.title}" else link.title
                            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (link.component !in layout.pins) {
                            OutlinedButton(
                                enabled = layout.pins.size < Layout.MAX_PINS,
                                onClick = { cockpit.save { it.pin(link.component, true) } }
                            ) { Text("Pin") }
                        }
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
