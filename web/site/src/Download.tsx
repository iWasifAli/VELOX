import { useState } from 'react'
import { Download as Arrow, Copy, Check, Clock3, Cpu, MemoryStick, Smartphone } from 'lucide-react'
import { Panel } from './main'
import { useRelease, type Offer } from './useRelease'
import { parkedPreview, previewPackage } from './parkedPreview'
import metadata from './parked-preview.json'

const preview = parkedPreview(metadata)

export default function Download() {
  const { state, retry } = useRelease()
  if (state === 'pending' && preview) return <ParkedOffer offer={preview} />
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
      {(!preview || typeof state === 'object') && <>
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
            By default, VELOX checks for updates and downloads eligible releases.
            Open Settings → App updates to check manually or change download preferences. Once the
            update is ready, approve the restart, tap “Install verified update” and approve any
            Android prompts.
          </p>
        </details>
      </>}
    </Panel>
  )
}

function ParkedOffer({ offer }: { offer: Offer }) {
  return (
    <Panel>
      <div className="eyebrow"><span />PRE-RELEASE</div>
      <h1>Download VELOX</h1>
      <p>Signed evaluation APK · v{offer.name}<br />No account required.</p>
      <ul className="reqs">
        <li><Smartphone aria-hidden="true" />Android 10+</li>
        <li><Cpu aria-hidden="true" />ARM64</li>
        <li><MemoryStick aria-hidden="true" />2 GB+ RAM</li>
      </ul>
      <div className="notice">
        <Clock3 aria-hidden="true" />
        <div>
          <b>Parked use only</b>
          <br />
          Keep the vehicle stationary during installation and use. This separate app cannot be
          your Home launcher and does not receive stable updates.
        </div>
      </div>
      <PackageOffer offer={offer} label="Download preview APK" />
      <p>{offer.name === '0.1.0-alpha.1'
        ? 'This older build waits for a stationary GPS fix before opening Settings.'
        : 'Apps, Settings and the garage open without GPS or a parking prompt. Android restrictions still apply.'}</p>
      {offer.name !== '0.1.0-alpha.1' && <p>
        New signing certificate from alpha.2. If you have alpha.1 or a build signed with the old key,
        save any data you need before uninstalling it. Uninstalling erases local profiles and settings.
        Later previews download automatically by default. Approve the restart in Settings → App updates
        and follow any Android prompts.
      </p>}
      <h2>Install the preview</h2>
      <ol className="guide">
        <li>Compare the file checksum and signing certificate with the values above.</li>
        <li>Open the APK on your parked panel and follow the Android installation prompts.</li>
        <li>Launch the preview from your apps list. Remove it in Android Settings after testing.</li>
      </ol>
      <p>Preview package · <code>{previewPackage}</code></p>
    </Panel>
  )
}

function PackageOffer({ offer, label }: { offer: Offer, label?: string }) {
  const [copy, setCopy] = useState('')
  return (
    <>
      <a className="button full" href={offer.url} download rel="noreferrer">
        <Arrow aria-hidden="true" />
        {label ?? 'Download APK · v' + offer.name}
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
