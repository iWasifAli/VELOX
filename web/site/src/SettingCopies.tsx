import { useId, useState, type ReactNode } from 'react'
import { Monitor, Moon, Sun } from 'lucide-react'
import { ControlsSummary } from './ControlsEditor'
import { SettingsDialog, type DialogState } from './SettingsDialog'
import { startupAnimation, type CockpitSettings } from './settings'

type CategoryName = 'appearance' | 'controls'
type Copy = CockpitSettings[CategoryName]
const modes = { System: Monitor, Day: Sun, Night: Moon }

export function Category({ title, copy, children }: { title: string; copy: Copy; children?: ReactNode }) {
  const { enabledPanels, revision, value, alternatives } = copy
  return (
    <div role="group" aria-label={title} className="allowance">
      <div className="allowance-head">
        <h3>{title}</h3>
        {enabledPanels ? <b>{enabledPanels} panel{enabledPanels > 1 && 's'} enabled</b> : <span>No panels enabled</span>}
      </div>
      {revision === null ? 'No cloud copy yet.' : <>
        <div className="settings-version">
          <small>Latest copy · Revision {revision}</small>
          <Values value={value} />
        </div>
        {alternatives.map((other, index) => (
          <div className="settings-version" key={index}>
            <small>Competing version {index + 1}</small>
            <Values value={other} />
          </div>
        ))}
      </>}
      {children}
    </div>
  )
}

function Values({ value, choice = false }: { value: Copy['value']; choice?: boolean }) {
  if (value === null) return <b>Deleted</b>
  if ('theme' in value) {
    const Mode = modes[value.light]
    return (
      <div className="settings-look">
        <Mode size={21} aria-hidden="true" />
        <div>
          <b>{value.theme}</b> · {value.light} mode
          <div>{value.brightness ? value.brightness + '% brightness' : 'Panel brightness'}</div>
          <div>{startupAnimation(value)}</div>
        </div>
      </div>
    )
  }
  // In a radio label, a named list would hide the individual button names.
  return <ControlsSummary value={value} label={choice ? undefined : 'Saved dock order'} />
}

type ConflictProps = DialogState & {
  category: CategoryName
  choices: Copy['value'][]
  save: (value: Copy['value']) => void
}

export function ConflictDialog({ category, choices, save, ...props }: ConflictProps) {
  const prefix = useId()
  // A stored deletion is a valid choice. Only an unselected index means no decision.
  const [selected, select] = useState<number | null>(null)
  const title = category === 'appearance' ? 'appearance' : 'driving controls'
  const name = (index: number) => index ? 'Competing version ' + index : 'Latest copy'
  const choice = selected !== null && (
    <div className="resolved-version">
      <b>{name(selected)}</b>
      <Values value={choices[selected]} />
    </div>
  )
  return (
    <SettingsDialog {...props} resolve title={title} count={choices.length} changed={selected !== null}
      choice={choice} deletion={selected !== null && choices[selected] === null}
      save={() => { if (selected !== null) save(choices[selected]) }}>
      <div role="radiogroup" aria-label="Cloud versions" className="cloud-choices">
        {choices.map((value, index) => {
          const id = prefix + '-' + index
          return <div className="cloud-choice" key={id}>
            <input id={id} type="radio" name={prefix} checked={selected === index}
              onChange={() => select(index)} aria-labelledby={id + '-value'} />
            <div id={id + '-value'}>
              <label htmlFor={id}>{name(index)}</label>
              <Values value={value} choice />
            </div>
          </div>
        })}
      </div>
    </SettingsDialog>
  )
}
