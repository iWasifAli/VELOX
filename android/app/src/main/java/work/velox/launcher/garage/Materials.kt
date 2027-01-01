package work.velox.launcher.garage

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal const val WHEEL_SURFACE = "VELOX wheel faces"
internal data class SurfaceValues(
    val color: FloatArray, val metallic: Float, val roughness: Float, val coat: Float?
)
// GLB coordinates in metres. Forward is -X, up is +Y and the axle is +Z.
internal data class WheelHub(val name: String, val x: Float, val y: Float, val z: Float, val radius: Float)
internal class StudioMesh(
    val buffer: ByteBuffer, val paint: SurfaceValues? = null, val wheel: SurfaceValues? = null,
    val wheelHubs: List<WheelHub> = emptyList(), val optics: HomeOptics? = null
)

// Each pinned export contains four contiguous runs per wheel material. Counts and
// gaps are in unsigned-short indices, measured against assets/vehicle-art/*.py.
// Gaps before each run keep the arches, lamps and trim attached to the body.
private class Runs(val count: Int, vararg val gaps: Int)
private class Split(
    val sha256: String, val front: Float, val rear: Float, val radius: Float, val trackHalf: Float,
    val runs: Map<String, Runs> = standard
)

private val standard = mapOf(
    "Grille" to Runs(1548, 480, 156, 636, 156),
    "Rubber" to Runs(1944),
    "Graphite" to Runs(1080, 0, 0, 240),
    "Machined aluminium" to Runs(2052)
)
private val tall = mapOf(
    "Grille" to Runs(1728, 480, 936, 1656, 936),
    "Rubber" to Runs(1944),
    "Graphite" to Runs(1080),
    "Machined aluminium" to Runs(2160, 0, 0, 240)
)

private val reviewed = mapOf(
    "civic-x" to Split("190c89c178b72b9653bc355e10948b7913000d5c78b2921658a2d7a70271375b",
        -1.406f, 1.294f, .3215f, .77f, mapOf(
            "Grille" to Runs(1968, 930, 0, 930),
            "Rubber" to Runs(12672),
            "Tread channels" to Runs(5412, 456, 456, 456, 456),
            "Gunmetal" to Runs(3864),
            "Machined aluminium" to Runs(5940)
        )),
    "corolla-2011" to Split("8774d7f674e1cb4350d7baada30ee5c98d9bcaeb529bea7b7ced9c9a14cabf26",
        -1.345f, 1.255f, .317f, .76f, mapOf(
            "Deep grille" to Runs(1296, 1344, 456, 1344, 456),
            "Grained trim" to Runs(1500),
            "Wheel covers" to Runs(7704, 0, 0, 600),
            "Tyre rubber" to Runs(9720),
            "Sipes" to Runs(2844)
        )),
    "coupe" to Split("31a6c6a5951b0c9521c1347efc1e20ee4df043996f3955f8110d059d902cfd85",
        -1.38f, 1.32f, .347f, .83496f),
    "cultus-2007" to Split("603470c53ef4908682073937ae0f6cdb4f1386737c3bc52edb3951ebd91f6f74",
        -1.105f, 1.26f, .284f, .685f, mapOf(
            "Joint" to Runs(2232, 27240),
            "Tyres" to Runs(5916, 1536),
            "Wheel covers" to Runs(4248, 5292),
            "Satin silver" to Runs(1368, 14676)
        )),
    "hatchback" to Split("3b76af3cb22bce391f713c1b447c318c074427419fb77a4fb1b6ed9a6ce195cc",
        -1.25f, 1.21f, .32f, .7676f),
    "pickup" to Split("5e68c8e46ec206fa3b7a3b444d044f4f98875502e7641e7e4b9131f37df34207",
        -1.71f, 1.5f, .424f, .85432f, tall),
    "sedan" to Split("1010a8c219f810c4ee293e40639aacce46a4a03bee958e15657a2a5c91b62ef0",
        -1.5f, 1.41f, .35f, .813f),
    "suv" to Split("f641bc0091bbd882d55055b10ca157186f4781cc44139c7e3473be3281da458b",
        -1.49f, 1.44f, .41f, .8488f, tall),
    "van" to Split("392d5a3f2388094f19f608ea406b3f1ef2aca4a23760510d52f9292a9a3cd2d6",
        -1.45f, 1.44f, .349f, .78832f,
        standard + ("Grille" to Runs(1548, 480, 156, 876, 156))),
    "wagon" to Split("078ee3ae4c8ed62fd13e307ec430bdc3bfc5ea8adf9e861b8940bd9f33c97d66",
        -1.49f, 1.45f, .345f, .8146f),
)

