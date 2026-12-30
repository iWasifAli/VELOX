import { createHash, generateKeyPairSync, sign } from 'node:crypto'
import { afterEach, expect, it, vi } from 'vitest'
import { currentRelease, publicRelease, verifyPreviewAssets } from '../api/stable'
import { notice } from '../tests/releaseFixture'
import { releaseCode, stableRelease } from './stable'
import emulatorPin from '../preview-emulator.json'
import metadata from './parked-preview.json'
import { parkedPreview } from './parkedPreview'

const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
const pins = {
  VERCEL_ENV: 'production', VELOX_PUBLIC_DOWNLOADS: 'stable',
  ANDROID_SIGNER_SHA256: notice.signerSha256,
  UPDATE_PUBLIC_KEY_B64: Buffer.from(publicKey.export({ type: 'spki', format: 'pem' })).toString('base64'),
}
const meta = 'https://api.github.com/repos/iWasifAli/VELOX/releases/latest'
const url = notice.apkUrl.replace('velox.apk', 'update.json')
const redirect = 'https://release-assets.githubusercontent.com/fixture?token=synthetic'
const canonical = (doc: object) => JSON.stringify(doc, Object.keys(doc).sort(), 2) + '\n'

function mock(raw = canonical(notice)) {
  const signature = sign('RSA-SHA256', Buffer.from(raw), privateKey)
  const asset = (name: string, size: number) => ({
    name, state: 'uploaded', browser_download_url: notice.apkUrl.replace('velox.apk', name),
    size, digest: 'sha256:' + notice.apkSha256,
  })
  const release = {
    tag_name: 'v1.2.3', published_at: '2027-01-01T00:00:00Z',
    html_url: notice.releaseNotesUrl, draft: false, prerelease: false,
    assets: [asset('velox.apk', notice.apkSizeBytes), asset('update.json', raw.length),
      asset('update.json.sig', signature.length)],
  }
  const routes: Record<string, () => Response> = {
    [meta]: () => Response.json(release),
    [url]: () => Response.redirect(redirect),
    [redirect]: () => new Response(raw),
    [url + '.sig']: () => new Response(new Uint8Array(signature)),
  }
  const fetched = vi.fn((path: string, options: RequestInit) => {
    expect(options.credentials).toBe('omit')
    expect(options.redirect).toBe('manual')
    if (!routes[path]) throw new Error('Unexpected outbound URL')
    return Promise.resolve(routes[path]())
  })
  vi.stubGlobal('fetch', fetched)
  return { release, routes, signature, fetched }
}
afterEach(() => vi.unstubAllGlobals())

it('uses pinned public metadata and the exact tag, without reading the APK', async () => {
  const fixture = mock()
  expect(await currentRelease(pins)).toEqual(notice)
  expect(fixture.fetched).toHaveBeenCalledTimes(4)
  expect(fixture.fetched.mock.calls.some(([path]) => path === notice.apkUrl)).toBe(false)
})

it('leaves previews, missing configuration and unpublished releases closed', async () => {
  const fixture = mock()
  for (const config of [{}, { ...pins, VERCEL_ENV: 'preview' }, { ...pins, VELOX_PUBLIC_DOWNLOADS: 'off' }])
    expect(await currentRelease(config)).toBeNull()
  await expect(currentRelease({ ...pins, UPDATE_PUBLIC_KEY_B64: '' })).rejects.toThrow()
  expect(fixture.fetched).not.toHaveBeenCalled()
  fixture.routes[meta] = () => new Response('', { status: 404 })
  expect(await currentRelease(pins)).toBeNull()
})

it('refuses changed signatures, mismatched signing identities, ambiguous fields and excess input', async () => {
  const fixture = mock()
  await expect(currentRelease({ ...pins, ANDROID_SIGNER_SHA256: '1'.repeat(64) })).rejects.toThrow()
  fixture.signature[0] ^= 1
  await expect(currentRelease(pins)).rejects.toThrow()
  mock(canonical(notice).replace('{', '{"channel":"private",'))
  await expect(currentRelease(pins)).rejects.toThrow()
  mock(canonical(notice) + ' '.repeat(16384))
  await expect(currentRelease(pins)).rejects.toThrow()
})

it('rejects foreign redirects and incomplete, hidden or mismatched assets', async () => {
  const { routes, fetched } = mock()
  routes[url] = () => Response.redirect('https://foreign.example.test/update.json')
  await expect(currentRelease(pins)).rejects.toThrow()
  expect(fetched.mock.calls.some(([path]) => path.includes('foreign'))).toBe(false)
  for (const change of [{ draft: true }, { prerelease: true }, { published_at: null }, { tag_name: 'v2.3.4' }, { assets: [] }]) {
    Object.assign(mock().release, change)
    await expect(currentRelease(pins)).rejects.toThrow()
  }
  for (const change of [{ state: 'new' }, { digest: null }, { digest: 'sha256:' + 'a'.repeat(64) },
    { size: 22 }, { browser_download_url: 'https://foreign.example.test/velox.apk' }]) {
    Object.assign(mock().release.assets[0], change)
    await expect(currentRelease(pins)).rejects.toThrow()
  }
})

