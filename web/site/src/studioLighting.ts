import * as THREE from 'three'

// Bake the light cards once in linear HDR. The BRDF samples the resulting map as the
// camera moves, so the strip reflections slide over the actual panel curvature.
export function studioEnvironment(renderer: THREE.WebGLRenderer, compact: boolean) {
  const room = new THREE.Scene()
  const shell = new THREE.BoxGeometry(2, 2, 2)
  const light = new THREE.ShaderMaterial({
    side: THREE.BackSide,
    depthWrite: false,
    toneMapped: false,
    vertexShader: `
      varying vec3 ray;
      void main() {
        ray = position;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.);
      }`,
    fragmentShader: `
      varying vec3 ray;
      float card(vec2 p, vec2 extent, float feather) {
        vec2 edge = abs(p) - extent;
        return 1. - smoothstep(-feather, feather, max(edge.x, edge.y));
      }
      void main() {
        vec3 d = normalize(ray);
        vec3 cool = vec3(.77, .88, 1.);
        vec3 warm = vec3(1., .95, .89);

        // Dark flags at the horizon separate the floor bounce from the walls.
        vec3 light = mix(vec3(.028, .036, .05), .28 * cool, smoothstep(.02, .52, -d.y));
        light += cool * smoothstep(.0, .22, d.y) * (.5 - .35 * d.y);

        // Main diffuser above the driver side, narrow kicker opposite.
        vec2 roof = d.xz / max(d.y, .001);
        light += warm * 4.25 * card(roof - vec2(-.22, .46), vec2(1.45, .31), .095);
        light += cool * 4.9 * card(roof - vec2(.05, -.77), vec2(1.65, .105), .035);
        light += cool * 1.8 * card(roof + vec2(.25, .26), vec2(1.18, .19), .095);

        // Low side strips pick out the shoulder crease. Uprights catch the bumpers.
        vec2 wall = d.xy / max(abs(d.z), .001);
        light += cool * 2.65 * card(wall - vec2(.18, .31), vec2(1.56, .08), .035);
        light += warm * 1.05 * card(wall + vec2(.3, .28), vec2(1.7, .06), .08);
        vec2 end = d.zy / max(abs(d.x), .001);
        light += warm * 3.6 * card(end - vec2(-.54, .33), vec2(.19, .49), .065);
        light += cool * 4.1 * card(end - vec2(.87, .41), vec2(.1, .53), .04);
        gl_FragColor = vec4(light, 1.);
      }`,
  })
  room.add(new THREE.Mesh(shell, light))
  const pmrem = new THREE.PMREMGenerator(renderer)
  try {
    return pmrem.fromScene(room, 0, 0.1, 3, { size: compact ? 128 : 256 })
  } finally {
    pmrem.dispose()
    shell.dispose()
    light.dispose()
  }
}

export function bodyPaint(compact: boolean) {
  const paint = new THREE.MeshPhysicalMaterial({
    roughness: 0.29,
    metalness: 0.3,
    clearcoat: 1,
    clearcoatRoughness: 0.105,
    ior: 1.5,
  })
  // The GLBs are metre scale without UVs. Vary the metallic base under the smooth
  // clearcoat only when a pixel can resolve a sub-millimetre cluster of flakes.
  if (!compact) {
    paint.onBeforeCompile = (shader) => {
      shader.vertexShader = 'varying vec3 panelPosition;\n' + shader.vertexShader.replace(
        '#include <begin_vertex>', '#include <begin_vertex>\npanelPosition = position;',
      )
      shader.fragmentShader = 'varying vec3 panelPosition;\n' + shader.fragmentShader.replace(
        '#include <roughnessmap_fragment>',
        `#include <roughnessmap_fragment>
        float pixelWidth = max(length(dFdx(panelPosition)), length(dFdy(panelPosition)));
        float detail = 1. - smoothstep(.00025, .00075, pixelWidth);
        if (detail > 0.) {
          vec3 p = fract(floor(panelPosition / .00075) * vec3(.1031, .11369, .13787));
          p += dot(p, p.yzx + 19.19);
          float flake = fract((p.x + p.y) * p.z);
          roughnessFactor += detail * metalness * .15 * (flake - .5);
        }`,
      )
    }
  }
  return paint
}

