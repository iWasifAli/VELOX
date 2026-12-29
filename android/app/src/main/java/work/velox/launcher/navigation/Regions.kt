package work.velox.launcher.navigation

import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val nameFormat = Regex("[a-z0-9][a-z0-9-]{0,47}")
private val hashFormat = Regex("[a-f0-9]{64}")
private val files = listOf("map.pmtiles", "style.json", "search.sqlite", "valhalla.tar")
private const val MAX_MANIFEST = 64 * 1024

private fun checkTransfer(allowed: () -> Boolean) {
    if (!allowed() || Thread.currentThread().isInterrupted) throw IOException("Region transfer cancelled")
}

private fun sha256(input: InputStream, allowed: () -> Boolean = { true }): String {
    val digest = MessageDigest.getInstance("SHA-256")
    input.use {
        val buffer = ByteArray(65536)
        while (true) {
            checkTransfer(allowed)
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun JSONObject.exactNumber(key: String) = get(key).let {
    require(it is Long || it is Int)
    (it as Number).toLong()
}

// Supplied by a reviewed catalog in the signed APK. A network manifest cannot supply its own pin.
data class CatalogEntry(val region: String, val edition: Int, val digest: String) {
    init {
        require(nameFormat.matches(region) && edition > 0 && hashFormat.matches(digest))
    }

    fun verify(raw: ByteArray, appVersion: Int, testData: Boolean = false): Region {
        require(raw.size in 1..MAX_MANIFEST && sha256(raw.inputStream()) == digest)
        val doc = JSONObject(raw.toString(Charsets.UTF_8))
        require(doc.exactNumber("schema") == 1L && doc.getString("region") == region)
        require(doc.exactNumber("edition") == edition.toLong())
        require(doc.exactNumber("minVersionCode") in 1L..appVersion.toLong())
        val pilot = doc.get("pilotOnly")
        require(pilot == false || testData && pilot == true)
        val source = doc.getJSONObject("source")
        val kind = source.getString("kind")
        require(kind == "osm" || testData && kind == "synthetic")
        val attribution = source.getString("attribution")
        require(attribution.isNotBlank() && source.getString("license").isNotBlank())
        require(hashFormat.matches(source.getString("sha256")))
        val bounds = doc.getJSONArray("bounds")
        require(bounds.length() == 4)
        val box = List(4) { bounds.getDouble(it) }
        require(box[0] >= -180 && box[2] <= 180 && box[0] < box[2])
        require(box[1] >= -90 && box[3] <= 90 && box[1] < box[3])
        val parts = doc.getJSONObject("components")
        require(parts.getString("map") == "pmtiles-v3" && parts.getString("routing") == "valhalla-3.6.1")
        require(parts.getString("search") == "fts4-rtree-v1")
        val service = doc.getJSONObject("services")
        require(listOf("map", "search", "routing").all { service.get(it) == true })
        val index = doc.getJSONObject("files")
        require(index.length() == files.size && files.all(index::has))
        val components = files.map { name ->
            val info = index.getJSONObject(name)
            val bytes = info.exactNumber("bytes")
            val sha = info.getString("sha256")
            require(bytes in 1L..(32L shl 30) && hashFormat.matches(sha))
            Component(name, bytes, sha)
        }
        return Region(this, attribution, source.getString("license"), box, components, raw.copyOf(),
            kind == "synthetic", service.get("lanes") == true, service.get("traffic") == true)
    }
}

class Component internal constructor(val name: String, val bytes: Long, val sha: String) {
    fun valid(file: File, allowed: () -> Boolean = { true }) =
        file.isFile && file.length() == bytes && sha256(file.inputStream(), allowed) == sha
}

class Region internal constructor(
    val entry: CatalogEntry, val attribution: String, val license: String, val bounds: List<Double>,
    val components: List<Component>, internal val raw: ByteArray, val synthetic: Boolean,
    val lanes: Boolean, val traffic: Boolean
) {
    val bytes get() = components.sumOf { it.bytes }
    val edition get() = entry.edition
}

fun interface ChunkSource {
    // Return only the requested suffix of the pinned object. Reject a different Content-Range.
    fun open(name: String, offset: Long): InputStream
}

class Lease internal constructor(val region: Region, val directory: File, private val release: () -> Unit) : Closeable {
    private var done = false
    @Synchronized override fun close() {
        if (!done) {
            done = true
            release()
        }
    }
}

// One instance for the app process. Use only on IO dispatchers. A complete edition is immutable.
// The active pointer is replaced atomically after the last verified byte reaches private storage.
class Regions(
    private val root: File, catalog: Set<CatalogEntry>, private val appVersion: Int,
    private val usableBytes: () -> Long = { root.usableSpace },
    private val testData: Boolean = false
) {
    private val approved = catalog.toSet()
    private enum class Operation { Install, Remove }
    private val transfers = ConcurrentHashMap<String, Operation>()

    // An install may run for minutes. Never queue a removal (or another
    // install) behind it, even when a cancelled worker is still unwinding.
    private inline fun <T> exclusive(id: String, operation: Operation, busy: () -> T, block: () -> T): T {
        if (transfers.putIfAbsent(id, operation) != null) return busy()
        return try { block() } finally { transfers.remove(id) }
    }

    private val readers = mutableMapOf<File, Int>()

    private fun folder(id: String): File {
        require(nameFormat.matches(id))
        return File(root, id)
    }

    private fun directory(entry: CatalogEntry) = File(folder(entry.region), entry.digest)

    private fun pointer(id: String): CatalogEntry? {
        val file = File(folder(id), "current")
        if (!file.isFile || file.length() > 100) return null
        val parts = file.readText().split(' ')
        if (parts.size != 2 || !hashFormat.matches(parts[1])) return null
        val edition = parts.first().toIntOrNull() ?: return null
        return approved.firstOrNull { it.region == id && it.edition == edition && it.digest == parts[1] }
    }

    fun hasFiles(id: String) = folder(id).isDirectory

    @Synchronized fun active(id: String): CatalogEntry? =
        if (transfers[id] == Operation.Remove) null else pointer(id)

    fun install(candidate: Region, source: ChunkSource) = install(candidate, source) { true }

    fun install(candidate: Region, source: ChunkSource, allowed: () -> Boolean): Unit = exclusive(
        candidate.entry.region, Operation.Install, busy = { throw IOException("Region in use") }
    ) {
        checkTransfer(allowed)
        val entry = candidate.entry
        require(entry in approved)
        val pack = entry.verify(candidate.raw, appVersion, testData)
        val old = active(entry.region)
        if (old == entry) {
            acquire(entry.region, allowed)?.let { it.close(); return }
            throw IOException("Installed files damaged. Remove the region before retrying.")
        }
        require(old == null || entry.edition > old.edition)
        val dest = directory(entry)
        if (!dest.isDirectory && !dest.mkdirs()) throw IOException("Cannot create region folder")
        val remaining = pack.components.sumOf { part ->
            val file = File(dest, part.name)
            part.bytes - (file.length().takeIf { it in 0..part.bytes } ?: 0L)
        }
        if (usableBytes() < remaining + pack.raw.size + 1_048_576) throw IOException("Not enough space")
        for (part in pack.components) {
            checkTransfer(allowed)
            download(part, File(dest, part.name), source, allowed)
        }
        FileOutputStream(File(dest, "manifest.json")).use { it.write(pack.raw); it.fd.sync() }
        val parent = folder(entry.region)
        val temp = File(parent, "current.new")
        FileOutputStream(temp).use {
            it.write((entry.edition.toString() + " " + entry.digest).toByteArray())
            it.fd.sync()
        }
        synchronized(this) {
            checkTransfer(allowed)
            Files.move(temp.toPath(), File(parent, "current").toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            if (old != null) discardUnused(old)
        }
    }

    private fun download(part: Component, target: File, source: ChunkSource, allowed: () -> Boolean) {
        if (part.valid(target, allowed)) return
        if (target.length() >= part.bytes && !target.delete()) throw IOException("Cannot clear incomplete component")
        val offset = target.length()
        source.open(part.name, offset).use { input ->
            FileOutputStream(target, true).use { output ->
                var remaining = part.bytes - offset
                val buffer = ByteArray(65536)
                while (remaining > 0) {
                    checkTransfer(allowed)
                    val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (n <= 0) throw IOException("Incomplete download")
                    output.write(buffer, 0, n)
                    remaining -= n
                }
                if (input.read() != -1) throw IOException("Unexpected object length")
                output.fd.sync()
            }
        }
        if (!part.valid(target, allowed)) {
            target.delete()
            throw IOException("Region component failed verification")
        }
    }

    fun acquire(id: String): Lease? = acquire(id) { true }

    private fun acquire(id: String, allowed: () -> Boolean): Lease? {
        val entry = synchronized(this) {
            val current = active(id) ?: return null
            val dir = directory(current)
            readers[dir] = (readers[dir] ?: 0) + 1
            current
        }
        var granted = false
        try {
            val dir = directory(entry)
            val manifest = File(dir, "manifest.json")
            if (manifest.length() !in 1..MAX_MANIFEST.toLong()) return null
            val pack = entry.verify(manifest.readBytes(), appVersion, testData)
            if (!pack.components.all { it.valid(File(dir, it.name), allowed) }) return null
            return Lease(pack, dir) { release(entry) }.also { granted = true }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: org.json.JSONException) {
            return null
        } finally {
            if (!granted) release(entry)
        }
    }

    @Synchronized private fun release(entry: CatalogEntry) {
        val path = directory(entry)
        val count = readers.getValue(path)
        if (count == 1) readers.remove(path) else readers[path] = count - 1
        discardUnused(entry)
    }

    private fun discardUnused(entry: CatalogEntry) {
        val dir = directory(entry)
        if (dir !in readers && pointer(entry.region) != entry) dir.deleteRecursively()
    }

    suspend fun remove(id: String, allowed: suspend () -> Boolean): Boolean = exclusive(
        id, Operation.Remove, busy = { false }
    ) {
        val parent = folder(id)
        // New readers now see Remove. Wait only for an in-progress lease
        // registration, without holding the reader monitor over main or disk IO.
        if (synchronized(this) { readers.keys.any { it.parentFile == parent } }) return false
        currentCoroutineContext().ensureActive()
        if (!allowed()) return false
        currentCoroutineContext().ensureActive()
        parent.deleteRecursively()
    }
}
