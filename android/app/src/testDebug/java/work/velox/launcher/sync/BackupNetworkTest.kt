package work.velox.launcher.sync

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class BackupNetworkTest {
    @Test fun onlyValidatedDefaultNetworksCanRetryAndClosingTheScreenUnregisters() = runBlocking {
        val manager = requireNotNull(RuntimeEnvironment.getApplication()
            .getSystemService(ConnectivityManager::class.java))
        val shadow = shadowOf(manager)
        val existing = shadow.networkCallbacks.toSet()
        val events = Channel<android.net.Network?>(Channel.UNLIMITED)
        val observer = launch { validatedNetworks(manager).collect { events.send(it) } }
        withTimeout(5_000) {
            while (shadow.networkCallbacks.size == existing.size) yield()
            val callback = (shadow.networkCallbacks - existing).single()
            val first = ShadowNetwork.newInstance(1)
            val second = ShadowNetwork.newInstance(2)
            val caps = ShadowNetworkCapabilities.newInstance()
            callback.onAvailable(first)
            assertNull(events.receive())
            callback.onCapabilitiesChanged(first, caps)
            assertNull(events.receive())
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            callback.onCapabilitiesChanged(first, caps)
            assertEquals(first, events.receive())
            callback.onAvailable(second)
            assertNull(events.receive())
            callback.onCapabilitiesChanged(second, caps)
            assertEquals(second, events.receive())
            callback.onLost(first)
            callback.onCapabilitiesChanged(first, caps)
            callback.onCapabilitiesChanged(second, caps)
            assertEquals(second, events.receive())
            shadowOf(caps).removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            callback.onCapabilitiesChanged(second, caps)
            assertNull(events.receive())
            callback.onLost(second)
            assertNull(events.receive())
            observer.cancelAndJoin()
        }
        assertEquals(existing, shadow.networkCallbacks)
    }
}
