package work.velox.launcher.navigation

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import work.velox.launcher.Cockpit
import work.velox.launcher.nowMs

// Keep a route's files until both the native renderer and the router have finished.
internal class MapSession(val lease: Lease) {
    val planner = OfflinePlanner(lease)
    private var maps = 0
    private var closed = false
    private var released = false
    fun attach() { maps++ }
    fun detach() { maps--; release() }
    fun retire() { closed = true; release() }
    private fun release() {
        if (closed && maps == 0 && !released) {
            released = true
            Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) { planner.close() }
        }
    }
}

internal data class Directions(
    val session: MapSession, val plan: RoutePlan, val position: GeoPoint? = null,
    val progress: RouteProgress? = null, val recalculating: Boolean = false
)

internal class Navigation(
    private val context: Context, private val cockpit: Cockpit, private val scope: CoroutineScope
) {
    var position by mutableStateOf<GeoPoint?>(null)
        private set
    private var measured = 0L
    private var accuracy = 0f
    var active by mutableStateOf<Directions?>(null)
        private set
    private var guidance: Guidance? = null
    private var speaker: GuidanceSpeaker? = null
    private var arrival: Job? = null
    private var reroute: Job? = null
    var muted by mutableStateOf(false)
        private set

    fun fix(point: GeoPoint?, at: Long, precision: Float, now: Long) {
        position = point?.takeIf { it.valid() && now - at in 0..2000 && precision in 0.01f..25f }
        measured = at
        accuracy = precision
        val guide = guidance ?: return
        update(guide, guide.fix(position, at, precision, now))
    }

    fun tick(now: Long) {
        if (position != null && now - measured !in 0..2000) position = null
        val guide = guidance ?: return
        update(guide, guide.tick(now))
    }

    fun silence() { speaker?.stop() }

    fun mute() {
        muted = !muted
        if (muted) speaker?.stop()
    }

    fun pause() {
        position = null
        speaker?.stop()
        guidance?.let { guide -> update(guide, guide.fix(null, 0L, 0f, nowMs())) }
    }

    fun start(session: MapSession, plan: RoutePlan): Boolean {
        val here = position ?: return false
        if (!cockpit.routeEditorAllowed() || nowMs() - measured !in 0..2000 ||
            plan.itinerary.origin.distanceTo(here) > 30.0 || session.lease.region.entry.digest != plan.regionDigest)
            return false
        end()
        speaker = GuidanceSpeaker(context)
        val guide = Guidance(plan)
        active = Directions(session, plan)
        guidance = guide
        cockpit.drive()
        update(guide, guide.fix(here, measured, accuracy, nowMs()))
        return true
    }

    private fun update(guide: Guidance, change: GuidanceUpdate) {
        val before = active ?: return
        if (guidance !== guide) return
        val audible = !muted && guide.position != null && cockpit.routeVoiceAllowed()
        if (before.progress?.arrived == true) {
            // Never restart directions while the last cue finishes.
            if (guide.position == null && before.position != null) active = before.copy(position = null)
            speaker?.update(null, audible)
            return
        }
        active = Directions(before.session, guide.plan, guide.position, guide.progress, guide.pending != null)
        speaker?.update(change.prompt, audible)
        if (guide.progress?.arrived == true) {
            reroute?.cancel()
            arrival = scope.launch {
                delay(4_500)
                if (guidance === guide) end()
            }
            return
        }
        val request = change.reroute ?: return
        reroute?.cancel()
        reroute = scope.launch {
            val next = try {
                before.session.planner.reroute(request.plan, request.position, request.completedStops)
            } catch (failure: NavigationFailure) { null }
            if (guidance === guide && guide.pending === request) {
                if (next == null) cockpit.notify("No new route available. Check offline coverage")
                update(guide, guide.complete(request, next, nowMs()))
            }
        }
    }

    fun end() {
        arrival?.cancel()
        arrival = null
        reroute?.cancel()
        reroute = null
        guidance = null
        speaker?.close()
        speaker = null
        active?.session?.retire()
        active = null
    }
}
