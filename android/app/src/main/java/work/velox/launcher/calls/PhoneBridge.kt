package work.velox.launcher.calls

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager

internal inline fun <T> available(block: () -> T): T? =
    try { block() } catch (_: RuntimeException) { null }

internal fun Context.granted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal enum class PhoneDestination {
    Dialer, Bluetooth, Permissions;

    fun intent(context: Context): Intent = when (this) {
        Dialer -> Intent(Intent.ACTION_DIAL)
        Bluetooth -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        Permissions -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null))
    }
}

internal class PhoneBridge(private val context: Context) {
    private val telecom = available { context.getSystemService(TelecomManager::class.java) }
    val supported = telecom != null && available {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= 33) pm.hasSystemFeature(PackageManager.FEATURE_TELECOM)
        else pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) ||
            pm.hasSystemFeature(PackageManager.FEATURE_CONNECTION_SERVICE)
    } == true

    fun access(driver: String?, unlocked: Boolean, foreground: Boolean, optedIn: Boolean) = PhoneAccess(
        driver, unlocked, foreground, optedIn, supported,
        supported && context.granted(Manifest.permission.READ_PHONE_STATE)
    )

    @SuppressLint("MissingPermission")
    private fun managed(access: PhoneAccess): Boolean? =
        if (access.observe) available { telecom?.isInManagedCall } else null

    // Covers self-managed calls too. An unobservable service cannot authorize wake listening.
    @SuppressLint("MissingPermission")
    fun idle(access: PhoneAccess) = access.observe && available { telecom?.isInCall } == false

    fun sample(mode: Int?, access: PhoneAccess): PhoneState {
        val hint = when {
            Build.VERSION.SDK_INT >= 33 && mode == AudioManager.MODE_CALL_REDIRECT -> AudioHint.Call
            Build.VERSION.SDK_INT >= 33 && mode == AudioManager.MODE_COMMUNICATION_REDIRECT -> AudioHint.Communication
            Build.VERSION.SDK_INT >= 30 && mode == AudioManager.MODE_CALL_SCREENING -> AudioHint.Communication
            else -> when (mode) {
                AudioManager.MODE_NORMAL -> AudioHint.Normal
                AudioManager.MODE_RINGTONE -> AudioHint.Ringtone
                AudioManager.MODE_IN_CALL -> AudioHint.Call
                AudioManager.MODE_IN_COMMUNICATION -> AudioHint.Communication
                else -> AudioHint.Unavailable
            }
        }
        val managed = managed(access)
        return PhoneState(hint, managed == true, observed = managed != null)
    }

    // The system dialer owns the controls. A return from this call confirms only the request.
    @SuppressLint("MissingPermission")
    fun handoff(access: PhoneAccess, visible: Boolean): Boolean {
        val service = telecom ?: return false
        if (!visible || !access.openCall(managed(access) == true, visible)) return false
        return available { service.showInCallScreen(false) } != null
    }
}
