package work.velox.launcher.calls

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit

@Composable
internal fun PhonePage(cockpit: Cockpit) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val already = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose { if (!already) window.clearFlags(flag) }
    }
    if (!cockpit.phoneAllowed()) return
    var favorites by remember(cockpit) { mutableStateOf(false) }
    if (favorites) return PhoneFavorites(cockpit) { favorites = false }
    val context = LocalContext.current
    val screen by cockpit.screen.collectAsStateWithLifecycle()
    val access = cockpit.phoneAccess()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cockpit.notify(if (granted) "Reopen Phone and Bluetooth while parked" else "Use the factory phone controls")
    }
    val dialer = remember(context) {
        available { PhoneDestination.Dialer.intent(context).resolveActivity(context.packageManager) } != null
    }
    val bluetooth = remember(context) {
        available { context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) } == true
    }
    val settings = remember(context) {
        available { PhoneDestination.Bluetooth.intent(context).resolveActivity(context.packageManager) } != null
    }
    var inspecting by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<PairingStatus?>(null) }
    if (inspecting) {
        val profiles = remember { PairedDevices(context.applicationContext) }
        DisposableEffect(profiles) {
            profiles.start()
            onDispose { profiles.close() }
        }
        LaunchedEffect(profiles) {
            while (cockpit.phoneAllowed() && context.canReadPairs()) {
                val next = withContext(Dispatchers.IO) { profiles.read() }
                if (!cockpit.phoneAllowed() || !context.canReadPairs()) break
                status = next
                delay(2_000)
            }
            status = null
            inspecting = false
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Phone and Bluetooth", style = MaterialTheme.typography.headlineSmall)
            Text("Choose the phone and confirm the recipient in the dialer. VELOX never dials a number.")
            if (dialer) {
                Button(onClick = { cockpit.phoneDestination(PhoneDestination.Dialer) }) { Text("Open phone app") }
            } else Text("No Android dialer detected. Use the factory phone app or your handset.")
            if (screen.systemHome != null) {
                OutlinedButton(onClick = { cockpit.phoneSetup { cockpit.systemHome() } }) {
                    Text("Open system Home")
                }
            } else if (!dialer) {
                OutlinedButton(onClick = {
                    cockpit.phoneSetup { cockpit.open(work.velox.launcher.Page.Apps) }
                }) { Text("Browse installed apps") }
            }
        }
        item {
            Text("Private favorites", style = MaterialTheme.typography.titleLarge)
            if (cockpit.driver?.protected == true) {
                OutlinedButton(onClick = { cockpit.phoneSetup { favorites = true } }) { Text("Phone favorites") }
            } else Text("Set a PIN under Drivers to save personal numbers on this panel.")
        }
        item {
            Text("Calls on the dashboard", style = MaterialTheme.typography.titleLarge)
            if (access.telecom) {
                Text("While VELOX is visible and this driver is unlocked, show a shortcut to Android’s current call. " +
                    "Use the phone app to answer, reject, mute the microphone or end the call.")
                Text("Phone status is an Android permission for this app. VELOX checks for a managed call only. " +
                    "It reads no caller names, numbers, contacts or history from the phone.")
                if (!access.granted) {
                    Text("After granting access, return here to enable the shortcut for this driver.")
                    OutlinedButton(onClick = {
                        cockpit.phoneSetup { permissions.launch(Manifest.permission.READ_PHONE_STATE) }
                    }) { Text("Allow phone status") }
                }
                if (access.granted || screen.callIndicator) {
                    val enabled = screen.callIndicator
                    OutlinedButton(onClick = { cockpit.setCallIndicator(!enabled) }) {
                        Text(if (enabled) "Disable for this driver" else "Enable for this driver")
                    }
                }
            } else Text("No Android call service detected. Use the panel or handset controls.")
        }
        item {
            Text("Pair or switch devices", style = MaterialTheme.typography.titleLarge)
            Text("Use the Bluetooth or factory screen to choose call and music roles. " +
                "Some panels disconnect the current phone when you select another.")
            if (settings && switching) {
                Text("Check the active phone and audio route before changing connections.")
                Button(onClick = { cockpit.phoneDestination(PhoneDestination.Bluetooth) }) {
                    Text("Continue to Bluetooth settings")
                }
                TextButton(onClick = { switching = false }) { Text("Cancel") }
            } else if (settings) {
                OutlinedButton(onClick = { cockpit.phoneSetup { switching = true } }) { Text("Manage connections") }
            } else Text("Android Bluetooth settings unavailable. Use the factory controls.")
        }
        item {
            Text("Android pairings", style = MaterialTheme.typography.titleLarge)
            Text("Shows paired names and Android accessory links. An A2DP or headset link cannot verify which " +
                "phone the factory system uses for calls or music.")
            if (!bluetooth) {
                Text("Android Bluetooth radio unavailable. Check the factory panel.")
            } else if (Build.VERSION.SDK_INT >= 31 && !context.canReadPairs()) {
                Text("Nearby devices access is optional. Names stay on this screen.")
                OutlinedButton(onClick = {
                    cockpit.phoneSetup { permissions.launch(Manifest.permission.BLUETOOTH_CONNECT) }
                }) { Text("Allow nearby devices") }
            } else {
                OutlinedButton(onClick = {
                    cockpit.phoneSetup {
                        status = null
                        inspecting = !inspecting
                    }
                }) { Text(if (inspecting) "Hide devices" else "Check paired devices") }
            }
            if (inspecting) Text(status?.message ?: "Checking Bluetooth…", color = MaterialTheme.colorScheme.primary)
        }
        if (inspecting && context.canReadPairs()) items(status?.devices.orEmpty()) { item ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Text("A2DP output · " + item.music)
                    Text("Headset · " + item.headset)
                }
            }
        }
        item {
            Text("Manage Android permissions for all drivers in app settings.")
            TextButton(onClick = { cockpit.phoneDestination(PhoneDestination.Permissions) }) {
                Text("Open app settings")
            }
        }
    }
}
