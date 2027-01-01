import { useState, type CSSProperties } from 'react'
import { Link } from 'react-router-dom'
import {
  Box,
  Mic,
  Map,
  Music2,
  Play,
  Download,
  ChevronRight,
  ChevronDown,
  X,
  Bluetooth,
  Wifi,
  Sun,
  Moon,
  House,
  Volume1,
  Volume2,
  VolumeX,
  SkipForward,
  Navigation,
  ArrowUpRight,
  ArrowRight,
  Compass,
  AudioLines,
  ArrowLeftRight,
} from 'lucide-react'
import { AnimatePresence, motion, useReducedMotion } from 'motion/react'
import * as Dialog from '@radix-ui/react-dialog'
import { useRelease } from './useRelease'
import { parkedPreview } from './parkedPreview'
import metadata from './parked-preview.json'

const preview = parkedPreview(metadata)

const paints = [
  ['Velocity Blue', '#397bff', 'none'],
  ['Arctic Silver', '#ced7e0', 'grayscale(1) brightness(1.65)'],
  ['Racing Red', '#ed4049', 'hue-rotate(135deg) saturate(1.45)'],
  ['Solar Gold', '#f2ad50', 'hue-rotate(190deg) brightness(1.3)'],
  ['Glacier Mint', '#43d4c0', 'hue-rotate(-55deg)'],
]
const features = [
  {
    icon: Box,
    title: '3D garage',
    line: 'Make it yours',
    text: 'Choose your car, try a paint color and wheel finish, then drag to see it from every angle.',
    detail:
      'Explore the Civic X, 2007 Cultus and 2011 Corolla XLi facelift studies. Other cars use a labeled body style. Try a regional plate on any car.',
  },
  {
    icon: Map,
    title: 'Offline maps',
    line: 'Coverage pending',
    text: 'No offline regions are approved yet. Choose an installed navigator in Settings → Map app. Tap Maps on the dock to open it.',
    detail:
      'Built-in search and guidance need a verified map download. Live traffic also requires a linked account and an approved regional feed.',
  },
  {
    icon: AudioLines,
    title: 'AI copilot',
    line: 'Control with your voice',
    text: 'On supported panels, tap Voice and say “volume down” or “next track”. Both commands work offline.',
    detail:
      'Test and enable OpenAI, Gemini, Claude, Ollama or a compatible provider for optional AI help. Ask by name and confirm the suggestion on screen.',
  },
  {
    icon: Music2,
    title: 'Smart media',
    line: 'Local and USB music',
    text: 'Play local and USB tracks in VELOX. Select “Use panel player” to send playback controls to Android. Choose Bluetooth audio in Android or the factory app.',
    detail:
      'On a linked panel, invite passengers to request tracks from a selection you share. Approve each guest and keep control of playback.',
  },
]

const themes = [
  ['Modern', 'Satin finishes, cool light and a compact speed arc.', '#76deff', '#005b88', '#070d16', '#ebf2f8'],
  ['Clean', 'Open space with fine lines and a clear digital readout.', '#9ab9ff', '#274a97', '#13161d', '#f4f7fa'],
  ['Futuristic', 'A luminous segmented scale on glass.', '#5ef5dc', '#006154', '#041416', '#e3f5f4'],
  ['Elegant', 'A warm metallic dial with fine analogue markings.', '#ffd39a', '#784620', '#191817', '#f6f1e7'],
  ['Simple', 'High contrast and oversized numbers put clarity first.', '#ffffff', '#000000', '#000000', '#ffffff'],
  ['Sport', 'A bold speed arc with precise timing marks.', '#ff9079', '#a22010', '#100f12', '#f0edec'],
]

const faq = [
  [
    'Which Android panels will VELOX support?',
    (preview ? 'The parked preview requires Android 10+. Check your panel’s supported ABIs on the Download page. ' : '') +
      'The stable release targets Android 9 or newer panels with ARM64, ARMv7 with NEON, x86 or x86_64, at least 2 GB of RAM and compatible graphics. All six themes and 3D are planned for 2 GB devices. Exact compatibility will be listed after hardware testing.',
  ],
  [
    'Is VELOX free?',
    'Yes. VELOX is an open-source project with no ads or subscription. Hosted services have usage limits. If you connect an AI provider, it may charge for its own service.',
  ],
  [
    'Will it work offline?',
    'Home, local music and basic voice commands work offline on supported panels. Until offline regions are approved, use an installed map app. Cloud backup and passenger requests need a connection.',
  ],
  [
    'How will I install updates?',
    (preview ? 'Preview builds from alpha.2 receive preview updates only. The original alpha.1 needs manual replacement. ' : '') +
      'Install the first signed APK while parked. VELOX checks again when you reconnect and downloads eligible updates by default. Approve the restart in Settings → App updates and approve any Android prompts.',
  ],
  [
    'What does the QR scanner do?',
    'Scan a sign-in code shown by your panel, or join a passenger music session with the driver’s approval. A passenger invitation does not sign you into a driver account.',
  ],
]

