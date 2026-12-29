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
