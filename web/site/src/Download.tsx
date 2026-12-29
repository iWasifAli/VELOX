import { useState } from 'react'
import { Download as Arrow, Copy, Check, Clock3, Cpu, MemoryStick, Smartphone } from 'lucide-react'
import { Panel } from './main'
import { release } from './config'

export default function Download() {
  const [copy, setCopy] = useState('')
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
      {release ? (
        <>
          <a className="button full" href={release.url} download rel="noreferrer">
            <Arrow />
            Download APK · v{release.version}
          </a>
          <div className="checksum">
            <div>
              SHA-256
              <button
                aria-label="Copy checksum"
                className="icon"
                onClick={async () => {
                  try {
                    await navigator.clipboard.writeText(release!.sha)
                    setCopy('Copied')
                  } catch {
                    setCopy('Select the checksum to copy manually.')
                  }
                }}
              >
                {copy === 'Copied' ? <Check /> : <Copy />}
              </button>
            </div>
            <code>{release.sha}</code>
            <span role="status">{copy}</span>
          </div>
        </>
      ) : (
        <div className="notice">
          <Clock3 />
          <div>
            <b>Public release pending</b>
            <br />
            The signed APK isn’t available yet. These are target specifications. Check back here for the
            first verified release.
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
          Check Settings → Updates in VELOX. New versions download automatically when eligible.
          Installation waits until you’re safely parked. Android may ask for confirmation.
        </p>
      </details>
    </Panel>
  )
}
