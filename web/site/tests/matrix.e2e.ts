import { expect, test, type Page, type Route } from '@playwright/test'
import { baseURL, fixture } from './environment'
import { notice } from './releaseFixture'
import metadata from '../src/parked-preview.json' with { type: 'json' }

const viewports = [
  { width: 320, height: 640 },
  { width: 390, height: 844 },
  { width: 600, height: 1024 },
  { width: 768, height: 1024 },
  { width: 1024, height: 600 },
  { width: 1024, height: 768 },
  { width: 1440, height: 900 },
  { width: 1920, height: 720 },
] as const

const routes = ['/', '/garage', '/download', '/login', '/signup', '/scan', '/account'] as const

const corsHeaders = {
  'access-control-allow-origin': baseURL,
  'access-control-allow-credentials': 'true',
}

async function stubStable(page: Page, handler?: (route: Route) => Promise<void> | void) {
  await page.route('**/*', async (route) => {
    const { origin, pathname } = new URL(route.request().url())
    if (origin === baseURL && pathname === '/api/stable') {
      if (handler) return handler(route)
      return route.fulfill({ json: notice })
    }
    if (origin === baseURL) return route.continue()
    if (handler) return handler(route)
    return route.abort()
  })
}

for (const viewport of viewports) {
  test(`responsive accessibility matrix at ${viewport.width}x${viewport.height}`, async ({ page }) => {
    await page.setViewportSize(viewport)
    await stubStable(page)

    for (const routePath of routes) {
      await page.goto(routePath)
      const h1 = page.locator('main h1').first()
      await expect(h1, `${routePath} h1 visible`).toBeVisible()

      const report = await page.evaluate(() => {
        const overflow = document.documentElement.scrollWidth - window.innerWidth
        const title = document.title.trim()
        const hasMain = !!document.querySelector('main')
        const hasBanner = !!document.querySelector('header, [role="banner"]')
        const hasContentInfo = !!document.querySelector('footer, [role="contentinfo"]')

        const h1El = document.querySelector('main h1')
        const h1Rect = h1El?.getBoundingClientRect()
        const h1Clipped =
          !h1Rect || h1Rect.width <= 0 || h1Rect.left < -1 || h1Rect.right > window.innerWidth + 1

        const isVisible = (el: Element) => {
          const style = getComputedStyle(el)
          if (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') return false
          const r = el.getBoundingClientRect()
          return r.width > 0 && r.height > 0
        }

        const primaryAction = [...document.querySelectorAll('main a.button, main button.button, main button[type="submit"], main button, main a')]
          .find(isVisible)
        const actionRect = primaryAction?.getBoundingClientRect()
        const actionClipped = actionRect
          ? actionRect.left < -1 || actionRect.right > window.innerWidth + 1
          : false

        const unnamedControls: string[] = []
        const controls = document.querySelectorAll('a, button, input, select, textarea, summary')
        for (const el of controls) {
          if (!isVisible(el)) continue
          if (el.getAttribute('aria-hidden') === 'true' || el.closest('[aria-hidden="true"]')) continue
          const ariaLabel = el.getAttribute('aria-label')?.trim()
          const labelledBy = el.getAttribute('aria-labelledby')?.trim()
          let labelledText = ''
          if (labelledBy) {
            labelledText = labelledBy
              .split(/\s+/)
              .map((id) => document.getElementById(id)?.textContent?.trim() ?? '')
              .join(' ')
              .trim()
          }
          const text = (el as HTMLElement).innerText?.trim() || ''
          const id = el.getAttribute('id')
          const forLabel = id ? document.querySelector(`label[for="${CSS.escape(id)}"]`)?.textContent?.trim() : ''
          const parentLabel = el.closest('label')?.textContent?.trim() || ''
          const titleAttr = el.getAttribute('title')?.trim() || ''
          const imgAlt = el.querySelector('img[alt]')?.getAttribute('alt')?.trim() || ''
          const name = ariaLabel || labelledText || text || forLabel || parentLabel || titleAttr || imgAlt
          if (!name) {
            unnamedControls.push(el.tagName.toLowerCase() + (el.className ? '.' + String(el.className) : ''))
          }
        }

        return {
          overflow,
          title,
          hasMain,
          hasBanner,
          hasContentInfo,
          h1Clipped,
          actionClipped,
          unnamedControls,
        }
      })

      expect(report.overflow, `${routePath} horizontal overflow at ${viewport.width}x${viewport.height}`).toBeLessThanOrEqual(0)
      expect(report.title.length, `${routePath} non-empty title`).toBeGreaterThan(0)
      expect(report.hasMain, `${routePath} main landmark`).toBe(true)
      expect(report.hasBanner, `${routePath} banner landmark`).toBe(true)
      expect(report.hasContentInfo, `${routePath} contentinfo landmark`).toBe(true)
      expect(report.h1Clipped, `${routePath} h1 horizontal clip`).toBe(false)
      expect(report.actionClipped, `${routePath} primary action horizontal clip`).toBe(false)
      expect(report.unnamedControls, `${routePath} unnamed visible controls`).toEqual([])
    }
  })
}

test('keyboard-only navigation and focus return across skip link, mobile menu, download, and scan', async ({ page }) => {
  await stubStable(page)

  // Skip link moves focus to #main
  await page.setViewportSize({ width: 1280, height: 800 })
  await page.goto('/')
  await page.locator('.skip').focus()
  await expect(page.locator('.skip')).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.locator('#main')).toBeFocused()

  // Mobile menu open and Escape returns focus to trigger
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  const trigger = page.getByRole('button', { name: 'Open menu' })
  await trigger.focus()
  await expect(trigger).toBeFocused()
  await page.keyboard.press('Enter')
  const dialog = page.getByRole('dialog', { name: 'Menu' })
  await expect(dialog).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(dialog).toBeHidden()
  await expect(trigger).toBeFocused()

  // Download keyboard actions
  await page.goto('/download')
  const summary = page.locator('summary', { hasText: 'How do updates work?' })
  await summary.focus()
  await expect(summary).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.locator('details')).toHaveAttribute('open', '')

  // Scan keyboard controls
  await page.goto('/scan')
  const startCamera = page.getByRole('button', { name: /Start camera/i })
  await startCamera.focus()
  await expect(startCamera).toBeFocused()
})

