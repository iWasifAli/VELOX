import { useEffect, useState, type ReactNode } from 'react'
import type { Session } from '@supabase/supabase-js'
import { ChevronDown, type LucideIcon } from 'lucide-react'
import { timerDelay } from './session'

type Props = {
  session: Session
  icon: LucideIcon
  title: string
  label?: string
  children: ReactNode
}

// A token rotation keeps the same owner's review open. Changing owner or hiding closes it.
export function AccountSection({ session, icon: Icon, title, label, children }: Props) {
  const [active, setActive] = useState<string | null>(null)
  const open = active === session.user.id
  useEffect(() => {
    if (!open) { setActive(null); return }
    const close = () => setActive(null)
    const timer = window.setTimeout(close, timerDelay((session.expires_at ?? 0) * 1000))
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
        <button aria-expanded={open} onClick={() => setActive(open ? null : session.user.id)}>
          <Icon size={21} aria-hidden="true" />
          {title}
          <ChevronDown size={20} aria-hidden="true" />
        </button>
      </h2>
      {open && children}
    </section>
  )
}
