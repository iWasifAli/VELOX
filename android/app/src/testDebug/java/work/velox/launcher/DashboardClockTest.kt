package work.velox.launcher

import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import work.velox.launcher.profile.DriverHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "en-rUS-w1024dp-h600dp-land-mdpi")
class DashboardClockTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val region = object : ExternalResource() {
        private val original = TimeZone.getDefault()
        private val resolver get() = RuntimeEnvironment.getApplication().contentResolver
        private val setting = Settings.System.TIME_12_24
        private var previous: String? = null

        override fun before() {
            previous = Settings.System.getString(resolver, setting)
            Settings.System.putString(resolver, setting, "24")
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        }

        override fun after() {
            TimeZone.setDefault(original)
            Settings.System.putString(resolver, setting, previous)
        }
    }
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>()

    private fun ready() {
        val drivers = panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] }
        panel.waitUntil(10_000) {
            panel.waitForIdle()
            !drivers.busy && drivers.cockpit.screen.value.unlocked
        }
        assertLocalClock()
    }

    private fun assertLocalClock(pattern: String = "HH:mm") {
        val formatter = SimpleDateFormat(pattern, Locale.US)
        // Allow the minute to change while the test reads the screen.
        val before = formatter.format(java.util.Date())
        panel.waitForIdle()
        val after = formatter.format(java.util.Date())
        panel.onNode(hasText(before) or hasText(after)).assertIsDisplayed()
    }

    private fun changeZone() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Karachi"))

    @Test(timeout = 60_000) fun aTimeZoneChangeRefreshesTheVisibleClockImmediately() {
        ready()
        changeZone()
        panel.activity.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        assertLocalClock()
    }

    @Test(timeout = 60_000) fun resumeShowsTheNewZoneEvenIfAndroidSkippedTheBroadcast() {
        ready()
        val scenario = panel.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        changeZone()
        scenario.moveToState(Lifecycle.State.RESUMED)
        assertLocalClock()
    }

    @Test(timeout = 60_000) fun aClockFormatChangeAppliesWhileTheDashboardIsVisible() {
        ready()
        Settings.System.putString(panel.activity.contentResolver, Settings.System.TIME_12_24, "12")
        panel.activity.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        assertLocalClock("h:mm a")
    }

    @Test(timeout = 60_000) fun theMinuteTickCorrectsAThreeMinuteOffset() {
        ready()
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+00:03"))
        panel.activity.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        shadowOf(Looper.getMainLooper()).idle()
        assertLocalClock()
    }

    @Test(timeout = 60_000) fun theVisibleClockRecoversEvenWhenThePanelOmitsAllTimeSignals() {
        ready()
        changeZone()
        panel.mainClock.advanceTimeBy(60_100)
        assertLocalClock()
    }
}
