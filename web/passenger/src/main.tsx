import { createRoot } from 'react-dom/client'
import { useEffect, useState, type ReactNode } from 'react'
import {
  ArrowRight,
  AudioLines,
  Check,
  CircleSlash,
  Clock3,
  Music2,
  Plus,
  RefreshCw,
  ScanLine,
  Search,
  Signal,
  WifiOff,
  X,
} from 'lucide-react'
import '@fontsource-variable/manrope'
import '@fontsource-variable/space-grotesk'
import '@fontsource/syncopate/latin-700.css'
import './style.css'
import { readReceipt, secureOrigin, type End, type Entry } from './api'
import { useRoom } from './useRoom'

const api = secureOrigin(import.meta.env.VITE_API_ORIGIN)
const issueText = {
  invalid: [
    'Scan a music invitation',
    'Use the QR code on the parked panel to ask the driver for access.',
  ],
  blocked: [
    'Access declined',
    'This browser does not have access to the shared music. Ask the driver for a new invitation.',
  ],
  expired: ['Session expired', 'Ask the driver for a new music invitation when parked.'],
  ended: [
    'Session closed',
    'The invitation was declined, expired or ended by the driver. Ask for a new code when parked.',
  ],
  missing: [
    'Music service unavailable',
    'The passenger service is not connected. Try again later.',
  ],
}

function Disc() {
  return (
    <div aria-hidden="true" className="art">
      <div className="record">
        <div className="label">
          <i />
        </div>
      </div>
      <div className="wave">
        {Array.from({ length: 73 }, (_, i) => (
          <i
            key={i}
            style={{ height: 8 + 62 * Math.abs(Math.sin(i * 1.76) * Math.cos(i * 0.17)) + '%' }}
          />
        ))}
      </div>
    </div>
  )
}

function Notice({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <section className="notice" role="status">
      <Disc />
      <h1>{title}</h1>
      {children}
    </section>
  )
}

function Issue({ reason }: { reason: End }) {
  const [title, body] = issueText[reason]
  return (
    <Notice title={title}>
      <p>{body}</p>
      {reason !== 'missing' && (
        <a className="action" href="/scan">
          <ScanLine /> Open scanner <ArrowRight />
        </a>
      )}
    </Notice>
  )
}

const labels = {
  sending: ['Sending', Clock3],
  retry: ['Retry', RefreshCw],
  pending: ['Pending', Clock3],
  unavailable: ['Unavailable', CircleSlash],
  queued: ['Queued', Check],
  ready: ['Request', Plus],
} as const

function TrackButton({
  entry,
  title,
  request,
}: {
  entry?: Entry
  title: string
  request: () => void
}) {
  const status = entry?.status ?? 'ready'
  const [label, Icon] = labels[status]
  return (
    <button
      type="button"
      className={'request ' + status}
      aria-label={label + ' ' + title}
      disabled={!!entry && status !== 'retry'}
      onClick={request}
    >
      <Icon aria-hidden="true" /> <span>{label}</span>
    </button>
  )
}

