package work.velox.launcher.garage

import kotlin.math.cos
import kotlin.math.sin
import work.velox.launcher.MotionWindow

// The short camera settle is decorative and yields to foreground interactions.
internal fun homePreview(
    visible: Boolean, unlocked: Boolean, busy: Boolean, listening: Boolean, guidance: Boolean, reduced: Boolean
) = visible && unlocked && !busy && !listening && !guidance && !reduced

internal fun permitRendering(lowMemory: Boolean, powerSave: Boolean, thermal: Int, animations: Boolean) =
    !lowMemory && !powerSave && thermal in 0..1 && animations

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
    private var previous = 0L
    private var lastSpeed = 0f
    var elapsedMs = 0L
        private set
    var metres = 0.0
        private set

    fun advance(nowMs: Long, speedMps: Float?): Boolean {
        if (start < 0) start = nowMs
        elapsedMs = nowMs - start
        val speed = rollingSpeed(speedMps) ?: 0f
        val delta = nowMs - previous
        if (speed > 0f && lastSpeed > 0f && delta in 1..MotionWindow.FRESH_MS)
            metres += (speed + lastSpeed).toDouble() * .5 * delta / 1000
        previous = nowMs
        lastSpeed = speed
        return elapsedMs < SETTLE_MS || speed > 0f
    }
}

// Bundled cars face -X with +Y up, so forward travel rolls around +Z.
// T(hub) · Rz(distance / radius) · T(-hub) leaves Z unchanged on both sides.
// Write Filament's column-major matrix in place, never accumulating float error.
internal class WheelPose(private val x: Float, private val y: Float, private val radius: Float) {
    private val matrix = FloatArray(16).apply { this[10] = 1f; this[15] = 1f }

    fun transform(metres: Double): FloatArray {
        val angle = metres / radius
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
