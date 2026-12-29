package work.velox.launcher.media

import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

// Keep the original panel driver's keys. A guest has no keys, even on a shared device.
internal fun mediaKeys(owner: String?): MediaKeys? = when {
    owner == "local" -> MediaKeys("")
    owner == null || runCatching { UUID.fromString(owner).toString() }.getOrNull() != owner -> null
    else -> MediaKeys("$owner/")
}

internal class MediaKeys(prefix: String) {
    val book = prefix + "book"
    val last = prefix + "last"
    val position = prefix + "position"
    val shuffle = prefix + "shuffle"
    val loop = prefix + "loop"
    val playback = listOf(last, position, shuffle, loop)
    val music = listOf(book) + playback
    val presets = prefix + "presets"
}

// A position is present even if the user cleared the current song. A stale
// legacy track must never replace that newer decision after an interrupted move.
internal fun MediaKeys.restoreCursor(
    queue: List<String>, saved: Map<String, *>, legacy: Map<String, *>,
    migrate: (Cursor) -> Boolean, clearLegacy: (List<String>) -> Unit
): Cursor {
    val data = if (position in saved) saved else legacy
    val cursor = Cursor(
        (data[last] as? String)?.takeIf { it in queue },
        (data[position] as? Long ?: 0L).coerceAtLeast(0),
        data[shuffle] as? Boolean ?: false,
        Loop.entries.getOrElse(data[loop] as? Int ?: 0) { Loop.Off }
    )
    if (playback.any(legacy::containsKey) && migrate(cursor)) clearLegacy(playback)
    return cursor
}

// Android grants belong to the app. Only inspect folder references during cleanup.
// Never treat unreadable data from another profile as an empty library.
internal fun savedMusicRoots(all: Map<String, *>): List<Folder>? = try {
    buildList {
        for ((key, value) in all) {
            if (key != "book" && !key.endsWith("/book")) continue
            val folders = JSONObject(value as? String ?: return null).getJSONArray("folders")
            for (i in 0 until folders.length()) {
                val row = folders.getJSONArray(i)
                add(Folder(row.getString(0), row.getString(1), row.getString(2)))
            }
        }
    }
} catch (_: JSONException) { null }

// A driver can still be removed if another library is unreadable. The next
// player initialization retries app-wide folder cleanup and reports failures.
internal fun MediaKeys.erase(
    clearPlayback: (List<String>) -> Boolean, clearLibrary: (List<String>) -> Boolean, reconcile: () -> Boolean
): Boolean {
    if (!clearPlayback(playback) || !clearLibrary(music)) return false
    try { reconcile() } catch (_: RuntimeException) { /* Retry on next start. */ }
    return true
}
