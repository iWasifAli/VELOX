import { afterEach, expect, it, vi } from 'vitest'
import {
  accountId,
  accountSchema,
  auditTarget,
  actionSchema,
  effective,
  previewSchema,
  snapshotSchema,
  type Action,
} from '../src/model'
import { demoApi, sandbox } from './server'

function fixture() {
  const handle = sandbox()
  const snapshot = () => snapshotSchema.parse(handle('snapshot'))
  const { csrf } = snapshot()
  const lookup = () => accountSchema.parse(handle('accounts/lookup', csrf, { id: 'demo-01' }))
  function review(action: Action) {
    const revision = snapshot().revision
    const operationId = crypto.randomUUID()
    const preview = previewSchema.parse(
      handle('preview', csrf, { operationId, revision, reason: 'Capacity planning', action }),
    )
    const commit = () =>
      snapshotSchema.parse(handle('commit', csrf, { operationId, revision, reviewId: preview.reviewId }))
    return { preview, commit }
  }
  return { handle, snapshot, csrf, lookup, review }
}
const pause: Action = { kind: 'pause', service: 'traffic', next: { paused: true } }
afterEach(() => {
  vi.useRealTimers()
})

it('requires signed-in staff, second factor, scope-filtered fields and CSRF', () => {
  const { snapshot, handle, csrf } = fixture()
  expect(snapshotSchema.safeParse({ ...snapshot(), assurance: 'aal1' }).success).toBe(false)
  expect(snapshotSchema.safeParse({ ...snapshot(), permissions: ['services'] }).success).toBe(false)
  expect(snapshotSchema.safeParse({ ...snapshot(), email: 'hidden' }).success).toBe(false)
  expect(() => handle('accounts/lookup', 'invalid', { id: 'demo-01' })).toThrow('403')
  expect(() => handle('preview', csrf, { action: pause })).toThrow()
  expect(handle('logout', csrf, {})).toEqual({ signedOut: true })
  expect(snapshot).toThrow('401')
})
it('rejects incompatible periods, invalid caps and stable rollout changes', () => {
  const { snapshot } = fixture()
  for (const action of [
    { kind: 'limit', service: 'storage', next: { period: 'daily', value: 5 } },
    { kind: 'limit', service: 'traffic', next: { period: 'monthly', value: -1 } },
    { kind: 'limit', service: 'weather', next: { period: 'daily', value: 1.5 } },
    { kind: 'release', next: snapshot().releases![0] },
    { kind: 'release', next: { ...snapshot().releases![1], percent: 101 } },
  ])
    expect(actionSchema.safeParse(action).success).toBe(false)
})
it('leaves previews uncommitted and rejects concurrent or replayed commits', () => {
  const { snapshot, review } = fixture()
  const before = snapshot()
  const one = review(pause)
  const two = review({ kind: 'limit', service: 'traffic', next: { period: 'daily', value: 200 } })
  expect(snapshot()).toEqual(before)
  const after = one.commit()
  expect(after.services?.policies.traffic.paused).toBe(true)
  expect(after.audit[0].operationId).toBe(one.preview.operationId)
  expect(one.commit).toThrow('409')
  expect(two.commit).toThrow('409')
  expect(snapshot().audit).toHaveLength(before.audit.length + 1)
})
it('expires pending reviews and sessions', () => {
  vi.useFakeTimers()
  const { review, snapshot } = fixture()
  const { commit } = review(pause)
  vi.advanceTimersByTime(61_000)
  expect(commit).toThrow('409')
  vi.advanceTimersByTime(3_600_000)
  expect(snapshot).toThrow('401')
})
it('retains usage when overrides expire or are revoked and respects service pauses', () => {
  vi.useFakeTimers()
  const { review, lookup, snapshot } = fixture()
  const change: Action = {
    kind: 'override',
    service: 'traffic',
    account: 'demo-01',
    next: { period: 'monthly', value: 1500, expiresAt: new Date(Date.now() + 5000).toISOString() },
  }
  const read = () => effective(snapshot().services!, 'traffic', lookup())
  review(change).commit()
  expect(read()).toMatchObject({ used: 1360, left: 140 })
  review(pause).commit()
  expect(read().status).toBe('Paused')
  vi.advanceTimersByTime(5000)
  expect(read()).toMatchObject({ used: 80, left: 40, override: null })
  expect(() => review(change)).toThrow('400')
  review({
    ...change,
    next: { ...change.next!, expiresAt: new Date(Date.now() + 10000).toISOString() },
  }).commit()
  review({ ...change, next: null }).commit()
  expect(read()).toMatchObject({ used: 80, left: 40, status: 'Paused', override: null })
})
it('does not reset backup usage when a cap drops below stored bytes', () => {
  const { review, lookup } = fixture()
  const next = review({ kind: 'limit', service: 'storage', next: { period: 'storage', value: 50 } }).commit()
  expect(effective(next.services!, 'storage', lookup())).toMatchObject({
    used: 307,
    left: 0,
    reset: null,
    status: 'At limit',
  })
})
it('stages a managed version independently and rejects substitution', () => {
  const { snapshot, review } = fixture()
  const [stable, managed] = snapshot().releases!
  const next = { ...managed, percent: 35 }
  expect(() => review({ kind: 'release', next: { ...next, version: '2.0.0' } })).toThrow('409')
  expect(review({ kind: 'release', next }).commit().releases!.slice(0, 2)).toEqual([stable, next])
})

