import { describe, test, expect, vi, afterEach } from 'vitest'
import { secureOrigin, session, parseReceipt, submit, getRoom, HttpError, endReason } from './api'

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
