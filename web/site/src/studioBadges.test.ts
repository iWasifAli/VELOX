import { readFileSync, readdirSync } from 'node:fs'
import { Group, Mesh, MeshBasicMaterial, PlaneGeometry, Raycaster, Vector3 } from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'
import { afterEach, expect, it, vi } from 'vitest'
import mounts from '../../../assets/vehicles/badges.json'
import vehicles from '../../../assets/vehicles/pakistan.json'
import plates from '../../../assets/vehicles/plates.json'
import { emblemAssets } from '../emblem-assets'
import { studioBadges } from './studioBadges'

afterEach(() => vi.unstubAllGlobals())

function images() {
  const pending: Mark[] = []
  class Mark {
    naturalWidth = 384
    naturalHeight = 256
    onload: (() => void) | null = null
    constructor() { pending.push(this) }
  }
  vi.stubGlobal('Image', Mark)
  return pending
}

it('resolves only exact bundled make PNGs with the shared transparent mount dimensions', () => {
  const folder = '../../assets/vehicles/emblems'
  const files = readdirSync(folder).filter(file => file.endsWith('.png'))
  const available = emblemAssets('development')
  const makes = new Set(vehicles.map(car => car.make))
  expect(makes.size).toBeGreaterThanOrEqual(35)
  expect(files.sort()).toEqual(Array.from(makes, make => make + '.png').sort())
  for (const make of makes) {
    const filename = make + '.png'
    const bytes = readFileSync(folder + '/' + filename)
    expect([bytes.readUInt32BE(16), bytes.readUInt32BE(20)], filename).toEqual([384, 256])
    expect(bytes[25], filename).toBe(6) // PNG truecolor with alpha
    expect(available[make], filename).toBe('data:image/png;base64,' + bytes.toString('base64'))
  }
  expect(Object.keys(available).sort()).toEqual([...makes].sort())
})

it('excludes unapproved files from production and all art from the Pages build', () => {
  expect(emblemAssets('production')).toEqual({})
  expect(emblemAssets('development', '')).toEqual({})
  expect(emblemAssets('pages', 'Honda,Suzuki,Toyota')).toEqual({})
  for (const mode of ['development', 'production']) {
    const chosen = emblemAssets(mode, 'Honda, suzuki, Land Rover, ../Toyota, Unknown')
    expect(Object.keys(chosen).sort()).toEqual(['Honda', 'Land Rover'])
  }
})

const assets = readdirSync('public/models').filter(f => f.endsWith('.glb')).map(f => f.slice(0, -4))
it('provides mounts for each bundled model', () => {
  expect(Object.keys(mounts).sort()).toEqual([...assets].sort())
})

it.each(assets as (keyof typeof mounts)[])('seats both upright planes 2–6 mm above the surface of %s', async asset => {
  const marks = images()
  const bytes = new Uint8Array(readFileSync('public/models/' + asset + '.glb')).buffer
  const { scene } = await new GLTFLoader().parseAsync(bytes, '')
  const car = new Group()
  const update = studioBadges(car, asset, vi.fn())
  update('local.png')
  marks.at(-1)!.onload!()
  const [front, rear] = car.children as Mesh<PlaneGeometry, MeshBasicMaterial>[]
  expect(front.geometry).toBe(rear.geometry)
  expect(front.material).toBe(rear.material)
  expect(front.material.transparent).toBe(true)
  expect(front.material.map?.image).toBe(marks.at(-1))
  for (const end of ['front', 'rear'] as const) {
    const badge = end === 'front' ? front : rear
    const mount = mounts[asset][end]
    const plate = plates[asset][end]
    const normal = badge.getWorldDirection(new Vector3())
    const up = new Vector3(0, 1, 0).applyQuaternion(badge.quaternion)
    // An emblem must never be visible backwards from inside a glazed cabin.
    for (const side of [-1, 1]) {
      const origin = badge.position.clone().addScaledVector(normal, side * 0.1)
      const viewer = new Raycaster(origin, normal.clone().multiplyScalar(-side))
      expect(viewer.intersectObject(badge).length > 0, asset + ' ' + end).toBe(side === 1)
    }
    expect(up.y).toBeGreaterThan(0.9)
    expect(Math.sign(normal.x)).toBe(end === 'front' ? -1 : 1)
    expect(mount.width / mount.height).toBeCloseTo(1.5)
    expect(badge.geometry.parameters.width).toBe(mount.width)
    expect(badge.geometry.parameters.height).toBe(mount.height)
    expect(badge.position.y - mount.height / 2).toBeGreaterThan(plate.center[1] + plate.height / 2)
    const [surface] = new Raycaster(badge.position, normal.negate()).intersectObject(scene)
    expect(surface?.distance, asset + ' ' + end).toBeGreaterThan(0.002)
    expect(surface?.distance, asset + ' ' + end).toBeLessThan(0.006)
  }
  update()
})

it('leaves a car unbadged on missing artwork and ignores late images after a switch or disposal', () => {
  const marks = images()
  const car = new Group()
  const draw = vi.fn()
  const update = studioBadges(car, 'sedan', draw)
  studioBadges(car, 'unreviewed', draw)('unknown.png')
  update(undefined)
  expect(marks).toHaveLength(0)
  update('first.png')
  const stale = marks[0].onload!
  update('second.png')
  stale()
  expect(car.children).toHaveLength(0)
  marks[1].onload!()
  expect(car.children).toHaveLength(2)
  const front = car.children[0] as Mesh<PlaneGeometry, MeshBasicMaterial>
  const release = [front.geometry, front.material, front.material.map!].map(o => vi.spyOn(o, 'dispose'))
  update('broken.png')
  expect(car.children).toHaveLength(0)
  marks[2].naturalWidth = 0
  marks[2].onload!()
  expect(car.children).toHaveLength(0)
  update('last.png')
  const late = marks[3].onload!
  update()
  late()
  expect(car.children).toHaveLength(0)
  expect(draw).toHaveBeenCalledTimes(2)
  for (const dispose of release) expect(dispose).toHaveBeenCalledOnce()
})