export function finish(material: THREE.MeshStandardMaterial) {
  switch (material.name) {
    case 'Solar glass':
    case 'Bronze glass':
    case 'Lens cover':
      material.transparent = true
      material.depthWrite = false
      material.side = THREE.DoubleSide
      material.forceSinglePass = true
      if (material.name !== 'Lens cover') {
        material.color.multiplyScalar(0.48)
        material.opacity = material.name === 'Solar glass' ? 0.7 : 0.64
      }
      material.roughness = 0.085
      material.metalness = 0
      break
    case 'Cabin':
    case 'Upholstery':
      // Approximate the light lost through the glass and under the roof.
      material.color.multiplyScalar(0.23)
      material.roughness = 1
      break
    case 'Smoked glass':
      // Early exterior studies have no cabin behind the glazing.
      material.roughness = 0.1
      material.metalness = 0.12
      break
    case 'Rubber':
    case 'Tyre rubber':
    case 'Tyres':
      material.color.set(0x191b1d)
      material.roughness = 0.74
      material.metalness = 0
      break
    case 'Chrome wing':
    case 'Reflector':
      material.roughness = material.name === 'Chrome wing' ? 0.1 : 0.155
      material.metalness = 0.94
      break
    case 'Projector':
    case 'Halogen lens':
      material.roughness = 0.12
      material.metalness = 0.39
      break
  }
}

// The car never leaves the floor. A single ground texture avoids a second
// geometry pass while preserving a hard contact patch under each tyre.
export function floorShadow(car: THREE.Object3D, size: THREE.Vector3, compact: boolean) {
  const canvas = document.createElement('canvas')
  canvas.width = compact ? 256 : 512
  canvas.height = canvas.width / 2
  const ctx = canvas.getContext('2d')!
  const width = size.x * 1.6
  const depth = size.z * 2
  ctx.scale(canvas.width / width, canvas.height / depth)
  ctx.translate(width / 2, depth / 2)
  function shade(x: number, z: number, rx: number, rz: number, opacity: number) {
    ctx.save()
    ctx.translate(x, z)
    ctx.scale(rx, rz)
    const gradient = ctx.createRadialGradient(0, 0, 0, 0, 0, 1)
    gradient.addColorStop(0, 'rgba(0, 0, 0, 1)')
    gradient.addColorStop(0.5, 'rgba(0, 0, 0, .83)')
    gradient.addColorStop(1, 'rgba(0, 0, 0, 0)')
    ctx.fillStyle = gradient
    ctx.globalAlpha = opacity
    ctx.fillRect(-1, -1, 2, 2)
    ctx.restore()
  }
  shade(0, 0, size.x * 0.72, size.z * 0.83, 0.62)
  for (const offset of [-0.26, 0, 0.26]) {
    shade(size.x * offset, 0, size.x * 0.33, size.z * 0.6, 0.96)
  }

  // Measure the four footprint centres after centring the car, so each study
  // keeps its own overhang, track, wheelbase and tread width.
  const patches = Array.from({ length: 4 }, () => new THREE.Box3())
  const point = new THREE.Vector3()
  car.updateMatrixWorld(true)
  car.traverse((mesh) => {
    if (!(mesh instanceof THREE.Mesh) || !['Tyres', 'Rubber', 'Tyre rubber'].includes(mesh.material.name)) return
    const vertices = mesh.geometry.getAttribute('position')
    for (let i = 0; i < vertices.count; i++) {
      point.fromBufferAttribute(vertices, i).applyMatrix4(mesh.matrixWorld)
      if (point.y < 0.018) patches[(point.x > 0 ? 2 : 0) + (point.z > 0 ? 1 : 0)].expandByPoint(point)
    }
  })
  for (const patch of patches) {
    if (patch.isEmpty()) continue
    const { x, z } = patch.getCenter(point)
    const tread = patch.max.z - patch.min.z
    shade(x, z, 0.44, tread + 0.14, 0.95)
    shade(x, z, 0.21, tread * 0.8, 1)
  }
  const map = new THREE.CanvasTexture(canvas)
  const ground = new THREE.Mesh(
    new THREE.PlaneGeometry(width, depth),
    new THREE.MeshBasicMaterial({ map, transparent: true, depthWrite: false, toneMapped: false }),
  )
  ground.rotation.x = -Math.PI / 2
  ground.renderOrder = -1
  return ground
}
