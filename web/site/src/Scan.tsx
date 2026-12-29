import { useCallback, useEffect, useRef, useState, type ChangeEvent } from 'react'
import { Link } from 'react-router-dom'
import { Camera, Check, ImagePlus, ScanLine, Clock3, Link2, Square, X } from 'lucide-react'
import jsQR from 'jsqr'
import { Panel } from './main'
import { parseInvite, connect, expired, type Invitation } from './invitations'
import { api } from './config'
import { currentToken, timerDelay, useSession } from './session'

function takePending() {
  try {
    const stored = sessionStorage.getItem('velox.scan')
    sessionStorage.removeItem('velox.scan')
    return stored
  } catch {
    return null
  }
}

function decode(source: HTMLImageElement | HTMLVideoElement, w: number, h: number) {
  const scale = Math.min(1, 1200 / Math.max(w, h))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(w * scale))
  canvas.height = Math.max(1, Math.round(h * scale))
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('No canvas support')
  ctx.drawImage(source, 0, 0, canvas.width, canvas.height)
  const image = ctx.getImageData(0, 0, canvas.width, canvas.height)
  return jsQR(image.data, image.width, image.height)?.data
}

function Review({ invite, reset }: { invite: Invitation; reset: () => void }) {
  const { session, client: auth, loading } = useSession()
  const driver = invite.purpose === 'pair'
  const client = driver ? auth : null
  const owner = driver ? session?.user.id : undefined
  const [panel, setPanel] = useState<{ panelName: string; expiresAt: string } | null>(null)
  const [error, setError] = useState('')
  const [receipt, setReceipt] = useState('')
  const [done, setDone] = useState(false)
  const [sending, setSending] = useState(false)
  const controller = useRef<AbortController | null>(null)
  const run = useCallback(
    async (approve: boolean) => {
      if (!api || (driver && (!owner || !client)) || controller.current) return
      const next = new AbortController()
      controller.current = next
      const timeout = setTimeout(() => next.abort(), 12000)
      setError('')
      setSending(true)
      try {
        const token = owner && client ? await currentToken(client, owner) : undefined
        if (next.signal.aborted) throw new Error('Request timed out. Check the panel before retrying.')
        if (driver && !token) throw new Error('Your session changed. Sign in again and rescan the code.')
        const details = await connect(invite, token || undefined, approve, next.signal)
        if (controller.current !== next) return
        if (details && 'panelName' in details) setPanel(details)
        else {
          if (details) setReceipt(details.requestId)
          setDone(true)
          takePending()
        }
      } catch (e) {
        if (controller.current === next)
          setError(
            e instanceof Error && e.constructor === Error
              ? e.message
              : 'Unable to reach the panel service. Check your connection and try a new code.',
          )
      } finally {
        clearTimeout(timeout)
        if (controller.current === next) {
          controller.current = null
          setSending(false)
        }
      }
    },
    [invite, driver, client, owner],
  )
  useEffect(() => {
    setPanel(null)
    if (!done) void run(false)
    return () => {
      controller.current?.abort()
      controller.current = null
    }
  }, [run, done])
  useEffect(() => {
    if (!panel || done || sending) return
    const timer = setTimeout(
      () => setError(expired),
      timerDelay(Date.parse(panel.expiresAt)),
    )
    return () => clearTimeout(timer)
  }, [panel, done, sending])
  return (
    <div className="review" aria-live="polite">
      {done ? (
        <>
          <div className="notice">
            {driver ? <Check /> : <Clock3 />}
            {driver
              ? 'Panel sign-in approved. Return to your parked panel to finish.'
              : 'Join request sent. Waiting for the driver to approve your music session.'}
          </div>
          {receipt && (
            <a className="button full" href={import.meta.env.BASE_URL + 'passenger/#request=' + receipt}>
              Open music session
            </a>
          )}
        </>
      ) : !api ? (
        <div className="notice">
          Code recognized. The pairing service is unavailable. No connection was made.
        </div>
      ) : loading ? (
        <p>Checking session…</p>
      ) : driver && !owner ? (
        <>
          {error && <p role="alert">{error}</p>}
          <p>Log in to check this sign-in request. Only approve a code from your own parked panel.</p>
          <Link
            to="/login"
            className="button full"
            state={{ scan: true }}
            onClick={(event) => {
              try {
                sessionStorage.setItem(
                  'velox.scan',
                  JSON.stringify({ invite, until: Date.now() + 120000 }),
                )
              } catch {
                event.preventDefault()
                setError('Browser storage unavailable. Sign in first, then scan again.')
              }
            }}
          >
            Log in to review
          </Link>
        </>
      ) : error ? (
        <p role="alert">{error}</p>
      ) : !panel ? (
        <p>Checking invitation…</p>
      ) : (
        <>
          <h2>{panel.panelName}</h2>
          <p>
            {driver
              ? 'Allow this panel to sign in to your VELOX account? Approve only if you recognize the panel.'
              : 'Ask the driver to let you request songs from their shared list. This does not sign you into the panel.'}
          </p>
          <button
            className="button full"
            disabled={sending}
            onClick={() => (Date.parse(panel.expiresAt) > Date.now() ? run(true) : setError(expired))}
          >
            {sending ? 'Sending…' : driver ? 'Approve sign-in' : 'Request to join'}
          </button>
        </>
      )}
      <button className="button glass full" disabled={sending && !!panel} onClick={reset}>
        {done || error ? 'Scan another code' : 'Cancel'}
      </button>
    </div>
  )
}

