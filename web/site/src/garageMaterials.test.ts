import { readFileSync, readdirSync } from 'node:fs'
import { expect, it } from 'vitest'
import { Box3, Mesh, MeshPhysicalMaterial, MeshStandardMaterial } from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'
import { paintBody, paintWheels, reviewedRuns, splitWheels } from './garageMaterials'

it('applies body finishes and restores the studio defaults without changing paint', () => {
  const body = new MeshPhysicalMaterial()
  paintBody(body, 'Silver', 'Original')
  const initial = body.clone()
  for (const finish of ['Gloss', 'Satin', 'Matte'] as const) {
    paintBody(body, 'Silver', finish)
    expect(body.color).toEqual(initial.color)
    expect(body.roughness).not.toEqual(initial.roughness)
  }
  expect(body.clearcoat).toBe(0)
  paintBody(body, 'Silver', 'Original')
  expect(body.metalness).toBe(initial.metalness)
  expect(body.roughness).toBe(initial.roughness)
  expect(body.clearcoat).toBe(initial.clearcoat)
})

it('only tints the four wheel faces, preserves trim and indices and rejects unreviewed bytes', async () => {
  const files = readdirSync('public/models').filter(file => file.endsWith('.glb'))
  expect(files.length).toBeGreaterThanOrEqual(9)
  for (const file of files) {
    const asset = file.slice(0, -4)
    const bytes = new Uint8Array(readFileSync('public/models/' + file)).buffer
    const runs = await reviewedRuns(asset, bytes)
    expect(runs, asset).toBeDefined()
    const { scene } = await new GLTFLoader().parseAsync(bytes, '')
    const meshes: Mesh[] = []
    scene.traverse(o => { if (o instanceof Mesh) meshes.push(o) })
    const tyres = meshes.find(m => m.material instanceof MeshStandardMaterial && ['Tyres', 'Rubber', 'Tyre rubber'].includes(m.material.name))!
    const shared = meshes.find(m => m.material instanceof MeshStandardMaterial && ['Wheel covers', 'Machined aluminium'].includes(m.material.name))!
    const index = shared.geometry.index!
    const original = (shared.material as MeshStandardMaterial).clone()
    const before = index.array.slice()
    const wheels = splitWheels(scene, runs)!
    expect(wheels, asset).toBeDefined()
    const bounds = new Box3().setFromObject(tyres)
    const radius = (bounds.max.y - bounds.min.y) / 2
    const centers = [bounds.min.x + radius, bounds.max.x - radius]
    const vertices = shared.geometry.getAttribute('position')
    const seen = new Set<string>()
    let count = 0
    for (const part of shared.geometry.groups) {
      expect(part.start).toBe(count)
      expect(part.count % 3).toBe(0)
      count += part.count
      for (let n = part.start; n < count; n++) {
        const i = index.getX(n)
        const axle = centers.findIndex(x =>
          Math.hypot(vertices.getX(i) - x, vertices.getY(i) - bounds.min.y - radius) < radius * 0.9)
        const z = vertices.getZ(i)
        const face = axle >= 0 && Math.abs(z) > bounds.max.z * 0.68
        if (face !== (part.materialIndex === 1)) throw Error(file + ': incorrect mask at index ' + n)
        if (face) seen.add(axle + '/' + Math.sign(z))
      }
    }
    expect(count).toBe(index.count)
    expect(seen.size).toBe(4)
    expect(index.array.every((value, i) => value === before[i])).toBe(true)
    expect(shared.material).toBe(wheels)
    for (const finish of ['Bright', 'Graphite', 'Bronze'] as const) {
      paintWheels(wheels, finish)
      expect(wheels[0].color).toEqual(original.color)
      expect(wheels[1].color).not.toEqual(original.color)
    }
    paintWheels(wheels, 'Original')
    for (const field of ['color', 'metalness', 'roughness'] as const)
      expect(wheels[1][field]).toEqual(original[field])
    new Uint8Array(bytes)[0] ^= 1
    expect(await reviewedRuns(asset, bytes)).toBeUndefined()
  }
})
