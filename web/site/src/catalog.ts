import art from '../../../assets/vehicles/artwork.json'
import vehicles from '../../../assets/vehicles/pakistan.json'
export type Car = (typeof vehicles)[number]
export const makes = [...new Set(vehicles.map((car) => car.make))].sort()
export const families = new Set(vehicles.map((car) => car.make + ' ' + car.model)).size
export const colors = {
  White: '#F2F4F6',
  Silver: '#B9C0C6',
  Red: '#D92C35',
  Blue: '#2465ED',
  Black: '#23262F',
  Green: '#118578',
}
export const finishes = ['Original', 'Gloss', 'Satin', 'Matte'] as const
export const wheelFinishes = ['Original', 'Bright', 'Graphite', 'Bronze'] as const
const badges = ['None', 'Make', 'Model'] as const
export type Selection = {
  car: Car
  year: number
  variant: string
  paint: keyof typeof colors
  finish: (typeof finishes)[number]
  wheels: (typeof wheelFinishes)[number]
  badge: (typeof badges)[number]
}
export const standard = { finish: 'Original', wheels: 'Original', badge: 'None' } as const

export const identity = (car: Car) =>
  [car.make, car.model, car.generation, car.from, car.to, car.market].join('|')
export function artwork(car: Car, year: number, variant = '') {
  // An unspecified 2007 Cultus has two possible powertrains. Display a shared
  // study only if both catalog scopes point to exactly the same exterior.
  if (car === cultus.car) {
    const possible = series.filter((c) => !variant || c.variants.includes(variant))
    const entries = possible.map((c) => findArt(c, year, variant))
    if (!entries[0] || entries.some((item) => item?.asset !== entries[0]?.asset)) return undefined
    return entries.find((item) => item?.status === 'study') ?? entries[0]
  }
  return findArt(car, year, variant)
}
function findArt(car: Car, year: number, variant: string) {
  return art.find(
    (item) =>
      item.make === car.make &&
      item.model === car.model &&
      item.generation === car.generation &&
      item.variants.includes(variant) &&
      item.market === car.market &&
      year >= item.from &&
      year <= item.to,
  )
}
const bodyStyles = new Set(['coupe', 'hatchback', 'pickup', 'sedan', 'suv', 'van', 'wagon'])

export function previewModel(car: Car, year: number, variant: string) {
  if (!modelYears(car).includes(year) || (variant && !car.variants.includes(variant))) return
  const match = artwork(car, year, variant)
  if (match) return { asset: match.asset, label: match.status === 'study' ? 'Design study' : 'Verified model', generic: false }
  if (bodyStyles.has(car.body)) {
    const label = 'Generic ' + (car.body === 'suv' ? 'SUV' : car.body)
    return { asset: car.body, label, generic: true }
  }
}
export const civic: Selection = {
  ...standard,
  car: vehicles.find(
    (car) =>
      car.make === 'Honda' && car.model === 'Civic' && car.generation === 'X (FC)' && car.from === 2016,
  )!,
  year: 2016,
  variant: '1.8 Oriel i-VTEC CVT',
  paint: 'White',
}
export const corolla: Selection = {
  ...standard,
  car: vehicles.find(car => car.make === 'Toyota' && car.model === 'Corolla' &&
    car.generation === 'X (E140) facelift' && car.market === 'local' && car.from === 2011)!,
  year: 2011,
  variant: 'XLi 1.3 VVT-i',
  paint: 'White',
}
// Both series were on sale in 2007. The quick pick intentionally leaves the engine unspecified.
const series = vehicles.filter(
  (car) => car.make === 'Suzuki' && car.model === 'Cultus' && car.from <= 2007 && car.to >= 2007,
)
export const cultus: Selection = {
  ...standard,
  car: {
    ...series[0],
    from: 2007,
    to: 2007,
    generation: 'I · Engine unspecified',
    variants: series.flatMap((c) => c.variants),
  },
  year: 2007,
  variant: '',
  paint: 'Silver',
}
function tokens(s: string): string[] {
  return (
    s
      .normalize('NFKD')
      .toLowerCase()
      .replace(/\p{M}/gu, '')
      .match(/\d+\.\d+|[\p{L}\d]+/gu) ?? []
  )
}
const index = vehicles.map((car) => ({
  car,
  words: tokens(
    [car.make, car.model, car.generation, car.body, car.market, ...car.variants, ...car.aliases].join(
      ' ',
    ),
  ),
}))
export const years = [...new Set(vehicles.flatMap((car) => modelYears(car)))].sort((a, b) => b - a)
export function modelYears(car: Car) {
  return Array.from({ length: car.to - car.from + 1 }, (_, i) => car.to - i)
}
export function search(query: string, make = '', year = 0) {
  const parts = tokens(query)
  const matches = []
  for (const { car, words } of index) {
    if ((make && car.make !== make) || (year && (year < car.from || year > car.to))) continue
    let score = 0
    let matchedYear = year
    for (const part of parts) {
      if (
        /^(19|20)\d{2}$/.test(part) &&
        +part >= car.from &&
        +part <= car.to &&
        (!matchedYear || +part === matchedYear)
      ) {
        matchedYear = +part
      } else if (words.includes(part)) score += 2
      else if (part.length > 1 && words.some((w) => w.startsWith(part))) score++
      else {
        score = -1
        break
      }
    }
    if (score >= 0) matches.push({ car, score, year: matchedYear || car.to })
  }
  return matches.sort((a, b) => b.score - a.score || b.car.to - a.car.to)
}
export const key = 'velox.garage.v1'
export function restore(raw: string | null): Selection | null {
  if (!raw) return null
  try {
    const { id, year, variant, paint, finish, wheels, badge } = JSON.parse(raw)
    const car = [cultus.car, ...vehicles].find((c) => identity(c) === id)
    if (
      car &&
      modelYears(car).includes(year) &&
      (variant === '' || car.variants.includes(variant)) &&
      typeof paint === 'string' &&
      Object.hasOwn(colors, paint)
    )
      return {
        car, year, variant, paint: paint as Selection['paint'],
        finish: finishes.find(value => value === finish) ?? standard.finish,
        wheels: wheelFinishes.find(value => value === wheels) ?? standard.wheels,
        badge: badges.find(value => value === badge) ?? standard.badge,
      }
  } catch {
    /* A stale or damaged preview should never block the catalog. */
  }
  return null
}
