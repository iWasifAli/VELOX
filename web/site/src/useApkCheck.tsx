import { useEffect, useRef, useState } from 'react'
import { FileCheck2 } from 'lucide-react'
import { sha256 } from '@noble/hashes/sha2.js'
import { bytesToHex } from '@noble/hashes/utils.js'
import type { Offer } from './useRelease'

// Bound memory on 2 GB panels. Yield between slices so input stays responsive.
const chunk = 512 * 1024
type Result = { offer: Offer, text: string, kind?: 'match' | 'error' }

function matches(a: Offer, b: Offer) {
  return a.name === b.name && a.sha === b.sha && a.size === b.size && a.signer === b.signer
}

export function useApkCheck(offer: Offer | null | undefined) {
  const input = useRef<HTMLInputElement>(null)
  const active = useRef<Offer | null>(null)
  const [result, setResult] = useState<Result>()
  const current = offer && result && matches(offer, result.offer) ? result : undefined

  // Android may hide the page while its file picker is open. Keep the input alive
  // during revalidation, but never carry a result to a different release.
  useEffect(() => {
    if (offer !== undefined && active.current && (!offer || !matches(offer, active.current))) {
      active.current = null
      setResult(undefined)
    }
  }, [offer])
  useEffect(() => () => { active.current = null }, [])

  async function verify(file: File) {
    const expected = active.current
    if (!expected) return
    if (file.size !== expected.size) {
      setResult({ offer: expected, kind: 'error', text: `Wrong file size. Expected ${expected.size} bytes, found ${file.size}. Download the APK again before installing.` })
      return
    }
    setResult({ offer: expected, text: 'Checking file on this device…' })
    try {
      const hash = sha256.create()
      for (let offset = 0; offset < file.size; offset += chunk) {
        const block = await file.slice(offset, offset + chunk).arrayBuffer()
        if (active.current !== expected) return
        hash.update(new Uint8Array(block))
      }
      setResult(bytesToHex(hash.digest()) === expected.sha
        ? { offer: expected, kind: 'match', text: `This file matches v${expected.name} in size and SHA-256. Check panel compatibility separately.` }
        : { offer: expected, kind: 'error', text: 'Checksum mismatch. Do not install this file. Download a fresh copy and check again.' })
    } catch {
      if (active.current === expected) setResult({ offer: expected, kind: 'error', text: 'Couldn’t read the file. Choose a local copy or compare the checksum manually.' })
    }
  }

  const picker = <input ref={input} type="file" hidden accept=".apk,application/vnd.android.package-archive"
    onChange={event => {
      const file = event.currentTarget.files?.[0]
      event.currentTarget.value = ''
      if (file) void verify(file)
    }} />
  const control = offer && <div className="file-check">
    <button className="button glass full" type="button" aria-describedby="file-status" onClick={() => {
      active.current = { ...offer }
      setResult(undefined)
      input.current?.click()
    }}>
      <FileCheck2 aria-hidden="true" /> Check downloaded APK
    </button>
    <div role="status" aria-label="File check" id="file-status" data-kind={current?.kind}>
      {current?.text ?? 'Compare size and SHA-256 on this device. Your file stays private.'}
    </div>
  </div>
  return { picker, control }
}
