import { z } from 'zod'

const instant = z.iso.datetime()
const count = z.int().nonnegative()
const size = z.number().nonnegative().refine(n => Number.isSafeInteger(n * 1_048_576))
const common = {
  status: z.enum(['available', 'exhausted', 'paused']),
  limit: count,
  overrideExpiresAt: instant.nullable(),
}
function quota(unit: 'requests' | 'sessions') {
  return z.object({
    ...common, unit: z.literal(unit), period: z.enum(['daily', 'monthly']),
    resetAt: instant, used: count, remaining: count,
  })
}

export const usage = z.object({
  asOf: instant,
  services: z.object({
    traffic: quota('requests'),
    weather: quota('requests'),
    passenger: quota('sessions'),
    storage: z.object({
      ...common, unit: z.literal('MiB'), period: z.literal('storage'),
      resetAt: z.null(), used: size, remaining: size,
    }),
  }),
}).refine(({ asOf, services }) => {
  const now = new Date(asOf)
  return Object.values(services).every(row => {
    if (row.remaining !== Math.max(0, row.limit - row.used)) return false
    if (row.status !== 'paused' && (row.status === 'available') !== (row.remaining > 0)) return false
    if (row.overrideExpiresAt && Date.parse(row.overrideExpiresAt) <= now.valueOf()) return false
    if (row.period === 'storage') return true
    const next = new Date(now)
    next.setUTCHours(0, 0, 0, 0)
    if (row.period === 'daily') next.setUTCDate(now.getUTCDate() + 1)
    else next.setUTCMonth(now.getUTCMonth() + 1, 1)
    return Date.parse(row.resetAt) === next.valueOf()
  })
})

export type Usage = z.infer<typeof usage>

// Age the snapshot by the server's clock, even on a panel with an incorrect local date.
export function validFor({ asOf, services }: Usage) {
  const deadlines = Object.values(services).flatMap(row => [row.overrideExpiresAt, row.resetAt])
  const now = Date.parse(asOf)
  return Math.min(300_000, ...deadlines.map(time => time ? Date.parse(time) - now : Infinity))
}
