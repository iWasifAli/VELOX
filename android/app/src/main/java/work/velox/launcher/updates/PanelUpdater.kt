package work.velox.launcher.updates

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.velox.launcher.BuildConfig

internal data class UpdatePolicy(
    val automatic: Boolean = true,
    val unmetered: Boolean = false,
    val paused: Boolean = false
) {
    fun mayDownload(manual: Boolean, metered: Boolean) =
        !paused && (manual || automatic) && (!unmetered || !metered)
}

internal data class UpdateUi(
    val policy: UpdatePolicy,
    val checkedAt: Long,
    val message: String,
    val result: UpdateStatus? = null,
    val busy: Boolean = false,
    val progress: Int? = null
)

internal enum class UpdateChannel { Disabled, Stable, Preview }

internal fun resolveUpdateChannel(
    debug: Boolean,
    parkedPreview: Boolean,
    publicKeyB64: String,
    signerSha256: String
): UpdateChannel = when {
    debug -> UpdateChannel.Disabled
    parkedPreview -> UpdateChannel.Preview
    publicKeyB64.isNotBlank() && signerSha256.isNotBlank() -> UpdateChannel.Stable
    else -> UpdateChannel.Disabled
}

private val channel get() = resolveUpdateChannel(
    BuildConfig.DEBUG, BuildConfig.PARKED_PREVIEW,
    BuildConfig.UPDATE_PUBLIC_KEY_B64, BuildConfig.ANDROID_SIGNER_SHA256
)
private val configured get() = channel != UpdateChannel.Disabled

object PanelUpdater {
    private var instance: UpdateController? = null

    @Synchronized
    internal fun get(context: Context): UpdateController =
        instance ?: UpdateController(context.applicationContext).also { instance = it }

    fun start(context: Context) {
        if (configured) get(context).start()
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!configured) return Result.success()
        val retry = PanelUpdater.get(applicationContext).refresh(automatic = true)
        return if (retry && runAttemptCount < 3) Result.retry() else Result.success()
    }
}

internal class PolicyChange : CancellationException()

// KEEP may drop an enqueue while the one-time worker is still unwinding.
// Decide whether to retry in the caller, outside the cancelled transfer job.
internal suspend fun retryAfterPolicyChange(
    automatic: Boolean, current: () -> UpdatePolicy, transfer: suspend () -> Boolean
): Boolean = try {
    transfer()
} catch (_: PolicyChange) {
    currentCoroutineContext().ensureActive()
    val policy = current()
    automatic && policy.automatic && !policy.paused
}

