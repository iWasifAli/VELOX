// Match the Android updater and tools/release/release.py. Only the production
// function verifies the signature. Both sides restrict every URL to this project.
export const releases = 'https://github.com/iWasifAli/VELOX/releases'
export const digest = /^[0-9a-f]{64}$/
const version = /^(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$/

export function releaseCode(name: string) {
  const match = version.exec(name)
  if (!match) return 0
  const code = Number(match[1]) * 1_000_000 + Number(match[2]) * 1_000 + Number(match[3])
  return code <= 2_100_000_000 ? code : 0
}

export function stableRelease(value: unknown) {
  if (!value || typeof value !== 'object' || Object.keys(value).length !== 12) return null
  const row = value as Record<string, unknown>
  const { versionName: name, apkSha256: sha, signerSha256: signer, apkSizeBytes: size } = row
  if (typeof name !== 'string' || typeof sha !== 'string' || typeof signer !== 'string' ||
      typeof size !== 'number' || typeof row.minSdk !== 'number') return null
  const code = releaseCode(name)
  const url = releases + '/download/v' + name + '/velox.apk'
  const notes = releases + '/tag/v' + name
  if (!code || row.versionCode !== code || row.schemaVersion !== 1 ||
      row.channel !== 'stable' || row.rolloutPercent !== 100 ||
      row.packageName !== 'work.velox.launcher' || !digest.test(signer) || !digest.test(sha) ||
      !Number.isInteger(size) || size < 1 || size > 256 * 1024 * 1024 ||
      !Number.isInteger(row.minSdk) || row.minSdk < 1 || row.minSdk > 28 ||
      row.apkUrl !== url || row.releaseNotesUrl !== notes) return null
  return { name, url, notes, sha, signer, size }
}
