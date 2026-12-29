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
  await expect(year(page)).toHaveValue('2007')
  await expect(variant(page)).toHaveValue('')
  await expect(button(page, 'Silver')).toHaveAttribute('aria-pressed', 'true')
  await button(page, 'White Civic X · 2016').click()
  await expect(car(page, 'Honda Civic')).toBeVisible()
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
