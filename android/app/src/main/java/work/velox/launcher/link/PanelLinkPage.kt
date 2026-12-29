package work.velox.launcher.link

import android.app.KeyguardManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.nowMs

internal fun qr(code: ScanCode) = QRCodeWriter().encode(
    code.url, BarcodeFormat.QR_CODE, 1, 1,
    mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4)
)

@Composable
fun ScanQr(code: ScanCode) {
    val matrix = remember(code) { qr(code) }
    Canvas(Modifier.size(208.dp).semantics { contentDescription = "One-use QR code" }) {
        drawRect(Color.White)
        val step = (size.minDimension / matrix.width).toInt().toFloat()
        val x0 = ((size.width - matrix.width * step) / 2).toInt()
        val y0 = ((size.height - matrix.height * step) / 2).toInt()
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x0 + step * x, y0 + step * y), Size(step, step))
        }
    }
}

internal fun LinkProblem.explanation() = when (this) {
    LinkProblem.LockRequired -> "Set a secure screen lock in Android before linking a driver account."
    LinkProblem.UnlockRequired -> "Confirm the panel screen lock. Return to parked Settings after unlocking."
    LinkProblem.ProtectionUnavailable -> "This panel cannot protect a saved connection. Local driving controls remain available."
    LinkProblem.Unreadable -> "The saved connection cannot be opened. Revoke it from your phone before removing the local copy."
    LinkProblem.Offline -> "Connection interrupted. Check the network and retry. Review linked panels on your phone if approval already completed."
    LinkProblem.Expired -> "This code has expired or was already used. Request a new one."
    LinkProblem.NotLinked -> "The panel link is no longer valid. Link the panel again."
    LinkProblem.Denied -> "Approval unavailable. Park safely and retry."
    LinkProblem.Limited -> "Too many attempts. Wait a minute before retrying."
    LinkProblem.Conflict -> "A connection already exists. Reopen this screen to review it."
    LinkProblem.Storage -> "Could not save the link. Check panel storage."
    LinkProblem.Invalid, LinkProblem.Rejected -> "The service could not confirm this request. Try again."
}

