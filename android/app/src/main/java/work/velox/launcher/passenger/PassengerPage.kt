package work.velox.launcher.passenger

import android.app.KeyguardManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import work.velox.launcher.Cockpit
import work.velox.launcher.link.LinkProblem
import work.velox.launcher.link.ScanQr
import work.velox.launcher.link.SongStatus
import work.velox.launcher.link.explanation

@Composable
@Suppress("DEPRECATION")
fun PassengerPage(cockpit: Cockpit) {
    val activity = LocalActivity.current ?: return
    val host = cockpit.passengers
    if (!host.configured) {
        Text("Passenger requests are unavailable in this build. Local playback still works.", Modifier.padding(16.dp))
        return
    }
    DisposableEffect(activity) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val window = activity.window
        val wasProtected = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose {
            host.hideCode()
            if (!wasProtected) window.clearFlags(flag)
        }
    }
    val screen by host.screen.collectAsStateWithLifecycle()
    val player by cockpit.music.screen.collectAsStateWithLifecycle()
    val choices = remember(player.book) { player.book.choices() }
    var chosen by remember(choices, screen.session) { mutableStateOf<CollectionChoice?>(null) }
    val catalog = remember(chosen, player.book) { chosen?.let { SharedCatalog(player.book, it) } }
    val invitation = screen.invitation
    var remaining by remember(invitation) { mutableLongStateOf(invitation?.remainingSeconds() ?: 0) }
    LaunchedEffect(invitation) {
        invitation ?: return@LaunchedEffect
        while (cockpit.passengersAllowed() && remaining > 0) {
            delay(250)
            remaining = invitation.remainingSeconds()
        }
        host.hideCode()
    }
    val session = screen.session
    val status = screen.status
    val trip = host.trip()
    val available = player.ready && !player.scanning && player.local && !player.connecting
    LazyColumn(
        Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Passenger requests", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                if (session != null) Button(onClick = cockpit::endPassengers) { Text("Stop sharing") }
            }
            if (screen.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (screen.message.isNotEmpty()) Text(screen.message)
            screen.problem?.let { issue ->
                val text = when (issue) {
                    LinkProblem.Limited -> "Hosting limit reached. Try again later."
                    LinkProblem.Offline -> "Could not reach the service. Check your network."
                    LinkProblem.Conflict -> "An earlier session may still be open. Close it before sharing again."
                    LinkProblem.Expired -> "This invitation or guest request has expired."
                    else -> issue.explanation()
                }
                Text(text, color = MaterialTheme.colorScheme.error)
                if (issue == LinkProblem.UnlockRequired) OutlinedButton(onClick = {
                    cockpit.parked {
                        val intent = activity.getSystemService(KeyguardManager::class.java)
                            ?.createConfirmDeviceCredentialIntent("Unlock VELOX", "Return to passenger settings after unlocking.")
                        try {
                            if (intent != null) activity.startActivity(intent) else cockpit.notify("Unlock the panel in Android")
                        } catch (_: RuntimeException) { cockpit.notify("Unlock the panel in Android") }
                    }
                }) { Text("Unlock panel") }
            }
        }
        if (session == null) {
            item {
                Text("Link a driver account and start a trip. Select a collection while parked and approve each browser.")
                OutlinedButton(enabled = !screen.busy, onClick = host::recover) { Text("Close previous session") }
                if (!trip) Text("Start a trip before inviting passengers.")
                if (!available) Text("Play a local song to make a queue available. Panel audio cannot accept requests.")
            }
            if (trip && available && !screen.busy && !screen.checkClosure) {
                if (catalog == null) {
                    items(choices) { choice ->
                        OutlinedButton(onClick = { chosen = choice }, modifier = Modifier.fillMaxWidth()) { Text(choice.name) }
                    }
                } else {
                    item {
                        Text(chosen?.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { chosen = null }) { Text("Choose another list") }
                        when {
                            catalog.tracks.isEmpty() -> Text("No playable songs. Check the drive or select another list.")
                            !catalog.eligible -> Text("Choose a smaller list with up to 250 playable songs.")
                            else -> {
                                Text("Only the titles and artists below will be shared online for up to four hours. Guests can add to the queue without starting playback.")
                                Button(onClick = { host.start(catalog) }) { Text("Share ${catalog.tracks.size} songs and invite") }
                            }
                        }
                    }
                    if (catalog.eligible) items(catalog.tracks) { Text("${it.title} · ${it.artist}") }
                }
            }
        } else {
            item {
                val until = session.expiresAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
                Text("Sharing until $until or trip end. Verify each guest label on their phone.")
                if (status != null) {
                    val pending = status.requests.count { it.status == SongStatus.Pending }
                    val queued = status.requests.count { it.status == SongStatus.Queued }
                    val missing = status.requests.count { it.status == SongStatus.Unavailable }
                    Text("$pending pending · $queued queued · $missing unavailable")
                }
            }
            items(status?.guests.orEmpty(), key = { it.requestId.toString() }) { guest ->
                Column {
                    Text("${guest.label} · " + if (guest.approved) "Approved" else "Waiting for approval")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!guest.approved) Button(enabled = !screen.busy, onClick = { host.guest(guest, true) }) { Text("Approve") }
                        OutlinedButton(enabled = !screen.busy, onClick = { host.guest(guest, false) }) {
                            Text(if (guest.approved) "Revoke" else "Deny")
                        }
                    }
                }
            }
            item {
                if (invitation != null && remaining > 0 && cockpit.passengersAllowed()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Scan on one phone · ${remaining}s left")
                        ScanQr(invitation)
                        OutlinedButton(onClick = host::hideCode) { Text("Hide code") }
                    }
                } else {
                    Button(enabled = !screen.busy, onClick = host::invite) { Text("Invite another passenger") }
                }
            }
        }
    }
}
