package work.velox.launcher.compatibility

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.Screen

private inline fun <T> probe(action: () -> T): T? =
    try { action() } catch (_: RuntimeException) { null }

@SuppressLint("MissingPermission")
private fun paired(context: Context): PhoneStatus {
    if (Build.VERSION.SDK_INT >= 31 &&
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) return PhoneStatus(Access.Permission)
    return try {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return PhoneStatus(Access.Unsupported)
        if (adapter.state != BluetoothAdapter.STATE_ON) return PhoneStatus(Access.Offline)
        // Never include hardware addresses. The public profile API reports aggregate
        // state, not which paired phone is assigned a particular role by the head unit.
        val names = adapter.bondedDevices.map {
            it.name?.replace(Regex("[\\p{Cc}\\p{Cf}]"), "")?.trim()?.take(64)
                ?.takeIf(String::isNotBlank) ?: "Unnamed device"
        }.sorted()
        fun connection(profile: Int) = connectionName(probe { adapter.getProfileConnectionState(profile) } ?: -1)
        PhoneStatus(Access.ReadOnly, names, connection(BluetoothProfile.A2DP), connection(BluetoothProfile.HEADSET))
    } catch (_: SecurityException) {
        PhoneStatus(Access.Permission)
    } catch (_: RuntimeException) {
        PhoneStatus(Access.Offline)
    }
}

private data class Inspection(val facts: PanelFacts, val system: String)

private fun inspect(context: Context): Inspection {
    val pm = context.packageManager
    fun resolves(intent: Intent) = probe { intent.resolveActivity(pm) != null } == true
    val gps = context.getSystemService(LocationManager::class.java)
    val am = context.getSystemService(ActivityManager::class.java)
    val memory = probe { ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }.totalMem } ?: 0L
    val memoryText = if (memory > 0) "${memory / 1_048_576} MiB RAM" else "RAM unknown"
    val gl = probe { am?.deviceConfigurationInfo?.glEsVersion } ?: "unknown"
    val metrics = context.resources.displayMetrics
    val display = "${metrics.widthPixels} × ${metrics.heightPixels} px"
    val system = listOf(
        "${Build.MANUFACTURER} ${Build.MODEL}", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Build ${Build.DISPLAY}", Build.SUPPORTED_ABIS.firstOrNull() ?: "ABI unknown",
        memoryText, display, "OpenGL ES $gl"
    ).joinToString("  ·  ")
    return Inspection(PanelFacts(
        home = resolves(Intent(Settings.ACTION_HOME_SETTINGS)),
        mapApp = resolves(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS)),
        bluetoothSettings = resolves(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)),
        dialer = resolves(Intent(Intent.ACTION_DIAL)),
        volumeFixed = probe { context.getSystemService(AudioManager::class.java)?.isVolumeFixed },
        gps = probe { gps?.takeIf { LocationManager.GPS_PROVIDER in it.allProviders }
            ?.isProviderEnabled(LocationManager.GPS_PROVIDER) },
        localSpeech = probe { Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context) },
        microphone = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        installer = probe { pm.canRequestPackageInstalls() },
        phones = paired(context)
    ), system)
}

@Composable
fun PanelCheck(screen: Screen, cockpit: Cockpit) {
    val context = LocalContext.current
    var check by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Inspection?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cockpit.notify(if (it) "Reopen Panel check while parked" else "Use Android Bluetooth settings")
    }
    LaunchedEffect(check, context) {
        result = null
        result = withContext(Dispatchers.IO) { inspect(context) }
    }
    val snapshot = result
    if (snapshot == null) {
        Text("Checking this panel…")
        return
    }
    val facts = snapshot.facts
    val phones = facts.phones
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Panel check", style = MaterialTheme.typography.headlineSmall)
            Text(snapshot.system)
            Text("Unverified panel · Local checks only. A detected setting cannot verify factory safety systems.")
            Button(onClick = { cockpit.parked { check++ } }) { Text("Recheck this panel") }
        }
        item {
            Text("Paired devices · ${phones.access.label}", color = MaterialTheme.colorScheme.primary)
            if (phones.access == Access.ReadOnly) {
                Text("At last check · Android A2DP ${phones.music} · Headset ${phones.calls}")
                Text("These profiles cannot verify which phone handles calls or music. Check the factory app.")
                if (phones.paired.isEmpty()) Text("No Android pairings found.")
            } else if (phones.access == Access.Permission && Build.VERSION.SDK_INT >= 31) {
                Text("Allow nearby devices to read paired names and profile status on this panel.")
                OutlinedButton(onClick = {
                    cockpit.parked { permission.launch(Manifest.permission.BLUETOOTH_CONNECT) }
                }) { Text("Allow nearby devices") }
            } else {
                Text("Android cannot read pairings. Check the radio and the factory Bluetooth app.")
            }
        }
        items(phones.paired) { Text(it) }
        item {
            OutlinedButton(onClick = { cockpit.settings(false) }) { Text("Open Bluetooth settings") }
            if (facts.dialer) {
                OutlinedButton(onClick = { cockpit.openDialer() }) { Text("Open phone app") }
            }
        }
        items(facts.report(screen.preciseLocation, screen.motion.speedMps != null, screen.motion.stationary)) {
            Column {
                Text("${it.name} · ${it.access.label}", color = MaterialTheme.colorScheme.primary)
                Text(it.detail)
            }
        }
    }
}
