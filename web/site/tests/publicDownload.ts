import { createHash } from 'node:crypto'
import { createReadStream } from 'node:fs'
import { stat } from 'node:fs/promises'
import { expect, type Page } from '@playwright/test'
import { parkedPreview } from '../src/parkedPreview'
import { stableRelease } from '../src/stable'

export async function publicDownload(page: Page, url: string, manifest: object, production: boolean) {
  const preview = parkedPreview(manifest)
  if (!preview && Object.keys(manifest).length) throw Error('Invalid reviewed preview')

  // Observe the same release decision the visitor receives. Pages has no release API.
  const [discovery, response] = await Promise.all([
    production ? page.waitForResponse(new URL('/api/stable', url).href, { timeout: 20_000 }) : null,
    page.goto(url),
  ])
  expect(response?.status()).toBe(200)
  await expect(page).toHaveURL(url)
  await expect(page.getByRole('heading', { name: 'Download VELOX' })).toBeVisible()
  if (discovery) expect(discovery.status()).toBe(200)
  const release = await discovery?.json()
  const stable = stableRelease(release)
  if (production && !stable) {
    expect(release, 'Website must serve the reviewed preview').toEqual({ preview: preview ? manifest : null })
  }

  const offer = stable ?? preview
  if (!offer) {
    await expect(page.getByText('Public release pending')).toBeVisible()
    await expect(page.locator('a[download]')).toHaveCount(0)
    return
  }
  if (!stable) await expect(page.getByText('Parked use only')).toBeVisible()
  const link = page.getByRole('link', {
    name: stable ? 'Download APK · v' + offer.name : 'Download preview APK', exact: true,
  })
  await expect(page.locator('a[download]')).toHaveCount(1)
  await expect(link).toHaveAttribute('href', offer.url)
  await expect(page.getByText('v' + offer.name)).toBeVisible()
  await expect(page.getByText(offer.sha, { exact: true })).toBeVisible()
  await expect(page.getByText(offer.signer, { exact: true })).toBeVisible()
  // Retry stale page metadata only. A bad transfer must fail on the first attempt.
  return async () => {
    const [file] = await Promise.all([page.waitForEvent('download', { timeout: 60_000 }), link.click()])
    expect(file.suggestedFilename()).toBe(stable ? 'velox.apk' : 'velox-preview.apk')
    const target = await file.path()
    expect((await stat(target)).size, 'APK size').toBe(offer.size)
    const hash = createHash('sha256')
    for await (const chunk of createReadStream(target)) hash.update(chunk)
    expect(hash.digest('hex'), 'APK checksum').toBe(offer.sha)
    console.log('Verified browser download', offer.name, offer.sha)
  }
}
