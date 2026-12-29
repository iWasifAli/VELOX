package work.velox.launcher.media

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

data class Track(
    val id: String, val folder: String, val title: String, val artist: String = "",
    val album: String = "", val available: Boolean = true
) {
    fun matches(query: String): Boolean {
        val phrase = query.trim()
        return title.contains(phrase, true) || artist.contains(phrase, true) || album.contains(phrase, true)
    }
}

data class Folder(val uri: String, val volume: String, val label: String) {
    val source get() = if (volume.equals("primary", true)) "Panel" else "Removable"
}

data class Playlist(val name: String, val songs: List<String> = emptyList(), val id: String = UUID.randomUUID().toString())

enum class Loop { Off, All, One }
enum class Transport { Play, Pause, Toggle, Previous, Next }
data class Cursor(
    val track: String? = null, val position: Long = 0L, val shuffle: Boolean = false, val loop: Loop = Loop.Off
)

data class QueueDecisions(val session: UUID, val outcomes: Map<UUID, Boolean> = emptyMap())

data class MusicBook(
    val folders: List<Folder> = emptyList(),
    val tracks: Map<String, Track> = emptyMap(),
    val favorites: List<String> = emptyList(),
    val lists: List<Playlist> = emptyList(),
    val queue: List<String> = emptyList(),
    val decisions: QueueDecisions? = null
) {
    // Never discard a playlist entry because a device was absent during a scan.
    fun scanned(folder: Folder, found: List<Track>) = scanned(mapOf(folder to found))

    // Merge every folder once, keeping unavailable references and the previous book on failure.
    internal fun scanned(results: Map<Folder, List<Track>>): MusicBook {
        val roots = results.keys.mapTo(mutableSetOf()) { it.uri }
        val next = tracks.toMutableMap()
        for ((id, track) in tracks) {
            if (track.available && track.folder in roots) next[id] = track.copy(available = false)
        }
        for ((folder, found) in results) for (track in found) {
            if (track.folder != folder.uri) continue
            if (track.id !in next && next.size >= MAX_TRACKS) throw ScanLimit()
            next[track.id] = track
        }
        return copy(folders = folders.filterNot { it.uri in roots } + results.keys, tracks = next)
    }

    fun unavailable(id: String): MusicBook {
        val track = tracks[id] ?: return this
        return copy(tracks = tracks + (id to track.copy(available = false)))
    }

    fun forget(folder: Folder): MusicBook {
        val next = tracks.filterValues { it.folder != folder.uri }
        return copy(folders = folders - folder, tracks = next, favorites = favorites.filter(next::containsKey),
            lists = lists.map { it.copy(songs = it.songs.filter(next::containsKey)) }, queue = queue.filter(next::containsKey))
    }

    fun favorite(id: String) = when {
        id !in tracks -> this
        id in favorites -> copy(favorites = favorites - id)
        else -> copy(favorites = favorites + id)
    }

    fun save(list: Playlist): MusicBook {
        if (list.name.isBlank() || list.name.length > 80 || list.songs.any { it !in tracks }) return this
        val clean = list.copy(name = list.name.trim(), songs = list.songs.distinct())
        return copy(lists = if (lists.none { it.id == clean.id }) lists + clean
            else lists.map { if (it.id == clean.id) clean else it })
    }

    // A driver edit may retain or remove existing repeats but cannot accidentally create new ones.
    fun queued(ids: List<String>): MusicBook {
        val remaining = queue.groupingBy { it }.eachCount().toMutableMap()
        return copy(queue = ids.filter { id ->
            val count = remaining[id] ?: 1
            remaining[id] = count - 1
            count > 0 && id in tracks
        })
    }

    fun outcome(session: UUID, request: UUID) = decisions?.takeIf { it.session == session }?.outcomes?.get(request)

    fun decide(session: UUID, request: UUID, song: String?): MusicBook {
        val history = decisions?.takeIf { it.session == session } ?: QueueDecisions(session)
        if (request in history.outcomes) return this
        val track = song?.let(tracks::get)?.takeIf(Track::available)
        return copy(
            queue = if (track == null) queue else queue + track.id,
            decisions = history.copy(outcomes = history.outcomes + (request to (track != null)))
        )
    }
    fun playable() = queue.mapNotNull { tracks[it]?.takeIf(Track::available) }
    fun adjacent(current: String?, next: Boolean): Track? {
        val index = queue.indexOf(current)
        if (index == -1) return null
        val positions = if (next) (index + 1)..queue.lastIndex else index - 1 downTo 0
        return positions.firstNotNullOfOrNull { tracks[queue[it]]?.takeIf(Track::available) }
    }

    fun folder(song: Track) = folders.find { it.uri == song.folder }

    fun encode(): String = JSONObject()
        .put("folders", JSONArray(folders.map { JSONArray(listOf(it.uri, it.volume, it.label)) }))
        .put("tracks", JSONArray(tracks.values.map { JSONArray(listOf(it.id, it.folder, it.title, it.artist, it.album)) }))
        .put("favorites", JSONArray(favorites))
        .put("lists", JSONArray(lists.map { JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songs)) }))
        .put("queue", JSONArray(queue))
        .put("decisions", decisions?.let { history ->
            JSONObject().put("session", history.session.toString()).put("outcomes",
                JSONArray(history.outcomes.map { (id, result) -> JSONArray().put(id.toString()).put(result) }))
        }).toString()

    companion object {
        fun decode(raw: String?): MusicBook {
            if (raw == null) return MusicBook()
            return try {
                val root = JSONObject(raw)
                val folders = root.getJSONArray("folders").read { i ->
                    getJSONArray(i).run { Folder(getString(0), getString(1), getString(2)) }
                }
                val sources = folders.map { it.uri }.toSet()
                // Verify persisted grants and current media before enabling restored entries.
                val tracks = root.getJSONArray("tracks").read { i ->
                    getJSONArray(i).run { Track(getString(0), getString(1), getString(2), getString(3), getString(4), false) }
                }.filter { it.folder in sources }.associateBy { it.id }
                fun ids(list: JSONArray) = list.read { i -> getString(i) }.distinct().filter(tracks::containsKey)
                val lists = root.getJSONArray("lists").read { i ->
                    getJSONObject(i).run { Playlist(getString("name"), ids(getJSONArray("songs")), getString("id")) }
                }
                val queue = root.getJSONArray("queue").read { getString(it) }.filter(tracks::containsKey)
                val history = root.optJSONObject("decisions")?.let { stored ->
                    try {
                        QueueDecisions(UUID.fromString(stored.getString("session")),
                            stored.getJSONArray("outcomes").read { index ->
                                getJSONArray(index).run { UUID.fromString(getString(0)) to getBoolean(1) }
                            }.toMap())
                    } catch (_: IllegalArgumentException) { null } catch (_: JSONException) { null }
                }
                MusicBook(folders, tracks, ids(root.getJSONArray("favorites")), lists, queue, history)
            } catch (_: JSONException) { MusicBook() }
        }
        private fun <T> JSONArray.read(action: JSONArray.(Int) -> T) = List(length()) { action(it) }
    }
}

fun List<String>.move(id: String, delta: Int): List<String> {
    return moveAt(indexOf(id), delta)
}

// Map the exact occurrence, including when two entries have the same URI.
internal class QueueEdit(private val at: Int, private val delta: Int?) {
    fun <T> apply(values: List<T>): List<T> = if (delta == null)
        values.filterIndexed { index, _ -> index != at } else values.moveAt(at, delta)

    fun newIndex(book: MusicBook, current: Int): Int {
        val slots = book.queue.indices.filter { book.tracks[book.queue[it]]?.available == true }
        val playing = slots.getOrNull(current) ?: return -1
        val playable = slots.toSet()
        return apply(book.queue.indices.toList()).filter { it in playable }.indexOf(playing)
    }
}

fun <T> List<T>.moveAt(from: Int, delta: Int): List<T> {
    val to = from + delta
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

// A deliberate pause during a call must clear the player's resume intent.
fun Transport.shouldPause(busy: Boolean, wantsPlay: Boolean) =
    this == Transport.Pause || this == Transport.Toggle && (busy || wantsPlay)
