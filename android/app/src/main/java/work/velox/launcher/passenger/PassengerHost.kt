package work.velox.launcher.passenger

import android.app.Application
import android.app.KeyguardManager
import android.os.SystemClock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.velox.launcher.link.Guest
import work.velox.launcher.link.HostSession
import work.velox.launcher.link.HostState
import work.velox.launcher.link.LinkFailure
import work.velox.launcher.link.LinkProblem
import work.velox.launcher.link.PanelLink
import work.velox.launcher.link.ScanCode
import work.velox.launcher.link.SongStatus
import work.velox.launcher.media.Music

data class PassengerScreen(
    val session: HostSession? = null,
    val status: HostState? = null,
    val invitation: ScanCode? = null,
    val busy: Boolean = false,
    val message: String = "",
    val problem: LinkProblem? = null,
    val checkClosure: Boolean = false
)

/** Serialized on the cockpit's main dispatcher. No passenger can start playback. */
class PassengerHost internal constructor(
    private val link: PanelLink?,
    private val scope: CoroutineScope,
    val trip: () -> Boolean,
    private val editing: () -> Boolean,
    private val unlocked: () -> Boolean,
    private val canQueue: () -> Boolean,
    private val enqueue: suspend (UUID, UUID, String?, () -> Boolean) -> Boolean?,
    private val clear: (UUID) -> Unit,
    private val elapsed: () -> Long,
    private val now: () -> Instant = Instant::now
) {
    constructor(
        app: Application, owner: String?, music: Music, scope: CoroutineScope, trip: () -> Boolean,
        editing: () -> Boolean, canQueue: () -> Boolean
    ) : this(
        PanelLink.create(app, owner), scope, trip, editing,
        { app.getSystemService(KeyguardManager::class.java)?.run { isDeviceSecure && !isDeviceLocked && !isKeyguardLocked } == true },
        canQueue, music::passengerRequest, music::clearDecisions, SystemClock::elapsedRealtime
    )

    val configured = link != null
    private val state = MutableStateFlow(PassengerScreen())
    val screen = state.asStateFlow()
    private var ui: PassengerScreen
        get() = state.value
        set(value) { state.value = value }
    private var polling: Job? = null
    private var generation = 0L
    private var deadline = 0L

    private fun active(session: HostSession) = ui.session == session && eligible(session)

    private fun eligible(session: HostSession) = trip() && unlocked() &&
        now().isBefore(session.expiresAt) && elapsed() < deadline

    // A panel operation can wait behind another network call. Recheck editor eligibility
    // on the cockpit dispatcher after the client acquires its transport lock.
    private suspend fun authorized(epoch: Long) = withContext(scope.coroutineContext.minusKey(Job)) {
        generation == epoch && editing() && trip() && unlocked() && elapsed() < deadline
    }

    internal fun start(catalog: SharedCatalog) {
        val api = link ?: return
        if (!editing() || !trip() || !catalog.eligible || ui.session != null || ui.busy || ui.checkClosure) return
        if (!unlocked()) {
            ui = ui.copy(problem = LinkProblem.LockRequired)
            return
        }
        val epoch = ++generation
        ui = PassengerScreen(busy = true)
        deadline = elapsed() + TimeUnit.HOURS.toMillis(4)
        scope.launch {
            val session = try {
                api.start("VELOX panel", catalog.tracks) { authorized(epoch) }
            } catch (error: LinkFailure) {
                val uncertain = error.problem in setOf(LinkProblem.Conflict, LinkProblem.Offline, LinkProblem.Invalid)
                ui = PassengerScreen(problem = error.problem, checkClosure = uncertain)
                return@launch
            }
            if (epoch != generation || !editing() || !eligible(session)) {
                // DriverHost can cancel this entire scope as soon as busy becomes false.
                clear(session.sessionId)
                close(session)
                return@launch
            }
            ui = PassengerScreen(session = session)
            polling = scope.launch { monitor(api, session, catalog) }
            invite()
        }
    }

    fun invite() = action { api, session, epoch ->
        val code = api.invite(session.sessionId) { authorized(epoch) }
        if (editing() && active(session)) ui = ui.copy(invitation = code)
    }

    fun hideCode() { ui = ui.copy(invitation = null) }

    fun guest(guest: Guest, approve: Boolean) {
        if (guest !in ui.status?.guests.orEmpty() || guest.approved && approve) return
        action(revoking = !approve) { api, session, epoch ->
            api.guest(session.sessionId, guest.requestId, approve) { authorized(epoch) }
            if (active(session)) ui = ui.copy(status = null, invitation = null)
        }
    }

    private fun action(
        revoking: Boolean = false, task: suspend (PanelLink, HostSession, Long) -> Unit
    ) {
        val api = link ?: return
        val session = ui.session ?: return
        if (ui.busy || !editing() || !active(session)) return
        val epoch = ++generation // invalidate any older admission and queue snapshot
        ui = ui.copy(busy = true, problem = null, invitation = null)
        scope.launch {
            try {
                task(api, session, epoch)
            } catch (error: LinkFailure) {
                if (epoch == generation) {
                    if (revoking) stop() else ui = ui.copy(problem = error.problem)
                }
            } finally {
                if (epoch == generation) ui = ui.copy(busy = false)
            }
        }
    }

    private suspend fun monitor(api: PanelLink, session: HostSession, catalog: SharedCatalog) {
        var retry = 1000L
        while (active(session)) {
            if (!ui.busy) {
                val epoch = generation
                fun eligible() = epoch == generation && active(session) && canQueue()
                try {
                    val snapshot = api.status(session.sessionId)
                    if (epoch != generation || !active(session)) continue
                    ui = ui.copy(status = snapshot, message = "")
                    for (request in snapshot.requests) {
                        if (!eligible()) break
                        if (request.status != SongStatus.Pending) continue
                        val result = enqueue(session.sessionId, request.id, catalog.local(request.trackId), ::eligible)
                        if (result == null || !eligible()) break
                        api.receipt(session.sessionId, request.id, result)
                    }
                    retry = 1000L
                } catch (error: LinkFailure) {
                    if (epoch != generation) continue
                    if (error.problem !in setOf(LinkProblem.Offline, LinkProblem.Limited)) {
                        stop()
                        return
                    }
                    ui = ui.copy(message = if (error.problem == LinkProblem.Limited)
                        "Hosting limit reached. Waiting to retry." else "Connection interrupted. Retrying…")
                    retry = (retry * 2).coerceAtMost(15000)
                }
            }
            delay(retry)
        }
        if (ui.session == session) stop()
    }

    // Local revocation is synchronous, even when the server cannot be reached.
    fun stop() {
        ++generation
        val session = ui.session ?: return
        polling?.cancel()
        polling = null
        ui = PassengerScreen(busy = true, message = "Sharing stopped on this panel.")
        clear(session.sessionId)
        close(session)
    }

    suspend fun stopAndWait() {
        stop()
        screen.first { !it.busy }
    }

    fun unlinked() {
        if (ui.checkClosure) ui = PassengerScreen(message = "Panel unlinked. Check remote access on your phone.")
    }

    fun recover() {
        if (link == null || !editing() || ui.busy || ui.session != null) return
        ui = PassengerScreen(busy = true)
        close(null)
    }

    private fun close(known: HostSession?) {
        val api = link ?: return
        scope.launch {
            try {
                val session = known ?: api.current()
                if (session != null) {
                    api.close(session.sessionId)
                    if (known == null) clear(session.sessionId)
                }
                ui = PassengerScreen(message = "Sharing ended. Accepted songs stay in the queue.")
            } catch (error: LinkFailure) {
                ui = when (error.problem) {
                    LinkProblem.Expired -> PassengerScreen(message = "Session ended.")
                    LinkProblem.NotLinked -> PassengerScreen(message = "Panel unlinked. Check remote access on your phone.")
                    else -> PassengerScreen(checkClosure = true, problem = error.problem,
                        message = "Sharing stopped here. Reconnect to close remote access or revoke this panel from your phone.")
                }
            }
        }
    }
}
