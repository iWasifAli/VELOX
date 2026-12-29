package work.velox.launcher.garage

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import org.json.JSONObject

internal const val WHEEL_SURFACE = "VELOX wheel faces"
internal data class SurfaceValues(
    val color: FloatArray, val metallic: Float, val roughness: Float, val coat: Float?
)
internal class StudioMesh(val buffer: ByteBuffer, val paint: SurfaceValues? = null, val wheel: SurfaceValues? = null)

// The original mesh groups wheel faces with trim and lamp details. Each reviewed run is a
// count of unsigned-short indices. Positive runs are wheel faces. Negative runs keep the trim.
private class Split(val sha256: String, val runs: IntArray)
private val reviewed = mapOf(
    "civic-x" to Split("190c89c178b72b9653bc355e10948b7913000d5c78b2921658a2d7a70271375b",
        intArrayOf(23760, -5952)),
    "corolla-2011" to Split("8774d7f674e1cb4350d7baada30ee5c98d9bcaeb529bea7b7ced9c9a14cabf26",
        intArrayOf(15408, -600, 15408, -600)),
    "coupe" to Split("31a6c6a5951b0c9521c1347efc1e20ee4df043996f3955f8110d059d902cfd85",
        intArrayOf(8208, -3564)),
    "cultus-2007" to Split("603470c53ef4908682073937ae0f6cdb4f1386737c3bc52edb3951ebd91f6f74",
        intArrayOf(-5292, 16992)),
    "hatchback" to Split("3b76af3cb22bce391f713c1b447c318c074427419fb77a4fb1b6ed9a6ce195cc",
        intArrayOf(8208, -3564)),
    "pickup" to Split("5e68c8e46ec206fa3b7a3b444d044f4f98875502e7641e7e4b9131f37df34207",
        intArrayOf(4320, -240, 4320, -5004)),
    "sedan" to Split("1010a8c219f810c4ee293e40639aacce46a4a03bee958e15657a2a5c91b62ef0",
        intArrayOf(8208, -3564)),
    "suv" to Split("f641bc0091bbd882d55055b10ca157186f4781cc44139c7e3473be3281da458b",
        intArrayOf(4320, -240, 4320, -6204)),
    "van" to Split("392d5a3f2388094f19f608ea406b3f1ef2aca4a23760510d52f9292a9a3cd2d6",
        intArrayOf(8208, -3564)),
    "wagon" to Split("078ee3ae4c8ed62fd13e307ec430bdc3bfc5ea8adf9e861b8940bd9f33c97d66",
        intArrayOf(8208, -4764)),
)

internal fun supportsFinishes(asset: String) = asset in reviewed

private fun surface(material: JSONObject): SurfaceValues {
    val pbr = material.getJSONObject("pbrMetallicRoughness")
    val base = pbr.getJSONArray("baseColorFactor")
    val coat = material.optJSONObject("extensions")?.optJSONObject("KHR_materials_clearcoat")
    return SurfaceValues(FloatArray(4) { base.getDouble(it).toFloat() },
        pbr.getDouble("metallicFactor").toFloat(), pbr.getDouble("roughnessFactor").toFloat(),
        coat?.getDouble("clearcoatFactor")?.toFloat())
}

// Only split index ranges on these exact bundled assets. Preserve every byte of geometry.
// The GLB stays in memory on the renderer worker, with no separate APK copies or disk writes.
internal fun prepareMesh(asset: String, bytes: ByteArray): StudioMesh {
    val split = reviewed[asset]
    if (split == null || MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) } != split.sha256) {
        return StudioMesh(ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() })
    }
    val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val oldLength = input.getInt(12)
    val doc = JSONObject(String(bytes, 20, oldLength, Charsets.UTF_8))
    val materials = doc.getJSONArray("materials")
    val accessors = doc.getJSONArray("accessors")
    val primitives = doc.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
    fun material(index: Int) = materials.getJSONObject(primitives.getJSONObject(index).getInt("material"))
    val indices = 0 until primitives.length()
    val paint = material(indices.single { material(it).getString("name") == "Paint" })
    val shared = indices.single { material(it).getString("name") in setOf("Wheel covers", "Machined aluminium") }
    val original = material(shared)
    val part = primitives.getJSONObject(shared)
    val wheelId = materials.length()
    materials.put(JSONObject(original.toString()).put("name", WHEEL_SURFACE))
    val id = part.getInt("indices")
    val source = accessors.getJSONObject(id)
    check(source.getInt("componentType") == 5123 && !source.has("byteOffset"))
    val views = doc.getJSONArray("bufferViews")
    val viewId = source.getInt("bufferView")
    val view = views.getJSONObject(viewId)
    var first = 0
    for ((index, run) in split.runs.withIndex()) {
        val count = abs(run)
        check(count % 3 == 0)
        val slice = if (index == 0) id else accessors.length()
        val range = if (index == 0) viewId else views.length()
        views.put(range, JSONObject(view.toString())
            .put("byteOffset", view.getInt("byteOffset") + first * 2).put("byteLength", count * 2))
        accessors.put(slice, JSONObject(source.toString()).put("bufferView", range).put("count", count))
        val primitive = JSONObject(part.toString()).put("indices", slice)
        if (run > 0) primitive.put("material", wheelId)
        primitives.put(if (index == 0) shared else primitives.length(), primitive)
        first += count
    }
    check(first == source.getInt("count"))
    val json = doc.toString().toByteArray()
    val padded = (json.size + 3) and -4
    val binary = oldLength + 20
    val buffer = ByteBuffer.allocateDirect(bytes.size - oldLength + padded).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put(bytes, 0, 8).putInt(buffer.capacity()).putInt(padded).putInt(0x4e4f534a).put(json)
    repeat(padded - json.size) { buffer.put(32) }
    buffer.put(bytes, binary, bytes.size - binary).rewind()
    return StudioMesh(buffer, surface(paint), surface(original))
}
