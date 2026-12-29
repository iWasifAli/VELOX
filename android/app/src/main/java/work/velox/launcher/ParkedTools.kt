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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParkedTools(s: Screen, cockpit: Cockpit, requestVoice: () -> Unit) {
    val layout = s.layout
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
                    Text("Local panel  ·  Android ${Build.VERSION.RELEASE}  ·  ${Build.MODEL}")
                    Text("GPS speed is supplemental. Always follow the vehicle instruments.")
                }
                item {
                    Choice("Drivers  ·  " + (cockpit.driver?.name ?: "Guest")) { cockpit.open(Page.Profiles) }
                }
                if (cockpit.owner != null) item { Choice("Link driver account") { cockpit.open(Page.Account) } }
                if (cockpit.owner != null) item { Choice("Cloud backup") { cockpit.open(Page.Backups) } }
                if (cockpit.owner != null) item { Choice("Passenger requests") { cockpit.open(Page.Passengers) } }
                if (cockpit.owner != null) item { Choice("Music library") { cockpit.open(Page.Library) } }
                if (cockpit.owner != null) item { Choice("OpenAI voice settings") { cockpit.open(Page.Assistant) } }
                item { Choice("Plan an offline route") { cockpit.open(Page.Route) } }
                item { Choice("Offline maps") { cockpit.open(Page.Regions) } }
                item { Choice("Trips and parking") { cockpit.open(Page.Trips) } }
                if (cockpit.owner != null) item { Choice("Sound presets") { cockpit.open(Page.Sound) } }
                item { Choice("Drive scenes and pins") { cockpit.open(Page.Scenes) } }
                item { Choice("Panel check") { cockpit.open(Page.PanelCheck) } }
                item { Choice("My garage") { cockpit.open(Page.Garage) } }
                item { Choice("Map app  ·  " + (s.preferredMaps?.title ?:
                    if (layout.navigator == null) "Android default" else "Unavailable")) { cockpit.open(Page.Navigator) } }
                item { Choice("Android Home selection") { cockpit.homeSettings() } }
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
                item {
                    Text("Voice uses on-device English speech when available on Android 12 or later. Tap Voice to start or stop.")
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    item { Choice("Allow microphone for local commands", requestVoice) }
                }
                item { Choice("App updates") { cockpit.open(Page.Updates) } }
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
                item { Choice("Change Android Home") { cockpit.homeSettings() } }
                if (s.applications.isEmpty()) item { Text("No launchable apps found") }
                items(layout.pins, key = { "pin:$it" }) { pin ->
                    val app = s.applications.find { it.component == pin }
                    val name = app?.title ?: "Unavailable shortcut"
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            enabled = app != null, modifier = Modifier.weight(1f),
                            onClick = { if (app != null) cockpit.select(app) }
                        ) { Text(name) }
                        TextButton(onClick = { cockpit.save { it.pin(pin, false) } }) { Text("Unpin") }
                    }
                }
                items(s.applications, key = { it.component }) { link ->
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
            Page.Appearance -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LightMode.entries.forEach { mode ->
                            FilterChip(
                                selected = layout.light == mode,
                                onClick = { cockpit.save { it.copy(light = mode) } },
                                label = { Text(mode.name) }
                            )
                        }
                    }
                }
                item { Text("VELOX window brightness") }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (listOf(null) + work.velox.launcher.scenes.brightnessChoices).forEach { level ->
                            FilterChip(
                                selected = level == layout.brightness,
                                onClick = { cockpit.save { it.copy(brightness = level) } },
                                label = { Text(level?.let { "$it%" } ?: "Auto") }
                            )
                        }
                    }
                }
                items(Theme.entries) { theme ->
                    Choice(if (theme == layout.theme) "✓  ${theme.name}" else theme.name) {
                        cockpit.save { it.copy(theme = theme) }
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
            }
            else -> Unit
        }
    }
}
