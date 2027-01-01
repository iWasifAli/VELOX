import { useState } from 'react'
import {
  ArrowLeft, ArrowRight, House, Map, Mic, Play, SkipForward, Volume1, Volume2, VolumeX,
} from 'lucide-react'
import { SettingsDialog, type EditorProps } from './SettingsDialog'
import type { Controls } from './settings'

const icons = {
  Voice: Mic, Home: House, Maps: Map, Softer: Volume1, Louder: Volume2, Mute: VolumeX, Play, Next: SkipForward,
}

const dockLabel = (name: keyof typeof icons) => name === 'Softer' ? 'Quieter' : name

// Android stores the nearest button first and mirrors each displayed row for a right-hand driver.
export function ControlsSummary({ value, label }: { value: Controls; label?: string }) {
  return <div className="controls-summary">
    <b>{value.miles ? 'Miles' : 'Kilometers'}</b> · {value.rightDriver ? 'Right' : 'Left'}-hand drive
    <ol aria-label={label} className="settings-dock" dir={value.rightDriver ? 'rtl' : 'ltr'}>
      {value.order.map(name => {
        const Icon = icons[name]
        return <li key={name} dir="ltr"><Icon size={19} aria-hidden="true" />{dockLabel(name)}</li>
      })}
    </ol>
  </div>
}

export function ControlsEditor({ original, save, ...props }: EditorProps<Controls>) {
  const [value, setValue] = useState(original)
  const [selected, select] = useState(original.order[0])
  const { order, miles, rightDriver } = value
  const index = order.indexOf(selected)
  const changed = miles !== original.miles || rightDriver !== original.rightDriver ||
    order.some((name, i) => name !== original.order[i])

  function move(delta: number) {
    const target = index + delta
    if (target < 0 || target >= order.length) return
    const next = order.slice()
    next.splice(index, 1)
    next.splice(target, 0, selected)
    setValue({ ...value, order: next })
  }

  const options = (
    <div className="control-options">
      <fieldset>
        <legend>Distance</legend>
        <div>
          <label><input type="radio" name="units" checked={!miles}
            onChange={() => setValue({ ...value, miles: false })} />Kilometers</label>
          <label><input type="radio" name="units" checked={miles}
            onChange={() => setValue({ ...value, miles: true })} />Miles</label>
        </div>
      </fieldset>
      <fieldset>
        <legend>Driver side</legend>
        <div>
          <label><input type="radio" name="side" checked={!rightDriver}
            onChange={() => setValue({ ...value, rightDriver: false })} />Left</label>
          <label><input type="radio" name="side" checked={rightDriver}
            onChange={() => setValue({ ...value, rightDriver: true })} />Right</label>
        </div>
      </fieldset>
    </div>
  )
  const Earlier = rightDriver ? ArrowRight : ArrowLeft
  const Later = rightDriver ? ArrowLeft : ArrowRight
  return (
    <SettingsDialog {...props} title="driving controls" changed={changed} save={() => save(value)}
      summary={options} proposed={<ControlsSummary value={value} label="Proposed dock order" />}
      before={<ControlsSummary value={original} label="Original dock order" />}>
      <div className="dock-editor" role="group" aria-label="Dock order">
        <div className="dock-position">
          <b>Dock order</b>
          <span aria-live="polite">{dockLabel(selected)} · {index + 1} of {order.length}</span>
        </div>
        <p>Start on the {rightDriver ? 'right' : 'left'}. Select a button to move.</p>
        <div className="dock-keys" dir={rightDriver ? 'rtl' : 'ltr'}>
          {order.map(name => {
            const Icon = icons[name]
            return <button key={name} dir="ltr" aria-label={'Select ' + dockLabel(name)} aria-pressed={selected === name}
              onClick={() => select(name)}>
              <Icon size={21} aria-hidden="true" />{dockLabel(name)}
            </button>
          })}
        </div>
        <div className="dock-moves" dir={rightDriver ? 'rtl' : 'ltr'}>
          <button aria-label={'Move ' + dockLabel(selected) + ' earlier'} aria-disabled={index === 0} onClick={() => move(-1)}>
            <Earlier size={18} aria-hidden="true" /> Earlier
          </button>
          <button aria-label={'Move ' + dockLabel(selected) + ' later'} aria-disabled={index === order.length - 1} onClick={() => move(1)}>
            Later <Later size={18} aria-hidden="true" />
          </button>
        </div>
      </div>
    </SettingsDialog>
  )
}
