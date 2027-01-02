import { useId, useState, type CSSProperties } from 'react'
import { Monitor, Moon, Sun } from 'lucide-react'
import { SettingsDialog, type EditorProps } from './SettingsDialog'
import { Scale, themes } from './CockpitDial'
import { appearance, brightnessLevels, startupAnimation, type Appearance } from './settings'

function description(value: Appearance) {
  return [value.theme, value.light, value.brightness ? value.brightness + '%' : 'Panel brightness'].join(' · ')
}

const lights = { System: Monitor, Day: Sun, Night: Moon }

export function AppearanceEditor({ original, save, ...props }: EditorProps<Appearance>) {
  const [value, setValue] = useState(original)
  const hint = useId()
  const { skipStartupAnimation, ...enabled } = value
  const changed = value.theme !== original.theme || value.light !== original.light ||
    value.brightness !== original.brightness || skipStartupAnimation !== original.skipStartupAnimation
  const day = value.light === 'Day' || (value.light === 'System' && matchMedia('(prefers-color-scheme: light)').matches)
  const [name, , nightAccent, dayAccent, nightBase, dayBase] = themes.find(([theme]) => theme === value.theme)!
  const tone = day ? dayAccent : nightAccent
  const Light = lights[value.light]

  const preview = (
    <div className="display look-preview" data-theme={name} data-day={day} data-still="true"
      style={{ '--tone': tone, '--surface': day ? dayBase : nightBase } as CSSProperties}>
      <div className="meter" aria-hidden="true"><Scale name={name} /><b>68</b>km/h</div>
      <div aria-live="polite">
        <b>{name}</b>
        <span><Light aria-hidden="true" /> {value.light} · {value.brightness ? value.brightness + '%' : 'Panel'}</span>
      </div>
    </div>
  )
  const summary = (
    <>
      {preview}
      <label className="startup-option">
        {startupAnimation(value)}
        <input type="checkbox" role="switch" aria-label="Startup animation" aria-describedby={hint}
          checked={!skipStartupAnimation}
          onChange={event => setValue(event.target.checked ? enabled : { ...enabled, skipStartupAnimation: true })} />
        <small id={hint}>Reduced motion on the panel skips it. Spoken greetings are separate.</small>
      </label>
    </>
  )
  return (
    <SettingsDialog {...props} title="appearance" summary={summary}
      proposed={<>{preview}<b>{startupAnimation(value)}</b></>}
      before={<b>{description(original)}<br />{startupAnimation(original)}</b>}
      changed={changed} save={() => save(value)}>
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
    </SettingsDialog>
  )
}
