package work.velox.launcher.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import work.velox.launcher.calls.PhoneState
import work.velox.launcher.calls.available
import java.io.Closeable

// One service player, one driver, no persisted intent. Changing controllers or
// losing a route invalidates the ticket even if the same device comes back.
@androidx.annotation.OptIn(UnstableApi::class)
internal class CallPlayback(
    context: Context, private val player: ExoPlayer, private val owner: String
) : Player.Listener, Closeable {
    private val recovery = CallRecovery()
    private val manager = available { context.getSystemService(AudioManager::class.java) }
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = discard()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = discard()
    }
    private val observing = Build.VERSION.SDK_INT >= 29 && manager != null && available {
        manager.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
    } != null

    init { player.addListener(this) }

    val pending get() = recovery.automaticPending
    val blocked get() = recovery.blocked
    fun discard() = recovery.discard()

    // The device list alone cannot identify the media route. Do not guess
    // from a paired Bluetooth address, a remote submix or a vendor proxy.
    private fun sound(song: String?): LocalSound? {
        if (song == null || song != player.currentMediaItem?.mediaId || owner != Music.activeOwner ||
            player.playbackState != Player.STATE_READY || player.audioSessionId <= 0 ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            !observing || manager == null) return null
        // AudioTrack.getRoutedDevice() is invalid while paused. Before API 33
        // identify only the session, never infer the route from available devices.
        if (Build.VERSION.SDK_INT < 33)
            return LocalSound(owner, song, player.currentMediaItemIndex, player.audioSessionId, null)
        val output = available { manager.getAudioDevicesForAttributes(attributes).singleOrNull() } ?: return null
        if (!output.isSink || output.id <= 0) return null
        when (output.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUS, AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> Unit
            else -> return null
        }
        return LocalSound(owner, song, player.currentMediaItemIndex, player.audioSessionId, output.id)
    }

    // True requests a temporary cue in the local track label, never a playback command.
    fun sample(phone: PhoneState, song: String?, quiet: Boolean, now: Long): Boolean {
        val playing = player.isPlaying
        val target = if (phone.observed && (playing || recovery.watching)) sound(song) else null
        if (recovery.watching && !phone.busy && quiet && available { manager?.isMusicActive } != false) discard()
        when (recovery.sample(phone, target, playing, player.playWhenReady, quiet, now)) {
            RecoveryAction.None -> Unit
            RecoveryAction.Pause -> player.pause()
            RecoveryAction.OfferPlay -> return available { manager?.mode } == AudioManager.MODE_NORMAL
            RecoveryAction.Resume -> {
                // Media3 still has to obtain focus. A deferred or rejected
                // request must not start playing later in another context.
                if (target?.output == null || sound(song) != target ||
                    available { manager?.mode } != AudioManager.MODE_NORMAL) return false
                player.play()
                if (!player.isPlaying) player.pause()
            }
        }
        return false
    }

    // Catch a new headset command, a seek, source removal or a later focus
    // callback while another interruption is still holding playback.
    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_PLAYER_ERROR, Player.EVENT_AUDIO_SESSION_ID) ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) discard()
        if (recovery.blocked && player.playWhenReady) {
            discard()
            player.pause()
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) discard()
    }

    override fun close() {
        discard()
        player.removeListener(this)
        if (observing) available { manager?.unregisterAudioDeviceCallback(devices) }
    }
}
