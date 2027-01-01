import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { z } from 'zod'
import { MAX_ADMIN_JSON_BYTES, readBoundedJson, Denied as StaticDenied } from './api'
import type { Snapshot } from './model'

function makeSnapshot(overrides: Partial<Snapshot> = {}): Snapshot {
  const now = Date.now()
  return {
    actor: 'ops-admin',
    assurance: 'aal2',
    expiresAt: new Date(now + 600_000).toISOString(),
    asOf: new Date(now).toISOString(),
    csrf: 'a'.repeat(40),
    revision: 5,
    permissions: ['services', 'releases'],
    services: {
      policies: {
        traffic: { value: 240, period: 'daily', paused: false },
        weather: { value: 120, period: 'daily', paused: false },
        storage: { value: 512, period: 'storage', paused: false },
        passenger: { value: 20, period: 'monthly', paused: false },
      },
      accounts: 42,
      dailyReset: new Date(now + 3_600_000).toISOString(),
      monthlyReset: new Date(now + 86_400_000).toISOString(),
    },
    releases: [
      { channel: 'stable', version: '1.2.0', percent: 100, minAndroid: 10, paused: false },
      { channel: 'managed', version: '1.3.0', percent: 25, minAndroid: 10, paused: false },
    ],
    audit: [],
    ...overrides,
  }
}

function streamResponse(
  chunks: Uint8Array[],
  headers: Record<string, string> = {},
  onCancel?: () => void,
): Response {
  let index = 0
  const body = new ReadableStream<Uint8Array>({
    pull(controller) {
      if (index < chunks.length) {
        controller.enqueue(chunks[index++])
      } else {
        controller.close()
      }
    },
    cancel() {
      onCancel?.()
    },
  })
  return new Response(body, { status: 200, headers })
}

describe('admin api (disabled build)', () => {
  afterEach(() => {
    vi.unstubAllEnvs()
    vi.unstubAllGlobals()
    vi.resetModules()
  })

  it('rejects with Denied(401) and zero fetch calls when admin is disabled', async () => {
    vi.stubEnv('VITE_ADMIN_ENABLED', '')
    vi.resetModules()
    const fetchSpy = vi.fn()
    vi.stubGlobal('fetch', fetchSpy)

    const api = await import('./api')
    expect(api.enabled).toBe(false)

    await expect(api.snapshot(new AbortController().signal)).rejects.toMatchObject({
      status: 401,
    })
    await expect(
      api.read('preview', z.object({ ok: z.boolean() }), new AbortController().signal, makeSnapshot(), {}),
    ).rejects.toBeInstanceOf(api.Denied)
    expect(fetchSpy).not.toHaveBeenCalled()
  })
})

