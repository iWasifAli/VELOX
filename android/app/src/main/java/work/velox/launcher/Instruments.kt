package work.velox.launcher

import android.graphics.Paint as TextPaint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
    val second = when (this) {
        Theme.Modern -> if (dark) Color(0xFF88B7FF) else Color(0xFF2147A5)
        Theme.Futuristic -> if (dark) Color(0xFF7CDAFF) else Color(0xFF00566E)
        else -> accent
    }
    val surface = if (dark) lerp(base, ink, .055f) else Color.White
    val container = lerp(surface, accent, .16f)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = if (dark) Color.Black else Color.White,
        secondary = second, onSecondary = if (dark) Color.Black else Color.White,
        primaryContainer = container, onPrimaryContainer = ink,
        secondaryContainer = container, onSecondaryContainer = ink,
        background = base, onBackground = ink, surface = surface, onSurface = ink,
        surfaceTint = accent, surfaceVariant = lerp(surface, second, .09f),
        surfaceContainerLowest = if (dark) base else surface,
        surfaceContainerLow = lerp(surface, second, .025f),
        surfaceContainer = lerp(surface, second, .045f),
        surfaceContainerHigh = lerp(surface, second, .075f),
        surfaceContainerHighest = lerp(surface, second, .10f),
        onSurfaceVariant = lerp(surface, ink, .78f),
        outline = lerp(surface, ink, .60f), outlineVariant = lerp(surface, ink, .38f)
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

internal enum class DialScale(val miles: Boolean, val step: Int, val units: String) {
    Metric(false, 20, "km/h"), Imperial(true, 10, "mph");

    // Twelve intervals on the bezel. Never pin a faster reading to a misleading end stop.
    fun position(motion: Motion): Float? =
        motion.speed(miles)?.div(12 * step)?.takeIf { it in 0f..1f }
}

private fun direction(fraction: Float): Offset {
    val angle = Math.toRadians(135.0 + 270.0 * fraction)
    return Offset(cos(angle).toFloat(), sin(angle).toFloat())
}

private fun lettering(face: Typeface, px: Float, ink: Color) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
    typeface = face
    textAlign = TextPaint.Align.CENTER
    textSize = px
    color = ink.toArgb()
    fontFeatureSettings = "tnum"
}

private fun Theme.numerals() = when (this) {
    Theme.Elegant -> Typeface.SERIF
    Theme.Clean -> Typeface.create("sans-serif-light", Typeface.NORMAL)
    Theme.Futuristic -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    Theme.Sport -> Typeface.create("sans-serif-black", Typeface.ITALIC)
    Theme.Simple -> Typeface.create("sans-serif-black", Typeface.NORMAL)
    Theme.Modern -> Typeface.DEFAULT_BOLD
}

