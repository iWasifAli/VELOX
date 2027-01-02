import { expect, it } from 'vitest'
import { settings } from '../tests/settingsFixture'
import { cockpitSettings, editReceipt } from './settings'

it('accepts only an exact positive decimal revision in an edit receipt', () => {
  expect(editReceipt.parse({ revision: '9223372036854775807' }).revision).toBe('9223372036854775807')
  for (const reply of [{}, { revision: '1', value: {} }, ...[null, '0', 1, '9223372036854775808']
    .map(revision => ({ revision }))]) expect(editReceipt.safeParse(reply).success).toBe(false)
})

it('keeps exact cloud revisions, retained copies and up to four competing versions', () => {
  const change = { ...settings.controls.value, miles: false, rightDriver: false }
  const controls = { ...settings.controls, value: null, alternatives: [change] }
  const appearance = {
    ...settings.appearance, alternatives: [...settings.appearance.alternatives,
      { theme: 'Clean', light: 'Day', brightness: 50 }, { theme: 'Simple', light: 'Night', brightness: 100 }],
  }
  const response = { ...settings, appearance, controls }
  expect(cockpitSettings.parse(response)).toEqual(response)
})

it('keeps legacy appearance bytes and accepts only true to skip the startup animation', () => {
  expect(JSON.stringify(cockpitSettings.parse(settings))).toBe(JSON.stringify(settings))
  const { appearance } = settings
  for (const skipStartupAnimation of [true, false, null, 1, 'true']) {
    const value = { ...appearance.value, skipStartupAnimation }
    for (const patch of [{ value }, { alternatives: [value] }]) {
      const record = { ...settings, appearance: { ...appearance, ...patch } }
      if (skipStartupAnimation === true) expect(cockpitSettings.parse(record)).toEqual(record)
      else expect(cockpitSettings.safeParse(record).success).toBe(false)
    }
  }
})

it('rejects impossible copies, unknown fields, invalid revisions and incorrect dock layouts', () => {
  const { appearance, controls } = settings
  for (const patch of [
    { accountId: 'driver' }, { tracks: [] }, { controls: null },
    ...[0, '0', '01', '-1', '9223372036854775808', '1.5', null].map(revision =>
      ({ controls: { ...controls, revision } })),
    ...[-1, 0.5, '1'].map(enabledPanels => ({ controls: { ...controls, enabledPanels } })),
    { appearance: { ...appearance, revision: null, value: null } },
    { appearance: { ...appearance, alternatives: Array(5).fill(null) } },
    { appearance: { ...appearance, private: true } },
    ...[{ theme: 'Custom' }, { light: 'Noon' }, { brightness: 84 }, { brightness: null }, { key: true }]
      .map(extra => ({ appearance: { ...appearance, alternatives: [{ ...appearance.value, ...extra }] } })),
    ...[{ miles: 0 }, { rightDriver: null }, { order: controls.value.order.slice(1) },
      { order: Array(8).fill('Voice') }, { order: [...controls.value.order.slice(1), 'App'] }]
      .map(extra => ({ controls: { ...controls, value: { ...controls.value, ...extra } } })),
  ]) expect(cockpitSettings.safeParse({ ...settings, ...patch }).success).toBe(false)
})
