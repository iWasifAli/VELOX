package work.velox.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun Appearance.scheme(): ColorScheme {
    val dark = when (light) {
        LightMode.Day -> false
        LightMode.Night -> true
        LightMode.System -> isSystemInDarkTheme()
    }
    return remember(theme, dark) { theme.colors(dark) }
}

internal fun Theme.colors(dark: Boolean): ColorScheme {
    val accent = Color(when (this) {
        Theme.Modern -> if (dark) 0xFF76DEFF else 0xFF005B88
        Theme.Clean -> if (dark) 0xFF9AB9FF else 0xFF274A97
        Theme.Futuristic -> if (dark) 0xFF5EF5DC else 0xFF006154
        Theme.Elegant -> if (dark) 0xFFFFD39A else 0xFF784620
        Theme.Simple -> if (dark) 0xFFFFFFFF else 0xFF000000
        Theme.Sport -> if (dark) 0xFFFF9079 else 0xFFA22010
    })
    val base = Color(when (this) {
        Theme.Modern -> if (dark) 0xFF070D16 else 0xFFEBF2F8
        Theme.Clean -> if (dark) 0xFF13161D else 0xFFF4F7FA
        Theme.Futuristic -> if (dark) 0xFF041416 else 0xFFE3F5F4
        Theme.Elegant -> if (dark) 0xFF191817 else 0xFFF6F1E7
        Theme.Simple -> if (dark) 0xFF000000 else 0xFFFFFFFF
        Theme.Sport -> if (dark) 0xFF100F12 else 0xFFF0EDEC
    })
    val ink = if (dark) Color.White else Color(0xFF090E16)
    val surface = if (dark) lerp(base, ink, .055f) else Color.White
    val container = lerp(surface, accent, .16f)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = if (dark) Color.Black else Color.White,
        secondary = accent, onSecondary = if (dark) Color.Black else Color.White,
        primaryContainer = container, onPrimaryContainer = ink,
        secondaryContainer = container, onSecondaryContainer = ink,
        background = base, onBackground = ink, surface = surface, onSurface = ink,
        onSurfaceVariant = lerp(surface, ink, .78f), outline = lerp(surface, ink, .60f)
    )
}

internal val Theme.corner get() = when (this) {
    Theme.Modern -> 22.dp
    Theme.Clean -> 14.dp
    Theme.Futuristic -> 8.dp
    Theme.Elegant -> 20.dp
    Theme.Simple -> 4.dp
    Theme.Sport -> 6.dp
}

private fun unitAt(fraction: Float): Offset {
    val angle = Math.toRadians(135.0 + 270.0 * fraction)
    return Offset(cos(angle).toFloat(), sin(angle).toFloat())
}

