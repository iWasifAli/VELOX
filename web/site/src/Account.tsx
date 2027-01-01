import { useState, useEffect, type FormEvent } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { ArrowRight, UserRound, Mail, Info, ScanLine, LogOut } from 'lucide-react'
import { z } from 'zod'
import { Panel } from './main'
import { AccountPrivacy } from './AccountPrivacy'
import { AccountSettings } from './AccountSettings'
import { AccountUsage } from './AccountUsage'
import { LinkedPanels } from './LinkedPanels'
import { routePath } from './routes'
import { endSession, useSession } from './session'

function notice(key: string) {
  try { return sessionStorage.getItem(key) === '1' } catch { return false }
}

export default function Account() {
  const { pathname: path, state } = useLocation()
  const pathname = routePath(path)
  const signup = pathname === '/signup'
  const { session, client, loading } = useSession()
  const [email, setEmail] = useState('')
  const [code, setCode] = useState('')
  const [sent, setSent] = useState(false)
  const [wait, setWait] = useState(0)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [closed] = useState(() => notice('velox.closed') || location.hash === '#closed-warning')
  const [warning] = useState(() => notice('velox.signout-warning') ||
    ['#signout-warning', '#closed-warning'].includes(location.hash))
  const [limited, setLimited] = useState(false)
  const blocked = wait > 0 && (limited || !sent)
  useEffect(() => {
    if (!closed && !warning) return
    try {
      sessionStorage.removeItem('velox.closed')
      sessionStorage.removeItem('velox.signout-warning')
    } catch { /* Storage unavailable. */ }
  }, [closed, warning])
  const next = state?.scan ? '/scan' : '/account'
  useEffect(() => {
    if (wait <= 0) return
    const id = setTimeout(() => setWait((v) => v - 1), 1000)
    return () => clearTimeout(id)
  }, [wait])
  if (loading)
    return (
      <Panel>
        <p role="status">Checking session…</p>
      </Panel>
    )
  if (session && pathname !== '/account') return <Navigate to={next} replace />
  // Hide private controls while the bounded sign-out request settles.
  if (busy && pathname === '/account') return <Panel><p role="status">Signing out…</p></Panel>
  if (!session && pathname === '/account') {
    return <Navigate to="/login" replace />
  }
  if (session) {
    return (
      <Panel>
        <UserRound className="emblem" />
        <h1>Your account</h1>
        <p>
          Signed in as <b>{session.user.email}</b>
        </p>
        <p>
          Scan the code on your panel to review a sign-in request. Sign out when you leave a
          shared device.
        </p>
        <Link className="button full" to="/scan">
          <ScanLine />
          Scan QR code
        </Link>
        <button
          className="button glass full"
          onClick={async () => {
            setBusy(true)
            if (client) await endSession(client)
          }}
        >
          <LogOut />
          Sign out
        </button>
        {client && <AccountSettings client={client} session={session} />}
        {client && <AccountUsage client={client} session={session} />}
        {client && <AccountPrivacy client={client} session={session} />}
        {client && <LinkedPanels client={client} session={session} />}
      </Panel>
    )
  }

  async function request(verify: boolean) {
    if (!client || busy || blocked) return
    setError('')
    if (!z.email().safeParse(email.trim()).success) {
      setError('Enter a valid email address.')
      return
    }
    if (verify && !/^\d{6,10}$/.test(code.trim())) {
      setError('Enter the numeric code from your email.')
      return
    }
    setBusy(true)
    try {
      const { error: failure } = verify
        ? await client.auth.verifyOtp({ type: 'email', email: email.trim(), token: code.trim() })
        : await client.auth.signInWithOtp({ email: email.trim(), options: { shouldCreateUser: signup } })
      if (failure) {
        if (failure.status === 429) {
          setLimited(true)
          setWait(60)
          setError('Too many attempts. Wait a minute before trying again.')
        } else
          setError(
            verify
              ? 'The code was rejected or has expired. Check it or request a new one.'
              : 'Unable to request a code. Check the address and try again, or use the other account option.',
          )
      } else if (!verify) {
        // Only the authenticated session redirects to the account or pending scan.
        setLimited(false)
        setSent(true)
        setCode('')
        setWait(60)
      }
    } catch {
      setError('Connection lost. Check your network and try again.')
    } finally {
      setBusy(false)
    }
  }
  function submit(e: FormEvent) {
    e.preventDefault()
    void request(sent)
  }
  return (
    <Panel>
      {sent ? <Mail className="emblem" /> : <UserRound className="emblem" />}
      <h1>{sent ? 'Check your email' : signup ? 'Create an account' : 'Log in to VELOX'}</h1>
      <p>
        {sent ? (
          <>
            Enter the verification code sent to <b>{email}</b>.
          </>
        ) : signup ? (
          'Save your cockpit preferences and link your Android panel.'
        ) : (
          'Use a one-time email code to access your driver account.'
        )}
      </p>
      {closed && !sent && (
        <div className="notice" role="status">
          Deletion requested. Panel access has ended. Remove offline copies on each panel separately.
        </div>
      )}
      {warning && (
        <div className="notice" role="alert">
          Sign-out could not be confirmed. On a shared device, clear this site’s data and close the browser.
        </div>
      )}
      {!client && (
        <div className="notice" role="status">
          <Info />
          Account access is unavailable on this site right now. You can still explore the cockpit and
          check downloads.
        </div>
      )}
      <form noValidate onSubmit={submit}>
        <label htmlFor="entry">{sent ? 'Verification code' : 'Email address'}</label>
        {sent ? (
          <input
            key="code"
            id="entry"
            inputMode="numeric"
            autoComplete="one-time-code"
            value={code}
            autoFocus
            maxLength={10}
            onChange={(e) => setCode(e.target.value)}
            placeholder="Enter your code"
            aria-describedby="account-error"
          />
        ) : (
          <input
            key="email"
            type="email"
            id="entry"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            autoComplete="email"
            placeholder="you@example.com"
            disabled={!client}
            aria-describedby="account-error"
          />
        )}
        <div role="alert" id="account-error">
          {error}
        </div>
        <button type="submit" disabled={busy || !client || blocked} className="button full">
          {busy
            ? 'Please wait…'
            : sent
              ? 'Verify code'
              : wait
                ? 'Retry in ' + wait + 's'
                : signup
                  ? 'Sign up with email'
                  : 'Send login code'}
          <ArrowRight />
        </button>
      </form>
      {sent ? (
        <div className="alternatives">
          <button
            disabled={busy}
            onClick={() => {
              setSent(false)
              setError('')
              if (!limited) setWait(0)
            }}
          >
            Change email
          </button>
          <button disabled={busy || wait > 0} onClick={() => request(false)}>
            {wait ? 'Resend in ' + wait + 's' : 'Resend code'}
          </button>
        </div>
      ) : (
        <p className="links">
          {signup ? 'Already registered?' : 'New to VELOX?'}{' '}
          <Link state={state} to={signup ? '/login' : '/signup'}>
            {signup ? 'Log in' : 'Sign up'}
          </Link>
        </p>
      )}
    </Panel>
  )
}
