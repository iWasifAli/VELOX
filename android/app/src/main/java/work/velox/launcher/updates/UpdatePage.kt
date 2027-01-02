package work.velox.launcher.updates

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import work.velox.launcher.BuildConfig
import work.velox.launcher.Cockpit

@Composable
fun UpdatePage(cockpit: Cockpit) {
    val activity = LocalActivity.current ?: return
    val updater = remember(activity) { PanelUpdater.get(activity) }
    val state by updater.ui.collectAsStateWithLifecycle()
    val installer = updater.installer
    val submitting by installer.submitting.collectAsStateWithLifecycle()
    val waiting by installer.waiting.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        installer.reconcile()
    }
    androidx.compose.runtime.LaunchedEffect(waiting) {
        while (waiting) {
            kotlinx.coroutines.delay(5000)
            installer.reconcile()
        }
    }
    val scope = rememberCoroutineScope()
    val policy = state.policy
    val result = state.result
    val offer = when (result) {
        is UpdateStatus.Available -> result.offer
        is UpdateStatus.StorageLow -> result.offer
        is UpdateStatus.Interrupted -> result.offer
        is UpdateStatus.Downloaded -> result.offer
        else -> null
    }
    val installable = (result as? UpdateStatus.Downloaded)?.offer
    var approved by remember(installable) { mutableStateOf(false) }
    fun permitted() = try {
        activity.packageManager.canRequestPackageInstalls()
    } catch (_: SecurityException) {
        false
    }
    fun safe(requirePermission: Boolean = true) = canSubmit(
        approved, activity.hasWindowFocus() && !activity.isFinishing,
        cockpit.updateAllowed(), !requirePermission || permitted(), guiding = cockpit.navigation.active != null
    )
    fun open(intent: Intent) = try {
        activity.startActivity(intent)
        true
    } catch (_: RuntimeException) {
        cockpit.notify("This action is unavailable on this panel")
        false
    }
    DisposableEffect(installer, installable) {
        installer.confirm = { request -> safe() && open(request) }
        onDispose { installer.confirm = null }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Software updates", style = MaterialTheme.typography.headlineSmall)
        Text("Installed  ·  VELOX ${BuildConfig.VERSION_NAME}")
        if (state.checkedAt > 0) {
            val date = DateUtils.formatDateTime(
                activity, state.checkedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME
            )
            Text("Last check  ·  $date")
        }
        Text(state.message, color = MaterialTheme.colorScheme.primary)
        if (result == UpdateStatus.Disabled) return@Column
        if (waiting) {
            OutlinedButton(onClick = {
                installer.cancelPending { cockpit.updateAllowed() && activity.hasWindowFocus() }
            }) { Text("Cancel pending installation") }
        }
        state.progress?.let { percent ->
            LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text("$percent% downloaded")
        }
        if (offer != null) {
            Text("VELOX ${offer.versionName}  ·  ${(offer.apkSizeBytes + 1_048_575) / 1_048_576} MiB")
            OutlinedButton(enabled = !submitting, onClick = {
                cockpit.edit { open(Intent(Intent.ACTION_VIEW, Uri.parse(offer.releaseNotesUrl))) }
            }) { Text("Release notes") }
        }
        if (result is UpdateStatus.Downloaded && cockpit.navigation.active != null) {
            Text("End route guidance before approving or installing this update.")
        } else if (result is UpdateStatus.Downloaded && !state.busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(approved, { value -> cockpit.edit { approved = value } }, enabled = !submitting)
                Text("I approve restarting VELOX. No guidance, calls or factory warnings are active.")
            }
            if (!permitted()) {
                Text("Android requires permission to update VELOX. Return to Settings after approval.")
                Button(enabled = approved && !submitting, onClick = {
                    cockpit.edit {
                        if (safe(requirePermission = false)) {
                            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}")))
                        }
                    }
                }) { Text("Open Android approval") }
            } else {
                Button(enabled = approved && !submitting, onClick = {
                    cockpit.edit { scope.launch { installer.submit(result.offer) { safe() } } }
                }) { Text("Install verified update") }
            }
        }
        if ((result is UpdateStatus.Available || result is UpdateStatus.Interrupted) &&
            !policy.paused && !state.busy) {
            Button(enabled = !submitting, onClick = {
                cockpit.edit { updater.manual(offer) }
            }) { Text(if (result is UpdateStatus.Interrupted) "Retry download" else "Download update") }
        }
        OutlinedButton(enabled = !state.busy && !submitting, onClick = {
            cockpit.edit { updater.manual() }
        }) { Text("Check for updates") }
        if (state.progress != null || policy.paused) {
            OutlinedButton(enabled = !submitting, onClick = {
                cockpit.edit {
                    updater.policy(policy.copy(paused = !policy.paused))
                    if (policy.paused && !policy.automatic) updater.manual(offer)
                }
            }) { Text(if (policy.paused) "Resume download" else "Pause download") }
        }
        UpdateSwitch("Check and download automatically", policy.automatic, !submitting) { enabled ->
            cockpit.edit { updater.policy(policy.copy(automatic = enabled)) }
        }
        UpdateSwitch("Download on unmetered networks only", policy.unmetered, !submitting) { enabled ->
            cockpit.edit { updater.policy(policy.copy(unmetered = enabled)) }
        }
        Text("Downloads can use mobile data. Installation requires a fresh check and may restart the launcher.")
    }
}

@Composable
private fun UpdateSwitch(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, enabled = enabled)
    }
}
