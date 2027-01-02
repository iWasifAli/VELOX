package work.velox.launcher.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.withContext

internal fun canSubmit(approved: Boolean, focused: Boolean, authorized: Boolean, permitted: Boolean, guiding: Boolean) =
    approved && focused && authorized && permitted && !guiding

internal class PrivateInstaller(
    private val app: Context,
    private val client: PanelUpdates,
    private val prefs: SharedPreferences,
    private val report: (String) -> Unit,
    private val ui: MutableStateFlow<UpdateUi>,
    private val allowUnattended: Boolean
) {
    private val installer get() = app.packageManager.packageInstaller
    private val action = "${app.packageName}.INSTALL_RESULT"
    val submitting = MutableStateFlow(prefs.contains("session"))
    val waiting = MutableStateFlow(submitting.value)
    val busy get() = submitting.value
    var confirm: ((Intent) -> Boolean)? = null

    // An OEM can dismiss Android's confirmation without delivering an abort.
    // Only consider the session ID persisted by this installer.
    fun reconcile(): Int? {
        // While copying, this process still owns the session and its cleanup.
        if (!waiting.value) return null
        val id = prefs.getInt("session", -1)
        if (id < 0) return null
        val info = try { installer.getSessionInfo(id) } catch (_: RuntimeException) { return null }
        if (info == null || info.installerPackageName != app.packageName ||
            info.appPackageName?.let { it != app.packageName } == true) {
            finished("Android closed the installation. Check for updates again.")
            return null
        }
        return id
    }

    fun cancelPending(allowed: () -> Boolean) {
        if (!waiting.value || !allowed()) return
        val id = reconcile() ?: return
        if (allowed()) abandon(id, "Installation cancelled.")
    }

    private fun abandon(id: Int, message: String? = null) {
        try {
            installer.abandonSession(id)
        } catch (_: RuntimeException) {
            waiting.value = true
            reconcile()
            if (busy) report("Android could not cancel the installation. Check again shortly.")
            return
        }
        finished(message)
    }

    private fun finished(message: String?, success: Boolean = false) {
        val editor = prefs.edit().remove("session")
        if (!success) editor.remove("submittedVersion")
        editor.apply()
        waiting.value = false
        submitting.value = false
        message?.let(report)
    }

    private fun notReady(offer: UpdateOffer, result: UpdateStatus) {
        val ready = UpdateStatus.Downloaded(offer)
        val reason = when (result) {
            is UpdateStatus.Downloaded -> UpdateStatus.OfferChanged
            is UpdateStatus.Available -> if (result.offer == offer) result else UpdateStatus.OfferChanged
            is UpdateStatus.StorageLow -> if (result.offer == offer) result else UpdateStatus.OfferChanged
            else -> result
        }
        val previous = ui.getAndUpdate { if (it.result == ready) it.copy(result = reason) else it }
        if (previous.result == ready) report(reason.description())
    }

    suspend fun submit(offer: UpdateOffer, allowed: () -> Boolean) {
        if (busy || !allowed()) return
        submitting.value = true
        var submitted = false
        var id = -1
        try {
            report("Verifying staged package…")
            val checked = client.check()
            if (checked != UpdateStatus.Downloaded(offer)) {
                notReady(offer, checked)
                return
            }
            withContext(Dispatchers.IO) {
                val file = app.cacheDir.resolve("updates/velox.apk")
                if (!offer.hasInstallSpace(file.parentFile!!.usableSpace)) {
                    notReady(offer, UpdateStatus.StorageLow(offer))
                    return@withContext
                }
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                params.setSize(offer.apkSizeBytes)
                if (Build.VERSION.SDK_INT >= 31 && allowUnattended) {
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                id = installer.createSession(params)
                // Persist ownership before the long copy. This is not approval to install.
                if (!prefs.edit().putInt("session", id).remove("submittedVersion").commit()) {
                    throw IOException("Could not save installer session")
                }
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, offer.apkSizeBytes).use { target ->
                        // Cache eviction or replacement can race the earlier signed check.
                        val verified = try {
                            file.verifiedCopy(offer) { bytes, count ->
                                ensureActive()
                                target.write(bytes, 0, count)
                            }
                        } catch (_: FileNotFoundException) {
                            false
                        } catch (_: IllegalArgumentException) {
                            false // The source exceeded the advertised size.
                        }
                        if (!verified) {
                            notReady(offer, UpdateStatus.Rejected)
                            return@withContext
                        }
                        session.fsync(target)
                    }
                    // Never commit on stale eligibility, even if every byte was valid.
                    val latest = client.latest()
                    if (latest != UpdateStatus.Available(offer)) {
                        notReady(offer, latest)
                        return@withContext
                    }
                    val target = Intent(app, InstallReceiver::class.java).setAction(action)
                    val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    val callback = PendingIntent.getBroadcast(
                        app, id, target, PendingIntent.FLAG_UPDATE_CURRENT or mutable
                    )
                    if (!prefs.edit().putLong("submittedVersion", offer.versionCode).commit()) {
                        throw IOException("Could not save installer version")
                    }
                    withContext(Dispatchers.Main.immediate) commit@{
                        if (!allowed()) {
                            report("Reopen Updates to confirm installation.")
                            return@commit
                        }
                        session.commit(callback.intentSender)
                        submitted = true
                        waiting.value = true
                        report("Waiting for Android to complete installation.")
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            if (!submitted) report("Installation deferred. Confirm the update again.")
            throw cancelled
        } catch (failure: IOException) {
            if (failure.outOfSpace()) {
                notReady(offer, UpdateStatus.StorageLow(offer))
            } else report("Could not prepare the package. Check storage and retry.")
        } catch (_: RuntimeException) {
            report("Android could not accept the package. Check again.")
        } finally {
            if (!submitted) {
                if (id >= 0) abandon(id) else submitting.value = false
            }
        }
    }

    @Suppress("DEPRECATION")
    fun receive(intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (!waiting.value || id < 0 || id != prefs.getInt("session", -1) || intent.action != action) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val request = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (request != null && confirm?.invoke(request) == true) return
                return abandon(id, "Approval deferred. Return to Settings to retry.")
            }
            PackageInstaller.STATUS_SUCCESS -> "Android finished. Check the installed version on restart."
            PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation cancelled."
            PackageInstaller.STATUS_FAILURE_STORAGE, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_INVALID, PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                val rejection = when (status) {
                    PackageInstaller.STATUS_FAILURE_INVALID -> UpdateStatus.Rejected
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> UpdateStatus.PackageConflict
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> UpdateStatus.Incompatible
                    else -> null // StorageLow also needs the matching offer.
                }
                val current = ui.value.result
                val offer = (current as? UpdateStatus.Downloaded)?.offer
                if (offer != null && offer.versionCode == prefs.getLong("submittedVersion", -1L)) {
                    notReady(offer, rejection ?: UpdateStatus.StorageLow(offer))
                }
                // After a process restart there may only be a persisted session.
                if (current == null) rejection?.description() ?: STORAGE_LOW_MESSAGE else null
            }
            else -> "Android declined the update. Check permissions and retry."
        }
        finished(message, status == PackageInstaller.STATUS_SUCCESS)
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PanelUpdater.get(context).installer.receive(intent)
    }
}