// Numbers always show the current reading. Only a fresh scale may interpolate.
@Composable
internal fun Speedometer(layout: Layout, motion: Motion, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val theme = layout.theme
    val speed = motion.displaySpeed(layout.miles)
    val units = if (layout.miles) "mph" else "km/h"
    val value = motion.speedMps?.let { (it * 3.6f / 200f).coerceIn(0f, 1f) }
    val duration = when (theme) {
        Theme.Clean -> 90
        Theme.Modern -> 120
        Theme.Futuristic -> 150
        Theme.Elegant -> 220
        Theme.Simple -> 0
        Theme.Sport -> 80
    }
    val animated = if (layout.reducedMotion || value == null || duration == 0) null else key(theme) {
        animateFloatAsState(value, tween(duration), label = "Speed scale")
    }
    val ticks = remember(theme) {
        val count = when (theme) {
            Theme.Futuristic -> 60
            Theme.Elegant, Theme.Sport -> 40
            else -> return@remember emptyList<Offset>()
        }
        List(count + 1) { unitAt(it.toFloat() / count) }
    }
    BoxWithConstraints(
        modifier.clip(RoundedCornerShape(theme.corner)).clearAndSetSemantics {
            contentDescription = if (value == null) "Speed unavailable" else "$speed $units"
        }, contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (size.minDimension <= 0f) return@Canvas
            val fraction = animated?.value ?: value
            val r = size.minDimension * .415f
            val arc = Size(2 * r, 2 * r)
            val top = center - Offset(r, r)
            val muted = c.onSurface.copy(.18f)
            val accent = c.primary
            drawRect(c.surface)
            when (theme) {
                Theme.Simple -> {
                    drawRect(c.onSurface, style = Stroke(4.dp.toPx()))
                    return@Canvas
                }
                Theme.Clean -> {
                    val span = size.width * .34f
                    val start = center + Offset(-span, r * .78f)
                    drawLine(muted, start, start + Offset(span * 2, 0f), 1.dp.toPx())
                    if (fraction != null)
                        drawLine(accent, start, start + Offset(span * 2 * fraction, 0f), 2.dp.toPx())
                    return@Canvas
                }
                Theme.Modern -> {
                    drawRect(Brush.radialGradient(listOf(accent.copy(.13f), Color.Transparent),
                        center - Offset(r * .45f, r * .55f), r * 1.8f))
                    val ring = Stroke(.065f * r, cap = StrokeCap.Round)
                    drawArc(muted, 135f, 270f, false, top, arc, style = ring)
                    if (fraction != null)
                        drawArc(accent, 135f, fraction * 270f, false, top, arc, style = ring)
                    return@Canvas
                }
                Theme.Futuristic -> {
                    drawRect(Brush.verticalGradient(listOf(accent.copy(.14f), Color.Transparent, accent.copy(.07f))))
                    for (edge in listOf(-1f, 1f)) {
                        val a = center + Offset(edge * size.width * .44f, 0f)
                        drawLine(accent, a - Offset(0f, r * .16f), a + Offset(0f, r * .16f), 2.dp.toPx())
                    }
                }
                Theme.Elegant -> {
                    drawCircle(Brush.linearGradient(listOf(accent, muted, accent)), r, style = Stroke(.04f * r))
                    drawCircle(accent.copy(.6f), r * .76f, style = Stroke(1.dp.toPx()))
                    if (fraction != null) {
                        val unit = unitAt(fraction)
                        drawLine(accent, center + unit * r * .65f, center + unit * r * .97f, r * .032f)
                    }
                }
                Theme.Sport -> {
                    val gap = 12.dp.toPx()
                    var x = 0f
                    while (x <= size.width + size.height * .5f) {
                        drawLine(c.onSurface.copy(.04f), Offset(x, 0f),
                            Offset(x - size.height * .5f, size.height), gap * .33f)
                        x += gap
                    }
                    val ring = Stroke(r * .105f)
                    drawArc(muted, 135f, 270f, false, top, arc, style = ring)
                    if (fraction != null)
                        drawArc(accent, 135f, fraction * 270f, false, top, arc, style = ring)
                }
            }
            ticks.forEachIndexed { index, direction ->
                val major = index % 5 == 0
                val lit = theme == Theme.Futuristic && fraction != null && index < fraction * ticks.lastIndex
                val color = if (lit) accent else if (major) c.onSurface.copy(.55f) else muted
                val start = if (major) .79f else .86f
                drawLine(color, center + direction * r * start, center + direction * r * .93f,
                    if (theme == Theme.Futuristic) r * .037f else 1.dp.toPx())
            }
        }
        val size = minOf(maxWidth, maxHeight).value
        val face = when (theme) {
            Theme.Elegant -> FontFamily.Serif
            Theme.Futuristic -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        }
        val weight = when (theme) {
            Theme.Clean -> FontWeight.Light
            Theme.Elegant -> FontWeight.Normal
            Theme.Simple, Theme.Sport -> FontWeight.Black
            else -> FontWeight.Bold
        }
        val number = (size * if (theme == Theme.Simple) .37f else .27f).coerceIn(34f, 160f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(speed, fontSize = number.sp, lineHeight = (number * 1.04f).sp, color = c.onSurface,
                fontFamily = face, fontWeight = weight, maxLines = 1,
                fontStyle = if (theme == Theme.Sport) FontStyle.Italic else FontStyle.Normal)
            Text(units, fontSize = 16.sp, color = c.onSurfaceVariant, fontWeight = FontWeight.Bold)
        }
    }
}
