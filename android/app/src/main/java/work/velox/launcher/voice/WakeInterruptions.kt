package work.velox.launcher.voice

import android.Manifest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

// Install and remove on Main. An already queued event belongs only to this wake
// session. Never read phone extras, grant access or retry listening from an event.
internal fun Application.watchWakeInterruptions(audio: AudioManager, interrupt: () -> Unit): () -> Unit {
    check(checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
    var armed = true
    fun stop() {
        if (armed) {
            armed = false
            interrupt()
        }
    }
    // Only protected system actions. Telephony can send from a privileged UID
    // other than the system UID. Even a call that has just ended invalidates wake.
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED ||
                intent.action == Intent.ACTION_SCREEN_OFF) stop()
        }
    }
    val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED).apply {
        addAction(Intent.ACTION_SCREEN_OFF)
    }
    ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    val removeMode = try {
        if (Build.VERSION.SDK_INT >= 31) watchMode(audio, ::stop) else null
    } catch (error: Throwable) {
        armed = false
        runCatching { unregisterReceiver(receiver) }
        throw error
    }
    return {
        armed = false
        runCatching { unregisterReceiver(receiver) }
        runCatching { removeMode?.invoke() }
    }
}

@RequiresApi(31)
private fun Application.watchMode(audio: AudioManager, interrupt: () -> Unit): () -> Unit {
    val listener = AudioManager.OnModeChangedListener { if (it != AudioManager.MODE_NORMAL) interrupt() }
    audio.addOnModeChangedListener(mainExecutor, listener)
    return { audio.removeOnModeChangedListener(listener) }
}

// This callback observes only our own recorder. A call or another higher-priority
// capture can silence it without changing the telephony state on Android 10/11.
@RequiresApi(29)
internal fun Application.watchWakeInput(input: AudioRecord, interrupt: () -> Unit): () -> Unit {
    var attached = true
    val listener = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            if (attached && configs.singleOrNull()?.isClientSilenced != false) interrupt()
        }
    }
    input.registerAudioRecordingCallback(mainExecutor, listener)
    return {
        attached = false
        runCatching { input.unregisterAudioRecordingCallback(listener) }
    }
}
