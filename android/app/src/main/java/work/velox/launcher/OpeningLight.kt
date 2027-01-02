package work.velox.launcher

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import work.velox.launcher.garage.RenderTier
import work.velox.launcher.garage.brandBadgeImage
import work.velox.launcher.garage.homeResourcesAvailable

internal const val OPENING_MS = 1_680L
private const val LATEST_OPENING_MS = 1_500L

// Allow up to one compact frame for optional artwork and reserve one for
// presenting Home. The IO job belongs to the opening, outside the timeout,
// so a blocking decode cannot hold up the sweep or replace a mark mid-fade.
internal suspend fun <T> Deferred<T>.openingArtwork(ageMs: Long): T? {
    val frame = RenderTier.Compact.intervalMs
    val budget = minOf(frame, LATEST_OPENING_MS - ageMs - frame)
    return try {
        if (isCompleted) await() else withTimeoutOrNull(budget) { await() }
    } finally {
        cancel()
    }
}

// Only draw and layer callbacks and the render worker sample the fraction. The dashboard,
// controls and AndroidView keep their normal update cadence.
internal class OpeningLight(
    val fraction: State<Float>, val emblem: ImageBitmap? = null, private var firstSweep: (() -> Unit)? = null
) {
    fun sweepDrawn() {
        firstSweep?.invoke()
        firstSweep = null
    }
}

internal fun openingFraction(elapsedMs: Long) = (elapsedMs.toFloat() / OPENING_MS).coerceIn(0f, 1f)

