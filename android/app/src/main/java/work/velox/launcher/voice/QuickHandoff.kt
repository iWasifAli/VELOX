package work.velox.launcher.voice

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import work.velox.launcher.voice.QuickVoice.Service as PlayerApp

internal class QuickHandoff(val intent: Intent?, val message: String)

// A one-use action, never persisted. A new resolution must still target the
// reviewed activity and operation. In particular, a search cannot become play.
internal class QuickReview(val command: QuickVoice, val preview: QuickHandoff, private val created: Long) {
    val disclosure get() = when (command) {
        is QuickVoice.Music -> "Send “${command.query}” to ${command.service.label}?"
        is QuickVoice.Navigate -> command.destination?.let { "Send “$it” to Google Maps?" }
            ?: "Send your saved Home coordinates to Google Maps?"
    }
    private var used = false

    fun current(now: Long) = now - created in 0L until 15_000L
    fun accept(now: Long): Boolean {
        if (!current(now) || used) return false
        used = true
        return true
    }

    fun matches(intent: Intent): Boolean = preview.intent?.let {
        it.component != null && it.component == intent.component && it.action == intent.action
    } == true
}

internal fun homeDestination(journal: work.velox.launcher.trip.Journal?): String? =
    journal?.takeUnless { it.guest }?.places?.singleOrNull { it.name.trim().equals("Home", true) }
        ?.point?.let { String.format(java.util.Locale.ROOT, "%.6f,%.6f", it.lat, it.lon) }

// Resolution only. The caller must recheck the exact command, component and driver before launch.
@Suppress("DEPRECATION")
private fun Context.target(app: String, intent: Intent): Intent? {
    intent.setPackage(app).addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    val info = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
    if (info.packageName != app || !info.enabled || !info.exported || !info.applicationInfo.enabled ||
        !info.permission.isNullOrEmpty() && checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
        return null
    return intent.setClassName(app, info.name)
}

internal fun resolveQuickVoice(
    context: Context, command: QuickVoice, home: String?, allowed: Boolean, preview: Boolean = false
): QuickHandoff {
    fun unavailable(text: String) = QuickHandoff(null, text)
    return try {
        if (!allowed) return unavailable("Request expired. Please ask again.")
        when (command) {
            is QuickVoice.Navigate -> {
                val destination = command.destination ?: home ?: return unavailable("Save one place named Home in Trips and try again")
                if (!validQuickTarget(destination, destination = true) ||
                    (!preview && (destination.equals("home", true) || destination.equals("my home", true))))
                    return unavailable("Check the destination")
                val uri = Uri.parse("google.navigation:q=" + Uri.encode(destination) + "&mode=d")
                val launch = context.target("com.google.android.apps.maps", Intent(Intent.ACTION_VIEW, uri))
                    ?: return unavailable("Google Maps navigation unavailable")
                QuickHandoff(launch, "Google Maps · Navigation request")
            }
            is QuickVoice.Music -> {
                // MEDIA_PLAY_FROM_SEARCH starts an activity. Even an audio app may open its UI.
                if (!validQuickTarget(command.query, destination = false)) return unavailable("Check the track title")
                val app = command.service
                val play = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
                    .putExtra(MediaStore.EXTRA_MEDIA_TITLE, command.query)
                    .putExtra(SearchManager.QUERY, command.query)
                context.target(app.packageName, play)?.let {
                    return QuickHandoff(it, "${app.label} · Playback request")
                }
                val search = Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, command.query)
                val launch = context.target(app.packageName, search) ?: run {
                    val prefix = when (app) {
                        PlayerApp.Spotify -> "spotify:search:"
                        PlayerApp.YouTube -> "https://www.youtube.com/results?search_query="
                        PlayerApp.YouTubeMusic -> "https://music.youtube.com/search?q="
                    }
                    val uri = Uri.parse(prefix + Uri.encode(command.query))
                    context.target(app.packageName, Intent(Intent.ACTION_VIEW, uri))
                } ?: return unavailable("${app.label} search unavailable")
                QuickHandoff(launch, "${app.label} · Search only")
            }
        }
    } catch (_: RuntimeException) {
        unavailable("App unavailable")
    }
}
