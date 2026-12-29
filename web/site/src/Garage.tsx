import { useCallback, useEffect, useRef, useState } from 'react'
import type { createStudio } from './studio'
import {
  Box,
  Camera,
  Check,
  ChevronRight,
  RotateCcw,
  Save,
  Search,
  Maximize2,
  Minimize2,
} from 'lucide-react'
import {
  previewModel,
  civic,
  corolla,
  colors,
  cultus,
  families,
  finishes,
  wheelFinishes,
  standard,
  identity,
  key,
  makes,
  modelYears,
  restore,
  search,
  years,
  type Selection,
} from './catalog'
import { emptyPlate, motifPath, plateLayout, plateLimit, plateStyles, upperPlate, validPlate, type Plate } from './numberPlate'
import './garage.css'

declare const __BADGES__: Record<string, string>
function Badge({ make }: { make: string }) {
  return __BADGES__[make] ? (
    <span className="badge">
      <img src={__BADGES__[make]} alt="" />
    </span>
  ) : (
    <span className="badge letters" aria-hidden="true">
      {make.slice(0, 2).toUpperCase()}
    </span>
  )
}

function exitStudio(stage: HTMLElement | null | undefined) {
  if (stage && document.fullscreenElement === stage)
    void document.exitFullscreen().catch(() => stage.querySelector('canvas')?.focus())
}

function PlateInset({ value, style }: Plate) {
  const layout = plateLayout(style)
  return (
    <svg className="plate-preview" viewBox="0 0 512 170" role="img"
      aria-label={'Plate preview · ' + value + ' · ' + style.name}>
      <rect width="512" height="170" fill={style.ink} />
      <rect x="6" y="6" width="500" height="158" fill={style.paper} />
      <path d={motifPath(style.motif)} fill={style.accent} fillRule="evenodd" />
      <g fill={style.ink} fontFamily="sans-serif" fontWeight="bold" textAnchor="middle">
        <text x={layout.center} y={layout.baseline}
          fontSize={Math.min(layout.size, layout.width / (value.length * 0.94))}>{value}</text>
        <text x={layout.center} y="154" fontSize="36">{style.label}</text>
      </g>
    </svg>
  )
}

function Viewer({ asset, label, choice, plate, onFail, onWheels }: {
  asset: string
  label: string
  choice: Selection
  plate: Plate
  onFail: () => void
  onWheels: (available: boolean) => void
}) {
  const { paint, finish, wheels } = choice
  const canvas = useRef<HTMLCanvasElement>(null)
  const [viewer, setViewer] = useState<Awaited<ReturnType<typeof createStudio>> | null>(null)
  const [large, enlarge] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    const display = canvas.current
    display?.addEventListener('webglcontextlost', onFail)
    import('./studio')
      .then(async ({ createStudio }) => {
        if (!canvas.current || controller.signal.aborted) return
        const studio = await createStudio(canvas.current, asset, controller.signal)
        if (!controller.signal.aborted) {
          setViewer(studio)
          onWheels(studio.supportsWheels)
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) onFail()
      })
    const stage = display?.parentElement
    function fullscreen() {
      enlarge(!!stage && document.fullscreenElement === stage)
    }
    fullscreen()
    document.addEventListener('fullscreenchange', fullscreen)
    return () => {
      document.removeEventListener('fullscreenchange', fullscreen)
      display?.removeEventListener('webglcontextlost', onFail)
      exitStudio(stage)
      controller.abort()
    }
  }, [asset, onFail, onWheels])
  useEffect(() => {
    viewer?.recolor(paint, finish, wheels)
  }, [viewer, paint, finish, wheels])
  useEffect(() => {
    viewer?.numberPlate(plate)
  }, [viewer, plate])
  return (
    <>
      <canvas
        className="orbit"
        ref={canvas}
        tabIndex={0}
        aria-label={label + '. Drag or use arrow keys to rotate, plus and minus to zoom, Home to reset.'}
        onKeyDown={(event) => {
          if (
            ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', '+', '-', '=', 'Home'].includes(
              event.key,
            )
          ) {
            event.preventDefault()
            viewer?.adjust(event.key)
          }
        }}
      />
      {large && <span className="frame-label">{label}</span>}
      {viewer ? (
        <div className="reset">
          <button className="icon" aria-label="Reset view" onClick={viewer.reset}>
            <RotateCcw />
          </button>
          {document.fullscreenEnabled && (
            <button
              className="icon"
              aria-label={large ? 'Exit full screen' : 'Full screen'}
              onClick={() => {
                const stage = canvas.current?.parentElement
                if (large) exitStudio(stage)
                else void stage?.requestFullscreen()
                  .then(() => { if (!canvas.current) exitStudio(stage) })
                  .catch(() => canvas.current?.focus())
              }}
            >
              {large ? <Minimize2 /> : <Maximize2 />}
            </button>
          )}
        </div>
      ) : (
        <div className="loading" role="status">
          Loading 3D…
        </div>
      )}
    </>
  )
}

