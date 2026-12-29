package work.velox.launcher.voice

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import work.velox.launcher.Cockpit

// The file picker pauses the cockpit. Keep its temporary URI on the same cockpit until
// the driver returns to parked Settings and explicitly confirms the shared installation.
@Composable
internal fun rememberSpeechPicker(cockpit: Cockpit): () -> Unit {
    val contract = remember {
        object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>) =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        if (cockpit.drivers.cockpit === cockpit) {
            cockpit.offline.pending = uri?.takeIf { it.scheme == "content" }
            if (cockpit.offline.pending != null) cockpit.notify("Return to parked Settings to verify English")
        }
    }
    return {
        if (cockpit.speechSettingsAllowed()) {
            try { picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }
            catch (_: RuntimeException) { cockpit.notify("File picker unavailable") }
        }
    }
}

@Composable
internal fun SpeechSettings(cockpit: Cockpit, choose: () -> Unit) {
    val pack = cockpit.offline
    var removing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Offline English", style = MaterialTheme.typography.titleMedium)
        Text("On Android 10 and 11, install English for voice commands and optional AI requests. Android 12+ can also use built-in on-device speech. " +
            "Tap Voice to start or cancel. Wake listening is off by default.")
        if (pack.importing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = pack::cancelSetup) { Text("Cancel") }
        } else if (pack.installed) {
            Text("English fallback installed for this panel. Low memory may prevent use.")
            Text("Try “volume down”, “volume up”, “silence music”, “sound back on”, “play music”, " +
                "“stop music” to pause, “next track”, “dashboard” or “never mind”.")
            if (!removing) WakeSettings(cockpit)
            if (removing) {
                Button(onClick = { pack.update(true, cockpit::speechSettingsAllowed) }) {
                    Text("Confirm removal for all drivers")
                }
                TextButton(onClick = { removing = false }) { Text("Keep English") }
            } else OutlinedButton(onClick = { removing = true }) { Text("Remove English fallback") }
        } else {
            Text("Optional shared model · Alpha Cephei · Apache 2.0. Download the 40 MiB ZIP in your browser. " +
                "Keep 85 MiB free for installation. Return to parked Settings after choosing the file.")
            Text(EnglishModel.ARCHIVE, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = cockpit::speechArchive) { Text("Open original ZIP in browser") }
            if (pack.pending == null) OutlinedButton(onClick = choose) { Text("Choose local ZIP") }
            else {
                Button(onClick = { pack.update(false, cockpit::speechSettingsAllowed) }) {
                    Text("Verify and install for all drivers")
                }
                TextButton(onClick = { pack.pending = null }) { Text("Discard selection") }
            }
        }
        pack.status?.let { Text(it) }
        var terms by remember { mutableStateOf(false) }
        TextButton(onClick = { terms = !terms }) {
            Text(if (terms) "Hide speech licenses" else "Speech software licenses")
        }
        if (terms) {
            val app = LocalContext.current.applicationContext
            val notice by produceState("Reading licenses…", app) {
                value = withContext(Dispatchers.IO) {
                    try { app.assets.open("voice/NOTICE.txt").bufferedReader().use { it.readText() } }
                    catch (_: java.io.IOException) { "Speech licenses unavailable" }
                }
            }
            Text(notice, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WakeSettings(cockpit: Cockpit) {
    if (android.os.Build.VERSION.SDK_INT < 29) return
    val screen by cockpit.screen.collectAsState()
    var show by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { show = !show }) {
        Text(if (show) "Hide wake options" else "Local wake phrase · Off")
    }
    if (!show) return
    val saved by cockpit.savedWake.collectAsState(initial = null)
    var custom by remember(saved) { mutableStateOf(saved.orEmpty()) }
    val phrase = WakePhrase.custom(custom)
    var extended by remember { mutableStateOf(false) }
    Text("Choose Hey or Hello and one to three English words. Try Hey Cultus or Hey XYZ. " +
        "If a name is hard to recognize, try another spelling. Only this driver’s phrase is saved.")
    OutlinedTextField(value = custom, onValueChange = { if (it.length <= 40) custom = it },
        label = { Text("Custom wake phrase") }, singleLine = true,
        isError = custom.isNotEmpty() && phrase == null)
    Row {
        OutlinedButton(enabled = phrase != null && phrase.words != saved,
            onClick = { phrase?.let { cockpit.saveWake(it) } }) { Text("Save phrase") }
        if (saved != null) TextButton(onClick = { cockpit.saveWake(null) }) { Text("Forget") }
    }
    Text("The mic listens locally for up to five minutes. Say your phrase, wait for Listening, " +
        "then give one command. Tap the orb to skip the wake phrase. App requests need a parked tap. Anyone nearby can speak. No audio is saved or sent. Tap Stop to cancel.")
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked = extended, onCheckedChange = { extended = it })
        Text("Allow a named AI request after wake for this session. Only the approved command text goes to your enabled provider.")
    }
    when {
        !screen.phone.observed -> Text("Requires the Phone call indicator and working call detection.")
        cockpit.navigation.active != null -> Text("Available after guidance ends.")
        else -> (listOfNotNull(saved?.let(WakePhrase::custom)) + WakePhrase.entries)
            .distinctBy { it.words }.forEach { choice ->
                OutlinedButton(onClick = { cockpit.startWake(choice, extended) }) {
                    Text("Listen for “${choice.words}”")
                }
            }
    }
}
