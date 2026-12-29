package work.velox.launcher.greeting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

// Host this in the parked personal profile only. Draft names do not enter saved instance state.
@Composable
internal fun GreetingControls(
    choice: GreetingChoice,
    playing: Boolean,
    message: String?,
    onSave: (GreetingChoice) -> Unit,
    onPreview: (GreetingChoice) -> Unit,
    onStop: () -> Unit
) {
    var draft by remember(choice) { mutableStateOf(choice) }
    val stop by rememberUpdatedState(onStop)
    DisposableEffect(Unit) { onDispose { stop() } }
    val preview = draft.copy(enabled = true).normalized()
    val saved = draft.normalized()
    val invalid = preview == null && (draft.enabled || draft.name.isNotBlank())
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Welcome greeting", style = MaterialTheme.typography.titleMedium)
        Text("Hear your name, a short chime and a different seat belt reminder on a fresh start or after a minute of screen sleep. Everyone in the car can hear the installed English voice.")
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = draft.enabled, enabled = !playing, role = Role.Switch,
                onValueChange = { draft = draft.copy(enabled = it) }
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Greet me at startup", Modifier.weight(1f))
            Switch(checked = draft.enabled, onCheckedChange = null, enabled = !playing)
        }
        OutlinedTextField(
            value = draft.name,
            onValueChange = { if (it.length <= 64) draft = draft.copy(name = it) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !playing,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
            label = { Text("Spoken name") },
            isError = invalid,
            supportingText = {
                Text(if (invalid) "Use up to 32 letters and spaces. A title such as Mr. is optional."
                    else "For example, Wasif or Mr. Wasif. The name stays on this panel.")
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (playing) {
                Button(onClick = onStop) { Text("Stop greeting") }
            } else {
                OutlinedButton(enabled = preview != null, onClick = { preview?.let(onPreview) }) { Text("Preview") }
                Button(enabled = saved != null && saved != choice, onClick = { saved?.let(onSave) }) { Text("Save") }
            }
        }
        if (!message.isNullOrBlank()) Text(message)
    }
}
