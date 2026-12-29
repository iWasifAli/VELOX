package work.velox.launcher.voice

import kotlin.math.sqrt

// Each capture owns a fresh meter. A late callback can only update its old meter.
// No audio or recognized words are retained. Passive wake detection never feeds this.
internal class VoicePulse {
    @Volatile private var energy = 0f
    @Volatile private var sampledAt = Long.MIN_VALUE

    fun sample(value: Float, now: Long = System.nanoTime()) {
        if (!value.isFinite()) return
        energy = value.coerceIn(0f, 1f)
        sampledAt = now
    }

    fun level(now: Long = System.nanoTime()): Float {
        val elapsed = now - sampledAt
        if (elapsed !in 0L..320_000_000L) return 0f
        return energy * ((320_000_000L - elapsed) / 220_000_000f).coerceAtMost(1f)
    }

    fun pcm(samples: ShortArray, count: Int) {
        if (count !in 1..samples.size) return
        var power = 0L
        for (i in 0 until count) {
            val value = samples[i].toInt()
            power += value * value
        }
        sample(sqrt(((sqrt(power.toFloat() / count) - 90f) / 6400f).coerceAtLeast(0f)))
    }
}

internal fun voicePhase(
    allowed: Boolean, listening: Boolean, standby: Boolean, processing: Boolean, replying: Boolean
): VoicePhase? = when {
    !allowed || standby -> null
    listening -> VoicePhase.Listening
    replying -> VoicePhase.Replying
    processing -> VoicePhase.Thinking
    else -> null
}

// Text proposals never borrow a peak from the preceding microphone session.
internal fun VoicePhase.source(mic: VoicePulse, speech: VoicePulse?) = when (this) {
    VoicePhase.Listening -> mic
    VoicePhase.Replying -> speech
    VoicePhase.Thinking -> null
}
