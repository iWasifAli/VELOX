package work.velox.launcher.greeting

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal const val BED_RATE = 24_000
internal const val BED_MS = 2450

// Original ascending bell tones. Render one small mono PCM buffer off the main thread.
// Five voices share a peak budget below 9% of full scale, independent of panel volume.
internal fun greetingBed(): ShortArray {
    val frequencies = doubleArrayOf(293.66, 440.0, 554.37, 659.26, 880.0)
    val entries = doubleArrayOf(.0, .19, .37, .67, .94)
    val count = BED_RATE * BED_MS / 1000
    return ShortArray(count) { i ->
        val t = i.toDouble() / BED_RATE
        val fade = ((count - 1 - i) / (.52 * BED_RATE)).coerceAtMost(1.0)
        var mix = 0.0
        for (n in frequencies.indices) {
            val age = t - entries[n]
            if (age <= 0) continue
            val angle = 2.0 * PI * frequencies[n] * age
            val envelope = (1.0 - exp(-42.0 * age)) * exp(-1.9 * age)
            mix += (sin(angle) + .11 * sin(2.005 * angle)) * envelope
        }
        (mix * 500 * fade * fade * (3 - 2 * fade)).toInt().toShort()
    }
}
