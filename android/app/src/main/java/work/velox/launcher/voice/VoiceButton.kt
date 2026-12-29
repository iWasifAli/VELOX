package work.velox.launcher.voice

import android.view.KeyEvent

internal enum class VoiceKeyAction { Pass, Hold, Listen, Cancel }

// One cockpit owns a press. Event times and the window cutoff use Android uptime.
// A held button cannot arm again, including after a call or a driver change.
internal class VoiceButton {
    private var lastDown = -1L
    private var device: Int? = null
    private var armed = false
    val held get() = device != null

    // A touch cancellation still owns this button up until the matching release.
    fun disarm() { armed = false }

    fun reset(now: Long) {
        lastDown = maxOf(lastDown, now)
        device = null
        armed = false
    }

    fun handle(
        code: Int, action: Int, deviceId: Int, down: Long, at: Long, now: Long,
        repeated: Boolean, cancelled: Boolean, enabled: Boolean, active: Boolean
    ): VoiceKeyAction {
        if (code != KeyEvent.KEYCODE_VOICE_ASSIST) return VoiceKeyAction.Pass
        if (!enabled || deviceId < 0 || action !in KeyEvent.ACTION_DOWN..KeyEvent.ACTION_UP) {
            if (held) reset(now)
            return VoiceKeyAction.Pass
        }
        val matching = device == deviceId && down == lastDown
        val clean = !repeated && !cancelled && now - at in 0L..500 && at - down in 0L..1_000
        if (action == KeyEvent.ACTION_UP) {
            val listen = matching && armed && clean && !active
            reset(now)
            return when {
                listen -> VoiceKeyAction.Listen
                matching -> VoiceKeyAction.Hold
                else -> VoiceKeyAction.Pass
            }
        }
        if (matching) {
            armed = false
            return VoiceKeyAction.Hold
        }
        if (!clean || down <= lastDown || held && now - lastDown <= 1_000) {
            reset(now)
            return VoiceKeyAction.Pass
        }
        device = deviceId
        lastDown = down
        armed = !active
        return if (active) VoiceKeyAction.Cancel else VoiceKeyAction.Hold
    }
}
