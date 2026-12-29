import { z } from 'zod'

const receipt = z.uuid()
const trackId = z.string().regex(/^[a-zA-Z0-9_-]{1,64}$/)
const text = z
  .string()
  .trim()
  .min(1)
  .refine((value) => Array.from(value).length <= 160)
const song = z.object({ id: trackId, title: text, artist: text })
const result = z.object({
  id: z.uuid(),
  trackId,
  status: z.enum(['pending', 'queued', 'unavailable']),
})
export const session = z
  .object({
    status: z.enum(['pending', 'approved']),
    label: z.string().trim().min(1).max(80),
    expiresAt: z.iso.datetime({ offset: true }),
    tracks: z.array(song).max(250),
    requests: z.array(result),
  })
  .refine((data) => {
    if (data.status === 'pending') return !data.tracks.length && !data.requests.length
    return new Set(data.tracks.map((item) => item.id)).size === data.tracks.length
  })
export type Room = z.infer<typeof session>
export type Submission = Pick<z.infer<typeof result>, 'id' | 'trackId'>
export type Entry = Submission & { status: 'sending' | 'retry' | z.infer<typeof result>['status'] }
export type End = 'invalid' | 'blocked' | 'ended' | 'expired' | 'missing'

const key = 'velox.passenger.receipt'
export function parseReceipt(fragment: string) {
  const value = /^#request=([a-f0-9-]+)$/i.exec(fragment)?.[1]
  return receipt.safeParse(value).data
}

export function forgetReceipt() {
  try {
    sessionStorage.removeItem(key)
  } catch {
    /* Browser storage can be disabled. */
  }
}

export function readReceipt() {
  const hash = location.hash
  // Strip any fragment before the first request, including malformed handoffs.
  history.replaceState(null, '', location.pathname)
  if (hash) {
    forgetReceipt()
    const id = parseReceipt(hash)
    if (id) {
      try {
        sessionStorage.setItem(key, id)
      } catch {
        /* Stay in memory for this page. */
      }
    }
    return id
  }
  try {
    return receipt.safeParse(sessionStorage.getItem(key)).data
  } catch {
    return undefined
  }
}

export function secureOrigin(value?: string) {
  try {
    const url = new URL(value || '')
    if (url.protocol === 'https:' && url.origin === value) return value
  } catch {
    /* No implicit or insecure fallback. */
  }
}

export class HttpError extends Error {
  constructor(
    readonly status: number,
    readonly retrySeconds = 5,
  ) {
    super('Passenger request failed')
  }
}

export function endReason(error: unknown): End | undefined {
  if (!(error instanceof HttpError)) return
  if (error.status === 401 || error.status === 403) return 'blocked'
  if (error.status === 404 || error.status === 410) return 'ended'
}

async function call(url: string, signal: AbortSignal, body?: Submission) {
  const controller = new AbortController()
  const stop = () => controller.abort()
  const timeout = setTimeout(stop, 8000)
  signal.addEventListener('abort', stop)
  try {
    if (signal.aborted) throw new Error('Closed')
    const response = await fetch(url, {
      signal: controller.signal,
      credentials: 'include',
      cache: 'no-store',
      referrerPolicy: 'no-referrer',
      redirect: 'error',
      ...(body && {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }),
    })
    if (response.status !== (body ? 202 : 200)) {
      const retry = Number(response.headers.get('Retry-After'))
      throw new HttpError(response.status, Number.isFinite(retry) && retry > 0 ? retry : 5)
    }
    return await response.json()
  } finally {
    clearTimeout(timeout)
    signal.removeEventListener('abort', stop)
  }
}

export async function getRoom(url: string, signal: AbortSignal) {
  return session.parse(await call(url, signal))
}

export async function submit(url: string, signal: AbortSignal, body: Submission) {
  const accepted = result.parse(await call(url + '/songs', signal, body))
  if (accepted.id !== body.id || accepted.trackId !== body.trackId) throw new Error('Unconfirmed')
  return accepted
}
