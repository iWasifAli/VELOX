import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

test('the staff form preserves its verified origin under the static host referrer policy', async ({ page }) => {
  const origin = 'https://staff.velox.test'
  const url = origin + '/v1/admin/login'
  const form = readFileSync('../../backend/src/admin/login.html', 'utf8')
  await page.route(url, async (route) => {
    if (route.request().method() === 'GET') {
      await route.fulfill({
        contentType: 'text/html',
        headers: { 'referrer-policy': 'no-referrer' },
        body: form.replace('{{token}}', 'test-csrf'),
      })
    } else await route.fulfill({ contentType: 'text/plain', body: 'Submitted' })
  })
  await page.goto(url)
  await page.getByLabel('Work email').fill('staff@example.test')
  await page.getByLabel('Password').fill('test-only')
  await page.getByLabel('Authenticator code').fill('123456')
  const request = page.waitForRequest((req) => req.method() === 'POST' && req.url() === url)
  await page.getByRole('button', { name: 'Verify and continue' }).click()
  const submit = await request
  expect(submit.headers().origin).toBe(origin)
  expect(submit.headers().referer).toBe(origin + '/')
  expect(submit.postDataJSON().csrf).toBe('test-csrf')
})
