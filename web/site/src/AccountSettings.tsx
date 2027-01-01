import { useEffect, useRef, useState, type ReactNode } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import {
  Gauge, Monitor, Moon, Palette, RefreshCw, SlidersHorizontal, Sun,
} from 'lucide-react'
import { AccountSection } from './AccountSection'
import { AppearanceEditor } from './AppearanceEditor'
import { ControlsEditor, ControlsSummary } from './ControlsEditor'
import { readBoundedJson } from './boundedJson'
import { api } from './config'
import { currentToken } from './session'
import { cockpitSettings, editReceipt, type CockpitSettings } from './settings'

type Props = { session: Session; client: SupabaseClient }
type CategoryName = 'appearance' | 'controls'
type Copy = CockpitSettings[CategoryName]
type Backup = { category: CategoryName; revision: string }
type Draft = Backup & { value: NonNullable<Copy['value']> }

function editable(data: CockpitSettings, category: CategoryName): Draft | null {
  const { revision, value, enabledPanels, alternatives } = data[category]
  return revision && value && enabledPanels && !alternatives.length ? { category, revision, value } : null
}

const denied = 'Access changed. Check panel permissions or sign in again.'
const unavailable = 'Cockpit settings are unavailable. Check your connection and try again.'
const uncertain = 'Could not confirm the save. Cancel and check the latest backup before trying again.'
const changed = 'Your cloud backup or panel permission changed. Cancel and review the latest copy.'
const modes = { System: Monitor, Day: Sun, Night: Moon }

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
  const problem = failure || (!data
    ? 'Could not refresh the backup. Check your connection before saving.'
    : base && editable(data, base.category)?.revision !== base.revision ? changed : '')

  async function save(value: Draft['value']) {
    if (!base || !data || problem || write.current) return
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
          expectedAccountId: owner, category: base.category, revision: base.revision, resolve: false, value,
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
    const Icon = look ? Palette : SlidersHorizontal
    return (
      <button className="text-link" aria-haspopup="dialog" onClick={event => {
        editButton.current = event.currentTarget
        setSaved(null)
        fail('')
        edit(draft)
      }}>
        <Icon size={17} aria-hidden="true" />Edit {look ? 'appearance' : 'driving controls'}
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
        <div role="status">Saved to cloud. Restore on your panel to apply.</div>}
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
              choose <b>Restore on this panel</b>. Restoring a deletion resets that category to its defaults.</p>}
      </>}
      {base && ('theme' in base.value
        ? <AppearanceEditor {...editor} original={base.value} />
        : <ControlsEditor {...editor} original={base.value} />)}
    </Dialog.Root>
  )
}

function Category({ title, copy, children }: { title: string; copy: Copy; children?: ReactNode }) {
  const { enabledPanels, revision, value, alternatives } = copy
  return (
    <div role="group" aria-label={title} className="allowance">
      <div className="allowance-head">
        <h3>{title}</h3>
        {enabledPanels ? <b>{enabledPanels} panel{enabledPanels > 1 && 's'} enabled</b> : <span>No panels enabled</span>}
      </div>
      {revision === null ? 'No cloud copy yet.' : <>
        <div className="settings-version">
          <small>Latest copy · Revision {revision}</small>
          <Values value={value} />
        </div>
        {alternatives.map((other, index) => (
          <div className="settings-version" key={index}>
            <small>Competing version {index + 1}</small>
            <Values value={other} />
          </div>
        ))}
      </>}
      {children}
    </div>
  )
}

function Values({ value }: { value: Copy['value'] }) {
  if (value === null) return <b>Deleted</b>
  if ('theme' in value) {
    const Mode = modes[value.light]
    return (
      <div className="settings-look">
        <Mode size={21} aria-hidden="true" />
        <div>
          <b>{value.theme}</b> · {value.light} mode
          <div>{value.brightness ? value.brightness + '% brightness' : 'Panel brightness'}</div>
        </div>
      </div>
    )
  }
  return <ControlsSummary value={value} label="Saved dock order" />
}
