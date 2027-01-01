import { readFileSync } from 'node:fs'
import { expect, type Page } from '@playwright/test'
import { parkedPreview, previewPackage } from '../src/parkedPreview'

const metadata = JSON.parse(readFileSync('src/parked-preview.json', 'utf8'))
export const publishedPreview = parkedPreview(metadata)
if (!publishedPreview && Object.keys(metadata).length) throw Error('Invalid parked preview metadata')

// Install before navigation. Even a real published URL must return only synthetic bytes here.
export async function parkedSteps(page: Page, preview: NonNullable<typeof publishedPreview>) {
  let requests = 0
  const body = 'synthetic parked preview response'
  await page.route(preview.url, route => {
    requests++
    expect(route.request().method()).toBe('GET')
    expect(route.request().headers().authorization).toBeUndefined()
    expect(route.request().headers().referer).toBeUndefined()
    return route.fulfill({
      headers: { 'content-disposition': 'attachment; filename="velox-preview.apk"' },
      contentType: 'application/vnd.android.package-archive',
      body,
    })
  })

  return async () => {
    const link = page.getByRole('link', { name: 'Download preview APK', exact: true })
    await expect(page.getByText('PRE-RELEASE', { exact: true })).toBeVisible()
    await expect(page.getByText('Parked use only')).toBeVisible()
    await expect(page.getByText('Android 10+')).toBeVisible()
    await expect(page.getByText(preview.universal ? 'ARM or x86' : 'ARM64', { exact: true })).toBeVisible()
    const compatibility = page.getByRole('status', { name: 'Panel compatibility' })
    await expect(compatibility).toContainText('Compatibility unknown')
    await expect(compatibility).toContainText(preview.universal ? 'armeabi-v7a (requires NEON)' : 'ARMv7 only')
    await expect(page.getByText(preview.name === '0.1.0-alpha.1'
      ? /waits for a stationary GPS fix/
      : /garage open without GPS or a parking prompt/)).toBeVisible()
    await expect(page.getByText(/cannot be your Home launcher and does not receive stable updates/)).toBeVisible()
    await expect(page.getByText('How do updates work?')).toHaveCount(0)
    await expect(page.getByText(previewPackage)).toBeVisible()
    await expect(page.getByText('v' + preview.name)).toBeVisible()
    await expect(page.getByText((preview.size / 1_048_576).toFixed(1) + ' MiB')).toBeVisible()
    await expect(page.getByText(preview.sha, { exact: true })).toBeVisible()
    await expect(page.getByText(preview.signer, { exact: true })).toBeVisible()
    await expect(page.getByRole('link', { name: 'Release notes' })).toHaveAttribute('href', preview.notes)
    await expect(page.getByRole('heading', { name: 'Install the preview' })).toBeVisible()
    await expect(page.locator('main ol.guide li')).toHaveText([
      'Compare the file checksum and signing certificate with the values above.',
      'Open the APK on your parked panel and follow the Android installation prompts.',
      'Launch the preview from your apps list. Remove it in Android Settings after testing.',
    ])
    await expect(page.locator('a[download]')).toHaveCount(1)
    await expect(link).toHaveAttribute('href', preview.url)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    expect(requests).toBe(0)
    const [download] = await Promise.all([page.waitForEvent('download'), link.click()])
    expect(download.suggestedFilename()).toBe('velox-preview.apk')
    expect(await download.failure()).toBeNull()
    expect(readFileSync(await download.path(), 'utf8')).toBe(body)
    expect(requests).toBe(1)
    await page.unroute(preview.url)
  }
}
