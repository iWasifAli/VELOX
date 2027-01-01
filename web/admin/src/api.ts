import type { z } from 'zod'
import { snapshotSchema, type Snapshot } from './model'

export const demo = import.meta.env.DEV && import.meta.env.MODE === 'demo'
export const enabled = demo || import.meta.env.VITE_ADMIN_ENABLED === 'true'
export class Denied extends Error {
  constructor(public status: number) {
    super('Administrative access unavailable')
  }
}

export const MAX_ADMIN_JSON_BYTES = 256 * 1024

export async function readBoundedJson(
  response: Response,
  limitBytes = MAX_ADMIN_JSON_BYTES,
): Promise<unknown> {
  const rawLength = response.headers.get('content-length')
  if (rawLength !== null) {
    const trimmed = rawLength.trim()
    if (!/^\d+$/.test(trimmed)) {
      await response.body?.cancel().catch(() => {})
      throw new Denied(503)
    }
    const declared = Number(trimmed)
    if (!Number.isSafeInteger(declared) || declared > limitBytes) {
      await response.body?.cancel().catch(() => {})
      throw new Denied(503)
    }
  }

  let bytes: Uint8Array
  if (response.body) {
    const reader = response.body.getReader()
    const chunks: Uint8Array[] = []
    let total = 0
    let completed = false
    try {
      for (;;) {
        const { done, value } = await reader.read()
        if (done) {
          completed = true
          break
        }
        if (!value || value.byteLength === 0) continue
        total += value.byteLength
        if (total > limitBytes) throw new Denied(503)
        chunks.push(value)
      }
    } finally {
      if (!completed) await reader.cancel().catch(() => {})
      reader.releaseLock()
    }
    bytes = new Uint8Array(total)
    let offset = 0
    for (const chunk of chunks) {
      bytes.set(chunk, offset)
      offset += chunk.byteLength
    }
  } else {
    const buffer = await response.arrayBuffer()
    if (buffer.byteLength > limitBytes) throw new Denied(503)
    bytes = new Uint8Array(buffer)
  }

  try {
    const text = new TextDecoder('utf-8', { fatal: true }).decode(bytes)
    return JSON.parse(text) as unknown
  } catch {
    throw new Denied(503)
  }
}

export async function read<T>(
  path: string,
  schema: z.ZodType<T>,
  signal: AbortSignal,
  session?: Snapshot,
  body?: unknown,
): Promise<T> {
  if (!enabled || (session && Date.parse(session.expiresAt) <= Date.now())) throw new Denied(401)
  const abort = new AbortController()
  const cancel = () => abort.abort()
  signal.throwIfAborted()
  signal.addEventListener('abort', cancel, { once: true })
  const timeout = setTimeout(cancel, 9000)
  try {
    const response = await fetch('/v1/admin/' + path, {
      credentials: 'same-origin',
      cache: 'no-store',
      referrerPolicy: 'no-referrer',
      redirect: 'error',
      method: session ? 'POST' : 'GET',
      signal: abort.signal,
      headers: session ? { 'Content-Type': 'application/json', 'X-CSRF-Token': session.csrf } : undefined,
      body: session ? JSON.stringify(body) : undefined,
    })
    if ([401, 403, 428].includes(response.status)) {
      await response.body?.cancel().catch(() => {})
      throw new Denied(response.status)
    }
    if (!response.ok) {
      await response.body?.cancel().catch(() => {})
      throw new Error('Request failed')
    }
    const data = schema.safeParse(await readBoundedJson(response))
    if (!data.success) throw new Denied(503)
    signal.throwIfAborted()
    return data.data
  } finally {
    signal.removeEventListener('abort', cancel)
    clearTimeout(timeout)
  }
}
export async function snapshot(signal: AbortSignal) {
  const session = await read('snapshot', snapshotSchema, signal)
  if (Date.parse(session.expiresAt) <= Date.now()) throw new Denied(401)
  return session
}
