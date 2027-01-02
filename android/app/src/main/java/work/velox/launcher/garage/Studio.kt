package work.velox.launcher.garage

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.*
import com.google.android.filament.gltfio.*
import work.velox.launcher.OpeningLight
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

private data class Frame(
    val paint: Paint, val finish: PaintFinish = PaintFinish.Original,
    val wheels: WheelFinish = WheelFinish.Original, val yaw: Double = -.735, val tilt: Double = .22,
    val zoom: Double = 1.0, val bright: Boolean = true, val plate: NumberPlate? = null,
    val speedMps: Float? = null, val opening: State<Float>? = null
)

@Composable
fun Studio(
    model: Preview, car: Choice, modifier: Modifier, onFailure: () -> Unit = {}, still: () -> Unit
) {
    var angle by remember { mutableStateOf(Frame(car.paint, car.finish, car.wheels)) }
    // Coalesce rapid typing. Orbit and paint changes keep the same plate texture.
    var plate by remember { mutableStateOf(car.plate) }
    LaunchedEffect(car.plate) {
        if (car.plate != null) delay(180)
        plate = car.plate
    }
    var failed by remember { mutableStateOf(false) }
    val reportFailure by rememberUpdatedState(onFailure)
    if (failed) {
        Text("3D unavailable on this panel. The reference image is still available.")
        TextButton(onClick = still) { Text("Show image") }
        return
    }
    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                StudioTexture(ctx, model.asset, car.series.make, car.emblem) {
                    if (!failed) {
                        failed = true
                        reportFailure()
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { it.update(angle.copy(paint = car.paint, finish = car.finish, wheels = car.wheels, plate = plate)) }
        )
        TextBadge(car)
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectTransformGestures { _, pan, scale, _ ->
                angle = angle.copy(
                    yaw = angle.yaw - pan.x * 5.0 / size.width.coerceAtLeast(1),
                    tilt = (angle.tilt + pan.y * 2.0 / size.height.coerceAtLeast(1)).coerceIn(.04, 1.43),
                    zoom = (angle.zoom * scale).coerceIn(.65, 2.4)
                )
            }
        })
    }
    Text("Drag to orbit · Pinch to zoom")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { angle = Frame(car.paint, car.finish, car.wheels) }) { Text("Reset view") }
        TextButton(onClick = { angle = angle.copy(bright = !angle.bright) }) {
            Text(if (angle.bright) "Soft light" else "Bright light")
        }
    }
}

internal fun Context.homeResourcesAvailable(): Boolean = try {
    val manager = getSystemService(ActivityManager::class.java)
    val power = getSystemService(PowerManager::class.java)
    val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    val thermal = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
    manager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000 &&
        permitRendering(info.lowMemory, power.isPowerSaveMode, thermal, ValueAnimator.areAnimatorsEnabled())
} catch (_: RuntimeException) { false }

// A visible frame can lack calibration if its model changed. Publish only the
// immutable lens data returned by mesh verification, never the renderer.
internal class HomeSurface(val optics: HomeOptics?)