describe('admin api (enabled build)', () => {
  beforeEach(() => {
    vi.stubEnv('VITE_ADMIN_ENABLED', 'true')
    vi.resetModules()
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllEnvs()
    vi.unstubAllGlobals()
    vi.resetModules()
  })

  it('snapshot() sends GET /v1/admin/snapshot with strict fetch options and no CSRF header', async () => {
    const payload = makeSnapshot()
    const fetchSpy = vi.fn(async () => new Response(JSON.stringify(payload), { status: 200 }))
    vi.stubGlobal('fetch', fetchSpy)

    const api = await import('./api')
    expect(api.enabled).toBe(true)

    const result = await api.snapshot(new AbortController().signal)
    expect(result.actor).toBe('ops-admin')
    expect(fetchSpy).toHaveBeenCalledTimes(1)

    const [url, init] = fetchSpy.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('/v1/admin/snapshot')
    expect(init.method).toBe('GET')
    expect(init.credentials).toBe('same-origin')
    expect(init.cache).toBe('no-store')
    expect(init.referrerPolicy).toBe('no-referrer')
    expect(init.redirect).toBe('error')
    expect(init.headers).toBeUndefined()
    expect(init.body).toBeUndefined()
  })

  it('read() with session sends POST /v1/admin/<path> with X-CSRF-Token and JSON Content-Type', async () => {
    const session = makeSnapshot({ csrf: 'csrf_token_0123456789_abcdefghijklmnop' })
    const fetchSpy = vi.fn(async () => new Response(JSON.stringify({ signedOut: true }), { status: 200 }))
    vi.stubGlobal('fetch', fetchSpy)

    const api = await import('./api')
    const out = await api.read(
      'logout',
      z.strictObject({ signedOut: z.literal(true) }),
      new AbortController().signal,
      session,
      { confirm: true },
    )
    expect(out).toEqual({ signedOut: true })

    const [url, init] = fetchSpy.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('/v1/admin/logout')
    expect(init.method).toBe('POST')
    expect(init.credentials).toBe('same-origin')
    expect(init.cache).toBe('no-store')
    expect(init.referrerPolicy).toBe('no-referrer')
    expect(init.redirect).toBe('error')
    expect(init.headers).toEqual({
      'Content-Type': 'application/json',
      'X-CSRF-Token': session.csrf,
    })
    expect(init.body).toBe(JSON.stringify({ confirm: true }))
  })

  it('rejects expired client session without calling fetch and rejects expired server snapshot', async () => {
    const fetchSpy = vi.fn(async () =>
      new Response(JSON.stringify(makeSnapshot({ expiresAt: '2020-01-01T00:00:00.000Z' })), { status: 200 }),
    )
    vi.stubGlobal('fetch', fetchSpy)

    const api = await import('./api')
    const expired = makeSnapshot({ expiresAt: '2020-01-01T00:00:00.000Z' })

    await expect(
      api.read('logout', z.strictObject({ signedOut: z.literal(true) }), new AbortController().signal, expired, {}),
    ).rejects.toMatchObject({ status: 401 })
    expect(fetchSpy).not.toHaveBeenCalled()

    await expect(api.snapshot(new AbortController().signal)).rejects.toMatchObject({ status: 401 })
    expect(fetchSpy).toHaveBeenCalledTimes(1)
  })

  it.each([401, 403, 428])('maps HTTP %i to Denied(%i) and cancels body stream', async (status) => {
    let cancelled = false
    const response = new Response(
      new ReadableStream<Uint8Array>({
        start(controller) {
          controller.enqueue(new TextEncoder().encode('SENTINEL_SECRET_BODY_DO_NOT_LEAK'))
        },
        cancel() {
          cancelled = true
        },
      }),
      { status },
    )
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => response),
    )
    const api = await import('./api')

    try {
      await api.snapshot(new AbortController().signal)
      expect.unreachable('should have thrown')
    } catch (err) {
      expect(err).toBeInstanceOf(api.Denied)
      expect((err as InstanceType<typeof api.Denied>).status).toBe(status)
      expect((err as Error).message).not.toContain('SENTINEL_SECRET_BODY_DO_NOT_LEAK')
      expect(cancelled).toBe(true)
    }
  })

  it.each([409, 429, 500])('maps HTTP %i to generic Request failed, cancels body, and never leaks body', async (status) => {
    let cancelled = false
    const response = new Response(
      new ReadableStream<Uint8Array>({
        start(controller) {
          controller.enqueue(new TextEncoder().encode('SENTINEL_TOKEN_sk_live_999'))
        },
        cancel() {
          cancelled = true
        },
      }),
      { status },
    )
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => response),
    )
    const api = await import('./api')

    try {
      await api.snapshot(new AbortController().signal)
      expect.unreachable('should have thrown')
    } catch (err) {
      expect(err).not.toBeInstanceOf(api.Denied)
      expect(err).toBeInstanceOf(Error)
      expect((err as Error).message).toBe('Request failed')
      expect((err as Error).message).not.toContain('SENTINEL_TOKEN_sk_live_999')
      expect(cancelled).toBe(true)
    }
  })

  it('maps schema mismatch to Denied(503)', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response(JSON.stringify({ ...makeSnapshot(), extraField: 'nope' }), { status: 200 })),
    )
    const api = await import('./api')
    await expect(api.snapshot(new AbortController().signal)).rejects.toMatchObject({ status: 503 })
  })

  it('throws immediately on pre-aborted AbortSignal without calling fetch', async () => {
    const fetchSpy = vi.fn()
    vi.stubGlobal('fetch', fetchSpy)
    const api = await import('./api')

    const controller = new AbortController()
    controller.abort(new Error('already cancelled'))

    await expect(api.snapshot(controller.signal)).rejects.toThrow('already cancelled')
    expect(fetchSpy).not.toHaveBeenCalled()
  })

  it('aborts in-flight fetch after 9000ms timeout', async () => {
    vi.useFakeTimers()
    let seenSignal: AbortSignal | undefined
    vi.stubGlobal(
      'fetch',
      vi.fn((_url: string, init?: RequestInit) => {
        seenSignal = init?.signal ?? undefined
        return new Promise<Response>((_resolve, reject) => {
          init?.signal?.addEventListener('abort', () => reject(new Error('timed out')))
        })
      }),
    )

    const api = await import('./api')
    const pending = api.snapshot(new AbortController().signal)
    const assertion = expect(pending).rejects.toThrow('timed out')

    await vi.advanceTimersByTimeAsync(8999)
    expect(seenSignal?.aborted).toBe(false)

    await vi.advanceTimersByTimeAsync(1)
    expect(seenSignal?.aborted).toBe(true)
    await assertion
  })
})

