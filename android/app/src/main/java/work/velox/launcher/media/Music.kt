package work.velox.launcher.media

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.util.UUID
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

data class MusicState(
    val book: MusicBook = MusicBook(), val cursor: Cursor = Cursor(), val picture: ByteArray? = null,
    val playing: Boolean = false, val playRequested: Boolean = false, val duration: Long = 0,
    val local: Boolean = false, val scanning: Boolean = false, val connecting: Boolean = false,
    val ready: Boolean = false, val proposed: Folder? = null, val message: String = ""
) {
    val playback get() = when {
        playing -> "Playing"
        playRequested -> "Waiting"
        else -> "Paused"
    }
    val song get() = book.tracks[cursor.track]
    val source get() = song?.let(book::folder)?.source ?: "Local"
}

// One owner for the application process, including playback while the cockpit is covered.
class Music private constructor(private val app: Application) : Player.Listener {
    companion object {
        @Volatile private var instance: Music? = null
        fun get(app: Application) = instance ?: synchronized(this) {
            instance ?: Music(app).also { instance = it }
        }
    }

    private val state = MutableStateFlow(MusicState())
    val screen = state.asStateFlow()
    private var current: MusicState
        get() = state.value
        set(value) { state.value = value }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val storage = Storage(app)
    private val prefs by lazy { app.getSharedPreferences("music-v1", Context.MODE_PRIVATE) }
    private data class Snapshot(val version: Long, val book: MusicBook)
    private val writes = Channel<Snapshot>(Channel.CONFLATED)
    private val persisted = MutableStateFlow(0L to true)
    private var revision = 0L

    private fun persistBook(book: MusicBook) {
        writes.trySend(Snapshot(++revision, book))
    }
    private var player: MediaController? = null
    private var ticker: Job? = null
    private var scanJob: Job? = null
    private var lastWrite = 0L
    private var waitingForPicker = false
    private var connectionEpoch = 0

