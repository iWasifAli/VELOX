package work.velox.launcher.profile

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import work.velox.launcher.Cockpit
import work.velox.launcher.Page
import work.velox.launcher.garage.Catalog
import work.velox.launcher.greeting.StartupGreeting

// One active cockpit. Switching replaces its whole Compose subtree, scope and private stores.
internal class DriverHost(private val app: Application) : AndroidViewModel(app) {
    private companion object {
        // The deadline starts with the first host, even when a profile unlock is delayed.
        val startup = StartupGreeting(SystemClock.elapsedRealtime())
    }

    private val store = DriverStore(app)
    // The provisional Guest and the unlocked driver share only immutable bundled assets.
    // Coordinate concurrent first reads without retaining any driver's garage.
    private val bundledCatalog by lazy {
        fun read(name: String) = app.assets.open("garage/$name.json").bufferedReader().use { it.readText() }
        Catalog(read("pakistan"), read("artwork"))
    }
    internal suspend fun vehicleCatalog() = withContext(Dispatchers.IO) { bundledCatalog }

    // A restricted OEM boot counter may restart the bounded pause on process restart.
    private val boot by lazy {
        runCatching { Settings.Global.getLong(app.contentResolver, Settings.Global.BOOT_COUNT) }
            .getOrNull()?.takeIf { it >= 0 } ?: kotlin.random.Random.nextLong(Long.MIN_VALUE, 0)
    }
    var missingKey by mutableStateOf(false)
        private set
    private var roster: Drivers? by mutableStateOf(null)
    val choices get() = roster?.items.orEmpty()
    val needsRecovery get() = roster == null || roster?.erasing != null
    var message by mutableStateOf("")
        private set
    var busy by mutableStateOf(true)
        private set
    var cockpit by mutableStateOf(Cockpit(app, this, null))
        private set
    private var epoch = 0L
    private var guestPress: CompletableDeferred<Unit>? = null

    // A touch belongs to the cockpit that received it. Keep only a completion
    // signal during initial loading, never a target, coordinates or an action.
    internal fun beginGuestPress() {
        if (busy && roster == null && guestPress == null) guestPress = CompletableDeferred()
    }

    internal fun endGuestPress() {
        val pending = guestPress
        guestPress = null
        pending?.complete(Unit)
    }

    internal fun takeGreeting(active: Cockpit) =
        !busy && active === cockpit && active.owner != null && startup.take(SystemClock.elapsedRealtime())

    // Some panels deliver only SCREEN_ON or expose the lock through KeyguardManager.
    // Invalidate an in-flight selection, including one that started from Guest.
    internal fun resetForLockOrWake(active: Cockpit, clearGuest: Boolean = active.screen.value.unlocked): Boolean {
        if (active !== cockpit) return true
        active.emblems.clear()
        if (active.screen.value.page == work.velox.launcher.Page.Garage) active.drive()
        if (busy && roster != null) epoch++
        // A Guest can have a PIN editor open. Drop its Compose subtree once,
        // without recreating the new, still-locked Guest on every poll.
        val editing = active.screen.value.page == Page.Profiles
        val expireGuest = active.driver == null && roster != null && (clearGuest || editing)
        if (!active.requiresSelection && !expireGuest) {
            // Even a single driver without a PIN might be entering one.
            if (editing) active.drive()
            return false
        }
        replace(null)
        return true
    }

    fun pause() {
        val active = cockpit
        if (active.unlocked() || !resetForLockOrWake(active)) active.pause()
        endGuestPress()
    }

