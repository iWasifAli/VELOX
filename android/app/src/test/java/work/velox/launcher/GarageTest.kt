package work.velox.launcher

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.garage.*

class GarageTest {
    private val assets = File("build/generated/garageAssets/garage")
    private val vehicles = assets.resolve("pakistan.json").readText()
    private val artwork = assets.resolve("artwork.json").readText()
    private val catalog = Catalog(vehicles, artwork)

    @Test fun inclusiveYearsAliasesAndEngineSizesWorkOffline() {
        assertEquals(catalog.civic().series, catalog.search("  CIVIC x  2016  1.8 oriel ").first().series)
        assertTrue(catalog.search("Civic 2016").map { it.series.generation }.toSet().size >= 2)
        assertEquals(2, catalog.search("کلٹس 2007").size)
        assertTrue(catalog.search("Cultus 2007", "Honda").isEmpty())
        assertTrue(catalog.search("Cultus 2007", year = 2008).isEmpty())
        assertTrue(catalog.search("Civic X 2016 1.7").isEmpty())
        assertTrue(catalog.search("Corolla", "Toyota").isNotEmpty())
        assertEquals(catalog.rows.size, catalog.rows.map { it.key }.distinct().size)
    }

    @Test fun studiesRequireMatchingGenerationYearAndTrim() {
        val civic = catalog.civic()
        assertEquals("civic-x", catalog.preview(civic).asset)
        assertEquals("sedan", catalog.preview(civic.copy(variant = "1.8 i-VTEC CVT")).asset)
        val previous = catalog.rows.first { it.make == "Honda" && it.model == "Civic" && it.to == 2016 }
        assertTrue(catalog.preview(Choice(previous, 2016)).label.startsWith("Generic sedan"))
        val cultus = catalog.cultus()
        assertTrue(cultus.variant.isEmpty())
        assertEquals("cultus-2007", catalog.preview(cultus).asset)
        assertEquals("hatchback", catalog.preview(cultus.copy(variant = "VXR")).asset)
        val limited = Catalog(vehicles, "[]")
        assertEquals("hatchback", limited.preview(limited.cultus()).asset)
    }

    @Test fun savedCarsRoundTripWithoutInventingATrimOrChangingTheOtherCar() {
        val civic = catalog.civic()
        val cultus = catalog.cultus()
        val saved = Garage().save(civic).save(cultus)
        assertEquals(civic, saved.main)
        val restored = catalog.restore(saved.select(cultus.id).encode())
        assertEquals(2, restored.cars.size)
        assertEquals(cultus, restored.main)
        assertEquals(Paint.Silver, restored.main!!.paint)
        assertEquals("", restored.main!!.variant)
        assertEquals(Paint.White, restored.cars.first().paint)
        assertEquals(cultus, restored.save(civic.copy(paint = Paint.Red)).main)
        assertNull(restored.remove(cultus.id).main)
        assertEquals(Garage(), catalog.restore("damaged"))
        assertEquals(Garage(), catalog.restore(Garage().save(civic.copy(year = 1992)).encode()))
    }

    @Test fun everyBodyAndStudyHasAnOfflinePaintableModelAndPoster() {
        val assetsBySeries = catalog.rows.map { catalog.preview(Choice(it, it.from)).asset }
        val names = assetsBySeries + catalog.rows.map { it.body } + listOf("civic-x", "cultus-2007")
        for (name in names.distinct()) {
            val model = ByteBuffer.wrap(assets.resolve("models/$name.glb").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x46546C67, model.int)
            assertEquals(2, model.int)
            assertEquals(model.capacity(), model.int)
            val length = model.int
            assertEquals(0x4E4F534A, model.int)
            val gltf = JSONObject(String(ByteArray(length).also { model.get(it) }, Charsets.UTF_8))
            assertFalse(gltf.getJSONArray("buffers").getJSONObject(0).has("uri"))
            val materials = gltf.getJSONArray("materials")
            assertTrue(name, (0 until materials.length()).any { materials.getJSONObject(it).getString("name") == "Paint" })
            val image = assets.resolve("models/$name.webp").readBytes()
            assertEquals("WEBP", String(image, 8, 4, Charsets.US_ASCII))
        }
    }
}
