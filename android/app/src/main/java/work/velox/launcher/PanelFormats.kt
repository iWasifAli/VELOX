package work.velox.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.text.util.LocalePreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

// Keep distance independent of Android's clock and temperature preferences.
internal data class PanelFormats(val locale: Locale, val fullDay: Boolean, val temperatureUnit: String) {
    private val pattern = if (fullDay) "HH:mm" else "h:mm a"
    private val time = DateTimeFormatter.ofPattern(pattern, locale)
    private val dated = DateTimeFormatter.ofPattern("MMM d, $pattern z", locale)

    fun clock(instant: Instant, zone: ZoneId = ZoneId.systemDefault(), date: Boolean = false): String =
        instant.atZone(zone).format(if (date) dated else time)

    fun temperature(celsius: Double): String {
        val degrees = BigDecimal.valueOf(celsius)
        val (number, unit) = when (temperatureUnit) {
            LocalePreferences.TemperatureUnit.FAHRENHEIT -> (degrees * BigDecimal("1.8") + BigDecimal("32")) to "°F"
            LocalePreferences.TemperatureUnit.KELVIN -> (degrees + BigDecimal("273.15")) to "K"
            else -> degrees to "°C"
        }
        val local = NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = 1
            roundingMode = java.math.RoundingMode.HALF_UP
        }
        return local.format(number) + " " + unit
    }
}

private fun Context.formats(locale: Locale) = PanelFormats(
    locale, DateFormat.is24HourFormat(this), LocalePreferences.getTemperatureUnit(locale)
)

@Composable
internal fun panelFormats(): PanelFormats {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var formats by remember(context, locale) { mutableStateOf(context.formats(locale)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { formats = context.formats(locale) }
    return formats
}

@Composable
internal fun panelClock(): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun read(now: Instant = Instant.now()) = context.formats(locale).clock(now)
    var current by remember(context, locale) { mutableStateOf(read()) }
    LaunchedEffect(context, locale, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { current = read() }
            }
            val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            try {
                // Sample on every resume. Keep a minute boundary fallback for panels
                // that suppress time broadcasts, without polling while in the background.
                while (true) {
                    val now = Instant.now()
                    current = read(now)
                    delay(60_000L - now.toEpochMilli() % 60_000L)
                }
            } finally {
                context.unregisterReceiver(receiver)
            }
        }
    }
    return current
}
