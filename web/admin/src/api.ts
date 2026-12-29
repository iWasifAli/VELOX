import type { z } from 'zod'
import { snapshotSchema, type Snapshot } from './model'

export const demo = import.meta.env.DEV && import.meta.env.MODE === 'demo'
export const enabled = demo || import.meta.env.VITE_ADMIN_ENABLED === 'true'
export class Denied extends Error {
  constructor(public status: number) {
    super('Administrative access unavailable')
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
    if ([401, 403, 428].includes(response.status)) throw new Denied(response.status)
    if (!response.ok) throw new Error('Request failed')
    const data = schema.safeParse(await response.json())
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
