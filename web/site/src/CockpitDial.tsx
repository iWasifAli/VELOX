export const themes = [
  ['Modern', 'Satin finishes, cool light and a compact speed arc.', '#76deff', '#005b88', '#070d16', '#ebf2f8'],
  ['Clean', 'Open space with fine lines and a clear digital readout.', '#9ab9ff', '#274a97', '#13161d', '#f4f7fa'],
  ['Futuristic', 'A luminous segmented scale on glass.', '#5ef5dc', '#006154', '#041416', '#e3f5f4'],
  ['Elegant', 'A warm metallic dial with fine analogue markings.', '#ffd39a', '#784620', '#191817', '#f6f1e7'],
  ['Simple', 'High contrast and oversized numbers put clarity first.', '#ffffff', '#000000', '#000000', '#ffffff'],
  ['Sport', 'A bold speed arc with precise timing marks.', '#ff9079', '#a22010', '#100f12', '#f0edec'],
] as const

// The static 68 km/h illustration uses the same scale and sweep as the panel.
export function Scale({ name }: { name: string }) {
  const ticks = name === 'Futuristic' ? 60 : 40
  const speed = 68
  const arc = 'M20.3 79.7 A42 42 0 1 1 79.7 79.7'
  return (
    <svg className="dial" viewBox="0 0 100 100" aria-hidden="true" fill="none" stroke="currentColor">
      {name === 'Clean' && <>
        <path d="M10 83H90" opacity=".25" strokeWidth=".5" />
        <path d="M10 83H90" className="lit" pathLength="200" strokeDasharray={speed + ' 200'} />
      </>}
      {(name === 'Modern' || name === 'Sport') && (
        <g strokeWidth={name === 'Sport' ? 4.5 : 2.7} strokeLinecap={name === 'Sport' ? 'butt' : 'round'}>
          <path d={arc} opacity=".18" />
          <path d={arc} className="lit" pathLength="200" strokeDasharray={speed + ' 200'} />
        </g>
      )}
      {name === 'Elegant' && <g className="lit">
        <circle cx="50" cy="50" r="42" strokeWidth="1.4" />
        <circle cx="50" cy="50" r="32" strokeWidth=".5" opacity=".6" />
        <path d="M50 9V22" strokeWidth="1.6" transform={`rotate(${-135 + 270 * speed / 200} 50 50)`} />
      </g>}
      {['Futuristic', 'Sport', 'Elegant'].includes(name) && Array.from({ length: ticks + 1 }, (_, index) => {
        const active = name === 'Futuristic' && index / ticks < speed / 200
        return <path key={index} d={index % 5 ? 'M50 11V14' : 'M50 11V17'}
          transform={`rotate(${-135 + 270 * index / ticks} 50 50)`}
          className={active ? 'lit' : ''} opacity={active ? 1 : index % 5 ? 0.22 : 0.58}
          strokeWidth={name === 'Futuristic' ? 1.65 : 0.5} />
      })}
    </svg>
  )
}
