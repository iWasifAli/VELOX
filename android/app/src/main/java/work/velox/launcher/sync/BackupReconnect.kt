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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import work.velox.launcher.Page
import work.velox.launcher.Screen
import work.velox.launcher.link.PanelLink
import work.velox.launcher.link.LinkFailure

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

internal suspend fun BackupClient.watchConnections(
    context: Context, link: PanelLink, allowed: () -> Boolean, networkChanged: (Network?) -> Unit
) {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
    suspend fun authorized() = withContext(Dispatchers.Main.immediate) { allowed() }
    retryOnConnection(validatedNetworks(manager).onEach { networkChanged(it) }.withEdits(queuedEdits)) {
        val id = link.backupDevice(::authorized) ?: return@retryOnConnection null
        reconnect(id) { device, path, body -> link.sync(device, path, body, ::authorized) }
    }
}

// Run only while Settings is open on the same validated connection. A failure
// clears the hint and leaves retry to the next visit or network change.
internal suspend fun BackupClient.watchSettings(
    link: PanelLink, allowed: () -> Boolean, show: (String?) -> Unit
) {
    suspend fun authorized() = withContext(Dispatchers.Main.immediate) { allowed() }
    val device = try { link.backupDevice(::authorized) } catch (_: LinkFailure) { null } ?: return
    while (allowed()) {
        val changes = newerSettings(device) { id, path, body -> link.sync(id, path, body, ::authorized) }
        if (!allowed()) return
        show(when {
            changes.isNullOrEmpty() -> null
            changes.size == 2 -> "New look and controls"
            Category.Appearance in changes -> "New appearance"
            else -> "New controls"
        })
        if (changes == null) return
        delay(15_000)
    }
}
