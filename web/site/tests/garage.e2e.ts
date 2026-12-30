import { expect, test as base, type Page } from '@playwright/test'
import { baseURL } from './environment'

// None of these journeys opts into 3D. Keep them usable on hosts without WebGL.
const test = base.extend<{ localPreview: void }>({
  localPreview: [
    async ({ context }, use) => {
      const unexpected: string[] = []
      await context.route('**/*', (route) => {
        const request = route.request()
        const { origin, pathname } = new URL(request.url())
        if (origin === baseURL && request.method() === 'GET' && !/\.glb$/i.test(pathname)) {
          return route.continue()
        }
        unexpected.push(request.method() + ' ' + origin + pathname)
        return route.abort()
      })
      await use()
      expect(unexpected).toEqual([])
    },
    { auto: true },
  ],
})

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const car = (page: Page, name: string) => page.getByRole('heading', { level: 2, name, exact: true })
const year = (page: Page) => page.getByRole('combobox', { name: 'Model year' })
const variant = (page: Page) => page.getByRole('combobox', { name: 'Variant' })

for (const viewport of [
  { width: 1440, height: 900 },
  { width: 390, height: 844 },
]) {
  test(
    'public navigation opens the lightweight garage at ' + viewport.width + 'px',
    async ({ page }) => {
      await page.setViewportSize(viewport)
      await page.goto('/')
      const header = page.getByRole('banner')
      const menu = header.getByRole('button', { name: 'Open menu' })
      await expect(header).toBeVisible()
      const mobile = await menu.isVisible()
      if (mobile) await menu.click()
      const navigation = mobile ? page.getByRole('dialog') : header
      await navigation.getByRole('link', { name: 'Garage', exact: true }).click()
      await expect(page).toHaveURL(baseURL + '/garage')
      await expect(page.getByRole('searchbox', { name: 'Search vehicles' })).toBeVisible()
      await expect(button(page, '3D view')).toBeVisible()
      const results = page.getByRole('region', { name: 'Search results' })
      expect(await results.evaluate(el => el.clientHeight > 0 && el.scrollHeight > el.clientHeight)).toBe(true)
      const poster = page.locator('main img[src*=".webp"]:visible').first()
      await expect(poster).toBeVisible()
      await expect
        .poll(() => poster.evaluate((image) => (image as HTMLImageElement).naturalWidth))
        .toBeGreaterThan(0)
    },
  )
}

test('local search distinguishes model years and accepts Pakistani aliases', async ({ page }) => {
  await page.goto('/garage')
  const search = page.getByRole('searchbox', { name: 'Search vehicles' })
  const results = page.getByRole('region', { name: 'Search results' })
  await search.fill('Civic X 2016 1.8 Oriel')
  await results.getByRole('button', { name: /Honda Civic X \(FC\) 2016–2018/ }).click()
  await expect(car(page, 'Honda Civic')).toBeVisible()
  await search.fill('کلٹس 2007')
  await expect(results.getByRole('button', { name: /Suzuki Cultus.*2000–2007/ })).toBeVisible()
  await expect(results.getByRole('button', { name: /Suzuki Cultus.*2007–2012/ })).toBeVisible()
  await expect(results.getByRole('button', { name: /Suzuki Cultus.*2017–/ })).toHaveCount(0)
  await search.fill('Indus Corolla')
  await results.getByRole('button', { name: /Toyota Corolla.*E100/ }).click()
  await expect(car(page, 'Toyota Corolla')).toBeVisible()
})

test('quick picks preserve the white Oriel and silver Cultus without guessing a trim', async ({
  page,
}) => {
  await page.goto('/garage')
  await button(page, 'Silver Cultus · 2007').click()
  await expect(car(page, 'Suzuki Cultus')).toBeVisible()
  const emblem = page.locator('.car-title img.badge')
  await expect(emblem).toHaveAttribute('src', /^data:image\/png;base64,/)
  const suzuki = await emblem.getAttribute('src')
  await expect(year(page)).toHaveValue('2007')
  await expect(variant(page)).toHaveValue('')
  await expect(button(page, 'Silver')).toHaveAttribute('aria-pressed', 'true')
  await button(page, 'White Civic X · 2016').click()
  await expect(car(page, 'Honda Civic')).toBeVisible()
  await expect(emblem).not.toHaveAttribute('src', suzuki!)
  await expect.poll(() => emblem.evaluate(node => (node as HTMLImageElement).naturalWidth)).toBe(384)
  await expect(year(page)).toHaveValue('2016')
  await expect(variant(page).locator('option:checked')).toContainText(/1\.8 Oriel/)
  await expect(button(page, 'White')).toHaveAttribute('aria-pressed', 'true')
})