describe('readBoundedJson (W2)', () => {
  it('exports MAX_ADMIN_JSON_BYTES as 256 KiB', () => {
    expect(MAX_ADMIN_JSON_BYTES).toBe(256 * 1024)
  })

  it('rejects oversized Content-Length and cancels body stream', async () => {
    let cancelled = false
    const response = streamResponse(
      [new TextEncoder().encode('{"ok":true}')],
      { 'content-length': String(MAX_ADMIN_JSON_BYTES + 1) },
      () => {
        cancelled = true
      },
    )
    await expect(readBoundedJson(response)).rejects.toMatchObject({ status: 503 })
    expect(cancelled).toBe(true)
  })

  it.each(['-1', '-100', 'NaN', '12.5', 'abc', ''])('rejects invalid Content-Length %j', async (bad) => {
    let cancelled = false
    const response = streamResponse(
      [new TextEncoder().encode('{"ok":true}')],
      { 'content-length': bad },
      () => {
        cancelled = true
      },
    )
    await expect(readBoundedJson(response)).rejects.toMatchObject({ status: 503 })
    expect(cancelled).toBe(true)
  })

  it('rejects oversized chunked stream without Content-Length and cancels reader', async () => {
    let cancelled = false
    const chunk = new Uint8Array(64).fill(0x61)
    const response = streamResponse([chunk, chunk, chunk], {}, () => {
      cancelled = true
    })
    await expect(readBoundedJson(response, 100)).rejects.toMatchObject({ status: 503 })
    expect(cancelled).toBe(true)
  })

  it('rejects spoofed small Content-Length when stream exceeds limit', async () => {
    let cancelled = false
    const chunk = new Uint8Array(80).fill(0x61)
    const response = streamResponse([chunk, chunk], { 'content-length': '10' }, () => {
      cancelled = true
    })
    await expect(readBoundedJson(response, 100)).rejects.toMatchObject({ status: 503 })
    expect(cancelled).toBe(true)
  })

  it('accepts valid JSON at the exact byte limit', async () => {
    const prefix = '{"v":"'
    const suffix = '"}'
    const limit = 128
    const payload = prefix + 'x'.repeat(limit - prefix.length - suffix.length) + suffix
    const encoded = new TextEncoder().encode(payload)
    expect(encoded.byteLength).toBe(limit)

    const response = streamResponse(
      [encoded.slice(0, 64), encoded.slice(64)],
      { 'content-length': String(limit) },
    )
    await expect(readBoundedJson(response, limit)).resolves.toEqual({
      v: 'x'.repeat(limit - prefix.length - suffix.length),
    })
  })

  it('rejects invalid UTF-8 bytes with Denied(503)', async () => {
    const response = streamResponse([new Uint8Array([0xff, 0xfe, 0xfd])])
    await expect(readBoundedJson(response, 1024)).rejects.toBeInstanceOf(StaticDenied)
  })

  it('rejects invalid JSON without leaking response body text', async () => {
    const response = new Response('SENTINEL_BAD_JSON_BODY', { status: 200 })
    try {
      await readBoundedJson(response, 1024)
      expect.unreachable('should have thrown')
    } catch (err) {
      expect(err).toBeInstanceOf(StaticDenied)
      expect((err as StaticDenied).status).toBe(503)
      expect((err as Error).message).not.toContain('SENTINEL_BAD_JSON_BODY')
    }
  })

  it('enforces limit on null-body Response fallback via arrayBuffer()', async () => {
    const oversized = {
      headers: new Headers(),
      body: null,
      arrayBuffer: async () => new Uint8Array(200).buffer,
    } as unknown as Response
    await expect(readBoundedJson(oversized, 100)).rejects.toMatchObject({ status: 503 })

    const okBytes = new TextEncoder().encode('{"ok":true}')
    const valid = {
      headers: new Headers(),
      body: null,
      arrayBuffer: async () => okBytes.buffer,
    } as unknown as Response
    await expect(readBoundedJson(valid, 100)).resolves.toEqual({ ok: true })
  })
})
