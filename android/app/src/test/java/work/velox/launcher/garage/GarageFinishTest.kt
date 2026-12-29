package work.velox.launcher.garage

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import work.velox.launcher.Preferences
import work.velox.launcher.profile.GuestPreferences

class GarageFinishTest {
    private val assets = File("build/generated/garageAssets/garage")
    private val catalog = Catalog(assets.resolve("pakistan.json").readText(), assets.resolve("artwork.json").readText())
    private val civic = catalog.civic()
    private val custom = civic.copy(paint = Paint.Blue, finish = PaintFinish.Satin,
        wheels = WheelFinish.Bronze, badge = Badge.Make)

    @Test fun optionalFieldsNeverInvalidateOldCarsOrLeakToTheNextVehicle() {
        val other = catalog.cultus()
        val book = Garage().save(custom).save(other)
        val raw = book.encode()
        assertEquals(book, catalog.restore(raw))
        assertEquals(other, catalog.restore(raw).select(other.id).main)
        val old = JSONObject(raw)
        val car = old.getJSONArray("cars").getJSONObject(0)
        for (key in listOf("finish", "wheels", "badge")) car.remove(key)
        val migrated = civic.copy(paint = Paint.Blue)
        assertEquals(migrated, catalog.restore(old.toString()).main)
        car.put("finish", "other").put("wheels", 2).put("badge", "logo")
        assertEquals(migrated, catalog.restore(old.toString()).main)
    }

    @Test fun badgeAndRevertingVisualChangesLeaveIdentityAndUnsupportedTrimIntact() {
        assertEquals("Honda", custom.badgeText)
        assertEquals("Civic", custom.copy(badge = Badge.Model).badgeText)
        assertNull(custom.copy(badge = Badge.None).badgeText)
        val selection = custom.copy(variant = "")
        assertEquals(civic.copy(variant = ""), selection.appearanceOf(civic))
        assertEquals(catalog.preview(civic), catalog.preview(custom))
    }

    @Test fun interruptedEditsAndGuestSessionsCannotChangeAnotherGarage() = runBlocking {
        val owner = Preferences(GuestPreferences())
        val guest = Preferences(GuestPreferences())
        owner.editGarage(catalog, { it.save(custom) }) { true }
        guest.editGarage(catalog, { it.save(catalog.cultus()) }) { true }
        owner.editGarage(catalog, { it.remove(custom.id) }) { false }
        assertEquals(custom, owner.garage(catalog).first().main)
        assertEquals("Cultus", guest.garage(catalog).first().main!!.series.model)
        assertEquals(Garage(), Preferences(GuestPreferences()).garage(catalog).first())
    }

    @Test fun regionalPlateAndFaceliftScopeBelongToOneCarOnly() {
        val study = catalog.corolla()
        assertEquals("corolla-2011", catalog.preview(study).asset)
        assertEquals("sedan", catalog.preview(study.copy(year = 2012)).asset)
        assertEquals("sedan", catalog.preview(study.copy(variant = "")).asset)
        assertEquals("sedan", catalog.preview(study.copy(variant = "GLi 1.3 VVT-i")).asset)
        val plate = NumberPlate(upperPlate("test-01"), PlateRegion.Punjab)
        assertEquals("TEST-01", plate.value)
        assertFalse(plate.toString().contains(plate.value))
        for (bad in listOf("", " ABC", "ABC-", "A  2", "ABC--5", "A/B", "A\nB", "ß", "Z".repeat(13)))
            assertFalse(validPlate(upperPlate(bad)))
        val original = Garage().save(study.copy(plate = plate)).save(catalog.cultus())
        val garage = catalog.restore(original.encode())
        assertEquals(plate, garage.main!!.plate)
        assertNull(garage.cars.last().plate)
        val cleared = garage.save(garage.main!!.copy(plate = null))
        assertFalse(cleared.encode().contains(plate.value))
        assertNull(catalog.restore(original.encode().replace("punjab", "invalid")).main!!.plate)
        assertNull(catalog.restore(original.encode().replace("TEST-01", "A/B")).main!!.plate)
    }

