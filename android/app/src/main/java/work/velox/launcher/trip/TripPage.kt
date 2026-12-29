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

private fun whenSaved(epoch: Long) =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epoch))

@Composable
fun TripPage(miles: Boolean, cockpit: Cockpit) {
    val trips = cockpit.trips
    val screen by trips.screen.collectAsState()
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
            Text(if (journal.guest) "Temporary trips · No history"
                else "Local driver · This panel only. No route tracking or cloud upload.")
            Text("Distance uses GPS speed while VELOX is visible. An asterisk marks missing segments.")
            val progress = screen.line(miles)
            when {
                progress != null -> {
                    Text(progress, style = MaterialTheme.typography.headlineSmall)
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
        if (journal.guest) return@LazyColumn
        item {
            HorizontalDivider()
            Text("Parking spot", style = MaterialTheme.typography.titleLarge)
            val spot = journal.parking
            if (spot != null) {
                Text(whenSaved(spot.savedAt))
                Text(String.format(Locale.ROOT, "%.6f, %.6f", spot.latitude, spot.longitude))
            } else Text("Save the current GPS coordinates separately from the journal.")
            OutlinedButton(onClick = { act {
                if (!trips.park()) cockpit.notify("Wait for a fresh GPS reading")
            } }) { Text(if (spot == null) "Save parking spot" else "Replace with current position") }
            if (spot != null) TextButton(onClick = { act { trips.clearParking() } }) { Text("Clear parking spot") }
        }
        item {
            HorizontalDivider()
            Text("Local journal", style = MaterialTheme.typography.titleLarge)
            Text("${journal.history.size} trips · ${distance(journal.totalMeters, miles)} measured")
            if (journal.history.isNotEmpty()) {
                FilterChip(selected = favorites, onClick = { act { favorites = !favorites } }, label = { Text("Favorites only") })
                TextButton(onClick = { act { deleting = "all"; sharing = null } }) { Text("Delete history") }
                if (deleting == "all") {
                    Text("Remove all completed trips and favorites? Your parking spot stays saved.")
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
    }
}
