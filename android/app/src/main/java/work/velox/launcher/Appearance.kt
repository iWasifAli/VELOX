package work.velox.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import work.velox.launcher.garage.HomeVehicle
import work.velox.launcher.scenes.brightnessChoices

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceEditor(s: Screen, cockpit: Cockpit) {
    val saved = s.layout.appearance
    // Leaving this page, including on a call or loss of focus, discards the draft.
    var draft by remember(cockpit, saved) { mutableStateOf(saved) }
    val preview = draft.applyTo(s.layout)
    val actions: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = draft != saved, onClick = {
                    cockpit.save(draft::applyTo)
                    cockpit.drive()
                }
            ) { Text("Apply") }
            OutlinedButton(onClick = { draft = draft.reset() }) { Text("Reset") }
        }
    }
    val controls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Cockpit design", style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Theme.entries.forEach { choice ->
                    FilterChip(
                        selected = draft.theme == choice, onClick = { draft = draft.copy(theme = choice) },
                        label = { Text(choice.name) }, modifier = Modifier.heightIn(min = 48.dp),
                        leadingIcon = {
                            val swatch = remember(choice) { choice.colors(true).primary }
                            if (draft.theme == choice) Text("✓")
                            else Box(Modifier.size(12.dp).background(swatch, RoundedCornerShape(4.dp)))
                        }
                    )
                }
            }
            Text("Lighting", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LightMode.entries.forEach { mode ->
                    FilterChip(
                        selected = draft.light == mode, onClick = { draft = draft.copy(light = mode) },
                        label = { Text(mode.name) }, modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            MotionChoice("Startup animation", draft.startupAnimation) {
                draft = draft.copy(startupAnimation = it)
            }
            MotionChoice("Reduce motion", draft.reducedMotion) {
                draft = draft.copy(reducedMotion = it)
            }
            Text(
                if (draft.reducedMotion && draft.startupAnimation)
                    "Reduce motion pauses the startup animation. Your greeting stays separate."
                else "The meter sweep and car effects play on startup when enabled. Your greeting stays separate.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("Display brightness", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf(null) + brightnessChoices).forEach { level ->
                    FilterChip(
                        selected = draft.brightness == level, onClick = { draft = draft.copy(brightness = level) },
                        label = { Text(level?.let { "$it%" } ?: "Auto") }, modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Text("Reset keeps both motion choices and previews the default design and brightness.")
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp)) {
        if (maxWidth >= 660.dp && maxHeight >= 246.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1.25f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesignPreview(s, preview, Modifier.weight(1f))
                    actions()
                }
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
            }
        } else {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DesignPreview(s, preview, Modifier.height(210.dp))
                controls()
                actions()
            }
        }
    }
}

@Composable
private fun MotionChoice(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
            value = checked, role = Role.Switch, onValueChange = change
        ), verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun DesignPreview(s: Screen, layout: Layout, modifier: Modifier) {
    MaterialTheme(colorScheme = layout.appearance.scheme()) {
        Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background,
            shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Preview · ${layout.theme.name}", fontWeight = FontWeight.SemiBold)
                val car = s.stageCar()
                Box(Modifier.fillMaxWidth().weight(1f).studioGrid(layout)) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val gauge: @Composable () -> Unit = {
                            Speedometer(layout, s.motion, Modifier.weight(1f).fillMaxHeight())
                        }
                        if (!layout.rightDriver) gauge()
                        if (car != null && s.catalog != null)
                            HomeVehicle(car, s.catalog, Modifier.weight(1f).fillMaxHeight(), example = s.displayCar == null)
                        if (layout.rightDriver) gauge()
                    }
                }
            }
        }
    }
}
