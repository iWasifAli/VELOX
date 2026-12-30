import * as THREE from 'three'
import placements from '../../../assets/vehicles/plates.json'
import { emptyPlate, plateBackground, plateLayout, validPlate, type Plate } from './numberPlate'

type Mount = typeof placements.sedan.front

// The supplied centers include bumper clearance, in the same local axes as the GLB.
// Orient before parenting so the car's translation never changes which way the text faces.
export function plateFace(mount: Mount, material: THREE.MeshBasicMaterial) {
  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(mount.width, mount.height), material)
  mesh.position.fromArray(mount.center)
  mesh.lookAt(mesh.position.clone().add(new THREE.Vector3().fromArray(mount.normal)))
  return mesh
}

function platePair(car: THREE.Object3D, mounts: typeof placements.sedan, repaint: () => void) {
  const canvas = document.createElement('canvas')
  canvas.width = 512
  canvas.height = 170
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  const material = new THREE.MeshBasicMaterial({ map: texture, toneMapped: false, alphaTest: 0.45 })
  const front = plateFace(mounts.front, material)
  const rear = plateFace(mounts.rear, material)
  car.add(front, rear)
  let image: HTMLImageElement | undefined
  let current: Plate
  function paint() {
    if (!ctx || !image?.naturalWidth) return
    const { x, y, sx, sy, glyphs, layers } = plateLayout(current)
    ctx.clearRect(0, 0, canvas.width, canvas.height)
    ctx.drawImage(image, 0, 0, canvas.width, canvas.height)
    ctx.lineJoin = 'round'
    ctx.lineCap = 'square'
    for (const { offset, weight, color } of layers) {
      ctx.save()
      ctx.translate(x, y + offset)
      ctx.scale(sx, sy)
      ctx.strokeStyle = color
      ctx.lineWidth = weight
      for (const glyph of glyphs) {
        ctx.save()
        ctx.translate(glyph.x, 0)
        ctx.stroke(new Path2D(glyph.path))
        ctx.restore()
      }
      ctx.restore()
    }
    texture.needsUpdate = true
    front.visible = rear.visible = true
    repaint()
  }
  return {
    draw(next: Plate) {
      if (image && current.style.id === next.style.id) {
        current = next
        paint()
        return
      }
      current = next
      if (image) image.onload = null
      front.visible = rear.visible = false
      image = new Image()
      image.onload = paint
      image.src = plateBackground(next.style)
    },
    clear() {
      if (image) image.onload = null
      image = undefined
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
export function studioPlates(car: THREE.Object3D, asset: string, repaint: () => void) {
  const mounts = placements[asset as keyof typeof placements]
  let pair: ReturnType<typeof platePair>
  return (plate: Plate = emptyPlate) => {
    if (!mounts || !validPlate(plate.value)) {
      pair?.clear()
      pair = undefined
      return
    }
    pair ??= platePair(car, mounts, repaint)
    pair?.draw(plate)
  }
}
