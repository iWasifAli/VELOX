import * as Dialog from '@radix-ui/react-dialog'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Check, ChevronRight, ShieldCheck, X } from 'lucide-react'
import { demo, Denied, read } from './api'
import {
  actionSchema,
  amount,
  dateTime,
  describe,
  effective,
  names,
  previewSchema,
  reasons,
  snapshotSchema,
  unit,
  type Account,
  type Action,
  type Preview,
  type Release,
  type Service,
  type Snapshot,
} from './model'

export type Target =
  | { kind: 'limit' | 'override' | 'revoke' | 'pause'; key: Service; account?: Account }
  | { kind: 'release'; release: Release }

export interface ProposalForm {
  reason: string
  period?: 'daily' | 'monthly' | 'storage'
  value?: string | number
  expires?: string
  percent?: string | number
  android?: string | number
  paused?: boolean
}

export type BuildProposalResult =
  | { ok: true; reason: string; action: Action }
  | { ok: false; error: string }

export function buildProposal(
  session: Snapshot,
  target: Target,
  form: ProposalForm,
  now = Date.now(),
): BuildProposalResult {
  const key = target.kind === 'release' ? null : target.key
  const account = target.kind === 'release' ? undefined : target.account
  const state = key ? effective(session.services!, key, account, now) : null
  const cut = target.kind === 'release' ? target.release : null
  const reason = form.reason
  const period = form.period ?? state?.current.period ?? 'daily'
  const paused = form.paused ?? cut?.paused ?? false
  const expires = Date.parse((form.expires ?? '') + 'Z')
  const input = { period, value: Number(form.value ?? '') }

  if (target.kind === 'override' && (!Number.isFinite(expires) || expires <= now)) {
    return { ok: false, error: 'Choose a future date and time in UTC.' }
  }
  const action = actionSchema.safeParse(
    cut
      ? {
          kind: 'release',
          next: {
            ...cut,
            percent: Number(form.percent),
            minAndroid: Number(form.android),
            paused,
          },
        }
      : target.kind === 'pause'
        ? { kind: 'pause', service: key, next: { paused: !state!.base.paused } }
        : account
          ? {
              kind: 'override',
              service: key,
              account: account.id,
              next:
                target.kind === 'revoke' ? null : { ...input, expiresAt: new Date(expires).toISOString() },
            }
          : { kind: 'limit', service: key, next: input },
  )
  if (!action.success || !reason) {
    return { ok: false, error: 'Check the values and select a reason.' }
  }
  if (target.kind === 'limit' && input.value === state?.base.value && period === state.base.period) {
    return { ok: false, error: 'Change the allowance or reset window first.' }
  }
  if (
    cut &&
    action.data.kind === 'release' &&
    cut.percent === action.data.next.percent &&
    cut.paused === paused &&
    cut.minAndroid === action.data.next.minAndroid
  ) {
    return { ok: false, error: 'Change the rollout, Android requirement or availability first.' }
  }
  return { ok: true, reason, action: action.data }
}

export function verifyPreview(
  result: Preview,
  expected: {
    operationId: string
    actor: string
    account: string | null
    service: Service | 'release'
    reason: string
    after: Action['next']
  },
  now = Date.now(),
): boolean {
  return !(
    result.operationId !== expected.operationId ||
    result.actor !== expected.actor ||
    result.account !== expected.account ||
    result.service !== expected.service ||
    result.reason !== expected.reason ||
    Date.parse(result.expiresAt) <= now ||
    JSON.stringify(result.after) !== JSON.stringify(expected.after)
  )
}

export function verifyCommit(
  next: Snapshot,
  session: Pick<Snapshot, 'actor' | 'revision'>,
  preview: Preview,
  now = Date.now(),
): boolean {
  const record = next.audit.find((r) => r.operationId === preview.operationId)
  return !(
    next.actor !== session.actor ||
    next.revision <= session.revision ||
    Date.parse(next.expiresAt) <= now ||
    !record ||
    record.actor !== preview.actor ||
    record.reason !== preview.reason ||
    record.service !== preview.service ||
    record.account !== preview.account ||
    JSON.stringify(record.before) !== JSON.stringify(preview.before) ||
    JSON.stringify(record.after) !== JSON.stringify(preview.after)
  )
}