function initialPreview() {
  try {
    return restore(localStorage.getItem(key))
  } catch {
    return null
  }
}

export default function Garage() {
  const [saved, setSaved] = useState(initialPreview)
  const [choice, setChoice] = useState(saved ?? civic)
  const [initial, setInitial] = useState(choice)
  const [wheelsAvailable, setWheelsAvailable] = useState(true)
  const [plate, setPlate] = useState(emptyPlate)
  const showPlate = validPlate(plate.value)
  const plateError = plate.value !== '' && !showPlate
  useEffect(() => {
    const clear = () => setPlate(emptyPlate)
    window.addEventListener('pagehide', clear)
    return () => window.removeEventListener('pagehide', clear)
  }, [])
  const [query, setQuery] = useState('')
  const [make, setMake] = useState('')
  const [yearFilter, setYearFilter] = useState(0)
  const [three, setThree] = useState(false)
  const [message, setMessage] = useState('')
  const [badModel, fail] = useState(false)
  const modelUnavailable = useCallback(() => fail(true), [])
  const [limit, setLimit] = useState(24)
  const preview = useRef<HTMLElement>(null)
  const { car, year, variant, paint, finish, wheels, badge } = choice
  const text = badge === 'Make' ? car.make : badge === 'Model' ? car.model : null
  const previous = saved?.car === car ? saved : initial
  const edited = paint !== previous.paint || finish !== previous.finish ||
    wheels !== previous.wheels || badge !== previous.badge
  const model = previewModel(car, year, variant)
  const asset = model?.asset
  const interactive = Boolean(asset && three && !badModel)
  const wheelWarning = interactive && !wheelsAvailable
  const matches = search(query, make, yearFilter)
  function edit(change: Partial<Omit<Selection, 'car'>>) {
    if ('year' in change || 'variant' in change) setPlate(emptyPlate)
    setChoice({ ...choice, ...change })
    setMessage('')
  }
  function select(next: Selection) {
    setPlate(emptyPlate)
    setInitial(next)
    setChoice(next)
    setMessage('')
    fail(false)
    if (matchMedia('(max-width: 780px)').matches) preview.current?.scrollIntoView({ block: 'start' })
  }
  function clearFilters() {
    setQuery('')
    setMake('')
    setYearFilter(0)
    setLimit(24)
  }
  function save(next: Selection | null) {
    try {
      if (next)
        localStorage.setItem(key, JSON.stringify({ ...next, car: undefined, id: identity(next.car) }))
      else localStorage.removeItem(key)
      setSaved(next)
      setMessage(next ? 'Saved in this browser.' : 'Saved preview removed.')
    } catch {
      setMessage('Browser storage unavailable. Your changes are temporary.')
    }
  }
  return (
    <div className="garage wrap">
      <div className="garage-heading">
        <div>
          <div className="eyebrow">
            <span />
            Pakistan collection
          </div>
          <h1>Vehicle garage</h1>
        </div>
        <div className="picks">
          <button
            onClick={() => {
              clearFilters()
              select(civic)
            }}
          >
            White Civic X · 2016
          </button>
          <button
            onClick={() => {
              clearFilters()
              select(cultus)
            }}
          >
            Silver Cultus · 2007
          </button>
          <button
            onClick={() => {
              clearFilters()
              select(corolla)
            }}
          >
            Corolla XLi · 2011 facelift
          </button>
        </div>
      </div>
      <div className="garage-grid">
        <div className="catalog">
          <div className="search">
            <Search size={19} />
            <input
              type="search"
              value={query}
              aria-label="Search vehicles"
              placeholder="Search model, year or variant"
              onChange={(e) => {
                setQuery(e.target.value)
                setLimit(24)
              }}
            />
          </div>
          <div className="fields">
            <select value={make} aria-label="Make" onChange={(e) => setMake(e.target.value)}>
              <option value="">All {makes.length} makes</option>
              {makes.map((m) => (
                <option key={m}>{m}</option>
              ))}
            </select>
            <select
              value={yearFilter}
              aria-label="Filter by year"
              onChange={(e) => setYearFilter(+e.target.value)}
            >
              <option value={0}>All years</option>
              {years.map((y) => (
                <option key={y}>{y}</option>
              ))}
            </select>
          </div>
          <div className="count">
            <span role="status">
              {matches.length} entries · {families} models in collection
            </span>
            <button onClick={clearFilters}>Reset</button>
          </div>
          <section className="results" aria-label="Search results" key={query + make + yearFilter}>
            {!matches.length && <p>No matches. Try a shorter name or remove a filter.</p>}
            {matches.slice(0, limit).map(({ car: item, year: y }) => (
              <button
                key={identity(item)}
                aria-pressed={car === item}
                onClick={() => select({ ...standard, car: item, year: y, variant: '', paint })}
              >
                <Badge make={item.make} />
                <span>
                  <b>
                    {item.make} {item.model}
                  </b>{' '}
                  {item.generation}{' '}
                  <small>
                    {item.from}–{item.to} · {item.market === 'local' ? 'Local' : 'Import'} ·{' '}
                    {item.variants.length} variants
                  </small>
                </span>
                {car === item ? <Check /> : <ChevronRight />}
              </button>
            ))}
            {matches.length > limit && (
              <button className="more" onClick={() => setLimit(limit + 24)}>
                Show more vehicles
              </button>
            )}
          </section>
        </div>
        <section className="studio" ref={preview} aria-label="Vehicle preview">
          <div className="stage">
            <div className="car-title">
              <Badge make={car.make} />
              <div>
                <h2>
                  {car.make} {car.model}
                </h2>
                <p>
                  {car.generation} · {year}
                </p>
              </div>
            </div>
            <div className="turntable">
              {!asset ? (
                <div className="pending-art">
                  <Box />
                  <strong>Model in preparation</strong>
                  <span>You can save this selection while the artwork is being made.</span>
                </div>
              ) : three && !badModel ? (
                <Viewer label={model.label} asset={asset} key={asset} choice={choice} plate={plate}
                  onFail={modelUnavailable} onWheels={setWheelsAvailable} />
              ) : (
                <img
                  key={asset}
                  src={import.meta.env.BASE_URL + 'models/' + asset + '.webp'}
                  alt={model.generic ? model.label + ' preview' : car.make + ' ' + car.model + ' ' + car.generation + ' studio render'}
                />
              )}
              {showPlate && !interactive && <PlateInset {...plate} />}
              {text && (
                <span role="img" aria-label={'Text badge · ' + text} className="car-tag">{text}</span>
              )}
            </div>
            {asset && (
              <div className="art-note">
                <span>
                  {model.label} ·{' '}
                  {three && !badModel ? 'Drag to rotate' : 'Fixed image'}
                </span>
                <button
                  className="button glass small"
                  onClick={() => {
                    setThree(!three || badModel)
                    fail(false)
                  }}
                >
                  {three && !badModel ? (
                    <>
                      <Camera />
                      Image
                    </>
                  ) : (
                    <>
                      <Box />
                      3D view
                    </>
                  )}
                </button>
              </div>
            )}
          </div>
          {asset && badModel && (
            <p role="alert">3D unavailable. The image and selection are still available.</p>
          )}
          <div className="settings">
            <div className="fields">
              <label>
                Model year
                <select
                  value={year}
                  onChange={(e) => {
                    edit({ year: +e.target.value })
                    fail(false)
                  }}
                >
                  {modelYears(car).map((y) => (
                    <option key={y}>{y}</option>
                  ))}
                </select>
              </label>
              <label>
                Variant
                <select
                  value={variant}
                  onChange={(e) => {
                    edit({ variant: e.target.value })
                    fail(false)
                  }}
                >
                  <option value="">Unspecified</option>
                  {car.variants.map((v) => (
                    <option key={v}>{v}</option>
                  ))}
                </select>
              </label>
            </div>
            <div className="plate-setting">
              <div className="plate-controls">
                <div>
                  <label htmlFor="plate-entry">Number plate</label>
                  <div className="plate-entry">
                    <input
                      id="plate-entry"
                      autoComplete="off"
                      autoCapitalize="characters"
                      autoCorrect="off"
                      spellCheck={false}
                      placeholder="ABC-123"
                      maxLength={plateLimit}
                      value={plate.value}
                      aria-invalid={plateError}
                      aria-describedby="plate-help"
                      onChange={event => setPlate({ ...plate, value: upperPlate(event.target.value) })}
                    />
                    <button type="button" className="text-link" aria-label="Clear number plate"
                      disabled={!plate.value && plate.style === emptyPlate.style}
                      onClick={() => setPlate(emptyPlate)}>Clear</button>
                  </div>
                </div>
                <label>
                  Plate design
                  <select value={plate.style.id} autoComplete="off" onChange={event => {
                    const style = plateStyles.find(item => item.id === event.target.value)
                    if (style) setPlate({ ...plate, style })
                  }}>
                    {plateStyles.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                </label>
              </div>
              <p id="plate-help" role="status">
                {plateError
                  ? 'Use A–Z or 0–9. Add single spaces or hyphens only between groups.'
                  : 'Optional · Up to 12 characters. Your plate stays private to this preview and is never saved.'}
              </p>
            </div>
            <div className="paints" role="group" aria-label="Paint">
              <span>Paint · {paint}</span>
              <div>
                {Object.entries(colors).map(([name, color]) => (
                  <button
                    key={name}
                    title={name}
                    aria-pressed={name === paint}
                    aria-label={name}
                    onClick={() => edit({ paint: name as Selection['paint'] })}
                  >
                    <i style={{ background: color }} />
                  </button>
                ))}
              </div>
            </div>
            <div className="appearance">
              <label>
                Paint finish
                <select value={finish} onChange={e => edit({ finish: e.target.value as Selection['finish'] })}>
                  {finishes.map(value => <option key={value}>{value}</option>)}
                </select>
              </label>
              <label>
                Wheel faces
                <select value={wheels} onChange={e => edit({ wheels: e.target.value as Selection['wheels'] })}>
                  {wheelFinishes.map(value => <option key={value}>{value}</option>)}
                </select>
              </label>
              <label>
                Text badge
                <select value={badge} onChange={e => edit({ badge: e.target.value as Selection['badge'] })}>
                  <option value="None">No badge</option>
                  <option value="Make">Make · {car.make}</option>
                  <option value="Model">Model · {car.model}</option>
                </select>
              </label>
            </div>
            <p role="status">
              {!asset
                ? 'Paint preview is limited to the swatch.'
                : wheelWarning
                  ? 'Only paint is shown. Wheel finishes are unavailable for this model or browser.'
                  : interactive
                    ? 'Paint and wheel finishes appear in 3D.'
                    : 'The image keeps its original colors. Open 3D to see paint and wheel finishes.'}{' '}
              {model?.generic
                ? 'The body style represents this vehicle category. Details may differ from your car.'
                : 'Years and trims are approximate.'}
            </p>
            <div className="save">
              <button className="button small" onClick={() => save(choice)}>
                <Save />
                Save preview
              </button>
              {edited && (
                <button className="text-link" onClick={() => edit({
                  paint: previous.paint, finish: previous.finish, wheels: previous.wheels, badge: previous.badge,
                })}>
                  Revert appearance
                </button>
              )}
              {saved && (
                <button className="text-link" onClick={() => save(null)}>
                  Clear saved
                </button>
              )}
              <span role="status">{message}</span>
            </div>
            <p>Visible to anyone using this browser. No changes to your panel.</p>
          </div>
        </section>
      </div>
      <p className="safety">
        Use while parked. Trademarks belong to their respective owners. VELOX is independent of the
        manufacturers.
      </p>
    </div>
  )
}
