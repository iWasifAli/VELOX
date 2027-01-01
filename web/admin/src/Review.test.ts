import { describe, expect, it } from 'vitest'
import { buildProposal, verifyCommit, verifyPreview } from './Review'
import type { Account, Preview, Release, Snapshot } from './model'

const NOW = Date.parse('2026-06-15T12:00:00.000Z')
const OP_ID = '550e8400-e29b-41d4-a716-446655440000'
const REVIEW_ID = '660e8400-e29b-41d4-a716-446655440000'

function makeSession(overrides: Partial<Snapshot> = {}): Snapshot {
  return {
    actor: 'ops-admin',
    assurance: 'aal2',
    expiresAt: '2026-06-15T13:00:00.000Z',
    asOf: '2026-06-15T12:00:00.000Z',
    csrf: 'a'.repeat(40),
    revision: 10,
    permissions: ['services', 'releases'],
    services: {
      policies: {
        traffic: { value: 240, period: 'daily', paused: false },
        weather: { value: 120, period: 'daily', paused: false },
        storage: { value: 512, period: 'storage', paused: false },
        passenger: { value: 20, period: 'monthly', paused: false },
      },
      accounts: 100,
      dailyReset: '2026-06-16T00:00:00.000Z',
      monthlyReset: '2026-07-01T00:00:00.000Z',
    },
    releases: [
      { channel: 'stable', version: '1.0.0', percent: 100, minAndroid: 10, paused: false },
      { channel: 'managed', version: '1.1.0', percent: 25, minAndroid: 10, paused: false },
    ],
    audit: [],
    ...overrides,
  }
}

function makeAccount(): Account {
  return {
    id: 'demo-01',
    revision: 10,
    usage: {
      traffic: { daily: 10, monthly: 100, storage: 0, override: null },
      weather: { daily: 10, monthly: 100, storage: 0, override: null },
      storage: { daily: 0, monthly: 0, storage: 200, override: null },
      passenger: { daily: 0, monthly: 2, storage: 0, override: null },
    },
  }
}

function makePreview(overrides: Partial<Preview> = {}): Preview {
  return {
    operationId: OP_ID,
    reviewId: REVIEW_ID,
    actor: 'ops-admin',
    time: '2026-06-15T12:00:00.000Z',
    expiresAt: '2026-06-15T12:05:00.000Z',
    affected: 100,
    reason: 'Capacity planning',
    service: 'traffic',
    account: null,
    before: { value: 240, period: 'daily' },
    after: { value: 300, period: 'daily' },
    ...overrides,
  }
}

describe('buildProposal()', () => {
  it('rejects no-op limit changes and accepts valid limit changes', () => {
    const session = makeSession()
    const noop = buildProposal(
      session,
      { kind: 'limit', key: 'traffic' },
      { reason: 'Capacity planning', period: 'daily', value: '240' },
      NOW,
    )
    expect(noop).toEqual({ ok: false, error: 'Change the allowance or reset window first.' })

    const changed = buildProposal(
      session,
      { kind: 'limit', key: 'traffic' },
      { reason: 'Capacity planning', period: 'daily', value: '300' },
      NOW,
    )
    expect(changed).toEqual({
      ok: true,
      reason: 'Capacity planning',
      action: { kind: 'limit', service: 'traffic', next: { value: 300, period: 'daily' } },
    })
  })

  it('rejects past/invalid override expiry and accepts future UTC expiry', () => {
    const session = makeSession()
    const account = makeAccount()

    const past = buildProposal(
      session,
      { kind: 'override', key: 'storage', account },
      { reason: 'Approved account request', period: 'storage', value: '1024', expires: '2026-06-15T11:00' },
      NOW,
    )
    expect(past).toEqual({ ok: false, error: 'Choose a future date and time in UTC.' })

    const future = buildProposal(
      session,
      { kind: 'override', key: 'storage', account },
      { reason: 'Approved account request', period: 'storage', value: '1024', expires: '2026-06-16T00:00' },
      NOW,
    )
    expect(future).toEqual({
      ok: true,
      reason: 'Approved account request',
      action: {
        kind: 'override',
        service: 'storage',
        account: 'demo-01',
        next: { value: 1024, period: 'storage', expiresAt: '2026-06-16T00:00:00.000Z' },
      },
    })
  })

  it('builds revoke and pause actions', () => {
    const session = makeSession()
    const account = makeAccount()

    const revoke = buildProposal(
      session,
      { kind: 'revoke', key: 'traffic', account },
      { reason: 'Quota correction' },
      NOW,
    )
    expect(revoke).toEqual({
      ok: true,
      reason: 'Quota correction',
      action: { kind: 'override', service: 'traffic', account: 'demo-01', next: null },
    })

    const pause = buildProposal(
      session,
      { kind: 'pause', key: 'weather' },
      { reason: 'Incident response' },
      NOW,
    )
    expect(pause).toEqual({
      ok: true,
      reason: 'Incident response',
      action: { kind: 'pause', service: 'weather', next: { paused: true } },
    })
  })

  it('validates release no-op, change, stable rejection, and missing reason', () => {
    const session = makeSession()
    const managed: Release = { channel: 'managed', version: '1.1.0', percent: 25, minAndroid: 10, paused: false }
    const stable: Release = { channel: 'stable', version: '1.0.0', percent: 100, minAndroid: 10, paused: false }

    expect(
      buildProposal(
        session,
        { kind: 'release', release: managed },
        { reason: 'Release validation', percent: '25', android: '10', paused: false },
        NOW,
      ),
    ).toEqual({ ok: false, error: 'Change the rollout, Android requirement or availability first.' })

    expect(
      buildProposal(
        session,
        { kind: 'release', release: managed },
        { reason: 'Release validation', percent: '50', android: '10', paused: false },
        NOW,
      ),
    ).toEqual({
      ok: true,
      reason: 'Release validation',
      action: {
        kind: 'release',
        next: { channel: 'managed', version: '1.1.0', percent: 50, minAndroid: 10, paused: false },
      },
    })

    expect(
      buildProposal(
        session,
        { kind: 'release', release: stable },
        { reason: 'Release validation', percent: '50', android: '10', paused: false },
        NOW,
      ),
    ).toEqual({ ok: false, error: 'Check the values and select a reason.' })

    expect(
      buildProposal(
        session,
        { kind: 'pause', key: 'weather' },
        { reason: '' },
        NOW,
      ),
    ).toEqual({ ok: false, error: 'Check the values and select a reason.' })
  })
})

