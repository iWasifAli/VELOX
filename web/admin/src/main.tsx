import { createRoot } from 'react-dom/client'
import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { flexRender, getCoreRowModel, useReactTable, type ColumnDef } from '@tanstack/react-table'
import { motion, MotionConfig } from 'motion/react'
import {
  ArrowRight,
  ArrowUpRight,
  CheckCircle2,
  CloudSun,
  Database,
  History,
  Layers,
  LockKeyhole,
  LogOut,
  Navigation,
  Pause,
  Pencil,
  Play,
  RefreshCw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  UsersRound,
  X,
} from 'lucide-react'
import { z } from 'zod'
import '@fontsource-variable/manrope'
import '@fontsource-variable/space-grotesk'
import '@fontsource/syncopate/latin-700.css'
import { demo, Denied, enabled, read, snapshot } from './api'
import { Review, type Target } from './Review'
import {
  accountId,
  accountSchema,
  auditTarget,
  amount,
  dateTime,
  describe,
  effective,
  names,
  services,
  unit,
  type Account,
  type Audit,
  type Snapshot,
} from './model'
import './styles.css'

const icons = { traffic: Navigation, weather: CloudSun, storage: Database, passenger: UsersRound }
const header = 'Service administration'
const tabs = { services: 'Service limits', releases: 'Releases', audit: 'Audit log' }
type Tab = keyof typeof tabs

function Logo() {
  return (
    <div className="brand">
      <img src={import.meta.env.BASE_URL + 'mark.svg'} alt="" />
      VELOX<span>Admin</span>
    </div>
  )
}
function LogoBar() {
  return demo ? (
    <div className="demo">Local demo · Fictional accounts and releases. No live changes.</div>
  ) : null
}
function Gate({ code, retry }: { code: number; retry: () => void }) {
  const signIn = code === 401 || code === 428
  const title =
    code === 0
      ? 'Checking access'
      : code === 403
        ? 'Access denied'
        : code === 428
          ? 'Second factor required'
          : code === 401
            ? 'Staff sign-in required'
            : code === 423
              ? 'Console locked'
              : 'Administration unavailable'
  return (
    <main className="locked">
      <Logo />
      <section className="lock-panel">
        <LockKeyhole className="seal" />
        <div className="eyebrow">Restricted workspace</div>
        <h1>{title}</h1>
        <p role="status">
          {!enabled
            ? 'This build is not connected to an administrative service. Policy controls remain locked.'
            : code === 0
              ? 'Checking your session and permissions…'
              : code === 403
                ? 'Your current account cannot access this workspace.'
                : code === 423
                  ? 'Check your session again to show administrative information.'
                  : code === 499
                    ? 'Sign-out could not be confirmed. Close this browser on a shared device.'
                    : signIn
                      ? 'Use an authorized staff account and complete multi-factor authentication to continue.'
                      : 'The service could not verify your access. Try again when the service is available.'}
        </p>
        {enabled &&
          code !== 0 &&
          (signIn && !demo ? (
            <a href="/v1/admin/login" className="primary">
              Continue to staff sign-in <ArrowRight />
            </a>
          ) : (
            <button className="primary" onClick={retry}>
              <RefreshCw />
              Check access
            </button>
          ))}
      </section>
    </main>
  )
}

function HistoryList({ events, compact = false }: { events: Audit[]; compact?: boolean }) {
  if (!events.length) return <p className="empty">No recorded changes in this scope.</p>
  return (
    <ol className="timeline">
      {events.map((entry) => (
        <li key={entry.operationId}>
          <div className="event-icon">{entry.service === 'release' ? <Layers /> : <SlidersHorizontal />}</div>
          <div>
            <strong>{entry.service === 'release' ? 'Release policy' : names[entry.service]}</strong>
            <p>
              {auditTarget(entry)} ·{' '}
              {entry.reason}
            </p>
            {!compact && (
              <>
                <div className="compare">
                  <span>{describe(entry.service, entry.before)}</span>
                  <ArrowRight />
                  <b>{describe(entry.service, entry.after)}</b>
                </div>
                <small>Operator {entry.actor}</small>
              </>
            )}
            <time dateTime={entry.time}>{dateTime(entry.time)}</time>
          </div>
        </li>
      ))}
    </ol>
  )
}

