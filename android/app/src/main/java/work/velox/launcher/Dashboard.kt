package work.velox.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import java.time.Instant
import kotlinx.coroutines.delay
import work.velox.launcher.garage.GaragePage
import work.velox.launcher.updates.UpdatePage
import work.velox.launcher.audio.SoundPage
import work.velox.launcher.scenes.ScenePage
import work.velox.launcher.scenes.DriveActions
import work.velox.launcher.media.MusicPage
import work.velox.launcher.voice.LiquidMetal
import work.velox.launcher.voice.OrbFrame
import work.velox.launcher.sync.retryWindow
import work.velox.launcher.sync.watchConnections
import work.velox.launcher.sync.watchSettings
import work.velox.launcher.voice.rememberVoiceOrb

@Composable
private fun cloudHint(s: Screen, cockpit: Cockpit): String? {
    val client = cockpit.backups ?: return null
    val link = cockpit.backupLink ?: return null
    if (!s.retryWindow() || cockpit.drivers.busy) return null
    var network by remember(client) { mutableStateOf<android.net.Network?>(null) }
    LaunchedEffect(client) {
        client.watchConnections(cockpit.getApplication(), link, cockpit::retryAllowed) { network = it }
    }
    val validated = network ?: return null
    if (s.page != Page.Settings || cockpit.greetingPlayer.active) return null
    var hint by remember(client, validated) { mutableStateOf<String?>(null) }
    LaunchedEffect(client, validated) {
        client.watchSettings(link, cockpit, {
            network == validated && cockpit.screen.value.page == Page.Settings &&
                !cockpit.greetingPlayer.active && cockpit.retryAllowed()
        }) { hint = it }
    }
    return hint
}