@Composable
@Suppress("DEPRECATION")
fun PanelLinkPage(cockpit: Cockpit) {
    val activity = LocalActivity.current ?: return
    val link = remember(activity, cockpit.owner) { PanelLink.create(activity, cockpit.owner) }
    val screen = activity.window
    DisposableEffect(screen) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val wasSecure = screen.attributes.flags and flag != 0
        screen.addFlags(flag)
        onDispose { if (!wasSecure) screen.clearFlags(flag) }
    }
    if (link == null) {
        Text("Account linking is unavailable in this build. Local controls still work.", Modifier.padding(18.dp))
        return
    }
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf<LinkedPanel?>(null) }
    var usage by remember(panel, link) { mutableStateOf<Pair<Long, UsageSnapshot>?>(null) }
    var pending by remember { mutableStateOf<Pairing?>(null) }
    var name by remember { mutableStateOf("VELOX panel") }
    var email by remember { mutableStateOf("") }
    var mail by remember { mutableStateOf<EmailChallenge?>(null) }
    var digits by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<LinkProblem?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var forget by remember { mutableStateOf(false) }
    var seconds by remember { mutableLongStateOf(0) }

    fun eligible() = cockpit.linkAllowed() && activity.hasWindowFocus() && !activity.isFinishing

    suspend fun perform(action: suspend () -> Unit) {
        if (!eligible() || busy) return
        busy = true
        failure = null
        note = null
        try {
            action()
        } catch (error: LinkFailure) {
            failure = error.problem
            if (error.problem == LinkProblem.UnlockRequired || error.problem == LinkProblem.Unreadable) ready = false
        } finally {
            busy = false
        }
    }

    suspend fun refresh() = perform {
        panel = link.saved()
        ready = true
    }

    LaunchedEffect(link) { refresh() }
    LaunchedEffect(usage) {
        val reading = usage ?: return@LaunchedEffect
        delay((reading.first - nowMs()).coerceAtLeast(0L))
        if (usage === reading) {
            usage = null
            note = "Service limits may have changed. Check again."
        }
    }
    val challengeEmail = mail
    LaunchedEffect(challengeEmail) {
        challengeEmail ?: return@LaunchedEffect
        while (eligible() && challengeEmail.valid()) delay(500)
        if (mail === challengeEmail) {
            digits = ""
            mail = null
            failure = if (challengeEmail.valid()) LinkProblem.Denied else LinkProblem.Expired
        }
    }
    val challenge = pending
    LaunchedEffect(challenge) {
        challenge ?: return@LaunchedEffect
        while (eligible()) {
            seconds = challenge.scan.remainingSeconds()
            if (seconds == 0L) break
            delay(250)
        }
        if (pending === challenge) {
            pending = null
            failure = if (seconds == 0L) LinkProblem.Expired else LinkProblem.Denied
        }
    }
    LaunchedEffect(challenge) {
        challenge ?: return@LaunchedEffect
        try {
            while (eligible() && pending === challenge) {
                delay(1800)
                val result = link.exchange(challenge) {
                    withContext(Dispatchers.Main.immediate) { eligible() && pending === challenge }
                }
                if (result != null) {
                    panel = result
                    pending = null
                    return@LaunchedEffect
                }
            }
        } catch (error: LinkFailure) {
            pending = null
            failure = error.problem
            if (error.problem == LinkProblem.UnlockRequired) ready = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Driver account", style = MaterialTheme.typography.headlineSmall)
        failure?.let { Text(it.explanation(), color = MaterialTheme.colorScheme.error) }
        note?.let { Text(it) }
        val saved = panel
        when {
            busy -> Text("Checking connection…")
            challenge != null -> {
                val details: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Approve $name", style = MaterialTheme.typography.titleMedium)
                        Text("Scan with your phone. Sign in and approve only if the panel name matches.")
                        Text("Code expires in ${seconds}s", color = MaterialTheme.colorScheme.primary)
                        OutlinedButton(onClick = { pending = null }) { Text("Cancel pairing") }
                    }
                }
                BoxWithConstraints {
                    if (maxWidth >= 500.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            ScanQr(challenge.scan)
                            details()
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ScanQr(challenge.scan)
                            details()
                        }
                    }
                }
            }
            failure == LinkProblem.UnlockRequired -> Button(onClick = {
                cockpit.parked {
                    val intent = activity.getSystemService(KeyguardManager::class.java)
                        ?.createConfirmDeviceCredentialIntent("Unlock VELOX", "Return to parked Settings after unlocking.")
                    try {
                        if (intent == null) failure = LinkProblem.ProtectionUnavailable else activity.startActivity(intent)
                    } catch (_: RuntimeException) {
                        failure = LinkProblem.ProtectionUnavailable
                    }
                }
            }) { Text("Unlock panel") }
            !ready -> OutlinedButton(onClick = { scope.launch { refresh() } }) { Text("Check again") }
            challengeEmail != null -> {
                Text("If this address is registered, enter the code from your email within ten minutes.")
                OutlinedTextField(
                    value = digits,
                    onValueChange = { if (it.length <= 10 && it.all { c -> c in '0'..'9' }) digits = it },
                    singleLine = true, label = { Text("Email code") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                Button(enabled = digits.length in 6..10, onClick = {
                    scope.launch {
                        perform {
                            val supplied = digits
                            digits = ""
                            panel = link.confirmCode(challengeEmail, supplied) {
                                withContext(Dispatchers.Main.immediate) { eligible() && mail === challengeEmail }
                            }
                            mail = null
                            email = ""
                        }
                    }
                }) { Text("Verify and link this panel") }
                OutlinedButton(onClick = { digits = ""; mail = null }) { Text("Cancel email code") }
            }
            saved != null -> {
                Text("Panel linked · ${saved.deviceId.toString().takeLast(8)}", color = MaterialTheme.colorScheme.primary)
                Text("Saved access expires ${saved.expiresAt.atZone(ZoneId.systemDefault()).toLocalDate()}.")
                OutlinedButton(onClick = {
                    scope.launch {
                        perform {
                            usage = null
                            try {
                                val started = nowMs()
                                val snapshot = link.usage(saved.deviceId) {
                                    withContext(Dispatchers.Main.immediate) { eligible() && panel == saved }
                                }
                                if (eligible() && panel == saved) usage = (started + snapshot.validForMs) to snapshot
                            } catch (error: LinkFailure) {
                                if (error.problem == LinkProblem.NotLinked) panel = null
                                if (error.problem == LinkProblem.Offline || error.problem == LinkProblem.Invalid)
                                    note = "Could not check service limits. Local controls still work."
                                else throw error
                            }
                        }
                    }
                }) { Text(if (usage == null) "Check service limits" else "Refresh service limits") }
                usage?.takeIf { it.first > nowMs() }?.let { (_, snapshot) ->
                    val localTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z").withZone(ZoneId.systemDefault())
                    Text("Account usage as of ${localTime.format(snapshot.at)}", style = MaterialTheme.typography.titleMedium)
                    for (item in snapshot.services) {
                        Text("${item.title} · ${item.status}", color = MaterialTheme.colorScheme.primary)
                        Text("${item.used} of ${item.limit} ${item.unit} used · ${item.remaining} remaining")
                        item.reset?.let { Text("Resets ${item.period} · ${localTime.format(it)}") }
                        item.overrideUntil?.let { Text("Temporary limit ends ${localTime.format(it)}") }
                    }
                    Text("To free space, review a category in Cloud backup and choose Delete cloud item. " +
                        "Check the effect on future restores before confirming.")
                }
                Text("Signing out revokes this panel and closes its passenger sessions. Local settings and music stay here.")
                Button(onClick = {
                    scope.launch {
                        perform {
                            cockpit.passengers.stopAndWait()
                            if (!eligible()) fail(LinkProblem.Denied)
                            link.signOut()
                            cockpit.passengers.unlinked()
                            panel = null
                            note = "Signed out. This panel no longer has account access."
                        }
                    }
                }) { Text("Sign out and revoke panel") }
            }
            else -> {
                Text("Approve this panel from your phone. Linking does not upload personal settings.")
                OutlinedTextField(
                    value = name, onValueChange = { if (it.length <= 48) name = it },
                    singleLine = true, label = { Text("Panel name") }, modifier = Modifier.widthIn(max = 440.dp)
                )
                Button(enabled = name.isNotBlank(), onClick = {
                    scope.launch {
                        perform {
                            name = name.trim()
                            val next = link.begin(name)
                            if (eligible()) {
                                seconds = next.scan.remainingSeconds()
                                pending = next
                            }
                        }
                    }
                }) { Text("Create sign-in QR") }
                if (link.emailAvailable) {
                    Text("Or sign in with an existing email account")
                    OutlinedTextField(
                        value = email, onValueChange = { if (it.length <= 254) email = it },
                        singleLine = true, label = { Text("Email address") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                    )
                    Button(enabled = name.isNotBlank() && email.isNotBlank(), onClick = {
                        scope.launch {
                            perform {
                                val next = link.sendCode(email.trim(), name.trim()) {
                                    withContext(Dispatchers.Main.immediate) { eligible() }
                                }
                                if (eligible()) mail = next
                            }
                        }
                    }) { Text("Send email code") }
                }
            }
        }
        if (!busy && (saved != null || failure == LinkProblem.Unreadable || failure == LinkProblem.LockRequired)) {
            if (forget) {
                Text("Remove only the saved key on this panel? To end remote access, revoke the panel from your phone.")
                OutlinedButton(onClick = {
                    scope.launch {
                        perform {
                            cockpit.passengers.stopAndWait()
                            if (!eligible()) fail(LinkProblem.Denied)
                            link.forgetHere()
                            cockpit.passengers.unlinked()
                            panel = null
                            ready = false
                            forget = false
                            note = "Local access removed. Review linked panels on your phone."
                        }
                    }
                }) { Text("Remove local key") }
                TextButton(onClick = { forget = false }) { Text("Keep connection") }
            } else {
                TextButton(onClick = { cockpit.parked { forget = true } }) { Text("Forget on this panel only") }
            }
        }
    }
}
