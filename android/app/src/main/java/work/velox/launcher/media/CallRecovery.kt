package work.velox.launcher.media

import work.velox.launcher.calls.AudioHint
import work.velox.launcher.calls.PhoneState

// Main thread, session lifetime only. Never persist or log the track or output.
internal data class LocalSound(val owner: String, val id: String, val index: Int, val session: Int, val output: Int?)
internal enum class RecoveryAction { None, Pause, OfferPlay, Resume }

internal class CallRecovery {
    private var previous: LocalSound? = null
    private var paused: LocalSound? = null
    private var last: Long? = null
    private var ended: Long? = null
    private var quietSince: Long? = null
    var blocked = false
        private set
    val watching get() = paused != null
    val automaticPending get() = paused?.output != null

    fun discard() {
        previous = null
        paused = null
        ended = null
        quietSince = null
    }

    fun sample(
        phone: PhoneState, sound: LocalSound?, playing: Boolean, requested: Boolean,
        quiet: Boolean, now: Long
    ): RecoveryAction {
        val before = last
        last = now
        val verified = phone.observed && phone.hint != AudioHint.Unavailable &&
            phone.hint != AudioHint.Communication
        if (before == null || now - before !in 0L..2_000 || !verified || sound == null ||
            paused != null && paused != sound) discard()
        if (phone.busy) {
            if (!blocked && phone.managed && playing && requested && sound == previous) paused = sound
            else if (requested) discard()
            blocked = true
            previous = null
            ended = null
            quietSince = null
            return if (requested) RecoveryAction.Pause else RecoveryAction.None
        }
        blocked = false
        previous = sound.takeIf { playing && requested && verified }
        if (!watching) return RecoveryAction.None
        if (ended == null) ended = now
        if (requested || playing || now - requireNotNull(ended) >= 5_000) discard()
        if (!watching || !quiet) {
            quietSince = null
            return RecoveryAction.None
        }
        val start = quietSince ?: now.also { quietSince = it }
        if (now - start < 1_000) return RecoveryAction.None
        // A manual cue lasts only while the same checks pass, within the five-second window.
        if (!automaticPending) return RecoveryAction.OfferPlay
        discard()
        return RecoveryAction.Resume
    }
}
