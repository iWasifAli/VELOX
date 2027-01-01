import { createHash, generateKeyPairSync, sign } from 'node:crypto'
import type { IncomingMessage, ServerResponse } from 'node:http'
import { afterEach, describe, expect, it, vi } from 'vitest'
import stableHandler from '../api/stable'
import previewHandler from '../api/preview'
import { notice } from '../tests/releaseFixture'
import metadata from './parked-preview.json'
import { parkedPreview, previewSigner } from './parkedPreview'

const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
const canonical = (doc: object) => JSON.stringify(doc, Object.keys(doc).sort(), 2) + '\n'
const originalEnv = { ...process.env }

function invoke(
  handler: (req: IncomingMessage, res: ServerResponse) => Promise<unknown>,
  method: string,
  url: string,
) {
  const headers = new Map<string, string>()
  let body = ''
  const res = {
    statusCode: 200,
    setHeader(name: string, value: string | number | readonly string[]) {
      headers.set(name.toLowerCase(), Array.isArray(value) ? value.join(', ') : String(value))
      return this
    },
    end(chunk?: string | Buffer) {
      if (chunk !== undefined) body += String(chunk)
      return this
    },
  }
  const req = { method, url } as IncomingMessage
  return handler(req, res as unknown as ServerResponse).then(() => ({
    status: res.statusCode,
    headers,
    body,
  }))
}

function resetEnv(overrides: Record<string, string | undefined> = {}) {
  for (const key of Object.keys(process.env)) {
    if (!(key in originalEnv)) delete process.env[key]
  }
  Object.assign(process.env, originalEnv)
  delete process.env.VERCEL_ENV
  delete process.env.VELOX_PUBLIC_DOWNLOADS
  delete process.env.ANDROID_SIGNER_SHA256
  delete process.env.UPDATE_PUBLIC_KEY_B64
  for (const [k, v] of Object.entries(overrides)) {
    if (v === undefined) delete process.env[k]
    else process.env[k] = v
  }
}

afterEach(() => {
  resetEnv()
  vi.unstubAllGlobals()
  vi.resetModules()
  vi.doUnmock('../api/stable.js')
})

describe('api/stable default HTTP handler', () => {
  it('returns 405 with Allow: GET and no-store on non-GET or query-string requests', async () => {
    for (const [method, url] of [
      ['POST', '/api/stable'],
      ['GET', '/api/stable?foo=1'],
    ] as const) {
      const res = await invoke(stableHandler, method, url)
      expect(res.status).toBe(405)
      expect(res.headers.get('allow')).toBe('GET')
      expect(res.headers.get('cache-control')).toBe('no-store')
      expect(res.headers.get('vercel-cdn-cache-control')).toBeUndefined()
      expect(res.body).toBe('')
    }
  })

  it('returns 200 {"preview":null} with CDN cache header when VERCEL_ENV is empty', async () => {
    resetEnv()
    const res = await invoke(stableHandler, 'GET', '/api/stable')
    expect(res.status).toBe(200)
    expect(res.headers.get('content-type')).toBe('application/json')
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBe('public, s-maxage=120, must-revalidate')
    expect(res.body).toBe('{"preview":null}')
  })

  it('returns 200 with verified stable release notice and CDN cache header', async () => {
    resetEnv({
      VERCEL_ENV: 'production',
      VELOX_PUBLIC_DOWNLOADS: 'stable',
      ANDROID_SIGNER_SHA256: notice.signerSha256,
      UPDATE_PUBLIC_KEY_B64: Buffer.from(publicKey.export({ type: 'spki', format: 'pem' })).toString('base64'),
    })
    const raw = canonical(notice)
    const signature = sign('RSA-SHA256', Buffer.from(raw), privateKey)
    const meta = 'https://api.github.com/repos/iWasifAli/VELOX/releases/latest'
    const updateUrl = notice.apkUrl.replace('velox.apk', 'update.json')
    const release = {
      tag_name: 'v1.2.3',
      published_at: '2027-01-01T00:00:00Z',
      html_url: notice.releaseNotesUrl,
      draft: false,
      prerelease: false,
      assets: [
        { name: 'velox.apk', state: 'uploaded', browser_download_url: notice.apkUrl, size: notice.apkSizeBytes, digest: 'sha256:' + notice.apkSha256 },
        { name: 'update.json', state: 'uploaded', browser_download_url: updateUrl, size: raw.length, digest: 'sha256:' + notice.apkSha256 },
        { name: 'update.json.sig', state: 'uploaded', browser_download_url: updateUrl + '.sig', size: signature.length, digest: 'sha256:' + notice.apkSha256 },
      ],
    }
    vi.stubGlobal('fetch', vi.fn((path: string) => {
      if (path === meta) return Promise.resolve(Response.json(release))
      if (path === updateUrl) return Promise.resolve(new Response(raw))
      if (path === updateUrl + '.sig') return Promise.resolve(new Response(new Uint8Array(signature)))
      throw new Error('Unexpected URL: ' + path)
    }))

    const res = await invoke(stableHandler, 'GET', '/api/stable')
    expect(res.status).toBe(200)
    expect(res.headers.get('content-type')).toBe('application/json')
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBe('public, s-maxage=120, must-revalidate')
    expect(JSON.parse(res.body)).toEqual(notice)
  })

  it('returns 503 with no-store, no CDN cache header, and "{}" on verification error', async () => {
    resetEnv({
      VERCEL_ENV: 'production',
      VELOX_PUBLIC_DOWNLOADS: 'stable',
      ANDROID_SIGNER_SHA256: notice.signerSha256,
      UPDATE_PUBLIC_KEY_B64: '',
    })
    const res = await invoke(stableHandler, 'GET', '/api/stable')
    expect(res.status).toBe(503)
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBeUndefined()
    expect(res.body).toBe('{}')
  })
})