@Composable
internal fun Dashboard(
    s: Screen,
    cockpit: Cockpit,
    requestLocation: () -> Unit,
    requestVoice: () -> Unit,
    pickMusic: () -> Unit,
    pickDiagnosticExport: () -> Unit = {},
    opening: OpeningLight? = null
) {
    val pickSpeech = work.velox.launcher.voice.rememberSpeechPicker(cockpit)
    val backupHint = cloudHint(s, cockpit)
    val scheme = s.layout.appearance.scheme()
    val window = androidx.activity.compose.LocalActivity.current?.window
    if (window != null && (cockpit.appReview != null || s.page == Page.Settings)) {
        DisposableEffect(window) {
            val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
            val already = window.attributes.flags and flag != 0
            window.addFlags(flag)
            onDispose { if (!already) window.clearFlags(flag) }
        }
    }
    DisposableEffect(window, s.layout.brightness) {
        val previous = window?.attributes?.screenBrightness
        val brightness = s.layout.brightness
        if (window != null && brightness != null) {
            window.attributes = window.attributes.apply { screenBrightness = brightness / 100f }
        }
        onDispose {
            if (window != null && brightness != null && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(color = scheme.background) {
            DashboardFrame(s, cockpit) { shallow ->
                val review = cockpit.appReview
                val route = cockpit.navigation.active.takeIf { s.unlocked }
                val compactRoute = shallow && s.page == Page.Drive && route != null
                val orb = rememberVoiceOrb(s, cockpit)
                Header(s, cockpit, compactRoute, orb)
                if (s.page == Page.Drive && s.unlocked && !compactRoute) BoxWithConstraints(Modifier.fillMaxWidth()) {
                    TripProgress(cockpit, s.layout.miles, maxHeight < 116.dp)
                }
                if (s.page == Page.Drive && route == null && s.unlocked && review == null) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (fitDriveActions(maxWidth.value.toInt(), maxHeight.value.toInt(), LocalDensity.current.fontScale))
                            DriveActions(cockpit)
                    }
                    if (s.layout.pins.isNotEmpty() && !s.audioBusy && !s.listening) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            if (fitFavorites(maxWidth.value.toInt(), maxHeight.value.toInt()) && cockpit.favoritesVisible())
                                HomeFavorites(s, cockpit)
                        }
                    }
                }
                val body = if (s.page.showDock) Modifier else Modifier.panelGlass(s.layout.theme.corner).padding(10.dp)
                Box(Modifier.fillMaxWidth().weight(1f).then(body)) {
                    when (s.page) {
                        Page.Drive -> when {
                            route != null -> work.velox.launcher.navigation.GuidanceView(s, cockpit, route)
                            review != null && s.unlocked && !s.audioBusy ->
                                PermissionCard(review.preview.message, review.disclosure, "Send",
                                    true, { cockpit.sendApp(review) }, cockpit::cancelVoice)
                            else -> Instruments(s, cockpit, orb, opening)
                        }
                        Page.Route -> work.velox.launcher.navigation.RoutePage(cockpit, s.layout.miles)
                        Page.Regions -> work.velox.launcher.navigation.RegionPage(cockpit)
                        Page.Phone -> work.velox.launcher.calls.PhonePage(cockpit)
                        Page.Welcome, Page.PanelCheck -> work.velox.launcher.compatibility.PanelCheck(s, cockpit)
                        Page.Garage -> GaragePage(s, cockpit)
                        Page.Passengers -> work.velox.launcher.passenger.PassengerPage(cockpit)
                        Page.Profiles -> work.velox.launcher.profile.DriverPage(cockpit)
                        Page.Assistant -> work.velox.launcher.voice.VoicePage(cockpit)
                        Page.Backups -> work.velox.launcher.sync.BackupPage(cockpit)
                        Page.Account -> work.velox.launcher.link.PanelLinkPage(cockpit)
                        Page.Updates -> UpdatePage(cockpit)
                        Page.Trips -> work.velox.launcher.trip.TripPage(s.layout.miles, cockpit)
                        Page.Library -> MusicPage(cockpit, pickMusic)
                        Page.Sound -> SoundPage(cockpit)
                        Page.Scenes -> ScenePage(cockpit)
                        Page.Location -> PermissionCard(
                            "Use GPS speed?",
                            "Precise location powers speed, navigation and optional trip tracking. You can use the rest of VELOX without it.",
                            "Allow GPS", true, requestLocation, cockpit::drive
                        )
                        else -> PanelTools(s, cockpit, requestVoice, pickSpeech, pickDiagnosticExport, backupHint)
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardFrame(s: Screen, cockpit: Cockpit, content: @Composable ColumnScope.(Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val shade = Brush.verticalGradient(listOf(lerp(c.background, c.secondary, .055f), c.background, c.background))
    Column(Modifier.fillMaxSize().background(shade).safeDrawingPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
        // Compose measures the unweighted dock first, before any call or route content.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val shallow = maxHeight < 194.dp
            Column(Modifier.fillMaxSize()) { content(shallow) }
        }
        if (s.page.showDock) Controls(s, cockpit)
    }
}

@Composable
private fun TripProgress(cockpit: Cockpit, miles: Boolean, shallow: Boolean) {
    val trip by cockpit.trips.screen.collectAsState()
    if (shallow && !trip.recording) return
    val line = trip.line(miles) ?: return
    val label = if (trip.recording) "Recording GPS" else "Trip"
    Text("$label · $line", color = MaterialTheme.colorScheme.primary, maxLines = 1,
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SmallControl(text: String, label: String, action: () -> Unit) {
    TextButton(onClick = action, contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(54.dp, 48.dp).semantics { contentDescription = label }) {
        Text(text, maxLines = 1, fontSize = 12.sp, overflow = TextOverflow.Ellipsis)
    }
}

private fun Cockpit.waitingForWake(s: Screen) =
    s.listening && !offline.preparing && offline.waiting != null

@Composable
private fun Header(s: Screen, cockpit: Cockpit, compactRoute: Boolean, orb: OrbFrame?) {
    val assistant by cockpit.assistant.state.collectAsState()
    val prompt = assistant.confirm
    val confirmationId = assistant.confirmationId
    val fuel = cockpit.navigation.fuel?.takeIf {
        !s.listening && s.page == Page.Drive && !s.phone.busy && !assistant.active
    }
    val waiting = cockpit.waitingForWake(s)
    val message = when {
        s.phone.busy -> s.status ?: s.phone.label
        s.listening && cockpit.offline.preparing -> "Loading English… Tap Voice to cancel"
        waiting -> "Mic on · Say “${cockpit.offline.waiting?.words}”"
        s.listening -> "Listening… Tap Voice to stop"
        assistant.processing -> "Thinking · ${assistant.providerLabel} · Tap Voice to cancel"
        else -> s.status
    }
    @Composable
    fun RowScope.feedback(compact: Boolean, showOrb: Boolean = true) {
        if (waiting) {
            StatusLine(message, true, Modifier.weight(1f), null)
            SmallControl("Stop", "Stop wake listening", cockpit::cancelVoice)
        } else if (fuel != null) {
            val station = fuel.offer?.pick
            if (fuel.heard && station != null) {
                FilledTonalButton(modifier = Modifier.weight(1f),
                    onClick = { cockpit.navigation.decideFuel(fuel, true) }) {
                    Text("Add ${station.caption}?", maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            } else {
                val state = if (station == null) "Finding fuel…" else "Reviewing stop…"
                StatusLine(listOfNotNull(fuel.volume, state).joinToString(" · "), compact, Modifier.weight(1f), orb)
            }
            TextButton(onClick = { cockpit.navigation.decideFuel(fuel, false) }) {
                Text(if (fuel.heard) "No" else "Cancel")
            }
        } else if (prompt == null) StatusLine(message, compact, Modifier.weight(1f), orb)
        else {
            FilledTonalButton(modifier = Modifier.weight(1f), onClick = { cockpit.assistant.confirm(confirmationId) }) {
                if (showOrb) orb?.Draw(Modifier.size(28.dp))
                Text("${assistant.providerLabel} · " + work.velox.launcher.voice.labels.getValue(prompt) + "?", maxLines = 2)
            }
            TextButton(onClick = cockpit::cancelVoice) { Text("Cancel") }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val home = s.page == Page.Drive && s.systemHome != null
        val compact = maxWidth < 560.dp
        val sharing by cockpit.passengers.screen.collectAsState()
        val shared = s.page == Page.Drive && s.unlocked && sharing.session != null
        if (compactRoute) {
            val trip by cockpit.trips.screen.collectAsState()
            val controls = listOf(home, shared, s.phone.managed).count { it }
            val width = maxWidth.value.toInt()
            val reviewFits = canFitRouteReview(width, controls, trip.recording,
                LocalDensity.current.fontScale)
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (trip.recording) Text("REC", Modifier.width(36.dp).semantics {
                    contentDescription = "Recording GPS"
                }, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 1)
                if ((prompt != null || fuel != null) && !reviewFits) {
                    SmallControl("Cancel", "Cancel proposed action", cockpit::cancelVoice)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        orb?.Draw(Modifier.size(28.dp))
                    }
                } else feedback(true, canFitRouteReview(width - 28, controls,
                    trip.recording, LocalDensity.current.fontScale))
                if (shared) SmallControl("Stop", "Stop sharing", cockpit::endPassengers)
                if (home) SmallControl("System", "System Home", cockpit::systemHome)
                if (s.phone.managed) SmallControl("Calls", "Call controls", cockpit::callControls)
            }
            return@BoxWithConstraints
        }
        val shallow = maxHeight < 194.dp && maxWidth >= 280.dp
        val themeFits = maxWidth >= (if (home) 900.dp else 720.dp)
        val stack = ((prompt != null || fuel != null) && maxWidth < 760.dp) || (compact && (shared || waiting)) ||
            (!shallow && (compact && home || s.phone.managed && maxWidth < 760.dp))
        Column {
            if (stack) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                feedback(compact)
                if (shared) TextButton(onClick = cockpit::endPassengers) { Text("Stop sharing") }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!stack) feedback(compact)
                if (s.page == Page.Drive) {
                    if (shared && !stack) {
                        TextButton(onClick = cockpit::endPassengers) { Text("Stop sharing") }
                    }
                    if (home) {
                        TextButton(onClick = cockpit::systemHome) {
                            Text(if (compact && shallow) "System" else "System Home", maxLines = 1)
                        }
                        if (stack) Spacer(Modifier.weight(1f))
                    }
                    if (s.phone.managed) {
                        FilledTonalButton(onClick = cockpit::callControls) {
                            Text(if (compact && shallow) "Calls" else "Call controls", maxLines = 1)
                        }
                    } else {
                        val minimal = compact || (home && !themeFits) || shared || s.listening || prompt != null || fuel != null
                        if (!minimal && themeFits && s.status == null &&
                            LocalDensity.current.fontScale <= 1.3f) {
                            HeaderAction(s.layout.theme.name, Symbol.Theme) { cockpit.open(Page.Appearance) }
                        }
                        HeaderAction("Apps", Symbol.Apps, minimal) { cockpit.open(Page.Apps) }
                        HeaderAction("Settings", Symbol.Controls, minimal) { cockpit.open(Page.Settings) }
                    }
                } else {
                    TextButton(onClick = cockpit::drive) {
                        Text(when (s.page) {
                            Page.Appearance -> "Cancel"
                            Page.Welcome -> "Later"
                            else -> "Done"
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(message: String?, compact: Boolean, modifier: Modifier, orb: OrbFrame?) {
    Row(modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (orb != null) {
            orb.Draw(Modifier.size(if (compact) 28.dp else 42.dp))
        } else if (message == null || !compact) {
            Brand(compact || LocalDensity.current.fontScale > 1.3f)
        }
        if (message != null) {
            Text(
                message, Modifier.weight(1f).padding(horizontal = 10.dp),
                fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(Modifier.weight(1f))
            Clock()
            Spacer(Modifier.width(12.dp))
        }
    }
}

@Composable
private fun Clock() {
    val formats = panelFormats()
    var current by remember(formats) { mutableStateOf(formats.clock(Instant.now())) }
    LaunchedEffect(formats) {
        while (true) {
            delay(1000)
            current = formats.clock(Instant.now())
        }
    }
    Text(current, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

internal fun volumeLabel(s: Screen) = when {
    s.maximum <= 0 -> "Volume unavailable"
    s.muted -> "Media muted"
    else -> "Volume ${s.volume} / ${s.maximum}"
}

private fun Dock.symbol(s: Screen): String = when (this) {
    Dock.Home -> "M3 10L10.5 3.5Q12 2 13.5 3.5L21 10V18Q21 21 18 21H6Q3 21 3 18ZM9 16H15"
    Dock.Maps -> "M21 3L15 21L11 13L3 9ZM11 13L21 3"
    Dock.Voice -> "M6 6 H18 V18 H6 Z"
    Dock.Softer -> "M2 9H6L11 5V19L6 15H2ZM15 12H22"
    Dock.Louder -> "M2 9H6L11 5V19L6 15H2ZM15 12H22M18.5 8.5V15.5"
    Dock.Mute -> "M3 9 H7 L12 4 V20 L7 15 H3 Z " + if (s.muted)
        "M16 9 L22 15 M16 15 L22 9" else "M16 8 Q20 12 16 16 M19 5 Q26 12 19 19"
    Dock.Play -> if (s.playing) "M8 5 V19 M16 5 V19" else "M6 4 L20 12 L6 20 Z"
    Dock.Next -> "M5 5 L16 12 L5 19 Z M19 5 V19"
}

// One shared 25 KiB image. A diagonal blend keeps the metal reflections and soft
// halo from both live colors without a frame loop, microphone or audio-level data.
private val idleOrb by lazy {
    val side = 80
    val surface = LiquidMetal(side)
    surface.render(.68f, .52f, 0f)
    val pixels = surface.pixels.copyOf()
    surface.render(.68f, .52f, 1f)
    for (i in pixels.indices) {
        val diagonal = (i % side + i / side).toFloat() / side
        val violet = ((diagonal - .65f) / .7f).coerceIn(0f, 1f)
        pixels[i] = ColorUtils.blendARGB(pixels[i], surface.pixels[i], violet)
    }
    Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
private fun Controls(s: Screen, cockpit: Cockpit) {
    val online by cockpit.assistant.state.collectAsState()
    val voiceActive = cockpit.appReview != null || (s.listening && !cockpit.waitingForWake(s)) || online.active
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = dockLayout(maxWidth.value.toInt(), maxHeight.value.toInt(), LocalDensity.current.fontScale)
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(size.gap.dp)) {
            s.layout.displayedDock(size.rows).chunked(size.columns).forEach { actions ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(size.gap.dp)) {
                    actions.forEach { dock ->
                        key(dock) { DockButton(dock, s, cockpit, size, voiceActive) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.DockButton(
    dock: Dock, s: Screen, cockpit: Cockpit, layout: DockLayout, voiceActive: Boolean
) {
    val stopping = dock == Dock.Voice && voiceActive
    val showOrb = dock == Dock.Voice && !stopping
    val title = when {
        stopping -> "Stop"
        dock == Dock.Mute && s.muted -> "Unmute"
        dock == Dock.Play && s.playing -> "Pause"
        else -> dock.label
    }
    val name = when (dock) {
        Dock.Voice -> if (stopping) "Cancel voice" else "Voice command"
        Dock.Softer -> "Lower media volume"
        Dock.Louder -> "Raise media volume"
        Dock.Mute, Dock.Play -> "$title media"
        Dock.Next -> "Next track"
        else -> title
    }
    val status = when {
        s.audioBusy && dock !in listOf(Dock.Home, Dock.Maps) -> "Call audio has priority"
        dock == Dock.Mute -> if (s.muted) "Media muted" else "Media unmuted"
        dock == Dock.Softer || dock == Dock.Louder -> volumeLabel(s)
        stopping -> "Voice active"
        else -> null
    }
    val active = stopping || dock == Dock.Mute && s.muted
    val colors = MaterialTheme.colorScheme
    val ink = if (active) colors.onPrimary else colors.onSurface
    val corner = s.layout.theme.corner * .68f
    val shape = RoundedCornerShape(corner)
    val selected = dock == Dock.Home && s.page == Page.Drive
    val key = if (active) Modifier.clip(shape).background(colors.primary)
        else Modifier.panelGlass(corner, selected)
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.weight(1f).height(layout.keyHeight.dp)
            .then(key)
            .then(if (focused) Modifier.border(3.dp, ink, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = name
                if (status != null) stateDescription = status
            }
            .clickable(role = Role.Button) {
                if (showOrb) cockpit.tapVoiceOrb() else cockpit.press(dock)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (showOrb) {
            Image(idleOrb, contentDescription = null, modifier = Modifier.size(40.dp).testTag("idle-voice-orb"))
        } else {
            LineIcon(dock.symbol(s), if (layout.keyWidth >= 72) 28.dp else 24.dp,
                if (active) ink else if (selected) colors.primary else lerp(colors.onSurface, colors.secondary, .38f))
        }
        if (layout.labels) Text(title, Modifier.clearAndSetSemantics { }, color = ink, fontSize = 13.sp,
            lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
