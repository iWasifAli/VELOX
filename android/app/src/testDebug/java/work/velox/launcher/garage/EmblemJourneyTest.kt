package work.velox.launcher.garage

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import work.velox.launcher.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], qualifiers = "w1024dp-h600dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmblemJourneyTest {
    @get:Rule(order = 0) internal val receiver = GrantReceiver()
    @get:Rule(order = 1) internal val isolated = IsolatedDriverPreferences()
    @get:Rule(order = 2) val still = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        }
    }
    @get:Rule(order = 3) val panel = createAndroidComposeRule<MainActivity>()

    private class LocalPng(private val file: File) : ContentProvider() {
        val reads = AtomicInteger()
        override fun onCreate() = true
        override fun getType(uri: Uri) = "image/png"
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            reads.incrementAndGet()
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    @Test(timeout = 90_000) fun returnReviewSaveRemoveAndRejectALateSelection() {
        val host = panel.showSavedDesign()
        val cockpit = host.cockpit
        val app = panel.activity.application
        val file = File(app.cacheDir, "sample.png")
        val image = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.GREEN)
        image.setPixel(0, 0, Color.TRANSPARENT)
        file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        image.recycle()
        val doc = LocalPng(file)
        val uri = Uri.parse("content://emblem.test/document/123")
        doc.attachInfo(app, ProviderInfo().apply { authority = uri.authority })
        ShadowContentResolver.registerProviderInternal(uri.authority!!, doc)
        fun await(done: () -> Boolean) = panel.waitUntil(10_000) { panel.waitForIdle(); done() }
        fun tap(label: String) = panel.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        await { cockpit.screen.value.catalog != null }
        val catalog = requireNotNull(cockpit.screen.value.catalog)
        val car = catalog.civic()
        runBlocking { Preferences(app, "local").editGarage(catalog, { it.save(car) }) { true } }
        await { cockpit.screen.value.garage.main == car }
        fun garage() = panel.runOnIdle { cockpit.open(Page.Garage) }
        fun choose(locked: Boolean) {
            tap("Choose local PNG")
            panel.waitForIdle()
            val picker = shadowOf(panel.activity)
            val launch = requireNotNull(picker.nextStartedActivityForResult)
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, launch.intent.action)
            assertEquals("image/png", launch.intent.type)
            assertTrue(launch.intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
            panel.runOnIdle {
                panel.activity.onWindowFocusChanged(false)
                if (locked) host.resetForLockOrWake(cockpit)
                picker.receiveResult(launch.intent, Activity.RESULT_OK, Intent().setData(uri))
                panel.activity.onWindowFocusChanged(true)
            }
            assertEquals(Page.Drive, cockpit.screen.value.page)
        }
        garage()
        panel.onNodeWithText("Primary · ${car.title}").assertIsDisplayed().performClick()
        choose(false)
        assertEquals(0, doc.reads.get())
        garage()
        tap("Review emblem")
        val preview = panel.onNodeWithContentDescription("Personal emblem preview")
        await { preview.isDisplayed() || cockpit.emblems.active == null }
        assertEquals(1, doc.reads.get())
        preview.assertIsDisplayed()
        assertEquals(car, cockpit.screen.value.garage.main)
        tap("Preview on car")
        assertEquals(car, cockpit.screen.value.garage.main)
        tap("Save changes")
        await { cockpit.screen.value.garage.main?.emblem != null }
        tap("Remove personal emblem")
        tap("Revert appearance")
        tap("Remove personal emblem")
        tap("Save changes")
        await { cockpit.screen.value.garage.main == car }
        choose(true)
        assertNull(cockpit.emblems.active)
        assertEquals(1, doc.reads.get())
        assertEquals(car, cockpit.screen.value.garage.main)
    }
}
