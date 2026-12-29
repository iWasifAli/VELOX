import * as THREE from 'three'
import placements from '../../../assets/vehicles/plates.json'
import { emptyPlate, motifPath, plateLayout, validPlate, type Plate } from './numberPlate'

type Mount = typeof placements.sedan.front

// The supplied centers include bumper clearance, in the same local axes as the GLB.
// Orient before parenting so the car's translation never changes which way the text faces.
export function plateFace(mount: Mount, material: THREE.MeshBasicMaterial) {
  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(mount.width, mount.height), material)
  mesh.position.fromArray(mount.center)
  mesh.lookAt(mesh.position.clone().add(new THREE.Vector3().fromArray(mount.normal)))
  return mesh
}

function platePair(car: THREE.Object3D, mounts: typeof placements.sedan) {
  const canvas = document.createElement('canvas')
  canvas.width = 512
  canvas.height = 170
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  const material = new THREE.MeshBasicMaterial({ map: texture, toneMapped: false })
  const front = plateFace(mounts.front, material)
  const rear = plateFace(mounts.rear, material)
  car.add(front, rear)
  const { width, height } = canvas
  return {
    draw({ value, style }: Plate) {
      const layout = plateLayout(style)
      ctx.fillStyle = style.ink
      ctx.fillRect(0, 0, width, height)
      ctx.fillStyle = style.paper
      ctx.fillRect(6, 6, width - 12, height - 12)
      const motif = motifPath(style.motif)
      if (motif) {
        ctx.fillStyle = style.accent
        ctx.fill(new Path2D(motif), 'evenodd')
      }
      ctx.fillStyle = style.ink
      ctx.textAlign = 'center'
      ctx.font = 'bold ' + layout.size + 'px sans-serif'
      ctx.fillText(value, layout.center, layout.baseline, layout.width)
      if (style.label) {
        ctx.font = 'bold 36px sans-serif'
        ctx.fillText(style.label, layout.center, 154, layout.width)
      }
      texture.needsUpdate = true
    },
    clear() {
      car.remove(front, rear)
      front.geometry.dispose()
      rear.geometry.dispose()
      material.dispose()
      texture.dispose()
      canvas.width = 0
    },
  }
}

// A single small canvas feeds both faces. No textures or meshes until a valid entry.
export function studioPlates(car: THREE.Object3D, asset: string) {
  const mounts = placements[asset as keyof typeof placements]
  let pair: ReturnType<typeof platePair>
  return (plate: Plate = emptyPlate) => {
    if (!mounts || !validPlate(plate.value)) {
      pair?.clear()
      pair = undefined
      return
    }
    pair ??= platePair(car, mounts)
    pair?.draw(plate)
  }
}
