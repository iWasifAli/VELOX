package work.velox.launcher.voice

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.LocalCommand
import work.velox.launcher.nowMs

data class VoiceState(
    val busy: Boolean = false,
    val processing: Boolean = false,
    val providerLabel: String = "",
    val confirm: LocalCommand? = null,
    val confirmationId: Int = -1,
    val enabledModel: String? = null,
    val testedModel: String? = null,
    val unlock: Boolean = false,
    val note: String = ""
) {
    val active get() = processing || confirm != null
}

private fun time(epoch: Long): String = Instant.ofEpochMilli(epoch)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d · HH:mm:ss"))

class OpenAiVoice internal constructor(
    private val context: Context, private val cockpit: Cockpit,
    private val scope: CoroutineScope, private val provider: Provider = VoiceTransport
) {
    companion object {
        // Called by the parked owner-removal path after cancelling work for the outgoing driver.
        suspend fun clearProfile(context: Context, owner: String): Boolean = withContext(Dispatchers.IO) {
            owner.isNotBlank() && VoiceVault(context, owner).clear()
        }
    }

    private val live = MutableStateFlow(VoiceState())
    val state = live.asStateFlow()
    private var current: VoiceState
        get() = live.value
        set(value) { live.value = value }
    private var operation: Job? = null
    private var settingsOwner: String? = null
    private var verified: Access? = null
    private var target: Target? = null
    private var owner: String? = null
    private var proposal: Proposal? = null
    private var generation = 0
    private var requireLock = true

    private fun Access.summary() = "${service.label} · $model · $destination"

    fun close() {
        generation++
        operation?.cancel()
        operation = null
        verified = null
        proposal = null
        target = null
        owner = null
        settingsOwner = null
        requireLock = true
        current = VoiceState()
    }

    private fun settings(action: suspend (String) -> Unit) {
        val profile = settingsOwner ?: return
        if (!cockpit.voiceSettingsAllowed(profile) || current.busy) return
        val id = ++generation
        current = current.copy(busy = true, note = "", unlock = false)
        operation = scope.launch {
            try {
                action(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (error: VoiceFailure) {
                if (id == generation) current = current.copy(note = error.problem.note, unlock = error.problem == Problem.Unlock)
            } catch (_: Exception) {
                if (id == generation) current = current.copy(note = Problem.Unclear.note)
            } finally {
                if (id == generation) {
                    if (cockpit.voiceSettingsAllowed(profile)) current = current.copy(busy = false) else close()
                }
            }
        }
    }

    fun open() {
        close()
        val profile = cockpit.voiceProfile() ?: return
        if (!cockpit.voiceSettingsAllowed(profile)) return
        settingsOwner = profile
        settings { id ->
            val saved = withContext(Dispatchers.IO) { VoiceVault(context, id).read() }
            current = current.copy(enabledModel = saved?.summary(),
                note = saved?.let { "Last verified ${time(it.testedAt)}" } ?: "Local voice only.")
        }
    }

    fun changed() {
        verified = null
        current = current.copy(testedModel = null, note = "")
    }

    internal fun test(service: Service, server: String, model: String, secret: String, consent: Boolean) {
        if (current.busy || !consent) return
        changed()
        val access = try { Access(model, secret, service = service, server = server) }
        catch (_: IllegalArgumentException) {
            current = current.copy(note = "Check the server address, model ID and credential for this provider.")
            return
        }
        settings { profile ->
            val id = generation
            try {
                withContext(Dispatchers.IO) { VoiceVault(context, profile).prepare(access.keyless) }
                if (generation != id || !cockpit.voiceSettingsAllowed(profile)) return@settings
                if (provider.request(access, null) != null) throw VoiceFailure(Problem.Unclear)
                if (generation != id || !cockpit.voiceSettingsAllowed(profile)) return@settings
                val stamp = System.currentTimeMillis()
                verified = Access(access.model, access.key, stamp, access.service, access.server)
                current = current.copy(testedModel = access.model,
                    note = "${access.service.label} · ${access.model} · Test passed · ${time(stamp)}")
            } catch (failure: VoiceFailure) {
                if (generation == id) current = current.copy(unlock = failure.problem == Problem.Unlock,
                    note = "${access.service.label} · ${access.model} · ${time(System.currentTimeMillis())} · ${failure.problem.note}")
            }
        }
    }

    fun enable() {
        val access = verified ?: return
        settings { profile ->
            withContext(Dispatchers.IO) { VoiceVault(context, profile).write(access) { isActive } }
            verified = null
            current = current.copy(enabledModel = access.summary(), testedModel = null,
                note = "${access.service.label} · ${access.model} enabled for explicit requests.")
        }
    }

    fun remove() {
        settings { profile ->
            if (!clearProfile(context, profile)) throw VoiceFailure(Problem.Storage)
            verified = null
            current = VoiceState(note = "Assistant settings removed. Local voice remains available.")
        }
    }

    internal fun tick() {
        if (settingsOwner?.let { !cockpit.voiceSettingsAllowed(it) } == true) {
            close()
            return
        }
        val profile = owner ?: return
        if (!cockpit.onlineAllowed(profile, requireLock) || target != cockpit.voiceTarget() ||
            proposal?.valid(profile, cockpit.voiceTarget(), nowMs()) == false) close()
    }

    internal fun ask(activation: Activation) {
        val profile = cockpit.voiceProfile()
        if (profile == null || !cockpit.onlineAllowed(profile, !activation.service.custom))
            return cockpit.notify("Assistant unavailable")
        val input = classify(activation.text) ?: return cockpit.notify("Try one music or dashboard command")
        close()
        val id = generation
        val snapshot = cockpit.voiceTarget()
        target = snapshot
        owner = profile
        requireLock = !activation.service.custom
        current = VoiceState(processing = true, providerLabel = activation.service.label)
        fun valid() = generation == id && cockpit.onlineAllowed(profile, requireLock) && snapshot == cockpit.voiceTarget()
        operation = scope.launch {
            try {
                val access = withContext(Dispatchers.IO) { VoiceVault(context, profile).read() }
                    ?: throw VoiceFailure(Problem.NotSet)
                if (!valid()) return@launch
                if (access.service != activation.service) throw VoiceFailure(Problem.NotSet)
                requireLock = !access.keyless
                if (!valid()) return@launch
                val command = provider.request(access, input) ?: throw VoiceFailure(Problem.Unclear)
                if (!valid()) return@launch
                val pending = Proposal(profile, snapshot, command, nowMs())
                if (command !in input.allowed || !pending.valid(profile, snapshot, nowMs())) {
                    throw VoiceFailure(Problem.Unclear)
                }
                proposal = pending
                current = VoiceState(confirm = command, confirmationId = id, providerLabel = access.service.label)
                delay(15_000)
            } catch (e: CancellationException) {
                throw e
            } catch (e: VoiceFailure) {
                if (valid()) cockpit.notify(e.problem.note)
            } catch (_: Exception) {
                if (valid()) cockpit.notify(Problem.Unclear.note)
            } finally { if (generation == id) close() }
        }
    }

    fun confirm(expectedId: Int) {
        if (expectedId != generation) return
        val pending = proposal ?: return
        val valid = cockpit.onlineAllowed(pending.owner, requireLock) &&
            pending.valid(cockpit.voiceProfile(), cockpit.voiceTarget(), nowMs())
        close()
        if (valid) cockpit.performVoice(pending.action) else cockpit.notify("Request expired")
    }
}
