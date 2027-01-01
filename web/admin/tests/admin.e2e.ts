import { expect, test, type Page } from '@playwright/test'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
async function preview(page: Page) {
  await page.getByLabel('Reason').selectOption({ label: 'Scheduled maintenance' })
  await button(page, 'Review change').click()
  await expect(page.getByText('Affected accounts')).toBeVisible()
}
async function commit(page: Page) {
  await button(page, 'Confirm demo change').click()
  await expect(page.getByText('Demo policy updated in this local session.')).toBeVisible()
}

test('requires confirmation and records a service change', async ({ page }) => {
  let commits = 0
  page.on('request', (req) => {
    if (req.url().endsWith('/commit')) commits++
  })
  await page.goto('./')
  await expect(page.getByText(/Local demo/)).toBeVisible()
  await button(page, 'Pause Live traffic').click()
  await preview(page)
  expect(commits).toBe(0)
  await commit(page)
  await expect(button(page, 'Resume Live traffic')).toBeVisible()
  expect(commits).toBe(1)
  await button(page, 'Audit log').click()
  const row = page.getByRole('listitem').first()
  await expect(row).toContainText('Scheduled maintenance')
  await expect(row).toContainText('Operator ops-demo')
  await expect(row).toContainText('Paused')
})

test('changing scopes hides policies until a matching account is verified', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('./')
  const input = page.getByLabel('Account ID')
  await input.fill('demo-01')
  await expect(page.getByRole('table')).toHaveCount(0)
  await button(page, 'Find account').click()
  await button(page, 'Override Cloud backup').click()
  await page.getByLabel('Allowance (MiB)').fill('220')
  await page.getByLabel('Override ends (UTC)').fill('2099-01-01T00:00')
  await preview(page)
  await expect(page.getByRole('dialog')).toContainText('Existing backups remain available')
  await commit(page)
  await input.fill('demo-01')
  await button(page, 'Find account').click()
  await expect(page.getByText('307 used · 0 left')).toBeVisible()
  await expect(button(page, 'Revoke Cloud backup override')).toBeVisible()
  await input.fill('unknown')
  await button(page, 'Find account').click()
  await expect(page.getByRole('alert')).toContainText('Account unavailable')
  await expect(page.getByRole('table')).toHaveCount(0)
})

test('stable delivery is read-only and interrupted commits are never retried', async ({ page }) => {
  let attempts = 0
  await page.route('**/v1/admin/commit', (route) => {
    attempts++
    return route.abort()
  })
  await page.goto('./')
  await button(page, 'Releases').click()
  await expect(button(page, 'Edit stable rollout')).toHaveCount(0)
  await button(page, 'Edit managed rollout').click()
  await page.getByLabel('Rollout (%)').fill('40')
  await preview(page)
  await button(page, 'Confirm demo change').click()
  await expect(page.getByRole('alert')).toContainText('Outcome unknown')
  await expect(button(page, 'Confirm demo change')).toBeDisabled()
  expect(attempts).toBe(1)
})

test('a release-only snapshot exposes no account controls and locks on pagehide', async ({ page }) => {
  await page.route('**/v1/admin/snapshot', async (route) => {
    const res = await route.fetch()
    await route.fulfill({
      json: { ...(await res.json()), permissions: ['releases'], services: null, audit: [] },
    })
  })
  await page.goto('./')
  await expect(button(page, 'Edit private rollout')).toBeVisible()
  await expect(button(page, 'Service limits')).toHaveCount(0)
  await page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await expect(page.getByRole('heading', { name: 'Console locked' })).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
})

for (const patch of [
  { assurance: 'aal1' },
  { expiresAt: '2020-01-01T00:00:00Z' },
  { permissions: ['services'] },
]) {
  test('fails closed for invalid ' + Object.keys(patch)[0], async ({ page }) => {
    await page.route('**/v1/admin/snapshot', async (route) => {
      const res = await route.fetch()
      await route.fulfill({ json: { ...(await res.json()), ...patch } })
    })
    await page.goto('./')
    await expect(
      page.getByRole('heading', { name: /Administration unavailable|Staff sign-in required/ }),
    ).toBeVisible()
    await expect(page.getByRole('navigation')).toHaveCount(0)
  })
}

