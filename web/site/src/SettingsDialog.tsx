import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { CloudUpload } from 'lucide-react'

type DialogState = {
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
  summary: ReactNode
  proposed?: ReactNode
  before: ReactNode
  children: ReactNode
}

export function SettingsDialog({ title, summary, proposed, before, children, changed,
  error, saving, save, restoreFocus }: Props) {
  const [review, setReview] = useState(false)
  const heading = useRef<HTMLHeadingElement>(null)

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
          <Dialog.Title tabIndex={-1} ref={heading}>{review ? 'Review' : 'Edit'} {title}</Dialog.Title>
          <Dialog.Description>
            Save to cloud, then restore on your panel.
          </Dialog.Description>
          {error && <div role="alert">{error}</div>}
          {review && proposed ? proposed : summary}
        </div>
        {review ? <div className="settings-before">When you started{before}</div> :
          <div className="look-options">{children}</div>}
        <div className="look-actions">
          <Dialog.Close className="text-link" disabled={saving}>Cancel</Dialog.Close>
          {review && <button className="text-link" disabled={saving} onClick={() => setReview(false)}>Back</button>}
          {review
            ? <button className="button" disabled={saving || !!error} onClick={save}>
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
