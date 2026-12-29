package work.velox.launcher.compatibility

import android.Manifest
import android.app.ActivityManager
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.Screen
import work.velox.launcher.Page
import work.velox.launcher.calls.PhoneBridge

private inline fun <T> probe(action: () -> T): T? =
    try { action() } catch (_: RuntimeException) { null }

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
        phones = PhoneStatus(when {
            !PhoneBridge(context).supported -> Access.Unknown
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED ->
                Access.Permission
            else -> Access.Handoff
        })
    ), system)
}

@Composable
fun PanelCheck(screen: Screen, cockpit: Cockpit) {
    val context = LocalContext.current
    var check by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Inspection?>(null) }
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
        if (cockpit.owner != null) item {
            OutlinedButton(onClick = { cockpit.open(Page.Phone) }) { Text("Phone and Bluetooth") }
        }
        items(facts.report(screen.preciseLocation, screen.motion.speedMps != null, screen.motion.stationary)) {
            Column {
                Text("${it.name} · ${it.access.label}", color = MaterialTheme.colorScheme.primary)
                Text(it.detail)
            }
        }
    }
}
