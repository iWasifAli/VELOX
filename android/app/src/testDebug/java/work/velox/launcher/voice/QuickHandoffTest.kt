package work.velox.launcher.voice

import android.app.Application
import android.app.SearchManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.MediaStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import work.velox.launcher.voice.QuickVoice.Service as PlayerApp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30], manifest = Config.NONE)
class QuickHandoffTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun handler(pkg: String, action: String, scheme: String? = null, exported: Boolean = true) {
        val suffix = ".Quick" + action.substringAfterLast('.')
        val pm = shadowOf(app.packageManager)
        val target = ComponentName(pkg, pkg + suffix)
        pm.addOrUpdateActivity(ActivityInfo().apply {
            packageName = pkg
            this.name = target.className
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
            this.exported = exported
        })
        pm.addIntentFilterForActivity(target, IntentFilter(action).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            if (scheme != null) addDataScheme(scheme)
        })
    }

    @Test fun playbackRequestsAreExplicitParkedAndNeverRoutedToAnotherPlayer() {
        val play = MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
        for (player in PlayerApp.entries) {
            val command = QuickVoice.Music(player, "My Song")
            assertNull(resolveQuickVoice(app, command, null, true).intent)
            handler(player.packageName, play)
            assertNull(resolveQuickVoice(app, command, null, false).intent)
            val intent = requireNotNull(resolveQuickVoice(app, command, null, true).intent)
            assertEquals(player.packageName, intent.component!!.packageName)
            assertEquals(play, intent.action)
            assertEquals("My Song", intent.getStringExtra(SearchManager.QUERY))
            assertEquals(MediaStore.Audio.Media.ENTRY_CONTENT_TYPE, intent.getStringExtra(MediaStore.EXTRA_MEDIA_FOCUS))
        }
    }

    @Test fun fallbackOnlyOpensSearchInTheNamedApp() {
        val appId = PlayerApp.YouTube.packageName
        handler("test.browser", Intent.ACTION_VIEW, "https")
        handler(appId, MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, exported = false)
        val command = QuickVoice.Music(PlayerApp.YouTube, "A & B")
        assertNull(resolveQuickVoice(app, command, null, true).intent)
        handler(appId, Intent.ACTION_VIEW, "https")
        val fallback = resolveQuickVoice(app, command, null, true)
        assertTrue(fallback.message.contains("Search only"))
        assertEquals(appId, fallback.intent?.component?.packageName)
        assertEquals("A & B", fallback.intent?.data?.getQueryParameter("search_query"))
        handler(appId, Intent.ACTION_SEARCH)
        assertEquals(Intent.ACTION_SEARCH, resolveQuickVoice(app, command, null, true).intent?.action)
    }

    @Test fun aReviewIsPrivateExpiresOnceAndBindsTheResolvedAppAndAction() {
        val command = QuickVoice.Music(PlayerApp.Spotify, "Private title")
        handler(command.service.packageName, Intent.ACTION_SEARCH)
        val preview = resolveQuickVoice(app, command, null, true)
        val intent = requireNotNull(preview.intent)
        val check = QuickReview(command, preview, 10)
        assertFalse(command.toString().contains(command.query))
        assertFalse(check.toString().contains(command.query))
        assertTrue(check.disclosure.contains(command.query))
        assertTrue(check.matches(intent))
        assertFalse(check.matches(Intent(intent).setAction(Intent.ACTION_VIEW)))
        assertFalse(check.matches(Intent(intent).setClassName("other", "Changed")))
        assertFalse(check.current(9))
        assertFalse(check.current(15_010))
        assertTrue(check.accept(15_009))
        assertFalse(check.accept(15_009))
        assertFalse(QuickReview(command, preview, 10).accept(15_010))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun navigationUsesOnlyMapsAndNeverInventsHome() {
        val maps = "com.google.android.apps.maps"
        val command = QuickVoice.Navigate(null)
        assertNull(resolveQuickVoice(app, command, "24.5,67.1", true).intent)
        handler(maps, Intent.ACTION_VIEW, "google.navigation")
        for (missing in listOf(null, "", "Home", "100,200", "a&mode=w")) {
            assertNull(resolveQuickVoice(app, command, missing, true).intent)
        }
        assertNull(resolveQuickVoice(app, command, "24.5,67.1", false).intent)
        val home = requireNotNull(resolveQuickVoice(app, command, "24.5,67.1", true).intent)
        assertEquals(maps, home.component!!.packageName)
        assertEquals("google.navigation:q=24.5%2C67.1&mode=d", home.dataString)
        val place = "مینار & Park #2"
        val intent = resolveQuickVoice(app, QuickVoice.Navigate(place), null, true).intent
        assertEquals("google.navigation:q=" + Uri.encode(place) + "&mode=d", intent?.dataString)
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
