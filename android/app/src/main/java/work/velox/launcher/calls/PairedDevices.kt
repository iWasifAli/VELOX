package work.velox.launcher.calls

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build

internal fun Context.canReadPairs() = Build.VERSION.SDK_INT < 31 ||
    granted(Manifest.permission.BLUETOOTH_CONNECT)

internal data class DeviceRow(val name: String, val music: String, val headset: String)
internal data class PairingStatus(val message: String, val devices: List<DeviceRow> = emptyList())

// These public profiles describe Android sending audio to accessories. Many head units
// receive audio through a separate factory stack. Never infer a driver's phone from them.
@SuppressLint("MissingPermission")
internal class PairedDevices(private val context: Context) : BluetoothProfile.ServiceListener {
    private val adapter = available { context.getSystemService(BluetoothManager::class.java)?.adapter }
    @Volatile private var music: BluetoothA2dp? = null
    @Volatile private var headset: BluetoothHeadset? = null
    // Keep disconnected proxies only to release their framework bindings on disposal.
    private val proxies = mutableMapOf<Int, BluetoothProfile>()
    private var closed = false

    fun start() {
        if (!context.canReadPairs()) return
        for (kind in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            available { adapter?.getProfileProxy(context, this, kind) }
        }
    }

    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
        if (closed || !context.canReadPairs()) {
            available { adapter?.closeProfileProxy(profile, proxy) }
            return
        }
        proxies.put(profile, proxy)?.takeUnless { it === proxy }?.let {
            available { adapter?.closeProfileProxy(profile, it) }
        }
        when (profile) {
            BluetoothProfile.A2DP -> music = proxy as? BluetoothA2dp
            BluetoothProfile.HEADSET -> headset = proxy as? BluetoothHeadset
        }
    }

    override fun onServiceDisconnected(profile: Int) {
        when (profile) {
            BluetoothProfile.A2DP -> music = null
            BluetoothProfile.HEADSET -> headset = null
        }
    }

    fun close() {
        closed = true
        for ((kind, proxy) in proxies) available { adapter?.closeProfileProxy(kind, proxy) }
        proxies.clear()
        music = null
        headset = null
    }

    fun read(): PairingStatus {
        val radio = adapter ?: return PairingStatus("Android Bluetooth unavailable. Check the factory panel.")
        if (!context.canReadPairs()) return PairingStatus("Nearby device access is off.")
        return try {
            if (radio.state != BluetoothAdapter.STATE_ON) return PairingStatus("Android Bluetooth is off or starting.")
            val media = music
            val handsFree = headset
            val rows = radio.bondedDevices.map { device ->
                val a2dp = available { media?.getConnectionState(device) }
                val hfp = available { handsFree?.getConnectionState(device) }
                val playing = a2dp == BluetoothProfile.STATE_CONNECTED &&
                    available { media?.isA2dpPlaying(device) } == true
                val linked = hfp == BluetoothProfile.STATE_CONNECTED &&
                    available { handsFree?.isAudioConnected(device) } == true
                DeviceRow(displayName(device.name), profileLabel(a2dp, playing, "playing"),
                    profileLabel(hfp, linked, "audio link"))
            }.sortedBy { it.name }
            PairingStatus(if (rows.isEmpty()) "No Android pairings found." else "Paired with Android", rows)
        } catch (_: RuntimeException) { PairingStatus("Cannot check Bluetooth. Use the panel controls.") }
    }
}
