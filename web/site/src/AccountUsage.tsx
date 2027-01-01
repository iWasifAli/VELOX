import { useEffect, useState } from 'react'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { ChartNoAxesColumn, RefreshCw } from 'lucide-react'
import { AccountSection } from './AccountSection'
import { readBoundedJson } from './boundedJson'
import { api } from './config'
import { usage, validFor, type Usage } from './usage'

const USAGE_MAX_BYTES = 32 * 1024

type Props = { session: Session; client: SupabaseClient }
const names = {
  traffic: 'Live traffic', weather: 'Weather', passenger: 'Passenger hosting', storage: 'Backup storage',
}
const states = { available: 'Available', paused: 'Paused', exhausted: 'Limit reached' }
const amount = new Intl.NumberFormat('en-US', { maximumFractionDigits: 7 })
const expired = 'Usage has changed or expired. Refresh usage to check again.'
const denied = 'Your session changed or expired. Reload the page or sign in again.'

export function AccountUsage({ session, client }: Props) {
  if (!api) return <p>Service usage is unavailable on this site.</p>
  return (
    <AccountSection session={session} icon={ChartNoAxesColumn} title="Service usage">
      <UsageDetails session={session} client={client} />
    </AccountSection>
  )
}

function UsageDetails({ session, client }: Props) {
  const [revision, refresh] = useState(0)
  const [result, show] = useState<Usage | string | null>(null)
  useEffect(() => {
    const request = new AbortController()
    const started = performance.now()
    let errorMessage = 'Service usage is unavailable. Check your connection and try again.'
    let timeout = window.setTimeout(() => {
      request.abort()
      show(errorMessage)
    }, 12_000)
    async function verify() {
      const { data, error } = await client.auth.getSession()
      const current = data.session
      if (request.signal.aborted) throw new Error()
      if (error || !current || current.user.id !== session.user.id ||
          current.access_token !== session.access_token || (current.expires_at ?? 0) * 1000 <= Date.now()) {
        errorMessage = denied
        throw new Error()
      }
    }
    async function load() {
      try {
        await verify()
        const response = await fetch(api + '/v1/usage', {
          headers: { Authorization: 'Bearer ' + session.access_token },
          credentials: 'omit', cache: 'no-store', redirect: 'error', signal: request.signal,
        })
        if (response.status === 401 || response.status === 403) errorMessage = denied
        if (response.status !== 200) throw new Error()
        const snapshot = usage.parse(await readBoundedJson(response, USAGE_MAX_BYTES))
        await verify()
        clearTimeout(timeout)
        const remaining = validFor(snapshot) - (performance.now() - started)
        if (remaining <= 0) return show(expired)
        show(snapshot)
        timeout = window.setTimeout(() => show(expired), remaining)
      } catch {
        clearTimeout(timeout)
        if (!request.signal.aborted) show(errorMessage)
      }
    }
    void load()
    return () => {
      clearTimeout(timeout)
      request.abort()
    }
  }, [client, session, revision])

  const data = typeof result === 'string' ? null : result
  return (
    <>
      <div className="linked-tools">
        <span>Across all your panels</span>
        <button className="text-link" aria-disabled={!result} onClick={() => {
          if (result) { show(null); refresh(n => n + 1) }
        }}>
          <RefreshCw size={16} aria-hidden="true" />
          Refresh usage
        </button>
      </div>
      <div role="status">
        {!result ? 'Checking usage…' : data && <>Checked <Utc time={data.asOf} /></>}
      </div>
      <div role="alert">{typeof result === 'string' && result}</div>
      {data && (
        <>
          {(Object.keys(names) as Array<keyof typeof names>).map(key =>
            <Allowance key={key} title={names[key]} item={data.services[key]} />
          )}
          <p>Limits apply to your account. Live information also needs a supported region and fresh data.</p>
        </>
      )}
    </>
  )
}

function Utc({ time }: { time: string }) {
  return <time dateTime={time}>{new Date(time).toISOString().slice(0, 19).replace('T', ' ')} UTC</time>
}

function Allowance({ title, item }: { title: string; item: Usage['services'][keyof typeof names] }) {
  const { status, used, limit, remaining, period, unit, resetAt, overrideExpiresAt } = item
  return (
    <div role="group" aria-label={title} className="allowance" data-state={status}>
      <div className="allowance-head"><h3>{title}</h3><b>{states[status]}</b></div>
      {amount.format(used)} of {amount.format(limit)} {unit} used
      <progress aria-hidden="true" max={Math.max(limit, 1)} value={Math.min(used, limit)} />
      <strong>{amount.format(remaining)} {period === 'storage' ? 'MiB free' : 'remaining'}</strong>
      {resetAt && <div>{period === 'daily' ? 'Daily' : 'Monthly'} reset <Utc time={resetAt} /></div>}
      {overrideExpiresAt && <div>Custom limit ends <Utc time={overrideExpiresAt} /></div>}
      {period === 'storage' && (
        <div>Storage has no scheduled reset. To free space, open Cloud backup on your panel,
          review saved copies and choose Delete cloud item. Check the effect on future restores first.</div>
      )}
    </div>
  )
}
