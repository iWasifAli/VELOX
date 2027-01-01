import { useEffect, useState } from 'react'
import { readBoundedJson } from './boundedJson'
import metadata from './parked-preview.json'
import { parkedPreview } from './parkedPreview'
import { stableRelease } from './stable'

const RELEASE_MAX_BYTES = 32 * 1024

export type Offer = NonNullable<ReturnType<typeof stableRelease>>
type State = Offer | 'pending' | 'offline' | 'checking' | 'unavailable'
const disabled = import.meta.env.MODE === 'pages' || import.meta.env.MODE === 'development'

const bundled = parkedPreview(metadata)

function releaseState(value: unknown): State {
  const stable = stableRelease(value)
  if (stable) return stable
  if (!value || typeof value !== 'object' || !('preview' in value) || Object.keys(value).length !== 1)
    return 'unavailable'
  if (!bundled && value.preview === null) return 'pending'
  const live = parkedPreview(value.preview)
  return live && bundled && live.url === bundled.url && live.sha === bundled.sha && live.size === bundled.size
    ? 'pending' : 'unavailable'
}

// Only Home and Download mount this hook. The public preview has no release function.
export function useRelease() {
  const [state, setState] = useState<State>(disabled ? 'pending' : 'checking')
  const [attempt, retry] = useState(0)
  useEffect(() => {
    if (disabled) return
    let request: AbortController | undefined
    let timer: number
    function clear() {
      window.clearTimeout(timer)
      request?.abort()
      request = undefined
    }
    async function check() {
      clear()
      if (!navigator.onLine) return setState('offline')
      setState('checking')
      if (document.hidden) return
      const current = new AbortController()
      request = current
      timer = window.setTimeout(() => current.abort(), 12_000)
      try {
        const response = await fetch('/api/stable', {
          credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer',
          signal: current.signal,
        })
        if (response.status !== 200 || !response.headers.get('content-type')?.startsWith('application/json'))
          throw new Error()
        const value = await readBoundedJson(response, RELEASE_MAX_BYTES)
        if (current === request && !current.signal.aborted)
          setState(releaseState(value))
      } catch {
        if (current === request) setState(navigator.onLine ? 'unavailable' : 'offline')
      } finally {
        if (current === request) {
          window.clearTimeout(timer)
          timer = window.setTimeout(check, 120_000)
        }
      }
    }
    void check()
    document.addEventListener('visibilitychange', check)
    window.addEventListener('online', check)
    window.addEventListener('offline', check)
    return () => {
      clear()
      document.removeEventListener('visibilitychange', check)
      window.removeEventListener('online', check)
      window.removeEventListener('offline', check)
    }
  }, [attempt])
  return { state, retry: () => retry(n => n + 1) }
}
