import { Component, lazy, Suspense, useEffect, useState, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, Routes, Route, useLocation } from 'react-router-dom'
import { ArrowUpRight, UserRound, ScanLine, Menu, X, ChevronLeft } from 'lucide-react'
import { MotionConfig, motion } from 'motion/react'
import * as Dialog from '@radix-ui/react-dialog'
import '@fontsource-variable/manrope'
import '@fontsource-variable/space-grotesk'
import '@fontsource/syncopate/latin-700.css'
import './styles.css'
import Home from './Home'
import { SessionProvider, useSession } from './session'
import { pages, routePath } from './routes'

const Garage = lazy(() => import('./Garage'))
const Account = lazy(() => import('./Account'))
const Scan = lazy(() => import('./Scan'))
const Download = lazy(() => import('./Download'))
const sections = ['Overview', 'Features', 'Garage', 'Themes', 'FAQ']

function Logo() {
  return (
    <Link to="/" className="brand" aria-label="VELOX home">
      <img alt="" src={import.meta.env.BASE_URL + 'mark.svg'} />
      VELOX
    </Link>
  )
}
function Header() {
  const { pathname: path, hash } = useLocation()
  const pathname = routePath(path)
  const { session } = useSession()
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState('overview')
  useEffect(() => {
    setOpen(false)
    if (pathname !== '/') return
    function highlight() {
      const current = sections.filter((name) => {
        const top = document.getElementById(name.toLowerCase())?.getBoundingClientRect().top
        return top !== undefined && top <= window.innerHeight * 0.4
      })
      setActive((current[current.length - 1] || 'Overview').toLowerCase())
    }
    highlight()
    window.addEventListener('scroll', highlight, { passive: true })
    return () => window.removeEventListener('scroll', highlight)
  }, [pathname, hash])
  const nav = sections.map((label, i) => (
    <Link
      key={label}
      to={label === 'Garage' ? '/garage' : i ? '/#' + label.toLowerCase() : '/'}
      aria-current={
        pathname === '/garage' && label === 'Garage'
          ? 'page'
          : pathname === '/' && active === label.toLowerCase()
            ? 'location'
            : undefined
      }
    >
      {label}
    </Link>
  ))
  const user = session ? (
    <Link className="button small" to="/account">
      <UserRound size={17} />
      Account
    </Link>
  ) : (
    <>
      <Link to="/login" className="login">
        Log in
      </Link>
      <Link className="button small" to="/signup">
        Sign up <ArrowUpRight size={17} />
      </Link>
    </>
  )
  return (
    <header>
      <div className="wrap header-inner">
        <Logo />
        <nav className="desktop-nav" aria-label="Main">
          {nav}
        </nav>
        <div className="header-actions">
          <Link to="/scan" className="scan-link">
            <ScanLine size={19} /> Scan QR
          </Link>
          <div className="wide-user">{user}</div>
          <Dialog.Root open={open} onOpenChange={setOpen}>
            <Dialog.Trigger className="menu-trigger icon" aria-label="Open menu">
              <Menu />
            </Dialog.Trigger>
            <Dialog.Portal>
              <Dialog.Overlay className="overlay" />
              <Dialog.Content className="sheet">
                <Dialog.Title>Menu</Dialog.Title>
                <Dialog.Description className="sr-only">
                  Explore VELOX and your account
                </Dialog.Description>
                <Dialog.Close className="close icon" aria-label="Close">
                  <X />
                </Dialog.Close>
                <nav aria-label="Mobile" onClick={() => setOpen(false)}>
                  {nav}
                  <Link to="/download">Download</Link>
                  {user}
                </nav>
              </Dialog.Content>
            </Dialog.Portal>
          </Dialog.Root>
        </div>
      </div>
    </header>
  )
}

class Boundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() {
    return { failed: true }
  }
  render() {
    return this.state.failed ? (
      <section className="wrap fallback">
        <h1>Page unavailable</h1>
        <p>Check your connection and try again.</p>
        <a href={import.meta.env.BASE_URL} className="button">
          Back to VELOX
        </a>
      </section>
    ) : (
      this.props.children
    )
  }
}

// A client-side route change cannot grant or revoke the document's camera policy.
const cameraPage = routePath(location.pathname) === '/scan'

function Site() {
  const { pathname: path, hash, key } = useLocation()
  const pathname = routePath(path)
  const reload = import.meta.env.PROD && import.meta.env.MODE !== 'pages' &&
    cameraPage !== (pathname === '/scan')
  useEffect(() => {
    if (reload) window.location.reload()
  }, [reload])
  useEffect(() => {
    document.title = 'VELOX — ' + (pages[pathname] || 'Page not found')
    const target = pathname === '/' && hash ? document.getElementById(hash.slice(1)) : null
    if (target)
      target.scrollIntoView({
        behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth',
      })
    else {
      window.scrollTo(0, 0)
      document.getElementById('main')?.focus({ preventScroll: true })
    }
  }, [key, hash, pathname])
  if (reload) return null
  return (
    <>
      <a className="skip" href="#main">
        Skip to content
      </a>
      <Header />
      <main id="main" tabIndex={-1}>
        <Boundary key={pathname}>
          <Suspense
            fallback={
              <div className="wrap fallback" role="status">
                Loading…
              </div>
            }
          >
            <Routes>
              <Route path="/" element={<Home />} />
              <Route path="/garage" element={<Garage />} />
              <Route path="/download" element={<Download />} />
              {['/account', '/login', '/signup'].map((path) => (
                <Route key={path} path={path} element={<Account key={path} />} />
              ))}
              <Route path="/scan" element={<Scan key={key + hash} />} />
              <Route
                path="*"
                element={
                  <section className="wrap fallback">
                    <h1>Page not found</h1>
                    <Link to="/" className="button">
                      Back to VELOX
                    </Link>
                  </section>
                }
              />
            </Routes>
          </Suspense>
        </Boundary>
      </main>
      <footer>
        <div className="wrap">
          <Logo />
          <p>Android car launcher</p>
          <Link to="/download">Download</Link>
          <Link to="/scan">Scan QR</Link>
          <Link to="/#faq">FAQ</Link>
        </div>
      </footer>
    </>
  )
}

export function Panel({ children }: { children: ReactNode }) {
  return (
    <div className="secondary">
      <div className="wrap">
        <Link className="back" to="/">
          <ChevronLeft size={17} /> Back to overview
        </Link>
        <motion.section
          className="panel"
          initial={{ opacity: 0, y: 14 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.28 }}
        >
          {children}
        </motion.section>
        <p className="safety">On a car panel, use this page only while parked.</p>
      </div>
    </div>
  )
}

createRoot(document.getElementById('root')!).render(
  <BrowserRouter basename={import.meta.env.BASE_URL}>
    <MotionConfig reducedMotion="user">
      <SessionProvider>
        <Site />
      </SessionProvider>
    </MotionConfig>
  </BrowserRouter>,
)