test('privacy sentinels never leak into URL, storage, alerts, or console/page errors', async ({ page }) => {
  const SENTINEL_TOKEN = 'SENTINEL_TOKEN_9f8e7d6c5b4a'
  const SENTINEL_EMAIL = 'sentinel-driver@example.test'
  const consoleMessages: string[] = []
  const pageErrors: string[] = []
  page.on('console', (msg) => consoleMessages.push(msg.text()))
  page.on('pageerror', (err) => pageErrors.push(err.message))

  await stubStable(page, (route) => {
    const { origin, pathname } = new URL(route.request().url())
    if (origin === fixture.VITE_API_ORIGIN) {
      return route.fulfill({
        status: 500,
        headers: corsHeaders,
        json: { error: SENTINEL_TOKEN, email: SENTINEL_EMAIL },
      })
    }
    if (origin === fixture.VITE_SUPABASE_URL && pathname === '/auth/v1/otp') {
      return route.fulfill({
        status: 403,
        headers: corsHeaders,
        json: { code: 'otp_disabled', msg: `${SENTINEL_TOKEN} ${SENTINEL_EMAIL}` },
      })
    }
    return route.abort()
  })

  for (const hash of [`#join=${SENTINEL_TOKEN}`, `#pair=${SENTINEL_TOKEN}`]) {
    await page.goto(`/scan${hash}`)
    await expect(page).toHaveURL(baseURL + '/scan')
    if (hash.startsWith('#join=')) {
      await expect(page.locator('[role="alert"]').first()).toBeVisible()
    } else {
      await expect(page.locator('main h1')).toBeVisible()
    }

    const snapshot = await page.evaluate(() => ({
      href: location.href,
      hash: location.hash,
      local: Object.entries(localStorage),
      session: Object.entries(sessionStorage),
      alerts: [...document.querySelectorAll('[role="alert"]')].map((el) => el.textContent ?? ''),
    }))

    expect(snapshot.href).not.toContain(SENTINEL_TOKEN)
    expect(snapshot.hash).not.toContain(SENTINEL_TOKEN)
    expect(JSON.stringify(snapshot.local)).not.toContain(SENTINEL_TOKEN)
    expect(JSON.stringify(snapshot.local)).not.toContain(SENTINEL_EMAIL)
    expect(JSON.stringify(snapshot.session)).not.toContain(SENTINEL_TOKEN)
    expect(JSON.stringify(snapshot.session)).not.toContain(SENTINEL_EMAIL)
    for (const alert of snapshot.alerts) {
      expect(alert).not.toContain(SENTINEL_TOKEN)
      expect(alert).not.toContain(SENTINEL_EMAIL)
    }
  }

  await page.goto('/login')
  await page.getByLabel('Email address').fill(SENTINEL_EMAIL)
  await page.getByRole('button', { name: 'Send login code' }).click()
  const alertText = await page.locator('[role="alert"]').first().textContent()
  expect(alertText ?? '').not.toContain(SENTINEL_TOKEN)
  expect(alertText ?? '').not.toContain(SENTINEL_EMAIL)

  for (const msg of [...consoleMessages, ...pageErrors]) {
    expect(msg).not.toContain(SENTINEL_TOKEN)
    expect(msg).not.toContain(SENTINEL_EMAIL)
  }
})

test('home hero and download page stay consistent across stable, parked preview, and failed verification', async ({ page }) => {
  // 1. Verified stable offer
  await stubStable(page, (route) => {
    const { origin, pathname } = new URL(route.request().url())
    if (origin === baseURL && pathname === '/api/stable') return route.fulfill({ json: notice })
    return route.abort()
  })
  await page.goto('/')
  await expect(page.locator('.hero .meta')).toContainText('Version ' + notice.versionName)
  await page.goto('/download')
  const stableLink = page.locator('a[download]')
  await expect(stableLink).toHaveCount(1)
  await expect(stableLink).toHaveAttribute('href', notice.apkUrl)
  await expect(stableLink).toContainText('v' + notice.versionName)

  // 2. Parked preview fallback
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  await stubStable(page, (route) => {
    const { origin, pathname } = new URL(route.request().url())
    if (origin === baseURL && pathname === '/api/stable') return route.fulfill({ json: { preview: metadata } })
    return route.abort()
  })
  await page.goto('/')
  await expect(page.locator('.hero .meta')).toContainText('v' + metadata.version)
  await expect(page.locator('.hero .meta')).toContainText('Parked only')
  await page.goto('/download')
  await expect(page.getByText('Parked use only')).toBeVisible()
  const previewLink = page.locator('a[download]')
  await expect(previewLink).toHaveCount(1)
  await expect(previewLink).toHaveAttribute('href', metadata.url)

  // 3. Failed verification withholds both offers
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  await stubStable(page, (route) => {
    const { origin, pathname } = new URL(route.request().url())
    if (origin === baseURL && pathname === '/api/stable') return route.fulfill({ status: 503, json: {} })
    return route.abort()
  })
  await page.goto('/')
  await expect(page.locator('.hero .meta')).toContainText('Release unavailable')
  await page.goto('/download')
  await expect(page.getByText('Release could not be verified')).toBeVisible()
  await expect(page.locator('a[download]')).toHaveCount(0)
})
