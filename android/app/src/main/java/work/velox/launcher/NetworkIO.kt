package work.velox.launcher

import java.net.HttpURLConnection
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine

// The caller already runs on IO. Keep the caller's lock until the reader has exited.
// Disconnect on another IO thread so cancellation never blocks the main dispatcher.
internal suspend fun <T> HttpURLConnection.readCancellable(read: () -> T): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            Dispatchers.IO.dispatch(EmptyCoroutineContext) { runCatching { disconnect() } }
        }
        try {
            if (continuation.isActive) continuation.resumeWith(runCatching(read))
        } finally {
            runCatching { disconnect() }
        }
    }
