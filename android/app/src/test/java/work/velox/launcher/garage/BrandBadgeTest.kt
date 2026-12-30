package work.velox.launcher.garage

import java.io.File
import kotlin.math.hypot
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BrandBadgeTest {
    @Test fun allBodiesSeatTwoUprightEmblemsAboveTheirPlates() {
        val assets = File("build/generated/garageAssets/garage")
        val badges = JSONObject(assets.resolve("badges.json").readText())
        val plates = JSONObject(assets.resolve("plates.json").readText())
        val models = assets.resolve("models").listFiles()!!.filter { it.extension == "glb" }
        assertEquals(10, models.size)
        assertEquals(models.map { it.nameWithoutExtension }.toSet(), badges.keys().asSequence().toSet())
        for (model in models) {
            val id = model.nameWithoutExtension
            val mounts = badges.getJSONObject(id)
            val glb = plateMesh(mounts, byteArrayOf(9, 8, 7))
            assertTrue(glb.isDirect)
            assertEquals(glb.capacity(), glb.getInt(8))
            val header = ByteArray(glb.getInt(12))
            glb.position(20)
            glb.get(header)
            val json = JSONObject(String(header, Charsets.UTF_8))
            val binary = glb.position() + 8
            val length = json.getJSONArray("buffers").getJSONObject(0).getInt("byteLength")
            assertTrue(glb.capacity() - binary - length in 0..3)
            assertEquals("MASK", json.getJSONArray("materials").getJSONObject(0).getString("alphaMode"))
            val parts = json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
            assertEquals(1, parts.length())
            fun start(index: Int): Int {
                val view = json.getJSONArray("accessors").getJSONObject(index).getInt("bufferView")
                return binary + json.getJSONArray("bufferViews").getJSONObject(view).optInt("byteOffset")
            }
            val uv = start(parts.getJSONObject(0).getJSONObject("attributes").getInt("TEXCOORD_0"))
            for ((face, end) in listOf("front", "rear").withIndex()) {
                val mount = mounts.getJSONObject(end)
                val plate = plates.getJSONObject(id).getJSONObject(end)
                val center = mount.getJSONArray("center")
                val nx = mount.getJSONArray("normal").getDouble(0)
                val ny = mount.getJSONArray("normal").getDouble(1)
                val sign = if (face == 0) -1 else 1
                assertTrue(sign * nx > .85)
                assertEquals(1.0, hypot(nx, ny), .0001)
                assertTrue(center.getDouble(1) - mount.getDouble("height") / 2 >
                    plate.getJSONArray("center").getDouble(1) + plate.getDouble("height") / 2)
                val at = binary + face * 48
                val width = sign * (glb.getFloat(at + 8) - glb.getFloat(at + 20))
                val height = hypot(glb.getFloat(at + 24) - glb.getFloat(at), glb.getFloat(at + 28) - glb.getFloat(at + 4))
                assertEquals(mount.getDouble("width"), width.toDouble(), .00001)
                assertEquals(mount.getDouble("height"), height.toDouble(), .00001)
                assertEquals(1.5f, width / height, .001f)
                assertTrue(glb.getFloat(at + 28) > glb.getFloat(at + 4))
                fun depth(i: Int) = (glb.getFloat(i) - center.getDouble(0)) * nx +
                    (glb.getFloat(i + 4) - center.getDouble(1)) * ny
                repeat(4) { assertEquals(0.0, depth(at + 12 * it), .00001) }
                val corner = uv + face * 32
                assertEquals(0f, glb.getFloat(corner), 0f)
                assertEquals(1f, glb.getFloat(corner + 4), 0f)
                assertEquals(1f, glb.getFloat(corner + 16), 0f)
                assertEquals(0f, glb.getFloat(corner + 20), 0f)
            }
        }
    }
}
