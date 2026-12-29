package work.velox.launcher.media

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
import work.velox.launcher.audio.SoundTuning
import work.velox.launcher.audio.localSessionId

// Library browsing is local to the parked screen. The system receives transport access only.
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val soundOwner = Any()
    private lateinit var session: MediaLibrarySession

    override fun onCreate() {
        super.onCreate()
        val media = DefaultMediaSourceFactory(DataSource.Factory { ContentDataSource(this) })
        val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val localPlayer = ExoPlayer.Builder(this).setMediaSourceFactory(media).build().apply {
            setAudioAttributes(audio, true)
            setHandleAudioBecomingNoisy(true)
        }
        val tuning = SoundTuning.get(application)
        localPlayer.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val local = player.currentMediaItem != null && player.playbackState != Player.STATE_IDLE
                tuning.bind(soundOwner, localSessionId(localPlayer.audioSessionId, local))
            }
        })
        session = MediaLibrarySession.Builder(this, localPlayer, object : MediaLibrarySession.Callback {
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session.takeIf { controllerInfo.uid == Process.myUid() ||
            (controllerInfo.uid == Process.SYSTEM_UID && controllerInfo.isTrusted) }

    override fun onDestroy() {
        SoundTuning.get(application).bind(soundOwner, null)
        session.player.release()
        session.release()
        super.onDestroy()
    }
}
