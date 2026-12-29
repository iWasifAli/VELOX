import { expect, it } from 'vitest'
import { limits } from '../tests/usageFixture'
import { usage, validFor } from './usage'

it('handles zero limits, pauses, overages and a single remaining byte', () => {
  const sample = structuredClone(limits)
  Object.assign(sample.services.weather, { limit: 0, used: 0, remaining: 0 })
  Object.assign(sample.services.traffic, { status: 'exhausted', limit: 0, used: 0, remaining: 0 })
  Object.assign(sample.services.storage, { used: 5 - 1 / 1048576, remaining: 1 / 1048576 })
  expect(usage.parse(sample)).toEqual(sample)
  expect(validFor(usage.parse(sample))).toBe(300000)
})

it('expires at the earliest change in the server’s time zone', () => {
  const sample = structuredClone(limits)
  sample.asOf = '2028-03-05T23:59:21Z'
  sample.services.traffic.overrideExpiresAt = '2028-03-06T03:00:00Z'
  expect(validFor(usage.parse(sample))).toBe(39000)
  sample.services.traffic.overrideExpiresAt = '2028-03-05T23:59:23Z'
  expect(validFor(usage.parse(sample))).toBe(2000)
})

it('rejects missing, inconsistent or expired data', () => {
  for (const patch of [
    { limit: -1 }, { used: 3.5 }, { remaining: 0 }, { status: 'exhausted' }, { unit: 'MiB' },
    { period: 'monthly' }, { resetAt: null }, { resetAt: '2028-03-06T12:00:00Z' },
    { overrideExpiresAt: '2028-03-05T08:00:00Z' },
  ]) {
    const sample = structuredClone(limits)
    Object.assign(sample.services.traffic, patch)
    expect(usage.safeParse(sample).success).toBe(false)
  }
  expect(usage.safeParse({ ...limits, services: { ...limits.services, storage: null } }).success).toBe(false)
})
