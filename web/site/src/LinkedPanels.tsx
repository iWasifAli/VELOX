import { useCallback, useEffect, useRef, useState } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import type { Session, SupabaseClient } from '@supabase/supabase-js'
import { Monitor, RefreshCw } from 'lucide-react'
import { z } from 'zod'
import { readBoundedJson } from './boundedJson'
import { api } from './config'
import { AccountSection } from './AccountSection'
import { currentToken } from './session'

const DEVICES_MAX_BYTES = 64 * 1024
export const MAX_LINKED_DEVICES = 100

const panel = z.object({
  deviceId: z.uuid().toLowerCase(),
  panelName: z.string().trim().min(1).max(128),
  expiresAt: z.iso.datetime({ offset: true }),
})
export const inventory = z.object({
  devices: z
    .array(panel)
    .max(MAX_LINKED_DEVICES)
    .refine((rows) => new Set(rows.map((row) => row.deviceId)).size === rows.length),
})
type Device = z.infer<typeof panel>
type Props = { session: Session; client: SupabaseClient }
const sessionError = 'Your session changed or expired. Reload the page or sign in again.'

function label(device: Device) {
  return device.panelName + ' · ' + device.deviceId.slice(-8)
}

export function LinkedPanels({ session, client }: Props) {
  if (!api) return <p>Linked panel management is unavailable on this site.</p>
  return (
    <AccountSection session={session} icon={Monitor} title="Linked panels" label="Panel access">
      <PanelList client={client} session={session} />
    </AccountSection>
  )
}

function PanelList({ session, client }: Props) {
  const owner = session.user.id
  const [devices, setDevices] = useState<Device[]>([])
  const [status, setStatus] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(true)
  const current = useRef<AbortController | null>(null)
  const refresh = useRef<HTMLButtonElement>(null)
  const restoreFocus = useRef(false)

  useEffect(() => {
    if (!busy && restoreFocus.current) {
      restoreFocus.current = false
      refresh.current?.focus()
    }
  }, [busy])

  const run = useCallback(
    async (device?: Device) => {
      if (!api || current.current) return
      const request = new AbortController()
      current.current = request
      const timer = setTimeout(() => request.abort(), 12000)
      setBusy(true)
      setError('')
      setStatus(device ? 'Revoking access…' : 'Loading linked panels…')
      let message = device
        ? 'Could not confirm revocation. Refresh the list to check access before trying again.'
        : 'Could not load linked panels. Check your connection and refresh the list.'
      // The session storage backing Supabase can change while the dialog or the network is pending.
      async function verifySession() {
        const token = await currentToken(client, owner)
        if (request.signal.aborted) throw new Error()
        if (!token) {
          message = sessionError
          throw new Error()
        }
        return token
      }
      try {
        const token = await verifySession()
        const response = await fetch(api + '/v1/devices' + (device ? '/' + device.deviceId : ''), {
          method: device ? 'DELETE' : 'GET',
          headers: { Authorization: 'Bearer ' + token },
          credentials: 'omit',
          redirect: 'error',
          cache: 'no-store',
          signal: request.signal,
        })
        if (response.status === 401 || response.status === 403) message = sessionError
        if (device && response.status === 410)
          message = 'This panel is no longer available. Refresh to check the latest list.'
        if (device && response.status === 204) {
          await verifySession()
          setDevices((rows) => rows.filter((row) => row.deviceId !== device.deviceId))
          setStatus('Access revoked for ' + label(device) + '.')
        } else if (!device && response.status === 200) {
          const { devices } = inventory.parse(await readBoundedJson(response, DEVICES_MAX_BYTES))
          await verifySession()
          setDevices(devices)
          setStatus('')
        } else throw new Error()
      } catch {
        if (current.current !== request) return
        setDevices([])
        setStatus('')
        setError(message)
      } finally {
        clearTimeout(timer)
        if (current.current === request) {
          current.current = null
          setBusy(false)
        }
      }
    },
    [client, owner],
  )

  useEffect(() => {
    void run()
    return () => {
      current.current?.abort()
      current.current = null
    }
  }, [run])

  return (
    <>
      <div className="linked-tools">
        <span>Active access</span>
        <button ref={refresh} className="text-link" disabled={busy} onClick={() => run()}>
          <RefreshCw size={16} aria-hidden="true" />
          Refresh panels
        </button>
      </div>
      <div role="status">{status}</div>
      <div role="alert">{error}</div>
      {!busy && !error && !devices.length && <p>No linked panels.</p>}
      <ul>
        {devices.map((device) => (
          <li key={device.deviceId}>
            <div>
              <b>{label(device)}</b>
              <small>
                Expires{' '}
                <time dateTime={device.expiresAt}>{new Date(device.expiresAt).toLocaleString()}</time>
              </small>
            </div>
            <Dialog.Root>
              <Dialog.Trigger
                disabled={busy}
                className="text-link"
                aria-label={'Revoke ' + label(device)}
              >
                Revoke
              </Dialog.Trigger>
              <Dialog.Portal>
                <Dialog.Overlay className="overlay" />
                <Dialog.Content className="sheet revoke-panel">
                  <Dialog.Title>Revoke access?</Dialog.Title>
                  <Dialog.Description>
                    <b>{label(device)}</b> will lose access to your account and must sign in again. This
                    keeps your cloud data and cannot erase offline copies on the panel.
                  </Dialog.Description>
                  <Dialog.Close className="button glass full">Cancel</Dialog.Close>
                  <Dialog.Close
                    className="button full"
                    onClick={() => {
                      restoreFocus.current = true
                      void run(device)
                    }}
                  >
                    Revoke access
                  </Dialog.Close>
                </Dialog.Content>
              </Dialog.Portal>
            </Dialog.Root>
          </li>
        ))}
      </ul>
    </>
  )
}
