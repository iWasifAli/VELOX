import { Mesh, MeshStandardMaterial, type MeshPhysicalMaterial, type Object3D } from 'three'
import { colors, type Selection } from './catalog'

// Exact GLBs and runs of indices shared with the Android garage. Positive runs are
// wheel faces. Negative runs are trim or lights that keep their original material.
const reviewed = new Map<string, [string, number[]]>([
  ['civic-x', ['190c89c178b72b9653bc355e10948b7913000d5c78b2921658a2d7a70271375b', [23760, -5952]]],
  ['corolla-2011', ['8774d7f674e1cb4350d7baada30ee5c98d9bcaeb529bea7b7ced9c9a14cabf26', [15408, -600, 15408, -600]]],
  ['coupe', ['31a6c6a5951b0c9521c1347efc1e20ee4df043996f3955f8110d059d902cfd85', [8208, -3564]]],
  ['cultus-2007', ['603470c53ef4908682073937ae0f6cdb4f1386737c3bc52edb3951ebd91f6f74', [-5292, 16992]]],
  ['hatchback', ['3b76af3cb22bce391f713c1b447c318c074427419fb77a4fb1b6ed9a6ce195cc', [8208, -3564]]],
  ['pickup', ['5e68c8e46ec206fa3b7a3b444d044f4f98875502e7641e7e4b9131f37df34207', [4320, -240, 4320, -5004]]],
  ['sedan', ['1010a8c219f810c4ee293e40639aacce46a4a03bee958e15657a2a5c91b62ef0', [8208, -3564]]],
  ['suv', ['f641bc0091bbd882d55055b10ca157186f4781cc44139c7e3473be3281da458b', [4320, -240, 4320, -6204]]],
  ['van', ['392d5a3f2388094f19f608ea406b3f1ef2aca4a23760510d52f9292a9a3cd2d6', [8208, -3564]]],
  ['wagon', ['078ee3ae4c8ed62fd13e307ec430bdc3bfc5ea8adf9e861b8940bd9f33c97d66', [8208, -4764]]],
])

export async function reviewedRuns(asset: string, buffer: ArrayBuffer) {
  const review = reviewed.get(asset)
  if (!review || !globalThis.crypto?.subtle) return
  try {
    const hash = await crypto.subtle.digest('SHA-256', buffer)
    const hex = Array.from(new Uint8Array(hash), n => n.toString(16).padStart(2, '0')).join('')
    if (review[0] === hex) return review[1]
  } catch {
    // Keep the original material if this browser cannot verify the mesh.
  }
}

type Wheels = [MeshStandardMaterial, MeshStandardMaterial]

export function splitWheels(car: Object3D, runs?: readonly number[]): Wheels | undefined {
  if (!runs) return
  const targets: Mesh[] = []
  car.traverse(mesh => {
    if (mesh instanceof Mesh && mesh.material instanceof MeshStandardMaterial &&
        ['Wheel covers', 'Machined aluminium'].includes(mesh.material.name)) targets.push(mesh)
  })
  if (targets.length !== 1) return
  const mesh = targets[0]
  const geometry = mesh.geometry
  const trim = mesh.material
  if (!(trim instanceof MeshStandardMaterial) || geometry.groups.length ||
      geometry.index?.count !== runs.reduce((n, run) => n + Math.abs(run), 0)) return

  // Three.js can reuse one existing index buffer with separate draw groups.
  const wheels: Wheels = [trim, trim.clone()]
  let start = 0
  for (const run of runs) {
    geometry.addGroup(start, Math.abs(run), run > 0 ? 1 : 0)
    start += Math.abs(run)
  }
  mesh.material = wheels
  return wheels
}

const bodies = {
  Gloss: [0.36, 0.15, 1],
  Satin: [0.28, 0.43, 0.15],
  Matte: [0.09, 0.77, 0],
}

export function paintBody(body: MeshPhysicalMaterial, color: Selection['paint'], finish: Selection['finish']) {
  body.color.set(colors[color])
  if (finish === 'Original') {
    body.metalness = color === 'Silver' ? 0.66 : color === 'White' ? 0.12 : 0.32
    body.roughness = color === 'Silver' ? 0.3 : 0.26
    body.clearcoat = 1
  } else {
    const [metalness, roughness, coat] = bodies[finish]
    body.metalness = metalness
    body.roughness = roughness
    body.clearcoat = coat
  }
}

const metals = {
  Bright: [0xe4e8ed, 0.74, 0.17],
  Graphite: [0x525966, 0.61, 0.39],
  Bronze: [0xbe8853, 0.65, 0.32],
}

export function paintWheels([trim, faces]: Wheels, finish: Selection['wheels']) {
  if (finish === 'Original') {
    faces.color.copy(trim.color)
    faces.metalness = trim.metalness
    faces.roughness = trim.roughness
  } else {
    const [color, metalness, roughness] = metals[finish]
    faces.color.setHex(color)
    faces.metalness = metalness
    faces.roughness = roughness
  }
}
