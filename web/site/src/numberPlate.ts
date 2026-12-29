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

// Original regional motifs, shared between the SVG inset and the 3D texture.
// The coordinates use a 512 × 170 plate and contain no registration or official marks.
export function motifPath(motif: string) {
  if (motif === 'hills') {
    return 'M6 34L55 12L99 27L165 9L236 28L290 16L326 29L401 9L457 24L506 13V35H6Z'
  }
  if (motif === 'stripe') return 'M6 6H47V164H6Z'
  if (motif === 'ajrak') {
    return Array.from({ length: 16 }, (_, n) =>
      'M' + (8 + n * 31) + ' 21l14 -14 14 14 -14 14z m8 0l6 -6 6 6 -6 6z',
    ).join(' ')
  }
  return ''
}

export function plateLayout(style: PlateStyle) {
  const stripe = style.motif === 'stripe'
  const header = style.motif === 'hills' || style.motif === 'ajrak'
  return {
    center: stripe ? 276 : 256,
    width: stripe ? 419 : 460,
    baseline: style.label ? (header ? 112 : 105) : 122,
    size: style.label ? (header ? 94 : 110) : 116,
  }
}
