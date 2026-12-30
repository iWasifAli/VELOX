package work.velox.launcher.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint as Brush
import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.core.graphics.PathParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private val platePattern = Regex("[A-Z0-9]+(?:[ -][A-Z0-9]+)*")
internal fun validPlate(value: String) = value.length in 1..12 && platePattern.matches(value)
internal fun upperPlate(value: String) = value.map { if (it in 'a'..'z') it.uppercaseChar() else it }.joinToString("")

// IDs are part of the local profile format. Never include this field in synced appearance.
enum class PlateRegion(val id: String, val title: String) {
    Islamabad("islamabad", "Islamabad"), Punjab("punjab", "Punjab"), Sindh("sindh", "Sindh"),
    KP("kp", "Khyber Pakhtunkhwa"), Balochistan("balochistan", "Balochistan"),
    GB("gb", "Gilgit-Baltistan"), AJK("ajk", "Azad Jammu and Kashmir"),
    PunjabWhite("punjab-white", "Punjab · White"), SindhYellow("sindh-yellow", "Sindh · Yellow"),
    Plain("plain", "Plain")
}

data class NumberPlate(val value: String, val region: PlateRegion) {
    init { require(validPlate(value)) }
    override fun toString() = "NumberPlate(redacted)"
}

private fun Context.plateData(name: String) = assets.open("garage/$name.json").bufferedReader().use { it.readText() }

internal fun Context.plateImage(plate: NumberPlate): Bitmap {
    val styles = JSONArray(plateData("plate-styles"))
    val style = (0 until styles.length()).map(styles::getJSONObject).single { it.getString("id") == plate.region.id }
    val glyphs = JSONObject(plateData("plate-type"))
    val bitmap = Bitmap.createBitmap(512, 170, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Brush(Brush.ANTI_ALIAS_FLAG or Brush.FILTER_BITMAP_FLAG)
    val base = assets.open("garage/plates/${plate.region.id}.png").use {
        checkNotNull(BitmapFactory.decodeStream(it))
    }
    try { canvas.drawBitmap(base, null, Rect(0, 0, 512, 170), paint) } finally { base.recycle() }

    // The same 52 × 90 strokes, advances and optical relief as the browser.
    val type = plate.value.map { ch ->
        if (ch == ' ') null else PathParser.createPathFromPathData(glyphs.getString(ch.toString()))
    }
    val width = type.sumOf { if (it == null) 42L else 78L } - 26
    val scaleY = style.getInt("height") / 90f
    val scaleX = minOf(scaleY, style.getInt("width").toFloat() / (width + 16))
    val x = style.getInt("center") - width * scaleX / 2f
    val y = style.getInt("baseline") - 90f * scaleY
    paint.style = Brush.Style.STROKE
    paint.strokeCap = Brush.Cap.SQUARE
    paint.strokeJoin = Brush.Join.ROUND
    fun layer(offset: Float, weight: Float, tint: Int) {
        paint.color = tint
        paint.strokeWidth = weight
        canvas.save()
        canvas.translate(x, y + offset)
        canvas.scale(scaleX, scaleY)
        for (path in type) {
            if (path != null) canvas.drawPath(path, paint)
            canvas.translate(if (path == null) 42f else 78f, 0f)
        }
        canvas.restore()
    }
    layer(2f, 16f, 0x803c454a.toInt())
    layer(-1f, 16f, 0xf5ffffff.toInt())
    layer(0f, 13f, Color.parseColor(style.getString("ink")))
    return bitmap
}

internal fun Context.plateModel(asset: String, plate: NumberPlate): ByteBuffer {
    val mounts = JSONObject(plateData("plates")).getJSONObject(asset)
    val image = plateImage(plate)
    val png = ByteArrayOutputStream()
    try { check(image.compress(Bitmap.CompressFormat.PNG, 100, png)) } finally { image.recycle() }
    return plateMesh(mounts, png.toByteArray())
}

// A self-contained second GLB. The renderer can replace both textured quads without
// reloading the car. Vertex order gives outward normals and readable text on both ends.
internal fun plateMesh(mounts: JSONObject, png: ByteArray): ByteBuffer {
    val geometry = ByteBuffer.allocate(184).order(ByteOrder.LITTLE_ENDIAN)
    val low = FloatArray(3) { Float.MAX_VALUE }
    val high = FloatArray(3) { -Float.MAX_VALUE }
    for (face in listOf("front", "rear")) {
        val mount = mounts.getJSONObject(face)
        val center = mount.getJSONArray("center")
        val normal = mount.getJSONArray("normal")
        val nx = normal.getDouble(0)
        val ny = normal.getDouble(1)
        val sign = if (nx < 0) -1 else 1
        val width = mount.getDouble("width")
        val height = mount.getDouble("height")
        for ((right, up) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            val xyz = doubleArrayOf(
                center.getDouble(0) - sign * ny * up * height / 2,
                center.getDouble(1) + kotlin.math.abs(nx) * up * height / 2,
                center.getDouble(2) - sign * right * width / 2)
            xyz.forEachIndexed { i, v ->
                val f = v.toFloat()
                geometry.putFloat(f)
                low[i] = minOf(f, low[i])
                high[i] = maxOf(f, high[i])
            }
        }
    }
    repeat(2) { for (uv in intArrayOf(0,1, 1,1, 1,0, 0,0)) geometry.putFloat(uv.toFloat()) }
    for (i in intArrayOf(0,1,2, 0,2,3, 4,5,6, 4,6,7)) geometry.putShort(i.toShort())
    val size = geometry.capacity() + png.size
    val aligned = (size + 3) and -4
    // Only trusted fixed geometry, bounds and byte counts enter JSON. Text exists in pixels only.
    val json = """
        {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
        "meshes":[{"primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1},"indices":2,"material":0}]}],
        "buffers":[{"byteLength":$size}],"bufferViews":[
        {"buffer":0,"byteLength":96,"target":34962},
        {"buffer":0,"byteOffset":96,"byteLength":64,"target":34962},
        {"buffer":0,"byteOffset":160,"byteLength":24,"target":34963},
        {"buffer":0,"byteOffset":184,"byteLength":${png.size}}],
        "accessors":[{"bufferView":0,"componentType":5126,"count":8,"type":"VEC3",
        "min":[${low.joinToString()}],"max":[${high.joinToString()}]},
        {"bufferView":1,"componentType":5126,"count":8,"type":"VEC2"},
        {"bufferView":2,"componentType":5123,"count":12,"type":"SCALAR"}],
        "images":[{"bufferView":3,"mimeType":"image/png"}],"textures":[{"source":0}],
        "materials":[{"alphaMode":"MASK","alphaCutoff":0.45,"pbrMetallicRoughness":{"baseColorTexture":{"index":0},"metallicFactor":0.12,"roughnessFactor":0.44}}]}
    """.trimIndent().toByteArray()
    val padded = (json.size + 3) and -4
    return ByteBuffer.allocateDirect(28 + padded + aligned).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(0x46546c67).putInt(2).putInt(capacity()).putInt(padded).putInt(0x4e4f534a).put(json)
        repeat(padded - json.size) { put(32) }
        putInt(aligned).putInt(0x004e4942).put(geometry.array()).put(png)
        repeat(aligned - size) { put(0) }
        rewind()
    }
}
