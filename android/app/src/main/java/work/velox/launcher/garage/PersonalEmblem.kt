package work.velox.launcher.garage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import kotlin.math.roundToInt

private const val MAX_INPUT = 512 * 1024
private const val WIDTH = 192
private const val HEIGHT = 128

// The caller opens and closes a single local document on an IO worker.
internal fun personalEmblem(input: InputStream): ByteArray? = try {
    val source = ImageDecoder.createSource(staticPng(input))
    val image = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    }
    try { image.normalizedEmblem() } finally { image.recycle() }
} catch (e: CancellationException) {
    throw e
} catch (_: IOException) { null }
catch (_: RuntimeException) { null }
catch (_: OutOfMemoryError) { null }

// Check framing, dimensions and CRCs before decoding. Keep only the PNG image
// chunks, so no compressed profiles, text or orientation reach the decoder.
private fun staticPng(input: InputStream): ByteBuffer {
    val bytes = ByteArray(MAX_INPUT + 1)
    var size = 0
    while (true) {
        val count = input.read(bytes, size, bytes.size - size)
        if (count == -1) break
        require(count in 1..MAX_INPUT - size)
        size += count
    }
    return imageChunks(bytes, size)
}

private fun imageChunks(bytes: ByteArray, size: Int): ByteBuffer {
    val data = ByteBuffer.wrap(bytes, 0, size)
    require(data.long == 0x89504E470D0A1A0AuL.toLong())
    var kept = 8
    var pixels = false
    val crc = CRC32()
    while (true) {
        val start = data.position()
        val length = data.int
        require(length in 0..data.remaining() - 8)
        val type = String(bytes, start + 4, 4, Charsets.US_ASCII)
        crc.reset()
        crc.update(bytes, start + 4, length + 4)
        data.position(start + 8 + length)
        require(data.int == crc.value.toInt())
        require((start == 8) == (type == "IHDR"))
        when (type) {
            "IHDR" -> require(length == 13 && data.getInt(16) in 1..1024 && data.getInt(20) in 1..1024)
            "PLTE", "tRNS" -> require(!pixels)
            "IDAT" -> pixels = true
            "IEND" -> require(length == 0 && pixels && !data.hasRemaining())
            "acTL", "fcTL", "fdAT" -> error("Animated PNG")
            else -> {
                require(type.first() in 'a'..'z')
                continue
            }
        }
        bytes.copyInto(bytes, kept, start, data.position())
        kept += length + 12
        if (type == "IEND") return ByteBuffer.wrap(bytes, 0, kept)
    }
}

private fun Bitmap.normalizedEmblem(): ByteArray? {
    val scale = minOf(WIDTH.toFloat() / width, HEIGHT.toFloat() / height)
    val w = (width * scale).roundToInt()
    val h = (height * scale).roundToInt()
    if (w == 0 || h == 0) return null
    val fit = Rect(0, 0, w, h).apply { offset((WIDTH - w) / 2, (HEIGHT - h) / 2) }
    val canvas = createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    try {
        Canvas(canvas).drawBitmap(this, null, fit, Paint(Paint.FILTER_BITMAP_FLAG))
        // Check the fitted art itself, excluding padding. The 3D mask cuts at 0.45.
        val pixels = IntArray(w * h)
        canvas.getPixels(pixels, 0, w, fit.left, fit.top, w, h)
        if (pixels.none { it ushr 24 == 0 } || pixels.none { it ushr 24 >= 115 }) return null
        val output = ByteArrayOutputStream()
        if (!canvas.compress(Bitmap.CompressFormat.PNG, 100, output) || output.size() !in 1..96 * 1024) return null
        return output.toByteArray()
    } finally { canvas.recycle() }
}

// The garage stores only normalized PNGs. Verify saved envelopes on IO and
// run the decoder again on first display before giving any bytes to Filament.
class VehicleEmblem private constructor(internal val encoded: String, imported: ByteArray?) {
    internal val artwork by lazy {
        imported ?: personalEmblem(Base64.getUrlDecoder().decode(encoded).inputStream())
    }
    private val hash = encoded.hashCode()
    override fun hashCode() = hash
    override fun equals(other: Any?) = other is VehicleEmblem && hash == other.hash && encoded == other.encoded
    override fun toString() = "VehicleEmblem(redacted)"

    internal companion object {
        fun read(input: InputStream) = personalEmblem(input)?.let { png ->
            VehicleEmblem(Base64.getUrlEncoder().encodeToString(png), png)
        }

        fun restore(value: String): VehicleEmblem? {
            if (value.length !in 1..128 * 1024) return null
            return try {
                val bytes = Base64.getUrlDecoder().decode(value)
                val image = imageChunks(bytes, bytes.size)
                if (image.getInt(16) != WIDTH || image.getInt(20) != HEIGHT) null
                else VehicleEmblem(value, null)
            } catch (_: RuntimeException) { null }
        }
    }
}
