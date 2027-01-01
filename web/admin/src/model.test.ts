import { describe, expect, it } from 'vitest'
import {
  accountId,
  actionSchema,
  amount,
  auditTarget,
  dateTime,
  describe as describePolicy,
  effective,
  proposalSchema,
  snapshotSchema,
  unit,
  type Account,
  type Audit,
  type Snapshot,
} from './model'

const BASE_TIME = Date.parse('2026-06-15T12:00:00.000Z')

function makeSnapshot(overrides: Record<string, unknown> = {}) {
  return {
    actor: 'ops-01',
    assurance: 'aal2',
    expiresAt: '2026-06-15T13:00:00.000Z',
    asOf: '2026-06-15T12:00:00.000Z',
    csrf: 'c'.repeat(40),
    revision: 3,
    permissions: ['services', 'releases'],
    services: {
      policies: {
        traffic: { value: 240, period: 'daily', paused: false },
        weather: { value: 120, period: 'daily', paused: false },
        storage: { value: 512, period: 'storage', paused: false },
        passenger: { value: 20, period: 'monthly', paused: false },
      },
      accounts: 15,
      dailyReset: '2026-06-16T00:00:00.000Z',
      monthlyReset: '2026-07-01T00:00:00.000Z',
    },
    releases: [
      { channel: 'stable', version: '1.0.0', percent: 100, minAndroid: 10, paused: false },
      { channel: 'managed', version: '1.1.0', percent: 50, minAndroid: 10, paused: false },
    ],
    audit: [],
    ...overrides,
  }
}

function makeAccount(overrides: Partial<Account> = {}): Account {
  return {
    id: 'demo-01',
    revision: 3,
    usage: {
      traffic: { daily: 100, monthly: 900, storage: 0, override: null },
      weather: { daily: 120, monthly: 400, storage: 0, override: null },
      storage: { daily: 0, monthly: 0, storage: 300, override: null },
      passenger: { daily: 2, monthly: 5, storage: 0, override: null },
    },
    ...overrides,
  }
}

describe('snapshotSchema', () => {
  it('accepts a valid aal2 snapshot and normalizes timestamps', () => {
    const parsed = snapshotSchema.parse(makeSnapshot({ asOf: '2026-06-15T12:00:00.123456Z' }))
    expect(parsed.asOf).toBe('2026-06-15T12:00:00.123Z')
    expect(parsed.assurance).toBe('aal2')
  })

  it('rejects aal1 assurance', () => {
    expect(snapshotSchema.safeParse(makeSnapshot({ assurance: 'aal1' })).success).toBe(false)
  })

  it('rejects unexpected top-level fields (strictObject)', () => {
    expect(snapshotSchema.safeParse(makeSnapshot({ debugSecret: 'nope' })).success).toBe(false)
  })

  it('rejects permission/payload mismatch and duplicate release channels', () => {
    expect(snapshotSchema.safeParse(makeSnapshot({ permissions: ['services'] })).success).toBe(false)
    expect(
      snapshotSchema.safeParse(
        makeSnapshot({
          releases: [
            { channel: 'managed', version: '1.1.0', percent: 20, minAndroid: 10, paused: false },
            { channel: 'managed', version: '1.2.0', percent: 30, minAndroid: 10, paused: false },
          ],
        }),
      ).success,
    ).toBe(false)
  })

  it('rejects paused or partial stable release', () => {
    expect(
      snapshotSchema.safeParse(
        makeSnapshot({
          releases: [{ channel: 'stable', version: '1.0.0', percent: 50, minAndroid: 10, paused: false }],
        }),
      ).success,
    ).toBe(false)
    expect(
      snapshotSchema.safeParse(
        makeSnapshot({
          releases: [{ channel: 'stable', version: '1.0.0', percent: 100, minAndroid: 10, paused: true }],
        }),
      ).success,
    ).toBe(false)
  })
})

describe('actionSchema & proposalSchema', () => {
  it('rejects stable channel mutations in actionSchema', () => {
    const res = actionSchema.safeParse({
      kind: 'release',
      next: { channel: 'stable', version: '1.0.0', percent: 100, minAndroid: 10, paused: false },
    })
    expect(res.success).toBe(false)
  })

  it('enforces storage period compatibility', () => {
    expect(
      actionSchema.safeParse({
        kind: 'limit',
        service: 'storage',
        next: { value: 100, period: 'daily' },
      }).success,
    ).toBe(false)
    expect(
      actionSchema.safeParse({
        kind: 'limit',
        service: 'traffic',
        next: { value: 100, period: 'storage' },
      }).success,
    ).toBe(false)
    expect(
      actionSchema.safeParse({
        kind: 'limit',
        service: 'storage',
        next: { value: 100, period: 'storage' },
      }).success,
    ).toBe(true)
  })

  it('validates proposalSchema and rejects unknown keys or reasons', () => {
    const valid = proposalSchema.safeParse({
      operationId: '550e8400-e29b-41d4-a716-446655440000',
      revision: 3,
      reason: 'Capacity planning',
      action: { kind: 'pause', service: 'weather', next: { paused: true } },
    })
    expect(valid.success).toBe(true)

    const badReason = proposalSchema.safeParse({
      operationId: '550e8400-e29b-41d4-a716-446655440000',
      revision: 3,
      reason: 'Free-form text',
      action: { kind: 'pause', service: 'weather', next: { paused: true } },
    })
    expect(badReason.success).toBe(false)

    const extraKey = proposalSchema.safeParse({
      operationId: '550e8400-e29b-41d4-a716-446655440000',
      revision: 3,
      reason: 'Capacity planning',
      extra: true,
      action: { kind: 'pause', service: 'weather', next: { paused: true } },
    })
    expect(extraKey.success).toBe(false)
  })
})