    @Test fun plateGeometryKeepsTextUprightAndFacesOutwardOnEveryModel() {
        val styles = org.json.JSONArray(assets.resolve("plate-styles.json").readText())
        assertEquals(PlateRegion.entries.map { it.id }, (0 until styles.length()).map { styles.getJSONObject(it).getString("id") })
        val mounts = JSONObject(assets.resolve("plates.json").readText())
        val files = assets.resolve("models").listFiles()!!.filter { it.extension == "glb" }
        assertEquals(files.map { it.nameWithoutExtension }.toSet(), mounts.keys().asSequence().toSet())
        for (file in files) {
            val output = plateMesh(mounts.getJSONObject(file.nameWithoutExtension), byteArrayOf(1,2,3))
            assertEquals(output.capacity(), output.getInt(8))
            assertEquals(0, output.capacity() % 4)
            val start = 28 + output.getInt(12)
            for (face in 0..1) {
                val pos = start + face * 48
                val sign = if (face == 0) -1f else 1f
                assertTrue(sign * output.getFloat(pos) > 1f)
                assertTrue(sign * (output.getFloat(pos + 8) - output.getFloat(pos + 20)) > .3f)
                assertTrue(output.getFloat(pos + 28) > output.getFloat(pos + 4))
            }
        }
    }

    @Test fun eachShippedBodyKeepsEveryIndexAndOnlySplitsItsWheelFaces() {
        val models = assets.resolve("models").listFiles()!!.filter { it.extension == "glb" }
        assertEquals(10, models.size)
        for (model in models) {
            val raw = model.readBytes()
            val studio = prepareMesh(model.nameWithoutExtension, raw)
            assertNotNull(model.name, studio.wheel)
            assertTrue(studio.buffer.isDirect)
            verifySplit(raw, studio.buffer)
            assertNull(prepareMesh("other", raw).wheel)
            raw[raw.lastIndex] = (raw.last().toInt() xor 1).toByte()
            assertNull(prepareMesh(model.nameWithoutExtension, raw).wheel)
        }
    }

    private fun verifySplit(raw: ByteArray, output: ByteBuffer) {
        fun json(buf: ByteBuffer): JSONObject {
            buf.order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x46546c67, buf.int)
            assertEquals(2, buf.int)
            assertEquals(buf.limit(), buf.int)
            val length = buf.int
            assertEquals(0x4e4f534a, buf.int)
            return JSONObject(ByteArray(length).also { buf.get(it) }.toString(Charsets.UTF_8))
        }
        val original = ByteBuffer.wrap(raw)
        val before = json(original)
        val after = json(output)
        assertEquals(original, output) // Identical binary chunk, including geometry and all indices.
        val binary = output.position() + 8
        val materials = after.getJSONArray("materials")
        val primitives = after.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
        val previous = before.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
        fun total(doc: JSONObject, rows: org.json.JSONArray) = (0 until rows.length()).sumOf {
            doc.getJSONArray("accessors").getJSONObject(rows.getJSONObject(it).getInt("indices")).getInt("count")
        }
        assertEquals(total(before, previous), total(after, primitives))
        val accessors = after.getJSONArray("accessors")
        fun start(accessor: JSONObject): Int = binary + after.getJSONArray("bufferViews")
            .getJSONObject(accessor.getInt("bufferView")).getInt("byteOffset") + accessor.optInt("byteOffset")
        val parts = (0 until primitives.length()).map { primitives.getJSONObject(it) }
        fun name(part: JSONObject) = materials.getJSONObject(part.getInt("material")).getString("name")
        val tyre = parts.single { name(it) in setOf("Rubber", "Tyres", "Tyre rubber") }
        fun coordinates(part: JSONObject) = accessors.getJSONObject(part.getJSONObject("attributes").getInt("POSITION"))
        val bounds = coordinates(tyre)
        val low = bounds.getJSONArray("min")
        val high = bounds.getJSONArray("max")
        val radius = (high.getDouble(1) - low.getDouble(1)) / 2
        val centers = listOf(low.getDouble(0) + radius, high.getDouble(0) - radius)
        val faces = mutableSetOf<Pair<Boolean, Int>>()
        for (part in parts.filter { name(it) in setOf("Machined aluminium", "Wheel covers", WHEEL_SURFACE) }) {
            val indices = accessors.getJSONObject(part.getInt("indices"))
            val offset = start(indices)
            val vertices = start(coordinates(part))
            repeat(indices.getInt("count")) { n ->
                val i = vertices + 12 * (output.getShort(offset + 2 * n).toInt() and 65535)
                val x = output.getFloat(i)
                val y = output.getFloat(i + 4)
                val z = output.getFloat(i + 8)
                val axle = centers.indexOfFirst {
                    kotlin.math.hypot(x - it, y - low.getDouble(1) - radius) < radius * .90
                }
                val onWheel = axle >= 0 && kotlin.math.abs(z) > high.getDouble(2) * .68
                assertEquals(onWheel, name(part) == WHEEL_SURFACE)
                if (onWheel) faces += (z > 0) to axle
            }
        }
        assertEquals(4, faces.size)
    }
}
