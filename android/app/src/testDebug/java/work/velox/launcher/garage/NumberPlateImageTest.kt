package work.velox.launcher.garage

import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NumberPlateImageTest {
    @Test fun regionalArtworkReservesItsEdgesWhileTheRegistrationChanges() {
        val app = RuntimeEnvironment.getApplication()
        for (region in PlateRegion.entries) {
            val one = app.plateImage(NumberPlate("A", region))
            val full = app.plateImage(NumberPlate("AB-123 XY-90", region))
            try {
                assertFalse(region.id, one.sameAs(full))
                assertEquals(0, Color.alpha(full.getPixel(0, 0)))
                for (x in listOf(12, 500)) for (y in 10 until 160 step 10) {
                    assertEquals(one.getPixel(x, y), full.getPixel(x, y))
                }
            } finally {
                one.recycle()
                full.recycle()
            }
        }
    }
}
