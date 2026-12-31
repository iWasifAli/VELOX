package work.velox.launcher.navigation

import android.app.ActivityManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.ModuleProviderImpl
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.http.HttpRequest
import org.maplibre.android.http.HttpResponder
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.tile.TileOperation

/**
 * Borrows the planner's verified lease. Keep it pinned until onDetached, then
 * close the planner on IO when guidance ends. Pass null for stale or lost fixes.
 * No location provider, saved camera, online basemap or gesture controls.
 */
@Composable
fun OfflineRouteMap(
    lease: Lease, plan: RoutePlan?, position: GeoPoint?, modifier: Modifier = Modifier,
    follow: Boolean = false, onDetached: () -> Unit = {}, onFailure: () -> Unit = {}
) = key(lease) {
    val owner = LocalLifecycleOwner.current
    val detached by rememberUpdatedState(onDetached)
    val reportFailure by rememberUpdatedState(onFailure)
    val region = lease.region
    val renderer = remember { RoadMap(owner, region, approvedMapStyle(lease)) }
    LaunchedEffect(renderer.failed) {
        if (renderer.failed) reportFailure()
    }
    DisposableEffect(renderer) {
        onDispose {
            renderer.dispose()
            detached()
        }
    }

    var drawing by remember(plan) { mutableStateOf<RouteDrawing?>(null) }
    var rejected by remember(plan) { mutableStateOf(false) }
    LaunchedEffect(plan) {
        if (plan != null && !renderer.failed) {
            drawing = withContext(Dispatchers.Default) { region.drawRoute(plan) }
            rejected = drawing == null
        }
    }
    val fix = region.visibleFix(position)
    val tracking = follow && fix != null
    val dark = Color(0xFF0B1320)
    Box(modifier.background(dark)) {
        if (!renderer.failed) {
            AndroidView(
                factory = renderer::create, modifier = Modifier.fillMaxSize(),
                onRelease = { renderer.dispose() },
                update = { renderer.update(drawing, fix, tracking) }
            )
        }
        if (renderer.failed || !renderer.ready || (plan != null && drawing == null)) {
            val message = when {
                renderer.failed && plan != null -> "Offline map unavailable. Follow turn instructions."
                renderer.failed -> "Offline map unavailable"
                rejected -> "Route unavailable in this map edition"
                else -> "Opening offline map…"
            }
            Box(Modifier.fillMaxSize().background(dark), contentAlignment = Alignment.Center) {
                Text(message, color = Color.White, modifier = Modifier.padding(12.dp))
            }
        } else {
            val mode = when {
                tracking -> "Following position"
                plan != null -> "Route overview"
                else -> "Offline roads"
            }
            val location = when {
                position == null -> "Position unavailable"
                fix == null -> "Outside coverage"
                tracking || plan == null -> "Blue dot · Your position"
                else -> "Location available"
            }
            Text("$mode   •   $location", color = Color.White, fontSize = 14.sp,
                modifier = Modifier.background(dark).padding(horizontal = 10.dp, vertical = 4.dp))
        }
        Text(region.attribution, color = Color.White, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomEnd).background(dark).padding(6.dp))
    }
}

// All MapLibre maps in this process use local data. Even an accidental future
// external reference must fail locally, before any request reaches a socket.
internal object LocalMaps : ModuleProviderImpl() {
    override fun createHttpRequest(): HttpRequest = object : HttpRequest {
        override fun executeRequest(
            response: HttpResponder, nativePtr: Long, resource: String?, range: String?,
            tag: String?, modified: String?, offline: Boolean
        ) = response.handleFailure(HttpRequest.PERMANENT_ERROR, "Network maps disabled")
        override fun cancelRequest() = Unit
    }
}

private fun List<Double>.mapBounds() = LatLngBounds.from(this[3], this[2], this[1], this[0])

