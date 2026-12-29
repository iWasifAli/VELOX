package work.velox.launcher.calls

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import work.velox.launcher.Cockpit
import work.velox.launcher.nowMs

// This entire subtree is inside PhonePage's secure window. Don't restore names, drafts or reviews.
@Composable
internal fun PhoneFavorites(cockpit: Cockpit, close: () -> Unit) {
    val driver = cockpit.driver?.takeIf { it.protected && cockpit.phoneAllowed() } ?: return
    val app = LocalContext.current.applicationContext
    val store = remember(driver.id) { PhoneBookStore(app, driver.id) }
    var book by remember { mutableStateOf<PhoneBook?>(null) }
    var dialer by remember { mutableStateOf<DialerTarget?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PhoneFavorite?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<DialReview?>(null) }
    val scope = rememberCoroutineScope()

    fun reset() {
        review?.cancel()
        review = null
        adding = false
        removing = null
        clearing = false
    }
    BackHandler {
        if (!saving && (review != null || adding || removing != null || clearing)) reset()
        else close()
    }
    DisposableEffect(cockpit) { onDispose { review?.cancel() } }
    LaunchedEffect(store) {
        try {
            book = withContext(Dispatchers.IO) { store.load() }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
        while (cockpit.phoneAllowed()) {
            val current = withContext(Dispatchers.IO) { app.currentDialer() }
            if (!cockpit.phoneAllowed() || !loading && current != dialer) {
                reset()
                close()
                return@LaunchedEffect
            }
            dialer = current
            loading = false
            delay(1_000)
        }
        close()
    }

    fun change(next: PhoneBook?) {
        if (saving || loading || next == null && !clearing) return
        cockpit.phoneSetup {
            val before = book
            val expected = dialer
            saving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        suspend fun allowed(): Boolean {
                            if (next != null && (next.identity != expected?.identity ||
                                    app.currentDialer() != expected)) return false
                            return withContext(Dispatchers.Main.immediate) { cockpit.phoneAllowed() }
                        }
                        if (next != null) store.save(before, next, ::allowed)
                        else store.erase(::allowed)
                    }
                    failed = false
                    book = next?.takeIf { it.entries.isNotEmpty() }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    book = null
                    failed = true
                } finally {
                    reset()
                    saving = false
                }
            }
        }
    }

    val target = dialer
    val saved = book
    val pending = review
    val deleting = removing
    val entries = saved?.entries.orEmpty()
    LaunchedEffect(pending) {
        if (pending != null) {
            delay(pending.remaining(nowMs()))
            if (review === pending) {
                reset()
                cockpit.notify("Review expired. Choose the recipient again.")
            }
        }
    }

    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        key(adding, pending, deleting, clearing) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    loading || saving -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    clearing -> {
                        Text("Erase all phone favorites for this driver on this panel?")
                        Button(onClick = { change(null) }) { Text("Erase all phone favorites") }
                        TextButton(onClick = ::reset) { Text("Cancel") }
                    }
                    failed || target == null || saved != null && saved.identity != target.identity -> {
                        Text(when {
                            failed -> "Could not verify private storage. Reopen favorites to retry."
                            target == null -> "No verified Android default dialer. Check your panel’s phone app."
                            else -> "Your dialer changed. Switch back to see these favorites."
                        })
                        if (failed || saved != null) OutlinedButton(onClick = { clearing = true }) {
                            Text("Clear saved favorites")
                        }
                    }
                    pending != null && saved != null -> {
                        Text("Check recipient", style = MaterialTheme.typography.titleLarge)
                        Recipient(pending.recipient)
                        Text("Share only this number with the Android dialer within 15 seconds.")
                        Text(target.packageName)
                        Text("Choose the phone or SIM and confirm the call there.")
                        Button(onClick = {
                            if (review === pending && !saving) {
                                review = null
                                cockpit.dialFavorite(pending, saved)
                            }
                        }) { Text("Send number to dialer") }
                        OutlinedButton(onClick = ::reset) { Text("Cancel") }
                    }
                    deleting != null && saved != null -> {
                        Text("Remove this favorite?")
                        Recipient(deleting)
                        Button(onClick = {
                            if (removing == deleting) change(saved.copy(entries = entries - deleting))
                        }) { Text("Remove") }
                        TextButton(onClick = ::reset) { Text("Cancel") }
                    }
                    adding -> {
                        var name by remember { mutableStateOf("") }
                        var number by remember { mutableStateOf("") }
                        Text("Save only for this driver and dialer. Use a trusted keyboard. No contact access or backup.")
                        Text(target.packageName)
                        OutlinedTextField(name, { name = if (it.length > 64) "" else it },
                            label = { Text("Name · up to 32 characters") },
                            singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                        OutlinedTextField(number, { number = if (it.length > 32) "" else it },
                            label = { Text("Phone number") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        val valid = validPhoneFavorite(name, number)
                        val duplicate = entries.any { it.number == number }
                        Text(if (duplicate) "This number is already saved."
                            else "Start the name with a letter. Use 7–15 digits, optionally starting with +. No spaces or codes.")
                        Button(enabled = valid && !duplicate, onClick = {
                            if (adding && valid && !duplicate && entries.size < MAX_FAVORITES)
                                change(PhoneBook(target.identity, entries + PhoneFavorite(name, number)))
                        }) { Text("Save private favorite") }
                        TextButton(onClick = ::reset) { Text("Cancel") }
                    }
                    else -> {
                        Text("Phone favorites", style = MaterialTheme.typography.headlineSmall)
                        Text("Typed numbers stay encrypted on this panel until removed. Review before sharing with Android.")
                        if (entries.size < MAX_FAVORITES) Button(onClick = {
                            cockpit.phoneSetup { adding = true }
                        }) { Text("Add favorite") }
                        else Text("All $MAX_FAVORITES favorites used. Remove one to add another.")
                        for (entry in entries) Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Recipient(entry)
                                Row {
                                    Button(onClick = {
                                        cockpit.phoneSetup { review = DialReview(driver.id, target, entry, nowMs()) }
                                    }) { Text("Review number") }
                                    TextButton(onClick = { removing = entry }) { Text("Remove") }
                                }
                            }
                        }
                        if (entries.isNotEmpty()) OutlinedButton(onClick = { clearing = true }) {
                            Text("Clear saved favorites")
                        }
                    }
                }
                TextButton(onClick = { reset(); close() }) { Text("Back to Phone and Bluetooth") }
            }
        }
    }
}

@Composable
private fun Recipient(entry: PhoneFavorite) {
    Text(entry.name, style = MaterialTheme.typography.titleMedium)
    Text(entry.number, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Ltr))
}
