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
    private val scope: CoroutineScope, private val provider: Provider = OpenAiTransport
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

    fun close() {
        generation++
        operation?.cancel()
        operation = null
        verified = null
        proposal = null
        target = null
        owner = null
        settingsOwner = null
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
            current = current.copy(enabledModel = saved?.model,
                note = saved?.let { "Last verified ${time(it.testedAt)}" } ?: "Local voice only.")
        }
    }

    fun changed() {
        verified = null
        current = current.copy(testedModel = null, note = "")
    }

    fun test(model: String, secret: String) {
        if (current.busy) return
        changed()
        val access = try { Access(model.trim(), secret.trim()) } catch (_: IllegalArgumentException) {
            current = current.copy(note = "Enter a model ID and a valid OpenAI key.")
            return
        }
        settings { profile ->
            val id = generation
            try {
                withContext(Dispatchers.IO) { VoiceVault(context, profile).prepare() }
                if (generation != id || !cockpit.voiceSettingsAllowed(profile)) return@settings
                if (provider.request(access, null) != null) throw VoiceFailure(Problem.Unclear)
                if (generation != id || !cockpit.voiceSettingsAllowed(profile)) return@settings
                val stamp = System.currentTimeMillis()
                verified = Access(access.model, access.key, stamp)
                current = current.copy(testedModel = access.model,
                    note = "OpenAI · ${access.model} · Test passed · ${time(stamp)}")
            } catch (failure: VoiceFailure) {
                if (generation == id) current = current.copy(unlock = failure.problem == Problem.Unlock,
                    note = "OpenAI · ${access.model} · ${time(System.currentTimeMillis())} · ${failure.problem.note}")
            }
        }
    }

    fun enable() {
        val access = verified ?: return
        settings { profile ->
            withContext(Dispatchers.IO) { VoiceVault(context, profile).write(access) { isActive } }
            verified = null
            current = current.copy(enabledModel = access.model, testedModel = null,
                note = "OpenAI · ${access.model} enabled for explicit requests.")
        }
    }

    fun remove() {
        settings { profile ->
            if (!clearProfile(context, profile)) throw VoiceFailure(Problem.Storage)
            verified = null
            current = VoiceState(note = "OpenAI settings removed. Local voice remains available.")
        }
    }

    internal fun tick() {
        if (settingsOwner?.let { !cockpit.voiceSettingsAllowed(it) } == true) {
            close()
            return
        }
        val profile = owner ?: return
        if (!cockpit.onlineAllowed(profile) || target != cockpit.voiceTarget() ||
            proposal?.valid(profile, cockpit.voiceTarget(), nowMs()) == false) close()
    }

    internal fun ask(text: String) {
        val profile = cockpit.voiceProfile()
        if (profile == null || !cockpit.onlineAllowed(profile)) return cockpit.notify("OpenAI unavailable")
        val input = classify(text) ?: return cockpit.notify("Try one music or dashboard command")
        close()
        val id = generation
        val snapshot = cockpit.voiceTarget()
        target = snapshot
        owner = profile
        current = VoiceState(processing = true)
        fun valid() = generation == id && cockpit.onlineAllowed(profile) && snapshot == cockpit.voiceTarget()
        operation = scope.launch {
            try {
                val access = withContext(Dispatchers.IO) { VoiceVault(context, profile).read() }
                    ?: throw VoiceFailure(Problem.NotSet)
                if (!valid()) return@launch
                val command = provider.request(access, input) ?: throw VoiceFailure(Problem.Unclear)
                if (!valid()) return@launch
                val pending = Proposal(profile, snapshot, command, nowMs())
                if (command !in input.allowed || !pending.valid(profile, snapshot, nowMs())) {
                    throw VoiceFailure(Problem.Unclear)
                }
                proposal = pending
                current = VoiceState(confirm = command, confirmationId = id)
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
        val valid = cockpit.onlineAllowed(pending.owner) &&
            pending.valid(cockpit.voiceProfile(), cockpit.voiceTarget(), nowMs())
        close()
        if (valid) cockpit.performVoice(pending.action) else cockpit.notify("Request expired")
    }
}
