package work.velox.launcher.garage

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.hypot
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

    @Test fun regionalTemplatesHaveSafeTextBoundsAndAllAllowedCharacters() {
        val styles = org.json.JSONArray(assets.resolve("plate-styles.json").readText())
        val glyphs = JSONObject(assets.resolve("plate-type.json").readText())
        val allowed = ('0'..'9') + ('A'..'Z') + '-'
        assertEquals(allowed.map { it.toString() }.toSet(), glyphs.keys().asSequence().toSet())
        val prints = PlateRegion.entries.mapIndexed { index, region ->
            val style = styles.getJSONObject(index)
            val left = style.getInt("center") - style.getInt("width") / 2f
            val right = style.getInt("center") + style.getInt("width") / 2f
            assertTrue(left > 30 && right < 482)
            assertTrue(style.getInt("baseline") - style.getInt("height") > 18)
            val png = assets.resolve("plates/${region.id}.png").readBytes()
            val header = ByteBuffer.wrap(png)
            assertEquals(768, header.getInt(16))
            assertEquals(255, header.getInt(20))
            png.contentHashCode()
        }
        assertEquals(PlateRegion.entries.size, prints.distinct().size)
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

    @Test fun allTenBodiesKeepTheirGeometryAndHaveFourIndependentWheelPivots() {
        val models = assets.resolve("models").listFiles()!!.filter { it.extension == "glb" }
        assertEquals(10, models.size)
        for (model in models) {
            val raw = model.readBytes()
            val studio = prepareMesh(model.nameWithoutExtension, raw)
            assertNotNull(model.name, studio.wheel)
            assertTrue(studio.buffer.isDirect)
            assertNotNull(studio.paint)
            val front = checkNotNull(frontContact(model.nameWithoutExtension))
            assertTrue(studio.wheelHubs.any { it.x == front.first && it.z == front.second })
            verifySplit(raw, studio.buffer, studio.wheelHubs, checkNotNull(studio.optics))
            fun checkUnchanged(asset: String) {
                val fallback = prepareMesh(asset, raw)
                assertTrue(fallback.wheelHubs.isEmpty())
                assertNull(fallback.optics)
                assertNull(fallback.wheel)
                assertNull(fallback.paint)
                assertEquals(ByteBuffer.wrap(raw), fallback.buffer)
            }
            checkUnchanged("other")
            raw[raw.lastIndex] = (raw.last().toInt() xor 1).toByte()
            checkUnchanged(model.nameWithoutExtension)
        }
    }

    private fun verifySplit(raw: ByteArray, output: ByteBuffer, hubs: List<WheelHub>, lens: HomeOptics) {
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
        val nodes = after.getJSONArray("nodes")
        val meshes = after.getJSONArray("meshes")
        val children = nodes.getJSONObject(0).getJSONArray("children")
        assertEquals(5, nodes.length())
        assertEquals(5, meshes.length())
        assertEquals(4, children.length())
        assertEquals(4, hubs.map { it.name }.distinct().size)
        assertEquals(4, hubs.map { it.x to it.z }.distinct().size)
        for (i in hubs.indices) {
            val node = nodes.getJSONObject(children.getInt(i))
            assertEquals(setOf("mesh", "name"), node.keys().asSequence().toSet()) // Identity, coordinates unchanged.
            assertEquals(hubs[i].name, node.getString("name"))
            assertEquals(i + 1, node.getInt("mesh"))
        }
        val previous = before.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
        fun start(doc: JSONObject, id: Int): Int {
            val accessor = doc.getJSONArray("accessors").getJSONObject(id)
            return binary + doc.getJSONArray("bufferViews").getJSONObject(accessor.getInt("bufferView"))
                .getInt("byteOffset") + accessor.optInt("byteOffset")
        }
        fun count(doc: JSONObject, part: JSONObject) =
            doc.getJSONArray("accessors").getJSONObject(part.getInt("indices")).getInt("count")
        fun position(part: JSONObject) = part.getJSONObject("attributes").getInt("POSITION")
        val source = (0 until previous.length()).map { previous.getJSONObject(it) }.associateBy(::position)
        // Both projected lamp centers must land within 3 cm of actual front lens geometry.
        val lenses = source.filterValues { part ->
            materials.getJSONObject(part.getInt("material")).getString("name") in
                setOf("Projector", "Daylight", "Headlamp cover", "Lens cover")
        }
        for (z in listOf(lens.z, -lens.z)) {
            assertTrue(lenses.keys.any { id ->
                val vertices = start(after, id)
                val count = after.getJSONArray("accessors").getJSONObject(id).getInt("count")
                (0 until count).any { index ->
                    val i = vertices + 12 * index
                    val d = hypot(output.getFloat(i) - lens.x, output.getFloat(i + 4) - lens.y)
                    hypot(d, output.getFloat(i + 8) - z) < .03f
                }
            })
        }
        val pieces = mutableMapOf<Int, MutableList<IntRange>>()
        val rubber = setOf("Rubber", "Tyres", "Tyre rubber")
        val face = setOf("Machined aluminium", "Wheel covers")
        val shared = face + rubber + setOf("Tread channels", "Sipes", "Gunmetal", "Grille", "Graphite",
            "Joint", "Satin silver", "Deep grille", "Grained trim")
        fun attributes(part: JSONObject) = part.getJSONObject("attributes").let { values ->
            values.keys().asSequence().associateWith { values.getInt(it) }
        }
        for (mesh in 0 until meshes.length()) {
            val hub = hubs.getOrNull(mesh - 1)
            val parts = meshes.getJSONObject(mesh).getJSONArray("primitives")
            val names = mutableSetOf<String>()
            for (p in 0 until parts.length()) {
                val part = parts.getJSONObject(p)
                val originalPart = source.getValue(position(part))
                assertEquals(attributes(originalPart), attributes(part))
                val originalId = originalPart.getInt("material")
                val name = materials.getJSONObject(part.getInt("material")).getString("name")
                val originalName = before.getJSONArray("materials").getJSONObject(originalId).getString("name")
                assertEquals(if (hub != null && originalName in face) WHEEL_SURFACE else originalName, name)
                names += name
                val offset = start(after, part.getInt("indices"))
                val size = count(after, part)
                assertEquals(0, size % 3)
                pieces.getOrPut(position(part)) { mutableListOf() } += offset until offset + 2 * size
                if (hub == null && originalName !in shared) continue
                // Check every moving vertex, including channels, discs, hubcaps and lug nuts.
                // This excludes the fixed wheel arches sharing tyre or trim materials.
                val vertices = start(after, position(part))
                var minX = Float.POSITIVE_INFINITY
                var maxX = Float.NEGATIVE_INFINITY
                var minY = Float.POSITIVE_INFINITY
                var maxY = Float.NEGATIVE_INFINITY
                repeat(size) { n ->
                    val i = vertices + 12 * (output.getShort(offset + 2 * n).toInt() and 65535)
                    val x = output.getFloat(i)
                    val y = output.getFloat(i + 4)
                    val z = output.getFloat(i + 8)
                    fun near(center: WheelHub) = abs(z - center.z) < .18f &&
                        hypot(x - center.x, y - center.y) <= center.radius + .004f
                    if (hub == null) assertFalse(hubs.any { near(it) }) else assertTrue(near(hub))
                    minX = minOf(minX, x)
                    maxX = maxOf(maxX, x)
                    minY = minOf(minY, y)
                    maxY = maxOf(maxY, y)
                }
                if (hub != null && name in rubber) {
                    assertEquals(hub.x, (minX + maxX) / 2, .001f)
                    assertEquals(hub.y, (minY + maxY) / 2, .002f)
                    assertEquals(hub.radius, (maxX - minX) / 2, .004f)
                }
            }
            if (hub == null) {
                assertTrue("Paint" in names)
                assertFalse(WHEEL_SURFACE in names)
            } else {
                assertTrue(WHEEL_SURFACE in names && names.any { it in rubber })
                assertFalse("Paint" in names)
            }
        }
        // Every original index referenced exactly once with its original vertex attributes.
        for ((id, part) in source) {
            var next = start(before, part.getInt("indices"))
            val end = next + 2 * count(before, part)
            for (piece in pieces.getValue(id).sortedBy { it.first }) {
                assertEquals(next, piece.first)
                next = piece.last + 1
            }
            assertEquals(end, next)
        }
    }
}
