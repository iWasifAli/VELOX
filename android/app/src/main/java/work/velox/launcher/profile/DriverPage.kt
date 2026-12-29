package work.velox.launcher.profile

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import work.velox.launcher.Cockpit

@Composable
private fun Pin(label: String, text: String, onValue: (String) -> Unit) {
    OutlinedTextField(value = text, onValueChange = {
        if (it.length <= 10 && it.all { c -> c in '0'..'9' }) onValue(it)
    }, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}

@Composable
internal fun DriverPage(cockpit: Cockpit) {
    val host = cockpit.drivers
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        val existing = window.attributes.flags and secure != 0
        window.addFlags(secure)
        onDispose { if (!existing) window.clearFlags(secure) }
    }
    var form by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    fun clear() { name = ""; current = ""; pin = ""; repeat = "" }
    val active = cockpit.driver
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Drivers", style = MaterialTheme.typography.headlineMedium)
        Text("Active · " + (active?.name ?: "Guest"))
        if (host.message.isNotEmpty()) Text(host.message, color = MaterialTheme.colorScheme.error)
        if (host.missingKey) {
            Text("If the key is permanently lost, protected drivers cannot be recovered locally. " +
                "Use Guest or revoke this panel from your phone before resetting. " +
                "In Android app info, clearing VELOX storage deletes every local driver, trip and setting. " +
                "Cloud copies remain available after sign-in.")
            OutlinedButton(onClick = {
                if (cockpit.driversAllowed()) {
                    val activity = window.context
                    runCatching {
                        activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.fromParts("package", activity.packageName, null)))
                    }.onFailure { cockpit.notify("Open VELOX app info in Android Settings") }
                }
            }) { Text("Open VELOX app info") }
        }
        if (host.busy) {
            Text("Checking private storage…")
            return@Column
        }
        if (host.needsRecovery) {
            Button(onClick = host::retry) { Text("Retry private storage") }
            return@Column
        }
        val adding = form == "new"
        val editing = form == "protect"
        val removing = form == "remove"
        if (form.isEmpty()) {
            Text("Guest starts with a neutral cockpit. Personal settings and trips stay separate on this panel.")
            for (driver in host.choices) if (driver.id != active?.id) {
                OutlinedButton(onClick = {
                    if (driver.protected) form = driver.id else host.select(driver.id, "")
                }) { Text(if (driver.protected) "Unlock · ${driver.name}" else "Switch to ${driver.name}") }
            }
            Button(onClick = { form = "new" }) { Text("Add a driver") }
            if (active != null) {
                Button(onClick = host::guest) { Text("Switch to guest") }
                OutlinedButton(onClick = { form = "protect" }) {
                    Text(if (active.protected) "Change or remove PIN" else "Set a PIN")
                }
                TextButton(onClick = { form = "remove" }) { Text("Remove this driver") }
            }
        } else {
            if (adding) OutlinedTextField(value = name, onValueChange = { if (it.length <= 32) name = it },
                label = { Text("Driver name") }, singleLine = true)
            if (removing) Text("Remove ${active?.name} and all local data for this driver? Cloud copies stay online. " +
                "Sign out first or revoke the panel from your phone to close remote access.")
            if (!adding && !editing && !removing) {
                Text("Unlock " + host.choices.singleOrNull { it.id == form }?.name.orEmpty())
            }
            val needsPin = !adding && ((!removing && !editing) || active?.protected == true)
            if (needsPin) Pin("Current PIN", current) { current = it }
            if (adding || editing) {
                Text("Use 6 to 10 digits. A driver without a PIN can be opened by anyone with panel access.")
                Pin(if (adding) "PIN (optional)" else "New PIN", pin) { pin = it }
                if (pin.isNotEmpty()) Pin("Confirm PIN", repeat) { repeat = it }
            }
            val unprotect = editing && active?.protected == true && pin.isEmpty()
            val valid = (!needsPin || current.length >= 6) && (!adding || name.isNotBlank()) &&
                ((!adding && !editing) || (pin.length >= 6 && repeat == pin) ||
                    ((adding || unprotect) && pin.isEmpty() && repeat.isEmpty()))
            OutlinedButton(onClick = { clear(); form = "" }) { Text("Cancel") }
            Button(enabled = valid, onClick = {
                when {
                    adding -> host.add(name, pin)
                    editing -> host.protect(current, pin)
                    removing -> host.remove(current)
                    else -> host.select(form, current)
                }
                current = ""; pin = ""; repeat = ""
            }) { Text(when {
                adding -> "Create and switch"
                removing -> "Permanently remove this driver"
                unprotect -> "Remove PIN and erase phone favorites"
                editing -> "Save PIN"
                else -> "Unlock and switch"
            }) }
        }
    }
}
