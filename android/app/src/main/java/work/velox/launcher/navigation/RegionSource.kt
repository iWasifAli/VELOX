package work.velox.launcher.navigation

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

// A base URL is bundled together with the verified manifest in the APK. The
// object store cannot choose the origin, path, expected checksum or final size.
internal class RegionSource(
    base: String, private val pack: Region, private val allowed: () -> Boolean
) : ChunkSource {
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

    override fun open(name: String, offset: Long): InputStream {
        val part = pack.components.single { it.name == name }
        require(offset in 0 until part.bytes)
        if (!allowed()) throw IOException("Paused")
        val connection = objectUri(name).toURL().openConnection() as HttpsURLConnection
        try {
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
                    try { super.close() } finally { connection.disconnect() }
                }
            }
        } catch (e: Exception) {
            connection.disconnect()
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
