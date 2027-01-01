package work.velox.launcher.link

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import work.velox.launcher.readCancellable

enum class LinkProblem {
    LockRequired, UnlockRequired, ProtectionUnavailable, Unreadable, Offline,
    Expired, NotLinked, Denied, Conflict, Limited, Invalid, Rejected, Storage
}

class LinkFailure(val problem: LinkProblem) : Exception(problem.name)

internal fun fail(problem: LinkProblem): Nothing = throw LinkFailure(problem)
internal fun validate(valid: Boolean) {
    if (!valid) fail(LinkProblem.Invalid)
}

internal fun origin(value: String): Boolean {
    val uri = try { URI.create(value) } catch (_: IllegalArgumentException) { return false }
    val host = uri.host ?: return false
    return value == "https://$host" && host.contains('.') && host.length <= 253 &&
        host.matches(Regex("[a-z0-9.-]+"))
}

internal class Reply(val code: Int, val json: JSONObject = JSONObject(), val retryAfterMs: Long? = null) {
    fun requireCode(code: Int): JSONObject {
        if (this.code != code) fail(when (this.code) {
            401 -> LinkProblem.NotLinked
            403 -> LinkProblem.Denied
            409 -> LinkProblem.Conflict
            410 -> LinkProblem.Expired
            429 -> LinkProblem.Limited
            in 500..599 -> LinkProblem.Offline
            else -> LinkProblem.Rejected
        })
        return json
    }
}

internal fun interface Transport {
    suspend fun request(method: String, path: String, body: JSONObject?, bearer: String?): Reply
}

internal class HttpsTransport(private val endpoint: String, private val authKey: String? = null) : Transport {
    init { require(origin(endpoint)) }

    override suspend fun request(method: String, path: String, body: JSONObject?, bearer: String?): Reply {
        val prefix = if (authKey != null) {
            validate(method == "POST" && path in setOf("otp", "verify", "logout?scope=local"))
            "auth/v1"
        } else "v1"
        val url = URI.create("$endpoint/$prefix/$path").toURL()
        val connection = url.openConnection() as HttpsURLConnection
        return connection.readCancellable { send(connection, method, path, body, bearer) }
    }

    private fun send(connection: HttpsURLConnection, method: String, path: String, body: JSONObject?, bearer: String?): Reply {
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.requestMethod = method
            connection.connectTimeout = 6_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("User-Agent", "VELOX-Panel")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-store")
            if (authKey != null) connection.setRequestProperty("apikey", authKey)
            if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                val bytes = body.toString().toByteArray()
                validate(bytes.size <= 128 * 1024)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val code = connection.responseCode
            if (code == 429 && method == "POST" && path == "sync") {
                val date = connection.getHeaderFieldDate("Retry-After", -1L)
                return Reply(code, retryAfterMs = date.takeIf { it > 0 })
            }
            if (code !in 200..203) return Reply(code)
            val maxBytes = if (path == "conditions") 64 * 1024 else 256 * 1024
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n == -1) break
                    validate(n > 0 && output.size() + n <= maxBytes)
                    output.write(buffer, 0, n)
                }
            }
            return Reply(code, JSONObject(output.toString("UTF-8")))
        } catch (_: IOException) {
            fail(LinkProblem.Offline)
        }
    }
}