function Hero({ paint, select }: { paint: number; select: (value: number) => void }) {
  const { state } = useRelease()
  const reduced = useReducedMotion()
  return (
    <section id="overview" className="hero">
      <div className="horizon" aria-hidden="true">
        <img fetchPriority="high" className="landscape" src={import.meta.env.BASE_URL + 'alpine.webp'} alt="" />
        {/* Recolour the body only, leaving the mountains and red taillights unchanged. */}
        <img className="bodywork" src={import.meta.env.BASE_URL + 'alpine.webp'} alt="" style={{ filter: paints[paint][2] }} />
        <img className="tail-light" src={import.meta.env.BASE_URL + 'alpine.webp'} alt="" />
      </div>
      <div className="wrap hero-inner">
        <motion.div
          className="intro"
          initial={reduced ? false : { opacity: 0, y: 18 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.58, ease: 'easeOut' }}
        >
          <div className="eyebrow">
            <span />
            Android car launcher
          </div>
          <h1>
            Your drive.
            <br />
            <em>Reimagined.</em>
          </h1>
          <p>
            A personalized cockpit for your Android head unit, with six themes, a 3D garage and optional
            AI voice controls.
          </p>
          <div className="hero-buttons">
            <Link className="button" to="/download">
              <Download />
              Download APK
            </Link>
            <Link className="button glass" to="/#themes">
              <Play size={18} fill="currentColor" />
              Preview themes
            </Link>
          </div>
          <div className="meta">
            <span>
              {typeof state === 'object' ? 'Version ' + state.name :
                state === 'checking' ? 'Checking release…' :
                state === 'pending' ? (preview ? 'v' + preview.name : 'Pre-release') : 'Release unavailable'}
            </span>
            <i />
            {state === 'pending' && preview ? 'Android 10+' : 'Android 9+'}
            <i />
            {state === 'pending' && preview ? 'Parked only' : 'Free & open source'}
          </div>
        </motion.div>
        <div className="paints" role="group" aria-label="Preview vehicle color">
          <span aria-live="polite">{paints[paint][0]}</span>
          <div>
            {paints.map(([name, color], i) => (
              <button
                aria-label={name}
                aria-pressed={paint === i}
                key={name}
                onClick={() => select(i)}
                title={name}
              >
                <i style={{ background: color }} />
              </button>
            ))}
          </div>
        </div>
      </div>
    </section>
  )
}

function Features() {
  return (
    <section className="wrap strip" id="features" aria-label="Feature previews">
      {features.map(({ icon: Icon, title, line, text, detail }) => (
        <Dialog.Root key={title}>
          <Dialog.Trigger className="feature">
            <div className="feature-icon">
              <Icon size={25} strokeWidth={1.8} />
            </div>
            <span>
              <b>{title}</b>
              <small>{line}</small>
            </span>
            <ChevronRight className="chevron" size={17} />
          </Dialog.Trigger>
          <Dialog.Portal>
            <Dialog.Overlay className="overlay" />
            <Dialog.Content className="sheet feature-sheet">
              <Dialog.Close className="close icon" aria-label="Close">
                <X />
              </Dialog.Close>
              <div className="feature-icon">
                <Icon />
              </div>
              <Dialog.Title>{title}</Dialog.Title>
              <Dialog.Description>{text}</Dialog.Description>
              <p>{detail}</p>
              <Dialog.Close asChild>
                <Link to={title === '3D garage' ? '/garage' : '/download'} className="text-link">
                  {title === '3D garage' ? 'Explore the garage' : 'Check availability'}{' '}
                  <ArrowRight size={16} />
                </Link>
              </Dialog.Close>
            </Dialog.Content>
          </Dialog.Portal>
        </Dialog.Root>
      ))}
    </section>
  )
}

// The static 68 km/h illustration uses the same scale and sweep as the panel.
function Scale({ name }: { name: string }) {
  const ticks = name === 'Futuristic' ? 60 : 40
  const speed = 68
  const arc = 'M20.3 79.7 A42 42 0 1 1 79.7 79.7'
  return (
    <svg className="dial" viewBox="0 0 100 100" aria-hidden="true" fill="none" stroke="currentColor">
      {name === 'Clean' && <>
        <path d="M10 83H90" opacity=".25" strokeWidth=".5" />
        <path d="M10 83H90" className="lit" pathLength="200" strokeDasharray={speed + ' 200'} />
      </>}
      {(name === 'Modern' || name === 'Sport') && (
        <g strokeWidth={name === 'Sport' ? 4.5 : 2.7} strokeLinecap={name === 'Sport' ? 'butt' : 'round'}>
          <path d={arc} opacity=".18" />
          <path d={arc} className="lit" pathLength="200" strokeDasharray={speed + ' 200'} />
        </g>
      )}
      {name === 'Elegant' && <g className="lit">
        <circle cx="50" cy="50" r="42" strokeWidth="1.4" />
        <circle cx="50" cy="50" r="32" strokeWidth=".5" opacity=".6" />
        <path d="M50 9V22" strokeWidth="1.6" transform={`rotate(${-135 + 270 * speed / 200} 50 50)`} />
      </g>}
      {['Futuristic', 'Sport', 'Elegant'].includes(name) && Array.from({ length: ticks + 1 }, (_, index) => {
        const active = name === 'Futuristic' && index / ticks < speed / 200
        return <path key={index} d={index % 5 ? 'M50 11V14' : 'M50 11V17'}
          transform={`rotate(${-135 + 270 * index / ticks} 50 50)`}
          className={active ? 'lit' : ''} opacity={active ? 1 : index % 5 ? 0.22 : 0.58}
          strokeWidth={name === 'Futuristic' ? 1.65 : 0.5} />
      })}
    </svg>
  )
}

