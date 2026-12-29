package work.velox.launcher.calls

import work.velox.launcher.compatibility.connectionName

// Bluetooth status and audio modes cannot establish a Telecom call or a phone identity.
internal data class PhoneAccess(
    val driver: String?, val unlocked: Boolean, val foreground: Boolean, val optedIn: Boolean,
    val telecom: Boolean, val granted: Boolean
) {
    private val personal get() = driver != null && unlocked && foreground
    val observe get() = personal && optedIn && telecom && granted
    fun configure(editable: Boolean, busy: Boolean) = personal && editable && !busy
    fun openCall(managed: Boolean, visible: Boolean) = observe && managed && visible
}

enum class AudioHint { Normal, Ringtone, Call, Communication, Unavailable }

data class PhoneState(
    val hint: AudioHint = AudioHint.Normal, val managed: Boolean = false,
    // False on unsupported panels, missing consent or permission, and failed Telecom reads.
    val observed: Boolean = false
) {
    val busy get() = managed || hint != AudioHint.Normal
    val interruption get() = managed || hint == AudioHint.Ringtone ||
        hint == AudioHint.Call || hint == AudioHint.Communication
    fun startsAfter(prior: PhoneState) = interruption && !prior.interruption

    val label get() = when {
        managed && hint == AudioHint.Ringtone -> "Phone ringing"
        managed -> "Phone call"
        hint == AudioHint.Ringtone -> "Ringtone · Check phone"
        hint == AudioHint.Call -> "Call audio · Use phone controls"
        hint == AudioHint.Communication -> "Communication audio · Use panel controls"
        hint == AudioHint.Unavailable -> "Panel audio unavailable"
        else -> null
    }
}

// A call may start between polls, before the audio mode changes. Keep a known
// managed call latched until the next poll even if observation is interrupted.
internal inline fun editorAudioFree(managed: Boolean, sample: () -> PhoneState) =
    !managed && !sample().busy

internal enum class PhoneRequest { Tools, NoDial }

internal fun phoneRequest(phrase: String): PhoneRequest? {
    val text = phrase.trim().lowercase().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
    return when {
        text in setOf("open phone", "open dialer", "phone controls", "bluetooth settings") -> PhoneRequest.Tools
        text.substringBefore(' ') in setOf("call", "dial", "redial", "phone") -> PhoneRequest.NoDial
        else -> null
    }
}

internal fun profileLabel(state: Int?, active: Boolean, detail: String): String {
    val connection = connectionName(state ?: -1)
    return if (state == 2 && active) "$connection · $detail" else connection
}

private val address = Regex("(?i)(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}")
internal fun displayName(name: String?): String =
    name?.replace(Regex("[\\p{Cc}\\p{Cf}]"), "")?.trim()
        ?.takeUnless { it.isBlank() || address.containsMatchIn(it) }
        ?.take(64) ?: "Unnamed device"
