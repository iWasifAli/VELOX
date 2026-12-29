import * as THREE from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { colors } from './catalog'
import { bodyPaint, finish, floorShadow, studioEnvironment } from './studioLighting'

// These GLBs are bundled, untextured PBR meshes. No external texture or decoder service.
export async function createStudio(canvas: HTMLCanvasElement, asset: string, signal: AbortSignal) {
  const bytes = await fetch(import.meta.env.BASE_URL + 'models/' + asset + '.glb', { signal })
  if (!bytes.ok) throw new Error('Missing model')
  const { scene: car } = await new GLTFLoader().parseAsync(await bytes.arrayBuffer(), '')
  signal.throwIfAborted()
  const compact = ((navigator as Navigator & { deviceMemory?: number }).deviceMemory ?? 4) <= 2
  const renderer = new THREE.WebGLRenderer({
    canvas,
    alpha: true,
    antialias: !compact,
    powerPreference: compact ? 'low-power' : 'default',
  })
  const scene = new THREE.Scene()
  const camera = new THREE.PerspectiveCamera(23, 1, 0.1, 55)
  const orbit = new OrbitControls(camera, canvas)
  let frame = 0
  let environment: THREE.WebGLRenderTarget | undefined
  const materials = new Set<THREE.Material>()
  const geometry = new Set<THREE.BufferGeometry>()
  function dispose() {
    signal.removeEventListener('abort', dispose)
    cancelAnimationFrame(frame)
    resize.disconnect()
    document.removeEventListener('visibilitychange', draw)
    orbit.dispose()
    environment?.dispose()
    scene.traverse((o) => {
      if (o instanceof THREE.Mesh) {
        geometry.add(o.geometry)
        materials.add(o.material)
        if (o.material instanceof THREE.MeshBasicMaterial) o.material.map?.dispose()
      }
    })
    geometry.forEach((g) => g.dispose())
    materials.forEach((m) => m.dispose())
    renderer.dispose()
    renderer.forceContextLoss()
  }
  function draw() {
    if (!fit || frame || document.hidden || signal.aborted) return
    frame = requestAnimationFrame(() => {
      frame = 0
      renderer.render(scene, camera)
    })
  }
  let fit = 0
  function reset() {
    orbit.target.set(0, 0.50, 0)
    camera.position.set(-0.67, 0.225, 0.742).normalize().multiplyScalar(fit).add(orbit.target)
    orbit.update()
    draw()
  }
  function layout() {
    const w = canvas.clientWidth,
      h = canvas.clientHeight
    if (!w || !h) return
    camera.aspect = w / h
    camera.updateProjectionMatrix()
    // Supersample fine trim in small previews, then cap total pixels in fullscreen.
    const ratio = compact ? 1.5 : Math.min(2, Math.max(1.5, window.devicePixelRatio))
    const pixelBudget = compact ? 524288 : 3145728
    renderer.setDrawingBufferSize(w, h, Math.min(ratio, Math.sqrt(pixelBudget / (w * h))))
    fit = Math.max(2.8, 6.25 / camera.aspect) / (2 * Math.tan(THREE.MathUtils.degToRad(camera.fov / 2)))
    orbit.minDistance = fit * 0.52
    orbit.maxDistance = fit * 1.8
    reset()
  }
  const resize = new ResizeObserver(layout)
  signal.addEventListener('abort', dispose, { once: true })
  const paint = bodyPaint(compact)
  materials.add(paint)
  try {
    renderer.toneMapping = THREE.ACESFilmicToneMapping
    renderer.toneMappingExposure = 0.79
    environment = studioEnvironment(renderer, compact)
    scene.environment = environment.texture
    scene.environmentIntensity = 0.87
    const key = new THREE.DirectionalLight(0xfff5ee, 1.24)
    key.position.set(-3, 7, 2)
    const rim = new THREE.DirectionalLight(0xafcfff, 1.45)
    rim.position.set(1, 2, -4)
    const bounds = new THREE.Box3().setFromObject(car)
    const center = bounds.getCenter(new THREE.Vector3())
    car.position.set(-center.x, -bounds.min.y, -center.z)
    scene.add(car, key, rim)
    scene.add(floorShadow(car, bounds.getSize(new THREE.Vector3()), compact))
    car.traverse((o) => {
      if (!(o instanceof THREE.Mesh) || !(o.material instanceof THREE.MeshStandardMaterial)) return
      if (o.material.name === 'Paint') {
        materials.add(o.material)
        o.material = paint
      } else {
        finish(o.material)
      }
    })

    orbit.enablePan = false
    orbit.minPolarAngle = 0.26
    orbit.maxPolarAngle = Math.PI * 0.488
    orbit.rotateSpeed = 0.52
    orbit.zoomSpeed = 0.68
    orbit.addEventListener('change', draw)
    resize.observe(canvas)
    document.addEventListener('visibilitychange', draw)
  } catch (error) {
    dispose()
    throw error
  }
  return {
    reset,
    recolor(hex: string) {
      paint.color.set(hex)
      const silver = hex === colors.Silver
      const white = hex === colors.White
      paint.metalness = silver ? 0.66 : white ? 0.12 : 0.32
      paint.roughness = silver ? 0.3 : 0.26
      draw()
    },
    adjust(key: string) {
      if (key === 'Home') {
        reset()
        return
      }
      const direction = new THREE.Spherical().setFromVector3(camera.position.clone().sub(orbit.target))
      if (key === 'ArrowLeft') direction.theta -= 0.2
      else if (key === 'ArrowRight') direction.theta += 0.2
      else if (key === 'ArrowUp') direction.phi -= 0.1
      else if (key === 'ArrowDown') direction.phi += 0.1
      else if (key === '+' || key === '=') direction.radius *= 0.9
      else if (key === '-') direction.radius *= 1.1
      camera.position.setFromSpherical(direction).add(orbit.target)
      orbit.update()
    },
  }
}
