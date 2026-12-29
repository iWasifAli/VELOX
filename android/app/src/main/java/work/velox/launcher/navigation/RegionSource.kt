package work.velox.launcher.navigation

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.net.ssl.HttpsURLConnection

// A base URL is bundled together with the verified manifest in the APK. The
// object store cannot choose the origin, path, expected checksum or final size.
internal class RegionSource(
    base: String, private val pack: Region,
    private val connect: (URI) -> HttpsURLConnection = { it.toURL().openConnection() as HttpsURLConnection },
    private val allowed: () -> Boolean
) : ChunkSource {
    private val current = AtomicReference<HttpsURLConnection?>()

    private val uri = URI.create(base)
    init {
        require(uri.scheme == "https" && uri.host != null && uri.host.contains('.') &&
            uri.rawAuthority == uri.host && uri.query == null && uri.fragment == null &&
            uri.rawPath.matches(Regex("/(?:[A-Za-z0-9_-]+/)*")))
    }

    internal fun objectUri(name: String): URI {
        require(pack.components.any { it.name == name })
        val entry = pack.entry
        return uri.resolve("${entry.region}/${entry.edition}/$name")
    }

    // The WorkManager caller runs on IO. Cancellation must break a blocked
    // response read without running a potentially blocking disconnect on main.
    suspend fun install(store: Regions): Unit = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            val connection = current.getAndSet(null) ?: return@invokeOnCancellation
            Dispatchers.IO.dispatch(EmptyCoroutineContext) { runCatching { connection.disconnect() } }
        }
        if (continuation.isActive) continuation.resumeWith(runCatching {
            store.install(pack, this) { continuation.isActive && allowed() }
        })
    }

    private fun closeConnection(connection: HttpsURLConnection) {
        if (current.compareAndSet(connection, null)) runCatching { connection.disconnect() }
    }

    override fun open(name: String, offset: Long): InputStream {
        val part = pack.components.single { it.name == name }
        require(offset in 0 until part.bytes)
        if (!allowed()) throw IOException("Paused")
        val connection = connect(objectUri(name))
        current.set(connection)
        try {
            if (!allowed()) throw IOException("Paused")
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 16_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            if (!validObjectResponse(offset, part.bytes, connection.responseCode,
                    connection.getHeaderField("Content-Range"), connection.contentLengthLong,
                    connection.contentEncoding)) throw IOException("Region object does not match the requested range")
            return object : FilterInputStream(connection.inputStream) {
                private fun checkAccess() {
                    if (!allowed() || Thread.currentThread().isInterrupted) throw IOException("Paused")
                }
                override fun read(): Int {
                    checkAccess()
                    return super.read()
                }
                override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                    checkAccess()
                    return super.read(buffer, off, len)
                }
                override fun close() {
                    try { super.close() } finally { closeConnection(connection) }
                }
            }
        } catch (e: Exception) {
            closeConnection(connection)
            throw e
        }
    }
}

internal fun validObjectResponse(
    start: Long, bytes: Long, status: Int, range: String?, length: Long, encoding: String?
): Boolean {
    if (start !in 0 until bytes || (length != -1L && length != bytes - start)) return false
    if (encoding != null && !encoding.equals("identity", true)) return false
    return if (start == 0L) status == 200 && range == null
        else status == 206 && range == "bytes $start-${bytes - 1}/$bytes"
}
