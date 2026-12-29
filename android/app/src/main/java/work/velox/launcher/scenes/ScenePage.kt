package work.velox.launcher.scenes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import work.velox.launcher.*
import work.velox.launcher.audio.TuningState
import work.velox.launcher.media.MusicState

@Composable
fun DriveActions(cockpit: Cockpit) {
    if (!cockpit.unlocked()) return
    val state by cockpit.scenes.state.collectAsStateWithLifecycle()
    val book = state.book ?: return
    val tuning by cockpit.tuning.state.collectAsStateWithLifecycle()
    val scene = book.all.find { it.id == book.scenePin }
    val sound = state.pinnedSound(tuning)?.takeIf { cockpit.voiceProfile() != null }
    val revision = tuning.revision
    if (scene == null && sound == null && !state.canUndo) return
    val screen by cockpit.screen.collectAsStateWithLifecycle()
    val assistant by cockpit.assistant.state.collectAsStateWithLifecycle()
    val enabled = !screen.audioBusy && !screen.listening && !assistant.active && !state.pending
    val padding = PaddingValues(horizontal = 6.dp)
    Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (scene != null) FilledTonalButton(
            enabled = enabled, modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = padding,
            onClick = { cockpit.scenes.activate(scene.id) }
        ) { Text(scene.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (sound != null) key(sound.id, revision) {
            OutlinedButton(
                enabled = enabled && !tuning.saving && !tuning.previewing,
                modifier = Modifier.weight(1f).fillMaxHeight().semantics {
                    contentDescription = "Apply ${sound.name} to VELOX music only"
                },
                contentPadding = padding, onClick = { cockpit.recallPinnedSound(sound.id, revision) }
            ) { Text("EQ · ${sound.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (state.canUndo) TextButton(enabled = enabled, onClick = cockpit.scenes::undo,
            modifier = Modifier.width(72.dp).fillMaxHeight(), contentPadding = padding) {
            Text("Undo", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private enum class Field(val title: String) {
    Style("Theme"), Light("Light mode"), Brightness("Window brightness"), Sound("Sound preset"),
    Music("Playlist"), Favorite("Add to app favorites"), Hour("Offer during a trip")
}

private fun Field.choices(screen: Screen, tuning: TuningState, music: MusicState): List<Pair<String, String>> =
    when (this) {
        Field.Style -> Theme.entries.map { it.name to it.name }
        Field.Light -> LightMode.entries.map { it.name to it.name }
        Field.Brightness -> brightnessChoices.map { it.toString() to "$it%" }
        Field.Sound -> tuning.presets.map { it.id to it.name }
        Field.Music -> music.book.lists.map { it.id to it.name }
        Field.Favorite -> screen.applications.filterNot { it.home }.map { it.component to it.title }
        Field.Hour -> (0..23).map { it.toString() to "${it.toString().padStart(2, '0')}:00" }
    }

private fun DriveScene.select(field: Field, value: String?): DriveScene = when (field) {
    Field.Style -> copy(theme = value?.let(Theme::valueOf))
    Field.Light -> copy(light = value?.let(LightMode::valueOf))
    Field.Brightness -> copy(brightness = value?.toInt())
    Field.Sound -> copy(preset = value)
    Field.Music -> copy(playlist = value)
    Field.Favorite -> copy(shortcut = value)
    Field.Hour -> copy(suggestHour = value?.toInt())
}

private fun DriveScene.summary(screen: Screen, tuning: TuningState, music: MusicState): List<String> = buildList {
    theme?.let { add(it.name) }
    light?.let { add(it.name) }
    brightness?.let { add("Window $it%") }
    preset?.let { id ->
        val saved = tuning.presets.find { it.id == id }
        add(when {
            saved == null -> "Missing preset"
            !music.local || !tuning.attached -> "${saved.name} needs local playback"
            tuning.levels.isEmpty() -> "${saved.name} needs an EQ check"
            else -> {
                val compatible = saved.levels.count { (hz, gain) -> hz in tuning.levels && gain in tuning.range }
                when (compatible) {
                    0 -> "${saved.name} has no compatible bands"
                    saved.levels.size -> "Local EQ · ${saved.name}"
                    else -> "${saved.name} skips ${saved.levels.size - compatible} bands"
                }
            }
        })
    }
    playlist?.let { id ->
        val list = music.book.lists.find { it.id == id }
        add(if (list == null || list.songs.none { music.book.tracks[it]?.available == true })
            "Playlist unavailable" else "Play ${list.name} while parked")
    }
    shortcut?.let { id ->
        val app = screen.applications.find { it.component == id }
        add(when {
            app == null -> "Favorite unavailable"
            screen.layout.pins.size >= Layout.MAX_PINS && id !in screen.layout.pins -> "Favorite slots full"
            else -> "Favorite · ${app.title}"
        })
    }
    if (startTrip) add("Start trip while parked")
    if (suggestRain) add("Suggest for regional rain")
    suggestHour?.let { add("Suggest at ${it.toString().padStart(2, '0')}:00") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScenePage(cockpit: Cockpit) {
    val scenes = cockpit.scenes
    val state by scenes.state.collectAsStateWithLifecycle()
    val screen by cockpit.screen.collectAsStateWithLifecycle()
    val music by cockpit.music.screen.collectAsStateWithLifecycle()
    val tuning by cockpit.tuning.state.collectAsStateWithLifecycle()
    LaunchedEffect(cockpit) { if (cockpit.sceneTripAllowed()) cockpit.trips.open() else cockpit.drive() }
    val book = state.book
    if (book == null) {
        Text(state.message.ifBlank { "Loading scenes…" })
        return
    }
    var draft by remember(state.editVersion) { mutableStateOf<DriveScene?>(null) }
    var selected by remember(draft?.id) { mutableStateOf<Field?>(null) }
    var preview by remember(draft) { mutableStateOf(false) }
    var confirm by remember(draft) { mutableStateOf(false) }
    val scene = draft
    val field = selected
    val ready = !state.pending
    val spacing = Arrangement.spacedBy(6.dp)
    key(scene?.id, field, preview) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), verticalArrangement = spacing) {
            item {
                Text(field?.title ?: if (preview) "Scene preview" else "Drive scenes",
                    fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                if (!preview && state.message.isNotBlank()) Text(state.message, color = MaterialTheme.colorScheme.primary)
                if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            when {
                scene == null -> {
                    state.suggestion?.let { suggestion ->
                        item {
                            Text("You chose this hour for ${suggestion.name}. Apply this scene?")
                            FlowRow(horizontalArrangement = spacing) {
                                Button(onClick = { scenes.acceptHour(suggestion) }) { Text("Apply") }
                                TextButton(onClick = scenes::dismiss) { Text("Dismiss for trip") }
                            }
                        }
                    }
                    item {
                        Text("Say “scene Night drive”, “preset” followed by the name, or “undo scene”.")
                        Text("Undo covers unchanged settings. Playback and trips remain under your control.")
                        FlowRow(horizontalArrangement = spacing) {
                            Button(enabled = ready, onClick = { draft = DriveScene("") }) { Text("New scene") }
                            if (state.canUndo) OutlinedButton(enabled = ready, onClick = scenes::undo) { Text("Undo") }
                        }
                    }
                    items(book.all, key = { it.id }) { entry ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(entry.name, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                                Text(entry.summary(screen, tuning, music).joinToString(" · "))
                                FlowRow(horizontalArrangement = spacing) {
                                    FilledTonalButton(enabled = ready, onClick = { scenes.activate(entry.id) }) { Text("Apply") }
                                    TextButton(enabled = ready, onClick = {
                                        scenes.edit { it.copy(scenePin = if (it.scenePin == entry.id) null else entry.id) }
                                    }) { Text(if (book.scenePin == entry.id) "Unpin" else "Pin scene") }
                                    TextButton(enabled = ready, onClick = {
                                        draft = entry.copy(id = UUID.randomUUID().toString(),
                                            name = "Copy of ${entry.name}".take(36), suggestRain = false)
                                    }) { Text("Duplicate") }
                                    if (!entry.builtIn) TextButton(enabled = ready, onClick = { draft = entry }) { Text("Edit") }
                                }
                            }
                        }
                    }
                    item {
                        Text("One scene pin and one sound pin fit above the driving controls.")
                        if (tuning.presets.isEmpty()) Text("Create sound presets in Settings to pin one here.")
                    }
                    items(tuning.presets) { preset ->
                        OutlinedButton(enabled = ready, modifier = Modifier.fillMaxWidth(), onClick = {
                            scenes.pinSound(Page.Scenes, book.presetPin, preset.id.takeUnless { it == book.presetPin })
                        }) { Text((if (book.presetPin == preset.id) "Unpin" else "Pin sound") + " · ${preset.name}") }
                    }
                    if (tuning.loaded && book.presetPin != null && state.pinnedSound(tuning) == null) {
                        item {
                            TextButton(onClick = { scenes.pinSound(Page.Scenes, book.presetPin, null) }) {
                                Text("Remove unavailable sound pin")
                            }
                        }
                    }
                }
                field != null -> {
                    val choices = field.choices(screen, tuning, music)
                    item {
                        FlowRow(horizontalArrangement = spacing) {
                            TextButton(onClick = { selected = null }) { Text("Back") }
                            OutlinedButton(onClick = { draft = scene.select(field, null); selected = null }) {
                                Text(if (field == Field.Hour) "Suggestions off" else "Leave unchanged")
                            }
                        }
                        if (choices.isEmpty()) Text("No options available on this panel yet.")
                    }
                    items(choices) { choice ->
                        FilledTonalButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            draft = scene.select(field, choice.first)
                            selected = null
                        }) { Text(choice.second) }
                    }
                }
                preview -> {
                    item {
                        Text(scene.name, fontWeight = FontWeight.SemiBold)
                        Text("Preview only. Nothing has changed.")
                    }
                    items(scene.summary(screen, tuning, music)) { Text("• $it") }
                    item { Button(onClick = { preview = false }) { Text("Back to editor") } }
                }
                else -> {
                    item {
                        OutlinedTextField(
                            value = scene.name, onValueChange = { draft = scene.copy(name = it.take(36)) },
                            enabled = ready, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Scene name") }
                        )
                        if (!work.velox.launcher.sync.portableName(scene.name.trim(), 36, scene = true))
                            Text("Use a name with letters. Leave out secrets, long numbers and unusual symbols.")
                        Text(scene.summary(screen, tuning, music).joinToString(" · ").ifBlank { "Choose actions below." })
                    }
                    items(Field.entries) { option ->
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = ready, onClick = { selected = option }) {
                            Text(option.title)
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = scene.startTrip, enabled = ready,
                                onCheckedChange = { draft = scene.copy(startTrip = it) })
                            Text("Start a trip here using the current journal privacy settings")
                        }
                        Text("Time suggestions are optional. They appear here during an active trip and require a tap.")
                        FilterChip(
                            selected = scene.suggestRain, enabled = ready && (scene.briefActions || scene.suggestRain),
                            onClick = { draft = scene.copy(suggestRain = !scene.suggestRain) },
                            label = { Text("Suggest for regional rain") }
                        )
                        Text("Uses only fresh weather you check in the parked departure brief. " +
                            "Applies appearance, sound or favorites after your tap. No extra requests.")
                        FlowRow(horizontalArrangement = spacing) {
                            Button(enabled = ready && scene.hasActions &&
                                work.velox.launcher.sync.portableName(scene.name.trim(), 36, scene = true),
                                onClick = { scenes.edit { it.save(scene) } }) { Text("Save") }
                            OutlinedButton(enabled = scene.hasActions, onClick = { preview = true }) { Text("Preview") }
                            TextButton(enabled = ready, onClick = { draft = DriveScene(scene.name, scene.id) }) {
                                Text("Reset actions")
                            }
                            TextButton(enabled = ready, onClick = { draft = null }) { Text("Cancel") }
                        }
                        if (book.custom.any { it.id == scene.id }) {
                            if (confirm) FlowRow(horizontalArrangement = spacing) {
                                OutlinedButton(enabled = ready, onClick = { scenes.edit { it.remove(scene.id) } }) {
                                    Text("Delete scene and its pin")
                                }
                                TextButton(onClick = { confirm = false }) { Text("Keep") }
                            } else TextButton(enabled = ready, onClick = { confirm = true }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}
