package work.velox.launcher.voice

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URL
import java.net.HttpURLConnection
import java.net.Proxy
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

private fun InputStream.bounded(active: () -> Boolean): String = use { stream ->
    val body = ByteArrayOutputStream()
    val buffer = ByteArray(2048)
    while (active()) {
        val n = stream.read(buffer)
        if (n < 0) break
        if (n == 0 || body.size() + n > MAX_REPLY) throw VoiceFailure(Problem.Unclear)
        body.write(buffer, 0, n)
    }
    body.toString("UTF-8")
}

internal object VoiceTransport : Provider {
    override suspend fun request(access: Access, input: Request?): LocalCommand? {
        val bytes = providerBody(access, input)
        val reply = withTimeoutOrNull(12_000) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine<String> { continuation ->
                    val url = URL(access.destination)
                    val connection = (if (url.host == "127.0.0.1") url.openConnection(Proxy.NO_PROXY)
                        else url.openConnection()) as HttpURLConnection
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
                        access.authenticate(connection::setRequestProperty)
                        connection.outputStream.use { output ->
                            if (continuation.isActive) output.write(bytes)
                        }
                        if (!continuation.isActive) return@suspendCancellableCoroutine
                        val status = connection.responseCode
                        if (status == 400 && access.service == Service.Gemini &&
                            deniedGeminiKey(connection.errorStream?.bounded { continuation.isActive })) {
                            throw VoiceFailure(Problem.Auth)
                        }
                        checkHttp(status)
                        val body = connection.inputStream.bounded { continuation.isActive }
                        if (continuation.isActive) continuation.resume(body)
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
        return providerAnswer(access, reply, input)
    }
}
