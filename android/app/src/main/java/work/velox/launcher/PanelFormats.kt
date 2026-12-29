package work.velox.launcher

import android.text.format.DateFormat
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.text.util.LocalePreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

@Composable
internal fun panelFormats(): PanelFormats {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    fun read() = PanelFormats(locale, DateFormat.is24HourFormat(context),
        LocalePreferences.getTemperatureUnit(locale))
    var formats by remember(context, locale) { mutableStateOf(read()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { formats = read() }
    return formats
}