function Cockpit({ paint }: { paint: number }) {
  const [index, setIndex] = useState(0)
  const [day, setDay] = useState(false)
  const [right, setRight] = useState(false)
  const [still, setStill] = useState(false)
  const [name, description, nightAccent, dayAccent, nightBase, dayBase] = themes[index]
  const systemReduced = useReducedMotion()
  const reduced = systemReduced || still
  return (
    <section className="wrap themes" id="themes">
      <div className="theme-text">
        <h2>
          Six themes. <br />
          One cockpit.
        </h2>
        <p>Switch the look while keeping familiar controls exactly where you left them.</p>
        <div className="chooser" role="group" aria-label="Cockpit theme">
          {themes.map(([item, , color], i) => (
            <button key={item} onClick={() => setIndex(i)} aria-pressed={index === i}>
              <span style={{ background: color }} />
              {item}
            </button>
          ))}
        </div>
        <label className="motion-toggle">
          <input type="checkbox" checked={!!reduced} disabled={!!systemReduced}
            onChange={(event) => setStill(event.target.checked)} />
          Reduce motion{systemReduced ? ' · System' : ''}
        </label>
      </div>
      <div className="preview">
        <div
          className="display"
          data-theme={name}
          data-day={day}
          data-right={right}
          data-still={reduced}
          style={{ '--tone': day ? dayAccent : nightAccent, '--surface': day ? dayBase : nightBase } as CSSProperties}
        >
          <div className="display-top">
            <span>09:41</span>
            <span>
              <Bluetooth />
              <Wifi />
            </span>
          </div>
          <div className="meter">
            <Scale name={name} key={name} />
            <b>68</b>km/h
          </div>
          <div className="grid-floor" />
          <img
            alt={'Concept cockpit with ' + paints[paint][0] + ' sports car'}
            src={import.meta.env.BASE_URL + 'garage.webp'}
            style={{ filter: paints[paint][2] }}
            loading="lazy"
          />
          <div className="dock" aria-hidden="true">
            <Mic /><House /><Navigation /><Volume1 /><Volume2 /><VolumeX /><Play /><SkipForward />
          </div>
        </div>
        <div className="display-caption">
          <AnimatePresence mode="wait">
            <motion.p
              key={index}
              aria-live="polite"
              initial={reduced ? false : { opacity: 0, y: 4 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0 }}
              transition={{ duration: reduced ? 0 : 0.16 }}
            >
              <b>{name} concept</b> · {description}
            </motion.p>
          </AnimatePresence>
          <button
            className="icon"
            aria-label="Right-hand drive"
            aria-pressed={right}
            title="Right-hand drive"
            onClick={() => setRight((value) => !value)}
          >
            <ArrowLeftRight />
          </button>
          <button
            className="icon"
            aria-label={day ? 'Preview at night' : 'Preview by day'}
            title={day ? 'Preview at night' : 'Preview by day'}
            onClick={() => setDay((v) => !v)}
          >
            {day ? <Moon /> : <Sun />}
          </button>
        </div>
      </div>
    </section>
  )
}

export default function Home() {
  const [paint, select] = useState(0)
  return (
    <>
      <Hero paint={paint} select={select} />
      <Features />
      <Cockpit paint={paint} />
      <section className="wrap faq" id="faq">
        <div>
          <h2>Common questions</h2>
          <Link className="text-link" to="/download">
            Installation guide <ArrowUpRight size={18} />
          </Link>
        </div>
        <div>
          {faq.map(([q, a]) => (
            <details key={q}>
              <summary>
                {q}
                <ChevronDown />
              </summary>
              <p>{a}</p>
            </details>
          ))}
        </div>
      </section>
      <section className="closing wrap">
        <Compass size={34} />
        <div>
          <h2>Ready for your panel?</h2>
          <p>Check the requirements and release status.</p>
        </div>
        <Link to="/download" className="button">
          Get VELOX <ArrowRight />
        </Link>
      </section>
    </>
  )
}
