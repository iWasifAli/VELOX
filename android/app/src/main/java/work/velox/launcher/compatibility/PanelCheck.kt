package work.velox.launcher.compatibility

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.velox.launcher.BuildConfig
import work.velox.launcher.Cockpit
import work.velox.launcher.Screen
import work.velox.launcher.Page
import work.velox.launcher.calls.PhoneBridge
import work.velox.launcher.calls.canReadPairs

private inline fun <T> probe(action: () -> T): T? =
    try { action() } catch (_: RuntimeException) { null }

private data class Inspection(val facts: PanelFacts, val system: String)

@SuppressLint("MissingPermission")
private fun pairedAccess(context: Context): Access {
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) return Access.Unknown
    if (!context.canReadPairs()) return Access.Permission
    return when (probe { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled }) {
        true -> Access.ReadOnly
        false -> Access.Offline
        null -> Access.Unknown
    }
}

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
        parkedPreview = BuildConfig.PARKED_PREVIEW,
        home = !BuildConfig.PARKED_PREVIEW && resolves(Intent(Settings.ACTION_HOME_SETTINGS)),
        mapApp = resolves(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS)),
        bluetoothSettings = resolves(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)),
        dialer = resolves(Intent(Intent.ACTION_DIAL)),
        volumeFixed = probe { context.getSystemService(AudioManager::class.java)?.isVolumeFixed },
        gps = probe { gps?.takeIf { LocationManager.GPS_PROVIDER in it.allProviders }
            ?.isProviderEnabled(LocationManager.GPS_PROVIDER) },
        localSpeech = probe { work.velox.launcher.voice.speechPack(context).isDirectory ||
            Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context) },
        microphone = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        installer = if (BuildConfig.PARKED_PREVIEW) null else probe { pm.canRequestPackageInstalls() },
        pairedAccess = pairedAccess(context),
        phones = PhoneStatus(when {
            !PhoneBridge(context).supported -> Access.Unknown
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED ->
                Access.Permission
            else -> Access.Handoff
        })
    ), system)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Introduction(screen: Screen, cockpit: Cockpit) {
    Text("Welcome to VELOX", style = MaterialTheme.typography.headlineSmall)
    Text("Start offline. Sign-in and AI are optional. Always follow the vehicle instruments.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { cockpit.finishWelcome(settings = false) }) { Text("Use dashboard") }
        OutlinedButton(onClick = { cockpit.finishWelcome(settings = true) }) { Text("Skip to Settings") }
    }
    Text("Both choices finish setup. Reopen it in Settings → Welcome and setup.",
        style = MaterialTheme.typography.bodySmall)
    Text("Make it yours", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (right in listOf(false, true)) {
            FilterChip(selected = screen.layout.rightDriver == right,
                onClick = { if (cockpit.welcomeAllowed()) cockpit.save { it.copy(rightDriver = right) } },
                label = { Text(if (right) "Driver on right" else "Driver on left") },
                modifier = Modifier.heightIn(min = 48.dp))
        }
        for (miles in listOf(false, true)) {
            FilterChip(selected = screen.layout.miles == miles,
                onClick = { if (cockpit.welcomeAllowed()) cockpit.save { it.copy(miles = miles) } },
                label = { Text(if (miles) "mph" else "km/h") }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { cockpit.open(Page.Appearance) }) { Text("Appearance") }
        OutlinedButton(onClick = { cockpit.open(Page.Garage) }) { Text("My garage") }
        OutlinedButton(onClick = { cockpit.open(Page.Account) }) { Text("Link driver account") }
        OutlinedButton(onClick = { cockpit.open(Page.Assistant) }) { Text("Voice providers") }
    }
}

@Composable
fun PanelCheck(screen: Screen, cockpit: Cockpit) {
    val setup = screen.page == Page.Welcome
    if (setup && !cockpit.welcomeAllowed()) return
    val context = LocalContext.current
    var check by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Inspection?>(null) }
    var busy by remember { mutableStateOf(true) }
    val audio by cockpit.tuning.state.collectAsState()
    LaunchedEffect(check, context) {
        busy = true
        result = null
        result = withContext(Dispatchers.IO) { probe { inspect(context) } }
        busy = false
    }
    val snapshot = result
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = setup && maxWidth >= 690.dp
        Row(Modifier.fillMaxSize()) {
            if (split) {
                Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState()).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Introduction(screen, cockpit)
                }
                VerticalDivider()
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (setup && !split) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Introduction(screen, cockpit) }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Panel check", style = MaterialTheme.typography.headlineSmall)
                        Text(if (BuildConfig.PARKED_PREVIEW) "Parked test only. Keep the factory launcher and safety controls available."
                            else "Unverified panel. Before changing Home, check the factory camera and warnings while parked.")
                        Text(when {
                            busy -> "Checking this panel…"
                            snapshot != null -> snapshot.system
                            else -> "Panel details unavailable. Use factory controls or try again."
                        })
                        Button(enabled = !busy, onClick = { cockpit.parked { check++ } }) { Text("Recheck this panel") }
                    }
                }
                if (cockpit.owner != null) item {
                    OutlinedButton(onClick = { cockpit.open(Page.Phone) }) { Text("Phone and Bluetooth") }
                }
                if (snapshot != null) items(snapshot.facts.report(
                    screen.preciseLocation, screen.motion.speedMps != null, screen.motion.stationary,
                    tuningReady = cockpit.music.screen.value.local && audio.attached && audio.levels.isNotEmpty(),
                    driver = cockpit.owner != null
                )) {
                    Column {
                        Text("${it.name} · ${it.access.label}", color = MaterialTheme.colorScheme.primary)
                        Text(it.detail)
                    }
                }
            }
        }
    }
}