describe('verifyPreview()', () => {
  const expected = {
    operationId: OP_ID,
    actor: 'ops-admin',
    account: null,
    service: 'traffic' as const,
    reason: 'Capacity planning',
    after: { value: 300, period: 'daily' as const },
  }

  it('accepts a matching, unexpired preview', () => {
    expect(verifyPreview(makePreview(), expected, NOW)).toBe(true)
  })

  it.each([
    ['operationId', { operationId: '770e8400-e29b-41d4-a716-446655440000' }],
    ['actor', { actor: 'ops-other' }],
    ['account', { account: 'demo-01' }],
    ['service', { service: 'weather' as const }],
    ['reason', { reason: 'Quota correction' as const }],
    ['after', { after: { value: 999, period: 'daily' as const } }],
    ['expired', { expiresAt: '2026-06-15T11:59:59.000Z' }],
  ])('rejects mismatched %s', (_label, patch) => {
    expect(verifyPreview(makePreview(patch), expected, NOW)).toBe(false)
  })
})

describe('verifyCommit()', () => {
  const session = makeSession({ revision: 10 })
  const preview = makePreview()

  function makeNext(overrides: Partial<Snapshot> = {}): Snapshot {
    return makeSession({
      revision: 11,
      audit: [
        {
          operationId: OP_ID,
          actor: 'ops-admin',
          time: '2026-06-15T12:00:01.000Z',
          reason: 'Capacity planning',
          service: 'traffic',
          account: null,
          before: { value: 240, period: 'daily' },
          after: { value: 300, period: 'daily' },
        },
      ],
      ...overrides,
    })
  }

  it('accepts a matching committed snapshot with incremented revision and audit receipt', () => {
    expect(verifyCommit(makeNext(), session, preview, NOW)).toBe(true)
  })

  it('rejects revision regression, expired snapshot, and missing audit row', () => {
    expect(verifyCommit(makeNext({ revision: 10 }), session, preview, NOW)).toBe(false)
    expect(verifyCommit(makeNext({ revision: 9 }), session, preview, NOW)).toBe(false)
    expect(verifyCommit(makeNext({ expiresAt: '2026-06-15T11:59:59.000Z' }), session, preview, NOW)).toBe(false)
    expect(verifyCommit(makeNext({ audit: [] }), session, preview, NOW)).toBe(false)
    expect(verifyCommit(makeNext({ actor: 'ops-other' }), session, preview, NOW)).toBe(false)
  })

  it('rejects altered before, after, or reason in the committed audit row', () => {
    const baseAudit = makeNext().audit[0]
    expect(
      verifyCommit(
        makeNext({ audit: [{ ...baseAudit, before: { value: 100, period: 'daily' } }] }),
        session,
        preview,
        NOW,
      ),
    ).toBe(false)
    expect(
      verifyCommit(
        makeNext({ audit: [{ ...baseAudit, after: { value: 999, period: 'daily' } }] }),
        session,
        preview,
        NOW,
      ),
    ).toBe(false)
    expect(
      verifyCommit(
        makeNext({ audit: [{ ...baseAudit, reason: 'Incident response' }] }),
        session,
        preview,
        NOW,
      ),
    ).toBe(false)
  })
})
