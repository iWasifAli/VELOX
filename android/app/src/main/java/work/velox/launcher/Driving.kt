package work.velox.launcher

import kotlin.math.roundToInt

enum class Theme { Modern, Clean, Futuristic, Elegant, Simple, Sport }
enum class LightMode { System, Day, Night }
enum class Dock(val label: String) {
    Voice("Voice"), Home("Home"), Maps("Maps"), Softer("Quieter"),
    Louder("Louder"), Mute("Mute"), Play("Play"), Next("Next")
}

data class Layout(
    val theme: Theme = Theme.Modern,
    val light: LightMode = LightMode.System,
    val rightDriver: Boolean = false,
    val miles: Boolean = false,
    val order: List<Dock> = Dock.entries,
    val pins: List<String> = emptyList(),
    val navigator: String? = null,
    val brightness: Int? = null,
    val reducedMotion: Boolean = false
) {
    internal val appearance get() = Appearance(theme, light, brightness, reducedMotion)

    fun displayedDock(rows: Int = 1): List<Dock> =
        if (rightDriver) order.chunked(order.size / rows).flatMap { it.reversed() } else order

    fun pin(component: String, enabled: Boolean): Layout = when {
        !enabled -> copy(pins = pins - component)
        component in pins || pins.size >= MAX_PINS -> this
        else -> copy(pins = pins + component)
    }

    fun move(dock: Dock, delta: Int): Layout {
        val index = order.indexOf(dock)
        val to = index + delta
        if (index !in order.indices || to !in order.indices) return this
        return copy(order = order.toMutableList().apply { add(to, removeAt(index)) })
    }

    companion object {
        const val MAX_PINS = 3

        fun parseDock(order: String?): List<Dock> {
            val dock = order?.split(',')?.mapNotNull { id -> Dock.entries.find { it.name == id } }
            return if (dock?.size == Dock.entries.size && dock.toSet().size == dock.size) {
                dock
            } else Dock.entries
        }
    }
}

// A preview never owns the live controls, units or shortcuts.
internal data class Appearance(
    val theme: Theme, val light: LightMode, val brightness: Int?, val reducedMotion: Boolean
) {
    fun applyTo(current: Layout) = current.copy(
        theme = theme, light = light, brightness = brightness, reducedMotion = reducedMotion
    )
    fun reset() = Layout(reducedMotion = reducedMotion).appearance
}

data class Fix(
    val elapsedMs: Long,
    val speedMps: Float,
    val accuracyMeters: Float,
    val speedAccuracyMps: Float,
    val distanceFromFirstMeters: Float
)

data class Motion(val speedMps: Float? = null, val stationary: Boolean = false) {
    fun displaySpeed(miles: Boolean): String =
        speedMps?.let { (it * if (miles) 2.236936f else 3.6f).roundToInt().toString() } ?: "—"
}

/**
 * Aftermarket fallback for panels without a trusted Park source. Only elapsed timestamps
 * advance the observation window. Only the parked journal can request a parking position.
 */
class MotionWindow {
    private var latest: Fix? = null
    private var since: Long? = null
    private var samples = 0
    val observing: Boolean get() = since != null

    fun reset() {
        latest = null
        since = null
        samples = 0
    }

    fun accept(fix: Fix, now: Long): Motion {
        val previous = latest
        if (now - fix.elapsedMs !in 0..FRESH_MS || fix.speedMps !in 0f..125f ||
            fix.accuracyMeters !in 0.01f..25f || fix.speedAccuracyMps !in 0f..2f ||
            (previous != null && previous.elapsedMs >= fix.elapsedMs)
        ) {
            reset()
            return Motion()
        }
        if (previous != null && fix.elapsedMs - previous.elapsedMs > FRESH_MS) reset()
        if (fix.speedMps <= 0.2f && fix.speedAccuracyMps <= 0.5f &&
            fix.accuracyMeters <= 12f && fix.distanceFromFirstMeters in 0f..8f
        ) {
            if (since == null) since = fix.elapsedMs
            samples++
        } else {
            since = null
            samples = 0
        }
        latest = fix
        return current(now)
    }

    fun current(now: Long): Motion {
        val fix = latest ?: return Motion()
        if (now - fix.elapsedMs !in 0..FRESH_MS) {
            reset()
            return Motion()
        }
        val stationary = since?.let { fix.elapsedMs - it >= STATIONARY_MS } == true && samples >= 12
        return Motion(fix.speedMps, stationary)
    }

    companion object {
        const val FRESH_MS = 2_000L
        const val STATIONARY_MS = 15_000L
    }
}

enum class Page {
    Drive, Apps, Settings, Welcome, PanelCheck, Phone, Profiles, Account, Backups, Passengers, Appearance, Layout, Garage, Updates, Library, Trips, Sound, Scenes, Assistant, Route, Regions, Navigator, Parking, Location;

    val showDock get() = this == Drive || this == Parking || this == Location

    fun journalAccess(expected: Page, parked: Boolean, locked: Boolean?) =
        (this == Trips || this == Scenes || this == Backups) && this == expected && parked && locked == false

    fun mustReturnToDrive(stationary: Boolean, audioBusy: Boolean) =
        this != Drive && (audioBusy || (this != Location && !stationary))
}
// No automatic launch. Only an intentional visit to parked Settings can offer setup.
internal class Welcome {
    private var offer: Boolean? = null

    fun loaded(firstVisit: Boolean) {
        if (offer == null) offer = firstVisit
    }

    fun destination(request: Page, authorized: Boolean): Page {
        if (!authorized) return if (request == Page.Welcome) Page.Drive else request
        if (request == Page.Welcome || request == Page.Settings && offer == true) {
            // Until explicitly dismissed this is eligible next cold start, never on resume.
            offer = false
            return Page.Welcome
        }
        return request
    }
}

enum class LocalCommand { Quieter, Louder, Mute, Unmute, Play, Pause, Next, Home, Maps }

// Full-utterance matching prevents partial or negated commands from triggering an action.
fun localCommand(text: String): LocalCommand? =
    when (text.trim().lowercase().trimEnd('.', '?', '!')) {
        "volume down", "turn it down", "quieter" -> LocalCommand.Quieter
        "volume up", "turn it up", "louder" -> LocalCommand.Louder
        "mute", "mute music" -> LocalCommand.Mute
        "unmute", "unmute music" -> LocalCommand.Unmute
        "play", "play music" -> LocalCommand.Play
        "pause", "pause music" -> LocalCommand.Pause
        "next", "skip", "next song", "next track" -> LocalCommand.Next
        "dashboard", "show dashboard" -> LocalCommand.Home
        "open maps", "show maps" -> LocalCommand.Maps
        else -> null
    }
