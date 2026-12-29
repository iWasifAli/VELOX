package work.velox.launcher.passenger

import java.util.UUID
import work.velox.launcher.link.SharedTrack
import work.velox.launcher.media.MusicBook

internal data class CollectionChoice(val name: String, val ids: List<String>)

internal fun MusicBook.choices() = listOf(
    CollectionChoice("Current queue", queue), CollectionChoice("Favorites", favorites)
) + lists.map { CollectionChoice(it.name, it.songs) }

// Budget 190 escaped UTF-8 bytes per field. The complete 250-track payload
// then fits the 128 KiB transport cap without cutting through a surrogate pair.
private fun String.label(fallback: String): String {
    if (contains("content://", true) || contains("file://", true) || startsWith('/')) return fallback
    val result = StringBuilder()
    var remaining = 190
    val points = codePoints().iterator()
    while (points.hasNext() && result.length < 160) {
        val point = points.nextInt()
        if (Character.isISOControl(point) || point in 0x202a..0x202e ||
            point in 0x2066..0x2069 || point in 0xd800..0xdfff) continue
        remaining -= when {
            point > 0xffff -> 4
            point > 0x7ff -> 3
            point > 0x7f || point == 34 || point == 47 || point == 92 -> 2
            else -> 1
        }
        if (remaining < 0) break
        result.appendCodePoint(point)
    }
    val clean = result.toString().trim()
    return if (clean.startsWith('/') || clean.startsWith('\\') || clean.contains("content:", true) ||
        clean.contains("file:", true)) fallback else clean.ifBlank { fallback }
}

internal class SharedCatalog(book: MusicBook, choice: CollectionChoice) {
    private val files = mutableMapOf<String, String>()
    val tracks = choice.ids.asSequence().distinct().mapNotNull(book.tracks::get)
        .filter { it.available }.take(251).map { track ->
            val id = UUID.randomUUID().toString()
            files[id] = track.id
            SharedTrack(id, track.title.label("Unknown title"), track.artist.label("Unknown artist"))
        }.toList()
    val eligible get() = tracks.size in 1..250
    fun local(id: String) = files[id]
}