internal fun supportsFinishes(asset: String) = asset in reviewed
internal fun frontContact(asset: String): Pair<Float, Float>? = reviewed[asset]?.let { it.front to it.trackHalf }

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
    val wheelId = materials.length()
    materials.put(JSONObject(original.toString()).put("name", WHEEL_SURFACE))
    // The Cultus exporter iterates both sides of an axle before the next axle.
    val frontLeft = WheelHub("VELOX front left", split.front, split.radius, split.trackHalf, split.radius)
    val rearLeft = frontLeft.copy(name = "VELOX rear left", x = split.rear)
    val frontRight = frontLeft.copy(name = "VELOX front right", z = -split.trackHalf)
    val rearRight = rearLeft.copy(name = "VELOX rear right", z = -split.trackHalf)
    val hubs = if (asset == "cultus-2007") listOf(frontLeft, frontRight, rearLeft, rearRight)
        else listOf(frontLeft, rearLeft, frontRight, rearRight)
    val meshes = doc.getJSONArray("meshes")
    val nodes = doc.getJSONArray("nodes")
    val body = JSONArray()
    val children = JSONArray()
    meshes.getJSONObject(0).put("primitives", body)
    nodes.getJSONObject(0).put("children", children)
    val wheels = hubs.map { hub ->
        val parts = JSONArray()
        children.put(nodes.length())
        nodes.put(JSONObject().put("name", hub.name).put("mesh", meshes.length()))
        meshes.put(JSONObject().put("name", hub.name).put("primitives", parts))
        parts
    }
    val views = doc.getJSONArray("bufferViews")
    for (index in indices) {
        val primitive = primitives.getJSONObject(index)
        val runs = split.runs[material(index).getString("name")]
        if (runs == null) {
            body.put(primitive)
            continue
        }
        val id = primitive.getInt("indices")
        val source = accessors.getJSONObject(id)
        val viewId = source.getInt("bufferView")
        val view = views.getJSONObject(viewId)
        check(source.getInt("componentType") == 5123 && !source.has("byteOffset"))
        var first = 0
        fun take(count: Int, target: JSONArray) {
            if (count == 0) return
            check(count > 0 && count % 3 == 0)
            val slice = if (first == 0) id else accessors.length()
            val range = if (first == 0) viewId else views.length()
            views.put(range, JSONObject(view.toString())
                .put("byteOffset", view.getInt("byteOffset") + first * 2).put("byteLength", count * 2))
            accessors.put(slice, JSONObject(source.toString()).put("bufferView", range).put("count", count))
            val piece = JSONObject(primitive.toString()).put("indices", slice)
            if (index == shared && target !== body) piece.put("material", wheelId)
            target.put(piece)
            first += count
        }
        wheels.forEachIndexed { wheel, parts ->
            take(runs.gaps.getOrElse(wheel) { 0 }, body)
            take(runs.count, parts)
        }
        take(source.getInt("count") - first, body)
    }
    val json = doc.toString().toByteArray()
    val padded = (json.size + 3) and -4
    val binary = oldLength + 20
    val buffer = ByteBuffer.allocateDirect(bytes.size - oldLength + padded).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put(bytes, 0, 8).putInt(buffer.capacity()).putInt(padded).putInt(0x4e4f534a).put(json)
    repeat(padded - json.size) { buffer.put(32) }
    buffer.put(bytes, binary, bytes.size - binary).rewind()
    return StudioMesh(buffer, surface(paint), surface(original), hubs, homeOptics(asset))
}
