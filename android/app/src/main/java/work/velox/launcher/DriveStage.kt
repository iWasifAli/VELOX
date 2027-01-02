package work.velox.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import work.velox.launcher.garage.HomeVehicle
import work.velox.launcher.garage.rollingSpeed
import work.velox.launcher.media.PlayingTrack
import work.velox.launcher.voice.OrbFrame

// Reserve the real vehicle for its unlocked driver. The first-run example is never saved.
internal val Screen.displayCar get() = if (unlocked) garage.main else null

// Keep the reference visible during the initial Guest handoff. Starting a
// disposable 3D engine here competes with the selected driver's first frame.
internal fun Screen.renderHomeCar(driverBusy: Boolean) =
    liveHome && unlocked && layoutLoaded && !driverBusy && !layout.reducedMotion && !listening && !audioBusy

@Composable
internal fun Screen.stageCar() = if (!unlocked) null else displayCar ?: remember(catalog) { catalog?.civic() }

// Keep the grid anchored to the horizon. Its two fine highlight lines grow only
// when the reported speed changes. Nothing on the canvas keeps a frame loop alive.
@Composable
internal fun Modifier.studioGrid(layout: Layout, speedMps: Float? = null): Modifier {
    val colors = MaterialTheme.colorScheme
    val quiet = layout.theme == Theme.Simple || layout.theme == Theme.Clean
    val light = colors.primary
    val edge = colors.secondary
    val speed = (speedMps ?: 0f).coerceIn(0f, 40f) / 40f
    val beam = if (quiet || layout.reducedMotion || speedMps == null) null else
        animateFloatAsState(speed, tween(360), label = "Road light")
    val shape = RoundedCornerShape(layout.theme.corner)
    return clip(shape).background(colors.background).drawWithCache {
        val w = size.width
        val h = size.height
        if (w < 1f || h < 1f) return@drawWithCache onDrawBehind { }
        val x = w * if (layout.rightDriver) .29f else .71f
        val y = h * .52f
        val distance = 32.dp.toPx()
        val field = Brush.radialGradient(listOf(edge.copy(.21f), edge.copy(.07f), Color.Transparent),
            center = Offset(x, y), radius = minOf(w * .62f, h * 1.46f))
        val sky = Path()
        val ground = Path()
        for (i in -((w / distance).toInt() + 1)..((w / distance).toInt() + 1)) {
            val gx = x + i * distance
            sky.moveTo(gx, 0f)
            sky.lineTo(gx, y)
            ground.moveTo(gx, y)
            ground.lineTo(x + i * distance * 4f, h)
        }
        var row = y - distance
        while (row > 0f) {
            sky.moveTo(0f, row)
            sky.lineTo(w, row)
            row -= distance
        }
        for (i in 0..9) {
            val gy = y + (h - y) * (i / 9f) * (i / 9f)
            ground.moveTo(0f, gy)
            ground.lineTo(w, gy)
        }
        val fade = Brush.verticalGradient(0f to Color.Transparent, .52f to edge.copy(.17f),
            .86f to edge.copy(.11f), 1f to Color.Transparent)
        val line = Stroke(maxOf(1f, .66.dp.toPx()))
        val horizon = Brush.horizontalGradient(listOf(Color.Transparent, light.copy(.38f), Color.Transparent),
            x - w * .46f, x + w * .46f)
        onDrawBehind {
            if (!quiet) {
                drawRect(field)
                drawPath(sky, edge.copy(.054f), style = line)
                drawPath(ground, fade, style = line)
                drawLine(horizon, Offset(0f, y), Offset(w, y), 1.dp.toPx())
                val amount = beam?.value ?: 0f
                if (amount > 0f) for (side in listOf(-1, 1)) {
                    val start = Offset(x + side * w * .065f, y + h * .024f)
                    val ray = Offset(side * w * .18f, h * .40f)
                    drawLine(light.copy(.42f), start, start + ray * amount, 1.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }.border(1.dp, Brush.verticalGradient(listOf(edge.copy(.33f), edge.copy(.10f), edge.copy(.19f))), shape)
}

@Composable
internal fun Instruments(s: Screen, cockpit: Cockpit, orb: OrbFrame?, opening: OpeningLight? = null) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 480.dp && maxWidth > maxHeight
        val largeType = LocalDensity.current.fontScale > 1.35f
        val strip = maxHeight >= (if (wide) 216.dp else 338.dp) && maxWidth >= 310.dp
        val showSecondLine = maxHeight >= 320.dp && maxWidth >= 660.dp && !largeType
        val right = s.layout.rightDriver
        val wideStrip = maxWidth >= 620.dp && !largeType
        val car = s.stageCar()
        val roll = rollingSpeed(s.motion.speedMps).takeIf { s.liveHome && orb == null }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().studioGrid(s.layout, roll)) {
                val dialWidth = if (!wide) 1f else if (maxWidth < 620.dp) .48f else .43f
                val showGps = maxHeight >= 140.dp || !wide
                val vehicleFits = maxHeight >= 112.dp
                Column(Modifier.fillMaxHeight().fillMaxWidth(dialWidth)
                    .align(if (right) Alignment.CenterEnd else Alignment.CenterStart),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Speedometer(s.layout, s.motion, Modifier.weight(1f).fillMaxWidth(), opening)
                    if (showGps) Gps(s, cockpit)
                }
                if (wide) {
                    Column(Modifier.fillMaxHeight().fillMaxWidth(1f - dialWidth)
                        .align(if (right) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            orb != null -> orb.Draw(Modifier.weight(1f).fillMaxWidth())
                            car != null && s.catalog != null && vehicleFits ->
                                HomeVehicle(car, s.catalog, Modifier.weight(1f),
                                    live = s.renderHomeCar(cockpit.drivers.busy),
                                    speedMps = roll, example = s.displayCar == null, opening = opening,
                                    onFailure = cockpit::recordPerformanceFailure)
                            s.unlocked -> {
                                Text(s.layout.theme.name, color = c.secondary, fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                                if (showGps) HeaderAction("Appearance", Symbol.Theme) { cockpit.open(Page.Appearance) }
                            }
                        }
                        if (!showGps) Box(Modifier.background(c.background, RoundedCornerShape(18.dp))) { Gps(s, cockpit) }
                        if (!strip) Text(volumeLabel(s), color = c.onSurface,
                            modifier = Modifier.background(c.background.copy(.85f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp),
                            fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
            if (strip) QuickStrip(s, cockpit, showSecondLine, wideStrip)
        }
    }
}

@Composable
private fun Gps(s: Screen, cockpit: Cockpit) {
    val gps = when {
        !s.preciseLocation -> "Enable GPS"
        s.motion.speedMps == null -> "No GPS fix"
        s.motion.stationary -> "GPS · Stationary"
        else -> "GPS speed"
    }
    val action = if (s.preciseLocation) Modifier else Modifier.clickable(role = Role.Button) { cockpit.open(Page.Location) }
    Row(Modifier.clip(RoundedCornerShape(20.dp)).then(action).heightIn(min = 48.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        LineIcon(Symbol.Gps.path, 16.dp)
        Text(gps, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun QuickStrip(s: Screen, cockpit: Cockpit, detailed: Boolean, wide: Boolean) {
    val c = MaterialTheme.colorScheme
    val personal = s.unlocked && cockpit.owner != null
    Row(Modifier.fillMaxWidth().height(if (detailed) 76.dp else 52.dp),
        verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun RowScope.shortcut(symbol: Symbol, title: String, destination: Page, details: @Composable () -> Unit) {
            Row(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button) { cockpit.open(destination) }
                .padding(horizontal = if (wide) 18.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (wide) 13.dp else 5.dp)) {
                Box(if (wide) Modifier.size(if (detailed) 46.dp else 38.dp).panelGlass(12.dp)
                    else Modifier, contentAlignment = Alignment.Center) {
                    LineIcon(symbol.path, if (wide) 23.dp else 18.dp, c.secondary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, fontSize = if (wide) 16.sp else 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (detailed) CompositionLocalProvider(LocalContentColor provides c.onSurfaceVariant) { details() }
                }
            }
        }
        shortcut(Symbol.Garage, "My garage", Page.Garage) {
            Text(s.displayCar?.title ?: "Choose your car", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        VerticalDivider(Modifier.fillMaxHeight(.52f), color = c.secondary.copy(.25f))
        val media by cockpit.music.screen.collectAsState()
        if (detailed && personal && !s.audioBusy && media.local && media.song?.available == true) {
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClickLabel = "Open music library") { cockpit.open(Page.Library) }
                .padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                PlayingTrack(cockpit.music, s.audioBusy, s.playing, true)
            }
        } else {
            shortcut(Symbol.Music, if (personal) "Music library" else "Media apps", if (personal) Page.Library else Page.Apps) {
                if (s.unlocked) PlayingTrack(cockpit.music, s.audioBusy, s.playing, false)
                else Text("Locked")
            }
        }
        if (wide) {
            VerticalDivider(Modifier.fillMaxHeight(.52f), color = c.secondary.copy(.25f))
            shortcut(Symbol.Sound, volumeLabel(s), if (personal) Page.Sound else Page.Settings) {
                LinearProgressIndicator(
                    progress = { (s.volume.toFloat() / s.maximum.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    color = if (s.muted) c.onSurfaceVariant else c.primary, trackColor = c.secondary.copy(.18f),
                    modifier = Modifier.padding(vertical = 7.dp).fillMaxWidth(),
                    drawStopIndicator = {}
                )
            }
        }
    }
}
