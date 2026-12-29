package work.velox.launcher

import android.Manifest
import android.location.Location
import android.location.LocationListener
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.time.Duration
import work.velox.launcher.profile.DriverHost

// Capture only the foreground GPS subscription. Robolectric can filter provider
// updates and its deprecated listener enumeration varies across SDK sandboxes.
@Implements(LocationManager::class)
class CockpitGpsFeed {
    companion object {
        var observer: LocationListener? = null
    }

    @Implementation
    protected fun requestLocationUpdates(provider: String, period: Long, distance: Float,
                                         listener: LocationListener, looper: Looper) {
        check(provider == LocationManager.GPS_PROVIDER && period >= 0 && distance >= 0)
        check(looper == Looper.getMainLooper())
        observer = listener
    }

    @Implementation
    protected fun removeUpdates(listener: LocationListener) {
        if (observer === listener) observer = null
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], shadows = [CockpitGpsFeed::class], qualifiers = "w1024dp-h600dp-land-mdpi")
class MovingCockpitTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val location = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            CockpitGpsFeed.observer = null
        }

        override fun after() {
            CockpitGpsFeed.observer = null
        }
    }
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>()

    @Test
    fun movingAndStaleGpsNeverCloseEditorsOrAlterTheReportedSpeed() {
        val activity = panel.activity
        val host = panel.runOnIdle { ViewModelProvider(activity)[DriverHost::class.java] }
        panel.waitUntil(10_000) { !host.busy }
        panel.waitUntil(10_000) { host.cockpit.screen.value.unlocked && CockpitGpsFeed.observer != null }
        val cockpit = host.cockpit
        panel.runOnIdle {
            check(cockpit.hasLocation)
            val observer = checkNotNull(CockpitGpsFeed.observer)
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
