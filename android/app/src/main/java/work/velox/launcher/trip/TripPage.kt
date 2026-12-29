package work.velox.launcher.trip

import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import work.velox.launcher.Cockpit
import work.velox.launcher.Page

private fun whenSaved(epoch: Long) =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epoch))

@Composable
fun TripPage(miles: Boolean, cockpit: Cockpit) {
    val trips = cockpit.trips
    val screen by trips.screen.collectAsState()
    val panel by cockpit.screen.collectAsState()
    val activity = LocalActivity.current ?: return
    val window = activity.window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val already = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose { if (!already) window.clearFlags(flag) }
    }
    if (!cockpit.journalAllowed()) return
    LaunchedEffect(trips) { if (cockpit.journalAllowed()) trips.open() }

    var deleting by remember { mutableStateOf<String?>(null) }
    var sharing by remember { mutableStateOf<Summary?>(null) }
    var favorites by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf<String?>(null) }
    fun act(action: () -> Unit) {
        if (cockpit.journalAllowed()) action() else cockpit.drive()
    }
    val journal = screen.journal
    val arrival = screen.arrival
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Trips", style = MaterialTheme.typography.headlineMedium)
            if (screen.pending) Text("Saving on this panel…")
            screen.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { act { trips.retry() } }) { Text("Retry") }
                if (journal == null) {
                    OutlinedButton(onClick = { act { trips.temporary() } }) { Text("Use temporary trips") }
                }
            }
        }
        if (journal == null) {
            if (screen.error == null) item { Text("Opening local journal…") }
            return@LazyColumn
        }
        item {
            Text(if (journal.guest) "Temporary trips and places · Cleared when you leave this session"
                else "Saved on this panel. Cloud backup needs separate approval.")
            Text("Distance uses GPS speed while VELOX is visible. An asterisk marks missing segments.")
            if (!panel.preciseLocation) OutlinedButton(onClick = { cockpit.open(Page.Location) }) {
                Text("Enable GPS for distance and location")
            }
            val progress = screen.line(miles)
            when {
                progress != null -> {
                    Text(progress, style = MaterialTheme.typography.headlineSmall)
                    if (!journal.guest && journal.save) {
                        if (screen.recording) {
                            Text("Recording GPS · Stop to keep the samples already taken.")
                            OutlinedButton(onClick = { act { trips.record(false) } }) { Text("Stop recording") }
                        } else if (journal.tracks.size >= MAX_PARTS) {
                            Text("Recording storage full. Finish this trip and remove segments to record more.")
                        } else {
                            Text("Optional · Save precise positions and times about every 10 seconds. " +
                                "Recording stops when VELOX leaves the foreground, the panel locks or you finish.")
                            OutlinedButton(enabled = panel.preciseLocation, onClick = { act {
                                if (cockpit.hasLocation) trips.record(true)
                            } }) { Text("Record this trip’s GPS track") }
                        }
                    }
                    Button(onClick = { act { cockpit.finishTrip() } }) { Text("Finish trip") }
                }
                journal.interrupted != null -> {
                    Text("Interrupted drive · " + journal.interrupted.copy(partial = true).card(miles))
                    Button(onClick = { act { trips.resume() } }) { Text("Resume drive") }
                    OutlinedButton(onClick = { act { cockpit.finishTrip() } }) { Text("Finish interrupted trip") }
                }
                else -> {
                    if (arrival != null) Text("Arrival · " + arrival.card(miles))
                    if (!journal.guest) {
                        OutlinedButton(onClick = { act { trips.saving(!journal.save) } }) {
                            Text(if (journal.save) "Save new summaries locally · On" else "Save new summaries locally · Off")
                        }
                    }
                    Button(onClick = { act { trips.start() } }) { Text("Start trip") }
                }
            }
        }
        if (journal.places.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text(if (journal.guest) "Temporary destinations" else "Saved destinations",
                    style = MaterialTheme.typography.titleLarge)
            }
            items(journal.places, key = { "place/" + it.id }) { place ->
                Text(place.name, style = MaterialTheme.typography.titleMedium)
                Text(String.format(Locale.ROOT, "%.6f, %.6f", place.point.lat, place.point.lon))
                if (deleting == "place/" + place.id) {
                    Button(onClick = { act { trips.removePlace(place.id); deleting = null } }) { Text("Confirm removal") }
                    TextButton(onClick = { deleting = null }) { Text("Cancel") }
                } else TextButton(onClick = { act { deleting = "place/" + place.id } }) { Text("Remove destination") }
            }
        }
        if (journal.guest) return@LazyColumn
        if (journal.routes.isNotEmpty()) {
            item {
                Text("Favorite routes", style = MaterialTheme.typography.titleLarge)
                Text("Choose a region in Plan an offline route to use these stops from your current position.")
            }
            items(journal.routes, key = { "route/" + it.id }) { route ->
                Text(route.name, style = MaterialTheme.typography.titleMedium)
                Text(route.waypoints.joinToString(" → ") { it.name })
                if (deleting == "route/" + route.id) {
                    Button(onClick = { act { trips.removeRoute(route.id); deleting = null } }) { Text("Confirm removal") }
                    TextButton(onClick = { deleting = null }) { Text("Cancel") }
                } else TextButton(onClick = { act { deleting = "route/" + route.id } }) { Text("Remove favorite route") }
            }
        }
        item {
            HorizontalDivider()
            Text("Parking spot", style = MaterialTheme.typography.titleLarge)
            val spot = journal.parking
            if (spot != null) {
                Text(whenSaved(spot.savedAt))
                Text(String.format(Locale.ROOT, "%.6f, %.6f", spot.latitude, spot.longitude))
            } else Text("Save the current GPS coordinates separately from the journal.")
            OutlinedButton(enabled = panel.preciseLocation, onClick = { act {
                if (!cockpit.hasLocation || !trips.park()) cockpit.notify("Wait for a fresh GPS reading")
            } }) { Text(if (spot == null) "Save parking spot" else "Replace with current position") }
            if (spot != null) {
                TextButton(onClick = { act { trips.clearParking() } }) { Text("Clear parking spot") }
                var name by remember(spot) { mutableStateOf("") }
                OutlinedTextField(value = name, onValueChange = { name = it.take(80) }, singleLine = true,
                    label = { Text("Destination name") })
                OutlinedButton(enabled = name.isNotBlank(), onClick = { act {
                    if (trips.savePlace(name, spot.latitude, spot.longitude)) name = ""
                    else cockpit.notify("Use a short name with letters or remove an old destination.")
                } }) { Text("Save parked location as a destination") }
            }
        }
        item {
            HorizontalDivider()
            Text("Local journal", style = MaterialTheme.typography.titleLarge)
            Text("${journal.history.size} trips · ${distance(journal.totalMeters, miles)} measured")
            val milestones = remember(journal.history, miles) { journal.milestones(miles) }
            if (milestones.isNotEmpty()) Text("Milestones · " + milestones.joinToString(" · "))
            if (journal.history.isNotEmpty()) {
                FilterChip(selected = favorites, onClick = { act { favorites = !favorites } }, label = { Text("Favorites only") })
                TextButton(onClick = { act { deleting = "all"; sharing = null } }) { Text("Delete history") }
                if (deleting == "all") {
                    Text("Remove completed trips, favorites and all recorded segments except an active or interrupted drive? " +
                        "Parking, saved places, favorite routes and cloud copies stay saved.")
                    Button(onClick = { act { trips.remove(null); deleting = null } }) { Text("Delete all trips") }
                    TextButton(onClick = { deleting = null }) { Text("Cancel") }
                }
            }
        }
        items(journal.history.filter { !favorites || it.favorite }, key = { it.id }) { entry ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(whenSaved(entry.startedAt), color = MaterialTheme.colorScheme.primary)
                    Text(entry.card(miles), style = MaterialTheme.typography.titleMedium)
                    if (sharing == entry) {
                        Text("Only the VELOX drive line above will be shared. Dates and positions stay private.")
                        Button(onClick = { act {
                            sharing = null
                            if (trips.screen.value.journal?.history?.contains(entry) == true) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, entry.card(miles))
                                }
                                cockpit.shareTrip(Intent.createChooser(intent, "Share this drive"))
                            }
                        } }) { Text("Choose where to share") }
                        TextButton(onClick = { sharing = null }) { Text("Cancel") }
                    } else if (deleting == entry.id) {
                        Text("Remove this trip and its recorded segments from this panel? Cloud copies stay saved.")
                        Button(onClick = { act { trips.remove(entry.id); deleting = null } }) { Text("Confirm delete") }
                        TextButton(onClick = { deleting = null }) { Text("Cancel") }
                    } else {
                        TextButton(onClick = { act { trips.favorite(entry.id) } }) {
                            Text(if (entry.favorite) "Remove favorite" else "Favorite")
                        }
                        TextButton(onClick = { act { sharing = entry; deleting = null } }) { Text("Preview sharing") }
                        TextButton(onClick = { act { deleting = entry.id; sharing = null } }) { Text("Delete trip") }
                    }
                }
            }
        }
        if (journal.tracks.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text("GPS segments", style = MaterialTheme.typography.titleLarge)
                Text("Gaps can occur. Restored segments without a local trip are listed separately. " +
                    "Deleting segments leaves summaries and cloud copies intact.")
                if (screen.active == null) {
                    if (deleting == "tracks") {
                        Button(onClick = { act { trips.removeTrack(null); deleting = null } }) { Text("Confirm delete all segments") }
                        TextButton(onClick = { deleting = null }) { Text("Cancel") }
                    } else TextButton(onClick = { act { deleting = "tracks" } }) { Text("Delete all GPS segments") }
                } else Text("Finish the trip to remove GPS segments.")
            }
            items(journal.tracks, key = { "track/" + it.chunk.id }) { part ->
                val chunk = part.chunk
                val key = "track/" + chunk.id
                val points = chunk.points
                Text(whenSaved(points.first().at) + " · ${points.size} samples" +
                    if (part.tripId == null) " · Separate segment" else "")
                TextButton(onClick = { act { visible = if (visible == key) null else key } }) {
                    Text(if (visible == key) "Hide samples" else "Review coordinates and times")
                }
                if (visible == key) Text(remember(part) {
                    val date = DateFormat.getDateTimeInstance()
                    points.joinToString("\n") { "${date.format(Date(it.at))} · ${it.lat}, ${it.lon}" }
                })
                if (screen.active == null) {
                    if (deleting == key) {
                        Button(onClick = { act { trips.removeTrack(chunk.id); deleting = null } }) { Text("Confirm delete segment") }
                        TextButton(onClick = { deleting = null }) { Text("Cancel") }
                    } else TextButton(onClick = { act { deleting = key } }) { Text("Delete segment") }
                }
            }
        }
    }
}
