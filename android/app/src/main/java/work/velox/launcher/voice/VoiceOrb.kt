package work.velox.launcher.voice

import android.app.ActivityManager
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.Screen
import work.velox.launcher.garage.RenderTier
import work.velox.launcher.garage.homeResourcesAvailable
import work.velox.launcher.garage.renderTier

// The header and instrument panel share one surface. Invalidate only their draw
// passes, never the speedometer, controls or the accessibility tree per frame.
internal class OrbFrame(private val side: Int) {
    private val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    private val image = bitmap.asImageBitmap()
    private var revision by mutableIntStateOf(0)
    private var views by mutableIntStateOf(0)
    val visible get() = views > 0

    fun publish(pixels: IntArray) {
        bitmap.setPixels(pixels, 0, side, 0, 0, side, side)
        revision++
    }

    @Composable
    fun Draw(modifier: Modifier) {
        DisposableEffect(this) {
            views++
            onDispose { views-- }
        }
        Canvas(modifier.testTag("voice-orb")) {
            val edge = size.minDimension.toInt()
            if (revision > 0 && edge > 0) translate((size.width - edge) / 2, (size.height - edge) / 2) {
                drawImage(image, dstSize = IntSize(edge, edge))
            }
        }
    }
}

@Composable
internal fun rememberVoiceOrb(s: Screen, cockpit: Cockpit): OrbFrame? {
    val assistant by cockpit.assistant.state.collectAsState()
    val fuel = cockpit.navigation.fuel
    val reviewing = fuel != null && !fuel.heard && fuel.offer != null
    val phase = voicePhase(
        s.unlocked && !s.audioBusy && !s.phone.busy,
        s.listening, cockpit.offline.preparing || cockpit.offline.waiting != null,
        assistant.processing || (fuel != null && fuel.offer == null),
        assistant.confirm != null || reviewing
    ) ?: return null
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (lifecycle != Lifecycle.State.RESUMED || !LocalWindowInfo.current.isWindowFocused) return null
    val app = LocalContext.current.applicationContext
    val tier = remember(app) {
        val am = app.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(info) }
        renderTier(am?.isLowRamDevice != false, info.totalMem shr 20)
    }
    val side = if (tier == RenderTier.Compact) 112 else 192
    val frame = remember(side) { OrbFrame(side) }
    val current by rememberUpdatedState(phase)
    val speech = if (reviewing) cockpit.navigation.reviewPulse else null
    val pulse by rememberUpdatedState(phase.source(cockpit.pulse, speech))
    val reduced = s.layout.reducedMotion
    if (frame.visible) LaunchedEffect(frame, reduced) {
        val metal = LiquidMetal(side)
        val motion = OrbMotion(current)
        var last = System.nanoTime()
        var checkAt = last
        var animate = false
        var displayed: VoicePhase? = null
        while (isActive) {
            val now = System.nanoTime()
            if (!reduced && now >= checkAt) {
                animate = withContext(Dispatchers.IO) { app.homeResourcesAvailable() }
                checkAt = now + 1_000_000_000L
            }
            val turn = current
            if (animate || displayed != turn) {
                motion.advance(turn, pulse?.level() ?: 0f, (now - last) / 1e9f, animate)
                withContext(Dispatchers.Default) { motion.draw(metal) }
                frame.publish(metal.pixels)
                displayed = turn
            }
            last = now
            delay(if (animate) (tier.intervalMs - (System.nanoTime() - now) / 1_000_000L).coerceAtLeast(1L)
                else 120L)
        }
    }
    return frame
}
