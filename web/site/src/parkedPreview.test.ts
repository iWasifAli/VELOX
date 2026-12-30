import { expect, it } from 'vitest'
import { previewNotice } from '../tests/previewFixture'
import { notice } from '../tests/releaseFixture'
import { parkedPreview, previewSigner } from './parkedPreview'
import { stableRelease } from './stable'
import metadata from './parked-preview.json'

it('ships either an empty preview manifest or one complete approved preview shape', () => {
  if (Object.keys(metadata).length) expect(parkedPreview(metadata)).not.toBeNull()
  else expect(metadata).toEqual({})
})

it('keeps the preview package, exact versioned URL and hashes separate from stable', () => {
  expect(parkedPreview(previewNotice)).toEqual({
    name: previewNotice.version, sha: previewNotice.sha256, signer: previewNotice.certificateSha256,
    url: previewNotice.url, notes: 'https://github.com/iWasifAli/VELOX/releases/tag/v0.1.0-alpha.1',
    size: previewNotice.sizeBytes,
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
