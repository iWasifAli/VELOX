package work.velox.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.PowerManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    @get:Rule(order = 2) val panel = createAndroidComposeRule<MainActivity>()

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
        val car = frame(1_680)
        assertFalse(first.sameAs(shine))
        assertFalse(shine.sameAs(car))
        panel.runOnIdle { fraction.floatValue = .24f }
        panel.onNodeWithText("Settings").performClick()
        panel.onNodeWithText("Done").assertIsDisplayed()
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
