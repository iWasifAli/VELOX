package work.velox.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Query Home separately on exit. The apps grid may still be loading, or an OEM update
// may have replaced its launcher since the last resume.
@Suppress("DEPRECATION")
internal fun Context.launchTargets(category: String, navigators: Set<String> = emptySet()): List<AppLink> {
    val pm = packageManager
    val query = Intent(Intent.ACTION_MAIN).addCategory(category)
    val entries = try { pm.queryIntentActivities(query, 0) } catch (_: RuntimeException) { return emptyList() }
    return entries.mapNotNull { info ->
        val a = info.activityInfo ?: return@mapNotNull null
        val app = a.applicationInfo ?: return@mapNotNull null
        if (!a.exported || !a.enabled || !app.enabled || a.packageName == packageName ||
            a.packageName.isNullOrBlank() || a.name.isNullOrBlank()) return@mapNotNull null
        val title = try { info.loadLabel(pm)?.toString() } catch (_: RuntimeException) { null }
        AppLink(ComponentName(a.packageName, a.name).flattenToString(), title ?: a.packageName,
            category == Intent.CATEGORY_HOME, app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            a.packageName in navigators)
    }
}

private fun Activity.returnToFactory(home: AppLink): Boolean {
    val component = ComponentName.unflattenFromString(home.component) ?: return false
    if (!home.home || !home.system || component.packageName == packageName) return false
    return try {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
        true
    } catch (_: RuntimeException) { false }
}

internal fun MainActivity.canReturnToFactory(epoch: Long) =
    epoch == focusEpoch && hasWindowFocus() && !isFinishing && !isDestroyed &&
        lifecycle.currentState == Lifecycle.State.RESUMED

// Keep the lookup and chooser above both header layouts. The chooser takes window
// focus and can itself cause the compact route header to become a regular header.
@Composable
internal fun factoryExitAction(): () -> Unit {
    val activity = LocalActivity.current as? MainActivity ?: return {}
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf<List<AppLink>?>(null) }
    var blocked by remember { mutableStateOf(false) }
    val exit: () -> Unit = {
        if (!checking) {
            val epoch = activity.focusEpoch
            checking = true
            scope.launch {
                val homes = withContext(Dispatchers.IO) {
                    activity.launchTargets(Intent.CATEGORY_HOME).filter { it.system }.distinctBy { it.component }
                }
                checking = false
                if (!activity.canReturnToFactory(epoch)) return@launch
                val only = homes.singleOrNull()
                if (only != null && activity.returnToFactory(only)) return@launch
                blocked = only != null
                choices = homes
            }
        }
    }
    val homes = choices ?: return exit
    AlertDialog(
        onDismissRequest = { choices = null },
        title = { Text("Exit VELOX") },
        text = {
            LazyColumn {
                item {
                    Text(when {
                        blocked -> "This panel blocked the request. Try another Home or close VELOX."
                        homes.isEmpty() -> "No factory launcher is visible. Closing may reopen VELOX if it is your default Home."
                        else -> "Choose a factory Home for this session."
                    })
                }
                items(homes) { home ->
                    TextButton(onClick = { blocked = !activity.returnToFactory(home) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(home.title) }
                }
                item {
                    TextButton(onClick = {
                        try {
                            activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                            choices = null
                        } catch (_: RuntimeException) { blocked = true }
                    }) { Text("Android Home settings") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { activity.finish() }) { Text("Close VELOX") } },
        dismissButton = { TextButton(onClick = { choices = null }) { Text("Cancel") } }
    )
    return exit
}

@Composable
internal fun FactoryExit(compact: Boolean, exit: () -> Unit) {
    TextButton(
        modifier = (if (compact) Modifier.width(54.dp) else Modifier).heightIn(min = 48.dp)
            .semantics { contentDescription = "Exit to factory Home" },
        contentPadding = PaddingValues(horizontal = if (compact) 0.dp else 12.dp),
        onClick = exit
    ) {
        if (!compact) {
            LineIcon("M10 4H5V20H10M9 12H21M16 7L21 12L16 17", 19.dp, MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(8.dp))
        }
        Text("Exit", maxLines = 1)
    }
}