describe('api/preview default HTTP handler', () => {
  it('returns 405 with Allow: GET and no-store on non-GET or query-string requests', async () => {
    for (const [method, url] of [
      ['POST', '/api/preview'],
      ['GET', '/api/preview?foo=1'],
    ] as const) {
      const res = await invoke(previewHandler, method, url)
      expect(res.status).toBe(405)
      expect(res.headers.get('allow')).toBe('GET')
      expect(res.headers.get('cache-control')).toBe('no-store')
      expect(res.headers.get('vercel-cdn-cache-control')).toBeUndefined()
      expect(res.body).toBe('')
    }
  })

  it('returns 404 with no-store and no CDN cache header when preview is null', async () => {
    resetEnv()
    const res = await invoke(previewHandler, 'GET', '/api/preview')
    expect(res.status).toBe(404)
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBeUndefined()
    expect(res.body).toBe('')
  })

  it('returns 404 with no CDN cache header for 0.1.0-alpha.1 preview', async () => {
    const preview = parkedPreview(metadata)!
    expect(preview.name).toBe('0.1.0-alpha.1')
    resetEnv({ VERCEL_ENV: 'production' })
    const checksum = preview.sha + '  velox-preview.apk\n'
    const row = {
      tag_name: 'v' + preview.name,
      html_url: preview.notes,
      published_at: '2026-12-29T00:00:00Z',
      prerelease: true,
      draft: false,
      assets: [
        { name: 'velox-preview.apk', size: preview.size, digest: 'sha256:' + preview.sha, browser_download_url: preview.url, state: 'uploaded' },
        { name: 'velox-preview.apk.sha256', size: checksum.length, digest: 'sha256:' + createHash('sha256').update(checksum).digest('hex'), browser_download_url: preview.url + '.sha256', state: 'uploaded' },
      ],
    }
    vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(row))))

    const res = await invoke(previewHandler, 'GET', '/api/preview')
    expect(res.status).toBe(404)
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBeUndefined()
    expect(res.body).toBe('')
  })

  it('returns 200 text/plain with CDN cache header and tag body for valid 0.1.0-alpha.2 preview', async () => {
    vi.resetModules()
    vi.doMock('../api/stable.js', () => ({
      currentPreview: vi.fn(async () => ({
        preview: {
          version: '0.1.0-alpha.2',
          packageName: 'work.velox.launcher.preview',
          url: 'https://github.com/iWasifAli/VELOX/releases/download/v0.1.0-alpha.2/velox-preview.apk',
          sha256: 'a'.repeat(64),
          certificateSha256: previewSigner,
          sizeBytes: 31_457_280,
        },
      })),
    }))
    const { default: mockedPreviewHandler } = await import('../api/preview')
    const res = await invoke(mockedPreviewHandler, 'GET', '/api/preview')
    expect(res.status).toBe(200)
    expect(res.headers.get('content-type')).toBe('text/plain; charset=utf-8')
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBe('public, s-maxage=120, must-revalidate')
    expect(res.body).toBe('v0.1.0-alpha.2')
  })

  it('returns 503 with no-store and no CDN cache header when preview lookup throws', async () => {
    resetEnv({ VERCEL_ENV: 'production' })
    vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('network down'))))
    const res = await invoke(previewHandler, 'GET', '/api/preview')
    expect(res.status).toBe(503)
    expect(res.headers.get('cache-control')).toBe('no-store')
    expect(res.headers.get('vercel-cdn-cache-control')).toBeUndefined()
    expect(res.body).toBe('')
  })
})
