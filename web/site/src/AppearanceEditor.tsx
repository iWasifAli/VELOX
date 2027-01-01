import { useLayoutEffect, useRef, useState, type CSSProperties } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { CloudUpload, Monitor, Moon, Sun } from 'lucide-react'
import { Scale, themes } from './CockpitDial'
import { appearance, brightnessLevels, type Appearance } from './settings'

type Props = {
  original: Appearance
  error: string
  saving: boolean
  save: (value: Appearance) => void
  restoreFocus: () => void
}

function description(value: Appearance) {
  return [value.theme, value.light, value.brightness ? value.brightness + '%' : 'Panel brightness'].join(' · ')
}

const lights = { System: Monitor, Day: Sun, Night: Moon }

export function AppearanceEditor({ original, error, saving, save, restoreFocus }: Props) {
  const [value, setValue] = useState(original)
  const [review, setReview] = useState(false)
  const heading = useRef<HTMLHeadingElement>(null)
  const changed = value.theme !== original.theme || value.light !== original.light ||
    value.brightness !== original.brightness
  const day = value.light === 'Day' || (value.light === 'System' && matchMedia('(prefers-color-scheme: light)').matches)
  const [name, , nightAccent, dayAccent, nightBase, dayBase] = themes.find(([theme]) => theme === value.theme)!
  const tone = day ? dayAccent : nightAccent
  const Light = lights[value.light]

  useLayoutEffect(() => {
    heading.current?.focus()
  }, [review, error])

  return (
    <Dialog.Portal>
      <Dialog.Overlay className="overlay" />
      <Dialog.Content className="sheet appearance-editor"
        onCloseAutoFocus={event => { event.preventDefault(); restoreFocus() }}
        onOpenAutoFocus={event => { event.preventDefault(); heading.current?.focus() }}>
        <div className="look-summary">
          <Dialog.Title tabIndex={-1} ref={heading}>{review ? 'Review appearance' : 'Edit appearance'}</Dialog.Title>
          <Dialog.Description>
            Save to your cloud backup. Restore on your panel to apply.
          </Dialog.Description>
          {error && <div role="alert">{error}</div>}
          <div className="display look-preview" data-theme={name} data-day={day} data-still="true"
            style={{ '--tone': tone, '--surface': day ? dayBase : nightBase } as CSSProperties}>
            <div className="meter" aria-hidden="true"><Scale name={name} /><b>68</b>km/h</div>
            <div aria-live="polite">
              <b>{name}</b>
              <span><Light aria-hidden="true" /> {value.light} · {value.brightness ? value.brightness + '%' : 'Panel'}</span>
            </div>
          </div>
        </div>
        {review ? <p>When you started<br /><b>{description(original)}</b></p> : <div className="look-options">
          <fieldset>
            <legend>Theme</legend>
            <div>
              {themes.map(([theme, , color]) => (
                <label key={theme} style={{ '--swatch': color } as CSSProperties}>
                  <input type="radio" name="theme" checked={value.theme === theme}
                    onChange={() => setValue({ ...value, theme })} />
                  {theme}
                </label>
              ))}
            </div>
          </fieldset>
          <fieldset>
            <legend>Lighting</legend>
            <div>
              {appearance.shape.light.options.map(light => (
                <label key={light}>
                  <input type="radio" name="light" checked={value.light === light}
                    onChange={() => setValue({ ...value, light })} />
                  {light}
                </label>
              ))}
            </div>
          </fieldset>
          <fieldset>
            <legend>Brightness</legend>
            <div className="look-levels">
              {[undefined, ...brightnessLevels].map(brightness => (
                <label key={brightness ?? 'panel'}>
                  <input type="radio" name="brightness" checked={value.brightness === brightness}
                    onChange={() => setValue({ ...value, brightness })} />
                  {brightness ? brightness + '%' : 'Panel'}
                </label>
              ))}
            </div>
          </fieldset>
        </div>}
        <div className="look-actions">
          <Dialog.Close className="text-link" disabled={saving}>Cancel</Dialog.Close>
          {review && <button className="text-link" disabled={saving} onClick={() => setReview(false)}>Back</button>}
          {review
            ? <button className="button" disabled={saving || !!error} onClick={() => save(value)}>
                <CloudUpload aria-hidden="true" size={18} />{saving ? 'Saving…' : 'Save to cloud'}
              </button>
            : <button className="button" disabled={!changed || !!error} onClick={() => setReview(true)}>
                Review changes
              </button>}
        </div>
      </Dialog.Content>
    </Dialog.Portal>
  )
}
