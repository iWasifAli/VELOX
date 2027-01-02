import { expect, test } from '@playwright/test'
import metadata from '../src/parked-preview.json' with { type: 'json' }
import { publicDownload } from './publicDownload'

test('an anonymous visitor can retrieve the approved public APK', async ({ page }) => {
  const verified = process.env.VERIFIED_PREVIEW
  const manifest = verified ? JSON.parse(verified).arm : metadata
  let download: Awaited<ReturnType<typeof publicDownload>>
  // Allow a previous CDN response to expire after promotion. Use the ordinary Vercel URL.
  await expect(async () => {
    const url = verified ? 'https://velox-sepia-pi.vercel.app/download'
      : 'https://iwasifali.github.io/VELOX/download/?check=' + Date.now()
    download = await publicDownload(page, url, manifest, Boolean(verified))
  }).toPass({ timeout: 180_000, intervals: [5000, 10000, 15000] })
  await download?.()
})