internal fun Float.phase(from: Float, to: Float): Float {
    val t = ((this - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Start and end on a fully visible car, even when the poster loads before the emblem.
// Clear the central mark just before the first headlight crest. Keep the
// grille, spinning spokes and smoke at full contrast through both pulses.
private val Float.markExit get() = phase(.30f, .54f)
internal val Float.markLight get() = phase(0f, .17f) * (1f - markExit)
internal val Float.vehicleLight get() = 1f - .84f * markLight

// Hold full scale for 134 ms so even a low-frame-rate panel can show the end stop.
internal val Float.meterSweep get() = phase(0f, .44f) * (1f - phase(.52f, .98f))

internal fun Screen.interruptsOpening(guidance: Boolean, assistant: Boolean) =
    page != Page.Drive || guidance || assistant || audioBusy || listening ||
        !layout.startupAnimation || layout.reducedMotion ||
        catalogFailed || (motion.speedMps ?: 0f) > MotionWindow.STILL_MPS

@Composable
internal fun openingLight(
    openedAt: Long, screen: Screen, cockpit: Cockpit, assistant: Boolean, probe: OpeningTouch?, finish: () -> Unit
): OpeningLight? {
    if (openedAt < 0L) return null
    if (screen.interruptsOpening(cockpit.navigation.active != null, assistant) ||
        cockpit.appReview != null || !cockpit.unlocked()) {
        SideEffect { finish() }
        return null
    }
    // Initial Home may be a provisional Guest. Never draw or fetch a personal mark for it.
    if (cockpit.drivers.busy || !screen.liveHome || !screen.unlocked ||
        !screen.layoutLoaded || screen.catalog == null) return null
    val car = screen.displayCar?.takeIf { cockpit.owner != null }
    var light by remember(car?.id, car?.series?.make, car?.emblem) { mutableStateOf<OpeningLight?>(null) }
    LaunchedEffect(car?.id, car?.series?.make, car?.emblem) {
        try {
            val app = cockpit.getApplication<android.app.Application>()
            if (SystemClock.elapsedRealtime() - openedAt !in 0L..LATEST_OPENING_MS) return@LaunchedEffect
            if (!withContext(Dispatchers.IO) { app.homeResourcesAvailable() }) return@LaunchedEffect
            val emblem = car?.let {
                async(Dispatchers.IO) {
                    try { app.brandBadgeImage(it.series.make, it.emblem)?.asImageBitmap() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: RuntimeException) { null }
                    catch (_: OutOfMemoryError) { null }
                }.openingArtwork(SystemClock.elapsedRealtime() - openedAt)
            }
            // Let Home present a usable frame. A slow disk or late unlock skips the scene.
            val start = withFrameMillis { it }
            if (SystemClock.elapsedRealtime() - openedAt !in 0L..LATEST_OPENING_MS) return@LaunchedEffect
            val progress = mutableFloatStateOf(0f)
            light = OpeningLight(progress, emblem, probe?.let {
                { it.drawn(start, SystemClock.uptimeMillis()) }
            })
            // A busy system service must never stall the clock or leave the vehicle dim.
            val monitor = launch {
                while (progress.floatValue < 1f) {
                    delay(400)
                    if (!withContext(Dispatchers.IO) { app.homeResourcesAvailable() }) {
                        progress.floatValue = 1f
                        break
                    }
                }
            }
            try {
                while (progress.floatValue < 1f) {
                    val now = withFrameMillis { it }
                    if (progress.floatValue < 1f) progress.floatValue = openingFraction(now - start)
                }
            } finally {
                monitor.cancel()
            }
        } finally {
            // Leaving this composition consumes the opportunity, even during image decoding.
            finish()
        }
    }
    return light
}

// One reflected strip of light spreads across the floor behind the car, then falls away.
@Composable
internal fun OpeningLight.StudioLight() {
    val accent = MaterialTheme.colorScheme.primary
    val edge = MaterialTheme.colorScheme.secondary
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val center = Offset(size.width * .5f, size.height * .77f)
        val radius = size.width * .49f
        if (radius <= 0f) return@drawWithCache onDrawBehind {}
        val pool = Brush.radialGradient(listOf(accent.copy(.52f), edge.copy(.18f), Color.Transparent), center, radius)
        val horizon = Brush.horizontalGradient(listOf(Color.Transparent, accent, Color.White, accent, Color.Transparent))
        onDrawBehind {
            val t = fraction.value
            val strength = t.phase(0f, .22f) * (1f - t.phase(.58f, 1f))
            val spread = .24f + .76f * t.phase(.06f, .68f)
            scale(spread, size.height * .21f / radius, center) {
                drawCircle(pool, radius, center, alpha = strength)
            }
            scale(spread, 1f, center) {
                drawLine(horizon, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx(), alpha = strength)
            }
        }
    })
}

// Isolate only the logo for SrcAtop. The slanted reflection respects every transparent
// cutout of an approved make emblem. The VELOX fallback shares its paths with the header.
@Composable
internal fun BoxScope.OpeningMark(light: OpeningLight) {
    val accent = MaterialTheme.colorScheme.primary
    Spacer(Modifier.align(Alignment.Center).fillMaxHeight(.61f).aspectRatio(1.5f)
        .graphicsLayer {
            val t = light.fraction.value
            val exit = t.markExit
            alpha = t.markLight
            scaleX = 1.05f - .05f * t.phase(0f, .36f) - .13f * exit
            scaleY = scaleX
            compositingStrategy = CompositingStrategy.Offscreen
        }.drawWithCache {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawWithCache onDrawBehind {}
            val mark = PathParser().parsePathString(VELOX_MARK).toPath()
            val inset = PathParser().parsePathString(VELOX_INSET).toPath()
            val steel = Brush.verticalGradient(
                0f to Color(0xFF73CAFF), .24f to Color(0xFFDCEFFF), .48f to Color(0xFF669BE5),
                .51f to Color(0xFF274EA9), .8f to Color(0xFF3264FF), 1f to Color(0xFF94DFFF),
                startY = 4f, endY = 37f
            )
            val reflection = Brush.linearGradient(
                0f to Color.Transparent, .29f to accent.copy(.25f), .42f to Color.White.copy(.72f),
                .48f to Color.White, .56f to Color.White.copy(.55f), .63f to Color.Transparent,
                .79f to Color.White.copy(.26f), 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(w * .44f, h * .17f)
            )
            val pixels = IntSize(w.toInt(), h.toInt())
            onDrawBehind {
                val emblem = light.emblem
                if (emblem != null) drawImage(emblem, dstSize = pixels, filterQuality = FilterQuality.Medium)
                else {
                    val fit = minOf(w / 54f, h / 40f)
                    translate((w - 54f * fit) / 2, (h - 40f * fit) / 2) {
                        scale(fit, fit, Offset.Zero) {
                            drawPath(mark, steel)
                            drawPath(inset, Color(0xFFADD9FF))
                        }
                    }
                }
                translate(w * (-.55f + 1.62f * light.fraction.value.phase(.02f, .42f))) {
                    drawRect(reflection, size = Size(w * .55f, h), blendMode = BlendMode.SrcAtop)
                }
            }
        })
}
