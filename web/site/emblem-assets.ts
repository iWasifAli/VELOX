import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import vehicles from '../../assets/vehicles/pakistan.json'

// Build-time only. Unapproved art must never enter Vite's module graph, even
// as unreferenced files in the public output directory.
export function emblemAssets(mode: string, list?: string) {
  const badges: Record<string, string> = {}
  if (mode === 'pages') return badges
  const allowed = list?.split(',').map(value => value.trim())
  for (const make of new Set(vehicles.map(car => car.make))) {
    if (!(allowed?.includes(make) ?? mode === 'development')) continue
    if (!/^[A-Za-z0-9 -]+$/.test(make)) continue
    const path = join('../../assets/vehicles/emblems', make + '.png')
    if (existsSync(path)) badges[make] = 'data:image/png;base64,' + readFileSync(path, 'base64')
  }
  return badges
}