test('supports small phones through panel and desktop layouts', async ({ page }) => {
  await page.goto('./')
  await expect(button(page, 'Edit Live traffic')).toBeVisible()
  for (const width of [320, 390, 768, 1024, 1440]) {
    await page.setViewportSize({ width, height: 720 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  }
})

test('a due reset waits for the commit outcome even with another reset in the past', async ({ page }) => {
  const baselineResponse = await page.request.get('/v1/admin/snapshot')
  expect(baselineResponse.ok()).toBe(true)
  const baseline = await baselineResponse.json()

  const now = Date.now()
  const cachedSnapshot = {
    ...baseline,
    asOf: new Date(now).toISOString(),
    expiresAt: new Date(now + 10 * 60_000).toISOString(),
    services: {
      ...baseline.services,
      dailyReset: new Date(now - 60_000).toISOString(),
      monthlyReset: new Date(now + 30_000).toISOString(),
    },
  }

  await page.clock.install({ time: now })
  let snapshots = 0
  await page.route('**/v1/admin/snapshot', async (route) => {
    await route.fulfill({ json: cachedSnapshot })
    snapshots++
  })
  await page.route('**/v1/admin/commit', async (route) => {
    await page.clock.fastForward(31_000)
    await route.abort()
  })
  await page.goto('./')
  await button(page, 'Pause Weather').click()
  await preview(page)
  await button(page, 'Confirm demo change').click()
  await expect(page.getByRole('alert')).toContainText('Outcome unknown')
  expect(snapshots).toBe(1)
  await button(page, 'Close review').click()
  await expect.poll(() => snapshots).toBe(2)
  await expect(button(page, 'Pause Weather')).toBeVisible()
})

test('background start and subsequent pagehide preserve the existing access gate', async ({ page }) => {
  let snapshots = 0
  await page.addInitScript(() => Object.defineProperty(document, 'hidden', { value: true, configurable: true }))
  await page.route('**/v1/admin/snapshot', route => {
    snapshots++
    return route.fulfill({ status: 401 })
  })
  await page.goto('./')
  await expect(page.getByRole('heading', { name: 'Console locked' })).toBeVisible()
  expect(snapshots).toBe(0)
  await page.evaluate(() => Object.defineProperty(document, 'hidden', { value: false }))
  await page.getByRole('button').click()
  await expect(page.getByRole('heading', { name: 'Staff sign-in required' })).toBeVisible()
  await page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await expect(page.getByRole('heading', { name: 'Staff sign-in required' })).toBeVisible()
  expect(snapshots).toBe(1)
})

test('sign-out disables navigation and a failed logout warning survives pagehide', async ({ page }) => {
  let finish!: () => void
  const gate = new Promise<void>(resolve => { finish = resolve })
  await page.route('**/v1/admin/logout', async route => {
    await gate
    await route.abort()
  })
  await page.goto('./')
  await button(page, 'Sign out').click()
  await expect(button(page, 'Sign out')).toBeDisabled()
  await expect(page.locator('nav button').first()).toBeDisabled()
  await expect(page.locator('button[aria-label="Refresh console"]')).toBeDisabled()
  finish()
  await expect(page.getByRole('status')).toContainText('Sign-out could not be confirmed')
  await page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await expect(page.getByRole('status')).toContainText('Sign-out could not be confirmed')
})

test('8-viewport responsive accessibility matrix across all admin tabs', async ({ page }) => {
  const viewports = [
    { width: 320, height: 640 },
    { width: 390, height: 844 },
    { width: 600, height: 1024 },
    { width: 768, height: 1024 },
    { width: 1024, height: 600 },
    { width: 1024, height: 768 },
    { width: 1440, height: 900 },
    { width: 1920, height: 720 },
  ]
  const tabNames = ['Service limits', 'Releases', 'Audit log'] as const

  await page.goto('./')
  await expect(button(page, 'Edit Live traffic')).toBeVisible()

  for (const vp of viewports) {
    await page.setViewportSize(vp)
    for (const tabName of tabNames) {
      await button(page, tabName).click()
      await expect(page.getByRole('heading', { level: 1, name: tabName })).toBeVisible()

      const metrics = await page.evaluate((width) => {
        const scrollWidth = document.documentElement.scrollWidth
        const buttons = Array.from(document.querySelectorAll('nav button, main button, header button')).filter(
          (el) => {
            const style = window.getComputedStyle(el)
            const rect = el.getBoundingClientRect()
            return style.display !== 'none' && style.visibility !== 'hidden' && rect.width > 0 && rect.height > 0
          },
        )
        const issues: string[] = []
        for (const el of buttons) {
          const rect = el.getBoundingClientRect()
          const label = (el.getAttribute('aria-label') || el.textContent || '').trim()
          if (!label) issues.push(`button missing accessible name: ${el.outerHTML.slice(0, 80)}`)
          if (rect.height < 44) issues.push(`button "${label}" height ${rect.height.toFixed(1)} < 44`)
          if (rect.left < -0.5 || rect.right > width + 0.5) {
            issues.push(`button "${label}" horizontally clipped [${rect.left.toFixed(1)}, ${rect.right.toFixed(1)}] for width ${width}`)
          }
        }
        return { scrollWidth, buttonCount: buttons.length, issues }
      }, vp.width)

      await expect(page.getByRole('navigation')).toBeVisible()
      await expect(page.getByRole('main')).toBeVisible()
      expect(metrics.scrollWidth, `${vp.width}x${vp.height} ${tabName} scrollWidth`).toBeLessThanOrEqual(vp.width)
      expect(metrics.buttonCount, `${vp.width}x${vp.height} ${tabName} buttons`).toBeGreaterThan(0)
      expect(metrics.issues, `${vp.width}x${vp.height} ${tabName} a11y issues`).toEqual([])
    }
  }
})

test('keyboard navigation, focus-visible outline, and dialog Escape focus restoration', async ({ page }) => {
  await page.goto('./')
  await expect(button(page, 'Service limits')).toHaveAttribute('aria-current', 'page')

  const releasesTab = button(page, 'Releases')
  await button(page, 'Service limits').focus()
  await page.keyboard.press('Tab')
  await expect(releasesTab).toBeFocused()
  await page.keyboard.press('Shift+Tab')
  await expect(button(page, 'Service limits')).toBeFocused()
  await page.keyboard.press('Tab')
  await expect(releasesTab).toBeFocused()

  const focusStyle = await releasesTab.evaluate((el) => {
    const style = window.getComputedStyle(el)
    return {
      matchesFocusVisible: el.matches(':focus-visible'),
      outlineStyle: style.outlineStyle,
      outlineWidth: parseFloat(style.outlineWidth),
    }
  })
  expect(focusStyle.matchesFocusVisible).toBe(true)
  expect(focusStyle.outlineStyle).not.toBe('none')
  expect(focusStyle.outlineWidth).toBeGreaterThanOrEqual(2)

  await page.keyboard.press('Enter')
  await expect(releasesTab).toHaveAttribute('aria-current', 'page')
  await expect(page.getByRole('heading', { level: 1, name: 'Releases' })).toBeVisible()

  await button(page, 'Service limits').focus()
  await page.keyboard.press('Enter')
  await expect(button(page, 'Service limits')).toHaveAttribute('aria-current', 'page')

  const opener = button(page, 'Edit Live traffic')
  await opener.focus()
  await expect(opener).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('dialog')).toBeVisible()

  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(opener).toBeFocused()
})

test('428 MFA gate blocks console and shows Second factor required', async ({ page }) => {
  await page.route('**/v1/admin/snapshot', (route) =>
    route.fulfill({ status: 428, contentType: 'application/json', body: JSON.stringify({ error: 'mfa_required' }) }),
  )
  await page.goto('./')
  await expect(page.getByRole('heading', { name: 'Second factor required' })).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await expect(page.getByRole('table')).toHaveCount(0)
})

test('privacy sentinels never leak on error/schema failure and CSRF/origin boundaries hold', async ({ page }) => {
  const sentinels = ['SENTINEL_EMAIL_ops@private.test', 'SENTINEL_TOKEN_sk_live_999']
  const consoleMessages: string[] = []
  const pageErrors: string[] = []
  const requests: Array<{ url: string; method: string; headers: Record<string, string> }> = []

  page.on('console', (msg) => consoleMessages.push(msg.text()))
  page.on('pageerror', (err) => pageErrors.push(err.message))
  page.on('request', (req) => {
    requests.push({ url: req.url(), method: req.method(), headers: req.headers() })
  })

  async function assertNoSentinelLeak() {
    const state = await page.evaluate(() => ({
      href: window.location.href,
      hash: window.location.hash,
      text: document.documentElement.innerText,
      html: document.documentElement.innerHTML,
      local: JSON.stringify(Object.entries(localStorage)),
      session: JSON.stringify(Object.entries(sessionStorage)),
      cookies: document.cookie,
      referrerMeta: document.querySelector('meta[name="referrer"]')?.getAttribute('content') ?? '',
      robotsMeta: document.querySelector('meta[name="robots"]')?.getAttribute('content') ?? '',
    }))
    expect(state.referrerMeta).toBe('no-referrer')
    expect(state.robotsMeta).toBe('noindex,nofollow,noarchive')
    const combined = [
      state.href,
      state.hash,
      state.text,
      state.html,
      state.local,
      state.session,
      state.cookies,
      ...consoleMessages,
      ...pageErrors,
    ].join('\n')
    for (const sentinel of sentinels) {
      expect(combined).not.toContain(sentinel)
    }
  }

  // 1. 403 error body containing sentinels
  await page.route('**/v1/admin/snapshot', (route) =>
    route.fulfill({
      status: 403,
      contentType: 'application/json',
      body: JSON.stringify({ detail: sentinels.join(' ') }),
    }),
  )
  await page.goto('./')
  await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await assertNoSentinelLeak()
  await page.unroute('**/v1/admin/snapshot')

  // 2. 500 error body containing sentinels
  await page.route('**/v1/admin/snapshot', (route) =>
    route.fulfill({
      status: 500,
      contentType: 'text/plain',
      body: `internal error ${sentinels.join(' ')}`,
    }),
  )
  await page.goto('./')
  await expect(page.getByRole('heading', { name: 'Administration unavailable' })).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await assertNoSentinelLeak()
  await page.unroute('**/v1/admin/snapshot')

  // 3. Schema mismatch with extra sentinel fields
  const baseline = await (await page.request.get('/v1/admin/snapshot')).json()
  await page.route('**/v1/admin/snapshot', (route) =>
    route.fulfill({
      json: {
        ...baseline,
        leakedEmail: sentinels[0],
        leakedToken: sentinels[1],
      },
    }),
  )
  await page.goto('./')
  await expect(page.getByRole('heading', { name: 'Administration unavailable' })).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await assertNoSentinelLeak()
  await page.unroute('**/v1/admin/snapshot')

  // 4. Normal flow: zero third-party requests, CSRF only on POST header (never URL or GET)
  requests.length = 0
  await page.goto('./')
  await expect(button(page, 'Edit Live traffic')).toBeVisible()
  await button(page, 'Edit Live traffic').click()
  await page.getByLabel('Allowance (requests)').fill('300')
  await preview(page)

  const appOrigin = new URL(page.url()).origin
  let postCount = 0
  let getSnapshotCount = 0
  for (const req of requests) {
    const parsed = new URL(req.url)
    expect(parsed.origin).toBe(appOrigin)
    expect(req.url).not.toContain(baseline.csrf)
    if (parsed.pathname.startsWith('/v1/admin/')) {
      if (req.method === 'GET') {
        getSnapshotCount++
        expect(req.headers['x-csrf-token']).toBeUndefined()
      } else if (req.method === 'POST') {
        postCount++
        expect(req.headers['x-csrf-token']).toBeTruthy()
      }
    }
  }
  expect(getSnapshotCount).toBeGreaterThanOrEqual(1)
  expect(postCount).toBeGreaterThanOrEqual(1)
  expect(pageErrors).toEqual([])
})
