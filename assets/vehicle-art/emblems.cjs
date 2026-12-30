// Offline art tool. See assets/vehicles/README.md for versions and mark provenance.
// Pass the extracted simple-icons package directory. No network or runtime font use.
const { readFileSync, mkdirSync } = require('node:fs')
const { join } = require('node:path')
const sharp = require('sharp')
const catalog = require('../vehicles/pakistan.json')
const profiles = require('./emblem-profiles.json')
const icons = process.argv[2]
if (!icons || JSON.parse(readFileSync(join(icons, 'package.json'))).version !== '16.42.0')
  throw Error('Pass an extracted simple-icons 16.42.0 package directory')
const out = join(__dirname, '../vehicles/emblems')
mkdirSync(out, { recursive: true })
const width = 384, height = 256
const raw = { width, height, channels: 1 }

// A local mask may include multiple paths. Blank space around the artwork stays
// transparent so a round, winged or open symbol keeps its own silhouette.
function silhouette(make) {
  const profile = profiles[make]
  if (profile) return Buffer.from('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 80">' +
    '<g fill-rule="evenodd">' + profile + '</g></svg>')
  const slug = make.toLowerCase().replace(/[^a-z0-9]/g, '')
  return readFileSync(join(icons, 'icons', slug + '.svg'))
}

async function forge(make) {
  const image = await sharp(silhouette(make), { density: profiles[make] ? 480 : 2400 })
    .ensureAlpha().trim({ threshold: 1 }).png().toBuffer()
  const mask = await sharp(image).resize(width - 16, height - 16, { fit: 'contain', background: '#0000' })
    .extend({ top: 8, bottom: 8, right: 8, left: 8, background: '#0000' })
    .extractChannel('alpha').raw().toBuffer()
  const bevel = await sharp(mask, { raw }).blur(2.8).greyscale().raw().toBuffer()
  // Add a dark outer rim. Keep the original mask intact even for thin strokes.
  const rim = Buffer.from(mask)
  for (let i = 0; i < mask.length; i++) {
    if (!mask[i]) continue
    for (const offset of [-width, width, -1, 1])
      rim[i + offset] = Math.max(rim[i + offset], mask[i])
  }
  const data = Buffer.alloc(width * height * 4)
  const metal = [[0, 142], [.13, 240], [.34, 254], [.46, 165], [.49, 245],
    [.5, 92], [.61, 142], [.79, 242], [.88, 216], [1, 116]]
  for (let i = 0; i < mask.length; i++) {
    if (!rim[i]) continue
    const t = Math.floor(i / width) / height
    const k = metal.findIndex(([stop]) => stop > t)
    const [y, level] = metal[k - 1]
    const [end, next] = metal[k]
    const light = level + (next - level) * (t - y) / (end - y)
    const relief = (bevel[i + width] - bevel[i - width]) * 1.9 + bevel[i + 1] - bevel[i - 1]
    const v = Math.max(0, Math.min(235, (light + relief - 24) * mask[i] / 255))
    data.set([v + 9, Math.min(255, v + 16), Math.min(255, v + 26), rim[i]], 4 * i)
  }
  await sharp(data, { raw: { ...raw, channels: 4 } })
    .png({ compressionLevel: 9 }).toFile(join(out, make + '.png'))
}

async function run() {
  for (const make of new Set(catalog.map(car => car.make))) await forge(make)
}
run().catch(error => { console.error(error); process.exitCode = 1 })