test('saving a custom paint persists only the confirmed choice and clearing removes it', async ({
  page,
}) => {
  await page.goto('/garage')
  await button(page, 'Silver Cultus · 2007').click()
  await button(page, 'Blue').click()
  await expect(button(page, 'Blue')).toHaveAttribute('aria-pressed', 'true')
  await button(page, 'Save preview').click()
  await expect(button(page, 'Clear saved')).toBeEnabled()
  await button(page, 'Red').click()
  await page.reload()
  await expect(car(page, 'Suzuki Cultus')).toBeVisible()
  await expect(year(page)).toHaveValue('2007')
  await expect(variant(page)).toHaveValue('')
  await expect(button(page, 'Blue')).toHaveAttribute('aria-pressed', 'true')
  await button(page, 'Clear saved').click()
  await page.reload()
  await expect(button(page, '3D view')).toBeVisible()
  await expect(button(page, 'Blue')).toHaveAttribute('aria-pressed', 'false')
})

test('blocked browser storage keeps the garage usable without persisting the draft', async ({
  page,
}) => {
  await page.addInitScript(() => {
    Object.defineProperty(window, 'localStorage', {
      get: () => {
        throw new DOMException('Storage blocked', 'SecurityError')
      },
    })
  })
  await page.goto('/garage')
  await button(page, 'Green').click()
  const save = button(page, 'Save preview')
  await expect(save).toBeVisible()
  if (await save.isEnabled()) await save.click()
  await expect(button(page, 'Green')).toHaveAttribute('aria-pressed', 'true')
  await button(page, 'Silver Cultus · 2007').click()
  await expect(car(page, 'Suzuki Cultus')).toBeVisible()
  await page.reload()
  await expect(button(page, 'Green')).toHaveAttribute('aria-pressed', 'false')
})

test('a missing study uses a labeled body preview without changing the saved car', async ({ page }) => {
  await page.goto('/garage')
  await page.getByRole('searchbox', { name: 'Search vehicles' }).fill('Corolla Indus')
  await page
    .getByRole('region', { name: 'Search results' })
    .getByRole('button', { name: /Toyota Corolla.*E100/ })
    .click()
  await expect(page.getByText(/Generic sedan/)).toBeVisible()
  await expect(page.locator('.turntable img')).toHaveAttribute('src', '/models/sedan.webp')
  await expect(button(page, '3D view')).toBeVisible()
  await button(page, 'Save preview').click()
  await page.reload()
  await expect(car(page, 'Toyota Corolla')).toBeVisible()
  await expect(page.getByText(/Generic sedan/)).toBeVisible()
})

test('changing to an unmodeled trim removes the previous artwork immediately', async ({ page }) => {
  await page.goto('/garage')
  await variant(page).selectOption({ label: '1.5 VTEC Turbo CVT' })
  await expect(page.getByText(/Generic sedan/)).toBeVisible()
  await expect(page.locator('.turntable img')).toHaveAttribute('src', '/models/sedan.webp')
  await variant(page).selectOption({ label: '1.8 Oriel i-VTEC CVT' })
  await expect(page.locator('.turntable img')).toHaveAttribute('src', '/models/civic-x.webp')
})

test('a mobile finish draft stays local, restores only appearance and removes the text badge', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 })
  await page.goto('/garage')
  const paint = page.getByRole('combobox', { name: 'Paint finish' })
  const wheel = page.getByRole('combobox', { name: 'Wheel faces' })
  const badge = page.getByRole('combobox', { name: 'Text badge' })
  const tag = page.getByRole('img', { name: 'Text badge · Honda' })
  await paint.selectOption('Satin')
  await wheel.selectOption('Bronze')
  await badge.selectOption('Make')
  await expect(tag).toBeVisible()
  await expect(page.locator('.turntable img')).toHaveAttribute('src', '/models/civic-x.webp')
  await expect(page.locator('.turntable canvas')).toHaveCount(0)
  await button(page, 'Save preview').click()
  await badge.selectOption('None')
  await expect(tag).toHaveCount(0)
  await paint.selectOption('Matte')
  await page.reload()
  await badge.waitFor()
  await expect(tag).toBeVisible()
  await expect(wheel).toHaveValue('Bronze')
  await expect(paint).toHaveValue('Satin')
  await variant(page).selectOption('1.5 VTEC Turbo CVT')
  await badge.selectOption('Model')
  await expect(page.getByRole('img', { name: 'Text badge · Civic' })).toBeVisible()
  await wheel.selectOption('Bright')
  await button(page, 'Revert appearance').click()
  await expect(wheel).toHaveValue('Bronze')
  await expect(tag).toBeVisible()
  await expect(variant(page)).toHaveValue('1.5 VTEC Turbo CVT')
  await expect(page.getByText(/Generic sedan/)).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await badge.selectOption('None')
  await button(page, 'Save preview').click()
  await page.reload()
  await badge.waitFor()
  await expect(badge).toHaveValue('None')
  await expect(tag).toHaveCount(0)
  await button(page, 'Silver Cultus · 2007').click()
  await expect(wheel).toHaveValue('Original')
  await expect(paint).toHaveValue('Original')
  await expect(variant(page)).toHaveValue('')
})

