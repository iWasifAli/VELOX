import { describe, test, expect, vi, afterEach } from 'vitest'
import {
  DEFAULT_RETRY_SECONDS,
  MAX_RETRY_SECONDS,
  MAX_ROOM_BYTES,
  MAX_SUBMIT_BYTES,
  MIN_RETRY_SECONDS,
  clampRetrySeconds,
  parseRetryAfter,
  readJsonBounded,
  secureOrigin,
  session,
  parseReceipt,
  submit,
  getRoom,
  HttpError,
  endReason,
} from './api'

const id = '0bb2b1bc-fb3d-430a-820b-887c0b04a715'
const url = 'https://api.velox.test/v1/passenger/requests/' + id
const pending = {
  status: 'pending',
  label: 'Guest 037',
  expiresAt: '2030-12-31T23:59:59Z',
  tracks: [],
  requests: [],
}
const track = { id: 'a-3', artist: 'Wave test', title: 'Signal test' }
const approved = { ...pending, status: 'approved', tracks: [track] }
const signal = new AbortController().signal

afterEach(() => vi.unstubAllGlobals())

describe('guest session checks', () => {
  test('accepts only exact HTTPS origins', () => {
    expect(secureOrigin('https://api.velox.test')).toBe('https://api.velox.test')
    for (const value of [
      '',
      'http://api.velox.test',
      'https://a@b.test',
      url,
      '/v1',
      'not an origin',
    ]) {
      expect(secureOrigin(value)).toBeUndefined()
    }
  })

  test('rejects mixed fragments or a raw invitation in place of a receipt', () => {
    expect(parseReceipt('#request=' + id)).toBe(id)
    for (const hash of [
      '',
      '#request=xx',
      '#join=' + id,
      '#pair=' + id,
      '#request=' + id + '&request=' + id,
      '#request=' + id + '&join=other',
    ]) {
      expect(parseReceipt(hash)).toBeUndefined()
    }
  })

  test('refuses catalog exposure while waiting, oversized lists, invalid fields and duplicate song IDs', () => {
    expect(session.parse(pending)).toEqual(pending)
    expect(session.parse(approved)).toEqual(approved)
    for (const response of [
      { ...pending, tracks: [track] },
      { ...pending, requests: [{ id, trackId: 'a', status: 'queued' }] },
      { ...approved, tracks: Array.from({ length: 251 }, (_, i) => ({ ...track, id: String(i) })) },
      { ...approved, tracks: [track, track] },
      { ...approved, tracks: [{ ...track, id: '../' }] },
      { ...approved, expiresAt: 'later' },
    ]) {
      expect(session.safeParse(response).success).toBe(false)
    }
  })

  test('sends only the browser cookie and rejects redirects', async () => {
    const fetch = vi.fn(async () => Response.json(approved))
    vi.stubGlobal('fetch', fetch)
    await expect(getRoom(url, signal)).resolves.toEqual(approved)
    expect(fetch).toHaveBeenCalledWith(url, {
      signal: expect.any(AbortSignal),
      credentials: 'include',
      redirect: 'error',
      referrerPolicy: 'no-referrer',
      cache: 'no-store',
    })
  })

  test('does not treat a receipt for another request as confirmation', async () => {
    vi.stubGlobal('fetch', async () =>
      Response.json({ id, trackId: 'other', status: 'queued' }, { status: 202 }),
    )
    await expect(submit(url, signal, { id, trackId: track.id })).rejects.toThrow('Unconfirmed')
  })

  test('maps terminal guest errors separately from temporary limits', async () => {
    expect(endReason(new HttpError(410))).toBe('ended')
    expect(endReason(new HttpError(403))).toBe('blocked')
    expect(endReason(new HttpError(503))).toBeUndefined()
    vi.stubGlobal(
      'fetch',
      async () => new Response(null, { status: 429, headers: { 'Retry-After': '17' } }),
    )
    await expect(getRoom(url, signal)).rejects.toMatchObject({ status: 429, retrySeconds: 17 })
  })
})

