import { readdirSync } from 'node:fs'
import { describe, expect, it, vi } from 'vitest'
import { Group, Mesh, MeshBasicMaterial, Vector3 } from 'three'
import placements from '../../../assets/vehicles/plates.json'
import { emptyPlate, plateBackground, plateLayout, plateStyles, upperPlate, validPlate } from './numberPlate'
import { plateFace, studioPlates } from './studioPlates'

describe('private number plates', () => {
  it('accepts ASCII groups and keeps the twelve-character boundary exact', () => {
    expect(upperPlate('az1-s2 3')).toBe('AZ1-S2 3')
    for (const value of ['A', '0', 'Z9-2', 'A B-C', 'AB-123 XY-90']) {
      expect(validPlate(value), value).toBe(true)
    }
    for (const value of [
      '', ' 1', '-1', 'A ', 'A-', '0--2', 'A  B', '1 -B', 'A- 2', 'A_1', '2.3',
      'AB-123 XY-901', 'A\n', 'A\tB', 'A\u202e9', 'ß', 'K', '۳', '🚙', 'Ｖ',
    ]) {
      expect(validPlate(upperPlate(value)), value).toBe(false)
    }
  })

  it('reuses a single texture while editing and releases both faces on clear', () => {
    const ctx = { save: vi.fn(), restore: vi.fn(), clearRect: vi.fn(), translate: vi.fn(),
      scale: vi.fn(), stroke: vi.fn(), drawImage: vi.fn() }
    const canvas = { getContext: () => ctx, width: 0 }
    const createElement = vi.fn(() => canvas)
    const repaint = vi.fn()
    const images: HTMLImageElement[] = []
    vi.stubGlobal('document', { createElement })
    vi.stubGlobal('Image', class {
      naturalWidth = 0
      constructor() { images.push(this as unknown as HTMLImageElement) }
    })
    vi.stubGlobal('Path2D', class { constructor(public path: string) {} })
    try {
      const car = new Group()
      const update = studioPlates(car, 'civic-x', repaint)
      update({ ...emptyPlate, value: 'A-' })
      expect(createElement).not.toHaveBeenCalled()
      update({ ...emptyPlate, value: 'A-11' })
      const [front, rear] = car.children as Mesh[]
      expect(front.material).toBe(rear.material)
      const map = (front.material as MeshBasicMaterial).map!
      const dispose = vi.spyOn(map, 'dispose')
      expect(front.visible).toBe(false)
      update({ value: 'AK-12', style: plateStyles[1] })
      expect(images[0].onload).toBeNull()
      expect(new Set(plateStyles.map(plateBackground)).size).toBe(10)
      for (const style of plateStyles) {
        ctx.stroke.mockClear()
        update({ value: 'A-12', style })
        const img = images.at(-1)!
        expect(img.src).toMatch(/\.png/)
        Object.assign(img, { naturalWidth: 768 })
        img.onload!(new Event('load'))
        expect(ctx.stroke).toHaveBeenCalledTimes(12)
        expect(front.visible && rear.visible).toBe(true)
        const layout = plateLayout({ value: 'AB-123 XY-90', style })
        expect(layout.glyphs).toHaveLength(11)
        expect(layout.x).toBeGreaterThan(30)
        expect(layout.y).toBeGreaterThan(18)
      }
      expect(repaint).toHaveBeenCalledTimes(plateStyles.length)
      expect(createElement).toHaveBeenCalledTimes(1)
      expect(car.children).toHaveLength(2)
      update()
      expect(dispose).toHaveBeenCalledOnce()
      expect(car.children).toHaveLength(0)
      expect(canvas.width).toBe(0)
      expect(images.at(-1)?.onload).toBeNull()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('has two upright, outward-facing mounts for every bundled model', () => {
    const assets = readdirSync('public/models').filter(file => file.endsWith('.glb'))
    expect(assets.length).toBeGreaterThanOrEqual(9)
    const shared = new MeshBasicMaterial()
    for (const file of assets) {
      const mounts = placements[file.slice(0, -4) as keyof typeof placements]
      expect(mounts, file).toBeDefined()
      for (const side of ['front', 'rear'] as const) {
        const mount = mounts[side]
        const face = plateFace(mount, shared)
        expect(face.position.toArray()).toEqual(mount.center)
        expect(face.geometry.parameters.width).toBe(mount.width)
        expect(face.geometry.parameters.height).toBe(mount.height)
        const direction = face.getWorldDirection(new Vector3())
        expect(direction.dot(new Vector3().fromArray(mount.normal))).toBeCloseTo(1)
        expect(Math.sign(direction.x)).toBe(side === 'front' ? -1 : 1)
        expect(new Vector3(0, 1, 0).applyQuaternion(face.quaternion).y).toBeCloseTo(1)
        face.geometry.dispose()
      }
    }
    shared.dispose()
  })
})
