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
    val speaking get() = speaker?.speaking == true
    val reviewPulse get() = speaker?.reviewPulse
    private var arrival: Job? = null
    private var reroute: Job? = null
    var muted by mutableStateOf(false)
        private set

    var fuel by mutableStateOf<FuelReview?>(null)
        private set
    private var fuelJob: Job? = null

    fun cancelFuel() {
        fuel = null
        fuelJob?.cancel()
        fuelJob = null
        speaker?.stopReview()
    }

    private fun live(review: FuelReview, guide: Guidance): Boolean =
        review === fuel && !muted && guidance === guide && cockpit.fuelAllowed() &&
            guide.position != null && guide.pending == null && nowMs() - measured in 0L..2_000 &&
            review.current(guide.plan, guide.progress, nowMs())

    fun decideFuel(expected: FuelReview, add: Boolean) {
        val pending = fuel ?: return
        if (expected !== pending) return
        val guide = guidance
        val changed = guide != null && live(pending, guide) && cockpit.routeVoiceAllowed() &&
            pending.decide(expected, add, guide, nowMs())
        cancelFuel()
        if (changed) {
            update(guide, GuidanceUpdate(Prompt.Quiet))
            cockpit.notify("Fuel stop added")
        } else cockpit.notify("Route unchanged")
    }

    fun handleFuel(command: FuelCommand, expected: FuelReview?, route: RoutePlan?, volume: String?) {
        val guide = guidance
        val old = fuel
        val followUp = command != FuelCommand.Find && command != FuelCommand.FindQuieter
        val skipped = if (followUp) {
            val offer = old?.offer
            if (offer == null || guide == null || !live(old, guide) ||
                !old.permits(expected, guide.plan, guide.progress, nowMs())) {
                if (old === expected) cancelFuel()
                return cockpit.notify("No current fuel suggestion")
            }
            if (command != FuelCommand.Next) return decideFuel(old, command == FuelCommand.Add)
            offer.skipped + offer.pick.station.id
        } else emptySet()
        cancelFuel()
        fun report(reason: String) = cockpit.notify(listOfNotNull(volume, reason).joinToString(" · "))
        val session = active?.session
        val here = guide?.position
        val step = guide?.progress
        if (session == null || guide == null || guide.plan !== route)
            return report("No matching offline route")
        if (muted) return report("Unmute guidance to hear a stop")
        if (here == null || step == null) return report("Waiting for GPS")
        val skippedLabels = if (followUp && old?.offer != null)
            old.offer.skippedLabels + old.offer.pick.labelKey else emptySet()
        val search = FuelSearch(guide.plan, here, step, cockpit.screen.value.layout.miles)
        val ticket = FuelReview(search, nowMs(), volume)
        fuel = ticket
        if (!live(ticket, guide) || !cockpit.routeVoiceAllowed()) {
            cancelFuel()
            return report("Try after the next maneuver")
        }
        fuelJob = scope.launch {
            val pick = try {
                withContext(Dispatchers.Default) {
                    search.best(session.planner.stations(here), skipped, skippedLabels) {
                        session.planner.routes(it).first()
                    }
                }
            } catch (_: NavigationFailure) { null }
            if (fuel !== ticket) return@launch
            fuelJob = null
            val audio = speaker
            if (pick == null || audio == null || !live(ticket, guide) || !cockpit.routeVoiceAllowed()) {
                cancelFuel()
                return@launch report("No short fuel stop available")
            }
            val offer = FuelOffer(pick, nowMs(), skipped, skippedLabels)
            val reading = FuelReview(search, ticket.started, volume, offer)
            fuel = reading
            if (!live(reading, guide)) {
                cancelFuel()
                return@launch report("Route unchanged")
            }
            audio.review(pick, volume) { heard ->
                if (fuel === reading) {
                    if (heard && live(reading, guide) && cockpit.routeVoiceAllowed()) {
                        fuel = FuelReview(search, ticket.started, volume, offer, heard = true)
                    } else {
                        cancelFuel()
                        report("Voice review unavailable · Route unchanged")
                    }
                }
            }
        }
    }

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
        cancelFuel()
        muted = !muted
        if (muted) speaker?.stop()
    }

    fun pause() {
        cancelFuel()
        position = null
        speaker?.stop()
        guidance?.let { guide -> update(guide, guide.fix(null, 0L, 0f, nowMs())) }
    }

    fun start(session: MapSession, plan: RoutePlan): Boolean {
        val here = position ?: return false
        if (!cockpit.routeEditorAllowed() || !cockpit.hasLocation || nowMs() - measured !in 0..2000 ||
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
        fuel?.let {
            if (!live(it, guide)) {
                cancelFuel()
                if (cockpit.routeVoiceAllowed()) cockpit.notify("Fuel request expired · Route unchanged")
            }
        }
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
        cancelFuel()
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
