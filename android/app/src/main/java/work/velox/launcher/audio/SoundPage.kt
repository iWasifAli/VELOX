package work.velox.launcher.audio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import work.velox.launcher.Cockpit
import work.velox.launcher.Page

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundPage(cockpit: Cockpit) {
    val tuning = cockpit.tuning
    val state by tuning.state.collectAsStateWithLifecycle()
    val music by cockpit.music.screen.collectAsStateWithLifecycle()
    val local = state.attached && music.local
    val ready = local && state.levels.isNotEmpty()
    val pins by cockpit.scenes.state.collectAsStateWithLifecycle()
    val pinnedId = pins.book?.presetPin
    val writable = state.loaded && !state.saving && !pins.pending
    val spacing = Arrangement.spacedBy(8.dp)
    var draft by remember(state.revision) { mutableStateOf<SoundPreset?>(null) }
    var deleting by remember(draft?.id) { mutableStateOf(false) }
    val edit = draft
    LaunchedEffect(local) { if (local) cockpit.parked { tuning.inspect() } }
    DisposableEffect(tuning) { onDispose { tuning.cancelPreview() } }

    LazyColumn(Modifier.fillMaxSize().imePadding(), verticalArrangement = spacing) {
        item {
            Text("Sound presets", fontWeight = FontWeight.SemiBold, fontSize = 24.sp)
            Text("VELOX music only · Volume and mute stay unchanged.")
            if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.message.isNotBlank()) Text(state.message, color = MaterialTheme.colorScheme.primary)
        }
        if (edit == null) {
            item {
                val active = state.presets.find { it.id == state.activeId }
                if (ready && active != null) Text("Active on VELOX music · ${active.name}")
                if (!local) Text("Start local music to check the equalizer on this panel.")
                FlowRow(horizontalArrangement = spacing) {
                    when {
                        !local -> Button(onClick = { cockpit.open(Page.Library) }) { Text("Music library") }
                        !ready -> Button(onClick = { cockpit.parked { tuning.inspect() } }) { Text("Check equalizer") }
                        else -> {
                            Button(enabled = writable, onClick = {
                                cockpit.parked { draft = SoundPreset("", state.levels) }
                            }) { Text("New preset") }
                            if (active != null) OutlinedButton(onClick = { cockpit.parked { tuning.reset() } }) {
                                Text("Turn off local EQ")
                            }
                        }
                    }
                }
            }
            items(state.presets, key = { it.id }) { preset ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(preset.name, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                        Text("${preset.levels.size} bands · Saved on this panel")
                        FlowRow(horizontalArrangement = spacing) {
                            FilledTonalButton(enabled = ready && writable, onClick = {
                                cockpit.parked { cockpit.notify(cockpit.recallPreset(preset.id)) }
                            }) { Text("Apply") }
                            val pinned = pinnedId == preset.id
                            OutlinedButton(enabled = writable && pins.book != null, onClick = {
                                cockpit.scenes.pinSound(Page.Sound, pinnedId, if (pinned) null else preset.id)
                            }) { Text(when {
                                pinned -> "Unpin from Home"
                                pinnedId != null -> "Replace Home pin"
                                else -> "Pin to Home"
                            }) }
                            TextButton(enabled = writable, onClick = {
                                cockpit.parked { draft = preset }
                            }) { Text("Edit") }
                        }
                    }
                }
            }
            item {
                Text("For speaker balance, fader and factory audio, use your panel controls where available.")
                OutlinedButton(onClick = cockpit::openFactorySound) { Text("Panel sound settings") }
            }
        } else {
            val editable = edit.levels.filter { (frequency, gain) ->
                ready && frequency in state.levels && gain in state.range
            }
            val skipped = edit.levels.keys - editable.keys
            item {
                OutlinedTextField(
                    value = edit.name, singleLine = true, enabled = writable,
                    label = { Text("Preset name") }, modifier = Modifier.fillMaxWidth(),
                    onValueChange = { draft = edit.copy(name = it.take(48)) }
                )
                if (skipped.isNotEmpty()) Text("Unavailable bands kept in this preset · " +
                    skipped.joinToString { "${it / 1000} Hz" })
                if (state.previewing) Text("Preview enabled for VELOX music", color = MaterialTheme.colorScheme.primary)
            }
            items(editable.keys.toList(), key = { it }) { frequency ->
                val label = "${frequency / 1000} Hz"
                val gain = editable.getValue(frequency)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = spacing) {
                    Text(label, modifier = Modifier.width(88.dp))
                    Slider(
                        modifier = Modifier.weight(1f).semantics { contentDescription = label },
                        enabled = writable, value = gain.toFloat(),
                        valueRange = state.range.first.toFloat()..state.range.last.toFloat(),
                        onValueChange = { value ->
                            tuning.cancelPreview()
                            draft = edit.copy(levels = edit.levels + (frequency to value.roundToInt()))
                        }
                    )
                    Text(String.format(Locale.US, "%+.1f dB", gain / 100f), modifier = Modifier.width(80.dp))
                }
            }
            item {
                FlowRow(horizontalArrangement = spacing) {
                    if (editable.isNotEmpty()) {
                        OutlinedButton(enabled = writable, onClick = {
                            cockpit.parked {
                                if (state.previewing) tuning.cancelPreview() else tuning.preview(edit.levels)
                            }
                        }) { Text(if (state.previewing) "Cancel preview" else "Preview") }
                        TextButton(enabled = writable, onClick = {
                            cockpit.parked {
                                tuning.cancelPreview()
                                draft = edit.copy(levels = edit.levels + editable.mapValues { 0 })
                            }
                        }) { Text("Reset bands") }
                    }
                    Button(enabled = writable && edit.name.isNotBlank(), onClick = {
                        cockpit.parked { tuning.save(edit) }
                    }) { Text("Save preset") }
                    TextButton(enabled = writable, onClick = {
                        tuning.cancelPreview()
                        draft = null
                    }) { Text("Close") }
                }
                if (state.presets.any { it.id == edit.id }) {
                    if (deleting) {
                        Text("Remove this preset from the panel?")
                        FlowRow(horizontalArrangement = spacing) {
                            OutlinedButton(enabled = writable, onClick = {
                                cockpit.parked { tuning.delete(edit.id) }
                            }) { Text("Confirm delete") }
                            TextButton(onClick = { deleting = false }) { Text("Keep") }
                        }
                    } else TextButton(enabled = writable, onClick = { deleting = true }) { Text("Delete preset") }
                }
            }
        }
    }
}
