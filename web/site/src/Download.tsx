import { useState } from 'react'
import { Download as Arrow, Copy, Check, Clock3, Cpu, MemoryStick, Smartphone } from 'lucide-react'
import { Panel } from './main'
import { useRelease, type Offer } from './useRelease'

export default function Download() {
  const { state, retry } = useRelease()
  return (
    <Panel>
      <Arrow className="emblem" />
      <h1>Download VELOX</h1>
      <p>For aftermarket Android car panels. No account required.</p>
      <ul className="reqs">
        <li>
          <Smartphone />
          Android 9+
        </li>
        <li>
          <Cpu />
          ARM64
        </li>
        <li>
          <MemoryStick />2 GB+ RAM
        </li>
      </ul>
      {typeof state === 'object' ? (
        <PackageOffer key={state.sha} offer={state} />
      ) : (
        <div className="notice" role="status">
          <Clock3 aria-hidden="true" />
          <div>
            {state === 'checking' && 'Checking the public release…'}
            {state === 'pending' && <>
              <b>Public release pending</b>
              <br />
              The signed APK isn’t available yet. Check back for the first verified release.
            </>}
            {(state === 'offline' || state === 'unavailable') && <>
              <b>{state === 'offline' ? 'You’re offline' : 'Release could not be verified'}</b>
              <br />
              Check your connection and try again before installing.
              <br />
              <button className="text-link" onClick={retry}>Check again</button>
            </>}
          </div>
        </div>
      )}
      <h2>Installation guide</h2>
      <ol className="guide">
        <li>Open this page on your parked Android panel and download the signed APK once released.</li>
        <li>
          Open the file and follow Android’s installation prompts. Allow this source only if you trust
          it.
        </li>
        <li>Open VELOX and choose it as your Home app if your panel allows it.</li>
      </ol>
      <details>
        <summary>How do updates work?</summary>
        <p>
          By default, VELOX checks for updates and downloads eligible releases. While parked,
          open Settings → App updates to check manually or change download preferences. Once the
          update is ready, confirm you’re parked, tap “Install verified update” and approve any
          Android prompts.
        </p>
      </details>
    </Panel>
  )
}

function PackageOffer({ offer }: { offer: Offer }) {
  const [copy, setCopy] = useState('')
  return (
    <>
      <a className="button full" href={offer.url} download rel="noreferrer">
        <Arrow aria-hidden="true" />
        Download APK · v{offer.name}
      </a>
      <p>
        {(offer.size / 1_048_576).toFixed(1)} MiB ·{' '}
        <a className="text-link" href={offer.notes} rel="noreferrer">Release notes</a>
      </p>
      <div className="checksum">
        <div>
          APK SHA-256
          <button
            aria-label="Copy checksum"
            className="icon"
            onClick={async () => {
              try {
                await navigator.clipboard.writeText(offer.sha)
                setCopy('Copied')
              } catch {
                setCopy('Select the checksum to copy manually.')
              }
            }}
          >
            {copy === 'Copied' ? <Check /> : <Copy />}
          </button>
        </div>
        <code>{offer.sha}</code>
        <span role="status">{copy}</span>
        <div>Signing certificate SHA-256</div>
        <code>{offer.signer}</code>
      </div>
    </>
  )
}
