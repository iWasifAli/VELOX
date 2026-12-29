package work.velox.launcher.media

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import work.velox.launcher.Cockpit

private enum class Tab { Library, Favorites, Playlists, Queue, Folders }
private enum class Order { Title, Artist, Album }

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun MusicPage(cockpit: Cockpit, pick: () -> Unit) {
    val player = cockpit.music
    DisposableEffect(player) { onDispose { player.cancelPendingPlay() } }
    val state by player.screen.collectAsStateWithLifecycle()
    val book = state.book
    var tab by remember { mutableStateOf(if (book.folders.isEmpty()) Tab.Folders else Tab.Library) }
    var filter by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var order by remember { mutableStateOf(Order.Title) }
    var playlistId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<String?>(null) }
    var forgetting by remember { mutableStateOf<Folder?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val selected = book.lists.find { it.id == playlistId }
    fun change(apply: (MusicBook) -> MusicBook) = cockpit.parked { player.update(apply(player.screen.value.book)) }
    fun sequence(index: Int, delta: Int?) = cockpit.parked {
        val edit = QueueEdit(index, delta)
        if (tab == Tab.Queue) player.editQueue(book, edit)
        else if (player.screen.value.book === book && selected != null)
            player.update(book.save(selected.copy(songs = edit.apply(selected.songs))))
    }
    fun select(list: Playlist?) {
        playlistId = list?.id
        name = list?.name.orEmpty()
        deleting = false
    }
    val results = remember(book, tab, selected, filter, source, order) {
        when (tab) {
            Tab.Library -> book.tracks.values.filter { track ->
                (source.isEmpty() || book.folder(track)?.source == source) && track.matches(filter)
            }.sortedBy { when (order) {
                Order.Artist -> it.artist.lowercase()
                Order.Album -> it.album.lowercase()
                Order.Title -> it.title.lowercase()
            } }
            Tab.Queue -> book.queue.mapNotNull(book.tracks::get)
            Tab.Favorites -> book.favorites.mapNotNull(book.tracks::get)
            Tab.Playlists -> selected?.songs.orEmpty().mapNotNull(book.tracks::get)
            Tab.Folders -> emptyList()
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(tab, playlistId, filter, order, source) { listState.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text("Local music", fontWeight = FontWeight.SemiBold, fontSize = 24.sp)
            if (state.message.isNotBlank()) Text(state.message, color = MaterialTheme.colorScheme.primary)
            if (state.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            val track = state.song
            if (track != null) {
                Text(if (state.local) "${state.playback} · ${state.source} · ${track.title}" else "Saved position · ${track.title}")
                if (state.local) {
                    val total = state.duration
                    if (total > 0) {
                        var drag by remember(track.id) { mutableStateOf<Float?>(null) }
                        Text("${elapsed(state.cursor.position)} / ${elapsed(total)}", fontSize = 12.sp)
                        Slider(value = drag ?: state.cursor.position.coerceIn(0, total).toFloat(),
                            valueRange = 0f..total.toFloat(), onValueChange = { drag = it },
                            onValueChangeFinished = {
                                drag?.let { cockpit.parked { player.seek(it.toLong()) } }
                                drag = null
                            })
                    }
                    Strip {
                        TextButton(onClick = { cockpit.transport(Transport.Previous) }) { Text("Previous") }
                        Button(onClick = { cockpit.transport(Transport.Toggle) }) {
                            Text(if (state.playRequested) "Pause" else "Play")
                        }
                        TextButton(onClick = { cockpit.transport(Transport.Next) }) { Text("Next") }
                    }
                } else Button(enabled = track.available && !state.connecting, onClick = {
                    player.play(track, book.queue, true, allowed = cockpit::musicAllowed)
                }) { Text("Resume saved queue") }
            }
            if (state.local) Strip {
                TextButton(onClick = { cockpit.parked { player.shuffle() } }) {
                    Text(if (state.cursor.shuffle) "Shuffle on" else "Shuffle off")
                }
                TextButton(onClick = { cockpit.parked { player.repeat() } }) { Text("Repeat · ${state.cursor.loop}") }
                OutlinedButton(onClick = { cockpit.parked { player.panelSource() } }) { Text("Use panel player") }
            }
            Strip {
                Tab.entries.forEach { page ->
                    FilterChip(selected = page == tab, onClick = { tab = page; expanded = null },
                        label = { Text(page.name) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            state.proposed?.let { folder ->
                Text("${folder.source} · ${folder.label}. Allow read access for this music folder on this panel?")
                Strip {
                    Button(enabled = !state.scanning && state.ready, onClick = {
                        cockpit.parked { player.confirmFolder(); tab = Tab.Library }
                    }) { Text("Save access and scan") }
                    TextButton(onClick = { player.cancelFolder() }) { Text("Cancel") }
                }
            }
            when (tab) {
                Tab.Folders -> {
                    Text("Choose a music folder from panel storage or USB. After choosing, return to parked Music to confirm.")
                    Text("Track names, playlists and the queue are shared on this panel. Playing music can appear in Android media controls.")
                    Strip {
                        Button(enabled = state.ready && !state.scanning, onClick = pick) { Text("Choose folder") }
                        OutlinedButton(enabled = state.ready && !state.scanning && book.folders.isNotEmpty(),
                            onClick = { cockpit.parked { player.refresh() } }) { Text("Refresh") }
                    }
                    book.folders.forEach { folder ->
                        Text("${folder.source} · ${folder.label}", fontWeight = FontWeight.Bold)
                        if (folder == forgetting) {
                            Text("Forget its access, tracks and playlist entries? Files stay on the drive.")
                            Strip {
                                TextButton(onClick = { forgetting = null }) { Text("Keep") }
                                Button(enabled = !state.scanning, onClick = {
                                    cockpit.parked { player.forget(folder); forgetting = null }
                                }) { Text("Forget folder") }
                            }
                        } else TextButton(onClick = { forgetting = folder }) { Text("Forget access") }
                    }
                }
                Tab.Library -> {
                    OutlinedTextField(filter, { filter = it.take(100) }, Modifier.fillMaxWidth(),
                        label = { Text("Search by song, artist or album") }, singleLine = true)
                    Strip {
                        listOf("", "Panel", "Removable").forEach { category ->
                            FilterChip(source == category, { source = category }, { Text(category.ifEmpty { "All sources" }) })
                        }
                        Order.entries.forEach { by ->
                            TextButton(onClick = { order = by }) { Text(if (by == order) "✓ $by" else by.name) }
                        }
                    }
                }
                Tab.Playlists -> {
                    Strip {
                        OutlinedButton(onClick = { select(null) }) { Text("New playlist") }
                        book.lists.forEach { list ->
                            FilterChip(selected == list, { select(list) }, { Text(list.name) })
                        }
                    }
                    OutlinedTextField(name, { name = it.take(80) }, label = { Text("Playlist name") }, singleLine = true)
                    Strip {
                        Button(enabled = name.isNotBlank() && name != selected?.name, onClick = {
                            val list = selected?.copy(name = name.trim()) ?: Playlist(name.trim())
                            change { it.save(list) }
                            select(list)
                        }) { Text(if (selected == null) "Create" else "Rename") }
                        if (selected != null) {
                            TextButton(onClick = { tab = Tab.Library }) { Text("Find songs") }
                            if (deleting) Button(onClick = {
                                change { it.copy(lists = it.lists - selected) }
                                select(null)
                            }) { Text("Confirm removal") }
                            TextButton(onClick = { deleting = !deleting }) { Text(if (deleting) "Keep" else "Remove playlist") }
                        }
                    }
                }
                Tab.Queue -> if (book.queue.isNotEmpty()) Text("Change order or remove songs. Removing the current song stops playback.")
                Tab.Favorites -> Unit
            }
            if (tab != Tab.Folders && results.isEmpty()) Text("No songs here. Choose a folder or check your filters.")
        }
        itemsIndexed(results, key = { index, track -> if (tab == Tab.Queue) "$index:${track.id}" else track.id }) { index, track ->
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                Text(listOfNotNull(book.folder(track)?.source, track.artist, track.album)
                    .filter(String::isNotBlank).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!track.available) Text("Unavailable · Reconnect and refresh", color = MaterialTheme.colorScheme.error)
                Strip {
                    FilledTonalButton(enabled = track.available && !state.connecting, onClick = {
                        player.play(track, results.map { it.id }, occurrence = results.take(index).count { it.id == track.id }, allowed = cockpit::musicAllowed)
                    }) { Text("Play") }
                    if (tab == Tab.Queue || tab == Tab.Playlists) {
                        TextButton(enabled = index > 0, onClick = { sequence(index, -1) }) { Text("Earlier") }
                        TextButton(enabled = index < results.lastIndex, onClick = { sequence(index, 1) }) { Text("Later") }
                        TextButton(onClick = { sequence(index, null) }) { Text("Remove") }
                    } else {
                        TextButton(onClick = { change { it.favorite(track.id) } }) {
                            Text(if (track.id in book.favorites) "Unfavorite" else "Favorite")
                        }
                        TextButton(enabled = track.id !in book.queue, onClick = { change { it.queued(it.queue + track.id) } }) {
                            Text(if (track.id in book.queue) "Queued" else "Queue")
                        }
                        TextButton(onClick = { expanded = if (expanded == track.id) null else track.id }) { Text("Add to playlist") }
                    }
                }
                if (expanded == track.id) {
                    if (book.lists.isEmpty()) Text("Create a playlist under Playlists first.")
                    book.lists.forEach { list ->
                        OutlinedButton(enabled = track.id !in list.songs, onClick = {
                            change { it.save(list.copy(songs = list.songs + track.id)) }
                            expanded = null
                        }) { Text(list.name) }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

private fun elapsed(ms: Long) = "${ms / 60000}:" + ((ms / 1000) % 60).toString().padStart(2, '0')

@Composable
fun PlayingTrack(music: Music, busy: Boolean, playing: Boolean, tall: Boolean) {
    val state by music.screen.collectAsStateWithLifecycle()
    val track = state.song
    if (!busy && state.local && track?.available == true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tall) key(track.id, state.picture) { Cover(state.picture) }
            Column(Modifier.weight(1f)) {
                Text("${state.playback} · ${state.source} · ${track.title}", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tall) Text(track.artist.ifBlank { "Unknown artist" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (tall) {
            if (state.duration > 0) LinearProgressIndicator(
                progress = { (state.cursor.position.toFloat() / state.duration).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        Text(when {
            busy -> "Audio in use"
            state.local -> "Local music stopped"
            playing -> "Panel audio playing"
            else -> "No playback"
        }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Cover(bytes: ByteArray?) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, bytes) {
        if (bytes == null) return@produceState
        value = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return@withContext null
            options.inJustDecodeBounds = false
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 128) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
            ?: Text("♫", fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
    }
}
