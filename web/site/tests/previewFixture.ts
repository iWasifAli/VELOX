import { previewSigner } from '../src/parkedPreview'

// Synthetic metadata only. Never ship an example as the site manifest.
export const previewNotice = {
  version: '0.1.0-alpha.1',
  packageName: 'work.velox.launcher.preview',
  url: 'https://github.com/iWasifAli/VELOX/releases/download/v0.1.0-alpha.1/velox-preview.apk',
  sha256: 'a'.repeat(64),
  certificateSha256: '24e23208e9f7c9b35d10dcd3df7e4283fde369877d7fcf96173bb94e99a6eea0',
  sizeBytes: 31_457_280,
}

export function previewFor(version: string) {
  const url = previewNotice.url.replace(previewNotice.version, version)
  return { ...previewNotice, version, url, certificateSha256: previewSigner }
}
