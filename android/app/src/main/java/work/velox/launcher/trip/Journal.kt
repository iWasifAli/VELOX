package work.velox.launcher.trip

import org.json.JSONObject

data class Spot(val latitude: Double, val longitude: Double, val savedAt: Long) {
    fun encode(): String = JSONObject().put("lat", latitude).put("lon", longitude).put("at", savedAt).toString()

    companion object {
        fun decode(raw: String) = JSONObject(raw).run { Spot(getDouble("lat"), getDouble("lon"), getLong("at")) }
    }
}

// Only a personal journal is persisted. The guest constructor intentionally accepts no driver data.
data class Journal(
    val save: Boolean = true,
    val interrupted: Summary? = null,
    val history: List<Summary> = emptyList(),
    val parking: Spot? = null,
    val guest: Boolean = false
) {
    val totalMeters get() = history.sumOf { it.meters }
    fun saving(enabled: Boolean) = if (guest) this else copy(save = enabled, interrupted = interrupted.takeIf { enabled })
    fun checkpoint(summary: Summary) = if (save && !guest && history.none { it.id == summary.id })
        copy(interrupted = summary) else this
    fun finished(summary: Summary): Journal {
        if (guest || !save || history.any { it.id == summary.id }) return this
        return copy(interrupted = null, history = listOf(summary) + history)
    }
    fun favorite(id: String) = copy(history = history.map {
        if (it.id == id) it.copy(favorite = !it.favorite) else it
    })
    fun remove(id: String?) = copy(history = if (id == null) emptyList() else history.filterNot { it.id == id })
    fun park(position: Position, now: Long, epoch: Long, parked: Boolean): Journal =
        if (!guest && position.usable(now, parked)) copy(parking = Spot(position.latitude, position.longitude, epoch))
        else this

    companion object {
        fun guest() = Journal(save = false, guest = true)
    }
}
