import { z } from 'zod'

export const services = ['traffic', 'weather', 'storage', 'passenger'] as const
export type Service = (typeof services)[number]
export const names: Record<Service, string> = {
  traffic: 'Live traffic',
  weather: 'Weather',
  storage: 'Cloud backup',
  passenger: 'Passenger hosting',
}
export const reasons = [
  'Capacity planning',
  'Approved account request',
  'Quota correction',
  'Scheduled maintenance',
  'Incident response',
  'Compatibility review',
  'Release validation',
] as const
const service = z.enum(services)
const id = z.string().regex(/^[a-zA-Z0-9_-]{3,64}$/)
// Chrono omits zero fractions. PostgreSQL can include six fractional digits.
// Match timestamps at the browser's millisecond precision for change receipts.
const date = z.iso.datetime().transform((value) => new Date(value).toISOString())
const count = z.int().nonnegative().max(2_147_483_647)
const period = z.enum(['daily', 'monthly', 'storage'])
const limit = z.strictObject({ value: count, period })
const policy = limit.extend({ paused: z.boolean() })
const allowance = limit.extend({ expiresAt: date })
const release = z
  .strictObject({
    channel: z.enum(['stable', 'managed', 'private']),
    version: z.string().regex(/^\d+\.\d+\.\d+$/),
    percent: z.int().min(0).max(100),
    minAndroid: z.int().min(9).max(99),
    paused: z.boolean(),
  })
  .refine((v) => v.channel !== 'stable' || (v.percent === 100 && !v.paused))
export type Release = z.infer<typeof release>
const values = z.union([allowance, limit, z.strictObject({ paused: z.boolean() }), release, z.null()])
const audit = z.strictObject({
  operationId: z.uuid(),
  actor: id,
  time: date,
  reason: z.enum(reasons),
  service: z.union([service, z.literal('release')]),
  account: id.nullable(),
  before: values,
  after: values,
}).refine(({ service, account, before, after }) => {
  const changes = [before, after]
  if (service === 'release')
    return account === null && changes.every((value) => !value || 'channel' in value)
  return changes.every((value) => {
    if (!value) return true
    if ('channel' in value) return false
    if ('paused' in value) return account === null
    // A deleted driver's audit row loses its account ID but retains the policy values.
    return compatible(service, value) && (account === null || 'expiresAt' in value)
  })
})
export type Audit = z.infer<typeof audit>

function compatible(key: Service, value: z.infer<typeof limit>) {
  return (key === 'storage') === (value.period === 'storage')
}

export const accountId = id.transform(value => {
  // The API accepts canonical or compact UUIDs and returns hyphenated lowercase IDs.
  const uuid = value.replace(/^([a-f0-9]{8})([a-f0-9]{4})([a-f0-9]{4})([a-f0-9]{4})([a-f0-9]{12})$/i, '$1-$2-$3-$4-$5')
  return z.guid().safeParse(uuid).success ? uuid.toLowerCase() : value
})
export const accountSchema = z
  .strictObject({
    id,
    revision: count,
    usage: z.record(
      service,
      z.strictObject({
        daily: count,
        monthly: count,
        storage: count,
        override: allowance.nullable(),
      }),
    ),
  })
  .refine((a) =>
    services.every((key) => {
      const value = a.usage[key].override
      return !value || compatible(key, value)
    }),
  )
export type Account = z.infer<typeof accountSchema>

export const snapshotSchema = z
  .strictObject({
    actor: id,
    assurance: z.literal('aal2'),
    expiresAt: date,
    asOf: date,
    csrf: z.string().regex(/^[A-Za-z0-9_-]{32,128}$/),
    revision: count,
    permissions: z
      .array(z.enum(['services', 'releases']))
      .min(1)
      .max(2),
    services: z
      .strictObject({
        policies: z.record(service, policy),
        accounts: count,
        dailyReset: date,
        monthlyReset: date,
      })
      .nullable(),
    releases: z.array(release).max(3).nullable(),
    audit: z.array(audit).max(100),
  })
  .refine(
    (s) =>
      s.permissions.includes('services') === !!s.services &&
      s.permissions.includes('releases') === !!s.releases &&
      (!s.services || services.every((k) => compatible(k, s.services!.policies[k]))) &&
      (!s.releases || new Set(s.releases.map((r) => r.channel)).size === s.releases.length) &&
      s.audit.every((r) => s.permissions.includes(r.service === 'release' ? 'releases' : 'services')),
  )
