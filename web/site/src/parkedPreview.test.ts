import { expect, it } from 'vitest'
import { previewFor, previewNotice } from '../tests/previewFixture'
import { notice } from '../tests/releaseFixture'
import { parkedPreview, previewCompatibility, previewSigner } from './parkedPreview'
import { stableRelease } from './stable'
import metadata from './parked-preview.json'

const alpha5 = parkedPreview(previewFor('0.1.0-alpha.5'))!

it('keeps the original public APK through alpha.5 ARM64-only', () => {
  for (const offer of [parkedPreview(previewNotice)!, alpha5]) {
    expect(previewCompatibility(offer, ' 35 ', 'armeabi-v7a, arm64-v8a, armeabi')).toBe('match')
    expect(previewCompatibility(offer, '', 'armeabi-v7a')).toBe('unsupported-abi')
    expect(previewCompatibility(offer, '30', 'armeabi-v7a,armeabi')).toBe('unsupported-abi')
    expect(previewCompatibility(offer, '35', 'x86_64,x86')).toBe('unsupported-abi')
  }
})

it('uses the validated preview code for multi-ABI builds and flags the separate NEON requirement', () => {
  for (const version of ['0.1.0-alpha.6', '0.1.0-alpha.10', '0.1.0-beta.1', '0.1.1-alpha.1']) {
    const offer = parkedPreview(previewFor(version))!
    expect(previewCompatibility(offer, '29', 'armeabi-v7a,armeabi')).toBe('check-neon')
    for (const abi of ['arm64-v8a,armeabi-v7a', 'x86', 'x86_64']) {
      expect(previewCompatibility(offer, '29', abi)).toBe('match')
    }
    expect(previewCompatibility(offer, '35', 'armeabi')).toBe('unsupported-abi')
  }
})

it('requires Android 10 even when the panel ABI is unknown', () => {
  for (const offer of [alpha5, parkedPreview(previewFor('0.1.0-alpha.6'))!]) {
    expect(previewCompatibility(offer, '29', 'arm64-v8a')).toBe('match')
    expect(previewCompatibility(offer, '28', 'arm64-v8a')).toBe('unsupported-api')
    expect(previewCompatibility(offer, '28', '')).toBe('unsupported-api')
  }
})

it('leaves incomplete, malformed or CPU-only panel information unknown', () => {
  for (const api of ['', '0', '29.5', '3e1', 'Android 10']) {
    expect(previewCompatibility(alpha5, api, 'arm64-v8a')).toBe('unknown')
  }
  for (const abis of ['', 'ARM64', 'aarch64', 'arm64-v8a-extra', 'unknown,armeabi-v7a']) {
    expect(previewCompatibility(alpha5, '29', abis)).toBe('unknown')
  }
  for (const offer of [alpha5, parkedPreview(previewFor('0.1.0-alpha.6'))!]) {
    for (const abis of ['unknown,arm64-v8a', 'arm64-v8a,', 'arm64-v8a,invalid', 'arm64-v8a,,armeabi-v7a']) {
      expect(previewCompatibility(offer, '29', abis)).toBe('unknown')
    }
  }
})

it('ships either an empty preview manifest or one complete approved preview shape', () => {
  if (Object.keys(metadata).length) expect(parkedPreview(metadata)).not.toBeNull()
  else expect(metadata).toEqual({})
})

it('keeps the preview package, exact versioned URL and hashes separate from stable', () => {
  expect(parkedPreview(previewNotice)).toEqual({
    name: previewNotice.version, sha: previewNotice.sha256, signer: previewNotice.certificateSha256,
    url: previewNotice.url, notes: 'https://github.com/iWasifAli/VELOX/releases/tag/v0.1.0-alpha.1',
    size: previewNotice.sizeBytes, universal: false,
  })
  expect(stableRelease(previewNotice)).toBeNull()
  expect(parkedPreview(notice)).toBeNull()
  for (const value of [null, false, [], {}, 'x']) expect(parkedPreview(value)).toBeNull()
  for (const change of [
    { extra: true }, { version: '0.1.0' }, { packageName: 'work.velox.launcher' },
    { url: previewNotice.url + '?file=other' }, { url: previewNotice.url.replace('github.com', 'example.org') },
    { url: previewNotice.url.replace('alpha.1', 'alpha.2') }, { url: notice.apkUrl },
    { sizeBytes: 0 }, { sizeBytes: 256 * 1024 * 1024 + 1 }, { sizeBytes: '100' },
    { sizeBytes: 2.5 }, { sha256: '0'.repeat(63) }, { sha256: ['0'.repeat(64)] },
    { certificateSha256: 'b'.repeat(64) }, { certificateSha256: '' },
  ]) expect(parkedPreview({ ...previewNotice, ...change })).toBeNull()
})

it('accepts only supported preview names with matching tag URLs', () => {
  for (const version of ['0.1.0-beta.1', '1.0.0-rc.9', '0.1.0-alpha.2', '0.1.0', '0.1.0-beta.0',
    '0.1.0-beta.01', '0.1.0-beta.100', '0.0.1-alpha.1', '9.1.0-alpha.1']) {
    const url = previewNotice.url.replace(previewNotice.version, version)
    expect(parkedPreview({ ...previewNotice, version, url })).toBeNull()
    expect(Boolean(parkedPreview({ ...previewNotice, version, url, certificateSha256: previewSigner }))).toBe(
      ['0.1.0-beta.1', '1.0.0-rc.9', '0.1.0-alpha.2'].includes(version))
  }
})
