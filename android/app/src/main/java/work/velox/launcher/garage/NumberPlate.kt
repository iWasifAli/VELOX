package work.velox.launcher.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint as Brush
import android.graphics.Path
import android.graphics.Typeface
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
    GB("gb", "Gilgit-Baltistan"), AJK("ajk", "Azad Jammu and Kashmir"), Plain("plain", "Plain")
}

data class NumberPlate(val value: String, val region: PlateRegion) {
    init { require(validPlate(value)) }
    override fun toString() = "NumberPlate(redacted)"
}

private fun Context.plateData(name: String) = assets.open("garage/$name.json").bufferedReader().use { it.readText() }

internal fun Context.plateImage(plate: NumberPlate): Bitmap {
    val styles = JSONArray(plateData("plate-styles"))
    val style = (0 until styles.length()).map(styles::getJSONObject).single { it.getString("id") == plate.region.id }
    val motif = style.getString("motif")
    val label = style.getString("label")
    val paper = Color.parseColor(style.getString("paper"))
    val ink = Color.parseColor(style.getString("ink"))
    val paint = Brush(Brush.ANTI_ALIAS_FLAG)
    val bitmap = Bitmap.createBitmap(512, 170, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(ink)
    paint.color = paper
    canvas.drawRoundRect(6f, 6f, 506f, 164f, 8f, 8f, paint)
    paint.color = Color.parseColor(style.getString("accent"))
    when (motif) {
        "stripe" -> canvas.drawRect(6f, 6f, 47f, 164f, paint)
        "hills" -> canvas.drawPath(Path().apply {
            moveTo(6f, 34f)
            lineTo(55f, 12f); lineTo(99f, 27f); lineTo(165f, 9f); lineTo(236f, 28f)
            lineTo(290f, 16f); lineTo(326f, 29f); lineTo(401f, 9f); lineTo(457f, 24f)
            lineTo(506f, 13f); lineTo(506f, 35f); close()
        }, paint)
        "ajrak" -> repeat(16) { i ->
            canvas.save()
            canvas.translate(22f + i * 31f, 21f)
            canvas.rotate(45f)
            canvas.drawRect(-10f, -10f, 10f, 10f, paint)
            paint.color = paper
            canvas.drawRect(-4f, -4f, 4f, 4f, paint)
            paint.color = Color.parseColor(style.getString("accent"))
            canvas.restore()
        }
    }
    val stripe = motif == "stripe"
    val center = if (stripe) 276f else 256f
    paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    paint.textAlign = Brush.Align.CENTER
    if (label.isNotEmpty()) {
        paint.textSize = 33f
        canvas.drawText(label, center, 153f, paint)
    }
    paint.color = ink
    paint.textSize = when { label.isEmpty() -> 116f; stripe -> 110f; else -> 94f }
    paint.textScaleX = minOf(1f, (if (stripe) 419f else 460f) / paint.measureText(plate.value))
    val baseline = when { label.isEmpty() -> 122f; stripe -> 105f; else -> 112f }
    canvas.drawText(plate.value, center, baseline, paint)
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
        val sign = mount.getJSONArray("normal").getInt(0)
        val width = mount.getDouble("width")
        val height = mount.getDouble("height")
        for ((right, up) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            val xyz = doubleArrayOf(center.getDouble(0), center.getDouble(1) + up * height / 2,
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
        "materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0},"metallicFactor":0,"roughnessFactor":0.65}}]}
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
