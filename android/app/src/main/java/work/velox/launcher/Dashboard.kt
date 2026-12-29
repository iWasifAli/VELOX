package work.velox.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import work.velox.launcher.garage.GaragePage
import work.velox.launcher.updates.UpdatePage
import work.velox.launcher.audio.SoundPage
import work.velox.launcher.scenes.ScenePage
import work.velox.launcher.scenes.DriveActions
import work.velox.launcher.media.MusicPage
import work.velox.launcher.media.PlayingTrack
import work.velox.launcher.garage.HomeVehicle

private fun colors(theme: Theme, dark: Boolean): ColorScheme {
    val accent = when (theme) {
        Theme.Clean -> if (dark) 0xFF9AB9FF else 0xFF274A97
        Theme.Modern -> if (dark) 0xFF76DEFF else 0xFF005B88
        Theme.Futuristic -> if (dark) 0xFF5EF5DC else 0xFF006154
        Theme.Elegant -> if (dark) 0xFFFFD39A else 0xFF784620
        Theme.Simple -> if (dark) 0xFFFFFFFF else 0xFF000000
        Theme.Sport -> if (dark) 0xFFFF8065 else 0xFFAA2610
    }
    val warm = theme == Theme.Elegant
    return if (dark) darkColorScheme(
        primary = Color(accent), onPrimary = Color(0xFF07121D),
        background = Color(if (warm) 0xFF191817 else 0xFF070D16),
        surface = Color(if (warm) 0xFF2B2620 else 0xFF131F2F),
        onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Color(0xFFC1CDDD)
    ) else lightColorScheme(
        primary = Color(accent), onPrimary = Color.White,
        background = Color(if (warm) 0xFFF6F1E7 else 0xFFEBF2F8),
        surface = Color.White, onSurface = Color(0xFF0A1929), onBackground = Color(0xFF0A1929),
        onSurfaceVariant = Color(0xFF414F5D)
    )
}

@Composable
fun Dashboard(s: Screen, cockpit: Cockpit, requestLocation: () -> Unit, requestVoice: () -> Unit, pickMusic: () -> Unit) {
    val dark = when (s.layout.light) {
        LightMode.Day -> false
        LightMode.Night -> true
        LightMode.System -> isSystemInDarkTheme()
    }
    val scheme = colors(s.layout.theme, dark)
    val window = androidx.activity.compose.LocalActivity.current?.window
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
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                val route = cockpit.navigation.active
                Header(s, cockpit)
                if (s.page == Page.Drive) TripProgress(cockpit, s.layout.miles)
                if (s.page == Page.Drive && route == null) BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Leave the dock and speed readout room on shallow displays.
                    if (maxHeight >= (if (maxWidth < 440.dp) 280.dp else 216.dp)) DriveActions(cockpit)
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (s.page) {
                        Page.Drive -> if (route == null) Instruments(s, cockpit)
                            else work.velox.launcher.navigation.GuidanceView(s, cockpit, route)
                        Page.Route -> work.velox.launcher.navigation.RoutePage(cockpit, s.layout.miles)
                        Page.Regions -> work.velox.launcher.navigation.RegionPage(cockpit)
                        Page.Phone -> work.velox.launcher.calls.PhonePage(cockpit)
                        Page.PanelCheck -> work.velox.launcher.compatibility.PanelCheck(s, cockpit)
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
                            "GPS speed and parking",
                            "While stopped, allow precise GPS for speed and parking checks. Location backup is optional and off by default.",
                            "Allow GPS", true, requestLocation, cockpit::drive
                        )
                        Page.Parking -> PermissionCard(
                            "Are you safely parked?",
                            "Confirm only after parking. Access closes if GPS becomes uncertain or the car moves.",
                            "I’m parked", s.motion.stationary && !s.audioBusy, cockpit::confirmParked, cockpit::drive
                        )
                        else -> ParkedTools(s, cockpit, requestVoice)
                    }
                }
                if (s.page.showDock) Controls(s, cockpit)
            }
        }
    }
}