it('matches the stable Android schema even when a malformed notice has a valid signature', async () => {
  for (const change of [
    { rolloutPercent: 50 }, { channel: 'private' }, { versionName: '1.2.3-rc' }, { minSdk: 29 },
    { versionCode: 123 }, { packageName: 'another.app' }, { apkSizeBytes: 268435457 },
    { apkUrl: notice.apkUrl + '?source=other' }, { releaseNotesUrl: notice.releaseNotesUrl + '#x' },
    { apkSha256: 'bad' }, { url: 'https://foreign.example.test/' },
  ]) {
    const doc = { ...notice, ...change }
    expect(stableRelease(doc)).toBeNull()
    mock(canonical(doc))
    await expect(currentRelease(pins)).rejects.toThrow()
  }
  expect(releaseCode('2100.0.0')).toBe(2_100_000_000)
  for (const value of ['0.0.0', '01.2.3', '1.1000.1', '2100.0.1']) expect(releaseCode(value)).toBe(0)
})

it('checks the reviewed preview against live release state only when stable is absent', async () => {
  const { routes, fetched } = mock()
  expect(await publicRelease(pins)).toEqual(notice)
  expect(fetched).toHaveBeenCalledTimes(4)
  const preview = parkedPreview(metadata)
  const env = { VERCEL_ENV: 'production' }
  if (!preview) return expect(await publicRelease(env)).toEqual({ preview: null })
  const path = meta.replace('/latest', '/tags/v' + preview.name)
  const apk = { name: 'velox-preview.apk', size: preview.size, digest: 'sha256:' + preview.sha,
    browser_download_url: preview.url, state: 'uploaded' }
  const checksum = preview.sha + '  velox-preview.apk\n'
  const sidecar = { name: apk.name + '.sha256', size: checksum.length, state: 'uploaded',
    browser_download_url: preview.url + '.sha256', digest: 'sha256:' + createHash('sha256').update(checksum).digest('hex') }
  const next = { ...preview, name: '0.1.0-alpha.2' }
  const assetsFor = (version: string, emulator: { sha?: string; size?: number; notice?: string; signature?: string }) =>
    ['velox-preview.apk', 'velox-preview-x86_64.apk'].flatMap((name, index) => {
      const browser_download_url = 'https://github.com/iWasifAli/VELOX/releases/download/v' + version + '/' + name
      const { sha, size } = index ? emulator : preview
      const bytes = sha + '  ' + name + '\n'
      return [{ ...apk, name, size: size ?? 0, digest: 'sha256:' + sha, browser_download_url },
        { ...sidecar, name: name + '.sha256', size: bytes.length, browser_download_url: browser_download_url + '.sha256',
          digest: 'sha256:' + createHash('sha256').update(bytes).digest('hex') }]
    }).concat(['preview.json', 'preview.json.sig'].map((name, index) => ({
      name, state: 'uploaded', size: 512, digest: 'sha256:' + (index ? emulator.signature : emulator.notice),
      browser_download_url: 'https://github.com/iWasifAli/VELOX/releases/download/v' + version + '/' + name,
    })))
  const pin = { sha: 'a'.repeat(64), size: 100, notice: 'c'.repeat(64), signature: 'd'.repeat(64) }
  const files = assetsFor(next.name, pin)
  expect(() => verifyPreviewAssets(next, files, pin)).not.toThrow()
  expect(() => verifyPreviewAssets(next, files, {})).toThrow()
  expect(() => verifyPreviewAssets(next, files, { ...pin, size: 101 })).toThrow()
  expect(() => verifyPreviewAssets(next, files, { ...pin, signature: 'f'.repeat(64) })).toThrow()
  expect(() => verifyPreviewAssets(next, files.slice(0, 4), pin)).toThrow()
  const replaced = assetsFor(next.name, { ...pin, sha: 'b'.repeat(64) })
  expect(() => verifyPreviewAssets(next, replaced, pin)).toThrow()
  expect(() => verifyPreviewAssets(next, files.slice(0, 2), pin)).toThrow()
  expect(() => verifyPreviewAssets(next, [...files.slice(0, 3), sidecar, ...files.slice(4)], pin)).toThrow()
  expect(() => verifyPreviewAssets(next, [...files.slice(0, 3), { ...files[3], digest: 'bad' }, ...files.slice(4)], pin)).toThrow()
  const row = { tag_name: 'v' + preview.name, html_url: preview.notes, published_at: '2026-12-29',
    prerelease: true, draft: false, assets: preview.name === '0.1.0-alpha.1' ? [apk, sidecar] : assetsFor(preview.name, emulatorPin) }
  routes[path] = () => Response.json(row)
  expect(await publicRelease(env)).toEqual({ preview: metadata })
  for (const change of [{ draft: true }, { prerelease: false }, { assets: [] }, { assets: [apk] }, { assets: [apk, apk, sidecar] },
    { assets: [{ ...apk, digest: null }, sidecar] }, { assets: [{ ...apk, size: 1 }, sidecar] }, { tag_name: 'v1.2.3' }]) {
    routes[path] = () => Response.json({ ...row, ...change })
    await expect(publicRelease(env)).rejects.toThrow()
  }
  routes[path] = () => new Response(null, { status: 404 })
  await expect(publicRelease(env)).rejects.toThrow()
})
