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
    var service by remember(profile) { mutableStateOf(Service.OpenAI) }
    var model by remember(profile, service) { mutableStateOf(service.example) }
    var server by remember(profile, service) {
        mutableStateOf(if (service == Service.Ollama) "http://127.0.0.1:11434" else "")
    }
    // Switching provider or editing the address always discards the credential. Never prefill it.
    var secret by remember(profile, service, server) { mutableStateOf("") }
    var consent by remember(profile, service, server, model) { mutableStateOf(false) }
    var removing by remember(profile) { mutableStateOf(false) }
    val enabled = allowed && !state.busy
    val destination = runCatching { service.destination(server, model, secret.isEmpty()) }.getOrNull()
    val canTest = runCatching {
        val draft = Access(model, secret, service = service, server = server)
        secure || draft.keyless
    }.getOrDefault(false)
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Voice providers", style = MaterialTheme.typography.headlineSmall)
        if (!allowed) {
            Text("Unlock a personal driver profile. Local voice remains available.")
            return@Column
        }
        Text("Local commands work without an account. Select one optional provider for this driver.")
        state.enabledModel?.let { Text("Enabled · $it", color = MaterialTheme.colorScheme.primary) }
        if (state.note.isNotBlank()) Text(state.note, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Service.entries.forEach { choice ->
                FilterChip(selected = service == choice, enabled = enabled, onClick = {
                    if (choice != service) {
                        assistant.changed()
                        removing = false
                        service = choice
                    }
                }, label = { Text(choice.label) })
            }
        }
        if (service.custom) {
            OutlinedTextField(value = server, enabled = enabled, onValueChange = {
                assistant.changed()
                server = it.take(256)
            }, label = { Text("Server URL or HTTPS base path") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            Text("Use trusted HTTPS, including for a computer on your network. Only a keyless server on " +
                "this panel can use HTTP at 127.0.0.1. Check which local app runs that port.")
        }
        OutlinedTextField(value = model, enabled = enabled, onValueChange = {
            assistant.changed()
            model = it.take(96)
        }, label = { Text("Model ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (destination != null) Text("Destination · $destination")
        else Text("Enter a valid server and model ID.")
        if (secure && (!service.custom || server.startsWith("https://"))) {
            OutlinedTextField(value = secret, enabled = enabled, onValueChange = {
                assistant.changed()
                consent = false
                secret = it.take(480)
            }, label = { Text(if (service == Service.Ollama) "API key (optional)" else "Personal API key") },
                singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        }
        Text("Keys require a hardware-backed Android screen lock and recent unlock. Ollama can also use a keyless server.")
        Text("Tap Voice and say “Ask ${service.wake}, could you make the music a little quieter?” " +
            "Only supported command text goes to the selected server. No audio, locations, contacts, history or saved names. " +
            "Your provider may charge you and retain requests under its own policies.")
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = consent, enabled = enabled && (canTest || state.testedModel != null), onCheckedChange = {
                consent = it
                assistant.changed()
            })
            Text("I authorize a neutral test. After enabling, I allow explicit “Ask ${service.wake}” commands at this destination, including while driving.")
        }
        Text("Testing keeps the current setup. Enabling replaces it. Confirm each online suggestion within 15 seconds or tap Voice to cancel.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.busy) OutlinedButton(onClick = {
                secret = ""
                assistant.open()
            }) { Text("Cancel") }
            else if (state.testedModel != null) {
                Button(enabled = enabled && consent, onClick = assistant::enable) { Text("Enable ${service.label}") }
                OutlinedButton(onClick = assistant::open) { Text("Discard test") }
            } else Button(enabled = enabled && consent && canTest, onClick = {
                assistant.test(service, server, model, secret, consent)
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
