package work.velox.launcher.garage

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// The picker pauses Home. Keep its one-shot result in this cockpit only, and
// require an explicit return to the unchanged car before opening any stream.
internal class EmblemImport(
    private val current: (Choice) -> Boolean,
    private val editing: () -> Boolean
) {
    class Request(val car: Choice) {
        var launched = false
        var uri by mutableStateOf<Uri?>(null)
    }
    var active by mutableStateOf<Request?>(null)
        private set

    fun begin(car: Choice): Request? {
        if (active != null || !current(car) || !editing()) return null
        return Request(car).also { active = it }
    }

    fun canLaunch(request: Request) =
        request === active && !request.launched && current(request.car) && editing()

    fun receive(request: Request, uri: Uri?): Boolean {
        if (active !== request || request.uri != null) return false
        if (!current(request.car) || uri?.scheme != "content" || uri.authority.isNullOrBlank()) {
            clear()
            return false
        }
        request.uri = uri
        return true
    }

    fun canReview(request: Request) =
        request === active && request.uri != null && current(request.car) && editing()

    fun finish(request: Request, emblem: VehicleEmblem?): Choice? {
        if (request !== active) return null
        val preview = if (canReview(request) && emblem != null) request.car.copy(emblem = emblem) else null
        clear()
        return preview
    }

    fun clear() {
        active?.uri = null
        active = null
    }
}