type Row = ReturnType<typeof effective>
function Policies({
  session,
  account,
  edit,
}: {
  session: Snapshot
  account?: Account
  edit: (t: Target) => void
}) {
  const scope = session.services!
  const data = useMemo(() => services.map((key) => effective(scope, key, account)), [scope, account])
  const columns = useMemo<ColumnDef<Row>[]>(
    () => [
      {
        header: 'Service',
        cell: ({ row: { original: r } }) => {
          const Icon = icons[r.key]
          return (
            <div className="service">
              <span className={'glyph ' + r.key}>
                <Icon />
              </span>
              <div>
                <strong>{names[r.key]}</strong>
                <small>{r.override ? 'Temporary override' : 'Default allowance'}</small>
              </div>
            </div>
          )
        },
      },
      {
        header: account ? 'Effective allowance' : 'Default per account',
        cell: ({ row: { original: r } }) => (
          <div className="allowance">
            <b>{amount(r.current.value)}</b> {unit(r.key)}
            <small>
              {r.current.period === 'storage'
                ? 'Storage cap'
                : r.current.period === 'monthly'
                  ? 'Monthly'
                  : 'Daily'}
            </small>
            {r.override && <small>Until {dateTime(r.override.expiresAt)}</small>}
          </div>
        ),
      },
      {
        header: account ? 'Usage and reset' : 'Next reset',
        cell: ({ row: { original: r } }) => (
          <div className="usage">
            {account && (
              <>
                <span>
                  {amount(r.used)} used · {amount(r.left)} left
                </span>
                <progress
                  aria-label={names[r.key] + ' usage'}
                  max={r.current.value || 1}
                  value={Math.min(r.used, r.current.value)}
                />
              </>
            )}
            <small>
              {r.reset
                ? dateTime(r.reset)
                : account
                  ? 'Remove unneeded backups to free space.'
                  : 'No automatic reset'}
            </small>
          </div>
        ),
      },
      {
        header: 'Status',
        cell: ({ row: { original: r } }) => (
          <span className={'state ' + (r.status === 'Active' ? 'active' : 'warn')}>{r.status}</span>
        ),
      },
      {
        header: 'Actions',
        cell: ({ row: { original: r } }) => (
          <div className="tools">
            <button
              aria-label={(account ? 'Override ' : 'Edit ') + names[r.key]}
              onClick={() => edit({ kind: account ? 'override' : 'limit', key: r.key, account })}
            >
              <Pencil />
              {account ? 'Override' : 'Edit'}
            </button>
            {account ? (
              r.override && (
                <button
                  aria-label={'Revoke ' + names[r.key] + ' override'}
                  onClick={() => edit({ kind: 'revoke', key: r.key, account })}
                >
                  Revoke
                </button>
              )
            ) : (
              <button
                className="icon"
                aria-label={(r.base.paused ? 'Resume ' : 'Pause ') + names[r.key]}
                title={r.base.paused ? 'Resume' : 'Pause'}
                onClick={() => edit({ kind: 'pause', key: r.key })}
              >
                {r.base.paused ? <Play /> : <Pause />}
              </button>
            )}
          </div>
        ),
      },
    ],
    [account, edit],
  )
  const table = useReactTable({
    columns,
    data,
    autoResetAll: false,
    getCoreRowModel: getCoreRowModel(),
    getRowId: (r) => r.key,
  })
  return (
    <table aria-label="Hosted service limits">
      <thead>
        {table.getHeaderGroups().map((group) => (
          <tr key={group.id}>
            {group.headers.map((h) => (
              <th key={h.id} scope="col">
                {flexRender(h.column.columnDef.header, h.getContext())}
              </th>
            ))}
          </tr>
        ))}
      </thead>
      <tbody>
        {table.getRowModel().rows.map((r) => (
          <tr key={r.id}>
            {r.getVisibleCells().map((c) => (
              <td data-label={c.column.columnDef.header} key={c.id}>
                {flexRender(c.column.columnDef.cell, c.getContext())}
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Console({
  session,
  lock,
  refresh,
  commit,
  message,
}: {
  session: Snapshot
  lock: (e: Denied) => void
  refresh: () => void
  commit: (s: Snapshot) => void
  message: string
}) {
  const [tab, setTab] = useState<Tab>(session.services ? 'services' : 'releases')
  const [editing, edit] = useState<Target>()
  const [account, setAccount] = useState<Account>()
  const [query, setQuery] = useState('')
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  const [signingOut, setSigningOut] = useState(false)
  const [refreshDue, setRefreshDue] = useState(false)
  const controller = useRef(new AbortController())
  const permissions = (Object.keys(tabs) as Tab[]).filter((t) => t === 'audit' || session[t])
  const scope = session.services
  const running = scope ? services.filter((s) => !scope.policies[s].paused).length : 0
  const pending = useRef(0)
  const previous = useRef(session.revision)
  useEffect(() => () => controller.current.abort(), [])
  useEffect(() => {
    if (session.revision !== previous.current) {
      previous.current = session.revision
      setAccount(undefined)
      setQuery('')
      setFailure('')
    }
  }, [session.revision])
  useEffect(() => {
    const times = scope ? [scope.dailyReset, scope.monthlyReset] : []
    if (account)
      for (const item of Object.values(account.usage)) {
        if (item.override)
          times.push(item.override.expiresAt)
      }
    const now = Date.now()
    const next = Math.min(...times.map(Date.parse).filter(time => time > now))
    if (!Number.isFinite(next)) return
    const timer = setTimeout(() => setRefreshDue(true), Math.min(next - now + 100, 2_147_483_647))
    return () => clearTimeout(timer)
  }, [account, scope])
  // Unmounting a pending review can lose a commit receipt or its uncertainty warning.
  useEffect(() => {
    if (refreshDue && !editing && !busy && !signingOut) refresh()
  }, [refreshDue, editing, busy, signingOut, refresh])

  function resetAccount() {
    pending.current++
    setQuery('')
    setAccount(undefined)
    setFailure('')
    setBusy(false)
  }
  async function lookup(e: FormEvent) {
    e.preventDefault()
    if (busy || signingOut) return
    const seq = ++pending.current
    const id = accountId.safeParse(query.trim())
    setAccount(undefined)
    setFailure('')
    if (!id.success) {
      setFailure('Enter a valid account ID.')
      return
    }
    setBusy(true)
    try {
      const details = await read('accounts/lookup', accountSchema, controller.current.signal, session, {
        id: id.data,
      })
      if (details.id !== id.data || details.revision !== session.revision) throw new Error()
      if (seq === pending.current) setAccount(details)
    } catch (e) {
      if (e instanceof Denied) lock(e)
      else if (seq === pending.current)
        setFailure('Account unavailable. Check the ID or refresh the console.')
    } finally {
      if (seq === pending.current) setBusy(false)
    }
  }
  async function logout() {
    if (busy || signingOut) return
    setSigningOut(true)
    try {
      await read(
        'logout',
        z.strictObject({ signedOut: z.literal(true) }),
        controller.current.signal,
        session,
        {},
      )
      lock(new Denied(401))
    } catch {
      lock(new Denied(499))
    }
  }

  return (
    <>
      <header>
        <div className="wrap bar">
          <Logo />
          <div className="operator">
            <ShieldCheck />
            <span>
              {session.actor}
              <small>{demo ? 'Demo operator' : 'MFA verified'}</small>
            </span>
          </div>
          <button className="icon" disabled={busy || signingOut} onClick={logout} aria-label="Sign out" title="Sign out">
            <LogOut />
          </button>
        </div>
      </header>
      <main className="wrap" inert={signingOut}>
        <nav aria-label="Administration">
          {permissions.map((t) => (
            <button
              key={t}
              disabled={signingOut}
              aria-current={tab === t ? 'page' : undefined}
              onClick={() => {
                setTab(t)
                resetAccount()
              }}
            >
              {t === 'services' ? <SlidersHorizontal /> : t === 'audit' ? <History /> : <Layers />}
              {tabs[t]}
            </button>
          ))}
        </nav>
        <motion.section
          key={tab}
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          transition={{ duration: 0.14 }}
        >
          <div className="heading">
            <div>
              <div className="eyebrow">Operations</div>
              <h1>{tabs[tab]}</h1>
              <p>
                {tab === 'services'
                  ? 'Manage hosted allowances across all panels linked to an account.'
                  : tab === 'audit'
                    ? 'Recent changes within your role. Audit records are retained for 180 days.'
                    : 'Review compatibility, staged delivery and pauses for each channel.'}
              </p>
            </div>
            <div className="sync">
              <span>
                Snapshot<time>{dateTime(session.asOf)}</time>
              </span>
              <button className="icon" aria-label="Refresh console" disabled={signingOut || busy} onClick={refresh}>
                <RefreshCw />
              </button>
            </div>
          </div>
          {message && (
            <p role="status" className="success">
              <CheckCircle2 />
              {message}
            </p>
          )}
          {tab === 'services' && scope && (
            <>
              <section className="board">
                <div className="toolbar">
                  <div>
                    <h2>{account ? 'Account ' + account.id : 'Default allowances'}</h2>
                    <p>
                      {account
                        ? 'Usage includes all linked panels.'
                        : amount(scope.accounts) +
                          ' accounts · ' +
                          running +
                          ' of ' +
                          services.length +
                          ' services active'}
                    </p>
                  </div>
                  <div>
                    <form className="lookup" onSubmit={lookup}>
                      <label>
                        <Search />
                        <input
                          type="search"
                          aria-label="Account ID"
                          placeholder="Account ID"
                          autoComplete="off"
                          required
                          disabled={busy}
                          value={query}
                          maxLength={64}
                          onChange={(e) => {
                            setQuery(e.target.value)
                            setFailure('')
                            setAccount(undefined)
                          }}
                        />
                      </label>
                      <button className="primary" disabled={busy}>
                        {busy ? 'Checking…' : 'Find account'}
                      </button>
                      {account && (
                        <button
                          className="icon"
                          type="button"
                          aria-label="Return to defaults"
                          onClick={resetAccount}
                        >
                          <X />
                        </button>
                      )}
                    </form>
                    {demo && <small>Try demo-01 or demo-02</small>}
                    {failure && <p role="alert">{failure}</p>}
                  </div>
                </div>
                {busy ? (
                  <p role="status" className="empty">
                    Verifying access…
                  </p>
                ) : failure || (!account && query.trim()) ? (
                  <p className="empty">
                    Service data hidden until the account is verified.{' '}
                    <button onClick={resetAccount}>Return to defaults</button>
                  </p>
                ) : (
                  <Policies session={session} account={account} edit={edit} />
                )}
              </section>
              <div className="below">
                <section>
                  <div className="section-head">
                    <h2>Recent changes</h2>
                    <button className="text" onClick={() => setTab('audit')}>
                      View log <ArrowUpRight />
                    </button>
                  </div>
                  <HistoryList compact events={session.audit.slice(0, 3)} />
                </section>
                <aside>
                  <ShieldCheck />
                  <h2>What stays available</h2>
                  <p>
                    These limits leave local driving, downloaded navigation, public map downloads, app updates
                    and personal AI connections available.
                  </p>
                  <p>Lowering a storage cap never deletes existing backups.</p>
                </aside>
              </div>
            </>
          )}
          {tab === 'releases' && session.releases && (
            <section className="channels">
              {session.releases.map((r) => (
                <article key={r.channel}>
                  <div className="section-head">
                    <span className="glyph">
                      <Layers />
                    </span>
                    <span className={'state ' + (r.paused ? 'warn' : 'active')}>
                      {r.paused ? 'Paused' : 'Active'}
                    </span>
                  </div>
                  <h2>
                    {r.channel[0].toUpperCase() + r.channel.slice(1)} · v{r.version}
                  </h2>
                  <p>
                    Android {r.minAndroid}+ · {r.percent}% eligible coverage
                  </p>
                  <progress max={100} value={r.percent} aria-label={r.channel + ' rollout'} />
                  {r.channel === 'stable' ? (
                    <p>
                      Published by the signed release workflow. Stable updates reach all compatible panels.
                    </p>
                  ) : (
                    <button onClick={() => edit({ kind: 'release', release: r })}>
                      <Pencil />
                      Edit {r.channel} rollout
                    </button>
                  )}
                </article>
              ))}
              {!session.releases.length && <p>No channels available.</p>}
            </section>
          )}
          {tab === 'audit' && (
            <section className="board">
              <HistoryList events={session.audit} />
            </section>
          )}
        </motion.section>
      </main>
      {editing && (
        <Review
          session={session}
          target={editing}
          close={() => edit(undefined)}
          lock={lock}
          committed={(next) => {
            edit(undefined)
            setRefreshDue(false)
            commit(next)
          }}
        />
      )}
    </>
  )
}

function App() {
  const [session, setSession] = useState<Snapshot>()
  const [code, setCode] = useState(enabled ? 0 : 503)
  const [message, setMessage] = useState('')
  const current = useRef<AbortController | undefined>(undefined)
  const lock = useCallback((e: Denied) => {
    current.current?.abort()
    setSession(undefined)
    setCode(current => e.status === 423 && current !== 0 ? current : e.status)
    setMessage('')
  }, [])
  const refresh = useCallback(async () => {
    if (!enabled) return
    if (document.hidden) return lock(new Denied(423))
    lock(new Denied(0))
    const c = new AbortController()
    current.current = c
    try {
      const data = await snapshot(c.signal)
      if (!c.signal.aborted) setSession(data)
    } catch (e) {
      if (!c.signal.aborted) lock(e instanceof Denied ? e : new Denied(503))
    }
  }, [lock])
  useEffect(() => {
    void refresh()
    function hide() {
      if (document.hidden) lock(new Denied(423))
    }
    function leave() {
      lock(new Denied(423))
    }
    document.addEventListener('visibilitychange', hide)
    window.addEventListener('pagehide', leave)
    return () => {
      current.current?.abort()
      document.removeEventListener('visibilitychange', hide)
      window.removeEventListener('pagehide', leave)
    }
  }, [refresh, lock])
  useEffect(() => {
    if (!session) return
    const timer = setTimeout(
      () => lock(new Denied(401)),
      Math.min(Date.parse(session.expiresAt) - Date.now(), 2_147_483_647),
    )
    return () => clearTimeout(timer)
  }, [session, lock])
  return (
    <MotionConfig reducedMotion="user">
      <LogoBar />
      {session ? (
        <Console
          session={session}
          lock={lock}
          refresh={refresh}
          message={message}
          commit={(s) => {
            setSession(s)
            setMessage(
              demo
                ? 'Demo policy updated in this local session.'
                : 'Change confirmed and recorded in the audit log.',
            )
          }}
        />
      ) : (
        <Gate code={code} retry={refresh} />
      )}
      <footer className="wrap">{header} · For parked use on vehicle panels</footer>
    </MotionConfig>
  )
}
createRoot(document.getElementById('root')!).render(<App />)
