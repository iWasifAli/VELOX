import { digest, releases } from './stable'

const name = '0.1.0-alpha.1'
const url = releases + '/download/v' + name + '/velox-preview.apk'
export const previewPackage = 'work.velox.launcher.preview'

// Reviewed at publication and bundled with the site. This is never an update notice.
export function parkedPreview(value: unknown) {
  if (!value || typeof value !== 'object' || Array.isArray(value) || Object.keys(value).length !== 6) {
    return null
  }
  const row = value as Record<string, unknown>
  const { sha256: sha, certificateSha256: signer, sizeBytes: size } = row
  if (row.version !== name || row.packageName !== previewPackage || row.url !== url ||
      typeof sha !== 'string' || !digest.test(sha) ||
      typeof signer !== 'string' || !digest.test(signer) ||
      typeof size !== 'number' || !Number.isInteger(size) || size < 1 || size > 256 * 1024 * 1024) {
    return null
  }
  return { name, url, sha, signer, size, notes: releases + '/tag/v' + name }
}