describe('effective()', () => {
  it('ignores expired overrides and applies active overrides', () => {
    const scope = snapshotSchema.parse(makeSnapshot()).services!
    const withExpired = makeAccount({
      usage: {
        ...makeAccount().usage,
        traffic: {
          daily: 100,
          monthly: 500,
          storage: 0,
          override: { value: 999, period: 'daily', expiresAt: '2026-06-15T11:59:59.000Z' },
        },
      },
    })
    const expiredEff = effective(scope, 'traffic', withExpired, BASE_TIME)
    expect(expiredEff.override).toBeNull()
    expect(expiredEff.current.value).toBe(240)
    expect(expiredEff.left).toBe(140)

    const withActive = makeAccount({
      usage: {
        ...makeAccount().usage,
        traffic: {
          daily: 100,
          monthly: 500,
          storage: 0,
          override: { value: 999, period: 'monthly', expiresAt: '2026-06-15T13:00:00.000Z' },
        },
      },
    })
    const activeEff = effective(scope, 'traffic', withActive, BASE_TIME)
    expect(activeEff.override?.value).toBe(999)
    expect(activeEff.used).toBe(500)
    expect(activeEff.left).toBe(499)
    expect(activeEff.reset).toBe(scope.monthlyReset)
  })

  it('enforces Paused > At limit > Active status precedence', () => {
    const snap = snapshotSchema.parse(makeSnapshot())
    const scope = snap.services!
    const account = makeAccount()

    // weather usage is 120 == limit 120 -> At limit
    expect(effective(scope, 'weather', account, BASE_TIME).status).toBe('At limit')
    // traffic usage is 100 < limit 240 -> Active
    expect(effective(scope, 'traffic', account, BASE_TIME).status).toBe('Active')

    // When paused, Paused takes precedence over At limit
    const pausedScope: NonNullable<Snapshot['services']> = {
      ...scope,
      policies: {
        ...scope.policies,
        weather: { ...scope.policies.weather, paused: true },
      },
    }
    expect(effective(pausedScope, 'weather', account, BASE_TIME).status).toBe('Paused')
    expect(effective(scope, 'storage', account, BASE_TIME).reset).toBeNull()
  })
})

describe('formatting and helper functions', () => {
  it('unit(), amount(), and dateTime() format deterministically in UTC', () => {
    expect(unit('storage')).toBe('MiB')
    expect(unit('passenger')).toBe('sessions')
    expect(unit('traffic')).toBe('requests')
    expect(unit('weather')).toBe('requests')
    expect(amount(1234567)).toBe('1,234,567')
    expect(dateTime('2026-06-15T12:34:56.000Z')).toContain('UTC')
    expect(dateTime('2026-06-15T12:34:56.000Z')).toContain('12:34:56')
  })

  it('describe() formats null, release, pause, limit, and override values', () => {
    expect(describePolicy('traffic', null)).toBe('Use default')
    expect(
      describePolicy('release', {
        channel: 'managed',
        version: '1.2.3',
        percent: 40,
        minAndroid: 10,
        paused: true,
      }),
    ).toBe('managed · v1.2.3 · 40% · Android 10+ · Paused')
    expect(describePolicy('weather', { paused: true })).toBe('Paused')
    expect(describePolicy('weather', { paused: false })).toBe('Active')
    expect(describePolicy('storage', { value: 512, period: 'storage' })).toBe('512 MiB')
    expect(describePolicy('passenger', { value: 25, period: 'monthly' })).toBe('25 sessions / month')
    expect(
      describePolicy('traffic', {
        value: 500,
        period: 'daily',
        expiresAt: '2026-06-16T00:00:00.000Z',
      }),
    ).toContain('500 requests / day until ')
  })

  it('auditTarget() distinguishes channel, account, removed account, and service default', () => {
    const base: Audit = {
      operationId: '550e8400-e29b-41d4-a716-446655440000',
      actor: 'ops-01',
      time: '2026-06-15T12:00:00.000Z',
      reason: 'Capacity planning',
      service: 'traffic',
      account: null,
      before: { value: 240, period: 'daily' },
      after: { value: 300, period: 'daily' },
    }
    expect(auditTarget(base)).toBe('Service default')
    expect(auditTarget({ ...base, account: 'demo-01', before: null, after: { value: 500, period: 'daily', expiresAt: '2026-06-16T00:00:00.000Z' } })).toBe('demo-01')
    expect(auditTarget({ ...base, account: null, before: null, after: { value: 500, period: 'daily', expiresAt: '2026-06-16T00:00:00.000Z' } })).toBe('Removed account')
    expect(
      auditTarget({
        ...base,
        service: 'release',
        before: { channel: 'managed', version: '1.0.0', percent: 10, minAndroid: 10, paused: false },
        after: { channel: 'managed', version: '1.0.0', percent: 50, minAndroid: 10, paused: false },
      }),
    ).toBe('Channel policy')
  })

  it('accountId normalizes compact and uppercase UUIDs and keeps non-UUID IDs', () => {
    expect(accountId.parse('550E8400E29B41D4A716446655440000')).toBe('550e8400-e29b-41d4-a716-446655440000')
    expect(accountId.parse('550E8400-E29B-41D4-A716-446655440000')).toBe('550e8400-e29b-41d4-a716-446655440000')
    expect(accountId.parse('demo-01')).toBe('demo-01')
    expect(accountId.safeParse('ab').success).toBe(false)
    expect(accountId.safeParse('bad id!').success).toBe(false)
  })
})