base('without WebGL the garage retains the poster, badge and chosen finishes', async ({ page }) => {
  const unexpected: string[] = []
  await page.route('**/*', route => {
    const url = new URL(route.request().url())
    if (url.origin === baseURL && route.request().method() === 'GET') return route.continue()
    unexpected.push(url.pathname)
    return route.abort()
  })
  await page.addInitScript(() => {
    Object.defineProperty(HTMLCanvasElement.prototype, 'getContext', { value: () => null })
  })
  await page.goto('/garage')
  await button(page, 'Silver Cultus · 2007').click()
  await page.getByRole('combobox', { name: 'Wheel faces' }).selectOption('Graphite')
  await page.getByRole('combobox', { name: 'Text badge' }).selectOption('Model')
  await page.getByRole('textbox', { name: 'Number plate' }).fill('K-105')
  await page.getByRole('combobox', { name: 'Plate design' }).selectOption('sindh')
  await button(page, '3D view').click()
  await expect(page.getByRole('alert')).toContainText('3D unavailable', { timeout: 15000 })
  await expect(page.locator('.turntable img')).toHaveAttribute('src', '/models/cultus-2007.webp')
  await expect(page.getByRole('img', { name: 'Plate preview · K-105 · Sindh' })).toBeVisible()
  await expect(page.getByRole('img', { name: 'Text badge · Cultus' })).toBeVisible()
  await expect(page.getByRole('combobox', { name: 'Wheel faces' })).toHaveValue('Graphite')
  await expect(variant(page)).toHaveValue('')
  expect(unexpected).toEqual([])
})

test('mobile plate preview validates groups and never saves or transmits the plate', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 720 })
  const leaks: string[] = []
  page.on('request', request => {
    if (/VEL-946/i.test(request.url() + (request.postData() ?? ''))) leaks.push(request.method())
  })
  await page.goto('/garage')
  const entry = page.getByRole('textbox', { name: 'Number plate' })
  const plate = page.getByRole('img', { name: /Plate preview/ })
  const region = page.getByRole('combobox', { name: 'Plate design' })
  await entry.waitFor()
  await expect(region).toHaveValue('islamabad')
  await expect(entry).toHaveAttribute('autocomplete', 'off')
  await expect(entry).toHaveAttribute('maxlength', '12')
  await entry.fill('vel-946')
  await expect(entry).toHaveValue('VEL-946')
  await expect(plate).toHaveAccessibleName('Plate preview · VEL-946 · Islamabad')
  const hills = await plate.locator('image').getAttribute('href')
  await region.selectOption('punjab')
  await expect(plate).toHaveAccessibleName('Plate preview · VEL-946 · Punjab')
  await expect(plate.locator('image')).not.toHaveAttribute('href', hills!)
  await expect(plate.locator('path')).toHaveCount(21)
  await page.getByRole('combobox', { name: 'Text badge' }).selectOption('Make')
  await button(page, 'Blue').click()
  await button(page, 'Save preview').click()
  await expect(plate.locator('path')).toHaveCount(21)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage, location.href, history.state]))).not.toMatch(/VEL-946/i)
  await page.reload()
  await entry.waitFor()
  await expect(button(page, 'Blue')).toHaveAttribute('aria-pressed', 'true')
  await expect(entry).toHaveValue('')
  await expect(plate).toHaveCount(0)
  await entry.fill('B--91')
  await expect(entry).toHaveAttribute('aria-invalid', 'true')
  await expect(plate).toHaveCount(0)
  await entry.fill('AB-123 xy-90')
  await expect(region).toHaveValue('islamabad')
  await region.selectOption('plain')
  await expect(plate).toHaveAccessibleName('Plate preview · AB-123 XY-90 · Plain')
  await expect(plate.locator('path')).toHaveCount(33)
  await button(page, 'Clear number plate').click()
  await expect(region).toHaveValue('islamabad')
  await expect(entry).toHaveValue('')
  await expect(plate).toHaveCount(0)
  expect(leaks).toEqual([])
})

test('number plate belongs only to the current vehicle, year and trim', async ({ page }) => {
  await page.goto('/garage')
  const entry = page.getByRole('textbox', { name: 'Number plate' })
  const region = page.getByRole('combobox', { name: 'Plate design' })
  await region.selectOption('gb')
  await entry.fill('A 01')
  await year(page).selectOption('2017')
  await expect(entry).toHaveValue('')
  await expect(region).toHaveValue('islamabad')
  await entry.fill('A 02')
  await variant(page).selectOption('1.5 VTEC Turbo CVT')
  await expect(entry).toHaveValue('')
  await entry.fill('A 03')
  await expect(page.getByRole('img', { name: 'Plate preview · A 03' })).toBeVisible()
  await button(page, 'Silver Cultus · 2007').click()
  await expect(entry).toHaveValue('')
  await entry.fill('A 04')
  await page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await expect(entry).toHaveValue('')
})
