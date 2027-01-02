package work.velox.launcher.garage

import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.graphics.BitmapFactory
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import work.velox.launcher.Cockpit

private object LocalPng : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>) =
        super.createIntent(context, input).apply {
            type = "image/png"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
}

// Keep the launcher above GaragePage. Going to the system picker closes that
// page. A later request always gets its own registry key and callback.
@Composable
internal fun EmblemPicker(cockpit: Cockpit) {
    val selection = cockpit.emblems
    val request = selection.active ?: return
    if (request.uri != null) return
    key(request) {
        val picker = rememberLauncherForActivityResult(LocalPng) { uri ->
            if (selection.receive(request, uri)) cockpit.notify("Return to My garage to review the emblem.")
        }
        LaunchedEffect(request) {
            if (request.launched) return@LaunchedEffect
            if (!selection.canLaunch(request)) {
                if (selection.active === request) selection.clear()
                return@LaunchedEffect
            }
            request.launched = true
            try { picker.launch(arrayOf("image/png")) }
            catch (_: RuntimeException) {
                selection.clear()
                cockpit.notify("File picker unavailable")
            }
        }
    }
}

// The stream takes ownership only after its constructor succeeds.
internal fun AssetFileDescriptor.emblemStream(): InputStream = try {
    createInputStream()
} catch (failure: Throwable) {
    runCatching { close() }
    throw failure
}

// A provider can block in open or read. Stop waiting on timeout even if it
// ignores cancellation. Never accumulate workers behind a stalled provider.
private val reading = AtomicBoolean()
internal suspend fun readEmblem(
    timeoutMs: Long = 10_000, onBusy: () -> Unit = {}, open: (CancellationSignal) -> InputStream?
): VehicleEmblem? = withTimeoutOrNull(timeoutMs) {
    suspendCancellableCoroutine { result ->
        if (!reading.compareAndSet(false, true)) {
            onBusy()
            result.resume(null)
            return@suspendCancellableCoroutine
        }
        val io = Dispatchers.IO.asExecutor()
        val signal = CancellationSignal()
        val stream = AtomicReference<InputStream?>()
        result.invokeOnCancellation {
            io.execute {
                runCatching { signal.cancel() }
                runCatching { stream.getAndSet(null)?.close() }
            }
        }
        io.execute {
            val mark = try {
                if (!result.isActive) null else open(signal)?.use {
                    stream.set(it)
                    if (result.isActive) VehicleEmblem.read(it) else null
                }
            } catch (_: IOException) { null }
            catch (_: RuntimeException) { null }
            catch (_: OutOfMemoryError) { null }
            finally {
                stream.set(null)
                reading.set(false)
            }
            result.resume(mark)
        }
    }
}

@Composable
internal fun ReviewEmblem(cockpit: Cockpit, request: EmblemImport.Request, preview: (Choice) -> Unit) {
    val state = cockpit.emblems
    val resolver = LocalContext.current.applicationContext.contentResolver
    var loading by remember(request) { mutableStateOf(false) }
    var checked by remember(request) { mutableStateOf<Pair<VehicleEmblem, ImageBitmap>?>(null) }
    DisposableEffect(request) {
        onDispose { if (state.active === request) state.clear() }
    }
    Column(
        Modifier.fillMaxSize().wrapContentSize().widthIn(max = 520.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Personal emblem", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(request.car.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        val action = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        val art = checked
        if (art != null && state.canReview(request)) {
            // Show the edges of both light and dark cutouts before saving.
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (dark in listOf(true, false)) {
                    Surface(
                        Modifier.weight(1f), shape = MaterialTheme.shapes.large,
                        color = if (dark) Color(0xff090e18) else Color(0xffebeff6)
                    ) {
                        Image(art.second, if (dark) "Personal emblem preview" else null,
                            Modifier.height(144.dp).padding(18.dp))
                    }
                }
            }
            Text("Check the edges on both backgrounds before saving.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(onClick = { state.finish(request, art.first)?.let(preview) }, modifier = action) {
                Text("Preview on car")
            }
        } else if (loading) {
            LinearProgressIndicator()
            LaunchedEffect(request) {
                val uri = request.uri
                var busy = false
                val mark = if (uri != null && state.canReview(request)) readEmblem(onBusy = { busy = true }) { signal ->
                    resolver.openAssetFileDescriptor(uri, "r", signal)?.emblemStream()
                } else null
                val image = if (mark == null) null else withContext(Dispatchers.IO) {
                    try { mark.artwork?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                    catch (_: OutOfMemoryError) { null }
                }
                if (state.active !== request) return@LaunchedEffect
                if (mark != null && image != null && state.canReview(request)) checked = mark to image
                else {
                    if (busy) {
                        loading = false
                        cockpit.notify("File reader busy. Try again shortly or restart VELOX.")
                    } else {
                        state.clear()
                        cockpit.notify("Cannot read emblem. Try a local transparent PNG within the size limit.")
                    }
                }
            }
        } else {
            Text("Check the selected PNG on this panel before previewing it on your car.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(onClick = { loading = true }, modifier = action) { Text("Review emblem") }
        }
        TextButton(onClick = state::clear) { Text("Discard selection") }
    }
}

@Composable
internal fun EmblemControls(car: Choice, picker: EmblemImport, saved: Boolean, update: (Choice) -> Unit) {
    Text("Personal emblem", style = MaterialTheme.typography.titleSmall)
    Text(if (saved) "Choose a still, transparent PNG up to 512 KiB and 1024 px per side. " +
        "Return to My garage to review it. Stored on this panel at 192 × 128, up to 96 KiB per emblem " +
        "and 512 KiB encoded per garage."
        else "Save changes before choosing a local PNG.",
        style = MaterialTheme.typography.bodySmall)
    if (car.emblem != null) {
        TextButton(onClick = { update(car.copy(emblem = null)) }) { Text("Remove personal emblem") }
    }
    if (picker.active != null) {
        TextButton(onClick = picker::clear) { Text("Discard pending selection") }
    } else if (saved) {
        OutlinedButton(onClick = { picker.begin(car) }) { Text("Choose local PNG") }
    }
}