interface Props {
  session: Snapshot
  target: Target
  close: () => void
  committed: (next: Snapshot) => void
  lock: (failure: Denied) => void
}

export function Review({ session, target, close, committed, lock }: Props) {
  const [preview, setPreview] = useState<Preview>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [uncertain, setUncertain] = useState(false)
  const abort = useRef(new AbortController())
  const heading = useRef<HTMLHeadingElement>(null)
  const opener = useRef(document.activeElement)
  useEffect(() => () => abort.current.abort(), [])
  useEffect(() => {
    if (preview) heading.current?.focus()
  }, [preview])

  const key = target.kind === 'release' ? null : target.key
  const account = target.kind === 'release' ? undefined : target.account
  const state = key ? effective(session.services!, key, account) : null
  const cut = target.kind === 'release' ? target.release : null
  const title = key ? names[key] : cut!.channel === 'private' ? 'Private release' : 'Managed rollout'
  const editing = target.kind === 'limit' || target.kind === 'override'
  const [period, setPeriod] = useState(state?.current.period ?? 'daily')
  const [value, setValue] = useState(String(state?.current.value ?? ''))
  const [paused, setPaused] = useState(cut?.paused ?? false)
  const selectedUsage = key && account ? account.usage[key][period] : undefined

  async function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    const form = new FormData(event.currentTarget)
    const built = buildProposal(session, target, {
      reason: String(form.get('reason') ?? ''),
      period,
      value,
      expires: String(form.get('expires') ?? ''),
      percent: String(form.get('percent') ?? ''),
      android: String(form.get('android') ?? ''),
      paused,
    })
    if (!built.ok) {
      setError(built.error)
      return
    }
    setBusy(true)
    setError('')
    try {
      const operationId = crypto.randomUUID()
      const result = await read('preview', previewSchema, abort.current.signal, session, {
        revision: session.revision,
        operationId,
        reason: built.reason,
        action: built.action,
      })
      if (
        !verifyPreview(result, {
          operationId,
          actor: session.actor,
          account: account?.id ?? null,
          service: key ?? 'release',
          reason: built.reason,
          after: built.action.next,
        })
      )
        throw new Error()
      setPreview(result)
    } catch (e) {
      if (e instanceof Denied) lock(e)
      else setError('Review unavailable. Refresh the console and check the current policy.')
    } finally {
      setBusy(false)
    }
  }

  async function confirm() {
    if (!preview || busy || uncertain) return
    if (Date.parse(preview.expiresAt) <= Date.now()) {
      setError('Review expired. Go back and request another review.')
      return
    }
    setBusy(true)
    setError('')
    try {
      const next = await read('commit', snapshotSchema, abort.current.signal, session, {
        revision: session.revision,
        operationId: preview.operationId,
        reviewId: preview.reviewId,
      })
      if (!verifyCommit(next, session, preview)) throw new Error()
      committed(next)
    } catch (e) {
      if (e instanceof Denied) lock(e)
      else {
        setUncertain(true)
        setError(
          'Outcome unknown. Close this window, refresh and check the audit log before making another change.',
        )
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog.Root
      open
      onOpenChange={(open) => {
        if (!open && !busy) close()
      }}
    >
      <Dialog.Portal>
        <Dialog.Overlay className="overlay" />
        <Dialog.Content
          className="dialog"
          onCloseAutoFocus={(e) => {
            e.preventDefault()
            if (opener.current instanceof HTMLElement) opener.current.focus()
          }}
        >
          <div className="dialog-head">
            <div className="eyebrow">{preview ? '02 / Confirm' : '01 / Configure'}</div>
            <Dialog.Close className="icon" aria-label="Close review" disabled={busy}>
              <X />
            </Dialog.Close>
          </div>
          <Dialog.Title tabIndex={-1} ref={heading}>
            {preview ? 'Review change' : title}
          </Dialog.Title>
          <Dialog.Description>
            {preview ? title + ' · ' : ''}
            {account ? 'Account ' + account.id : cut ? 'Channel v' + cut.version : 'Service-wide policy'}
          </Dialog.Description>
          <form hidden={!!preview} onSubmit={review}>
            <fieldset disabled={busy}>
              {editing && (
                <>
                  <label>
                    Allowance ({unit(key!)})
                    <input
                      type="number"
                      required
                      min="0"
                      max="2147483647"
                      step="1"
                      inputMode="numeric"
                      value={value}
                      onChange={(e) => setValue(e.target.value)}
                    />
                  </label>
                  {key !== 'storage' && (
                    <label>
                      Reset window
                      <select value={period} onChange={(e) => setPeriod(e.target.value as typeof period)}>
                        <option value="daily">Daily · UTC</option>
                        <option value="monthly">Monthly · UTC</option>
                      </select>
                    </label>
                  )}
                  {target.kind === 'override' && (
                    <label>
                      Override ends (UTC)
                      <input type="datetime-local" name="expires" required />
                    </label>
                  )}
                  {selectedUsage !== undefined && (
                    <p>
                      {amount(selectedUsage)} {unit(key!)} already used for this window.
                    </p>
                  )}
                </>
              )}
              {target.kind === 'pause' && (
                <p>
                  {state!.base.paused
                    ? 'Resume access under existing allowances.'
                    : 'Pause this service for every account, including accounts with overrides.'}
                </p>
              )}
              {target.kind === 'revoke' && (
                <p>
                  Remove the override and return to{' '}
                  {describe(key!, { value: state!.base.value, period: state!.base.period })}.
                </p>
              )}
              {cut && (
                <>
                  <div className="pair">
                    <label>
                      Rollout (%)
                      <input
                        type="number"
                        name="percent"
                        min="0"
                        max="100"
                        required
                        defaultValue={cut.percent}
                      />
                    </label>
                    <label>
                      Minimum Android
                      <input
                        type="number"
                        name="android"
                        min="9"
                        max="99"
                        required
                        defaultValue={cut.minAndroid}
                      />
                    </label>
                  </div>
                  <label>
                    Availability
                    <select
                      value={paused ? 'paused' : 'active'}
                      onChange={(e) => setPaused(e.target.value === 'paused')}
                    >
                      <option value="active">Active</option>
                      <option value="paused">Paused</option>
                    </select>
                  </label>
                </>
              )}
              <label>
                Reason
                <select name="reason" defaultValue="" required>
                  <option value="" disabled>
                    Select a reason
                  </option>
                  {reasons.map((reason) => (
                    <option key={reason}>{reason}</option>
                  ))}
                </select>
              </label>
            </fieldset>
            <button className="primary" disabled={busy}>
              {busy ? 'Checking scope…' : 'Review change'}
              <ChevronRight />
            </button>
          </form>
          {preview && (
            <>
              <dl className="summary">
                <dt>Affected accounts</dt>
                <dd>{amount(preview.affected)}</dd>
                <dt>Before</dt>
                <dd>{describe(preview.service, preview.before)}</dd>
                <dt>After</dt>
                <dd>{describe(preview.service, preview.after)}</dd>
                <dt>Reason</dt>
                <dd>{preview.reason}</dd>
                <dt>Confirm by</dt>
                <dd>{dateTime(preview.expiresAt)}</dd>
              </dl>
              <p className="warning">
                <ShieldCheck />
                {cut
                  ? 'Only this managed channel changes. Public stable distribution stays independent.'
                  : key === 'storage'
                    ? 'Existing backups remain available. Above the cap, new uploads stop until space is freed.'
                    : 'Accrued usage is preserved. A pause takes precedence over all account allowances.'}
              </p>
              <div className="buttons">
                <button
                  disabled={busy || uncertain}
                  onClick={() => {
                    setPreview(undefined)
                    setError('')
                  }}
                >
                  Back
                </button>
                <button disabled={busy || uncertain} className="primary" onClick={confirm}>
                  <Check />
                  {busy ? 'Saving…' : demo ? 'Confirm demo change' : 'Confirm change'}
                </button>
              </div>
            </>
          )}
          {error && <p role="alert">{error}</p>}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
