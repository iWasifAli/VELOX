package work.velox.launcher.garage

import work.velox.launcher.Motion

// This permission can only continue an explicitly confirmed parking period.
// It cannot open an editor or grant access to any driving control.
internal fun parkedPreview(
    confirmed: Boolean, visible: Boolean, unlocked: Boolean, motion: Motion,
    busy: Boolean, listening: Boolean, guidance: Boolean, reduced: Boolean
) = confirmed && visible && unlocked && motion.stationary && motion.speedMps?.let { it in 0f..0.2f } == true &&
    !busy && !listening && !guidance && !reduced

internal fun permitRendering(lowMemory: Boolean, powerSave: Boolean, thermal: Int, animations: Boolean) =
    !lowMemory && !powerSave && thermal in 0..1 && animations

internal enum class RenderTier(val longEdge: Int, val intervalMs: Long, val steps: Int) {
    Compact(640, 67L, 12),
    Full(1280, 42L, 19);

    // One six-degree camera settle, then no further frames until the view changes.
    fun yaw(step: Int): Double {
        val remaining = 1.0 - step.coerceIn(0, steps).toDouble() / steps
        return -.735 - .105 * remaining * remaining * remaining
    }
}

internal fun renderTier(lowRam: Boolean, memoryMiB: Long) =
    if (lowRam || memoryMiB <= 2300) RenderTier.Compact else RenderTier.Full
