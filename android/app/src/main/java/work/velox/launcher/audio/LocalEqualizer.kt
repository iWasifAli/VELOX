package work.velox.launcher.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer

internal fun localSessionId(id: Int, hasLocalItem: Boolean): Int? =
    id.takeIf { hasLocalItem && id > 0 }

// Audio session zero would affect the global mix. Never create an effect for that session.
internal class LocalEqualizer(id: Int, lost: (LocalBands) -> Unit) : LocalBands {
    private val handle = Equalizer(0, requireNotNull(localSessionId(id, true)))
    private val frequencies: List<Int>
    override val range: IntRange

    init {
        try {
            check(handle.hasControl() && !handle.enabled)
            val limits = handle.bandLevelRange
            range = limits[0].toInt()..limits[1].toInt()
            frequencies = List(handle.numberOfBands.toInt()) { handle.getCenterFreq(it.toShort()) }
            check(frequencies.all { it > 0 } && frequencies.distinct().size == frequencies.size)
            handle.setControlStatusListener { _, control -> if (!control) lost(this) }
        } catch (failure: RuntimeException) {
            handle.release()
            throw failure
        }
    }

    override fun read(): EffectState {
        check(handle.hasControl())
        val bands = frequencies.mapIndexed { index, hz -> hz to handle.getBandLevel(index.toShort()).toInt() }
        return EffectState(handle.enabled, bands.toMap())
    }

    override fun write(settings: EffectState) {
        check(handle.hasControl())
        if (!settings.enabled && handle.enabled) check(handle.setEnabled(false) == AudioEffect.SUCCESS)
        frequencies.forEachIndexed { index, frequency ->
            val gain = settings.levels.getValue(frequency)
            require(gain in range)
            val band = index.toShort()
            if (handle.getBandLevel(band).toInt() != gain) handle.setBandLevel(band, gain.toShort())
        }
        if (settings.enabled && !handle.enabled) check(handle.setEnabled(true) == AudioEffect.SUCCESS)
    }

    override fun release() {
        try { handle.setControlStatusListener(null) } finally { handle.release() }
    }
}
