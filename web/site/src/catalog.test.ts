import { expect, it } from 'vitest'
import { previewModel, artwork, search, civic, corolla, cultus, identity, modelYears, restore } from './catalog'

it('retains stable unique vehicle identities and valid model-year ranges', () => {
  const all = search('')
  expect(all.length).toBeGreaterThanOrEqual(402)
  expect(new Set(all.map(({ car }) => identity(car))).size).toBe(all.length)
  for (const { car } of all) {
    expect(car.from).toBeLessThanOrEqual(car.to)
    expect(car.variants.length).toBeGreaterThan(0)
    expect(modelYears(car).at(-1)).toBe(car.from)
  }
})
it('scopes the Pakistani Corolla study to the 2011 facelift XLi', () => {
  const { car, year, variant } = corolla
  const matches = search('Toyota Corolla 2011 XLi')
  expect(matches.length).toBeGreaterThanOrEqual(2)
  expect(artwork(car, year, variant)?.asset).toBe('corolla-2011')
  expect(artwork(car, year)).toBeUndefined()
  expect(artwork(car, 2012, variant)).toBeUndefined()
  expect(artwork(car, year, 'GLi 1.3 VVT-i')).toBeUndefined()
  for (const m of matches.filter(m => m.car !== car))
    expect(artwork(m.car, year, variant)).toBeUndefined()
})
it('matches the tenth generation precisely despite shared 2016 years', () => {
  const matches = search('civic x 2016 1.8 ORIEL')
  expect(matches.map(({ car }) => car)).toEqual([civic.car])
  expect(civic.car.variants).toContain(civic.variant)
  expect(search('Civic 2016', 'Honda').length).toBeGreaterThanOrEqual(2)
  expect(search('Civic X 1.8', 'Honda', 2025)).toEqual([])
  expect(artwork(civic.car, 2016)?.asset).toBe('civic-x')
  expect(artwork(civic.car, 2019)).toBeUndefined()
})
it('preserves unknown engine and trim for 2007 Cultus', () => {
  expect(cultus.variant).toBe('')
  const options = search('کلٹس 2007')
  expect(options).toHaveLength(2)
  expect(
    options.every(({ car, year }) => year === 2007 && artwork(car, year)?.asset === 'cultus-2007'),
  ).toBe(true)
  expect(artwork(cultus.car, 2007)?.asset).toBe('cultus-2007')
})
it('never fills unmodeled years, facelifts or makes with a similar car', () => {
  for (const query of ['Corolla Indus', 'Cultus 2008', 'Honda Civic X 2020', 'Civic Reborn']) {
    const results = search(query)
    expect(results.length).toBeGreaterThan(0)
    for (const { car, year } of results) expect(artwork(car, year)).toBeUndefined()
  }
})
it('revalidates stored IDs, colors, variants and model years', () => {
  const sel = { id: identity(civic.car), year: 2016, variant: civic.variant, paint: 'White' }
  expect(restore(JSON.stringify(sel))).toEqual(civic)
  for (const patch of [
    { year: 1995 },
    { id: 'missing' },
    { paint: 'constructor' },
    { variant: 'unknown' },
  ]) {
    expect(restore(JSON.stringify({ ...sel, ...patch }))).toBeNull()
  }
  expect(restore('bad-json')).toBeNull()
})

it('isolates trims even inside a shared generation and crossing engine years', () => {
  expect(artwork(civic.car, 2016, civic.variant)?.asset).toBe('civic-x')
  expect(artwork(civic.car, 2016, '1.5 VTEC Turbo CVT')).toBeUndefined()
  expect(artwork(civic.car, 2016, '1.8 i-VTEC CVT')).toBeUndefined()
  expect(artwork(cultus.car, 2007, 'VXRi')).toBeUndefined()
  expect(artwork(cultus.car, 2007, 'VXR')).toBeUndefined()
})

it('keeps unbranded fallback bodies separate from dedicated studies for every selection', () => {
  let studies = 0
  let fallbacks = 0
  for (const { car } of search('')) {
    for (const year of modelYears(car)) {
      for (const variant of ['', ...car.variants]) {
        const model = previewModel(car, year, variant)
        if (!model) throw Error('Unmapped body ' + car.body)
        if (model.generic) {
          if (model.asset !== car.body || !model.label.startsWith('Generic ')) throw Error('Incorrect fallback')
          fallbacks++
        } else studies++
      }
    }
  }
  expect(studies).toBeGreaterThanOrEqual(8)
  expect(fallbacks).toBeGreaterThan(0)
  expect(previewModel(civic.car, 2016, '1.8 i-VTEC CVT')?.label).toBe('Generic sedan')
  expect(previewModel(cultus.car, 2007, 'VXR')?.label).toBe('Generic hatchback')
  expect(previewModel(civic.car, 1900, '')).toBeUndefined()
})

it('keeps old saves and ignores untrusted appearances without losing a valid selection', () => {
  const car = { id: identity(cultus.car), year: 2007, variant: '', paint: 'Silver' }
  const defaults = { finish: 'Original', wheels: 'Original', badge: 'None' }
  expect(restore(JSON.stringify(car))).toMatchObject(defaults)
  expect(restore(JSON.stringify({ ...car, finish: '__proto__', wheels: ['Bright'], badge: 'logo' })))
    .toMatchObject({ ...cultus, ...defaults })
  const look = { finish: 'Satin', wheels: 'Graphite', badge: 'Model' }
  expect(restore(JSON.stringify({ ...car, ...look, src: 'other' }))).toEqual({ ...cultus, ...look })
})

it('rejects two distinct typed years while preserving repeated years and numeric model names', () => {
  expect(search('Civic 2016 2017')).toEqual([])
  expect(search('Civic 2017 2016')).toEqual([])
  const repeated = search('Civic 2016 2016')
  expect(repeated.length).toBeGreaterThan(0)
  expect(repeated.every(({ year }) => year === 2016)).toBe(true)
  expect(repeated.some(({ car }) => car === civic.car)).toBe(true)

  const peugeot = search('Peugeot 2008')
  expect(peugeot.length).toBeGreaterThan(0)
  expect(peugeot.every(({ car }) => car.make === 'Peugeot' && car.model === '2008')).toBe(true)

  for (const query of ['Peugeot 2008 2023', 'Peugeot 2023 2008']) {
    const matches = search(query)
    expect(matches.length).toBeGreaterThan(0)
    expect(matches.every(({ car, year }) => car.make === 'Peugeot' && car.model === '2008' && year === 2023)).toBe(true)
  }
  expect(search('Peugeot 2008 2023 2024')).toEqual([])
})
