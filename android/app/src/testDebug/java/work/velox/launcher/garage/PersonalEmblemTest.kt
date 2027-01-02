package work.velox.launcher.garage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalEmblemTest {
    private fun png(width: Int = 32, height: Int = 32, color: Int = Color.RED): ByteArray {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val ink = Paint().apply { this.color = color }
        val w = width.toFloat()
        val h = height.toFloat()
        Canvas(image).apply {
            drawRect(w / 4, 0f, w, h, ink)
            drawRect(0f, h / 4, w / 4, h, ink)
        }
        val output = ByteArrayOutputStream()
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        image.recycle()
        return output.toByteArray()
    }

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val body = type.toByteArray() + data
        val crc = CRC32().apply { update(body) }.value.toInt()
        return ByteBuffer.allocate(8 + body.size).putInt(data.size).put(body).putInt(crc).array()
    }

    private fun ByteArray.afterHeader(chunk: ByteArray) = copyOfRange(0, 33) + chunk + copyOfRange(33, size)

    @Test fun fitsTheArtworkAndStripsMetadataWithoutClosingTheStream() {
        val note = "Comment\u0000private-test".toByteArray()
        val art = png().afterHeader(chunk("tEXt", note))
        val stream = object : ByteArrayInputStream(art) {
            var closed = false
            override fun close() { closed = true }
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 7))
        }
        val clean = requireNotNull(personalEmblem(stream))
        assertFalse(stream.closed)
        assertTrue(clean.size <= 96 * 1024)
        assertFalse(clean.toString(Charsets.ISO_8859_1).contains("private-test"))
        val out = BitmapFactory.decodeByteArray(clean, 0, clean.size)
        assertEquals(192, out.width)
        assertEquals(128, out.height)
        assertEquals(0, Color.alpha(out.getPixel(32, 0)))
        assertEquals(Color.RED, out.getPixel(32, 64))
        assertEquals(Color.RED, out.getPixel(159, 64))
        assertEquals(0, Color.alpha(out.getPixel(31, 64)))
        assertEquals(0, Color.alpha(out.getPixel(160, 64)))
        out.recycle()
    }

    @Test fun enforcesLimitsOnTheActualStreamAndPixelDimensions() {
        val original = png()
        fun padded(size: Int): ByteArray {
            val text = ByteArray(size - original.size - 12) { 'a'.code.toByte() }
            "Comment\u0000".toByteArray().copyInto(text)
            return original.afterHeader(chunk("tEXt", text))
        }
        assertNotNull(personalEmblem(padded(512 * 1024).inputStream()))
        val excess = padded(512 * 1024 + 16).inputStream()
        assertNull(personalEmblem(excess))
        assertEquals(15, excess.available())
        val wide = requireNotNull(personalEmblem(png(1024, 64).inputStream()))
        val out = BitmapFactory.decodeByteArray(wide, 0, wide.size)
        assertEquals(0, Color.alpha(out.getPixel(96, 57)))
        assertEquals(Color.RED, out.getPixel(96, 58))
        assertEquals(Color.RED, out.getPixel(96, 69))
        assertEquals(0, Color.alpha(out.getPixel(96, 70)))
        out.recycle()
        assertNull(personalEmblem(png(1025, 64).inputStream()))
        assertNull(personalEmblem(png(64, 1025).inputStream()))
    }

    @Test fun rejectsOpaqueInvisibleCorruptAndAnimatedImages() {
        val valid = png()
        val opaque = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        opaque.eraseColor(Color.RED)
        val out = ByteArrayOutputStream()
        assertTrue(opaque.compress(Bitmap.CompressFormat.PNG, 100, out))
        opaque.recycle()
        val invalidPixels = valid.copyOf(33) + chunk("IDAT", byteArrayOf(1, 2)) + chunk("IEND", byteArrayOf())
        for (bad in listOf(
            byteArrayOf(), "not a png".toByteArray(), out.toByteArray(), png(color = Color.TRANSPARENT),
            png(color = Color.argb(110, 0, 0, 255)), valid.copyOf(23), valid.copyOf(valid.size - 1),
            invalidPixels, valid + 0, valid.clone().also { it[31] = (it[31].toInt() xor 1).toByte() },
            valid.afterHeader(chunk("acTL", ByteBuffer.allocate(8).putInt(2).putInt(0).array())),
            valid.clone().also { ByteBuffer.wrap(it).putInt(33, Int.MAX_VALUE) }
        )) assertNull(personalEmblem(bad.inputStream()))
    }

    @Test fun rejectsAnUnreadableOrStalledProviderAndSurvivesLowMemory() {
        assertNull(personalEmblem(object : InputStream() {
            override fun read(): Int = error("Unexpected single byte read")
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        }))
        for (failure in listOf(IOException(), SecurityException(), OutOfMemoryError())) {
            assertNull(personalEmblem(object : InputStream() {
                override fun read(): Int = throw failure
            }))
        }
    }

    @Test(expected = CancellationException::class) fun cancellationIsNeverReportedAsABadFile() {
        personalEmblem(object : InputStream() {
            override fun read(): Int = throw CancellationException()
        })
    }
}