export type Snapshot = z.infer<typeof snapshotSchema>

export const actionSchema = z
  .discriminatedUnion('kind', [
    z.strictObject({ kind: z.literal('limit'), service, next: limit }),
    z.strictObject({ kind: z.literal('override'), service, account: id, next: allowance.nullable() }),
    z.strictObject({ kind: z.literal('pause'), service, next: z.strictObject({ paused: z.boolean() }) }),
    z.strictObject({ kind: z.literal('release'), next: release.refine((r) => r.channel !== 'stable') }),
  ])
  .refine((a) => a.kind === 'release' || a.kind === 'pause' || !a.next || compatible(a.service, a.next))
export type Action = z.infer<typeof actionSchema>
export const proposalSchema = z.strictObject({
  operationId: z.uuid(),
  revision: count,
  reason: z.enum(reasons),
  action: actionSchema,
})
export type Proposal = z.infer<typeof proposalSchema>
export function auditTarget(event: Audit) {
  if (event.service === 'release') return 'Channel policy'
  if (event.account) return event.account
  return [event.before, event.after].some((v) => v && 'expiresAt' in v)
    ? 'Removed account'
    : 'Service default'
}
export const previewSchema = audit
  .safeExtend({ reviewId: z.uuid(), expiresAt: date, affected: count })
  .refine((event) => auditTarget(event) !== 'Removed account')
export type Preview = z.infer<typeof previewSchema>
export const commitSchema = z.strictObject({ operationId: z.uuid(), revision: count, reviewId: z.uuid() })
export const lookupSchema = z.strictObject({ id: accountId })

export function unit(key: Service) {
  return key === 'storage' ? 'MiB' : key === 'passenger' ? 'sessions' : 'requests'
}
export function dateTime(t: string) {
  return (
    new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', dateStyle: 'medium', timeStyle: 'medium' }).format(
      new Date(t),
    ) + ' UTC'
  )
}
export function amount(value: number) {
  return value.toLocaleString('en-US')
}
export function describe(key: Audit['service'], v: Audit['before']): string {
  if (!v) return 'Use default'
  if ('channel' in v)
    return (
      v.channel +
      ' · v' +
      v.version +
      ' · ' +
      v.percent +
      '% · Android ' +
      v.minAndroid +
      '+ · ' +
      (v.paused ? 'Paused' : 'Active')
    )
  if ('paused' in v) return v.paused ? 'Paused' : 'Active'
  if (key === 'release') return 'Unavailable'
  const reset = v.period === 'storage' ? '' : v.period === 'monthly' ? ' / month' : ' / day'
  const expiry = 'expiresAt' in v ? ' until ' + dateTime(v.expiresAt) : ''
  return amount(v.value) + ' ' + unit(key) + reset + expiry
}

export function effective(
  scope: NonNullable<Snapshot['services']>,
  key: Service,
  account?: Account,
  now = Date.now(),
) {
  const base = scope.policies[key]
  const usage = account?.usage[key]
  const override = usage?.override && Date.parse(usage.override.expiresAt) > now ? usage.override : null
  const current = override ?? base
  const used = usage?.[current.period] ?? 0
  const left = Math.max(0, current.value - used)
  const status = base.paused ? 'Paused' : account && !left ? 'At limit' : 'Active'
  const reset =
    current.period === 'storage' ? null : current.period === 'daily' ? scope.dailyReset : scope.monthlyReset
  return { key, override, current, base, used, left, status, reset }
}
