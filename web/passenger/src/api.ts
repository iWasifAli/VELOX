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

export const DEFAULT_RETRY_SECONDS = 5
export const MIN_RETRY_SECONDS = 1
export const MAX_RETRY_SECONDS = 900
export const MAX_ROOM_BYTES = 512 * 1024
export const MAX_SUBMIT_BYTES = 16 * 1024

export function clampRetrySeconds(seconds: number): number {
  if (!Number.isFinite(seconds) || seconds < 0) return DEFAULT_RETRY_SECONDS
  if (seconds === 0) return MIN_RETRY_SECONDS
  return Math.min(MAX_RETRY_SECONDS, Math.max(MIN_RETRY_SECONDS, Math.ceil(seconds)))
}

export function parseRetryAfter(header: string | null, now = Date.now()): number {
  const value = header?.trim()
  if (!value) return DEFAULT_RETRY_SECONDS
  if (/^-?\d+(?:\.\d+)?$/.test(value)) {
    const numeric = Number(value)
    if (numeric === Number.POSITIVE_INFINITY) return MAX_RETRY_SECONDS
    return clampRetrySeconds(numeric)
  }
  const parsed = Date.parse(value)
  if (Number.isFinite(parsed)) {
    const delta = Math.ceil((parsed - now) / 1000)
    return Math.min(MAX_RETRY_SECONDS, Math.max(MIN_RETRY_SECONDS, delta))
  }
  return DEFAULT_RETRY_SECONDS
}

export class HttpError extends Error {
  readonly retrySeconds: number
  constructor(
    readonly status: number,
    retrySeconds = DEFAULT_RETRY_SECONDS,
  ) {
    super('Passenger request failed')
    this.retrySeconds = clampRetrySeconds(retrySeconds)
  }
}

export function endReason(error: unknown): End | undefined {
  if (!(error instanceof HttpError)) return
  if (error.status === 401 || error.status === 403) return 'blocked'
  if (error.status === 404 || error.status === 410) return 'ended'
}

export async function readJsonBounded(response: Response, maxBytes: number): Promise<unknown> {
  const header = response.headers.get('Content-Length')
  if (header !== null) {
    const trimmed = header.trim()
    if (!/^\d+$/.test(trimmed) || Number(trimmed) > maxBytes) {
      await response.body?.cancel().catch(() => {})
      throw new Error('Response too large')
    }
  }
  if (response.body) {
    const reader = response.body.getReader()
    const chunks: Uint8Array[] = []
    let total = 0
    let finished = false
    try {
      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          finished = true
          break
        }
        if (!value) continue
        total += value.byteLength
        if (total > maxBytes) {
          throw new Error('Response too large')
        }
        chunks.push(value)
      }
    } finally {
      if (!finished) {
        await reader.cancel().catch(() => {})
      }
      reader.releaseLock()
    }
    const combined = new Uint8Array(total)
    let offset = 0
    for (const chunk of chunks) {
      combined.set(chunk, offset)
      offset += chunk.byteLength
    }
    return JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(combined))
  }
  const buffer = await response.arrayBuffer()
  if (buffer.byteLength > maxBytes) {
    throw new Error('Response too large')
  }
  return JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(new Uint8Array(buffer)))
}

async function call(url: string, signal: AbortSignal, maxBytes: number, body?: Submission) {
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
      const retry = parseRetryAfter(response.headers.get('Retry-After'))
      await response.body?.cancel().catch(() => {})
      throw new HttpError(response.status, retry)
    }
    return await readJsonBounded(response, maxBytes)
  } finally {
    clearTimeout(timeout)
    signal.removeEventListener('abort', stop)
  }
}

export async function getRoom(url: string, signal: AbortSignal) {
  return session.parse(await call(url, signal, MAX_ROOM_BYTES))
}

export async function submit(url: string, signal: AbortSignal, body: Submission) {
  const accepted = result.parse(await call(url + '/songs', signal, MAX_SUBMIT_BYTES, body))
  if (accepted.id !== body.id || accepted.trackId !== body.trackId) throw new Error('Unconfirmed')
  return accepted
}