function Catalog({ url }: { url: string }) {
  const { connection, room, requests, end, request, reconnect } = useRoom(url)
  const [query, setQuery] = useState('')
  const [mine, setMine] = useState(false)

  if (end) return <Issue reason={end} />
  if (connection === 'offline')
    return (
      <Notice title="Connection interrupted">
        <p>
          Reconnect to check access and confirm your requests. This page will retry automatically.
        </p>
        <button className="action" onClick={reconnect}>
          <WifiOff /> Check again
        </button>
      </Notice>
    )
  if (connection === 'limited')
    return (
      <Notice title="Taking a short break">
        <p>
          The music service has received too many requests. This page will reconnect automatically.
        </p>
      </Notice>
    )
  if (!room || connection !== 'live') return <Notice title="Checking access…" />
  if (room.status === 'pending')
    return (
      <Notice title="Waiting for the driver">
        <p>Match this label with the parked panel. Shared songs will appear here after approval.</p>
        <div className="admission">
          <Clock3 size={19} /> {room.label}
        </div>
      </Notice>
    )

  const byTrack = new Map(requests.map((item) => [item.trackId, item]))
  const needle = query.trim().toLowerCase()
  const tracks = room.tracks.filter(
    (track) =>
      (!mine || byTrack.has(track.id)) &&
      [track.title, track.artist].some((s) => s.toLowerCase().includes(needle)),
  )
  return (
    <div className="catalog">
      <section className="intro">
        <Disc />
        <div>
          <div className="live">
            <Signal size={15} /> {room.label}
          </div>
          <h1>Pick a song</h1>
          <p>Request a track from the shared list. The driver controls playback.</p>
        </div>
      </section>
      <section className="library" aria-label="Shared music">
        <div className="tabs">
          <button aria-pressed={!mine} onClick={() => setMine(false)}>
            All songs <span>{room.tracks.length}</span>
          </button>
          <button aria-pressed={mine} onClick={() => setMine(true)}>
            My requests <span>{byTrack.size}</span>
          </button>
        </div>
        <div className="search">
          <Search size={19} />
          <input
            type="search"
            aria-label="Search songs or artists"
            placeholder="Search songs or artists"
            autoComplete="off"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
          />
          {query && (
            <button aria-label="Clear search" onClick={() => setQuery('')}>
              <X size={18} />
            </button>
          )}
        </div>
        {requests.some((item) => item.status === 'retry') && (
          <p className="warning" role="status">
            A request could not be confirmed. Retry sends the same request, so the song is added
            only once.
          </p>
        )}
        <ul>
          {tracks.map((track) => {
            const entry = byTrack.get(track.id)
            const theme = Array.from(track.id).reduce((a, c) => (a * 31 + c.charCodeAt(0)) % 7, 0)
            return (
              <li key={track.id}>
                <div className={'cover theme' + theme} aria-hidden="true" />
                <div className="meta">
                  <strong dir="auto">{track.title}</strong>
                  <span dir="auto">{track.artist}</span>
                </div>
                <div aria-live="polite" aria-atomic="true">
                  <TrackButton
                    entry={entry}
                    title={track.title}
                    request={() => void request(track.id)}
                  />
                </div>
              </li>
            )
          })}
        </ul>
        {!tracks.length && (
          <div className="empty" role="status">
            <Music2 />
            {needle
              ? 'No matches. Try another title or artist.'
              : mine
                ? 'You haven’t requested any songs yet.'
                : 'No songs are available right now.'}
          </div>
        )}
      </section>
    </div>
  )
}

function Handoff() {
  const [id, setId] = useState(readReceipt)
  useEffect(() => {
    const replace = () => setId(readReceipt())
    window.addEventListener('hashchange', replace)
    return () => window.removeEventListener('hashchange', replace)
  }, [])
  if (!id) return <Issue reason="invalid" />
  if (!api) return <Issue reason="missing" />
  return <Catalog key={id} url={api + '/v1/passenger/requests/' + id} />
}

createRoot(document.getElementById('root')!).render(
  <>
    <header>
      <div className="wordmark" aria-label="VELOX">
        <svg aria-hidden="true" viewBox="0 0 54 40">
          <defs>
            <linearGradient id="b" x1="0" x2="1" y1="0" y2=".5">
              <stop stopColor="#73caff" />
              <stop offset="1" stopColor="#3264ff" />
            </linearGradient>
          </defs>
          <path fill="url(#b)" d="M0 4h12L22 23 40 4h14L23 37h-6z" />
          <path fill="#add9ff" d="M18 4h15l-10 11z" />
        </svg>
        VELOX
      </div>
      <div className="product">
        <AudioLines size={18} /> Passenger music
      </div>
    </header>
    <main>
      <Handoff />
    </main>
  </>,
)
