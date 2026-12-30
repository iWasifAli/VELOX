import * as THREE from 'three'
import mounts from '../../../assets/vehicles/badges.json'

// Artwork already contains the intended padding and chrome shading. Both
// outward-facing planes share one texture, with no backing or inward face.
export function studioBadges(car: THREE.Object3D, asset: string, redraw: () => void) {
  const pair = mounts[asset as keyof typeof mounts]
  let pending: HTMLImageElement | undefined
  let remove: (() => void) | undefined

  return (source?: string) => {
    if (pending) pending.onload = null
    pending = undefined
    if (remove) {
      remove()
      remove = undefined
      redraw()
    }
    if (!source || !pair?.front || !pair.rear) return
    const mark = new Image()
    pending = mark
    mark.onload = () => {
      if (pending !== mark || !mark.naturalWidth || !mark.naturalHeight) return
      pending = undefined
      mark.onload = null
      const texture = new THREE.Texture(mark)
      texture.colorSpace = THREE.SRGBColorSpace
      texture.needsUpdate = true
      const material = new THREE.MeshBasicMaterial({
        map: texture, transparent: true, depthWrite: false, toneMapped: false,
      })
      const geometry = new THREE.PlaneGeometry(pair.front.width, pair.front.height)
      const badges = [pair.front, pair.rear].map(mount => {
        const badge = new THREE.Mesh(geometry, material)
        badge.position.fromArray(mount.center)
        badge.lookAt(badge.position.clone().add(new THREE.Vector3().fromArray(mount.normal)))
        return badge
      })
      car.add(...badges)
      remove = () => {
        car.remove(...badges)
        geometry.dispose()
        material.dispose()
        texture.dispose()
      }
      redraw()
    }
    mark.src = source
  }
}
