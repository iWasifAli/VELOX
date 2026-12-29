package work.velox.launcher.trip

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import work.velox.launcher.nowMs
import java.util.UUID
import work.velox.launcher.sync.*

data class TripScreen(
    val journal: Journal? = null,
    val active: Drive? = null,
    val now: Long = 0,
    val arrival: Summary? = null,
    val pending: Boolean = false,
    val recording: Boolean = false,
    val error: String? = null
) {
    fun line(miles: Boolean): String? = active?.let {
        distance(it.meters, miles) + (if (it.partial) " *" else "") + " · " + duration(it.elapsed(now))
    }
}

// Inputs arrive on the main thread from the same validated foreground GPS stream as speed.
// Snapshots replace one another. The serial writer cannot restore an older checkpoint after finish.
class Trips internal constructor(
    private val store: JournalStore?,
    private val scope: CoroutineScope
) {
    private val snapshots = Channel<Journal>(Channel.CONFLATED)
    private val state = MutableStateFlow(TripScreen())
    val screen = state.asStateFlow()
    private var current: TripScreen
        get() = state.value
        set(value) { state.value = value }
    private var loading = false
    private var lastSaved = 0L
    private var point: Position? = null
    private var nextSample = 0L
    private var part: TrackPart? = null
    val recording get() = current.recording
    val running get() = current.active != null

    init {
        if (store != null) scope.launch {
            for (journal in snapshots) {
                try {
                    withContext(Dispatchers.IO) { store.write(journal) }
                    if (current.journal === journal) current = current.copy(pending = false, error = null)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (current.journal === journal) current = current.copy(pending = false,
                        error = "Could not save changes. Check panel storage and retry.")
                }
            }
        }
    }

    fun open() {
        if (loading || current.journal != null) return
        loading = true
        scope.launch {
            try {
                val journal = withContext(Dispatchers.IO) { store?.load() ?: Journal.guest() }
                current = current.copy(journal = journal, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                current = current.copy(error = "Private journal unavailable. Existing records have been left untouched.")
            } finally { loading = false }
        }
    }

    fun temporary() {
        if (current.journal == null && !loading) current = TripScreen(journal = Journal.guest())
    }

    private fun save(journal: Journal) {
        current = current.copy(journal = journal, pending = !journal.guest, error = null)
        // StateFlow keeps the first instance for equal pending values. Queue the same instance.
        if (!journal.guest) snapshots.trySend(requireNotNull(current.journal))
    }

    fun retry() { current.journal?.let(::save) ?: open() }

    fun start(now: Long = nowMs(), epoch: Long = System.currentTimeMillis()) {
        val journal = current.journal ?: return
        if (running || journal.interrupted != null) return
        begin(Drive.start(epoch, now), now)
    }

    fun resume(now: Long = nowMs()) {
        if (running) return
        val interrupted = current.journal?.interrupted ?: return
        begin(interrupted.resume(now), now)
    }

    private fun begin(drive: Drive, now: Long) {
        current = current.copy(active = drive, now = now, arrival = null)
        checkpoint(now)
    }

    fun finish(now: Long = nowMs()) {
        val journal = current.journal ?: return
        val summary = current.active?.tick(now)?.summary(now) ?: journal.interrupted?.copy(partial = true) ?: return
        val finished = withTrack(journal).finished(summary)
        part = null
        current = current.copy(active = null, arrival = summary, recording = false)
        if (journal.save) save(finished)
    }

    fun record(enabled: Boolean, now: Long = nowMs()): Boolean {
        val journal = current.journal ?: return false
        if (!running || !journal.save || journal.guest) return false
        if (enabled == recording) return true
        if (enabled && journal.tracks.size >= MAX_PARTS) return false
        if (!enabled) checkpoint(now)
        part = null
        nextSample = now
        current = current.copy(recording = enabled)
        return true
    }

    private fun withTrack(journal: Journal): Journal {
        val latest = part ?: return journal
        return journal.copy(tracks = listOf(latest) + journal.tracks.filterNot { it.chunk.id == latest.chunk.id })
    }

    fun fix(at: Long, speed: Float?, now: Long, position: Position? = null,
            track: Position? = null, epoch: Long = System.currentTimeMillis()) {
        point = position?.takeIf { speed != null && it.usable(now, true) }
        val drive = current.active ?: return
        val next = drive.measure(at, speed, now)
        current = current.copy(active = next, now = now)
        if (!recording || track == null || track.elapsedMs != at || !track.fresh(now) ||
            speed == null || speed !in 0f..125f || at < nextSample) return
        val timestamp = epoch - (now - at)
        val chunk = part?.chunk
        if (timestamp !in 0..253_402_300_799_999L || timestamp <= (chunk?.points?.last()?.at ?: -1L)) return
        val points = chunk?.points.orEmpty() + Sample(track.latitude, track.longitude, timestamp)
        part = TrackPart(drive.id, TrackChunk(chunk?.id ?: UUID.randomUUID().toString(), points))
        nextSample = at + 10_000
        if (points.size >= 128) {
            checkpoint(now)
            part = null
            if (current.journal!!.tracks.size >= MAX_PARTS) current = current.copy(recording = false)
        }
    }

    fun tick(now: Long) {
        val drive = current.active ?: return
        val next = drive.tick(now)
        if (next !== drive || current.now / 1000 != now / 1000)
            current = current.copy(active = next, now = now)
        if (now - lastSaved >= 15_000) checkpoint(now)
    }

    fun clearPosition() { point = null }

    fun lost(now: Long) {
        point = null
        val active = current.active ?: return
        current = current.copy(active = active.lost(), now = now, recording = false)
        checkpoint(now)
        part = null
    }

    private fun checkpoint(now: Long) {
        lastSaved = now
        val journal = current.journal ?: return
        val drive = current.active ?: return
        if (journal.save) save(withTrack(journal).checkpoint(drive.summary(now)))
    }

    fun saving(enabled: Boolean) {
        val journal = current.journal ?: return
        if (journal.guest || running || journal.interrupted != null) return
        save(journal.saving(enabled))
    }

    fun park(): Boolean {
        val journal = current.journal ?: return false
        val location = point ?: return false
        val next = journal.park(location, nowMs(), System.currentTimeMillis(), true)
        if (next === journal) return false
        save(next)
        return true
    }

    fun savePlace(name: String, latitude: Double, longitude: Double): Boolean {
        val journal = current.journal ?: return false
        if (journal.places.size >= MAX_PLACES) return false
        val place = SavedPlace(UUID.randomUUID().toString(), name.trim(),
            Sample(latitude, longitude, System.currentTimeMillis()))
        if (runCatching { PortableSettings.places(listOf(place)) }.isFailure) return false
        save(journal.copy(places = listOf(place) + journal.places))
        return true
    }

    fun favoriteRoute(route: FavoriteRoute): Boolean {
        val journal = current.journal ?: return false
        if (journal.guest || journal.routes.size >= MAX_ROUTES ||
            journal.routes.any { it.name.equals(route.name, ignoreCase = true) }) return false
        save(journal.copy(routes = (journal.routes + route).sortedBy { it.name.lowercase() }))
        return true
    }

    fun removeRoute(id: String) {
        val journal = current.journal ?: return
        save(journal.copy(routes = journal.routes.filterNot { it.id == id }))
    }

    fun removePlace(id: String) {
        val journal = current.journal ?: return
        save(journal.copy(places = journal.places.filterNot { it.id == id }))
    }

    fun removeTrack(id: String?) {
        val journal = current.journal ?: return
        if (running) return
        save(journal.copy(tracks = journal.tracks.filterNot { id == null || it.chunk.id == id }))
    }

    internal suspend fun restore(category: Category, records: List<RemoteRecord>, allowed: () -> Boolean) {
        val journal = requireNotNull(current.journal)
        require(!journal.guest && journal.interrupted == null && !running && !current.pending && current.error == null)
        val next = withContext(Dispatchers.Default) { journal.restore(category, records) }
        require(allowed() && current.journal === journal && !running && !current.pending && current.error == null)
        current = current.copy(arrival = null)
        save(next)
    }

    fun clearParking() { current.journal?.let { save(it.copy(parking = null)) } }
    fun favorite(id: String) { current.journal?.let { save(it.favorite(id)) } }
    fun remove(id: String?) {
        val journal = current.journal ?: return
        if (id == null || current.arrival?.id == id) current = current.copy(arrival = null)
        save(journal.remove(id))
    }
}
