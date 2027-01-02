import { z } from 'zod'

export const brightnessLevels = [50, 70, 85, 100] as const
export const appearance = z.strictObject({
  theme: z.enum(['Modern', 'Clean', 'Futuristic', 'Elegant', 'Simple', 'Sport']),
  light: z.enum(['System', 'Day', 'Night']),
  brightness: z.literal(brightnessLevels).optional(),
  skipStartupAnimation: z.literal(true).optional(),
})

const dock = z.enum(['Voice', 'Home', 'Maps', 'Softer', 'Louder', 'Mute', 'Play', 'Next'])
const controls = z.strictObject({
  miles: z.boolean(),
  rightDriver: z.boolean(),
  order: z.array(dock).length(dock.options.length).refine(items => new Set(items).size === items.length),
})

// Revisions can exceed JavaScript's safe integer range. Keep the exact decimal string.
const revision = z.string().regex(/^[1-9]\d{0,18}$/)
  .refine(n => n.length < 19 || n <= '9223372036854775807')

function copy<T extends typeof appearance | typeof controls>(value: T) {
  return z.strictObject({
    enabledPanels: z.int().nonnegative(),
    revision: revision.nullable(),
    value: z.nullable(value),
    alternatives: z.array(z.nullable(value)).max(4),
  }).refine(row => row.revision !== null || ('value' in row && row.value === null && row.alternatives.length === 0))
}

export const cockpitSettings = z.strictObject({
  accountId: z.uuid(),
  appearance: copy(appearance),
  controls: copy(controls),
})

export type CockpitSettings = z.infer<typeof cockpitSettings>
export type Appearance = z.infer<typeof appearance>
export type Controls = z.infer<typeof controls>
export const editReceipt = z.strictObject({ revision })

export function startupAnimation(value: Appearance) {
  return value.skipStartupAnimation ? 'Startup animation off' : 'Startup animation on'
}
