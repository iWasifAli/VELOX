import { digest, releaseCode, releases } from './stable.js'

export const previewSigner = 'd9ec2228eb1c6c37f7958f333bd937321cb42c04842571f2d2ccf9f9f69e8092'
const legacySigner = '24e23208e9f7c9b35d10dcd3df7e4283fde369877d7fcf96173bb94e99a6eea0'
export const previewPackage = 'work.velox.launcher.preview'

// Reviewed at publication and bundled with the site. This is never an update notice.
export function parkedPreview(value: unknown) {
  if (!value || typeof value !== 'object' || Array.isArray(value) || Object.keys(value).length !== 6) {
    return null
  }
  const row = value as Record<string, unknown>
  const { sha256: sha, certificateSha256: signer, sizeBytes: size } = row
  const name = row.version
  if (typeof name !== 'string') return null
  const match = /^([0-9.]+)-(alpha|beta|rc)\.([1-9][0-9]?)$/.exec(name)
  if (!match) return null
  const code = (releaseCode(match[1]) - 1000) * 300 +
    ['alpha', 'beta', 'rc'].indexOf(match[2]) * 100 + Number(match[3])
  if (code < 1 || code > 2_100_000_000) return null
  const url = releases + '/download/v' + name + '/velox-preview.apk'
  if (row.packageName !== previewPackage || row.url !== url ||
      typeof sha !== 'string' || !digest.test(sha) ||
      typeof signer !== 'string' || signer !== (name === '0.1.0-alpha.1' ? legacySigner : previewSigner) ||
      typeof size !== 'number' || !Number.isInteger(size) || size < 1 || size > 256 * 1024 * 1024) {
    return null
  }
  return { name, url, sha, signer, size, notes: releases + '/tag/v' + name }
}
