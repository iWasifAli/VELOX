package work.velox.launcher.garage

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import work.velox.launcher.Preferences
import work.velox.launcher.profile.GuestPreferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmblemGarageTest {
    private val assets = File("build/generated/garageAssets/garage")
    private val catalog = Catalog(assets.resolve("pakistan.json").readText(), assets.resolve("artwork.json").readText())
    private val car = catalog.civic().copy(badge = Badge.Model, plate = NumberPlate("AB 123", PlateRegion.Islamabad))

    private fun mark(color: Int): VehicleEmblem {
        val image = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        image.eraseColor(color)
        image.setPixel(0, 0, Color.TRANSPARENT)
        val output = ByteArrayOutputStream()
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        image.recycle()
        return requireNotNull(VehicleEmblem.read(output.toByteArray().inputStream()))
    }

    @Test fun oneCarPerChoiceWithRevertAndNoSharedDataAcrossProfiles() = runBlocking {
        val owner = Preferences(GuestPreferences())
        val guest = Preferences(GuestPreferences())
        val red = car.copy(emblem = mark(Color.RED))
        val blue = catalog.civic().copy(emblem = mark(Color.BLUE))
        owner.editGarage(catalog, { it.save(red).save(blue) }) { true }
        val saved = owner.garage(catalog).first()
        assertEquals(red, saved.main)
        assertEquals(blue, saved.select(blue.id).main)
        assertEquals(red, car.appearanceOf(red))
        assertEquals(car, red.appearanceOf(car))
        assertEquals(0, guest.garage(catalog).first().cars.size)
        owner.editGarage(catalog, { it.remove(red.id) }) { false }
        assertEquals(saved, owner.garage(catalog).first())
        owner.editGarage(catalog, { it.save(car).remove(blue.id) }) { true }
        assertEquals(listOf(car), owner.garage(catalog).first().cars)
        assertFalse(owner.garage(catalog).first().encode().contains("emblem"))
    }

    @Test fun corruptOptionalArtNeverDropsACarAndOnlyTheReplacementCountsTowardsTheBudget() {
        val red = car.copy(emblem = mark(Color.RED))
        val saved = Garage().save(red)
        val size = requireNotNull(red.emblem).encoded.length
        assertTrue(saved.canFit(red, size))
        assertFalse(saved.canFit(catalog.civic().copy(emblem = red.emblem), size))
        assertTrue(saved.canFit(car, 0))
        assertFalse(red.toString().contains(red.emblem.encoded))
        val raw = JSONObject(saved.encode())
        val row = raw.getJSONArray("cars").getJSONObject(0)
        for (bad in listOf(2, "bad", red.emblem.encoded.dropLast(1) + "!", "A".repeat(131073))) {
            row.put("emblem", bad)
            assertEquals(car, catalog.restore(raw.toString()).main)
        }
        assertEquals(car, catalog.restore(Garage().save(car).encode()).main)
    }

    @Test fun refusesChangedOrDeletedCarsAndANewCarCannotBorrowAnEmblem() {
        val red = car.copy(emblem = mark(Color.RED))
        val garage = Garage().save(car)
        assertEquals(red, garage.saveReviewed(red, car).main)
        assertThrows(IllegalArgumentException::class.java) { Garage().saveReviewed(red, null) }
        assertThrows(IllegalArgumentException::class.java) { Garage().saveReviewed(red, car) }
        val changed = garage.save(car.copy(paint = Paint.Blue))
        assertThrows(IllegalArgumentException::class.java) { changed.saveReviewed(red, car) }
    }

    @Test fun closesTheDocumentIfStreamCreationFails() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "failed-emblem.png").apply { writeBytes(byteArrayOf(0)) }
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        var closed = false
        val document = object : AssetFileDescriptor(fd, 0, UNKNOWN_LENGTH) {
            override fun createInputStream(): FileInputStream = throw IOException("Cannot start the stream")
            override fun close() {
                closed = true
                super.close()
            }
        }
        try {
            assertNull(readEmblem { document.emblemStream() })
            assertTrue(closed)
        } finally {
            fd.close()
        }
    }

    @Test fun timesOutOffMainAndCancelsABlockedProvider() = runBlocking {
        val cancelled = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            assertNull(readEmblem(1_000) { signal ->
                signal.setOnCancelListener { cancelled.countDown() }
                release.await(10, TimeUnit.SECONDS)
                null
            })
            assertTrue(cancelled.await(3, TimeUnit.SECONDS))
            var busy = false
            assertNull(readEmblem(onBusy = { busy = true }) { throw AssertionError("A second worker was started") })
            assertTrue(busy)
        } finally { release.countDown() }
    }

    @Test fun takesOnlyOneDocumentForTheOriginalUnlockedUnchangedCar() {
        var allowed = true
        var current = car
        val picker = EmblemImport({ it == current }, { allowed })
        val uri = Uri.parse("content://local.test/emblem")
        allowed = false
        assertNull(picker.begin(car))
        allowed = true
        val old = requireNotNull(picker.begin(car))
        assertNull(picker.begin(car))
        picker.clear()
        val fresh = requireNotNull(picker.begin(car))
        assertFalse(picker.receive(old, uri))
        allowed = false // Picker is returning before the editor regains focus.
        assertTrue(picker.receive(fresh, uri))
        assertFalse(picker.receive(fresh, uri))
        assertFalse(picker.canReview(fresh))
        allowed = true
        assertTrue(picker.canReview(fresh))
        current = car.copy(year = 2017)
        assertNull(picker.finish(fresh, mark(Color.BLUE)))
        assertNull(picker.active)
        current = car
        for (bad in listOf(null, Uri.parse("file:///private.png"), Uri.parse("https://example.invalid/art"))) {
            assertFalse(picker.receive(requireNotNull(picker.begin(car)), bad))
            assertNull(picker.active)
        }
        val locked = requireNotNull(picker.begin(car))
        assertTrue(picker.receive(locked, uri))
        picker.clear()
        assertNull(locked.uri)
        val request = requireNotNull(picker.begin(car))
        assertTrue(picker.receive(request, uri))
        assertNull(picker.finish(locked, mark(Color.RED)))
        assertSame(request, picker.active)
        val blue = mark(Color.BLUE)
        assertEquals(car.copy(emblem = blue), picker.finish(request, blue))
        assertNull(picker.finish(request, blue))
    }

    @Test fun personalArtworkResolvesByChoiceEvenForTwoCarsOfTheSameMake() {
        val context: Context = RuntimeEnvironment.getApplication()
        val red = mark(Color.RED)
        val blue = mark(Color.BLUE)
        for ((art, color) in listOf(red to Color.RED, blue to Color.BLUE)) {
            val badge = requireNotNull(context.brandBadgeImage("Honda", art))
            assertEquals(color, badge.getPixel(96, 64))
            badge.recycle()
        }
        assertNull(context.brandBadgeImage("Nobody", null))
    }
}
