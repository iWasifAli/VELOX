package work.velox.launcher.garage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import work.velox.launcher.GrantReceiver
import work.velox.launcher.MainActivity
import work.velox.launcher.OpeningLight

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IgnitionTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) val panel = createAndroidComposeRule<MainActivity>()

    private fun frame(): Bitmap = panel.runOnIdle {
        Bitmap.createBitmap(920, 543, Bitmap.Config.ARGB_8888).also {
            panel.activity.findViewById<android.view.View>(android.R.id.content).draw(Canvas(it))
        }
    }

    @Test fun liveOverlayTracksTheHomeCameraAcrossViewportChanges() {
        val time = mutableFloatStateOf(0f)
        val light = OpeningLight(time)
        val compact = mutableStateOf(false)
        val optics = mutableStateOf<HomeOptics?>(null)
        panel.runOnIdle {
            panel.activity.setContent {
                val size = if (compact.value) Modifier.size(500.dp, 400.dp) else Modifier.size(920.dp, 543.dp)
                Spacer(size.liveIgnition("civic-x", optics.value, light))
            }
        }
        val clear = frame()
        panel.runOnIdle { time.floatValue = .76f }
        assertTrue(clear.sameAs(frame()))
        panel.runOnIdle { optics.value = homeOptics("civic-x") }
        val wide = frame()
        // Projected lens centers in the settled Home camera, independent of buffer resolution.
        assertNotEquals(clear.getPixel(218, 364), wide.getPixel(218, 364))
        assertNotEquals(clear.getPixel(92, 314), wide.getPixel(92, 314))
        assertNotEquals(clear.getPixel(410, 443), wide.getPixel(410, 443))
        panel.runOnIdle { compact.value = true }
        val small = frame()
        assertNotEquals(clear.getPixel(128, 247), small.getPixel(128, 247))
        assertNotEquals(clear.getPixel(57, 222), small.getPixel(57, 222))
        assertEquals(clear.getPixel(218, 364), small.getPixel(218, 364))
        panel.runOnIdle { time.floatValue = 1f }
        assertTrue(clear.sameAs(frame()))
    }

    @Test fun civicGrilleStaysWhenTheWheelsLampsAndTireSmokeStop() {
        val activity = panel.activity
        val car = activity.assets.open("garage/models/civic-x.webp").use { BitmapFactory.decodeStream(it)!! }
        val mark = mutableStateOf<Bitmap?>(null)
        val time = mutableFloatStateOf(0f)
        val opening = mutableStateOf<OpeningLight?>(OpeningLight(time))
        panel.runOnIdle {
            activity.setContent {
                Image(car.asImageBitmap(), null, Modifier.size(920.dp, 543.dp)
                    .posterDetails("civic-x", car, mark.value, opening.value))
            }
        }
        fun Bitmap.patch(x: Int, y: Int, width: Int, height: Int) =
            Bitmap.createBitmap(this, x, y, width, height)
        val bare = frame()
        val honda = activity.brandBadgeImage("Honda")!!.grilleMark()
        panel.runOnIdle { mark.value = honda }
        val still = frame()
        assertFalse(bare.patch(110, 305, 38, 33).sameAs(still.patch(110, 305, 38, 33)))
        assertTrue(bare.patch(780, 10, 100, 70).sameAs(still.patch(780, 10, 100, 70)))
        panel.runOnIdle { time.floatValue = .75f }
        val lit = frame()
        fun changed(label: String, x: Int, y: Int, w: Int, h: Int) =
            assertFalse(label, still.patch(x, y, w, h).sameAs(lit.patch(x, y, w, h)))
        changed("front spokes", 345, 346, 55, 61)
        changed("rear spokes", 710, 295, 44, 50)
        changed("near lamp", 192, 318, 26, 18)
        changed("far lamp", 75, 292, 21, 18)
        changed("tire smoke", 400, 444, 104, 24)
        panel.runOnIdle { time.floatValue = 1f }
        assertTrue(still.sameAs(frame()))
        panel.runOnIdle { time.floatValue = .56f }
        assertFalse(still.sameAs(frame()))
        panel.runOnIdle { opening.value = null }
        assertTrue(still.sameAs(frame()))
    }
}
