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
    val music = listOf(book, last, position, shuffle, loop)
    val presets = prefix + "presets"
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
internal fun MediaKeys.erase(commit: (List<String>) -> Boolean, reconcile: () -> Boolean): Boolean {
    if (!commit(music)) return false
    try { reconcile() } catch (_: RuntimeException) { /* Retry on next start. */ }
    return true
}
