package work.velox.launcher

// ADB lab evidence for a single activity. The UI thread owns these values.
// No coordinates, driver data, storage, logging or new frame callbacks.
internal class OpeningTouch {
    private var starts = 0
    private var start = 0L
    private var firstDraw = 0L
    private var firstDown: Long? = null

    fun drawn(startUptime: Long, drawUptime: Long) {
        starts++
        start = startUptime
        firstDraw = drawUptime
    }

    private fun sweeping(now: Long) = starts == 1 && now >= firstDraw &&
        openingFraction(now - start).meterSweep > 0f

    fun down(event: Long, dispatch: Long, cancelledOpening: Boolean) {
        if (firstDown != null) return
        firstDown = if (cancelledOpening && event <= dispatch && sweeping(event) && sweeping(dispatch)) {
            event - start
        } else -1L
    }

    fun status(active: Boolean, now: Long): String = when {
        starts > 1 -> "replay"
        firstDown != null -> if (!active && firstDown != -1L) "interrupted $firstDown" else "missed"
        !active -> "missed"
        starts == 0 -> "waiting"
        sweeping(now) -> "active"
        else -> "missed"
    }
}
