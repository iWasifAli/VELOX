package work.velox.launcher.navigation

import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val word = Regex("[\\p{L}\\p{M}\\p{N}]+")
internal fun literalQuery(text: String): String {
    checkRoute(text.length <= 160, NavigationProblem.Invalid)
    val words = word.findAll(text).map { it.value }.toList()
    checkRoute(words.size in 1..10 && words.all { it.length in 1..64 }, NavigationProblem.Invalid)
    // In FTS4 the prefix marker belongs inside the quoted term.
    return words.joinToString(" ") { "\"${it}*\"" }
}

internal const val LOCAL_SEARCH = """
    SELECT p.id,p.name,p.address,p.locality,p.lat,p.lon
      FROM places_fts
      JOIN places AS p ON p.id=places_fts.docid
      JOIN places_geo AS g ON g.id=p.id
     WHERE places_fts MATCH ?
       AND g.maxLon>=CAST(? AS REAL) AND g.maxLat>=CAST(? AS REAL)
       AND g.minLon<=CAST(? AS REAL) AND g.minLat<=CAST(? AS REAL)
       AND p.lon BETWEEN CAST(? AS REAL) AND CAST(? AS REAL)
       AND p.lat BETWEEN CAST(? AS REAL) AND CAST(? AS REAL)
     ORDER BY p.id LIMIT 25
"""

private fun localPlaces(file: File, region: Region, text: String): List<Place> {
    val (west, south, east, north) = region.bounds.map(Double::toString)
    val args = arrayOf(literalQuery(text), west, south, east, north, west, east, south, north)
    val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    // The default Android corruption handler deletes files. Never change the
    // pinned edition. A failed read must leave recovery to the region manager.
    return SQLiteDatabase.openDatabase(file.path, null, flags, DatabaseErrorHandler {}).use { db ->
        db.rawQuery(LOCAL_SEARCH, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    checkRoute(!cursor.isNull(4) && !cursor.isNull(5))
                    val point = GeoPoint(cursor.getDouble(4), cursor.getDouble(5))
                    checkRoute(point.valid() && point.inside(region.bounds))
                    fun label(column: Int) = cursor.getString(column).orEmpty().also { s ->
                        checkRoute(s.length <= 512 && s.none { it.isISOControl() ||
                            it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' })
                    }
                    add(Place(cursor.getLong(0), label(1), label(2), label(3), point))
                }
            }
        }
    }
}

internal fun interface RouterEngine {
    fun route(archive: File, request: String): String
}

private object Valhalla : RouterEngine {
    @Synchronized override fun route(archive: File, request: String): String {
        checkRoute(archive.isFile && archive.length() > 0)
        val parent = archive.absoluteFile.parentFile?.parentFile ?: throw NavigationFailure(NavigationProblem.Data)
        // Use the private region root, never the immutable lease directory.
        // Only local config is written. Requested positions stay in memory.
        val config = File.createTempFile("routing-", ".json", parent)
        try {
            config.writeText(localConfig(archive))
            return ValhallaBridge.route(request, config.absolutePath)
        } finally {
            config.delete()
        }
    }
}

/**
 * Owns one verified lease for the entire itinerary. Close from IO after the map
 * view has detached. A native request in flight keeps its files until it exits.
 */
class OfflinePlanner internal constructor(
    private val lease: Lease,
    private val engine: RouterEngine
) : Closeable {
    constructor(lease: Lease) : this(lease, Valhalla)

    val region get() = lease.region
    private val serial = Mutex()
    private var closed = false
    private var reading = false

    private suspend fun <T> read(action: () -> T): T = withContext(Dispatchers.IO) {
        serial.withLock {
            synchronized(this@OfflinePlanner) {
                checkRoute(!closed, NavigationProblem.Closed)
                reading = true
            }
            try {
                val result = action()
                currentCoroutineContext().ensureActive()
                synchronized(this@OfflinePlanner) { checkRoute(!closed, NavigationProblem.Closed) }
                result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: NavigationFailure) {
                throw failure
            } catch (_: LinkageError) {
                throw NavigationFailure(NavigationProblem.Unsupported)
            } catch (_: Exception) {
                // Native and SQLite messages may contain paths, coordinates or search terms.
                throw NavigationFailure(NavigationProblem.Data)
            } finally {
                synchronized(this@OfflinePlanner) {
                    reading = false
                    if (closed) lease.close()
                }
            }
        }
    }

    suspend fun search(text: String): List<Place> = read {
        localPlaces(File(lease.directory, "search.sqlite"), region, text)
    }

    suspend fun routes(itinerary: Itinerary): List<RoutePlan> {
        val snapshot = itinerary.copy(stops = itinerary.stops.toList())
        return read {
            val request = routeRequest(snapshot, region.bounds)
            val raw = engine.route(File(lease.directory, "valhalla.tar"), request)
            decodeRoutes(raw, region, snapshot)
        }
    }

    suspend fun reroute(plan: RoutePlan, position: GeoPoint, completedStops: Int): RoutePlan {
        checkRoute(plan.regionDigest == region.entry.digest, NavigationProblem.Coverage)
        return routes(plan.itinerary.remaining(position, completedStops)).first()
    }

    @Synchronized override fun close() {
        if (!closed) {
            closed = true
            if (!reading) lease.close()
        }
    }
}
