package work.velox.launcher.trip

import org.json.JSONObject
import work.velox.launcher.sync.*

internal const val MAX_PLACES = 256
internal const val MAX_PARTS = 128

// The local drive association stays inside the encrypted row. A cloud track has no drive ID.
class TrackPart(val tripId: String?, val chunk: TrackChunk) {
    // Completed chunks are immutable. Avoid serializing all past routes for every checkpoint.
    internal val encoded by lazy {
        PortableSettings.tracks(listOf(chunk)).single().value!!.put("tripId", tripId).toString()
    }
}

data class Spot(val latitude: Double, val longitude: Double, val savedAt: Long) {
    fun encode(): String = JSONObject().put("lat", latitude).put("lon", longitude).put("at", savedAt).toString()

    companion object {
        fun decode(raw: String) = JSONObject(raw).run { Spot(getDouble("lat"), getDouble("lon"), getLong("at")) }
    }
}

// Only a personal journal is persisted. The guest constructor intentionally accepts no driver data.
data class Journal(
    val save: Boolean = true,
    val interrupted: Summary? = null,
    val history: List<Summary> = emptyList(),
    val parking: Spot? = null,
    val guest: Boolean = false,
    val places: List<SavedPlace> = emptyList(),
    val tracks: List<TrackPart> = emptyList(),
    val routes: List<FavoriteRoute> = emptyList()
) {
    init {
        require(places.size <= MAX_PLACES && tracks.size <= MAX_PARTS)
        require(routes.size <= MAX_ROUTES)
        require(!guest || tracks.isEmpty() && routes.isEmpty())
    }

    val totalMeters get() = history.sumOf { it.meters }
    fun saving(enabled: Boolean) = if (guest) this else copy(save = enabled, interrupted = interrupted.takeIf { enabled })
    fun checkpoint(summary: Summary) = if (save && !guest && history.none { it.id == summary.id })
        copy(interrupted = summary) else this
    fun finished(summary: Summary): Journal {
        if (guest || !save || history.any { it.id == summary.id }) return this
        return copy(interrupted = null, history = listOf(summary) + history)
    }
    fun favorite(id: String) = copy(history = history.map {
        if (it.id == id) it.copy(favorite = !it.favorite) else it
    })
    fun remove(id: String?): Journal {
        if (id == null) return copy(history = emptyList(),
            tracks = tracks.filter { interrupted != null && it.tripId == interrupted.id })
        if (history.none { it.id == id }) return this
        return copy(history = history.filterNot { it.id == id }, tracks = tracks.filterNot { it.tripId == id })
    }

    internal fun portable(category: Category): List<Portable> {
        require(!guest)
        return when (category) {
            Category.Places -> PortableSettings.places(places)
            Category.Tracks -> {
                require(interrupted == null)
                PortableSettings.tracks(tracks.map { it.chunk })
            }
            Category.Summaries -> PortableSettings.summaries(history)
            else -> throw IllegalArgumentException()
        }
    }

    internal fun restore(category: Category, records: List<RemoteRecord>): Journal {
        require(!guest && interrupted == null)
        return when (category) {
            Category.Places -> copy(places = PortableSettings.restorePlaces(places, records))
            Category.Tracks -> {
                val local = tracks.associateBy { it.chunk.id }
                val merged = PortableSettings.restoreTracks(tracks.map { it.chunk }, records)
                copy(tracks = merged.map { TrackPart(local[it.id]?.tripId, it) })
            }
            Category.Summaries -> {
                val next = PortableSettings.restoreSummaries(history, records)
                val retained = next.mapTo(mutableSetOf()) { it.id }
                // A summary-only restore cannot remove or replace exact coordinates.
                copy(history = next, tracks = tracks.map {
                    if (it.tripId != null && it.tripId !in retained) TrackPart(null, it.chunk) else it
                })
            }
            else -> throw IllegalArgumentException()
        }
    }

    fun park(position: Position, now: Long, epoch: Long, parked: Boolean): Journal =
        if (!guest && position.usable(now, parked)) copy(parking = Spot(position.latitude, position.longitude, epoch))
        else this

    companion object {
        fun guest() = Journal(save = false, guest = true)
    }
}
