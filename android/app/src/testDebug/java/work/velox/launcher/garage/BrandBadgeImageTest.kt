package work.velox.launcher.garage

import android.content.Context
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
class BrandBadgeImageTest {
    @Test fun symbolsKeepTransparentEdgesAndMissingArtNeverBecomesLettering() {
        val context: Context = RuntimeEnvironment.getApplication()
        val marks = listOf("Honda", "Toyota", "Suzuki").map { make ->
            checkNotNull(context.brandBadgeImage(make))
        }
        try {
            for (mark in marks) {
                assertEquals(384, mark.width)
                assertEquals(256, mark.height)
                assertEquals(0, Color.alpha(mark.getPixel(0, 0)))
                assertTrue((0 until mark.height).any { Color.alpha(mark.getPixel(192, it)) > 200 })
            }
            assertFalse(marks[0].sameAs(marks[1]))
            assertFalse(marks[1].sameAs(marks[2]))
            assertNotNull(context.brandBadgeModel("civic-x", "Honda"))
            assertNull(context.brandBadgeModel("missing", "Honda"))
            assertNull(context.brandBadgeModel("sedan", "Unknown"))
            assertNull(context.brandBadgeImage("../emblems/Toyota"))
        } finally { marks.forEach { it.recycle() } }
    }
}
