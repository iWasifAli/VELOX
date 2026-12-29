package work.velox.launcher

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.velox.launcher.garage.HomeVehicle
import work.velox.launcher.media.PlayingTrack
import work.velox.launcher.voice.OrbFrame

// Decode the bundled website scene away from the dashboard's first frame. This is
// decorative artwork only. A selected car gets its catalog model or reference image.
@Composable
internal fun Alpine(right: Boolean, compact: Boolean) {
    val assets = LocalContext.current.assets
    val image by produceState<ImageBitmap?>(null, assets, compact) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("alpine.webp").use {
                    val options = BitmapFactory.Options().apply { inSampleSize = if (compact) 2 else 1 }
                    BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
                }
            } catch (_: IOException) { null }
        }
    }
    val c = MaterialTheme.colorScheme
    val mirror = if (right) Modifier.graphicsLayer { scaleX = -1f } else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().background(c.background).then(mirror)) {
        // Keep the whole car on short panels, even with an extra row of favorites.
        val width = minOf(maxWidth, maxHeight * 2.9f)
        val height = minOf(maxHeight, maxWidth * .49f)
        val inset = height < maxHeight
        Box(Modifier.align(Alignment.CenterEnd).size(width, height)) {
            image?.let {
                Image(it, null, Modifier.fillMaxSize().testTag("alpine"), alignment = Alignment.CenterEnd,
                    contentScale = ContentScale.Crop)
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0f to c.background, .23f to c.background.copy(.94f),
                .54f to c.background.copy(.18f), 1f to c.background.copy(.03f)
            )).background(Brush.verticalGradient(
                0f to c.background.copy(if (inset) 1f else .48f), .29f to Color.Transparent,
                .70f to Color.Transparent, 1f to c.background
            )))
        }
    }
}

internal val Screen.displayCar get() = if (unlocked) garage.main else null

@Composable
internal fun Instruments(s: Screen, cockpit: Cockpit, orb: OrbFrame?) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 480.dp && maxWidth > maxHeight
        val largeType = LocalDensity.current.fontScale > 1.35f
        val strip = maxHeight >= (if (wide) 216.dp else 338.dp) && maxWidth >= 310.dp
        val showSecondLine = maxHeight >= 320.dp && maxWidth >= 660.dp && !largeType
        val right = s.layout.rightDriver
        val wideStrip = maxWidth >= 620.dp && !largeType
        val car = s.displayCar
        val rich = wide && s.layout.theme != Theme.Simple && s.layout.theme != Theme.Clean
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(s.layout.theme.corner))
                .background(Brush.linearGradient(listOf(c.primaryContainer.copy(.55f), c.background, c.surface)))) {
                val dialWidth = if (!wide) 1f else if (maxWidth < 620.dp) .48f else .43f
                if (rich && car == null && orb == null) Alpine(right, maxWidth <= 900.dp)
                val showGps = maxHeight >= 140.dp || !wide
                val vehicleFits = maxHeight >= 148.dp
                Column(Modifier.fillMaxHeight().fillMaxWidth(dialWidth)
                    .align(if (right) Alignment.CenterEnd else Alignment.CenterStart),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Speedometer(s.layout, s.motion, Modifier.weight(1f).fillMaxWidth())
                    if (showGps) Gps(s, cockpit)
                }
                if (wide) {
                    Column(Modifier.fillMaxHeight().fillMaxWidth(1f - dialWidth)
                        .align(if (right) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            orb != null -> orb.Draw(Modifier.weight(1f).fillMaxWidth())
                            car != null && s.catalog != null && vehicleFits ->
                                HomeVehicle(car, s.catalog, Modifier.weight(1f),
                                    live = s.liveHome && !s.layout.reducedMotion && !s.listening && !s.audioBusy)
                            !rich && s.unlocked -> {
                                Text(s.layout.theme.name, color = c.secondary, fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                                if (showGps) HeaderAction("Appearance", Symbol.Theme) { cockpit.open(Page.Appearance) }
                            }
                        }
                        if (!showGps) Box(Modifier.background(c.background, RoundedCornerShape(18.dp))) { Gps(s, cockpit) }
                        if (!strip) Text(volumeLabel(s), color = if (rich && car == null) Color.White else c.onSurface,
                            modifier = Modifier.background(if (rich && car == null) Color.Black.copy(.65f)
                                else Color.Transparent, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp),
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
                    modifier = Modifier.padding(vertical = 7.dp).fillMaxWidth()
                )
            }
        }
    }
}