    private val volumes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val volume = intent.data?.lastPathSegment
            if (intent.action == Intent.ACTION_MEDIA_MOUNTED) {
                if (current.book.folders.any { it.volume.equals(volume, true) }) refresh()
                return
            }
            val affected = current.book.folders.filter { it.volume.equals(volume, true) }
            if (affected.isEmpty()) return
            scanJob?.cancel()
            var updated = current.book
            affected.forEach { updated = updated.scanned(it, emptyList()) }
            update(updated)
            message("Drive disconnected. Saved music stays in your library.")
        }
    }

    init {
        scope.launch(Dispatchers.IO) {
            for (snapshot in writes) {
                val saved = try {
                    prefs.edit().putString("book", snapshot.book.encode()).commit()
                } catch (_: RuntimeException) { false }
                persisted.value = snapshot.version to saved
                if (!saved) withContext(Dispatchers.Main) {
                    message("Music changes could not be saved. Check panel storage.")
                }
            }
        }
        scope.launch {
            val restored = withContext(Dispatchers.IO) {
                val book = MusicBook.decode(prefs.getString("book", null))
                val cursor = Cursor(
                    prefs.getString("last", null)?.takeIf { it in book.queue },
                    prefs.getLong("position", 0).coerceAtLeast(0),
                    prefs.getBoolean("shuffle", false),
                    Loop.entries.getOrElse(prefs.getInt("loop", 0)) { Loop.Off }
                )
                val checked = storage.reconcile(book.folders)
                MusicState(book, cursor, ready = true,
                    message = if (checked) "" else "Could not check folder access. Review Android permissions.")
            }
            current = restored
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addDataScheme("file")
            }
            ContextCompat.registerReceiver(app, volumes, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            if (current.book.folders.isNotEmpty()) refresh()
        }
    }

    private fun message(text: String) { current = current.copy(message = text) }
    fun cancelPendingPlay() { connectionEpoch++ }
    fun requestingFolder() { waitingForPicker = true }
    fun receivedFolder(uri: Uri?) {
        if (!waitingForPicker) return
        waitingForPicker = false
        val proposal = uri?.let(::folderFor)
        current = current.copy(proposed = proposal, message = when {
            uri == null -> "No folder selected."
            proposal == null -> "Select a music folder from this panel or a removable drive."
            else -> "Review the selected folder before scanning."
        })
    }
    fun cancelFolder() { current = current.copy(proposed = null, message = "") }
    fun confirmFolder() { current.proposed?.let { scan(listOf(it), true) } }
    fun refresh() = scan(current.book.folders, false)

    private fun scan(folders: List<Folder>, requesting: Boolean) {
        if (current.scanning || !current.ready || folders.isEmpty()) return
        current = current.copy(scanning = true, proposed = null, message = "Reading music folders…")
        scanJob = scope.launch {
            var lost = false
            try {
                for (folder in folders) {
                    try {
                        scanWithGrant(
                            acquireRead = { requesting && storage.acquireRead(folder) },
                            scan = { storage.scan(folder) },
                            accept = { update(current.book.scanned(folder, it)) },
                            release = { storage.release(folder) }
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e !is IOException && e !is RuntimeException) throw e
                        lost = true
                        if (folder in current.book.folders) update(current.book.scanned(folder, emptyList()))
                    }
                }
                message(if (lost) "Folder unavailable. Reconnect the drive or grant access again."
                    else "${current.book.tracks.values.count { it.available }} playable tracks.")
            } finally {
                current = current.copy(scanning = false)
            }
        }
    }

    fun forget(folder: Folder) {
        if (current.scanning || folder !in current.book.folders) return
        current = current.copy(scanning = true)
        update(current.book.forget(folder))
        scope.launch {
            try { withContext(Dispatchers.IO) { storage.release(folder) } }
            catch (_: RuntimeException) { message("Check folder permissions after restarting VELOX.") }
            finally { current = current.copy(scanning = false) }
        }
    }

    internal fun editQueue(expected: MusicBook, edit: QueueEdit) {
        if (current.book !== expected) return message("The queue changed. Try again.")
        val active = player?.currentMediaItemIndex?.takeIf { it >= 0 && current.local }
        update(expected.queued(edit.apply(expected.queue)), active?.let { edit.newIndex(expected, it) })
    }

    fun update(book: MusicBook) = update(book, null)

    private fun update(book: MusicBook, editedIndex: Int?) {
        if (!current.ready) return
        val old = current.book
        if (old == book) return
        current = current.copy(book = book)
        persistBook(book)
        if (old.copy(decisions = book.decisions) == book) return
        val id = current.cursor.track
        if (current.local && (editedIndex == -1 ||
                id != null && (id !in book.queue || book.tracks[id]?.available != true))) {
            player?.pause()
            player?.clearMediaItems()
            current = current.copy(playing = false, playRequested = false, duration = 0)
            message("Playback stopped. Choose an available song.")
        } else if (current.local && old.playable().map { it.id } != book.playable().map { it.id }) {
            val controller = player ?: return
            val items = book.playable()
            val was = old.playable()
            val occurrence = was.take(controller.currentMediaItemIndex.coerceAtLeast(0)).count { it.id == id }
            val index = editedIndex ?: items.indices.filter { items[it].id == id }.getOrNull(occurrence) ?: -1
            if (index >= 0) {
                // Preserve playback, current position and shuffle order for ordinary queue additions.
                if (editedIndex == null && items.take(was.size) == was) controller.addMediaItems(items.drop(was.size).map(::item))
                else controller.setMediaItems(items.map(::item), index, controller.currentPosition.coerceAtLeast(0))
            }
        }
        if (id != null && (editedIndex == -1 || id !in book.queue)) {
            current = current.copy(cursor = current.cursor.copy(track = null, position = 0))
            persistPosition()
        }
    }

    private fun item(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist)
            .setAlbumTitle(track.album).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()
        return MediaItem.Builder().setMediaId(track.id).setUri(track.id).setMediaMetadata(metadata).build()
    }

    // Main-thread decision, with one durable write for both queue and receipt. The
    // network may retry after an uncertain response, even if the driver edited the queue.
    suspend fun passengerRequest(
        session: UUID, request: UUID, song: String?, active: () -> Boolean
    ): Boolean? {
        if (!current.ready || !active()) return null
        if (current.book.outcome(session, request) == null) {
            val readable = song != null && current.book.tracks[song]?.available == true &&
                withContext(Dispatchers.IO) { storage.readable(song) }
            if (!active()) return null
            val controller = player
            val supported = current.local && !current.connecting && controller != null &&
                controller.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) &&
                controller.playbackState in setOf(Player.STATE_READY, Player.STATE_BUFFERING) &&
                controller.currentMediaItem != null
            update(current.book.decide(session, request, song?.takeIf { readable && supported }))
        } else if (!persisted.value.second) persistBook(current.book)
        val target = revision
        val saved = persisted.first { it.first >= target }.second
        if (!saved || !active()) return null
        return current.book.outcome(session, request)
    }

    fun clearDecisions(session: UUID) {
        if (current.book.decisions?.session == session) update(current.book.copy(decisions = null))
    }

    fun play(track: Track, queue: List<String>, resume: Boolean = false, occurrence: Int = 0, allowed: () -> Boolean) {
        if (current.connecting || !track.available || !allowed()) return
        val epoch = ++connectionEpoch
        fun start(controller: MediaController) {
            if (!allowed()) return
            val book = current.book.queued(queue)
            val songs = book.playable()
            val index = songs.indices.filter { songs[it].id == track.id }.getOrNull(occurrence) ?: -1
            if (index < 0) return message("Song unavailable. Refresh the library.")
            val position = if (resume && current.cursor.track == track.id) current.cursor.position else 0
            current = current.copy(book = book, local = true, message = "", picture = null,
                cursor = current.cursor.copy(track = track.id, position = position))
            persistBook(book)
            controller.setMediaItems(songs.map(::item), index, position)
            controller.shuffleModeEnabled = current.cursor.shuffle
            controller.repeatMode = current.cursor.loop.playerMode()
            controller.prepare()
            controller.play()
            persistPosition()
        }
        player?.let { start(it); return }
        current = current.copy(connecting = true)
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val connection = MediaController.Builder(app, token).setListener(object : MediaController.Listener {
            override fun onDisconnected(controller: MediaController) {
                if (controller === player) {
                    player = null
                    ticker?.cancel()
                    current = current.copy(playing = false, playRequested = false, message = "Player disconnected.")
                }
            }
        }).buildAsync()
        connection.addListener({
            current = current.copy(connecting = false)
            try {
                val controller = connection.get()
                if (epoch != connectionEpoch || !allowed()) controller.release() else {
                    player = controller
                    controller.addListener(this)
                    start(controller)
                }
            } catch (_: Exception) { message("Local player unavailable. Try again while parked.") }
        }, app.mainExecutor)
    }

    fun panelSource() {
        cancelPendingPlay()
        val local = player
        if (local != null) {
            snapshot(local)
            local.pause()
            local.clearMediaItems()
            local.removeListener(this)
            player = null
            local.release()
        }
        ticker?.cancel()
        current = current.copy(local = false, playing = false, playRequested = false, duration = 0, picture = null, message = "")
    }

    fun transport(command: Transport, busy: Boolean): String? {
        val controller = player ?: return "Choose a track while parked"
        val pause = command.shouldPause(busy, controller.playWhenReady && controller.playbackState != Player.STATE_ENDED)
        if (pause) { controller.pause(); return null }
        if (busy) return "Playback unavailable during a call"
        if (controller.mediaItemCount == 0) {
            if (command !in listOf(Transport.Next, Transport.Previous)) return "Choose a track while parked"
            val song = current.book.adjacent(current.cursor.track, command == Transport.Next)
                ?: return "No other playable track"
            val songs = current.book.playable()
            controller.setMediaItems(songs.map(::item), songs.indexOf(song), 0)
            controller.prepare()
            controller.play()
            return null
        }
        when (command) {
            Transport.Previous -> if (controller.hasPreviousMediaItem()) controller.seekToPreviousMediaItem()
                else controller.seekTo(0)
            Transport.Next -> if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
                else return "End of queue"
            else -> {
                if (controller.playbackState == Player.STATE_ENDED) controller.seekToDefaultPosition(0)
                if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                controller.play()
            }
        }
        return null
    }
    fun seek(position: Long) { player?.seekTo(position.coerceAtLeast(0)) }
    fun shuffle() {
        current = current.copy(cursor = current.cursor.copy(shuffle = !current.cursor.shuffle))
        player?.shuffleModeEnabled = current.cursor.shuffle
        persistPosition()
    }
    fun repeat() {
        val loop = Loop.entries[(current.cursor.loop.ordinal + 1) % Loop.entries.size]
        current = current.copy(cursor = current.cursor.copy(loop = loop))
        player?.repeatMode = loop.playerMode()
        persistPosition()
    }

    override fun onPlayerError(error: PlaybackException) {
        val id = player?.currentMediaItem?.mediaId ?: return
        update(current.book.unavailable(id))
        message("Cannot play this file. Refresh or choose another track.")
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (player !== this.player || !current.local) return
        snapshot(player)
        ticker?.cancel()
        if (player.isPlaying) ticker = scope.launch {
            while (isActive) {
                delay(1_000)
                snapshot(player, force = false)
            }
        }
    }

    private fun snapshot(player: Player, force: Boolean = true) {
        val id = player.currentMediaItem?.mediaId ?: return
        current = current.copy(cursor = current.cursor.copy(track = id, position = player.currentPosition.coerceAtLeast(0)),
            picture = player.mediaMetadata.artworkData?.takeIf { it.size <= 2 * 1024 * 1024 },
            playing = player.isPlaying,
            playRequested = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
            duration = player.duration.takeUnless { it == C.TIME_UNSET } ?: 0L)
        if (force || SystemClock.elapsedRealtime() - lastWrite > 10_000) persistPosition()
    }

    private fun persistPosition() {
        val cursor = current.cursor
        prefs.edit().putString("last", cursor.track).putLong("position", cursor.position)
            .putBoolean("shuffle", cursor.shuffle).putInt("loop", cursor.loop.ordinal).apply()
        lastWrite = SystemClock.elapsedRealtime()
    }
}

private fun Loop.playerMode() = when (this) {
    Loop.Off -> Player.REPEAT_MODE_OFF
    Loop.One -> Player.REPEAT_MODE_ONE
    Loop.All -> Player.REPEAT_MODE_ALL
}
