import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { CloudUpload } from 'lucide-react'

export type DialogState = {
  error: string
  saving: boolean
  restoreFocus: () => void
}

export type EditorProps<T> = DialogState & {
  original: T
  save: (value: T) => void
}

type Props = DialogState & {
  save: () => void
  title: string
  changed: boolean
  children: ReactNode
} & (
  | { resolve?: false; summary: ReactNode; proposed?: ReactNode; before: ReactNode }
  | { resolve: true; count: number; choice: ReactNode; deletion: boolean }
)

export function SettingsDialog(props: Props) {
  const { title, resolve, changed, error, saving, save, restoreFocus } = props
  const [review, setReview] = useState(false)
  const heading = useRef<HTMLHeadingElement>(null)
  const confirm = props.resolve ? (props.deletion ? 'Keep deletion' : 'Keep this copy') : 'Save to cloud'
  const preview = props.resolve ? review && props.choice : (review && props.proposed) || props.summary

  useLayoutEffect(() => {
    heading.current?.focus()
  }, [review, error])

  return (
    <Dialog.Portal>
      <Dialog.Overlay className="overlay" />
      <Dialog.Content className="sheet settings-editor"
        onCloseAutoFocus={event => { event.preventDefault(); restoreFocus() }}
        onOpenAutoFocus={event => { event.preventDefault(); heading.current?.focus() }}>
        <div className="look-summary">
          <Dialog.Title tabIndex={-1} ref={heading}>{review ? 'Review' : resolve ? 'Resolve' : 'Edit'} {title}</Dialog.Title>
          <Dialog.Description>
            {props.resolve
              ? review ? 'Your selection' : 'Choose one of ' + props.count + ' cloud versions to keep.'
              : 'Review your changes before saving to the cloud.'}
          </Dialog.Description>
          {error && <div role="alert">{error}</div>}
          {preview}
        </div>
        {!review ? <div className="look-options">{props.children}</div> : props.resolve
          ? <div className="resolution-effect">
              <b>Other cloud copies of {title} will be removed.</b>
              <p>{props.deletion
                ? 'This keeps the deletion. Restoring it on a panel resets this category to its defaults.'
                : 'Panels with automatic updates enabled can apply this copy while Settings is open. Other panels require a manual restore.'}</p>
            </div>
          : <div className="settings-before">When you started{props.before}</div>}
        <div className="look-actions">
          <Dialog.Close className="text-link" disabled={saving}>Cancel</Dialog.Close>
          {review && <button className="text-link" disabled={saving} onClick={() => setReview(false)}>Back</button>}
          {review
            ? <button className="button" disabled={saving || !changed || !!error} onClick={save}>
                <CloudUpload aria-hidden="true" size={18} />
                {saving ? 'Saving…' : confirm}
              </button>
            : <button className="button" disabled={!changed || !!error} onClick={() => setReview(true)}>
                {resolve ? 'Review choice' : 'Review changes'}
              </button>}
        </div>
      </Dialog.Content>
    </Dialog.Portal>
  )
}