@Composable
private fun TripProgress(cockpit: Cockpit, miles: Boolean) {
    val trip by cockpit.trips.screen.collectAsState()
    val line = trip.line(miles) ?: return
    val label = if (trip.recording) "Recording GPS" else "Trip"
    Text("$label · $line", color = MaterialTheme.colorScheme.primary, maxLines = 1,
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Header(s: Screen, cockpit: Cockpit) {
    val assistant by cockpit.assistant.state.collectAsState()
    val prompt = assistant.confirm
    val confirmationId = assistant.confirmationId
    val message = when {
        s.phone.busy -> s.status ?: s.phone.label
        s.listening -> "Listening… Tap Voice to stop"
        assistant.processing -> "OpenAI · Tap Voice to cancel"
        else -> s.status
    }
    @Composable
    fun RowScope.feedback(compact: Boolean) {
        if (prompt == null) StatusLine(message, compact, Modifier.weight(1f))
        else {
            FilledTonalButton(modifier = Modifier.weight(1f), onClick = { cockpit.assistant.confirm(confirmationId) }) {
                Text("OpenAI · " + work.velox.launcher.voice.labels.getValue(prompt) + "?", maxLines = 2)
            }
            TextButton(onClick = cockpit::cancelVoice) { Text("Cancel") }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val home = s.page == Page.Drive && s.systemHome != null
        val compact = maxWidth < 560.dp
        val sharing by cockpit.passengers.screen.collectAsState()
        val shared = s.page == Page.Drive && sharing.session != null
        val stack = compact && (home || shared) || (prompt != null || s.phone.managed) && maxWidth < 760.dp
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
                        TextButton(onClick = cockpit::systemHome) { Text("System Home") }
                        if (stack) Spacer(Modifier.weight(1f))
                    }
                    if (s.phone.managed) {
                        FilledTonalButton(onClick = cockpit::callControls) { Text("Call controls") }
                    } else {
                        TextButton(onClick = { cockpit.open(Page.Apps) }) { Text("Apps") }
                        TextButton(onClick = { cockpit.open(Page.Settings) }) { Text("Settings") }
                    }
                } else {
                    TextButton(onClick = cockpit::drive) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(message: String?, compact: Boolean, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (!compact || message == null) {
            Text(
                "VELOX", letterSpacing = 3.sp, fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary, fontSize = 16.sp, maxLines = 1
            )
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
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var current by remember { mutableStateOf(LocalTime.now().format(formatter)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            current = LocalTime.now().format(formatter)
        }
    }
    Text(current, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
private fun Instruments(s: Screen, cockpit: Cockpit) {
    val c = MaterialTheme.colorScheme
    val gps = when {
        !s.preciseLocation -> "Enable GPS"
        s.motion.speedMps == null -> "No GPS fix"
        s.motion.stationary -> "GPS · Stationary"
        else -> "GPS speed"
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 520.dp && maxWidth > maxHeight
        val tall = maxHeight >= 230.dp
        val radius = if (s.layout.theme == Theme.Sport) 10.dp else 26.dp
        val stage = if (wide) Modifier.fillMaxHeight().fillMaxWidth(.59f)
            .align(if (s.layout.rightDriver) Alignment.CenterEnd else Alignment.CenterStart)
            else Modifier.fillMaxSize()
        BoxWithConstraints(
            stage.clip(RoundedCornerShape(radius))
                .background(Brush.radialGradient(listOf(c.primary.copy(.12f), c.surface))),
            contentAlignment = Alignment.Center
        ) {
            val size = minOf(maxWidth, maxHeight)
            val large = s.layout.theme == Theme.Simple
            val type = if (s.layout.theme == Theme.Elegant) FontFamily.Serif else FontFamily.SansSerif
            val digits = s.motion.displaySpeed(s.layout.miles)
            val unit = if (s.layout.miles) "mph" else "km/h"
            Gauge(s.motion, s.layout.theme)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    digits, fontSize = (size.value * if (large) .37f else .29f).coerceIn(38f, 160f).sp,
                    fontFamily = type, fontWeight = if (s.layout.theme == Theme.Clean)
                        FontWeight.Light else FontWeight.Bold, maxLines = 1
                )
                Text(unit, fontSize = 16.sp, color = c.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
            val action = if (!s.preciseLocation) Modifier.clickable(role = Role.Button) {
                cockpit.open(Page.Location)
            } else Modifier
            Text(
                gps, modifier = Modifier.align(if (size >= 220.dp) Alignment.BottomCenter else Alignment.BottomStart)
                    .then(action).heightIn(min = 48.dp).padding(12.dp),
                fontSize = 13.sp, color = c.primary, fontWeight = FontWeight.Medium
            )
            if (!wide) {
                val primary = s.garage.main
                if (primary != null && maxHeight >= 380.dp) {
                    Text(primary.title, Modifier.align(Alignment.TopStart).fillMaxWidth(.55f).padding(12.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                }
                Text(
                    volumeLabel(s), Modifier.align(Alignment.TopEnd).padding(12.dp),
                    fontSize = 13.sp, color = c.onSurfaceVariant
                )
            }
        }
        if (wide) {
            Column(
                Modifier.fillMaxHeight().fillMaxWidth(.39f)
                    .align(if (s.layout.rightDriver) Alignment.CenterStart else Alignment.CenterEnd),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
            ) {
                val car = s.garage.main
                val showCar = tall && car != null && s.catalog != null
                if (showCar) HomeVehicle(car!!, s.catalog!!, Modifier.weight(1f))
                else Text("MEDIA", color = c.primary, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                PlayingTrack(cockpit.music, s.audioBusy, s.playing, tall)
                LinearProgressIndicator(
                    progress = { (s.volume.toFloat() / s.maximum.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    color = c.primary, trackColor = c.primary.copy(.15f), modifier = Modifier.fillMaxWidth()
                )
                Text(volumeLabel(s), color = c.onSurfaceVariant)
                if (tall && !showCar) {
                    Text(
                        if (s.audioBusy) "Use factory controls" else "Panel audio",
                        color = c.onSurfaceVariant, fontSize = 14.sp
                    )
                    FilledTonalButton(onClick = { cockpit.open(Page.Library) }) { Text("Music library") }
                }
            }
        }
    }
}

private fun volumeLabel(s: Screen) = when {
    s.maximum <= 0 -> "Volume unavailable"
    s.muted -> "Media muted"
    else -> "Volume ${s.volume} / ${s.maximum}"
}

@Composable
private fun Gauge(motion: Motion, theme: Theme) {
    val c = MaterialTheme.colorScheme
    if (theme == Theme.Simple) return
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension * .415f
        val width = if (theme == Theme.Sport) r * .09f else r * .03f
        val top = center - Offset(r, r)
        val box = Size(r * 2, r * 2)
        val fraction = motion.speedMps?.let { (it * 3.6f / 200).coerceIn(0f, 1f) }
        if (theme == Theme.Clean) {
            val d = size.width * .32f
            val y = center.y + .54f * r
            drawLine(c.primary.copy(.3f), Offset(center.x - d, y), Offset(center.x + d, y), 2f)
            return@Canvas
        }
        val curve = Stroke(width, cap = StrokeCap.Round)
        if (theme != Theme.Futuristic) {
            drawArc(c.primary.copy(.2f), 135f, 270f, false, top, box, style = curve)
            if (fraction != null) drawArc(c.primary, 135f, fraction * 270f, false, top, box, style = curve)
        }
        if (theme != Theme.Modern) {
            val count = if (theme == Theme.Futuristic) 60 else 40
            for (i in 0..count) {
                val a = Math.toRadians(135.0 + 270.0 * i / count)
                val unit = Offset(cos(a).toFloat(), sin(a).toFloat())
                val long = i % 5 == 0
                val active = fraction != null && i.toFloat() / count < fraction
                drawLine(
                    if (active) c.primary else c.onSurface.copy(if (long) .52f else .21f),
                    center + unit * r * if (long) .79f else .86f,
                    center + unit * r * .93f, if (theme == Theme.Futuristic) r * .03f else 2f
                )
            }
        }
        if (theme == Theme.Elegant && fraction != null) {
            val a = Math.toRadians(135.0 + 270.0 * fraction)
            val unit = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(c.primary, center + unit * r * .61f, center + unit * r * .98f, 4f)
        }
    }
}

private fun Dock.symbol(s: Screen): String = when (this) {
    Dock.Home -> "M3 11 L12 3 L21 11 V21 H15 V14 H9 V21 H3 Z"
    Dock.Maps -> "M12 2 L21 22 L12 17 L3 22 Z"
    Dock.Voice -> "M9 5 A3 3 0 0 1 15 5 V11 A3 3 0 0 1 9 11 Z M5 10 V11 A7 7 0 0 0 19 11 V10 M12 18 V22"
    Dock.Softer -> "M4 12 H20"
    Dock.Louder -> "M4 12 H20 M12 4 V20"
    Dock.Mute -> "M3 9 H7 L12 4 V20 L7 15 H3 Z " + if (s.muted)
        "M16 9 L22 15 M16 15 L22 9" else "M16 8 Q20 12 16 16 M19 5 Q26 12 19 19"
    Dock.Play -> if (s.playing) "M8 5 V19 M16 5 V19" else "M6 4 L20 12 L6 20 Z"
    Dock.Next -> "M5 5 L16 12 L5 19 Z M19 5 V19"
}

@Composable
private fun Controls(s: Screen, cockpit: Cockpit) {
    val online by cockpit.assistant.state.collectAsState()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        val rows = if (maxWidth < 440.dp) 2 else 1
        val labels = maxHeight >= if (rows == 1) 330.dp else 480.dp
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            s.layout.displayedDock(rows).chunked(8 / rows).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    group.forEach { key ->
                        val glyph = key.symbol(s)
                        val path = remember(glyph) { PathParser().parsePathString(glyph).toPath() }
                        val title = when {
                            key == Dock.Mute && s.muted -> "Unmute"
                            key == Dock.Play && s.playing -> "Pause"
                            key == Dock.Voice && (s.listening || online.active) -> "Stop"
                            else -> key.label
                        }
                        val selected = key == Dock.Voice && (s.listening || online.active) || key == Dock.Mute && s.muted
                        val color = MaterialTheme.colorScheme
                        val ink = if (selected) color.onPrimary else color.onSurface
                        Column(
                            Modifier.weight(1f).height(if (labels) 72.dp else 54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) color.primary else color.surface)
                                .semantics { contentDescription = title }
                                .clickable(role = Role.Button) { cockpit.press(key) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Canvas(Modifier.size(24.dp)) {
                                scale(size.width / 24f, pivot = Offset.Zero) {
                                    drawPath(path, ink, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                            }
                            if (labels) Text(title, color = ink, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
