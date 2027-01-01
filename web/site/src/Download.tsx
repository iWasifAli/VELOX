import { useState, type ReactNode } from 'react'
import { Download as Arrow, Copy, Check, ChevronDown, Clock3, Cpu, MemoryStick, Smartphone } from 'lucide-react'
import { Panel } from './main'
import { useRelease, type Offer } from './useRelease'
import { useApkCheck } from './useApkCheck'
import { parkedPreview, previewCompatibility, previewPackage, type Preview } from './parkedPreview'
import metadata from './parked-preview.json'

const preview = parkedPreview(metadata)
type PanelInfo = { api: string, abis: string }

export default function Download() {
  const { state, retry } = useRelease()
  // Keep the check through release revalidation, including when returning from Settings.
  const [panel, setPanel] = useState<PanelInfo>({ api: '', abis: '' })
  const { picker, control } = useApkCheck(typeof state === 'object' ? state :
    state === 'checking' ? undefined : state === 'pending' ? preview : null)
  if (state === 'pending' && preview) return <>
    {picker}
    <ParkedOffer offer={preview} panel={panel} onChange={setPanel} fileCheck={control} />
  </>
  return (
    <>
    {picker}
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
          ARM or x86
        </li>
        <li>
          <MemoryStick />2 GB+ RAM
        </li>
      </ul>
      {typeof state === 'object' ? (
        <PackageOffer key={state.sha} offer={state} fileCheck={control} />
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
    </>
  )
}

function ParkedOffer({ offer, panel, onChange, fileCheck }: {
  offer: Preview, panel: PanelInfo, onChange: (panel: PanelInfo) => void, fileCheck: ReactNode
}) {
  const result = previewCompatibility(offer, panel.api, panel.abis)
  const blocked = result === 'unsupported-api' || result === 'unsupported-abi'
  const requirements = offer.universal
    ? 'Requires API 29+ and one of arm64-v8a, armeabi-v7a (requires NEON), x86 or x86_64.'
    : 'Requires API 29+ and arm64-v8a. A 32-bit Android system (ARMv7 only) can’t install this APK, even on a 64-bit processor.'
  return (
    <Panel>
      <div className="eyebrow"><span />PRE-RELEASE</div>
      <h1>Download VELOX</h1>
      <p>Signed evaluation APK · v{offer.name}<br />No account required.</p>
      <ul className="reqs">
        <li><Smartphone aria-hidden="true" />Android 10+</li>
        <li><Cpu aria-hidden="true" />{offer.universal ? 'ARM or x86' : 'ARM64'}</li>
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
      <details>
        <summary>Check panel compatibility (optional)<ChevronDown aria-hidden="true" /></summary>
        <p>Use the target panel’s Android values. They stay on this page.
          With authorized ADB access, run these commands on your computer.</p>
        <label htmlFor="api">Android API level</label>
        <input id="api" inputMode="numeric" autoComplete="off" placeholder="29 for Android 10"
          aria-describedby="api-command" value={panel.api} onChange={e => onChange({ ...panel, api: e.target.value })} />
        <code id="api-command">adb shell getprop ro.build.version.sdk</code>
        <label htmlFor="abis">Supported ABIs (comma-separated)</label>
        <input id="abis" autoComplete="off" autoCapitalize="none" spellCheck={false}
          aria-describedby="abi-command" placeholder="arm64-v8a,armeabi-v7a" value={panel.abis}
          onChange={e => onChange({ ...panel, abis: e.target.value })} />
        <code id="abi-command">adb shell getprop ro.product.cpu.abilist</code>
      </details>
      <p role="status" aria-label="Panel compatibility">
        {result === 'unknown' && <><b>Compatibility unknown.</b> {requirements}</>}
        {result === 'match' && <>
          <b>API and ABI match this APK.</b> Installation and panel hardware remain unverified.
        </>}
        {result === 'check-neon' && <>
          <b>Check NEON support before installing.</b> The API and ARMv7 ABI match, but the ABI
          list can’t confirm NEON. Ask your panel maker if you’re unsure.
        </>}
        {blocked && <>
          <b>Incompatible with this APK.</b>{' '}
          {result === 'unsupported-api' ? 'It requires Android 10 (API 29) or newer.' : requirements}{' '}
          Keep any installed version and check for a preview that supports your panel.
        </>}
      </p>
      <PackageOffer offer={offer} label="Download preview APK" blocked={blocked} fileCheck={fileCheck} />
      <p>{offer.name === '0.1.0-alpha.1'
        ? 'This older build waits for a stationary GPS fix before opening Settings. It cannot update itself.'
        : 'Apps, Settings and the garage open without GPS or a parking prompt. Android restrictions still apply.'}</p>
      {!blocked && offer.name !== '0.1.0-alpha.1' && <p>
        New signing certificate from alpha.2. If you have alpha.1 or a build signed with the old key,
        save any data you need before uninstalling it. Uninstalling erases local profiles and settings.
        Later previews download automatically by default. Approve the restart in Settings → App updates
        and follow any Android prompts.
      </p>}
      {!blocked && <>
        <h2>Install the preview</h2>
        <ol className="guide">
          <li>Compare the file checksum and signing certificate with the values above.</li>
          <li>Open the APK on your parked panel and follow the Android installation prompts.</li>
          <li>Launch the preview from your apps list. Remove it in Android Settings after testing.</li>
        </ol>
      </>}
      <p>Preview package · <code>{previewPackage}</code></p>
    </Panel>
  )
}

function PackageOffer({ offer, label, blocked, fileCheck }: {
  offer: Offer, label?: string, blocked?: boolean, fileCheck: ReactNode
}) {
  const [copy, setCopy] = useState('')
  return (
    <>
      {!blocked && <a className="button full" href={offer.url} download rel="noreferrer">
        <Arrow aria-hidden="true" />
        {label ?? 'Download APK · v' + offer.name}
      </a>}
      <p>
        {(offer.size / 1_048_576).toFixed(1)} MiB ·{' '}
        <a className="text-link" href={offer.notes} rel="noreferrer">Release notes</a>
      </p>
      {fileCheck}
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
