import { useEffect, useState } from 'react'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import {
  Gauge, House, Map, Mic, Monitor, Moon, Play, RefreshCw, SkipForward, Sun, Volume1, Volume2, VolumeX,
} from 'lucide-react'
import { AccountSection } from './AccountSection'
import { readBoundedJson } from './boundedJson'
import { api } from './config'
import { currentToken } from './session'
import { cockpitSettings, type CockpitSettings } from './settings'

type Props = { session: Session; client: SupabaseClient }
type Copy = CockpitSettings['appearance' | 'controls']
const denied = 'Your session changed or expired. Reload the page or sign in again.'
const unavailable = 'Cockpit settings are unavailable. Check your connection and try again.'
const icons = {
  Voice: Mic, Home: House, Maps: Map, Softer: Volume1, Louder: Volume2, Mute: VolumeX, Play, Next: SkipForward,
}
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
  const owner = session.user.id
  useEffect(() => {
    const request = new AbortController()
    setBusy(true)
    let timer = window.setTimeout(() => {
      request.abort()
      finish(unavailable)
    }, 12_000)
    function finish(next: CockpitSettings | string) {
      clearTimeout(timer)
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
  }, [attempt, client, owner, session.access_token])

  const data = typeof result === 'string' ? null : result
  return (
    <>
      <div className="linked-tools">
        <span role="status">{!result ? 'Checking settings…' : 'Cloud backup'}</span>
        <button className="text-link" aria-disabled={busy} onClick={() => {
          if (!busy) { show(null); refresh(n => n + 1) }
        }}>
          <RefreshCw size={16} aria-hidden="true" />
          Refresh settings
        </button>
      </div>
      <div role="alert">{typeof result === 'string' && result}</div>
      {data && <>
        <Category title="Appearance" copy={data.appearance} />
        <Category title="Driving controls" copy={data.controls} />
        {data.appearance.revision === null && data.controls.revision === null
          ? <p>On a linked Android panel, open <b>Cloud backup</b> and allow a category.
              Choose <b>Preview local backup</b> and review the settings before uploading.</p>
          : <p>On your linked Android panel, open <b>Cloud backup</b> and allow a category.
              Select <b>Review cloud copies</b>, resolve any competing versions, then
              choose <b>Restore on this panel</b>. Restoring a deletion resets that category to its defaults.</p>}
      </>}
    </>
  )
}

function Category({ title, copy }: { title: string; copy: Copy }) {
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
  return <>
    <b>{value.miles ? 'Miles' : 'Kilometers'}</b> · {value.rightDriver ? 'Right' : 'Left'}-hand drive
    <ol aria-label="Saved dock order" className="settings-dock">
      {value.order.map(name => {
        const Icon = icons[name]
        return <li key={name}><Icon size={19} aria-hidden="true" />{name}</li>
      })}
    </ol>
  </>
}
