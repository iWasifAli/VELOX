package work.velox.launcher.updates

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import work.velox.launcher.readCancellable
import javax.net.ssl.HttpsURLConnection

internal fun interface Assets {
    suspend fun read(url: String, consume: (InputStream) -> Unit)
}

internal suspend fun Assets.bytes(url: String, limit: Int): ByteArray {
    val target = ByteArrayOutputStream()
    read(url) { source -> source.chunks(limit.toLong()) { bytes, count -> target.write(bytes, 0, count) } }
    return target.toByteArray()
}

internal fun InputStream.chunks(limit: Long, write: (ByteArray, Int) -> Unit) {
    val buffer = ByteArray(64 * 1024)
    var remaining = limit
    while (true) {
        val count = read(buffer, 0, minOf(remaining + 1, buffer.size.toLong()).toInt())
        if (count == -1) return
        require(count > 0 && count <= remaining)
        write(buffer, count)
        remaining -= count
    }
}

internal const val PREVIEW_DISCOVERY_URL = "https://velox-sepia-pi.vercel.app/api/preview"
internal const val MAX_PREVIEW_TAG_BYTES = 100

internal object PreviewDiscovery : Assets {
    internal fun trusted(uri: URI) = uri.toString() == PREVIEW_DISCOVERY_URL

    override suspend fun read(url: String, consume: (InputStream) -> Unit) {
        val uri = URI.create(url)
        require(trusted(uri))
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        connection.readCancellable {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("User-Agent", "VELOX-Update")
            connection.setRequestProperty("Cache-Control", "no-cache")
            if (connection.responseCode != 200) throw IOException("Preview discovery unavailable")
            connection.inputStream.use(consume)
        }
    }
}

internal object GitHubAssets : Assets {
    private val hosts = setOf(
        "github.com", "release-assets.githubusercontent.com",
        "objects.githubusercontent.com", "github-releases.githubusercontent.com"
    )

    internal fun trusted(uri: URI) = uri.scheme == "https" && uri.rawAuthority in hosts &&
        uri.rawAuthority == uri.host && uri.rawFragment == null

    override suspend fun read(url: String, consume: (InputStream) -> Unit) {
        var uri = URI.create(url)
        repeat(5) {
            require(trusted(uri))
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            val done = connection.readCancellable {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", "VELOX-Update")
                connection.setRequestProperty("Cache-Control", "no-cache")
                when (connection.responseCode) {
                    200 -> {
                        connection.inputStream.use(consume)
                        true
                    }
                    301, 302, 303, 307, 308 -> {
                        uri = uri.resolve(requireNotNull(connection.getHeaderField("Location")))
                        false
                    }
                    else -> throw IOException("Release asset unavailable")
                }
            }
            if (done) return
        }
        throw IOException("Too many release redirects")
    }
}
