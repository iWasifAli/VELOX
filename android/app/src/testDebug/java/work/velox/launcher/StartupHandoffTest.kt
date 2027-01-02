package work.velox.launcher

import android.app.KeyguardManager
import android.os.Looper
import android.os.SystemClock
import android.util.AtomicFile
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import work.velox.launcher.profile.DriverHost
import work.velox.launcher.profile.DriverStore
import work.velox.launcher.profile.Drivers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 31, 35], qualifiers = "w1024dp-h600dp-land-mdpi", shadows = [StartupHandoffTest.SlowRead::class])
@OptIn(ExperimentalTestApi::class)
class StartupHandoffTest {
    // Hold only the initial local roster read on its IO worker. The activity,
    // both cockpits, real driver store and input dispatch stay in the test.
    @Implements(AtomicFile::class)
    class SlowRead {
        @RealObject lateinit var file: AtomicFile
        companion object {
            @Volatile var gate: CountDownLatch? = null
        }

        @Implementation
        fun readFully(): ByteArray {
            if (file.baseFile.name == "drivers-v1") gate?.let { check(it.await(45, TimeUnit.SECONDS)) }
            return Shadow.directlyOn(file, AtomicFile::class.java, "readFully")
        }
    }

    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    private val release = CountDownLatch(1)
    @get:Rule(order = 1) val delay = object : ExternalResource() {
        private var previous = false

        override fun before() {
            // AndroidX caches the first Application in this JVM. A reused SDK
            // would otherwise read a different test's directory and skip the file.
            ReflectionHelpers.setStaticField(ViewModelProvider.AndroidViewModelFactory::class.java, "_instance", null)
            DriverStore(RuntimeEnvironment.getApplication()).write(Drivers.fresh())
            previous = ReflectionHelpers.getStaticField(MainActivity::class.java, "cold")
            ReflectionHelpers.setStaticField(MainActivity::class.java, "cold", true)
            SlowRead.gate = release
        }

        override fun after() {
            release.countDown()
            SlowRead.gate = null
            ReflectionHelpers.setStaticField(ViewModelProvider.AndroidViewModelFactory::class.java, "_instance", null)
            ReflectionHelpers.setStaticField(MainActivity::class.java, "cold", previous)
        }
    }
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>(
        effectContext = StandardTestDispatcher()
    )
    private val host by lazy { panel.runOnIdle { ViewModelProvider(panel.activity)[DriverHost::class.java] } }
    private val settings get() = panel.onNode(hasText("Settings") and hasClickAction())
    private var started = 0L
    private var position = Offset.Zero

    private fun down() {
        assertTrue(host.busy)
        assertNull(host.cockpit.owner)
        position = settings.assertIsDisplayed().fetchSemanticsNode().boundsInWindow.center
        started = SystemClock.uptimeMillis()
        assertTrue(dispatch(MotionEvent.ACTION_DOWN))
    }

    private fun dispatch(action: Int) =
        panel.runOnUiThread {
            val event = MotionEvent.obtain(started, SystemClock.uptimeMillis(), action, position.x, position.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { panel.activity.dispatchTouchEvent(event) } finally { event.recycle() }
        }

    private fun readDuringPress() {
        release.countDown()
        panel.waitUntil(5_000) {
            panel.waitForIdle()
            host.choices.isNotEmpty()
        }
        assertNull(host.cockpit.owner)
        assertEquals(Page.Drive, host.cockpit.screen.value.page)
    }

    private fun settled(page: Page, guest: Boolean = false) {
        // The roster completes on IO. Require the new driver's rendered control
        // in the same wait as the page change before sending another input.
        val target = if (page == Page.Settings) panel.onNodeWithText("Done") else settings
        panel.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            panel.mainClock.advanceTimeByFrame()
            panel.waitForIdle()
            val expectedOwner = if (guest) null else "local"
            host.busy == guest && host.cockpit.owner == expectedOwner &&
                host.cockpit.screen.value.page == page && target.isDisplayed()
        }
        target.assertIsDisplayed()
    }

    @Test(timeout = 60_000)
    fun aTapCompletesOnGuestBeforeTheDriverOpensSettings() {
        down()
        readDuringPress()
        assertTrue(dispatch(MotionEvent.ACTION_UP))
        settled(Page.Settings)
        panel.onNodeWithText("Done").performClick()
        settled(Page.Drive)
    }

    @Test(timeout = 60_000)
    fun completedNavigationSurvivesALateRosterRead() {
        down()
        assertTrue(dispatch(MotionEvent.ACTION_UP))
        settled(Page.Settings, guest = true)
        assertNull(host.cockpit.owner)
        release.countDown()
        settled(Page.Settings)
    }

    @Test(timeout = 60_000)
    fun cancelNeverNavigatesAndTheNewDriverCanTapNormally() {
        down()
        readDuringPress()
        dispatch(MotionEvent.ACTION_CANCEL)
        settled(Page.Drive)
        settings.performClick()
        settled(Page.Settings)
    }

    @Test(timeout = 60_000)
    fun losingFocusEndsThePressWithoutTransferringIt() {
        down()
        readDuringPress()
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(false) }
        settled(Page.Drive)
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(true) }
        dispatch(MotionEvent.ACTION_UP)
        settled(Page.Drive)
    }

    @Test(timeout = 60_000)
    fun aPressCannotSurviveAWholeFocusInterruptionWhileStillGuest() {
        down()
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(false) }
        panel.runOnUiThread { panel.activity.onWindowFocusChanged(true) }
        dispatch(MotionEvent.ACTION_UP)
        panel.waitForIdle()
        assertEquals(Page.Drive, host.cockpit.screen.value.page)
        release.countDown()
        settled(Page.Drive)
        settings.performClick()
        settled(Page.Settings)
    }

    @Test(timeout = 60_000)
    fun lockingBeforeReleaseCannotOpenTheEditorAfterUnlock() {
        val keyguard = shadowOf(requireNotNull(panel.activity.getSystemService(KeyguardManager::class.java)))
        down()
        readDuringPress()
        panel.runOnUiThread { keyguard.setKeyguardLocked(true) }
        try {
            dispatch(MotionEvent.ACTION_UP)
            panel.waitUntil(5_000) {
                panel.waitForIdle()
                !host.busy
            }
            assertEquals(Page.Drive, host.cockpit.screen.value.page)
        } finally {
            panel.runOnUiThread { keyguard.setKeyguardLocked(false) }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        panel.onNodeWithText("Done").assertDoesNotExist()
        settings.assertIsDisplayed()
    }

    @Test(timeout = 60_000)
    fun aLostReleaseCannotBlockSelectionOrActOnTheNewProfile() {
        down()
        readDuringPress()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(550))
        settled(Page.Drive)
        dispatch(MotionEvent.ACTION_UP)
        settled(Page.Drive)
    }
}
