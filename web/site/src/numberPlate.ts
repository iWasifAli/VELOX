import typeface from '../../../assets/vehicles/plate-type.json'
import styles from '../../../assets/vehicles/plate-styles.json'

export const plateStyles = styles
export type PlateStyle = (typeof styles)[number]
export const emptyPlate = { value: '', style: styles.find(style => style.id === 'islamabad')! }
export type Plate = typeof emptyPlate

// Keep this out of Selection. A number plate lives only in the current garage preview.
export const plateLimit = 12

export function upperPlate(value: string) {
  // Unicode case folding would silently turn some non-ASCII letters into ASCII pairs.
  return value.replace(/[a-z]/g, letter => letter.toUpperCase())
}

export function validPlate(value: string) {
  return value.length <= plateLimit && /^[A-Z0-9]+(?:[ -][A-Z0-9]+)*$/.test(value)
}

// Import only fixed artwork URLs. Registrations stay entirely inside the preview.
const backgrounds = import.meta.glob('../../../assets/vehicles/plates/*.png', {
  eager: true, import: 'default', query: '?url',
}) as Record<string, string>

export function plateBackground(style: PlateStyle) {
  return backgrounds['../../../assets/vehicles/plates/' + style.id + '.png']
}

// Identical optical size, relief and spacing to the Android canvas.
export function plateLayout({ value, style }: Plate) {
  let advance = 0
  const glyphs = Array.from(value, ch => {
    const x = advance
    advance += ch === ' ' ? 42 : 78
    return { x, path: typeface[ch as keyof typeof typeface] }
  }).filter(glyph => glyph.path)
  const width = advance - 26
  const sy = style.height / 90
  const sx = Math.min(sy, style.width / (width + 16))
  const x = style.center - width * sx / 2
  const y = style.baseline - style.height
  const layers = [
    { offset: 2, weight: 16, color: '#3c454a80' },
    { offset: -1, weight: 16, color: '#fffffff5' },
    { offset: 0, weight: 13, color: style.ink },
  ]
  return { glyphs, x, y, sx, sy, layers }
}
