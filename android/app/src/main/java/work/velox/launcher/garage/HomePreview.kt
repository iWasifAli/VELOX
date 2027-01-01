package work.velox.launcher.garage

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import work.velox.launcher.MotionWindow
import work.velox.launcher.OPENING_MS

// The short camera settle is decorative and yields to foreground interactions.
internal fun homePreview(
    visible: Boolean, unlocked: Boolean, busy: Boolean, listening: Boolean, guidance: Boolean, reduced: Boolean
) = visible && unlocked && !busy && !listening && !guidance && !reduced

internal fun permitRendering(lowMemory: Boolean, powerSave: Boolean, thermal: Int, animations: Boolean) =
    !lowMemory && !powerSave && thermal in 0..1 && animations

// Front lens centers and camera bounds measured on the reviewed GLBs in metres.
// The second lamp mirrors the first across the car's longitudinal plane.
internal data class HomeOptics(
    val x: Float, val y: Float, val z: Float, val centerX: Float, val centerY: Float, val extent: Float
)

internal fun homeOptics(asset: String): HomeOptics? = when (asset) {
    "civic-x" -> HomeOptics(-2.192f, .686f, .665f, .0004f, .7113f, 2.3467f)
    "corolla-2011" -> HomeOptics(-2.089f, .699f, .650f, -.0117f, .7375f, 2.2803f)
    "coupe" -> HomeOptics(-2.214f, .588f, .666f, .0005f, .6488f, 2.2914f)
    "cultus-2007" -> HomeOptics(-1.871f, .576f, .530f, -.0115f, .6900f, 1.9333f)
    "hatchback" -> HomeOptics(-1.994f, .645f, .610f, .0005f, .7447f, 2.0714f)
    "pickup" -> HomeOptics(-2.660f, .863f, .708f, .0005f, .9197f, 2.7164f)
    "sedan" -> HomeOptics(-2.384f, .684f, .651f, .0005f, .7448f, 2.4614f)
    "suv" -> HomeOptics(-2.410f, .812f, .700f, .0005f, .8970f, 2.4664f)
    "van" -> HomeOptics(-2.370f, .728f, .633f, .0005f, .9945f, 2.4114f)
    "wagon" -> HomeOptics(-2.414f, .692f, .651f, .0005f, .7720f, 2.4914f)
    else -> null
}

private const val SETTLE_MS = 800L

internal enum class RenderTier(val longEdge: Int, val intervalMs: Long) {
    Compact(640, 67L),
    Full(1280, 42L);

    // One six-degree camera settle. Use elapsed time even if a frame was skipped.
    fun yaw(elapsedMs: Long): Double {
        val t = elapsedMs.coerceIn(0, SETTLE_MS).toDouble() / SETTLE_MS
        return -.735 - .105 * (1 - t * t * (3 - 2 * t))
    }
}

// Ignore the GPS noise floor only in decorative effects. Keep the dial on raw speed.
internal fun rollingSpeed(speedMps: Float?) =
    speedMps?.takeIf { it > MotionWindow.STILL_MPS && it <= 125f }

// Worker-local timing. The cockpit already maps expired GPS readings to null.
// Never integrate across a stop, a missing reading or a stalled renderer.
internal class HomeMotion {
    private var start = -1L
    private var openingStart = -1L
    private var previous = 0L
    private var lastSpeed = 0f
    var elapsedMs = 0L
        private set
    var metres = 0.0
        private set

    var turns = 0f
        private set
    var lampPower = 0f
        private set

    fun advance(nowMs: Long, speedMps: Float?, opening: Float? = null): Boolean {
        if (start < 0) start = nowMs
        val speed = rollingSpeed(speedMps) ?: 0f
        // A late surface joins the current frame. Intro rotation never changes GPS distance.
        // Bound render work even if the UI thread stalls with the headlights on.
        if (opening != null && openingStart < 0L) openingStart = nowMs
        val t = opening?.takeIf {
            it >= 0f && it < 1f && speed == 0f && nowMs - openingStart < OPENING_MS
        }
        turns = t?.startupTurns ?: 0f
        lampPower = t?.headlightPower ?: 0f
        elapsedMs = when {
            t != null -> (t * OPENING_MS).toLong()
            opening != null -> SETTLE_MS
            else -> nowMs - start
        }
        val delta = nowMs - previous
        if (speed > 0f && lastSpeed > 0f && delta in 1..MotionWindow.FRESH_MS)
            metres += (speed + lastSpeed).toDouble() * .5 * delta / 1000
        previous = nowMs
        lastSpeed = speed
        return t != null || elapsedMs < SETTLE_MS || speed > 0f
    }
}

// Bundled cars face -X with +Y up, so forward travel rolls around +Z.
// T(hub) · Rz(distance / radius) · T(-hub) leaves Z unchanged on both sides.
// Write Filament's column-major matrix in place, never accumulating float error.
internal class WheelPose(private val x: Float, private val y: Float, private val radius: Float) {
    private val matrix = FloatArray(16).apply { this[10] = 1f; this[15] = 1f }

    fun transform(metres: Double, turns: Float = 0f): FloatArray {
        val angle = metres / radius + 2 * PI * turns
        val c = cos(angle).toFloat()
        val s = sin(angle).toFloat()
        matrix[0] = c
        matrix[1] = s
        matrix[4] = -s
        matrix[5] = c
        matrix[12] = (1f - c) * x + s * y
        matrix[13] = (1f - c) * y - s * x
        return matrix
    }
}

internal fun renderTier(lowRam: Boolean, memoryMiB: Long) =
    if (lowRam || memoryMiB <= 2300) RenderTier.Compact else RenderTier.Full
