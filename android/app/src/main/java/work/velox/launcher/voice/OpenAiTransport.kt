package work.velox.launcher.voice

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import work.velox.launcher.LocalCommand

internal fun interface Provider {
    suspend fun request(access: Access, input: Request?): LocalCommand?
}

internal object OpenAiTransport : Provider {
    override suspend fun request(access: Access, input: Request?): LocalCommand? {
        val bytes = payload(access.model, input)
        val reply = withTimeoutOrNull(12_000) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine<String> { continuation ->
                    val connection = URL(DESTINATION).openConnection() as HttpsURLConnection
                    continuation.invokeOnCancellation {
                        Dispatchers.IO.dispatch(EmptyCoroutineContext) { runCatching { connection.disconnect() } }
                    }
                    try {
                        if (!continuation.isActive) return@suspendCancellableCoroutine
                        connection.instanceFollowRedirects = false
                        connection.useCaches = false
                        connection.connectTimeout = 4000
                        connection.readTimeout = 7000
                        connection.requestMethod = "POST"
                        connection.doOutput = true
                        connection.setFixedLengthStreamingMode(bytes.size)
                        connection.setRequestProperty("Cache-Control", "no-store")
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.setRequestProperty("Accept", "application/json")
                        connection.setRequestProperty("Authorization", "Bearer ${access.key}")
                        connection.outputStream.use { output ->
                            if (continuation.isActive) output.write(bytes)
                        }
                        if (!continuation.isActive) return@suspendCancellableCoroutine
                        checkHttp(connection.responseCode)
                        val body = ByteArrayOutputStream()
                        connection.inputStream.use { stream ->
                            val buffer = ByteArray(2048)
                            while (continuation.isActive) {
                                val n = stream.read(buffer)
                                if (n < 0) break
                                if (n == 0 || body.size() + n > MAX_REPLY) throw VoiceFailure(Problem.Unclear)
                                body.write(buffer, 0, n)
                            }
                        }
                        if (continuation.isActive) continuation.resume(body.toString("UTF-8"))
                    } catch (error: Exception) {
                        val failure = when (error) {
                            is VoiceFailure -> error
                            is SocketTimeoutException -> VoiceFailure(Problem.Timeout)
                            is IOException -> VoiceFailure(Problem.Offline)
                            else -> VoiceFailure(Problem.Unclear)
                        }
                        if (continuation.isActive) continuation.resumeWithException(failure)
                    } finally { runCatching { connection.disconnect() } }
                }
            }
        } ?: throw VoiceFailure(Problem.Timeout)
        return answer(reply, access.model, input)
    }
}