internal class UpdateController(
    private val app: Context,
    private val client: PanelUpdates? = when (channel) {
        UpdateChannel.Preview -> PanelUpdates.createPreview(app)
        UpdateChannel.Stable -> PanelUpdates.create(
            app, BuildConfig.UPDATE_REPOSITORY, BuildConfig.UPDATE_PUBLIC_KEY_B64, BuildConfig.ANDROID_SIGNER_SHA256
        )
        UpdateChannel.Disabled -> null
    }
) {
    private val prefs = app.getSharedPreferences("stable_updates", Context.MODE_PRIVATE)
    private val network = app.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: Job? = null
    private val installed = prefs.getLong("submittedVersion", -1L) == BuildConfig.VERSION_CODE.toLong()
    init {
        if (installed) prefs.edit().remove("submittedVersion").remove("session").remove("message").apply()
    }
    private var started = false
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val ui = MutableStateFlow(UpdateUi(
        UpdatePolicy(
            prefs.getBoolean("automatic", true), prefs.getBoolean("unmetered", false),
            prefs.getBoolean("paused", false)
        ),
        prefs.getLong("checked", 0),
        when {
            client == null -> "This build has no configured update channel."
            installed ->
                "Update installed. Running version ${BuildConfig.VERSION_NAME}."
            else -> prefs.getString("message", null) ?: "No update check yet."
        },
        if (client == null) UpdateStatus.Disabled else null
    ))
    val installer = PrivateInstaller(
        app, client ?: PanelUpdates.disabled(app), prefs, ::report, ui, allowUnattended = channel == UpdateChannel.Stable
    )
    init {
        installer.reconcile()
    }

    fun start() {
        if (started) return
        started = true
        schedule()
        try {
            network?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var previous: Pair<Network, Boolean>? = null

                override fun onLost(network: Network) {
                    if (network == previous?.first) previous = null
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        previous = null
                        return
                    }
                    val current = network to caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    if (current == previous) return
                    previous = current
                    scope.launch {
                        if (ui.value.policy.unmetered && !current.second && ui.value.progress != null) {
                            active?.cancel(PolicyChange())
                            report("Waiting for an unmetered connection.")
                        }
                        enqueue()
                    }
                }
            })
        } catch (_: RuntimeException) {
            // WorkManager can still observe connectivity constraints when callbacks are unavailable.
        }
    }

    private fun enqueue() {
        val policy = ui.value.policy
        if (!policy.automatic || policy.paused) return
        WorkManager.getInstance(app).enqueueUniqueWork(
            "stable-check", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(constraints).build()
        )
    }

    private fun schedule() {
        val manager = WorkManager.getInstance(app)
        val policy = ui.value.policy
        if (!policy.automatic || policy.paused) {
            manager.cancelUniqueWork("stable-check")
            manager.cancelUniqueWork("stable-periodic")
            return
        }
        manager.enqueueUniquePeriodicWork(
            "stable-periodic", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
                .setInitialDelay(12, TimeUnit.HOURS).setConstraints(constraints).build()
        )
        enqueue()
    }

    fun policy(value: UpdatePolicy) {
        ui.update { it.copy(policy = value) }
        active?.cancel(PolicyChange())
        prefs.edit().putBoolean("automatic", value.automatic).putBoolean("unmetered", value.unmetered)
            .putBoolean("paused", value.paused).apply()
        report(when {
            value.paused -> "Downloads paused. Resume restarts the transfer."
            !value.automatic -> "Automatic checks off. Manual checks remain available."
            else -> "Waiting for a connection."
        })
        schedule()
    }

    // After process death a paused manual transfer has no reviewed offer. Check only.
    fun manual(expected: UpdateOffer? = null) {
        scope.launch { refresh(automatic = false, expected = expected) }
    }

    suspend fun refresh(automatic: Boolean, expected: UpdateOffer? = null) =
        retryAfterPolicyChange(automatic, { ui.value.policy }) { transfer(automatic, expected) }

    private suspend fun transfer(automatic: Boolean, expected: UpdateOffer?) = withContext(Dispatchers.Main.immediate) {
        // A paused download may still own the partial file. Wait for its cleanup
        // before checking the current policy or starting another request.
        active?.takeIf { it.isCancelled }?.join()
        val policy = ui.value.policy
        if (active != null) return@withContext automatic
        installer.reconcile()
        if (client == null || installer.busy ||
            (automatic && (!policy.automatic || policy.paused))) return@withContext false
        active = coroutineContext.job
        ui.update { it.copy(busy = true, message = "Checking signed release…") }
        try {
            val checked = client.check()
            val now = System.currentTimeMillis()
            prefs.edit().putLong("checked", now).apply()
            ui.update { it.copy(result = checked, checkedAt = now) }
            if ((automatic || expected != null) && checked is UpdateStatus.Available && !policy.paused) {
                if (expected != null && checked.offer != expected) {
                    report("Update changed. Review the new version before downloading.")
                    return@withContext false
                }
                if (!policy.mayDownload(!automatic, metered())) {
                    report("Update available. Waiting for an unmetered connection.")
                    return@withContext false
                }
                ui.update { it.copy(progress = 0, message = "Downloading update…") }
                val result = client.download(checked.offer, beforeTransfer = {
                    if (policy.unmetered && metered()) throw MeteredNetwork()
                }) { bytes, total ->
                    val percent = (bytes * 100 / total).toInt()
                    if (ui.value.progress != percent) {
                        if (policy.unmetered && metered()) throw MeteredNetwork()
                        ui.update { it.copy(progress = percent) }
                    }
                }
                ui.update { it.copy(result = result) }
            }
            val result = ui.value.result
            report(result.description())
            result == UpdateStatus.Unavailable || result is UpdateStatus.Interrupted
        } catch (_: MeteredNetwork) {
            report("Waiting for an unmetered connection.")
            false
        } catch (e: CancellationException) {
            if (e !is PolicyChange && ui.value.policy == policy) report("Transfer interrupted. Retry when connected.")
            throw e
        } finally {
            ui.update { it.copy(busy = false, progress = null) }
            active = null
        }
    }

    private class MeteredNetwork : RuntimeException()

    private fun metered() = try {
        network?.isActiveNetworkMetered != false
    } catch (_: SecurityException) {
        true
    }

    private fun report(text: String) {
        prefs.edit().putString("message", text).apply()
        ui.update { it.copy(message = text) }
    }
}

internal const val STORAGE_LOW_MESSAGE = "Free some panel storage and retry."

internal fun UpdateStatus?.description(): String = when (this) {
    UpdateStatus.UpToDate -> "The current version is installed."
    UpdateStatus.Incompatible -> "This release does not support this panel."
    UpdateStatus.PackageConflict -> "Android reported a package conflict. Check the installed app and version."
    UpdateStatus.Unavailable -> "Could not complete the check or transfer. Retry when connected."
    is UpdateStatus.Interrupted -> "Download interrupted. Check for updates or retry. The installed app is unchanged."
    UpdateStatus.Rejected -> "Verification failed. The current app is unchanged."
    is UpdateStatus.StorageLow -> STORAGE_LOW_MESSAGE
    UpdateStatus.OfferChanged -> "The release changed. Check again."
    is UpdateStatus.Available -> "A signed update is available."
    is UpdateStatus.Downloaded -> "Update verified. Installation may restart VELOX."
    else -> "Updates unavailable."
}
