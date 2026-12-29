// Runs after a Pages build, separately from the offline Playwright fixtures.
import { createHash } from 'node:crypto'
import { createReadStream } from 'node:fs'
import { stat } from 'node:fs/promises'
import { chromium, expect } from '@playwright/test'
import manifest from '../src/parked-preview.json' with { type: 'json' }

const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
try {
  const page = await browser.newPage({ viewport: { width: 390, height: 844 } })
  const path = 'https://iwasifali.github.io/VELOX/download/'
  const pending = Object.keys(manifest).length === 0
  // The Pages build can finish before a public edge starts serving its new assets.
  await expect(async () => {
    const response = await page.goto(path + '?check=' + Date.now())
    expect(response?.ok()).toBe(true)
    await expect(page.getByRole('heading', { name: 'Download VELOX' })).toBeVisible()
    if (pending) {
      await expect(page.getByText('Public release pending')).toBeVisible()
      await expect(page.locator('a[download]')).toHaveCount(0)
    } else {
      await expect(page.getByText('Parked use only')).toBeVisible()
      await expect(page.getByText(manifest.sha256, { exact: true })).toBeVisible()
      await expect(page.getByText(manifest.certificateSha256, { exact: true })).toBeVisible()
    }
  }).toPass({ timeout: 180_000, intervals: [5000, 10000, 15000] })

  if (!pending) {
    const link = page.getByRole('link', { name: 'Download preview APK' })
    await expect(link).toHaveAttribute('href', manifest.url)
    const [file] = await Promise.all([page.waitForEvent('download', { timeout: 60_000 }), link.click()])
    expect(file.suggestedFilename()).toBe('velox-preview.apk')
    const target = await file.path()
    expect((await stat(target)).size).toBe(manifest.sizeBytes)
    const hash = createHash('sha256')
    for await (const chunk of createReadStream(target)) hash.update(chunk)
    expect(hash.digest('hex')).toBe(manifest.sha256)
    console.log('Verified published APK', manifest.version, manifest.sha256)
  }
} finally {
  await browser.close()
}
