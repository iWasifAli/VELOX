package work.velox.launcher.media

import android.content.Intent
import android.os.Process
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import work.velox.launcher.audio.SoundTuning
import work.velox.launcher.audio.localSessionId
import work.velox.launcher.calls.PhoneState

// Library browsing is local to the parked screen. The system receives transport access only.
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    companion object {
        // Main thread, same process. Also shut down disconnected or system-held sessions.
        private var running: PlaybackService? = null
        internal fun callState(phone: PhoneState, song: String?, quiet: Boolean, now: Long) {
            running?.calls?.sample(phone, song, quiet, now)
        }
        internal val resumePending get() = running?.calls?.pending == true
        internal fun cancelResume() { running?.calls?.discard() }

        internal fun stopPlayback() = running?.run {
            closeSession()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private var session: MediaLibrarySession? = null
    private var tuning: SoundTuning? = null
    private var calls: CallPlayback? = null

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    private fun createSession(driver: String): MediaLibrarySession {
        val media = DefaultMediaSourceFactory(DataSource.Factory { ContentDataSource(this) })
        val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val localPlayer = ExoPlayer.Builder(this).setMediaSourceFactory(media).build().apply {
            setAudioAttributes(audio, true)
            setHandleAudioBecomingNoisy(true)
        }
        val interruptions = CallPlayback(this, localPlayer, driver)
        calls = interruptions
        tuning = SoundTuning.active(driver)
        localPlayer.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (session?.player !== player) return
                val local = player.currentMediaItem != null && player.playbackState != Player.STATE_IDLE
                tuning?.bind(localPlayer, localSessionId(localPlayer.audioSessionId, local))
            }
        })
        return MediaLibrarySession.Builder(this, localPlayer, object : MediaLibrarySession.Callback {
            // Already paused does not mean no user input. A headset or the
            // notification can issue Pause without changing a Player flag.
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onPlayerCommandRequest(
                session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int
            ): Int {
                if (playerCommand == Player.COMMAND_PLAY_PAUSE || playerCommand == Player.COMMAND_STOP ||
                    playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ||
                    playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) interruptions.discard()
                if (playerCommand == Player.COMMAND_PLAY_PAUSE && interruptions.blocked &&
                    !localPlayer.playWhenReady) return SessionError.ERROR_INVALID_STATE
                return SessionResult.RESULT_SUCCESS
            }

            override fun onMediaButtonEvent(
                session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent
            ): Boolean {
                interruptions.discard()
                return false
            }

            override fun onConnect(
                session: MediaSession, controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                if (controller.uid == Process.myUid()) return super.onConnect(session, controller)
                if (controller.uid != Process.SYSTEM_UID || !controller.isTrusted)
                    return MediaSession.ConnectionResult.reject()
                val commands = Player.Commands.Builder().addAll(
                    Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_STOP
                ).build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(SessionCommands.EMPTY)
                    .setAvailablePlayerCommands(commands).build()
            }
        }).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        val driver = Music.activeOwner ?: return null
        if (controllerInfo.uid != Process.myUid() &&
            !(controllerInfo.uid == Process.SYSTEM_UID && controllerInfo.isTrusted)) return null
        return session ?: createSession(driver).also { session = it }
    }

    private fun closeSession() {
        val old = session ?: return
        session = null
        calls?.close()
        calls = null
        val player = old.player
        tuning?.bind(player, null)
        tuning = null
        player.stop()
        player.clearMediaItems()
        removeSession(old)
        old.release()
        player.release()
    }

    override fun onDestroy() {
        if (running === this) running = null
        closeSession()
        super.onDestroy()
    }
}
