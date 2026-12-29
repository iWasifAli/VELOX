package work.velox.launcher.voice

import android.app.KeyguardManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import work.velox.launcher.Cockpit

@OptIn(ExperimentalLayoutApi::class)
@Suppress("DEPRECATION")
@Composable
fun VoicePage(cockpit: Cockpit) {
    val activity = LocalActivity.current ?: return
    val assistant = cockpit.assistant
    val profile = cockpit.voiceProfile()
    val state by assistant.state.collectAsStateWithLifecycle()
    val lock = activity.getSystemService(KeyguardManager::class.java)
    val secure = lock?.isDeviceSecure == true
    val allowed = profile != null && cockpit.voiceSettingsAllowed(profile)
    DisposableEffect(activity, profile) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val protected = activity.window.attributes.flags and flag != 0
        activity.window.addFlags(flag)
        assistant.open()
        onDispose {
            assistant.close()
            if (!protected) activity.window.clearFlags(flag)
        }
    }
    // Do not use saved instance state, a ViewModel, or an autofill hint for draft credentials.
    var secret by remember(profile) { mutableStateOf("") }
    var model by remember(profile) { mutableStateOf(DEFAULT_MODEL) }
    var consent by remember(profile) { mutableStateOf(false) }
    var removing by remember(profile) { mutableStateOf(false) }
    val enabled = allowed && secure && !state.busy
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Optional OpenAI voice", style = MaterialTheme.typography.headlineSmall)
        if (!allowed) {
            Text("OpenAI needs an unlocked personal driver profile. Local voice remains available.")
            return@Column
        }
        Text("Local commands work without an API key. To request an online interpretation, tap Voice and say “Ask OpenAI, could you make the music a little quieter?”")
        Text("Only the current supported command text is sent directly to $DESTINATION. No audio, locations, contacts, history or saved names are attached. OpenAI may bill and process requests under its policies.")
        Text("The API key authenticates requests to OpenAI only. Storage requires a hardware-backed Android screen lock and recent unlock. No VELOX account is required.")
        state.enabledModel?.let { Text("Enabled · OpenAI · $it", color = MaterialTheme.colorScheme.primary) }
        if (!secure) Text(Problem.Protection.note)
        if (state.note.isNotBlank()) Text(state.note, color = MaterialTheme.colorScheme.primary)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.unlock && secure) {
            Button(enabled = !state.busy, onClick = {
                cockpit.parked {
                    secret = ""
                    val unlock = lock?.createConfirmDeviceCredentialIntent("Unlock VELOX", "Return to parked Settings after unlocking.")
                    if (unlock == null || runCatching { activity.startActivity(unlock) }.isFailure) {
                        cockpit.notify("Use the Android screen lock to unlock")
                    }
                }
            }) { Text("Unlock panel") }
        }
        OutlinedTextField(value = model, enabled = enabled, onValueChange = {
            assistant.changed()
            model = it.take(80)
        }, label = { Text("OpenAI model ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = secret, enabled = enabled, onValueChange = {
            assistant.changed()
            secret = it.take(480)
        }, label = { Text("Personal API key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = consent, enabled = enabled, onCheckedChange = {
                consent = it
                assistant.changed()
            })
            Text("I authorize a neutral test. After enabling, I allow explicit “Ask OpenAI” command text, including while driving.")
        }
        Text("Testing keeps the current setup. Enabling replaces it. Confirm each online suggestion within 15 seconds or tap Voice to cancel.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.busy) OutlinedButton(onClick = {
                secret = ""
                assistant.open()
            }) { Text("Cancel") }
            else if (state.testedModel != null) {
                Button(enabled = enabled && consent, onClick = assistant::enable) { Text("Enable OpenAI") }
                OutlinedButton(onClick = assistant::open) { Text("Discard test") }
            } else Button(enabled = enabled && consent && model.isNotBlank() && secret.isNotBlank(), onClick = {
                assistant.test(model, secret)
                secret = ""
            }) { Text("Test API") }
            if (removing) {
                OutlinedButton(enabled = !state.busy, onClick = {
                    secret = ""
                    consent = false
                    removing = false
                    assistant.remove()
                }) { Text("Confirm removal") }
                TextButton(onClick = { removing = false }) { Text("Keep") }
            } else TextButton(enabled = !state.busy, onClick = { removing = true }) { Text("Remove key and settings") }
        }
    }
}