// Home has no gesture layer. Show the reference until a frame has reached the texture.
@Composable
internal fun HomeStudio(
    model: Preview, car: Choice, speedMps: Float?, opening: OpeningLight? = null,
    onFailure: () -> Unit = {}, ready: (HomeSurface?) -> Unit
) {
    // Remember completion even if the opening ends before the first texture arrives.
    var settled by remember { mutableStateOf<State<Float>?>(null) }
    if (opening != null && settled == null) SideEffect { settled = mutableFloatStateOf(1f) }
    val clock = opening?.fraction ?: settled
    val onReady by rememberUpdatedState(ready)
    val reportFailure by rememberUpdatedState(onFailure)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (lifecycle != Lifecycle.State.RESUMED || !LocalWindowInfo.current.isWindowFocused) return
    val app = LocalContext.current.applicationContext
    var failed by remember { mutableStateOf(false) }
    if (failed) return
    val allowed by produceState(false, app) {
        delay(350) // Let the editor release its renderer before opening a new surface.
        while (isActive) {
            value = withContext(Dispatchers.IO) { app.homeResourcesAvailable() }
            delay(if (value) 1000L else 5000L)
        }
    }
    if (!allowed) return
    DisposableEffect(Unit) { onDispose { onReady(null) } }
    AndroidView(
        factory = { context ->
            StudioTexture(context, model.asset, car.series.make, car.emblem, presented = { onReady(it) }) {
                if (!failed) {
                    failed = true
                    reportFailure()
                }
            }.apply {
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isFocusable = false
                isClickable = false
                isLongClickable = false
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = {
            it.update(Frame(car.paint, car.finish, car.wheels, plate = car.plate, speedMps = speedMps, opening = clock))
        }
    )
}

// One worker owns the engine and surface. Coalesce touch input and never redraw an unchanged car.
// Constructed only by AndroidView. The XML layout editor never inflates this texture.
@android.annotation.SuppressLint("ViewConstructor")
private class StudioTexture(
    context: Context, private val asset: String, private val make: String,
    private val emblem: VehicleEmblem?, private val presented: ((HomeSurface?) -> Unit)? = null,
    private val unavailable: () -> Unit
) : TextureView(context), TextureView.SurfaceTextureListener {
    private val manager = context.getSystemService(ActivityManager::class.java)
    private val tier = renderTier(manager.isLowRamDevice,
        ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem / (1024 * 1024))
    private var shown = false
    private var session: Session? = null
    private var frame = Frame(Paint.White)

    init {
        if (presented != null) isOpaque = false
        surfaceTextureListener = this
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isHardwareAccelerated) post { unavailable() }
    }

    fun update(next: Frame) {
        if (frame != next) {
            frame = next
            session?.request()
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        session = Session(texture).also { it.resize(width, height) }
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        session?.resize(width, height)
    }
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (!shown) session?.surface?.let {
            shown = true
            presented?.invoke(it)
        }
    }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val active = session ?: return true
        session = null
        active.release()
        if (shown) presented?.invoke(null)
        shown = false
        return false // The worker releases the texture after it has drained the engine.
    }

    private inner class Session(private val texture: SurfaceTexture) {
        private val worker = HandlerThread("Garage preview").apply { start() }
        private val handler = Handler(worker.looper)
        private var studio: RendererSession? = null
        private val scheduled = AtomicBoolean(false)
        @Volatile private var lastDrawMs = 0L
        private var skipped = 0
        private val motion = if (presented == null) null else HomeMotion()
        @Volatile var surface: HomeSurface? = null
            private set
        @Volatile private var closed = false
        @Volatile private var latest = frame
        @Volatile private var dimensions = 1 to 1

        private val draw = object : Runnable {
            override fun run() {
                lastDrawMs = SystemClock.uptimeMillis()
                scheduled.set(false)
                if (closed) return
                try {
                    val (w, h) = dimensions
                    if (studio == null) {
                        check(manager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000)
                        check(!ActivityManager.MemoryInfo().also(manager::getMemoryInfo).lowMemory)
                        val bytes = context.assets.open("garage/models/$asset.glb").use { it.readBytes() }
                        if (closed) return
                        Gltfio.init()
                        val mesh = prepareMesh(asset, bytes)
                        val badge = context.brandBadgeModel(asset, make, emblem)
                        if (closed) return
                        studio = preparePreview { resources ->
                            val engine = resources.own(Engine.create(Engine.Backend.OPENGL)) { it.destroy() }
                            RendererSession(engine, resources, home = motion != null) {
                                context.plateModel(asset, it)
                            }.also { it.load(texture, mesh, badge) }
                        }
                        if (motion != null) surface = HomeSurface(mesh.optics)
                    }
                    if (closed) return
                    val active = checkNotNull(studio)
                    val input = latest
                    val animate = motion?.advance(SystemClock.elapsedRealtime(),
                        input.speedMps.takeIf { active.canRoll }, input.opening?.value) == true
                    val yaw = motion?.let { tier.yaw(it.elapsedMs) }
                    val next = if (yaw == null || yaw == input.yaw) input else input.copy(yaw = yaw)
                    if (!active.render(w, h, next, motion)) {
                        if (++skipped < 5) requestFrame() else fail()
                    } else {
                        skipped = 0
                        if (animate) requestFrame()
                    }
                } catch (_: Exception) {
                    fail()
                } catch (_: LinkageError) {
                    fail()
                } catch (_: OutOfMemoryError) {
                    fail()
                }
            }
        }

        fun resize(w: Int, h: Int) {
            val scale = min(1f, tier.longEdge.toFloat() / max(w, h).coerceAtLeast(1))
            dimensions = max(1, (w * scale).toInt()) to max(1, (h * scale).toInt())
            texture.setDefaultBufferSize(dimensions.first, dimensions.second)
            request()
        }
        fun request() {
            latest = frame
            requestFrame()
        }
        private fun requestFrame() {
            val delay = if (presented != null) tier.intervalMs else if (tier == RenderTier.Compact) 50L else 24L
            if (!closed && scheduled.compareAndSet(false, true)) handler.postAtTime(draw, lastDrawMs + delay)
        }
        private fun fail() {
            closed = true
            post { if (session === this) unavailable() }
        }
        fun release() {
            closed = true
            handler.removeCallbacks(draw)
            handler.post {
                val active = studio
                studio = null
                releasePreviewPart { active?.close() }
                releasePreviewPart { texture.release() }
                releasePreviewPart { worker.quitSafely() }
            }
        }
    }
}

