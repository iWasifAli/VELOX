package work.velox.launcher.garage

// The short camera settle is decorative and yields to foreground interactions.
internal fun homePreview(
    visible: Boolean, unlocked: Boolean, busy: Boolean, listening: Boolean, guidance: Boolean, reduced: Boolean
) = visible && unlocked && !busy && !listening && !guidance && !reduced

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
