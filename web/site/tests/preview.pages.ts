import { expect, test } from '@playwright/test'
import { existsSync } from 'node:fs'
import { parkedSteps, publishedPreview } from './parkedSteps'

test('static project routes survive refresh and load both models below /VELOX/', async ({ page, baseURL }) => {
  test.slow() // SwiftShader composites both real models and a fullscreen transition.
  expect(existsSync('dist-pages/VELOX/.nojekyll')).toBe(true)
  expect(existsSync('dist-pages/VELOX/licenses.txt')).toBe(true)
  const failures: string[] = []
  page.on('response', response => {
    if (response.status() >= 400) failures.push(response.url())
  })
  page.on('pageerror', error => failures.push(error.message))
  await page.route('**/*', route => {
    if (route.request().url().startsWith(baseURL!)) return route.continue()
    failures.push(route.request().url())
    return route.abort()
  })
  await page.goto('./')
  await expect(page.locator('.landscape')).toHaveAttribute('src', '/VELOX/alpine.webp')
  const header = page.getByRole('banner')
  await header.getByRole('link', { name: 'Garage', exact: true }).click()
  await expect(page).toHaveURL(baseURL + 'garage')
  await page.reload()
  await expect(page).toHaveURL(baseURL + 'garage/')
  await expect(page).toHaveTitle(/Vehicle garage/)
  await expect(page.locator('.turntable img')).toHaveAttribute('src', '/VELOX/models/civic-x.webp', {
    timeout: 15000,
  })
  await expect(page.locator('img.badge')).toHaveCount(0)
  const models: string[] = []
  page.on('request', request => {
    if (request.url().endsWith('.glb')) models.push(new URL(request.url()).pathname)
  })
  for (const model of ['civic-x', 'cultus-2007']) {
    const glb = page.waitForResponse(baseURL + 'models/' + model + '.glb')
    const name = model === 'civic-x' ? '3D view' : 'Silver Cultus · 2007'
    await page.getByRole('button', { name, exact: true }).click()
    expect((await glb).ok()).toBe(true)
    await expect(page.locator('img.badge')).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Reset view' })).toBeVisible({ timeout: 20000 })
    await page.getByRole('combobox', { name: 'Paint finish' }).selectOption('Matte')
    await page.getByRole('combobox', { name: 'Wheel faces' }).selectOption('Graphite')
    await page.getByRole('combobox', { name: 'Text badge' }).selectOption('Make')
    await expect(page.getByText(/Paint and wheel finishes appear in 3D/)).toBeVisible()
    await expect(page.getByRole('img', { name: /Text badge · (Honda|Suzuki)/ })).toBeVisible()
    await expect(page.locator('canvas.orbit')).toBeVisible()
  }
  expect(models).toEqual(['/VELOX/models/civic-x.glb', '/VELOX/models/cultus-2007.glb'])
  await page.getByRole('button', { name: 'Full screen', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Exit full screen' })).toBeVisible({ timeout: 30000 })
  await page.locator('canvas.orbit').dispatchEvent('webglcontextlost')
  await expect(page.getByRole('alert')).toContainText('3D unavailable', { timeout: 30000 })
  await expect.poll(() => page.evaluate(() => document.fullscreenElement === null), {
    timeout: 30000,
  }).toBe(true)
  await header.getByRole('link', { name: 'VELOX home' }).click()
  await expect(page).toHaveURL(baseURL!)
  await expect(page.locator('.landscape')).toBeVisible()
  expect(failures).toEqual([])
})

test('static site limits downloads to the configured parked preview and keeps account services disabled', async ({ page, baseURL }) => {
  const external: string[] = []
  page.on('request', request => {
    if (new URL(request.url()).pathname.endsWith('/api/stable')) external.push('Unexpected release request')
  })
  await page.route('**/*', route => {
    if (route.request().url().startsWith(baseURL!)) return route.continue()
    external.push(route.request().url())
    return route.abort()
  })
  for (const path of ['signup/', 'login/', 'account/']) {
    await page.goto('./' + path)
    await expect(page.getByText(/Account access is unavailable/)).toBeVisible()
    await expect(page.getByRole('button', { name: 'Service usage' })).toHaveCount(0)
    await expect(page).toHaveTitle(path === 'signup/' ? /Sign up/ : /Log in/)
  }
  const checkDownload = publishedPreview && await parkedSteps(page, publishedPreview)
  await page.goto('./download/')
  if (checkDownload) {
    await checkDownload()
  } else {
    await expect(page.getByText(/signed APK isn’t available/)).toBeVisible()
    await expect(page.locator('a[download]')).toHaveCount(0)
  }
  await page.goto('./scan/#pair=' + 'x'.repeat(22))
  await expect(page.getByText(/pairing service is unavailable/)).toBeVisible()
  await expect(page).toHaveURL(baseURL + 'scan/')
  expect(external).toEqual([])
})
