package work.velox.launcher

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import work.velox.launcher.profile.DriverHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
class MovingCockpitTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val location = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>()

    @Test
    fun movingAndStaleGpsNeverCloseEditorsOrAlterTheReportedSpeed() {
        val activity = panel.activity
        val host = panel.runOnIdle { ViewModelProvider(activity)[DriverHost::class.java] }
        panel.waitUntil(10_000) { !host.busy }
        // AndroidViewModelFactory can retain a different Application across
        // Robolectric activities. Observe the service that DriverHost passes to Panel.
        val app = host.getApplication<Application>()
        val gps = shadowOf(checkNotNull(app.getSystemService(LocationManager::class.java)))
        panel.waitUntil(10_000) {
            host.cockpit.screen.value.unlocked &&
                gps.getLocationUpdateListeners(LocationManager.GPS_PROVIDER).isNotEmpty()
        }
        val cockpit = host.cockpit
        panel.runOnIdle {
            check(cockpit.hasLocation)
            val observer = gps.getLocationUpdateListeners(LocationManager.GPS_PROVIDER).single()
            val fix = Location(LocationManager.GPS_PROVIDER).apply {
                elapsedRealtimeNanos = nowMs() * 1_000_000L
                time = System.currentTimeMillis()
                accuracy = 3f
                speed = 12f
                speedAccuracyMetersPerSecond = .1f
            }
            assertEquals(12f, fix.sample(0f)?.speedMps)
            observer.onLocationChanged(fix)
            assertEquals(Motion(12f), cockpit.screen.value.motion)
            for (page in listOf(Page.Apps, Page.Appearance, Page.Garage, Page.Scenes, Page.Trips, Page.Route, Page.Settings)) {
                cockpit.open(page)
                assertEquals(page, cockpit.screen.value.page)
            }
        }
        panel.onNodeWithText("Done").assertIsDisplayed()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        panel.runOnIdle {
            assertEquals(Motion(), cockpit.screen.value.motion)
            assertEquals(Page.Settings, cockpit.screen.value.page)
        }
    }
}
