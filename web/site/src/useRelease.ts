import { useEffect, useState } from 'react'
import { stableRelease } from './stable'

export type Offer = NonNullable<ReturnType<typeof stableRelease>>
type State = Offer | 'pending' | 'offline' | 'checking' | 'unavailable'
const disabled = import.meta.env.MODE === 'pages' || import.meta.env.MODE === 'development'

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
        const value = await response.json()
        if (current === request && !current.signal.aborted)
          setState(value === null ? 'pending' : stableRelease(value) ?? 'unavailable')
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