it('rejects cross-scope audit details and previews even when the operation label is allowed', () => {
  const { snapshot, review } = fixture()
  const state = snapshot()
  const rollout = state.releases![1]
  const { preview } = review(pause)
  for (const change of [
    { service: 'release', account: 'demo-01', before: rollout, after: rollout },
    { service: 'release', before: null, after: { value: 50, period: 'daily' } },
    { service: 'traffic', before: rollout, after: null },
    { service: 'storage', before: null, after: { value: 50, period: 'daily' } },
    { service: 'weather', before: { value: 50, period: 'storage' }, after: null },
  ]) {
    const event = { ...state.audit[0], ...change }
    expect(snapshotSchema.safeParse({ ...state, audit: [event] }).success).toBe(false)
    expect(previewSchema.safeParse({ ...preview, ...change }).success).toBe(false)
  }
})

it('normalizes server UTC timestamps and handles deleted accounts in history only', () => {
  const { snapshot, review } = fixture()
  const state = snapshot()
  const next = { value: 15, period: 'daily', expiresAt: '2099-06-15T00:00:00.000Z' } as const
  const { preview } = review({ kind: 'override', account: 'demo-01', service: 'traffic', next })
  for (const expiresAt of ['2099-06-15T00:00:00Z', '2099-06-15T00:00:00.000000Z']) {
    const server = { ...preview, after: { ...next, expiresAt } }
    expect(previewSchema.parse(server).after).toEqual(next)
    expect(previewSchema.safeParse({ ...server, account: null }).success).toBe(false)
  }
  const deleted = { ...state.audit[0], account: null, before: next, after: null, service: 'traffic' }
  const { audit } = snapshotSchema.parse({ ...state, audit: [deleted] })
  expect(auditTarget(audit[0])).toBe('Removed account')
})

it('canonicalizes UUIDs without changing case-sensitive demo identifiers', () => {
  const uuid = 'b9584e92-3fb2-4ad2-b59b-b9f26d73b987'
  expect(accountId.parse(uuid.toUpperCase())).toBe(uuid)
  expect(accountId.parse(uuid.replaceAll('-', '').toUpperCase())).toBe(uuid)
  expect(accountId.parse('B' + uuid.slice(1))).toBe(uuid)
  expect(accountId.parse('Demo-01')).toBe('Demo-01')
})

it('allows same-origin GET without Origin but rejects cross-origin requests and oversized bodies', async () => {
  const handler = demoApi()
  const host = '127.0.0.1:5193'
  async function request(origin?: string, text = '') {
    const req = {
      method: 'GET', url: '/v1/admin/snapshot', headers: { host, origin },
      async *[Symbol.asyncIterator]() {
        const data = Buffer.from(text)
        yield data.subarray(0, 2)
        yield data.subarray(2)
      },
    }
    const res = { statusCode: 200, setHeader() {}, end() {} }
    await handler(req as unknown as Parameters<typeof handler>[0], res as unknown as Parameters<typeof handler>[1], () => {})
    return res.statusCode
  }
  expect(await request()).toBe(200)
  const parse = vi.spyOn(JSON, 'parse')
  try {
    expect(await request('http://' + host, '"لو"')).toBe(200)
    expect(parse).toHaveBeenCalledWith('"لو"')
  } finally {
    parse.mockRestore()
  }
  expect(await request('https://unrelated.test')).toBe(403)
  expect(await request(undefined, JSON.stringify('🚙'.repeat(2100)))).toBe(413)
})
