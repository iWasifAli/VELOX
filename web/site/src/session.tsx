import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { hasAuth, publicKey, supabaseUrl } from './config'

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
        const instance = createClient(supabaseUrl!, publicKey!, {
          auth: {
            persistSession: true,
            storage: {
              getItem: (key) => store.getItem(localKey(key)),
              setItem: (key, value) => store.setItem(localKey(key), value),
              removeItem: (key) => store.removeItem(localKey(key)),
            },
            detectSessionInUrl: false,
            storageKey: channel,
          },
        })
        setClient(instance)
        const { data } = instance.auth.onAuthStateChange((_event, next) => {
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