private class RendererSession(
    private val engine: Engine, private val cleanup: PreviewResources, private val home: Boolean,
    private val plateModel: (NumberPlate) -> java.nio.ByteBuffer
) {
    // Register every resource as it is created. Reverse order keeps dependent
    // objects alive until all consumers have been destroyed.
    private val entities = EntityManager.get()
    private val eye = cleanup.own(entities.create()) { entities.destroy(it) }
    private val sun = cleanup.own(entities.create()) { entities.destroy(it) }
    private val camera = cleanup.own(engine.createCamera(eye)) { engine.destroyCameraComponent(eye) }
    private val sky = cleanup.own(
        IndirectLight.Builder().irradiance(1, floatArrayOf(.83f, .88f, 1f))
            .intensity(32_000f).build(engine)
    ) { engine.destroyIndirectLight(it) }
    private val scene = cleanup.own(engine.createScene()) { engine.destroyScene(it) }
    private val view = cleanup.own(engine.createView()) { engine.destroyView(it) }
    private val renderer = cleanup.own(engine.createRenderer()) { engine.destroyRenderer(it) }
    private val shaders = cleanup.own(UbershaderProvider(engine)) { it.destroy() }
        .also { cleanup.defer(it::destroyMaterials) }
    private val loader = cleanup.own(AssetLoader(engine, shaders, entities)) { it.destroy() }
    private val resources = cleanup.own(ResourceLoader(engine)) { it.destroy() }
    private lateinit var asset: FilamentAsset
    private lateinit var swap: SwapChain
    private var paint: MaterialInstance? = null

    private var wheelFaces: List<MaterialInstance> = emptyList()
    private var originalBody: SurfaceValues? = null
    private var originalWheel: SurfaceValues? = null
    private var applied: Frame? = null
    private var wheels = emptyList<Pair<Int, WheelPose>>()
    val canRoll get() = wheels.isNotEmpty()
    private var travelled = 0.0
    private var turns = 0f
    private var optics: HomeOptics? = null
    private var lamps = IntArray(0)
    private var lampPower = 0f
    private var lastWidth = 0
    private var lastHeight = 0

    private var plateParts: PreviewResources? = null

    private fun attach(parts: PreviewResources, mesh: java.nio.ByteBuffer) {
        val faces = parts.own(checkNotNull(loader.createAsset(mesh))) { loader.destroyAsset(it) }
        check(faces.resourceUris.isEmpty())
        resources.loadResources(faces)
        faces.releaseSourceData()
        parts.defer { scene.removeEntities(faces.entities) }
        scene.addEntities(faces.entities)
    }

    private fun updatePlate(plate: NumberPlate?) {
        if (plate == applied?.plate) return
        plateParts?.close()
        plateParts = null
        if (plate == null) return
        plateParts = preparePreview { parts ->
            attach(parts, plateModel(plate))
            parts
        }
    }

    fun load(texture: SurfaceTexture, model: StudioMesh, badge: java.nio.ByteBuffer?) {
        cleanup.defer { plateParts?.close() }
        val car = cleanup.own(checkNotNull(loader.createAsset(model.buffer))) { loader.destroyAsset(it) }
        originalBody = model.paint
        originalWheel = model.wheel
        asset = car
        check(car.resourceUris.isEmpty())
        resources.loadResources(car)
        paint = car.instance.materialInstances.firstOrNull { it.name == "Paint" }
        check(paint?.material?.hasParameter("baseColorFactor") == true)
        wheelFaces = car.instance.materialInstances.filter { it.name == WHEEL_SURFACE }
        if (home && model.wheelHubs.size == 4) {
            optics = model.optics
            val rolling = model.wheelHubs.mapNotNull { hub ->
                val entity = car.getFirstEntityByName(hub.name)
                if (entity == 0 || !engine.transformManager.hasComponent(entity) ||
                    !hub.radius.isFinite() || hub.radius <= 0f) null
                else entity to WheelPose(hub.x, hub.y, hub.radius)
            }
            if (rolling.size == 4) wheels = rolling
        }
        car.releaseSourceData()
        cleanup.defer { scene.removeEntities(car.entities) }
        scene.addEntities(car.entities)
        // One emblem per session. Plate edits and wheel transforms never replace these emblems.
        if (badge != null) attach(cleanup, badge)
        cleanup.defer { engine.destroyEntity(sun) }
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1f, .95f, .89f).direction(.48f, -1f, -.32f).intensity(95_000f).build(engine, sun)
        scene.addEntity(sun)
        if (home) {
            // Cool rim light along the far shoulder, separate from the warm key.
            val rim = cleanup.own(entities.create()) { entities.destroy(it) }
            cleanup.defer { engine.destroyEntity(rim) }
            LightManager.Builder(LightManager.Type.POINT)
                .position(1.5f, 2.8f, -2.7f).color(.27f, .67f, 1f)
                .intensity(1_200_000f).falloff(8f).build(engine, rim)
            scene.addEntity(rim)
            view.blendMode = View.BlendMode.TRANSLUCENT
            view.antiAliasing = View.AntiAliasing.FXAA
        }
        scene.indirectLight = sky
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = if (home) FloatArray(4) else floatArrayOf(.012f, .019f, .032f, 1f)
        }
        view.scene = scene
        view.camera = camera
        val surface = cleanup.own(Surface(texture)) { it.release() }
        cleanup.defer { engine.flushAndWait() }
        val flags = if (home) SwapChainFlags.CONFIG_TRANSPARENT else SwapChainFlags.CONFIG_DEFAULT
        swap = cleanup.own(engine.createSwapChain(surface, flags)) { engine.destroySwapChain(it) }
    }

    private fun MaterialInstance.tint(rgb: Int) {
        check(material.hasParameter("baseColorFactor"))
        setParameter("baseColorFactor", Colors.RgbaType.SRGB,
            ((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f, 1f)
    }

    private fun MaterialInstance.finish(metallic: Float, roughness: Float) {
        check(material.hasParameter("metallicFactor") && material.hasParameter("roughnessFactor"))
        setParameter("metallicFactor", metallic)
        setParameter("roughnessFactor", roughness)
    }

    private fun applyFinish(frame: Frame) {
        val previous = applied
        val body = checkNotNull(paint)
        if (frame.paint != previous?.paint) body.tint(frame.paint.rgb)
        if (frame.finish != (previous?.finish ?: PaintFinish.Original)) {
            val original = checkNotNull(originalBody)
            val finish = frame.finish
            body.finish(finish.metallic ?: original.metallic, finish.roughness ?: original.roughness)
            if (original.coat != null && body.material.hasParameter("clearCoatFactor")) {
                body.setParameter("clearCoatFactor", finish.coat ?: original.coat)
            }
        }
        if (frame.wheels != (previous?.wheels ?: WheelFinish.Original)) {
            check(wheelFaces.isNotEmpty())
            val original = checkNotNull(originalWheel)
            val finish = frame.wheels
            for (faces in wheelFaces) {
                faces.finish(finish.metallic ?: original.metallic, finish.roughness ?: original.roughness)
                if (finish.rgb != null) faces.tint(finish.rgb)
                else {
                    val c = original.color // glTF base color factors are already linear.
                    faces.setParameter("baseColorFactor", c[0], c[1], c[2], c[3])
                }
            }
        }
        applied = frame
    }

    private fun aimCamera(w: Int, h: Int, frame: Frame) {
        val bounds = asset.boundingBox
        val (x, y, z) = bounds.center.map { it.toDouble() }
        val extent = bounds.halfExtent.max().toDouble()
        val aspect = w.toDouble() / h
        val fov = 24.0
        // Clear the tallest body at the widest point of the Home camera settle.
        val distance = 1.25 * extent / (tan(Math.toRadians(fov * .5)) * min(aspect, 1.8) * frame.zoom)
        val horizontal = distance * cos(frame.tilt)
        view.viewport = Viewport(0, 0, w, h)
        camera.setProjection(fov, aspect, .04, 100.0, Camera.Fov.VERTICAL)
        camera.lookAt(x + horizontal * sin(frame.yaw), y + distance * sin(frame.tilt),
            z + horizontal * cos(frame.yaw), x, y, z, 0.0, 1.0, 0.0)
        camera.setExposure(if (frame.bright) 14f else 19f, 1f / 125f, 100f)
    }

    // Some GLBs share front and rear lens materials. Light only the two front housings.
    private fun headlights(power: Float) {
        val lens = optics ?: return
        if (power == lampPower) return
        if (lamps.isEmpty()) lamps = IntArray(2) { side ->
            val id = cleanup.own(entities.create()) { entities.destroy(it) }
            cleanup.defer { engine.destroyEntity(id) }
            val z = (lens.z + .04f) * if (side == 0) 1f else -1f
            LightManager.Builder(LightManager.Type.POINT)
                .position(lens.x - .11f, lens.y + .015f, z).color(.70f, .88f, 1f)
                .falloff(.30f).build(engine, id)
            id
        }
        for (id in lamps) {
            if (power == 0f) scene.removeEntity(id)
            else {
                val lights = engine.lightManager
                lights.setIntensity(lights.getInstance(id), 180_000f * power)
                if (lampPower == 0f) scene.addEntity(id)
            }
        }
        lampPower = power
    }

    fun render(w: Int, h: Int, frame: Frame, motion: HomeMotion?): Boolean {
        if (lastWidth != w || lastHeight != h || frame != applied) {
            aimCamera(w, h, frame)
            lastWidth = w
            lastHeight = h
            updatePlate(frame.plate)
            applyFinish(frame)
        }
        if (motion != null) headlights(motion.lampPower)
        if (motion != null && (motion.metres != travelled || motion.turns != turns)) {
            val transforms = engine.transformManager
            // Plate replacements can move component indices, so retain entity IDs only.
            for ((entity, pose) in wheels) {
                transforms.setTransform(transforms.getInstance(entity), pose.transform(motion.metres, motion.turns))
            }
            travelled = motion.metres
            turns = motion.turns
        }
        if (!renderer.beginFrame(swap, System.nanoTime())) return false
        try { renderer.render(view) } finally { renderer.endFrame() }
        return true
    }

    fun close() = cleanup.close()
}
