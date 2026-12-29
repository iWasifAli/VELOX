package work.velox.launcher.audio

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// Android Equalizer reports center frequencies in millihertz and levels in millibels.
data class SoundPreset(
    val name: String, val levels: Map<Int, Int>, val id: String = UUID.randomUUID().toString()
)

internal fun List<SoundPreset>.replace(preset: SoundPreset): List<SoundPreset> {
    val clean = preset.copy(name = preset.name.trim())
    require(clean.name.length in 1..48 && clean.name.none(Char::isISOControl))
    require(none { it.id != clean.id && it.name.equals(clean.name, ignoreCase = true) })
    require(clean.id.isNotBlank() && clean.levels.isNotEmpty())
    require(clean.levels.all { (frequency, gain) -> frequency > 0 && gain in Short.MIN_VALUE..Short.MAX_VALUE })
    return if (none { it.id == clean.id }) this + clean else map { if (it.id == clean.id) clean else it }
}

internal fun List<SoundPreset>.encode() = JSONArray(map { preset ->
    JSONObject().put("name", preset.name).put("id", preset.id).put("bands",
        JSONArray(preset.levels.map { (frequency, gain) -> JSONArray(listOf(frequency, gain)) }))
}).toString()

internal fun decodePresets(text: String): List<SoundPreset> {
    val rows = JSONArray(text)
    var saved = emptyList<SoundPreset>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        val bands = row.getJSONArray("bands")
        val levels = buildMap {
            for (j in 0 until bands.length()) {
                val pair = bands.getJSONArray(j)
                put(pair.getInt(0), pair.getInt(1))
            }
        }
        saved = saved.replace(SoundPreset(row.getString("name"), levels, row.getString("id")))
    }
    return saved
}

internal data class EffectState(val enabled: Boolean, val levels: Map<Int, Int>)

internal interface LocalBands {
    val range: IntRange
    fun read(): EffectState
    fun write(settings: EffectState)
    fun release()
}

internal data class Applied(val matched: Int, val skipped: Int)

// A preview is always relative to the last confirmed setting, even after several adjustments.
internal class ListeningSession(private val effect: LocalBands) {
    private val initial = effect.read()
    val range = effect.range
    private var committed = initial
    val baseline get() = if (committed.enabled) committed.levels else initial.levels.mapValues { 0 }
    var previewing = false
        private set

    init {
        require(!initial.enabled && initial.levels.isNotEmpty())
        require(range.first < 0 && range.last > 0 && initial.levels.values.all { it in range })
    }

    private fun set(next: EffectState) {
        effect.write(next)
        check(effect.read() == next)
    }

    fun apply(levels: Map<Int, Int>, preview: Boolean): Applied {
        val supported = levels.filter { (frequency, gain) -> frequency in initial.levels && gain in range }
        if (supported.isEmpty()) return Applied(0, levels.size)
        val requested = EffectState(true, baseline + supported)
        try {
            set(requested)
        } catch (failure: RuntimeException) {
            previewing = false
            set(committed)
            throw failure
        }
        if (!preview) committed = requested
        previewing = preview
        return Applied(supported.size, levels.size - supported.size)
    }

    fun cancel() {
        if (previewing) {
            set(committed)
            previewing = false
        }
    }

    fun release() {
        try {
            if (previewing || committed != initial) set(initial)
        } finally { effect.release() }
    }
}
