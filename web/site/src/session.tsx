import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { hasAuth, publicKey, supabaseUrl } from './config'

// A refreshed credential is valid only after the same tab's auth client reports it.
const latest = new WeakMap<SupabaseClient, Session | null>()
const ending = new WeakSet<SupabaseClient>()

export async function currentToken(client: SupabaseClient, owner: string) {
  const result = await client.auth.getSession().catch(() => null)
  const active = result?.data.session
  const reported = latest.get(client)
  if (result?.error || ending.has(client) || !active || active.user.id !== owner ||
      reported?.user.id !== owner || active.access_token !== reported.access_token ||
      !((active.expires_at ?? 0) * 1000 > Date.now())) return null
  return active.access_token
}

// Do not allow late refresh writes or a SIGNED_OUT navigation to race the final redirect.
export async function endSession(client: SupabaseClient, deletedToken?: string) {
  const closed = deletedToken !== undefined
  if (ending.has(client)) return
  ending.add(client)
  let timer: number | undefined
  let warning = true
  try {
    const result = await Promise.race([
      // Bind revocation to the credential that authorized this deletion. This SDK
      // call uses the public project key and the supplied user token only.
      closed
        ? client.auth.admin.signOut(deletedToken, 'global')
        : client.auth.signOut({ scope: 'local' }),
      new Promise<null>(resolve => { timer = window.setTimeout(() => resolve(null), 5000) }),
    ])
    warning = !result || !!result.error
  } catch {
    // Report uncertainty even when the local session can be removed.
  } finally {
    clearTimeout(timer)
    latest.delete(client)
    const warningHash = closed ? '#closed-warning' : '#signout-warning'
    let fallback = ''
    for (const key of ['velox.session', 'velox.scan']) {
      try {
        sessionStorage.removeItem(key)
      } catch {
        warning = true
        try { sessionStorage.setItem(key, '') } catch { fallback = warningHash }
      }
    }
    try {
      if (closed) sessionStorage.setItem('velox.closed', '1')
      if (warning) sessionStorage.setItem('velox.signout-warning', '1')
    } catch {
      fallback = warningHash
    }
    window.location.replace(import.meta.env.BASE_URL + 'login' + fallback)
  }
}

export const timerDelay = (deadline: number) =>
  Math.min(2_147_483_647, Math.max(0, deadline - Date.now()))

const SessionContext = createContext<{
  session: Session | null
  client: SupabaseClient | null
  loading: boolean
}>({ session: null, client: null, loading: false })

export function SessionProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const [client, setClient] = useState<SupabaseClient | null>(null)
  const [loading, setLoading] = useState(hasAuth)
  useEffect(() => {
    if (!hasAuth) return
    let unsubscribe = () => {}
    let stopped = false
    import('@supabase/supabase-js')
      .then(({ createClient }) => {
        if (stopped) return
        // Supabase also uses storageKey for cross-tab broadcasts. Isolate that
        // channel per page while keeping sessionStorage stable across reloads.
        const channel = 'velox.' + crypto.randomUUID()
        const localKey = (key: string) => key.replace(channel, 'velox.session')
        const store = window.sessionStorage
        // If storage became read-only during logout, never restore a stranded grant.
        const saved = store.getItem('velox.session')
        if (saved && ['#closed-warning', '#signout-warning'].includes(location.hash)) {
          setLoading(false)
          return
        }
        const instance: SupabaseClient = createClient(supabaseUrl!, publicKey!, {
          auth: {
            persistSession: true,
            storage: {
              getItem: (key) => store.getItem(localKey(key)),
              setItem: (key, value) => { if (!ending.has(instance)) store.setItem(localKey(key), value) },
              removeItem: (key) => store.removeItem(localKey(key)),
            },
            detectSessionInUrl: false,
            storageKey: channel,
          },
        })
        setClient(instance)
        const { data } = instance.auth.onAuthStateChange((_event, next) => {
          if (ending.has(instance)) return
          latest.set(instance, next)
          setSession(next)
          setLoading(false)
        })
        unsubscribe = () => data.subscription.unsubscribe()
      })
      .catch(() => setLoading(false))
    return () => {
      stopped = true
      unsubscribe()
    }
  }, [])
  return (
    <SessionContext.Provider value={{ client, session, loading }}>{children}</SessionContext.Provider>
  )
}
export function useSession() {
  return useContext(SessionContext)
}
