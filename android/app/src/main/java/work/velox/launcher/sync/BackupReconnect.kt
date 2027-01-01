package work.velox.launcher.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import work.velox.launcher.Page
import work.velox.launcher.Screen
import work.velox.launcher.link.PanelLink

internal fun Screen.captureWindow() = unlocked && !audioBusy && !listening &&
    page != Page.Profiles && page != Page.Account

internal fun Screen.retryWindow() = captureWindow() && page != Page.Backups

internal fun validatedNetworks(manager: ConnectivityManager) = callbackFlow<Network?> {
    val callback = object : ConnectivityManager.NetworkCallback() {
        private var current: Network? = null

        override fun onAvailable(network: Network) {
            current = network
            trySend(null)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (network == current)
                trySend(network.takeIf { caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) })
        }

        override fun onLost(network: Network) {
            if (network == current) {
                current = null
                trySend(null)
            }
        }
    }
    try {
        manager.registerDefaultNetworkCallback(callback)
    } catch (_: RuntimeException) {
        // Some panel builds restrict network observation. Manual retry remains available.
        close()
        return@callbackFlow
    }
    awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
}

internal suspend fun <T : Any> retryOnConnection(networks: Flow<T?>, retry: suspend () -> Long?) {
    networks.distinctUntilChanged().collectLatest { network ->
        if (network == null) return@collectLatest
        try {
            val wait = retry() ?: return@collectLatest
            delay(wait)
            retry()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // No polling or logging of private data. Leave failures for the next connection or manual review.
        }
    }
}

internal fun <T : Any> Flow<T?>.withEdits(edits: Flow<Long>) =
    combine(edits) { network, revision -> network?.let { it to revision } }

internal suspend fun BackupClient.watchConnections(context: Context, link: PanelLink, allowed: () -> Boolean) {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
    suspend fun authorized() = withContext(Dispatchers.Main.immediate) { allowed() }
    retryOnConnection(validatedNetworks(manager).withEdits(queuedEdits)) {
        val id = link.backupDevice(::authorized) ?: return@retryOnConnection null
        reconnect(id) { device, path, body -> link.sync(device, path, body, ::authorized) }
    }
}