private class RoadMap(
    private val owner: LifecycleOwner, private val region: Region, private val styleJson: String?
) : DefaultLifecycleObserver, ComponentCallbacks {
    var failed by mutableStateOf(styleJson == null)
        private set
    var ready by mutableStateOf(false)
        private set
    private var view: MapView? = null
    private var map: MapLibreMap? = null
    private var routeSource: GeoJsonSource? = null
    private var fixSource: GeoJsonSource? = null
    private var started = false
    private var resumed = false
    private var drawing: RouteDrawing? = null
    private var position: GeoPoint? = null
    private var following = false
    private val timeout = Runnable { if (!ready && resumed) failed = true }

    private inline fun guarded(work: () -> Unit) {
        try { work() }
        catch (_: RuntimeException) { failed = true }
        catch (_: LinkageError) { failed = true }
    }

    fun create(context: Context): View {
        guarded {
            MapLibre.setModuleProvider(LocalMaps)
            MapLibre.getInstance(context.applicationContext)
            MapLibre.setConnected(false)
            val memory = context.getSystemService(ActivityManager::class.java)
            val small = memory == null || memory.isLowRamDevice ||
                ActivityManager.MemoryInfo().also(memory::getMemoryInfo).totalMem <= (2304L shl 20)
            val options = MapLibreMapOptions.createFromAttributes(context)
                .compassEnabled(false).logoEnabled(false).attributionEnabled(false)
                .textureMode(true).setPrefetchZoomDelta(0).maxZoomPreference(18.0)
            val surface = MapView(context, options)
            view = surface
            surface.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            surface.onCreate(null)
            // The SDK renders on demand. Bound bursts on entry and position changes.
            surface.setMaximumFps(if (small) 18 else 30)
            surface.addOnDidFailLoadingMapListener { if (view === surface) failed = true }
            surface.addOnTileActionListener { op, _, _, _, _, _, source ->
                if (op == TileOperation.Error && source == "region") {
                    surface.post { if (view === surface) failed = true }
                }
            }
            surface.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> guarded { frame() } }
            surface.getMapAsync { controller ->
                if (view === surface) guarded {
                    controller.uiSettings.setAllGesturesEnabled(false)
                    controller.setLatLngBoundsForCameraTarget(region.bounds.mapBounds())
                    if (small) controller.setTileCacheEnabled(false)
                    controller.setStyle(Style.Builder().fromJson(requireNotNull(styleJson))) { style ->
                        if (view === surface) guarded {
                            routeSource = requireNotNull(style.getSourceAs<GeoJsonSource>("route"))
                            fixSource = requireNotNull(style.getSourceAs<GeoJsonSource>("fix"))
                            map = controller
                            render(true, true)
                            ready = true
                            surface.removeCallbacks(timeout)
                        }
                    }
                }
            }
            context.applicationContext.registerComponentCallbacks(this)
            owner.lifecycle.addObserver(this)
        }
        return view ?: View(context)
    }

    fun update(route: RouteDrawing?, fix: GeoPoint?, follow: Boolean) {
        val changed = drawing !== route || following != follow
        val moved = position != fix
        drawing = route
        position = fix
        following = follow
        if (changed || moved) guarded { render(changed, moved) }
    }

    private fun render(changed: Boolean, moved: Boolean) {
        if (changed) routeSource?.setGeoJson(drawing?.data ?: EMPTY_MAP_DATA)
        if (moved) fixSource?.setGeoJson(position?.fixData() ?: EMPTY_MAP_DATA)
        if (changed || following || drawing == null) frame()
    }

    private fun frame() {
        val surface = view ?: return
        val controller = map ?: return
        val size = minOf(surface.width, surface.height)
        if (size < 8) return
        val fix = position
        val bounds = drawing?.bounds ?: region.bounds
        val camera = when {
            following && fix != null -> CameraUpdateFactory.newLatLngZoom(LatLng(fix.lat, fix.lon), 15.5)
            drawing == null -> CameraUpdateFactory.newLatLngZoom(
                fix?.let { LatLng(it.lat, it.lon) } ?: bounds.mapBounds().center, 13.0
            )
            else -> CameraUpdateFactory.newLatLngBounds(bounds.mapBounds(), size / 6)
        }
        controller.moveCamera(camera)
    }

    override fun onStart(owner: LifecycleOwner) = guarded {
        started = true
        view?.onStart()
    }
    override fun onResume(owner: LifecycleOwner) = guarded {
        resumed = true
        view?.onResume()
        if (!ready) view?.postDelayed(timeout, 12_000)
    }
    override fun onPause(owner: LifecycleOwner) = guarded {
        resumed = false
        view?.removeCallbacks(timeout)
        view?.onPause()
    }
    override fun onStop(owner: LifecycleOwner) = guarded {
        started = false
        view?.onStop()
    }
    override fun onDestroy(owner: LifecycleOwner) = dispose()
    @Suppress("OVERRIDE_DEPRECATION") // API 28–33 memory pressure callback.
    override fun onLowMemory() = guarded { view?.onLowMemory() }
    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    fun dispose() {
        val surface = view ?: return
        owner.lifecycle.removeObserver(this)
        surface.context.applicationContext.unregisterComponentCallbacks(this)
        if (resumed) onPause(owner)
        if (started) onStop(owner)
        view = null
        map = null
        routeSource = null
        fixSource = null
        guarded { surface.onDestroy() }
    }
}
