package work.velox.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.PowerManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import work.velox.launcher.profile.DriverHost
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1024dp-h600dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CockpitDesignTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    // Robolectric cannot allocate a GPU TextureLayer. Exercise the real still-image path.
    @get:Rule(order = 1) val batterySaver = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        }
    }
    @get:Rule(order = 2) internal val driverData = IsolatedDriverPreferences()
    @get:Rule(order = 3) val panel = createAndroidComposeRule<MainActivity>()

    private fun capture(page: String): Bitmap {
        if (page != "settings") {
            panel.waitUntil(15_000) { panel.onAllNodesWithTag("poster-civic-x", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        }
        panel.waitForIdle()
        return panel.runOnIdle {
            val root = panel.activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            File("build/reports/cockpit/$page.png").apply {
                parentFile!!.mkdirs()
                outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            image
        }
    }

    @Test fun everyMeterSweepsWithoutInventingSpeedOrLeavingAGhost() {
        val fraction = mutableFloatStateOf(0f)
        var starts = 0
        val opening = mutableStateOf<OpeningLight?>(OpeningLight(fraction) { starts++ })
        val activity = panel.activity
        panel.runOnIdle {
            activity.setContent {
                Column {
                    for (row in Theme.entries.chunked(3)) Row {
                        for (theme in row) Speedometer(Layout(theme), Motion(), Modifier.size(220.dp), opening.value)
                    }
                    Speedometer(Layout(miles = true), Motion(0f), Modifier.size(90.dp), opening.value)
                }
            }
        }
        fun frame(ms: Long): Bitmap {
            panel.runOnIdle { fraction.floatValue = openingFraction(ms) }
            panel.onAllNodesWithContentDescription("Speed unavailable").assertCountEquals(6)
            panel.onNodeWithContentDescription("0 mph").assertIsDisplayed()
            return panel.runOnIdle {
                val view = activity.findViewById<android.view.View>(android.R.id.content)
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
        }
        val idle = frame(0)
        assertEquals(0, starts)
        val peak = frame(840)
        assertEquals(1, starts)
        // The mdpi fixture places the last tick at (178, 178) and the bar end at (190, 195).
        for (theme in Theme.entries) {
            val linear = theme == Theme.Clean || theme == Theme.Simple
            val x = theme.ordinal % 3 * 220 + if (linear) 190 else 178
            val y = theme.ordinal / 3 * 220 + if (linear) 195 else 178
            fun stop(frame: Bitmap) = Bitmap.createBitmap(frame, x - 3, y - 3, 6, 6)
            assertFalse(theme.name, stop(idle).sameAs(stop(peak)))
        }
        fun compact(frame: Bitmap) = Bitmap.createBitmap(frame, 0, 440, 90, 90)
        assertFalse(compact(idle).sameAs(compact(peak)))
        assertTrue(idle.sameAs(frame(1_680)))
        panel.runOnIdle { opening.value = null }
        assertTrue(idle.sameAs(frame(840)))
        assertEquals(1, starts)
    }

    @Test fun openingLightKeepsTheDialAndDockLive() {
        val activity = panel.activity
        val host = panel.runOnIdle { ViewModelProvider(activity)[DriverHost::class.java] }
        panel.waitUntil(15_000) { !host.busy && host.cockpit.screen.value.unlocked }
        val fraction = mutableFloatStateOf(0f)
        val opening = OpeningLight(fraction)
        panel.runOnIdle {
            activity.setContent {
                val cockpit = host.cockpit
                Dashboard(cockpit.screen.collectAsState().value, cockpit, {}, {}, {}, opening = opening)
            }
        }
        val controls = listOf("Voice command", "Home", "Maps", "Lower media volume",
            "Raise media volume", "Mute media", "Play media", "Next track")
        fun dock() = controls.map {
            panel.onNodeWithContentDescription(it).assertIsDisplayed().assertHasClickAction()
                .fetchSemanticsNode().boundsInRoot
        }
        val targets = dock()
        fun frame(ms: Long): Bitmap {
            panel.runOnIdle { fraction.floatValue = openingFraction(ms) }
            val image = capture("opening-$ms")
            panel.onNodeWithContentDescription("Speed unavailable").assertIsDisplayed()
            assertEquals(targets, dock())
            return Bitmap.createBitmap(image, image.width / 2, image.height / 4,
                image.width * 2 / 5, image.height / 4)
        }
        val first = frame(180)
        val shine = frame(480)
        // The near projector sits at (570, 285) in this 1024 × 600 reference.
        // Compare both full pulses through the actual emblem and vehicle layers.
        fun lamp(ms: Long) = Bitmap.createBitmap(frame(ms), 52, 130, 14, 10)
        val firstPulse = lamp(960)
        val gap = lamp(1_142)
        val secondPulse = lamp(1_320)
        val car = frame(1_680)
        assertTrue(gap.sameAs(Bitmap.createBitmap(car, 52, 130, 14, 10)))
        assertFalse(secondPulse.sameAs(Bitmap.createBitmap(car, 52, 130, 14, 10)))
        assertTrue(firstPulse.sameAs(secondPulse))
        assertFalse(first.sameAs(shine))
        assertFalse(shine.sameAs(car))
        panel.runOnIdle { fraction.floatValue = .24f }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test(timeout = 90_000)
    @Config(sdk = [29, 35])
    fun startupAnimationIsADraftUntilAppliedAndIndependentOfReducedMotion() {
        val host = panel.showSavedDesign()
        fun edit() {
            panel.onNodeWithText("Clean").assertIsDisplayed().performClick()
            panel.onNodeWithText("Cockpit design").assertIsDisplayed()
        }
        val opening = panel.onNodeWithText("Startup animation")
        val reduce = panel.onNodeWithText("Reduce motion")
        edit()
        opening.performScrollTo().assertHeightIsAtLeast(48.dp).assertIsOn().performClick()
        reduce.performScrollTo().assertIsOff().performClick()
        panel.onNodeWithText("Reset").performClick()
        panel.onNodeWithText("Preview · Modern").assertIsDisplayed()
        opening.performScrollTo().assertIsOff()
        reduce.performScrollTo().assertIsOn()
        panel.onNodeWithText("Cancel").performClick()
        edit()
        reduce.performScrollTo().assertIsOff()
        opening.performScrollTo().assertIsOn().performClick()
        panel.onNodeWithText("Apply").performClick()
        panel.waitUntil(10_000) {
            // The DataStore collector resumes on Android's paused main looper.
            panel.waitForIdle()
            !host.cockpit.screen.value.layout.startupAnimation && host.cockpit.pendingLayoutSaves == 0
        }
        edit()
        opening.performScrollTo().assertIsOff()
        reduce.performScrollTo().assertIsOff()
        panel.onNodeWithText("Cancel").performClick()
    }

    @Test fun homeHasDirectDesignAndGarageShortcutsWithoutADeviceLocation() {
        capture("home")
        panel.onNodeWithTag("vehicle-civic-x").assertIsDisplayed()
        panel.onNodeWithText("Civic X  ·  Demo").assertIsDisplayed()
        panel.onNodeWithContentDescription("Speed unavailable").assertIsDisplayed()
        panel.onNodeWithText("Enable GPS").assertHasClickAction()
        panel.onNodeWithText("My garage").assertIsDisplayed().assertHasClickAction()
        panel.onNodeWithText("Modern").performClick()
        panel.onNodeWithText("Cockpit design").assertIsDisplayed()
        capture("appearance")
        for (theme in Theme.entries) {
            panel.onNodeWithText(theme.name).performClick()
            panel.onNodeWithText("Preview · " + theme.name).assertIsDisplayed()
        }
        panel.onNodeWithText("Day").performClick()
        capture("sport-day")
        panel.onNodeWithText("Cancel").performClick()
        panel.onNodeWithText("Modern").assertIsDisplayed()
        panel.onNodeWithText("Enable GPS").performClick()
        panel.onNodeWithText("Skip").performClick()
        panel.onNodeWithText("Enable GPS").assertIsDisplayed()
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("My garage").assertIsDisplayed().assertHasClickAction()
        capture("settings")
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    fun compactCockpitPreservesEveryControl() {
        capture("compact")
        panel.onNodeWithContentDescription("Speed unavailable").assertIsDisplayed()
        for (action in listOf("Voice command", "Home", "Maps", "Lower media volume",
            "Raise media volume", "Mute media", "Play media", "Next track")) {
            panel.onNodeWithContentDescription(action).assertIsDisplayed().assertHasClickAction()
                .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
    }
}
