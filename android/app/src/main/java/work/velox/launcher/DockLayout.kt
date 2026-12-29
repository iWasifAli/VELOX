package work.velox.launcher

// Safe, inset-free dimensions in dp. A dock never depends on a transient header or route.
internal data class DockLayout(
    val rows: Int, val gap: Int, val keyHeight: Int, val keyWidth: Int, val labels: Boolean
) {
    val columns get() = Dock.entries.size / rows
    val height get() = 6 + rows * keyHeight + (rows - 1) * gap
}

internal fun dockLayout(width: Int, height: Int, textScale: Float): DockLayout {
    val rows = when {
        width >= 406 -> 1
        width >= 202 -> 2
        else -> 4
    }
    val columns = Dock.entries.size / rows
    val tight = rows == 2 && height < 220
    val gap = when {
        tight -> 2
        width >= 700 -> 8
        width >= 434 -> 6
        width >= 420 || rows == 2 && width >= 208 -> 4
        else -> 2
    }
    val keyWidth = (width - (columns - 1) * gap) / columns
    val labels = height >= 244 + rows * 76 && textScale <= 1.5f && keyWidth >= 64 * textScale
    val keyHeight = when {
        tight -> 48
        labels -> 72
        height >= 188 + rows * 64 -> 60
        else -> 50
    }
    return DockLayout(rows, gap, keyHeight, keyWidth, labels)
}

// Scene, local EQ and Undo share one 48 dp row above the instruments.
// The dock and header have already been measured. Leave more room at large type sizes.
internal fun fitDriveActions(width: Int, height: Int, textScale: Float): Boolean {
    val reserve = when {
        textScale > 1.3f -> if (width >= 520) 246 else 172
        width >= 520 -> 152
        else -> 164
    }
    return width >= 202 && height >= reserve + 48
}

// Leave a useful car and instrument area on wide layouts. Portrait keeps its full speedometer.
internal fun fitFavorites(width: Int, height: Int) =
    width >= 264 && height >= if (width >= 520) 294 else 260

internal fun Layout.replacePin(previous: String, replacement: String): Layout {
    if (previous !in pins || replacement.isBlank() || replacement in pins) return this
    return copy(pins = pins.map { if (it == previous) replacement else it })
}

internal fun Layout.restoreDock() = copy(order = Dock.entries, pins = emptyList())

internal fun mayLaunchApp(page: Page, editable: Boolean, unlocked: Boolean, current: Boolean, listening: Boolean) =
    page == Page.Apps && editable && unlocked && current && !listening

// A one-row header reserves the next 48 dp for navigation. Keep enough room for an
// entire review and its cancel control or offer only cancellation on this screen.
internal fun canFitRouteReview(width: Int, actions: Int, recording: Boolean, fontScale: Float) =
    width - actions * 54 - (if (recording) 36 else 0) >= 290 * fontScale.coerceAtLeast(1f)