// Static geometry, lettering and glass highlights are cached at the actual panel size.
// Only the scale runs the startup sweep. The digits and accessibility always use live motion.
@Composable
internal fun Speedometer(
    layout: Layout, motion: Motion, modifier: Modifier = Modifier, opening: OpeningLight? = null
) {
    val c = MaterialTheme.colorScheme
    val theme = layout.theme
    val scale = if (layout.miles) DialScale.Imperial else DialScale.Metric
    val speed = motion.displaySpeed(scale.miles)
    val position = scale.position(motion)
    val duration = when (theme) {
        Theme.Clean -> 90
        Theme.Modern -> 120
        Theme.Futuristic -> 150
        Theme.Elegant -> 220
        Theme.Simple -> 0
        Theme.Sport -> 80
    }
    val animated = if (layout.reducedMotion || position == null || duration == 0) null else key(theme, scale) {
        animateFloatAsState(position, tween(duration), label = "Speed scale")
    }
    Spacer(modifier.clearAndSetSemantics {
        contentDescription = if (motion.speedMps == null) "Speed unavailable" else "$speed ${scale.units}"
    }.drawWithCache {
        val d = size.minDimension
        if (d <= 0f) return@drawWithCache onDrawBehind { }
        val origin = size.center
        val r = d * .456f
        val compact = d < 106.dp.toPx()
        val radial = !compact && theme != Theme.Simple && theme != Theme.Clean
        val labeled = radial && d >= 215.dp.toPx() && 10.sp.toPx() <= .106f * r
        val light = c.primary
        val ink = c.onSurface
        val soft = c.onSurfaceVariant
        val blue = c.secondary
        val bezel = Brush.linearGradient(
            listOf(blue, light, lerp(light, ink, .55f), light, blue),
            origin - Offset(r, 0f), origin + Offset(r, 0f)
        )
        val glint = if (!radial || opening == null) null else Brush.sweepGradient(
            0f to Color.Transparent, .065f to light, .083f to ink, .10f to light,
            .18f to Color.Transparent, 1f to Color.Transparent, center = origin
        )
        val glass = Brush.radialGradient(
            0f to c.background, .52f to lerp(c.background, blue, .075f),
            .72f to c.surface, .86f to c.background, .95f to lerp(c.background, blue, .24f),
            1f to c.background, center = origin, radius = r
        )
        val rim = Stroke(r * if (theme == Theme.Elegant) .032f else .015f)
        val outerGlow = Stroke(r * .09f)
        val innerGlow = Stroke(r * .044f)
        val fine = Stroke(maxOf(1f, r * .004f))
        val track = Stroke(r * if (theme == Theme.Sport) .072f else .032f, cap = StrokeCap.Round)
        val radius = r * .958f
        val top = origin - Offset(radius, radius)
        val arc = Size(radius * 2, radius * 2)

        val major = Path()
        val minor = Path()
        val legends = Array(if (labeled) 13 else 0) { (it * scale.step).toString() }
        val points = Array(legends.size) { origin + direction(it / 12f) * (r * .72f) }
        val segments = if (theme == Theme.Futuristic) 5 else if (labeled) 10 else 2
        if (radial) for (i in 0..12 * segments) {
            val u = direction(i / (12f * segments)) * r
            val isMajor = i % segments == 0
            val path = if (isMajor) major else minor
            val a = origin + u * if (isMajor) .827f else .876f
            val b = origin + u * .918f
            path.moveTo(a.x, a.y)
            path.lineTo(b.x, b.y)
        }
        val block = theme == Theme.Futuristic
        val majors = Stroke(r * if (block) .045f else .013f)
        val minors = Stroke(maxOf(1f, r * if (block) .029f else .006f))
        val legend = lettering(Typeface.DEFAULT_BOLD, maxOf(10.sp.toPx(), .098f * r), soft)
        val legendBaseline = -(legend.ascent() + legend.descent()) / 2
        val startup = if (opening != null && labeled) lettering(Typeface.DEFAULT_BOLD, .10f * r, light) else null

        // Reserve the same width for all three-digit readings, including enlarged system text.
        val textWidth = when {
            labeled -> r * 1.02f
            radial -> r * 1.36f
            else -> d * .84f
        }
        val type = lettering(theme.numerals(), d * if (radial) .33f else .44f, ink).apply {
            val width = measureText("888")
            if (width > textWidth) textSize *= textWidth / width
            letterSpacing = -.035f
        }
        val unitSize = maxOf(14.sp.toPx(), d * .059f).coerceAtMost(d * if (radial) .102f else .19f)
        val unit = lettering(Typeface.DEFAULT_BOLD, unitSize, if (theme == Theme.Simple) ink else light)
        val numberY = origin.y - (type.ascent() + type.descent() + unitSize) * .5f
        val unitY = origin.y + type.textSize * .43f + unitSize * .56f

        onDrawBehind {
            val t = opening?.fraction?.value ?: 0f
            val sweep = if (opening == null) 0f else t.meterSweep
            if (sweep > 0f) opening?.sweepDrawn()
            val live = animated?.value ?: position
            val fraction = if (sweep > 0f) sweep + (live ?: 0f) * (1f - sweep) else live
            val shine = if (sweep > 0f) t.phase(0f, .1f) * (1f - t.phase(.88f, .98f)) else 0f
            if (radial) {
                drawCircle(glass, r)
                drawCircle(blue.copy(.08f), r, style = outerGlow)
                drawCircle(blue.copy(.2f), r, style = innerGlow)
                drawCircle(bezel, r, style = rim)
                if (glint != null && shine > 0f) {
                    // The bright center of the sweep gradient is 30 degrees from its origin.
                    rotate(105f + 270f * sweep, origin) {
                        drawCircle(glint, r, style = innerGlow, alpha = .4f * shine)
                        drawCircle(glint, r, style = rim, alpha = shine)
                    }
                }
                drawCircle(soft.copy(.38f), radius, style = fine)
                drawCircle(light.copy(.23f), r * if (labeled) .59f else .76f, style = fine)
                drawArc(blue.copy(.23f), 135f, 270f, false, top, arc, style = track)
                drawPath(minor, blue.copy(.70f), style = minors)
                drawPath(major, ink, style = majors)
                if (labeled) for (i in points.indices) {
                    val p = points[i]
                    drawContext.canvas.nativeCanvas.drawText(legends[i], p.x, p.y + legendBaseline, legend)
                }
                if (fraction != null) {
                    val end = direction(fraction)
                    if (theme != Theme.Elegant || sweep > 0f) {
                        drawArc(bezel, 135f, 270f * fraction, false, top, arc, style = track)
                    }
                    if (theme == Theme.Elegant) {
                        drawLine(light, origin + end * r * .84f, origin + end * radius, r * .045f)
                    }
                    if (shine > 0f) {
                        val tip = origin + end * radius
                        drawLine(light, origin + end * r * .81f, tip, r * .055f, alpha = shine)
                        drawLine(ink, origin + end * r * .81f, tip, r * .017f, alpha = shine)
                        drawCircle(light, r * .069f, tip, alpha = .32f * shine)
                        if (startup != null) {
                            startup.alpha = (255 * shine).toInt()
                            drawContext.canvas.nativeCanvas.drawText("STARTUP", origin.x, origin.y + r * .82f, startup)
                        }
                    }
                    drawCircle(light, r * .035f, origin + end * radius)
                    drawCircle(ink, r * .018f, origin + end * radius)
                }
            } else if (theme == Theme.Simple) {
                val topLeft = origin - Offset(r, r)
                val box = Size(2 * r, 2 * r)
                drawRect(c.background, topLeft, box)
                drawRect(ink, topLeft, box, style = Stroke(.02f * r))
            }
            if (!radial && (sweep > 0f || !compact && theme == Theme.Clean)) {
                val start = origin + Offset(-r * .8f, r * .85f)
                val span = Offset(r * 1.6f, 0f)
                val opacity = if (!compact && theme == Theme.Clean) 1f else shine
                drawLine(soft.copy(.35f * opacity), start, start + span, 1.dp.toPx())
                if (fraction != null) {
                    val tip = start + span * fraction
                    drawLine(light, start, tip, 2.dp.toPx(), alpha = opacity)
                    if (shine > 0f) {
                        drawCircle(light, r * .07f, tip, alpha = .32f * shine)
                        drawCircle(ink, r * .035f, tip, alpha = shine)
                    }
                }
            }
            drawContext.canvas.nativeCanvas.drawText(speed, origin.x, numberY, type)
            drawContext.canvas.nativeCanvas.drawText(scale.units, origin.x, unitY, unit)
        }
    })
}