    private val screenEvents = object : BroadcastReceiver() {
        private var asleep = false

        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON) {
                startup.screenOn(SystemClock.elapsedRealtime())
                resetForLockOrWake(cockpit, clearGuest = !asleep)
                asleep = false
            }
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                asleep = true
                startup.screenOff(SystemClock.elapsedRealtime())
                cockpit.greetingPlayer.stop()
                epoch++
                resetForLockOrWake(cockpit, clearGuest = true)
            }
        }
    }

    init {
        ContextCompat.registerReceiver(app, screenEvents, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
        },
            ContextCompat.RECEIVER_NOT_EXPORTED)
        load(initial = true)
    }

    private fun release(old: Cockpit) {
        old.emblems.clear()
        old.pause()
        old.cancelDiagnostics(clearDestination = true)
        old.greetingPlayer.close()
        old.navigation.end()
        old.endPassengers()
        old.music.leave()
        old.tuning.leave()
        old.viewModelScope.launch {
            try {
                // Let a final checkpoint and server-side session close finish after a screen lock.
                withTimeoutOrNull(18000) {
                    old.trips.screen.first { !it.pending }
                    old.passengers.screen.first { !it.busy }
                }
            } finally { old.viewModelScope.cancel() }
        }
    }

    private fun replace(driver: Driver?, initialPage: work.velox.launcher.Page? = null) {
        epoch++
        release(cockpit)
        work.velox.launcher.diagnostics.DiagnosticStorage.setActiveOwner(driver?.id)
        cockpit = Cockpit(app, this, driver, initialPage)
    }

    override fun onCleared() {
        work.velox.launcher.diagnostics.DiagnosticStorage.setActiveOwner(null)
        app.unregisterReceiver(screenEvents)
        release(cockpit)
        super.onCleared()
    }

    private fun load(initial: Boolean) {
        busy = true
        message = ""
        val start = epoch
        viewModelScope.launch {
            try {
                val state = withContext(Dispatchers.IO) { store.cleanup(store.load()) }
                roster = state
                if (initial && start == epoch) state.onStart()?.let { driver ->
                    // Finish a short tap before replacing the Guest tree. A long
                    // press or lost UP must never block automatic selection.
                    guestPress?.let { press -> withTimeoutOrNull(500L) { press.await() } }
                    if (start == epoch) replace(driver, cockpit.initialPage())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "Private storage unavailable. Guest controls still work."
            } finally {
                guestPress = null
                busy = false
            }
            // Diagnostic expiry is independent of choosing the safe startup profile.
            withContext(Dispatchers.IO) {
                runCatching { work.velox.launcher.diagnostics.DiagnosticStorage.pruneAll(app) }
            }
        }
    }

    fun retry() {
        if (!busy && cockpit.driversAllowed() && needsRecovery) load(initial = false)
    }

    fun guest() = change { state, _ -> state.copy(guest = true) to null }

    fun add(name: String, pin: String) = change { state, _ ->
        val next = state.add(name.trim(), pin, store)
        next.copy(guest = false) to next.items.last()
    }

    fun select(id: String, pin: String) = change { state, allowed ->
        val checked = authenticate(state, id, pin)
        if (checked != null && allowed()) checked.copy(guest = false) to checked.items.single { it.id == id }
        else null
    }

    fun protect(before: String, after: String) {
        val owner = cockpit.owner ?: return
        change { state, allowed ->
            val checked = authenticate(state, owner, before)
            if (checked == null || !allowed()) null else {
                val next = checked.protect(owner, after, store)
                if (after.isEmpty()) work.velox.launcher.calls.PhoneBookStore(app, owner).erase(allowed)
                next to next.items.single { it.id == owner }
            }
        }
    }

    fun remove(pin: String) {
        val owner = cockpit.owner ?: return
        change { state, allowed ->
            val checked = authenticate(state, owner, pin)
            if (checked != null && allowed()) checked.removing(owner) to null else null
        }
    }

    private suspend fun authenticate(state: Drivers, owner: String, pin: String): Drivers? {
        val attempt = state.check(owner, pin, SystemClock.elapsedRealtime(), store, boot)
        if (attempt.accepted) return attempt.next
        store.write(attempt.next)
        withContext(Dispatchers.Main.immediate) {
            roster = attempt.next
            message = if (attempt.waitSeconds > 0) "Try again in ${attempt.waitSeconds} seconds." else "Incorrect PIN."
        }
        return null
    }

    private fun change(action: suspend (Drivers, suspend () -> Boolean) -> Pair<Drivers, Driver?>?) {
        val active = cockpit
        if (busy || needsRecovery || !active.driversAllowed()) return
        val journal = active.trips.screen.value
        if (active.trips.running || journal.pending || (journal.error != null && journal.journal != null) ||
            active.passengers.screen.value.let { it.busy || it.session != null || it.checkClosure } ||
            active.tuning.state.value.saving || active.scenes.state.value.pending) {
            message = "Finish the trip and resolve pending changes before switching."
            return
        }
        val start = epoch
        missingKey = false
        busy = true
        message = ""
        viewModelScope.launch {
            suspend fun allowed() = withContext(Dispatchers.Main.immediate) {
                start == epoch && active === cockpit && active.driversAllowed()
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    val next = action(store.load(), ::allowed) ?: return@withContext null
                    if (!allowed()) return@withContext null
                    store.write(next.first)
                    next
                } ?: return@launch
                roster = result.first
                if (result.first.erasing != null) {
                    replace(null)
                    roster = withContext(Dispatchers.IO) { store.cleanup(result.first) }
                    cockpit.notify("Driver removed from this panel")
                } else if (allowed()) {
                    replace(result.second)
                    cockpit.notify(if (result.second == null) "Guest · Temporary session" else "Driver selected")
                } else if (cockpit === active) {
                    // The lock or focus can change during an atomic roster write. Never leave
                    // the old, possibly unprotected driver open with the new credentials.
                    replace(null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: MissingPinKey) {
                missingKey = true
                message = "Android could not find the private PIN key. Unlock the panel and retry."
                if (cockpit.driver?.protected == true) replace(null)
            } catch (_: IllegalArgumentException) {
                message = "Use a unique name and a PIN of 6 to 10 digits, or leave the new PIN empty."
            } catch (_: Exception) {
                // Re-read durable state before another attempt. A write may have completed.
                roster = null
                if (cockpit.driver != null) replace(null)
                message = "Cannot confirm the change. Check private storage and retry."
            } finally { busy = false }
        }
    }
}
