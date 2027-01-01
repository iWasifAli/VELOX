import { useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { Gauge, GitMerge, Palette, RefreshCw, SlidersHorizontal } from 'lucide-react'
import { AccountSection } from './AccountSection'
import { AppearanceEditor } from './AppearanceEditor'
import { ControlsEditor } from './ControlsEditor'
import { Category, ConflictDialog } from './SettingCopies'
import { readBoundedJson } from './boundedJson'
import { api } from './config'
import { currentToken } from './session'
import { cockpitSettings, editReceipt, type CockpitSettings } from './settings'

type Props = { session: Session; client: SupabaseClient }
type CategoryName = 'appearance' | 'controls'
type Copy = CockpitSettings[CategoryName]
type Backup = { category: CategoryName; revision: string }
type Draft = Backup & (
  | { resolve: false; value: NonNullable<Copy['value']> }
  | { resolve: true; choices: Copy['value'][] }
)

function editable(data: CockpitSettings, category: CategoryName): Draft | null {
  const { revision, value, enabledPanels, alternatives } = data[category]
  if (!revision || !enabledPanels) return null
  if (alternatives.length) return { category, revision, resolve: true, choices: [value, ...alternatives] }
  return value && { category, revision, resolve: false, value }
}

const denied = 'Access changed. Check panel permissions or sign in again.'
const unavailable = 'Cockpit settings are unavailable. Check your connection and try again.'
const uncertain = 'Could not confirm the save. Cancel and check the latest backup before trying again.'
const changed = 'Your cloud backup or panel permission changed. Cancel and review the latest copy.'

export function AccountSettings({ session, client }: Props) {
  if (!api) return <p>Cockpit settings are unavailable on this site.</p>
  return (
    <AccountSection session={session} icon={Gauge} title="Cockpit settings">
      <SettingsDetails client={client} session={session} />
    </AccountSection>
  )
}

function SettingsDetails({ session, client }: Props) {
  const [attempt, refresh] = useState(0)
  const [result, show] = useState<CockpitSettings | string | null>(null)
  const [busy, setBusy] = useState(true)
  const [base, edit] = useState<Draft | null>(null)
  const [failure, fail] = useState('')
  const [saved, setSaved] = useState<Backup | null>(null)
  const [saving, setSaving] = useState(false)
  const write = useRef<AbortController | null>(null)
  const refreshButton = useRef<HTMLButtonElement>(null)
  const editButton = useRef<HTMLButtonElement>(null)
  const owner = session.user.id
  const locked = result === denied
  useEffect(() => () => write.current?.abort(), [])
  useEffect(() => {
    if (saving || locked) return
    const request = new AbortController()
    setBusy(true)
    let timer = window.setTimeout(() => {
      request.abort()
      finish(unavailable)
    }, 12_000)
    function finish(next: CockpitSettings | string) {
      clearTimeout(timer)
      if (next === denied) edit(null)
      show(next)
      setBusy(false)
      if (next !== denied) timer = window.setTimeout(() => refresh(n => n + 1), 15_000)
    }
    async function load() {
      try {
        const token = await currentToken(client, owner)
        if (request.signal.aborted) return
        if (!token || token !== session.access_token) return finish(denied)
        const response = await fetch(api + '/v1/account/settings', {
          headers: { Authorization: 'Bearer ' + token },
          credentials: 'omit', cache: 'no-store', redirect: 'error', signal: request.signal,
        })
        if (request.signal.aborted) return
        if (response.status === 401 || response.status === 403) return finish(denied)
        if (response.status !== 200) throw new Error()
        const data = cockpitSettings.parse(await readBoundedJson(response, 16 * 1024))
        const current = await currentToken(client, owner)
        if (!request.signal.aborted) finish(current === token && data.accountId === owner ? data : denied)
      } catch {
        if (!request.signal.aborted) finish(unavailable)
      }
    }
    void load()
    return () => {
      request.abort()
      clearTimeout(timer)
    }
  }, [attempt, client, owner, session.access_token, saving, locked])

  const data = typeof result === 'string' ? null : result
  const available = base && data && editable(data, base.category)
  const problem = failure || (!data
    ? 'Could not refresh the backup. Check your connection before saving.'
    : available?.revision !== base?.revision || available?.resolve !== base?.resolve ? changed : '')

  async function save(value: Copy['value']) {
    if (!base || !data || problem || write.current) return
    if (base.resolve ? !base.choices.includes(value) : !value) return
    if (!navigator.onLine) return fail('You’re offline. Cancel, reconnect and check the latest backup.')
    const request = new AbortController()
    write.current = request
    setSaving(true)
    const timeout = window.setTimeout(() => {
      request.abort()
      finish(uncertain)
    }, 12_000)
    request.signal.addEventListener('abort', () => clearTimeout(timeout), { once: true })
    function finish(error: string) {
      clearTimeout(timeout)
      write.current = null
      setSaving(false)
      if (error === denied) {
        edit(null)
        show(denied)
        setBusy(false)
      } else {
        // Require a fresh read even if a committed write lost its reply.
        show(null)
        fail(error)
      }
    }
    try {
      const token = await currentToken(client, owner)
      if (request.signal.aborted) return
      if (!token || token !== session.access_token) return finish(denied)
      const response = await fetch(api + '/v1/account/settings/edit', {
        method: 'POST', credentials: 'omit', cache: 'no-store', redirect: 'error', signal: request.signal,
        headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
        body: JSON.stringify({
          expectedAccountId: owner, category: base.category, revision: base.revision, resolve: base.resolve, value,
        }),
      })
      if (request.signal.aborted) return
      if (response.status === 401 || response.status === 403) return finish(denied)
      const receipt = response.status === 200
        ? editReceipt.parse(await readBoundedJson(response, 1024)) : null
      const current = await currentToken(client, owner)
      if (request.signal.aborted) return
      if (current !== token) return finish(denied)
      if (response.status === 409) return finish(changed)
      if (response.status === 429) return finish('Storage is paused or a limit was reached. Check Service usage.')
      if (!receipt || BigInt(receipt.revision) <= BigInt(base.revision)) return finish(uncertain)
      setSaved({ category: base.category, revision: receipt.revision })
      edit(null)
      finish('')
    } catch {
      if (!request.signal.aborted) finish(uncertain)
    }
  }

  function editAction(category: CategoryName) {
    const draft = data && editable(data, category)
    if (!draft) return null
    const look = category === 'appearance'
    const Icon = draft.resolve ? GitMerge : look ? Palette : SlidersHorizontal
    return (
      <button className="text-link" aria-haspopup="dialog" onClick={event => {
        editButton.current = event.currentTarget
        setSaved(null)
        fail('')
        edit(draft)
      }}>
        <Icon size={17} aria-hidden="true" />{draft.resolve ? 'Resolve' : 'Edit'} {look ? 'appearance' : 'driving controls'}
      </button>
    )
  }

  function restoreFocus() {
    const button = editButton.current
    if (button?.isConnected) button.focus()
    else refreshButton.current?.focus()
  }

  const editor = { saving, error: problem, save, restoreFocus }
  return (
    <Dialog.Root open={!!base} onOpenChange={open => { if (!open && !saving) edit(null) }}>
      <div className="linked-tools">
        <span role="status">{!result ? 'Checking settings…' : 'Cloud backup'}</span>
        <button className="text-link" ref={refreshButton} aria-disabled={busy} onClick={() => {
          if (!busy) { show(null); refresh(n => n + 1) }
        }}>
          <RefreshCw size={16} aria-hidden="true" />
          Refresh settings
        </button>
      </div>
      <div role="alert">{typeof result === 'string' && result}</div>
      {saved && saved.revision === data?.[saved.category].revision &&
        <div role="status">Saved to cloud. {data[saved.category].value === null
          ? 'Deletion kept. Restoring it on Android resets this category to its defaults.'
          : 'Open Settings on the panel to check for changes.'}</div>}
      {data && <>
        <Category title="Appearance" copy={data.appearance}>
          {editAction('appearance')}
        </Category>
        <Category title="Driving controls" copy={data.controls}>
          {editAction('controls')}
        </Category>
        {data.appearance.revision === null && data.controls.revision === null
          ? <p>On a linked Android panel, open <b>Cloud backup</b> and allow a category.
              Choose <b>Preview local backup</b> and review the settings before uploading.</p>
          : <p>On your linked Android panel, open <b>Cloud backup</b> and allow a category.
              Select <b>Review cloud copies</b>, resolve any competing versions, then
              choose <b>Restore on this panel</b>. Restoring a deletion resets that category to its defaults.
              For future changes, you can enable <b>Receive future changes automatically</b> on each supported panel.</p>}
      </>}
      {base && (base.resolve
        ? <ConflictDialog {...editor} choices={base.choices} category={base.category} />
        : 'theme' in base.value
          ? <AppearanceEditor {...editor} original={base.value} />
          : <ControlsEditor {...editor} original={base.value} />)}
    </Dialog.Root>
  )
}
