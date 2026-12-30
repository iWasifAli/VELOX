import { createHash, createPublicKey, verify } from 'node:crypto'
import type { IncomingMessage, ServerResponse } from 'node:http'
import { digest, releaseCode, releases, stableRelease } from '../src/stable.js'
import metadata from '../src/parked-preview.json' with { type: 'json' }
import emulatorPin from '../preview-emulator.json' with { type: 'json' }
import { parkedPreview } from '../src/parkedPreview.js'

const latest = 'https://api.github.com/repos/iWasifAli/VELOX/releases/latest'
const cdn = new Set([
  'release-assets.githubusercontent.com', 'objects.githubusercontent.com',
  'github-releases.githubusercontent.com',
])

function check(condition: unknown): asserts condition {
  if (!condition) throw new Error('Stable release unavailable')
}

// Only the two small, tag-specific verification assets may redirect to GitHub's CDN.
async function read(url: string, limit: number, signal: AbortSignal) {
  for (let redirects = 0; redirects <= 3; redirects++) {
    const response = await fetch(url, {
      headers: { 'User-Agent': 'VELOX-Public-Release', 'Accept-Encoding': 'identity' },
      credentials: 'omit', redirect: 'manual', signal,
    })
    if (response.status !== 200) {
      await response.body?.cancel()
      if (url === latest && response.status === 404) return null
      const target = response.headers.get('location')
      check(url !== latest && [301, 302, 303, 307, 308].includes(response.status) && target)
      const next = new URL(target)
      check(next.protocol === 'https:' && cdn.has(next.hostname) &&
        !next.username && !next.password && !next.port && !next.hash)
      url = next.href
      continue
    }
    const reader = response.body?.getReader()
    check(reader)
    try {
      check(Number(response.headers.get('content-length')) <= limit)
      const chunks: Uint8Array[] = []
      for (;;) {
        const { value, done } = await reader.read()
        if (done) return Buffer.concat(chunks)
        limit -= value.byteLength
        check(limit >= 0)
        chunks.push(value)
      }
    } finally {
      await reader.cancel()
    }
  }
  throw new Error('Too many redirects')
}

export async function currentRelease(env: NodeJS.ProcessEnv) {
  if (env.VERCEL_ENV !== 'production' || env.VELOX_PUBLIC_DOWNLOADS !== 'stable') return null
  const signer = env.ANDROID_SIGNER_SHA256
  const encoded = env.UPDATE_PUBLIC_KEY_B64
  check(signer && digest.test(signer) && encoded && encoded.length <= 4096)
  const pem = Buffer.from(encoded, 'base64')
  check(pem.toString('base64') === encoded && pem.toString('ascii').startsWith('-----BEGIN PUBLIC KEY-----'))
  const key = createPublicKey(pem)
  const bits = key.asymmetricKeyDetails?.modulusLength
  check(key.asymmetricKeyType === 'rsa' && bits && bits >= 2048 && bits <= 8192)

  const signal = AbortSignal.timeout(8000)
  const metadata = await read(latest, 256 * 1024, signal)
  if (!metadata) return null
  const release = JSON.parse(metadata.toString('utf8'))
  const tag = release.tag_name
  check(release.draft === false && release.prerelease === false && release.published_at &&
    typeof tag === 'string' && tag.startsWith('v') && releaseCode(tag.slice(1)) &&
    release.html_url === releases + '/tag/' + tag && Array.isArray(release.assets))
  const base = releases + '/download/' + tag + '/'
  function asset(name: string) {
    const matches = release.assets.filter((item: {name: unknown}) => item.name === name)
    check(matches.length === 1 && matches[0].state === 'uploaded' &&
      matches[0].browser_download_url === base + name)
    return matches[0]
  }
  const apk = asset('velox.apk')
  const notice = asset('update.json')
  const signature = asset('update.json.sig')
  const [bytes, sig] = await Promise.all([
    read(base + 'update.json', 16 * 1024, signal),
    read(base + 'update.json.sig', 1024, signal),
  ])
  check(bytes && sig && bytes.length === notice.size && sig.length === signature.size &&
    verify('RSA-SHA256', bytes, key, sig))

  const doc = JSON.parse(bytes.toString('utf8'))
  const offer = stableRelease(doc)
  // The publisher emits exactly this encoding. Reject ambiguous or duplicate fields.
  check(offer && bytes.equals(Buffer.from(JSON.stringify(doc, Object.keys(doc).sort(), 2) + '\n')) &&
    offer.signer === signer && 'v' + offer.name === tag && apk.size === offer.size &&
    apk.digest === 'sha256:' + offer.sha)
  return doc
}

