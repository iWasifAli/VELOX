import { useEffect, useState, type ReactNode } from 'react'
import type { Session } from '@supabase/supabase-js'
import { ChevronDown, type LucideIcon } from 'lucide-react'

type Props = {
  session: Session
  icon: LucideIcon
  title: string
  label?: string
  children: ReactNode
}

// A session change or a hidden tab unmounts the private content and cancels pending work.
export function AccountSection({ session, icon: Icon, title, label, children }: Props) {
  const [active, setActive] = useState<Session | null>(null)
  const open = active === session
  useEffect(() => {
    if (!open) return
    const close = () => setActive(null)
    const timer = window.setTimeout(close, (session.expires_at ?? 0) * 1000 - Date.now())
    window.addEventListener('pagehide', close)
    document.addEventListener('visibilitychange', close)
    return () => {
      window.clearTimeout(timer)
      window.removeEventListener('pagehide', close)
      document.removeEventListener('visibilitychange', close)
    }
  }, [open, session])
  return (
    <section className="linked" aria-label={label ?? title}>
      <h2>
        <button aria-expanded={open} onClick={() => setActive(open ? null : session)}>
          <Icon size={21} aria-hidden="true" />
          {title}
          <ChevronDown size={20} aria-hidden="true" />
        </button>
      </h2>
      {open && children}
    </section>
  )
}
