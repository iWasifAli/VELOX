import { useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { ChevronDown, Download, ShieldCheck, Trash2 } from 'lucide-react'
import { z } from 'zod'
import { api } from './config'

const sections = ['panels', 'passengerSessions', 'usage', 'overrides', 'permissions', 'backups'] as const
const cursor = z.object({
  section: z.enum(sections),
  revision: z.int().nonnegative(),
  offset: z.int().nonnegative(),
})
const exportPage = z.object({
  accountId: z.string().min(1),
  email: z.email(),
  section: z.enum(sections),
  entries: z.array(z.record(z.string(), z.unknown())).max(100),
  next: cursor.nullable(),
})
type Props = { session: Session; client: SupabaseClient }

export function AccountPrivacy({ session, client }: Props) {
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
  if (!api) return <p>Account export and deletion are unavailable on this site.</p>
  return (
    <section className="linked" aria-label="Privacy controls">
      <h2>
        <button aria-expanded={open} onClick={() => setActive(open ? null : session)}>
          <ShieldCheck size={21} aria-hidden="true" />
          Privacy and data
          <ChevronDown size={20} aria-hidden="true" />
        </button>
      </h2>
      {open && <Actions client={client} session={session} />}
    </section>
  )
}

function Actions({ session, client }: Props) {
  const active = useRef<AbortController | null>(null)
  const [progress, setProgress] = useState('')
  const [error, setError] = useState('')
  const [dialog, setDialog] = useState(false)
  const [word, setWord] = useState('')
  const busy = progress !== ''
  useEffect(() => () => {
    active.current?.abort()
    active.current = null
  }, [])

  async function run(remove: boolean) {
    if (!api || active.current || (remove && (!dialog || word !== 'DELETE'))) return
    const request = new AbortController()
    active.current = request
    setError('')
    setProgress(remove ? 'Requesting deletion…' : 'Preparing download…')
    let message = remove
      ? 'Could not confirm deletion. Check your account before making another request.'
      : 'The download could not finish. Check your connection and try again.'
    async function verify() {
      const { data, error } = await client.auth.getSession()
      const current = data.session
      if (request.signal.aborted) throw new Error()
      if (error || !current || current.user.id !== session.user.id ||
        current.access_token !== session.access_token || (current.expires_at ?? 0) * 1000 <= Date.now()) {
        message = 'Your session changed. Reload and sign in again.'
        throw new Error()
      }
    }
    async function send(payload: object) {
      await verify()
      const timer = window.setTimeout(() => request.abort(), 12000)
      try {
        const response = await fetch(api + (remove ? '/v1/account' : '/v1/account/export'), {
          method: remove ? 'DELETE' : 'POST',
          headers: { Authorization: 'Bearer ' + session.access_token, 'Content-Type': 'application/json' },
          credentials: 'omit',
          cache: 'no-store',
          redirect: 'error',
          signal: request.signal,
          body: JSON.stringify(payload),
        })
        if ([401, 403].includes(response.status))
          message = 'Sign out and sign in with a fresh email code to continue.'
        if (response.status === 409) message = 'Your backups changed. Start a new download.'
        if (response.status === 429) message = 'Too many requests. Wait a minute and try again.'
        if (response.status !== (remove ? 202 : 200)) throw new Error()
        return remove ? null : exportPage.parse(await response.json())
      } finally {
        window.clearTimeout(timer)
      }
    }
    try {
      if (remove) {
        await send({ confirmation: word })
        await verify()
        sessionStorage.removeItem('velox.session')
        sessionStorage.removeItem('velox.scan')
        sessionStorage.setItem('velox.closed', '1')
        window.location.replace(import.meta.env.BASE_URL + 'login')
        return
      }
      const parts: BlobPart[] = ['{"format":"velox-1","pages":[']
      let next: z.infer<typeof cursor> | null = null
      do {
        const page = await send(next ?? {})
        if (!page || page.accountId !== session.user.id || page.email !== session.user.email ||
          page.section !== (next?.section ?? 'panels')) throw new Error()
        if (next) parts.push(',')
        parts.push(new Blob([JSON.stringify({
          accountId: page.accountId, email: page.email, section: page.section, entries: page.entries,
        })]))
        const following = sections[sections.indexOf(page.section) + 1]
        if (page.next) {
          if (next && next.revision !== page.next.revision) throw new Error()
          if (page.next.section === page.section) {
            if (!page.entries.length || page.next.offset !== (next?.offset ?? 0) + page.entries.length)
              throw new Error()
          } else if (page.next.section !== following || page.next.offset !== 0) throw new Error()
        } else if (following) throw new Error()
        next = page.next
      } while (next)
      await verify()
      parts.push(']}')
      const url = URL.createObjectURL(new Blob(parts, { type: 'application/json' }))
      const link = document.createElement('a')
      link.href = url
      link.download = 'velox-account.json'
      link.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch {
      if (active.current === request) setError(message)
    } finally {
      if (active.current === request) {
        active.current = null
        setProgress('')
        setWord('')
      }
    }
  }

  return (
    <>
      <p>For either action, sign in with an email code in the last 10 minutes.</p>
      <p>Your JSON file contains private cloud records, including any backed-up locations and tracks. Keep it on a trusted device.</p>
      <button className="button glass full" disabled={busy} onClick={() => void run(false)}>
        <Download size={18} /> Download my data
      </button>
      {!dialog && <><div role="status">{progress}</div><div role="alert">{error}</div></>}
      <Dialog.Root open={dialog} onOpenChange={(open) => {
        if (busy) return
        setDialog(open)
        setWord('')
        setError('')
      }}>
        <Dialog.Trigger disabled={busy} className="text-link full">
          <Trash2 size={18} /> Delete account
        </Dialog.Trigger>
        <Dialog.Portal>
          <Dialog.Overlay className="overlay" />
          <Dialog.Content className="sheet revoke-panel">
            <Dialog.Title>Delete your account?</Dialog.Title>
            <Dialog.Description>
              This permanently removes the account for <b>{session.user.email}</b>, revokes every
              linked panel and deletes your cloud backups. Remove offline copies separately on each panel.
            </Dialog.Description>
            <p>Access ends immediately. Identity removal can take 24 hours. Disaster recovery copies expire within 30 days.</p>
            <label htmlFor="delete-word">Type DELETE to confirm</label>
            <input id="delete-word" value={word} autoComplete="off" spellCheck={false}
              disabled={busy} onChange={(event) => setWord(event.target.value)} />
            <div role="status">{progress}</div>
            <div role="alert">{error}</div>
            <Dialog.Close disabled={busy} className="button glass full">Cancel</Dialog.Close>
            <button disabled={busy || word !== 'DELETE'} className="button full" onClick={() => void run(true)}>
              Permanently delete account
            </button>
          </Dialog.Content>
        </Dialog.Portal>
      </Dialog.Root>
    </>
  )
}