describe('W1 Retry-After parsing and clamping', () => {
  test('clamps numeric Retry-After headers safely', () => {
    expect(parseRetryAfter('9999999999')).toBe(MAX_RETRY_SECONDS)
    expect(parseRetryAfter('0')).toBe(MIN_RETRY_SECONDS)
    expect(parseRetryAfter('-5')).toBe(DEFAULT_RETRY_SECONDS)
    expect(parseRetryAfter('0.001')).toBe(MIN_RETRY_SECONDS)
    expect(parseRetryAfter('1.2')).toBe(2)
    expect(parseRetryAfter('17')).toBe(17)
    expect(parseRetryAfter('  42  ')).toBe(42)
  })

  test('parses HTTP-date Retry-After headers and clamps past and far-future dates', () => {
    const now = Date.UTC(2030, 0, 1, 12, 0, 0)
    expect(parseRetryAfter(new Date(now + 30_000).toUTCString(), now)).toBe(30)
    expect(parseRetryAfter(new Date(now - 60_000).toUTCString(), now)).toBe(MIN_RETRY_SECONDS)
    expect(parseRetryAfter(new Date(now + 30 * 86_400_000).toUTCString(), now)).toBe(
      MAX_RETRY_SECONDS,
    )
  })

  test('falls back to default for missing, empty or garbage Retry-After headers', () => {
    for (const header of [null, '', '   ', 'soon', 'NaN', 'Infinity', '12s']) {
      expect(parseRetryAfter(header)).toBe(DEFAULT_RETRY_SECONDS)
    }
  })

  test('clamps retrySeconds inside HttpError and cancels error response bodies', async () => {
    expect(clampRetrySeconds(Number.NaN)).toBe(DEFAULT_RETRY_SECONDS)
    expect(new HttpError(429, 9999999999).retrySeconds).toBe(MAX_RETRY_SECONDS)
    expect(new HttpError(429, 0).retrySeconds).toBe(MIN_RETRY_SECONDS)
    expect(new HttpError(429, -5).retrySeconds).toBe(DEFAULT_RETRY_SECONDS)
    expect(new HttpError(429, 0.001).retrySeconds).toBe(MIN_RETRY_SECONDS)

    const cancel = vi.fn()
    const body = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(new TextEncoder().encode('sentinel-error-body'))
      },
      cancel,
    })
    vi.stubGlobal(
      'fetch',
      async () => new Response(body, { status: 429, headers: { 'Retry-After': '9999999999' } }),
    )
    await expect(getRoom(url, signal)).rejects.toMatchObject({
      status: 429,
      retrySeconds: MAX_RETRY_SECONDS,
    })
    expect(cancel).toHaveBeenCalledTimes(1)
  })
})

describe('W2 bounded JSON reader', () => {
  test('rejects oversized Content-Length without consuming the stream', async () => {
    let pulled = 0
    const cancel = vi.fn()
    const stream = new ReadableStream<Uint8Array>({
      pull(controller) {
        pulled++
        controller.enqueue(new Uint8Array(64))
      },
      cancel,
    })
    const response = new Response(stream, {
      status: 200,
      headers: { 'Content-Length': '1024' },
    })
    await expect(readJsonBounded(response, 100)).rejects.toThrow('Response too large')
    expect(cancel).toHaveBeenCalledTimes(1)
    expect(pulled).toBe(0)
  })

  test('rejects invalid or negative Content-Length headers', async () => {
    for (const bad of ['-1', 'abc', '12.5']) {
      const cancel = vi.fn()
      const stream = new ReadableStream<Uint8Array>({
        start(controller) {
          controller.enqueue(new TextEncoder().encode('{}'))
          controller.close()
        },
        cancel,
      })
      const response = new Response(stream, { status: 200, headers: { 'Content-Length': bad } })
      await expect(readJsonBounded(response, 100)).rejects.toThrow('Response too large')
      expect(cancel).toHaveBeenCalledTimes(1)
    }
  })

  test('rejects oversized chunked streams without Content-Length and with spoofed small Content-Length', async () => {
    for (const headers of [undefined, { 'Content-Length': '10' }]) {
      let chunksSent = 0
      const cancel = vi.fn()
      const stream = new ReadableStream<Uint8Array>({
        pull(controller) {
          chunksSent++
          if (chunksSent <= 5) {
            controller.enqueue(new Uint8Array(40).fill(97))
          } else {
            controller.close()
          }
        },
        cancel,
      })
      const response = new Response(stream, { status: 200, headers })
      await expect(readJsonBounded(response, 100)).rejects.toThrow('Response too large')
      expect(cancel).toHaveBeenCalledTimes(1)
      expect(chunksSent).toBeLessThanOrEqual(4)
    }
  })

  test('accepts payloads exactly at the byte limit', async () => {
    const payload = JSON.stringify({ ok: true })
    const exactBytes = new TextEncoder().encode(payload).byteLength
    const response = new Response(payload, {
      status: 200,
      headers: { 'Content-Length': String(exactBytes) },
    })
    await expect(readJsonBounded(response, exactBytes)).resolves.toEqual({ ok: true })
  })

  test('rejects getRoom payloads exceeding 512 KiB and submit payloads exceeding 16 KiB', async () => {
    const hugeRoom = JSON.stringify({
      ...approved,
      label: 'A'.repeat(MAX_ROOM_BYTES + 100),
    })
    vi.stubGlobal('fetch', async () => new Response(hugeRoom, { status: 200 }))
    await expect(getRoom(url, signal)).rejects.toThrow('Response too large')

    const hugeSubmit = JSON.stringify({
      id,
      trackId: track.id,
      status: 'pending',
      extra: 'B'.repeat(MAX_SUBMIT_BYTES + 100),
    })
    vi.stubGlobal('fetch', async () => new Response(hugeSubmit, { status: 202 }))
    await expect(submit(url, signal, { id, trackId: track.id })).rejects.toThrow(
      'Response too large',
    )
  })
})
