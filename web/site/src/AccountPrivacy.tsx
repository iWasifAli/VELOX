import { useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { Download, ShieldCheck, Trash2 } from 'lucide-react'
import { z } from 'zod'
import { readBoundedJson, ResponseTooLargeError } from './boundedJson'
import { api } from './config'
import { AccountSection } from './AccountSection'
import { currentToken, endSession } from './session'

export const EXPORT_PAGE_MAX_BYTES = 2 * 1024 * 1024
export const MAX_EXPORT_PAGES = 500
export const MAX_EXPORT_BYTES = 32 * 1024 * 1024
export const exportTooLargeMessage =
  'Your account export exceeds the browser download limit. Remove old cloud backups or contact support.'

export class ExportLimitError extends Error {
  constructor(message = exportTooLargeMessage) {
    super(message)
    this.name = 'ExportLimitError'
  }
}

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
export type ExportCursor = z.infer<typeof cursor>
export type ExportPage = z.infer<typeof exportPage>

const encoder = new TextEncoder()

export async function collectExportParts(
  fetchPage: (next: ExportCursor | null) => Promise<ExportPage | null>,
  account: { id: string; email?: string | null },
  limits = { maxPages: MAX_EXPORT_PAGES, maxBytes: MAX_EXPORT_BYTES },
): Promise<BlobPart[]> {
  const header = '{"format":"velox-1","pages":['
  const footer = ']}'
  const parts: BlobPart[] = [header]
  let totalBytes = encoder.encode(header + footer).byteLength
  if (totalBytes > limits.maxBytes) throw new ExportLimitError()
  let pages = 0
  let next: ExportCursor | null = null
  do {
    pages += 1
    if (pages > limits.maxPages) throw new ExportLimitError()
    const page = await fetchPage(next)
    if (!page || page.accountId !== account.id || page.email !== account.email ||
      page.section !== (next?.section ?? 'panels')) throw new Error()
    const serialized = JSON.stringify({
      accountId: page.accountId, email: page.email, section: page.section, entries: page.entries,
    })
    totalBytes += (next ? 1 : 0) + encoder.encode(serialized).byteLength
    if (totalBytes > limits.maxBytes) throw new ExportLimitError()
    if (next) parts.push(',')
    parts.push(new Blob([serialized]))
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
  parts.push(footer)
  return parts
}
type Props = { session: Session; client: SupabaseClient }

export function AccountPrivacy({ session, client }: Props) {
  if (!api) return <p>Account export and deletion are unavailable on this site.</p>
  return (
    <AccountSection session={session} icon={ShieldCheck} title="Privacy and data" label="Privacy controls">
      <Actions client={client} session={session} />
    </AccountSection>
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
      const token = await currentToken(client, session.user.id)
      if (request.signal.aborted) throw new Error()
      if (!token) {
        message = 'Your session changed. Reload and sign in again.'
        throw new Error()
      }
      return token
    }
    async function send(payload: object, token: string) {
      const timer = window.setTimeout(() => request.abort(), 12000)
      try {
        const response = await fetch(api + (remove ? '/v1/account' : '/v1/account/export'), {
          method: remove ? 'DELETE' : 'POST',
          headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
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
        return remove ? null : exportPage.parse(await readBoundedJson(response, EXPORT_PAGE_MAX_BYTES))
      } finally {
        window.clearTimeout(timer)
      }
    }
    try {
      if (remove) {
        const token = await verify()
        await send({ confirmation: word }, token)
        await endSession(client, token)
        return
      }
      const parts = await collectExportParts(
        async (next) => send(next ?? {}, await verify()),
        { id: session.user.id, email: session.user.email },
      )
      await verify()
      const url = URL.createObjectURL(new Blob(parts, { type: 'application/json' }))
      const link = document.createElement('a')
      link.href = url
      link.download = 'velox-account.json'
      link.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (e) {
      if (e instanceof ExportLimitError || e instanceof ResponseTooLargeError)
        message = exportTooLargeMessage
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