export default function Scan() {
  const { session } = useSession()
  const [invite, setInvite] = useState<Invitation | null>(null)
  const [paste, setPaste] = useState('')
  const [active, setActive] = useState(false)
  const [pasteMode, setPasteMode] = useState(false)
  const [error, setError] = useState('')
  const video = useRef<HTMLVideoElement>(null)
  const file = useRef<HTMLInputElement>(null)
  const stream = useRef<MediaStream | null>(null)
  const timer = useRef<number | undefined>(undefined)
  const generation = useRef(0)
  const stop = useCallback(() => {
    generation.current++
    clearTimeout(timer.current)
    stream.current?.getTracks().forEach((t) => t.stop())
    stream.current = null
    if (video.current) video.current.srcObject = null
    setActive(false)
  }, [])
  const read = useCallback(
    (value: string) => {
      stop()
      const result = parseInvite(value.trim(), location.origin)
      setPaste('')
      setError(
        result
          ? ''
          : 'This isn’t a valid VELOX code. Use a panel sign-in or passenger invitation from this site.',
      )
      setInvite(result)
    },
    [stop],
  )
  useEffect(() => {
    const pending = takePending()
    if (location.hash) {
      const url = location.href
      history.replaceState(history.state, '', location.pathname)
      read(url)
    } else if (pending) {
      try {
        const { invite: saved, until } = JSON.parse(pending)
        if (until > Date.now()) read(location.origin + import.meta.env.BASE_URL + 'scan#' + saved.purpose + '=' + saved.token)
        else setError(expired)
      } catch {
        setError(expired)
      }
    }
    const onHide = () => {
      if (document.hidden) stop()
    }
    document.addEventListener('visibilitychange', onHide)
    window.addEventListener('pagehide', stop)
    return () => {
      stop()
      document.removeEventListener('visibilitychange', onHide)
      window.removeEventListener('pagehide', stop)
    }
  }, [read, stop])

  async function start() {
    stop()
    setError('')
    setActive(true)
    setPasteMode(false)
    const id = generation.current
    try {
      const media = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: 'environment' } },
        audio: false,
      })
      if (id !== generation.current || !video.current) {
        media.getTracks().forEach((t) => t.stop())
        return
      }
      stream.current = media
      const el = video.current
      el.srcObject = media
      await el.play()
      const frame = () => {
        if (id !== generation.current) return
        try {
          if (el.readyState >= 2) {
            const value = decode(el, el.videoWidth, el.videoHeight)
            if (value) return read(value)
          }
          timer.current = window.setTimeout(frame, 180)
        } catch {
          stop()
          setError('Camera could not read the image. Upload a QR image or paste the link.')
        }
      }
      frame()
    } catch {
      if (id !== generation.current) return
      stop()
      setError('Camera unavailable. Allow camera access on HTTPS, upload a QR image or paste the link.')
    }
  }
  async function upload(e: ChangeEvent<HTMLInputElement>) {
    const selected = e.target.files?.[0]
    e.target.value = ''
    if (!selected) return
    stop()
    setError('')
    const id = generation.current
    const url = URL.createObjectURL(selected)
    try {
      if (
        selected.size > 12 * 1024 * 1024 ||
        !['image/jpeg', 'image/png', 'image/webp'].includes(selected.type)
      )
        throw new Error()
      const img = new Image()
      img.src = url
      await img.decode()
      if (id !== generation.current) return
      const value = decode(img, img.naturalWidth, img.naturalHeight)
      if (!value) throw new Error()
      read(value)
    } catch {
      if (id === generation.current)
        setError('No readable QR code. Choose a clear PNG, JPG or WebP under 12 MB.')
    } finally {
      URL.revokeObjectURL(url)
    }
  }
  return (
    <Panel>
      <ScanLine className="emblem" />
      <h1>
        {invite ? (invite.purpose === 'pair' ? 'Panel sign-in' : 'Passenger invite') : 'Scan QR code'}
      </h1>
      {invite ? (
        <Review
          key={invite.purpose === 'pair' ? session?.user.id : 'passenger'}
          invite={invite}
          reset={() => {
            setInvite(null)
            setPasteMode(false)
            takePending()
          }}
        />
      ) : (
        <>
          <p>Use your parked panel’s sign-in code or a passenger music invitation.</p>
          <div className={'finder ' + (active ? 'active' : '')}>
            <video muted playsInline ref={video} aria-label="Camera preview" />
            {!active && <ScanLine size={57} strokeWidth={1.2} />}
            <span />
          </div>
          <div role="alert">{error}</div>
          <button className="button full" onClick={active ? stop : start}>
            {active ? (
              <>
                <Square />
                Stop camera
              </>
            ) : (
              <>
                <Camera />
                Start camera
              </>
            )}
          </button>
          <input
            hidden
            type="file"
            aria-label="QR image"
            accept="image/png,image/jpeg,image/webp"
            ref={file}
            onChange={upload}
          />
          <div className="alternatives">
            <button
              onClick={() => {
                stop()
                file.current?.click()
              }}
            >
              <ImagePlus />
              Upload image
            </button>
            <button
              onClick={() => {
                stop()
                setPasteMode(!pasteMode)
              }}
            >
              {pasteMode ? (
                <>
                  <X />
                  Close
                </>
              ) : (
                <>
                  <Link2 />
                  Paste link
                </>
              )}
            </button>
          </div>
          {pasteMode && (
            <form
              onSubmit={(e) => {
                e.preventDefault()
                read(paste)
              }}
            >
              <label htmlFor="invitation">VELOX invitation link</label>
              <input
                id="invitation"
                autoFocus
                autoComplete="off"
                spellCheck={false}
                value={paste}
                onChange={(e) => setPaste(e.target.value)}
              />
              <button type="submit" className="button full" disabled={!paste.trim()}>
                Review code
              </button>
            </form>
          )}
          <small className="sub">Images are processed on this device.</small>
        </>
      )}
    </Panel>
  )
}
