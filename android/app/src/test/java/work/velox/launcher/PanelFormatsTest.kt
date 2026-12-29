package work.velox.launcher

import androidx.core.text.util.LocalePreferences.TemperatureUnit
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class PanelFormatsTest {
    @Test fun clockFollowsThePanelEvenAtMidnightAndNoon() {
        val clock = PanelFormats(Locale.US, false, TemperatureUnit.CELSIUS)
        val zone = ZoneId.of("Asia/Karachi")
        val midnight = Instant.parse("2026-12-31T19:05:00Z")
        assertEquals("12:05 AM", clock.clock(midnight, zone))
        assertEquals("00:05", clock.copy(fullDay = true).clock(midnight, zone))
        assertEquals("12:05 PM", clock.clock(midnight.plusSeconds(43200), zone))
        assertTrue(clock.clock(midnight, zone, true).startsWith("Jan 1, 12:05 AM"))
    }

    @Test fun arrivalUsesElapsedSecondsAcrossAClockChange() {
        val clock = PanelFormats(Locale.US, true, TemperatureUnit.DEFAULT)
        val zone = ZoneId.of("America/New_York")
        val departure = Instant.parse("2026-03-08T06:55:00Z")
        assertEquals("01:55", clock.clock(departure, zone))
        assertEquals("03:05", clock.clock(departure.plusSeconds(600), zone))
    }

    @Test fun weatherUsesTheChosenUnitAndRegionalDecimalSeparator() {
        val us = PanelFormats(Locale.US, true, TemperatureUnit.FAHRENHEIT)
        assertEquals("76.1 °F", us.temperature(24.5))
        assertEquals("-40 °F", us.temperature(-40.0))
        assertEquals("-11.7 °F", us.temperature(-24.25))
        assertEquals("32 °F", us.temperature(0.0))
        val kelvin = us.copy(temperatureUnit = TemperatureUnit.KELVIN)
        assertEquals("273.2 K", kelvin.temperature(0.0))
        assertEquals("293.4 K", kelvin.temperature(20.2))
        assertEquals("293.6 K", kelvin.temperature(20.4))
        assertEquals("24,5 °C", PanelFormats(Locale.GERMANY, false, TemperatureUnit.CELSIUS).temperature(24.5))
        assertEquals("24.5 °C", us.copy(temperatureUnit = "unknown").temperature(24.5))
    }
}
