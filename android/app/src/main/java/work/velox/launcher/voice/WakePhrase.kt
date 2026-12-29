package work.velox.launcher.voice

import work.velox.launcher.calls.PhoneState

internal enum class WakePhrase(val words: String) {
    Dashboard("hello dashboard"), Driver("hello driver");

    fun matches(result: String) = finalWords(result, 0.9) == words
}

// Normal audio mode alone is not enough. Telecom must also be available and idle.
internal fun wakeAllowed(phone: PhoneState, idle: Boolean, personal: Boolean, navigating: Boolean) =
    personal && !navigating && idle && phone.observed && !phone.busy
