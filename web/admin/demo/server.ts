// A local evaluator for the UI and its contract. Never registered in production bundles.
import { randomBytes, randomUUID } from 'node:crypto'
import type { Connect } from 'vite'
import {
  commitSchema,
  lookupSchema,
  proposalSchema,
  type Account,
  type Preview,
  type Proposal,
  type Snapshot,
} from '../src/model'

const later = (millis: number) => new Date(Date.now() + millis).toISOString()
const now = () => later(0)
const actor = 'ops-demo'

function seed(): Snapshot {
  const today = new Date()
  const utc = (day: number, month = 0) =>
    new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth() + month, day)).toISOString()
  return {
    actor,
    assurance: 'aal2',
    permissions: ['services', 'releases'],
    expiresAt: later(3_600_000),
    asOf: now(),
    csrf: randomBytes(32).toString('hex'),
    revision: 2,
    services: {
      accounts: 2,
      dailyReset: utc(today.getUTCDate() + 1),
      monthlyReset: utc(1, 1),
      policies: {
        traffic: { value: 120, period: 'daily', paused: false },
        weather: { value: 480, period: 'monthly', paused: false },
        storage: { value: 512, period: 'storage', paused: false },
        passenger: { value: 24, period: 'daily', paused: false },
      },
    },
    releases: [
      { channel: 'stable', version: '1.0.0', percent: 100, minAndroid: 9, paused: false },
      { channel: 'managed', version: '1.1.0', percent: 20, minAndroid: 11, paused: false },
      { channel: 'private', version: '1.2.0', percent: 5, minAndroid: 11, paused: true },
    ],
    audit: [
      {
        actor,
        time: later(-3_600_000),
        operationId: randomUUID(),
        reason: 'Capacity planning',
        service: 'weather',
        account: null,
        before: { value: 350, period: 'monthly' },
        after: { value: 480, period: 'monthly' },
      },
      {
        actor,
        time: later(-9_000_000),
        operationId: randomUUID(),
        reason: 'Quota correction',
        service: 'traffic',
        account: null,
        before: { value: 90, period: 'daily' },
        after: { value: 120, period: 'daily' },
      },
    ],
  }
}

function makeAccount(id: string, factor: number): Account {
  return {
    id,
    revision: 2,
    usage: {
      traffic: { daily: 80 * factor, monthly: 1360 * factor, storage: 0, override: null },
      weather: { daily: 9 * factor, monthly: 221 * factor, storage: 0, override: null },
      storage: { daily: 0, monthly: 0, storage: 307 * factor, override: null },
      passenger: { daily: 3 * factor, monthly: 45 * factor, storage: 0, override: null },
    },
  }
}

function check(condition: unknown, status = 409): asserts condition {
  if (!condition) throw new Error(String(status))
}

export function sandbox() {
  const state = seed()
  const users = [makeAccount('demo-01', 1), makeAccount('demo-02', 2)]
  const pending = new Map<string, { review: Preview; proposal: Proposal }>()
  let signedOut = false

  function preview(proposal: Proposal) {
    const { action, reason, operationId, revision } = proposal
    check(revision === state.revision && !state.audit.some((r) => r.operationId === operationId))
    const review: Preview = {
      operationId,
      actor,
      reason,
      reviewId: randomUUID(),
      expiresAt: later(60_000),
      time: now(),
      account: null,
      affected: users.length,
      before: null,
      after: action.next,
      service: action.kind === 'release' ? 'release' : action.service,
    }
    if (action.kind === 'release') {
      const before = state.releases!.find((r) => r.channel === action.next.channel)
      check(before && before.version === action.next.version)
      review.before = before
    } else {
      const base = state.services!.policies[action.service]
      if (action.kind === 'override') {
        const user = users.find((u) => u.id === action.account)
        check(user, 404)
        check(!action.next || Date.parse(action.next.expiresAt) > Date.now(), 400)
        review.before = user.usage[action.service].override
        review.account = user.id
        review.affected = 1
      } else if (action.kind === 'limit') {
        review.before = { value: base.value, period: base.period }
        review.affected = users.filter((u) => {
          const o = u.usage[action.service].override
          return !o || Date.parse(o.expiresAt) <= Date.now()
        }).length
      } else review.before = { paused: base.paused }
    }
    check(JSON.stringify(review.before) !== JSON.stringify(review.after), 400)
    for (const [id, entry] of pending)
      if (Date.parse(entry.review.expiresAt) <= Date.now()) pending.delete(id)
    pending.set(review.reviewId, { review, proposal })
    return review
  }

  function handle(path: string, csrf?: string, body?: unknown): unknown {
    check(!signedOut && Date.parse(state.expiresAt) > Date.now(), 401)
    if (path === 'snapshot') return structuredClone(state)
    check(csrf === state.csrf, 403)
    if (path === 'logout') {
      signedOut = true
      return { signedOut: true }
    }
    if (path === 'accounts/lookup') {
      const { id } = lookupSchema.parse(body)
      const user = users.find((u) => u.id === id)
      check(user, 404)
      return structuredClone({ ...user, revision: state.revision })
    }
    if (path === 'preview') return preview(proposalSchema.parse(body))
    check(path === 'commit', 404)
    const data = commitSchema.parse(body)
    const pair = pending.get(data.reviewId)
    check(
      pair &&
        pair.review.operationId === data.operationId &&
        data.revision === state.revision &&
        pair.proposal.revision === state.revision,
    )
    check(Date.parse(pair.review.expiresAt) > Date.now())
    const a = pair.proposal.action
    if (a.kind === 'override') {
      check(!a.next || Date.parse(a.next.expiresAt) > Date.now())
      users.find((u) => u.id === a.account)!.usage[a.service].override = a.next
    } else if (a.kind === 'release') {
      state.releases = state.releases!.map((r) => (r.channel === a.next.channel ? a.next : r))
    } else Object.assign(state.services!.policies[a.service], a.next)
    const { operationId, reason, before, after, service, account } = pair.review
    state.audit.unshift({ actor, operationId, reason, before, after, service, account, time: now() })
    state.audit.length = Math.min(100, state.audit.length)
    state.revision++
    state.asOf = now()
    pending.clear()
    return structuredClone(state)
  }
  return handle
}

export function demoApi(): Connect.NextHandleFunction {
  const handle = sandbox()
  return async (req, res, next) => {
    const url = req.url ?? ''
    if (!url.startsWith('/v1/admin/')) return next()
    const path = url.slice('/v1/admin/'.length)
    res.setHeader('Content-Type', 'application/json')
    res.setHeader('Cache-Control', 'no-store')
    try {
      const host = req.headers.host
      check(host && /^127\.0\.0\.1:\d+$/.test(host), 403)
      check(req.method === (path === 'snapshot' ? 'GET' : 'POST'), 405)
      if (req.method === 'POST' || req.headers.origin !== undefined)
        check(req.headers.origin === 'http://' + host, 403)
      const chunks: Buffer[] = []
      let bytes = 0
      for await (const chunk of req) {
        const data = Buffer.from(chunk)
        bytes += data.length
        check(bytes < 8192, 413)
        chunks.push(data)
      }
      const text = Buffer.concat(chunks).toString('utf8')
      res.end(
        JSON.stringify(
          handle(path, String(req.headers['x-csrf-token']), text ? JSON.parse(text) : undefined),
        ),
      )
    } catch (error) {
      res.statusCode = Number((error as Error).message) || 400
      res.end('{}')
    }
  }
}
