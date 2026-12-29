package work.velox.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppLink(val component: String, val title: String, val home: Boolean, val system: Boolean,
    val navigator: Boolean = false)

class Panel(private val context: Application) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val gps = context.getSystemService(LocationManager::class.java)

    val locationGranted get() = granted(Manifest.permission.ACCESS_FINE_LOCATION)
    val microphoneGranted get() = granted(Manifest.permission.RECORD_AUDIO)
    val volume get() = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
    val maximum get() = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
    val muted get() = audio?.isStreamMute(AudioManager.STREAM_MUSIC) == true
    val playing get() = audio?.isMusicActive == true
    val voiceAvailable get() = Build.VERSION.SDK_INT >= 31 &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    internal val audioMode get() = try { audio?.mode } catch (_: RuntimeException) { null }
    internal var managedCall = false
    val busy get() = managedCall || audioMode != AudioManager.MODE_NORMAL

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun adjust(direction: Int): String {
        val manager = audio ?: return "Audio controls unavailable"
        if (manager.isVolumeFixed) return "Use the factory volume control"
        val before = volume
        val wasMuted = muted
        return try {
            manager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            when {
                before == volume && wasMuted == muted -> "Media volume unchanged"
                muted -> "Media muted"
                else -> "Media volume $volume / $maximum"
            }
        } catch (_: SecurityException) {
            "This panel controls media volume"
        }
    }

    fun sendMedia(code: Int): String {
        val manager = audio ?: return "Media keys unavailable"
        return try {
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            "Media key sent"
        } catch (_: SecurityException) {
            "Media keys unavailable"
        }
    }

    suspend fun applications(): List<AppLink> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val navigation = navigationPackages()
        listOf(Intent.CATEGORY_HOME, Intent.CATEGORY_LAUNCHER).flatMap { category ->
            val query = Intent(Intent.ACTION_MAIN).addCategory(category)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(query, 0).mapNotNull { info ->
                val a = info.activityInfo
                if (!a.exported || !a.enabled || a.packageName == context.packageName) null
                else AppLink(
                    ComponentName(a.packageName, a.name).flattenToString(),
                    info.loadLabel(pm).toString(),
                    category == Intent.CATEGORY_HOME,
                    a.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    category == Intent.CATEGORY_LAUNCHER && a.packageName in navigation
                )
            }
        }.distinctBy { it.component }.sortedWith(
            compareByDescending<AppLink> { it.home }.thenBy { it.title.lowercase() }
        )
    }

    @Suppress("DEPRECATION")
    private fun navigationPackages(): Set<String> = try {
        val category = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS)
        val geo = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0"))
        listOf(category, geo).flatMap { query ->
            context.packageManager.queryIntentActivities(query, 0).mapNotNull {
                it.activityInfo.takeIf { a -> a.exported && a.enabled }?.packageName
            }
        }.toSet()
    } catch (_: RuntimeException) { emptySet() }

    fun maps(): Intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS)

    fun homeSettings() = Intent(Settings.ACTION_HOME_SETTINGS)

    fun app(link: AppLink): Intent? = ComponentName.unflattenFromString(link.component)?.let {
        if (link.home) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(it)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        else Intent.makeMainActivity(it)
    }

    @Suppress("DEPRECATION")
    fun installedApp(link: AppLink): Intent? {
        val intent = app(link) ?: return null
        val info = runCatching { context.packageManager.resolveActivity(intent, 0)?.activityInfo }.getOrNull()
            ?: return null
        return intent.takeIf { info.enabled && info.exported && info.applicationInfo.enabled &&
            ComponentName(info.packageName, info.name) == intent.component }
    }

    // The stream is registered only while the launcher is in the foreground.
    @SuppressLint("MissingPermission")
    fun observeGps(onFix: (Location?) -> Unit): () -> Unit {
        val manager = gps ?: return {}
        if (!locationGranted) return {}
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = onFix(location)
            override fun onProviderDisabled(provider: String) = onFix(null)
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Required on Android 9")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            onFix(null)
        } catch (_: IllegalArgumentException) {
            onFix(null)
        }
        return { manager.removeUpdates(listener) }
    }

    @RequiresApi(31)
    internal fun listen(pulse: work.velox.launcher.voice.VoicePulse, onResult: (String?) -> Unit): SpeechRecognizer {
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                onResult(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            }
            override fun onError(error: Int) = onResult(null)
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = pulse.sample(.45f)
            override fun onRmsChanged(rmsdB: Float) = pulse.sample((rmsdB + 1f) / 12f)
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = pulse.sample(0f)
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        try {
            recognizer.startListening(request)
        } catch (ex: RuntimeException) {
            recognizer.destroy()
            throw ex
        }
        return recognizer
    }
}

fun nowMs(): Long = SystemClock.elapsedRealtime()

@Suppress("DEPRECATION")
fun Location.sample(distance: Float): Fix? {
    if (!hasAccuracy() || !hasSpeed() || !hasSpeedAccuracy() || isFromMockProvider) return null
    return Fix(elapsedRealtimeNanos / 1_000_000L, speed, accuracy, speedAccuracyMetersPerSecond, distance)
}