// Bind permission to the exact reviewed APK, including for tabs running an older bundle.
export async function publicRelease(env: NodeJS.ProcessEnv) {
  const stable = await currentRelease(env)
  if (stable) return stable
  return currentPreview(env)
}

export async function currentPreview(env: NodeJS.ProcessEnv) {
  if (env.VERCEL_ENV !== 'production' || !Object.keys(metadata).length) return { preview: null }
  const preview = parkedPreview(metadata)
  check(preview)
  const tag = 'v' + preview.name
  const bytes = await read(latest.replace('/latest', '/tags/' + tag), 256 * 1024, AbortSignal.timeout(3500))
  check(bytes)
  const row = JSON.parse(bytes.toString('utf8'))
  check(row.tag_name === tag && row.html_url === preview.notes && row.published_at &&
    row.prerelease === true && row.draft === false && Array.isArray(row.assets))
  verifyPreviewAssets(preview, row.assets, emulatorPin)
  return { preview: metadata }
}

type Asset = { name: string; browser_download_url: string; digest: string; size: number; state: string }

export function verifyPreviewAssets(preview: NonNullable<ReturnType<typeof parkedPreview>>, assets: Asset[],
  emulator: { sha?: string; size?: number; notice?: string; signature?: string }) {
  const files = preview.name === '0.1.0-alpha.1' ? ['velox-preview.apk'] : ['velox-preview.apk', 'velox-preview-x86_64.apk']
  check(assets.length === (files.length === 1 ? 2 : 6))
  function asset(name: string) {
    const matches = assets.filter(item => item.name === name)
    check(matches.length === 1 && matches[0].state === 'uploaded' &&
      matches[0].browser_download_url === releases + '/download/v' + preview.name + '/' + name)
    return matches[0]
  }
  if (files.length === 2) {
    for (const [name, sha, max] of [
      ['preview.json', emulator.notice, 16384], ['preview.json.sig', emulator.signature, 1024],
    ] as const) {
      const file = asset(name)
      check(sha && digest.test(sha) && file.digest === 'sha256:' + sha &&
        Number.isInteger(file.size) && file.size > 0 && file.size <= max)
    }
  }
  for (const name of files) {
    const apk = asset(name)
    const sha = apk.digest.slice(7)
    check(apk.digest.startsWith('sha256:') && digest.test(sha) &&
      Number.isInteger(apk.size) && apk.size > 0 && apk.size <= 256 * 1024 * 1024)
    const pin = name === 'velox-preview.apk' ? preview : emulator
    check(sha === pin.sha && apk.size === pin.size)
    const bytes = sha + '  ' + name + '\n'
    const checksum = asset(name + '.sha256')
    check(checksum.size === bytes.length && checksum.digest === 'sha256:' + createHash('sha256').update(bytes).digest('hex'))
  }
}

export default async function handler(req: IncomingMessage, res: ServerResponse) {
  res.setHeader('Cache-Control', 'no-store')
  if (req.method !== 'GET' || req.url?.includes('?')) {
    res.statusCode = 405
    res.setHeader('Allow', 'GET')
    return res.end()
  }
  res.setHeader('Content-Type', 'application/json')
  try {
    const result = await publicRelease(process.env)
    // Public data only. No stale-while-revalidate on withdrawn releases.
    res.setHeader('Vercel-CDN-Cache-Control', 'public, s-maxage=120, must-revalidate')
    res.end(JSON.stringify(result))
  } catch {
    res.statusCode = 503
    res.end('{}')
  }
}
