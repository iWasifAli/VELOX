import { expect, test as base, type Page, type Route } from '@playwright/test'
import { createHash } from 'node:crypto'
import { notice } from './releaseFixture'
import metadata from '../src/parked-preview.json' with { type: 'json' }
import { previewFor, previewNotice } from './previewFixture'
import { parkedSteps, publishedPreview } from './parkedSteps'
import { publicDownload } from './publicDownload'
import { parkedPreview } from '../src/parkedPreview'
import { limits } from './usageFixture'
import { settings } from './settingsFixture'
import QRCode from 'qrcode'
import { baseURL, fixture } from './environment'

const email = 'driver@example.test'
const secondEmail = 'other@example.test'
const accessToken = 'test-access-token'
const token = 'sample_panel_invitation_001'
const pair = '/v1/auth/pairing/' + token
const join = '/v1/passenger/invitations/' + token
const headers = {
  'access-control-allow-origin': baseURL,
  'access-control-allow-credentials': 'true',
}
const panel = () => ({ panelName: 'Test panel', expiresAt: new Date(Date.now() + 120000).toISOString() })

type MockServer = {
  calls: { path: string; method: string; bearer?: string; body?: unknown }[]
  inspect: () => ReturnType<typeof panel>
  rejectApproval: boolean
  rejectCode: boolean
}

async function mock(route: Route, server: MockServer, unexpected: string[]) {
  const request = route.request()
  const { origin, pathname: path } = new URL(request.url())
  if (origin === baseURL && path === '/api/stable') {
    expect(request.headers().authorization).toBeUndefined()
    expect(request.headers().cookie).toBeUndefined()
    return route.fulfill({ json: notice })
  }
  if (origin === baseURL) return route.continue()
  const method = request.method()
  const bearer = request.headers().authorization
  const body = request.postData() ? request.postDataJSON() : undefined
  server.calls.push({ path, method, bearer, body })
  const reply = (status: number, json?: unknown) => route.fulfill({ status, headers, json })

  if (origin === fixture.VITE_SUPABASE_URL && method === 'POST') {
    if (path === '/auth/v1/otp') return reply(200, {})
    if (path === '/auth/v1/verify') {
      if (server.rejectCode) return reply(403, { code: 'otp_expired', msg: 'Expired' })
      const other = body.email === secondEmail
      return reply(200, {
        access_token: other ? 'other-access' : accessToken,
        refresh_token: 'fixture-refresh',
        expires_in: 3600,
        token_type: 'bearer',
        user: other ? { id: 'other', email: secondEmail } : { id: settings.accountId, email },
      })
    }
    if (path === '/auth/v1/logout') return reply(204)
  }
  if (origin === fixture.VITE_API_ORIGIN) {
    if (path === join + '2' && method === 'GET') return reply(200, { ...panel(), panelName: 'Another panel' })
    if ((path === pair || path === join) && method === 'GET') return reply(200, server.inspect())
    if (path === pair + '/approve' && method === 'POST') return reply(server.rejectApproval ? 410 : 204)
    if (path === join + '/join' && method === 'POST') return reply(202, { requestId: '6ba7b811-9dad-41d1-80b4-00c04fd430c8' })
  }
  if (request.url() === notice.apkUrl && method === 'GET') {
    return route.fulfill({
      status: 200,
      headers: { 'content-disposition': 'attachment; filename="velox-1.2.3.apk"' },
      contentType: 'application/vnd.android.package-archive',
      body: 'test download only',
    })
  }
  unexpected.push(origin + path)
  return route.abort()
}

const test = base.extend<{ server: MockServer }>({
  server: [
    async ({ context }, use) => {
      const server = { calls: [], inspect: panel, rejectApproval: false, rejectCode: false }
      const unexpected: string[] = []
      await context.route('**/*', (route) => mock(route, server, unexpected))
      await use(server)
      expect(unexpected).toEqual([])
    },
    { auto: true },
  ],
})

async function requestCode(page: Page, signup = false, address = email) {
  await page.getByLabel('Email address').fill(address)
  await page.getByRole('button', { name: signup ? 'Sign up with email' : 'Send login code' }).click()
  await expect(page.getByRole('heading', { name: 'Check your email' })).toBeVisible()
}

async function verifyCode(page: Page, code = '123456') {
  await page.getByLabel('Verification code').fill(code)
  await page.getByRole('button', { name: 'Verify code' }).click()
}

for (const signup of [false, true]) {
  test(
    (signup ? 'signup' : 'login') + ' requires email verification and supports sign-out',
    async ({ page, server }) => {
      await page.goto(signup ? '/signup' : '/login')
      await requestCode(page, signup)
      expect(server.calls).toMatchObject([
        { path: '/auth/v1/otp', body: { email, create_user: signup } },
      ])
      await verifyCode(page)
      await expect(page).toHaveURL(baseURL + '/account')
      await expect(page.getByText(email, { exact: true })).toBeVisible()
      expect(server.calls[1]).toMatchObject({
        path: '/auth/v1/verify',
        body: { email, token: '123456', type: 'email' },
      })
      await page.getByRole('button', { name: 'Sign out' }).click()
      await expect(page).toHaveURL(baseURL + '/login')
      expect(server.calls.at(-1)).toMatchObject({
        path: '/auth/v1/logout',
        bearer: 'Bearer ' + accessToken,
      })
      await page.goto('/account')
      await expect(page).toHaveURL(baseURL + '/login')
    },
  )
}

test('a rejected email code keeps the account locked and allows retry', async ({ page, server }) => {
  server.rejectCode = true
  await page.goto('/login')
  await requestCode(page)
  await verifyCode(page, '000000')
  await expect(page.getByRole('alert')).toContainText('rejected or has expired')
  await expect(page).toHaveURL(baseURL + '/login')
  server.rejectCode = false
  await verifyCode(page)
  await expect(page).toHaveURL(baseURL + '/account')
})

test('visitors can find the working map handoff and restart approval', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('button', { name: /Offline maps/i }).click()
  const maps = page.getByRole('dialog')
  await expect(maps).toContainText('No offline regions are approved yet')
  await expect(maps).toContainText('Settings → Map app')
  await page.goto('/download')
  await page.getByText('How do updates work?').click()
  const guide = page.locator('details[open]')
  await expect(guide).toContainText('Settings → App updates')
  await expect(guide).toContainText('approve the restart')
  await expect(guide).toContainText('Install verified update')
})

test('a published APK exposes matching metadata and an account-free download', async ({
  page,
  server,
}) => {
  await page.setViewportSize({ width: 320, height: 640 })
  await page.goto('/')
  await expect(page.getByText('Version 1.2.3', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: 'Download APK', exact: true }).first().click()
  const link = page.getByRole('link', { name: 'Download APK · v1.2.3' })
  await expect(link).toHaveAttribute('href', notice.apkUrl)
  await expect(page.getByText(notice.apkSha256, { exact: true })).toBeVisible()
  await expect(page.getByText(notice.signerSha256, { exact: true })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Release notes' })).toHaveAttribute('href', notice.releaseNotesUrl)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  const [download] = await Promise.all([page.waitForEvent('download'), link.click()])
  expect(download.suggestedFilename()).toBe('velox-1.2.3.apk')
  expect(await download.failure()).toBeNull()
  expect(server.calls).toEqual([
    { method: 'GET', path: new URL(notice.apkUrl).pathname, bearer: undefined, body: undefined },
  ])
})

// Vite resolves the bundled manifest as a module. No server or APK is contacted.
async function previewManifest(page: Page, value: unknown) {
  await page.route('**/src/parked-preview.json*', route => route.fulfill({
    contentType: 'application/javascript', body: 'export default ' + JSON.stringify(value),
  }))
}

test('the production check rejects a stale offer and damaged APKs, and follows stable priority', async ({ page }) => {
  const body = 'fixture APK'
  const sha = createHash('sha256').update(body).digest('hex')
  const preview = { ...previewFor('0.1.0-alpha.6'), sizeBytes: body.length, sha256: sha }
  await previewManifest(page, preview)
  let response: unknown = { preview: previewFor('0.1.0-alpha.5') }
  await page.route(baseURL + '/api/stable', route => route.fulfill({ json: response }))
  let bytes = body
  let downloads = 0
  await page.route('**/*.apk', route => {
    downloads++
    const filename = new URL(route.request().url()).pathname.split('/').pop()
    return route.fulfill({
      headers: { 'content-disposition': 'attachment; filename="' + filename + '"' },
      contentType: 'application/vnd.android.package-archive', body: bytes,
    })
  })
  const check = async () => {
    const download = await publicDownload(page, baseURL + '/download', preview, true)
    await download!()
  }
  await expect(check()).rejects.toThrow(/reviewed preview/)
  expect(downloads).toBe(0)
  response = { preview }
  await check()
  bytes = body.slice(1)
  await expect(check()).rejects.toThrow(/APK size/)
  bytes = body.toUpperCase()
  await expect(check()).rejects.toThrow(/APK checksum/)
  bytes = body
  response = { ...notice, apkSha256: sha, apkSizeBytes: body.length }
  await check()
  expect(downloads).toBe(4)
})

test('a panel without Array.at can navigate from Home to the verified preview', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  await page.setViewportSize({ width: 1280, height: 720 })
  await page.addInitScript(() => { Reflect.deleteProperty(Array.prototype, 'at') })
  const preview = previewFor('0.1.0-alpha.6')
  await previewManifest(page, preview)
  await page.route(baseURL + '/api/stable', route => route.fulfill({ json: { preview } }))
  const download = await parkedSteps(page, parkedPreview(preview)!)
  await page.goto('/')
  const themes = page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Themes' })
  await themes.click()
  await expect(themes).toHaveAttribute('aria-current', 'location')
  await page.getByRole('link', { name: 'Download APK', exact: true }).first().click()
  await download()
  expect(errors).toEqual([])
})

test('parked evaluation is opt-in and yields to stable or failed verification', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 })
  if (!publishedPreview) await previewManifest(page, previewNotice)
  const preview = publishedPreview ?? parkedPreview(previewNotice)!
  const checkDownload = await parkedSteps(page, preview)
  const reviewed = publishedPreview ? metadata : previewNotice
  let approved: unknown = reviewed
  let status: 'pending' | 'stable' | 'failure' = 'pending'
  await page.route(baseURL + '/api/stable', route => {
    if (status === 'failure') return route.fulfill({ status: 503 })
    if (status === 'stable') return route.fulfill({ json: notice })
    return route.fulfill({ json: { preview: approved } })
  })
  await page.goto('/')
  await expect(page.locator('.meta')).toContainText('Android 10+')
  await expect(page.locator('.meta')).toContainText('v' + preview.name)
  await expect(page.locator('.meta')).toContainText('Parked only')
  await page.getByRole('link', { name: 'Download APK', exact: true }).first().click()
  const link = page.locator('a[download]')
  await checkDownload()
  for (const replacement of [{ ...reviewed, sha256: 'c'.repeat(64) }, null]) {
    approved = replacement
    await page.evaluate(() => window.dispatchEvent(new Event('online')))
    await expect(page.getByText('Release could not be verified')).toBeVisible()
    await expect(link).toHaveCount(0)
  }
  status = 'stable'
  await page.reload()
  await expect(link).toHaveAttribute('href', notice.apkUrl)
  await expect(page.getByText('Parked use only')).toHaveCount(0)
  status = 'failure'
  await page.reload()
  await expect(page.getByText('Release could not be verified')).toBeVisible()
  await expect(link).toHaveCount(0)
  await expect(page.getByText('How do updates work?')).toHaveCount(0)
})

test('check a saved APK locally across a file picker focus change and discard stale results', async ({ page }) => {
  const bytes = Buffer.alloc(1_048_581, 0xab)
  const preview = { ...previewFor('0.1.0-alpha.5'), sizeBytes: bytes.length,
    sha256: createHash('sha256').update(bytes).digest('hex') }
  await previewManifest(page, preview)
  let response: unknown = { preview }
  await page.route(baseURL + '/api/stable', route => route.fulfill({ json: response }))
  await page.setViewportSize({ width: 320, height: 640 })
  await page.goto('/download')
  const choose = page.getByRole('button', { name: 'Check downloaded APK' })
  const outcome = page.getByRole('status', { name: 'File check' })
  const open = async () => {
    const picker = page.waitForEvent('filechooser', { timeout: 5000 })
    await choose.click({ timeout: 3000 })
    return picker
  }
  const file = (buffer: Buffer) => ({ name: 'private-test.apk', mimeType: 'application/octet-stream', buffer })
  await expect(choose).toBeVisible({ timeout: 15_000 })
  const requests: string[] = []
  page.on('request', r => {
    if (['fetch', 'xhr', 'ping'].includes(r.resourceType())) requests.push(r.url())
  })
  await (await open()).setFiles(file(Buffer.from('<html>download error</html>')))
  await expect(outcome).toContainText('Wrong file size')
  await (await open()).setFiles(file(Buffer.alloc(bytes.length)))
  await expect(outcome).toContainText('Checksum mismatch')
  expect(requests).toEqual([])
  const picker = await open()
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
  await expect(choose).toBeVisible()
  await picker.setFiles(file(bytes))
  await expect(outcome).toContainText('matches v0.1.0-alpha.5')
  await expect(page.locator('body')).not.toContainText('private-test.apk')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(requests).toEqual([baseURL + '/api/stable'])
  response = notice
  await page.evaluate(() => window.dispatchEvent(new Event('online')))
  await expect(page.getByRole('link', { name: 'Download APK · v1.2.3' })).toBeVisible()
  await expect(outcome).not.toContainText('matches')
  await (await open()).setFiles(file(bytes))
  await expect(outcome).toContainText('Wrong file size')
})

test('an optional local panel check blocks incompatible previews across rechecks and leaves stable alone', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 })
  const preview = previewFor('0.1.0-alpha.5')
  await previewManifest(page, preview)
  let response: unknown = { preview }
  await page.route(baseURL + '/api/stable', route => route.fulfill({ json: response }))
  await page.goto('/download')
  const link = page.locator('a[download]')
  const status = page.getByRole('status', { name: 'Panel compatibility' })
  await expect(status).toContainText('Compatibility unknown')
  await expect(link).toHaveAttribute('href', preview.url)
  const requests: string[] = []
  page.on('request', request => {
    if (['fetch', 'xhr', 'ping'].includes(request.resourceType())) requests.push(request.url())
  })
  await page.locator('summary').press('Enter')
  await page.keyboard.press('Tab')
  const api = page.getByLabel('Android API level')
  await expect(api).toBeFocused()
  await api.fill('29')
  await api.press('Tab')
  const abis = page.getByLabel('Supported ABIs')
  await expect(abis).toBeFocused()
  await abis.fill('ABI_SENTINEL_TS7')
  await expect(status).toContainText('Compatibility unknown')
  expect(await page.evaluate(() => JSON.stringify([location.href, localStorage, sessionStorage])))
    .not.toContain('ABI_SENTINEL_TS7')
  await abis.fill('armeabi-v7a,armeabi')
  await expect(status).toContainText('Incompatible with this APK')
  await expect(status).toContainText('ARMv7 only')
  await expect(link).toHaveCount(0)
  await expect(page.getByText(/before uninstalling/)).toHaveCount(0)
  await expect(page.getByText(preview.sha256, { exact: true })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(requests).toEqual([])

  await page.context().setOffline(true)
  await expect(page.getByText('You’re offline')).toBeVisible()
  await page.context().setOffline(false)
  await expect(status).toContainText('Incompatible with this APK')
  await expect(link).toHaveCount(0)
  await page.locator('summary').press('Enter')
  await abis.fill('arm64-v8a, armeabi-v7a')
  await expect(status).toContainText('API and ABI match')
  await expect(link).toHaveAttribute('href', preview.url)
  await api.fill('28')
  await expect(status).toContainText('API 29')
  await expect(link).toHaveCount(0)
  response = notice
  await page.evaluate(() => window.dispatchEvent(new Event('online')))
  await expect(link).toHaveAttribute('href', notice.apkUrl)
  await expect(status).toHaveCount(0)
})

test('a multi-ABI preview warns ARMv7 panels about NEON without claiming hardware support', async ({ page }) => {
  const preview = previewFor('0.1.0-alpha.6')
  await previewManifest(page, preview)
  await page.route(baseURL + '/api/stable', route => route.fulfill({ json: { preview } }))
  await page.goto('/download')
  await expect(page.getByText('ARM or x86', { exact: true })).toBeVisible()
  await page.locator('summary').click()
  await page.getByLabel('Android API level').fill('29')
  await page.getByLabel('Supported ABIs').fill('unknown,arm64-v8a')
  await expect(page.getByRole('status', { name: 'Panel compatibility' })).toContainText('Compatibility unknown')
  await expect(page.locator('a[download]')).toHaveAttribute('href', preview.url)
  await page.getByLabel('Supported ABIs').fill('armeabi-v7a,armeabi')
  await expect(page.getByRole('status', { name: 'Panel compatibility' })).toContainText('Check NEON support')
  await expect(page.locator('a[download]')).toHaveAttribute('href', preview.url)
  await expect(page.getByText(/New signing certificate from alpha.2/)).toBeVisible()
})

test('stable release excludes unavailable offers and rechecks on connectivity changes', async ({ page }) => {
  await previewManifest(page, {})
  let calls = 0
  await page.route(baseURL + '/api/stable', route => {
    switch (++calls) {
      case 1: return route.fulfill({ json: { preview: null } })
      case 2: return route.fulfill({ json: { ...notice, apkUrl: 'https://foreign.example.test/velox.apk' } })
      case 3: return route.fulfill({ status: 503 })
      default: return route.fulfill({ json: notice })
    }
  })
  await page.goto('/download')
  await expect(page.getByText('Public release pending')).toBeVisible()
  const link = page.locator('a[download]')
  await expect(link).toHaveCount(0)
  await page.reload()
  await expect(page.getByText('Release could not be verified')).toBeVisible()
  await expect(link).toHaveCount(0)
  const retry = page.getByRole('button', { name: 'Check again' })
  await retry.click()
  await expect.poll(() => calls).toBe(3)
  await expect(retry).toBeVisible()
  await expect(link).toHaveCount(0)
  await retry.click()
  await expect(link).toHaveAttribute('href', notice.apkUrl)
  await page.context().setOffline(true)
  await expect(page.getByText('You’re offline')).toBeVisible()
  await expect(link).toHaveCount(0)
  await expect(page.getByText(notice.apkSha256, { exact: true })).toHaveCount(0)
  await page.context().setOffline(false)
  await expect(link).toHaveAttribute('href', notice.apkUrl)
  expect(calls).toBe(5)
})

test('a panel link survives login and requires explicit approval for the named panel', async ({
  page,
  server,
}) => {
  await page.goto('/scan#pair=' + token)
  await expect(page.getByRole('link', { name: 'Log in to review' })).toBeVisible()
  await expect(page).toHaveURL(baseURL + '/scan')
  expect(server.calls).toHaveLength(0)
  await page.getByRole('link', { name: 'Log in to review' }).click()
  await requestCode(page)
  await verifyCode(page)
  await expect(page.getByRole('heading', { name: 'Test panel' })).toBeVisible()
  expect(server.calls.slice(2)).toEqual([
    { path: pair, method: 'GET', bearer: 'Bearer ' + accessToken, body: undefined },
  ])
  await page.getByRole('button', { name: 'Approve sign-in' }).click()
  await expect(page.getByText(/Panel sign-in approved/)).toBeVisible()
  expect(server.calls.at(-1)).toMatchObject({
    path: pair + '/approve',
    method: 'POST',
    bearer: 'Bearer ' + accessToken,
  })
  await page.reload()
  await expect(page.getByRole('button', { name: 'Start camera' })).toBeVisible()
  expect(server.calls).toHaveLength(4)
})

test('the server can revoke a pairing between inspection and confirmation', async ({ page, server }) => {
  const accountVisits: string[] = []
  page.on('framenavigated', (frame) => {
    if (frame === page.mainFrame() && frame.url() === baseURL + '/account') accountVisits.push(frame.url())
  })
  server.rejectApproval = true
  await page.goto('/login')
  await requestCode(page)
  await verifyCode(page)
  await expect(page.getByRole('heading', { name: 'Your account' })).toBeVisible()
  await page.goto('/scan#pair=' + token)
  expect(accountVisits).toHaveLength(1)
  await page.getByRole('button', { name: 'Approve sign-in' }).click()
  await expect(page.getByRole('alert')).toContainText('expired or has already been used')
  await expect(page.getByText(/Panel sign-in approved/)).toHaveCount(0)
})

test('a passenger QR image is decoded locally and requests admission without an account', async ({
  page,
  server,
}) => {
  await page.goto('/scan')
  const buffer = await QRCode.toBuffer(baseURL + '/scan#join=' + token)
  await page.getByLabel('QR image').setInputFiles({ name: 'invite.png', mimeType: 'image/png', buffer })
  await expect(page.getByRole('heading', { name: 'Test panel' })).toBeVisible()
  expect(server.calls).toEqual([{ method: 'GET', path: join, bearer: undefined, body: undefined }])
  await page.getByRole('button', { name: 'Request to join' }).click()
  await expect(page.getByText(/Waiting for the driver/)).toBeVisible()
  await expect(page.getByRole('link', { name: 'Open music session' })).toHaveAttribute(
    'href', '/passenger/#request=6ba7b811-9dad-41d1-80b4-00c04fd430c8',
  )
  expect(server.calls[1]).toEqual({
    method: 'POST',
    path: join + '/join',
    bearer: undefined,
    body: undefined,
  })
})

test('camera denial allows pasting a link and rejects foreign or ambiguous codes locally', async ({
  page,
  server,
}) => {
  await page.addInitScript(() => {
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', {
      value: () => Promise.reject(new DOMException('Denied', 'NotAllowedError')),
    })
  })
  await page.goto('/scan')
  await page.getByRole('button', { name: 'Start camera' }).click()
  await expect(page.getByRole('alert')).toContainText('Camera unavailable')
  await page.getByRole('button', { name: 'Paste link' }).click()
  for (const url of [
    'https://other.test/scan#pair=' + token,
    baseURL + '/scan#join=' + token + '&pair=' + token,
  ]) {
    await page.getByLabel('VELOX invitation link').fill(url)
    await page.getByRole('button', { name: 'Review code' }).click()
    await expect(page.getByRole('alert')).toContainText('valid VELOX code')
    await expect(page).toHaveURL(baseURL + '/scan')
  }
  expect(server.calls).toHaveLength(0)
  server.inspect = () => ({ panelName: 'Old panel', expiresAt: '2020-01-01T00:00:00Z' })
  await page.getByLabel('VELOX invitation link').fill(baseURL + '/scan#join=' + token)
  await page.getByRole('button', { name: 'Review code' }).click()
  await expect(page.getByRole('alert')).toContainText('expired or has already been used')
  await expect(page.getByRole('button', { name: 'Request to join' })).toHaveCount(0)
  expect(server.calls).toHaveLength(1)
})

test('camera capture is opt-in, stops on decode and keeps passenger requests separate from a signed-in driver', async ({
  page,
  server,
}) => {
  await page.goto('/login')
  await requestCode(page)
  await verifyCode(page)
  await expect(page).toHaveURL(baseURL + '/account')

  // Feed real QR pixels through a local video track, without camera hardware.
  const image = await QRCode.toDataURL(baseURL + '/scan#join=' + token)
  await page.evaluate(async (uri) => {
    const qr = new Image()
    qr.src = uri
    await qr.decode()
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', {
      value: async () => {
        const canvas = document.createElement('canvas')
        canvas.width = qr.naturalWidth
        canvas.height = qr.naturalHeight
        const feed = canvas.captureStream(10)
        const track = feed.getVideoTracks()[0]
        Object.defineProperty(window, 'fixtureTrack', { get: () => track.readyState })
        canvas.getContext('2d')!.drawImage(qr, 0, 0)
        return feed
      },
    })
  }, image)
  // A single-page navigation retains the camera fixture and the verified session.
  await page.getByRole('main').getByRole('link', { name: 'Scan QR code' }).click()
  await expect(page.getByRole('heading', { name: 'Scan QR code' })).toBeVisible()
  expect(await page.evaluate(() => Reflect.get(window, 'fixtureTrack'))).toBeUndefined()
  await page.getByRole('button', { name: 'Start camera' }).click()
  await expect(page.getByRole('heading', { name: 'Test panel' })).toBeVisible()
  expect(await page.evaluate(() => Reflect.get(window, 'fixtureTrack'))).toBe('ended')
  await page.getByRole('button', { name: 'Request to join' }).click()
  await expect(page.getByText(/Waiting for the driver/)).toBeVisible()
  expect(server.calls.slice(2)).toEqual([
    { method: 'GET', path: join, bearer: undefined, body: undefined },
    { method: 'POST', path: join + '/join', bearer: undefined, body: undefined },
  ])
})


test('independent tabs never swap driver identities or sign each other out', async ({ page, context, server }) => {
  const other = await context.newPage()
  for (const [tab, address] of [[page, email], [other, secondEmail]] as const) {
    await tab.goto('/login')
    await requestCode(tab, false, address)
    await verifyCode(tab)
    await expect(tab.getByText(address, { exact: true })).toBeVisible()
  }
  await page.bringToFront()
  await expect(page.getByText(email, { exact: true })).toBeVisible()
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL(baseURL + '/login')
  expect(server.calls.at(-1)).toMatchObject({ path: '/auth/v1/logout', bearer: 'Bearer ' + accessToken })
  await expect(other.getByText(secondEmail, { exact: true })).toBeVisible()
  await other.reload()
  await expect(other.getByText(secondEmail, { exact: true })).toBeVisible()
})

test('a replacement QR fragment clears previous approval and inspects the new panel', async ({ page, server }) => {
  await page.goto('/scan#join=' + token)
  await expect(page.getByRole('heading', { name: 'Test panel' })).toBeVisible()
  await page.getByRole('button', { name: 'Request to join' }).click()
  await expect(page.getByText(/Waiting for the driver/)).toBeVisible()
  await page.goto('/scan#join=' + token + '2')
  await expect(page.getByRole('heading', { name: 'Another panel' })).toBeVisible()
  await expect(page).toHaveURL(baseURL + '/scan')
  await expect(page.getByText(/Waiting for the driver/)).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Request to join' })).toBeVisible()
  expect(server.calls.at(-1)).toMatchObject({ path: join + '2', method: 'GET' })
})

const devices = fixture.VITE_API_ORIGIN + '/v1/devices'
const firstPanel = {
  deviceId: '0156da5d-90bc-4119-9c01-a7ff5e52ffed',
  panelName: 'Family car',
  expiresAt: '2099-02-03T12:34:56.123456Z',
}
const secondPanel = { ...firstPanel, deviceId: 'b9584e92-3fb2-4ad2-b59b-b9f26d73b987' }

async function openPanels(page: Page) {
  await page.goto('/account')
  await requestCode(page)
  await verifyCode(page)
  await expect(page.getByRole('button', { name: 'Linked panels' })).toBeVisible()
  await page.getByRole('button', { name: 'Linked panels' }).click()
}

test('linked panels distinguish duplicate names and revoke only the confirmed panel', async ({
  page,
  context,
  server,
}) => {
  await page.setViewportSize({ width: 375, height: 667 })
  await context.addCookies([{ name: 'guest', value: 'unrelated', url: fixture.VITE_API_ORIGIN }])
  let linked = [firstPanel, secondPanel]
  const calls: string[] = []
  await page.route(devices + '**', async (route) => {
    const request = route.request()
    expect(request.headers().authorization).toBe('Bearer ' + accessToken)
    expect(await request.headerValue('cookie')).toBeNull()
    calls.push(request.method() + ' ' + request.url())
    if (request.method() === 'GET') return route.fulfill({ headers, json: { devices: linked } })
    linked = [firstPanel]
    await route.fulfill({ status: 204, headers })
  })
  await openPanels(page)
  expect(server.calls).toHaveLength(2)
  await expect(page.getByRole('time')).toHaveCount(2)
  const revoke = page.getByRole('button', { name: 'Revoke Family car · 6d73b987' })
  await revoke.click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('Family car · 6d73b987')
  await expect(dialog).toContainText('offline copies')
  expect(await dialog.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true)
  await expect(dialog.getByRole('button', { name: 'Cancel' })).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(revoke).toBeFocused()
  expect(calls).toEqual(['GET ' + devices])
  await page.setViewportSize({ width: 800, height: 480 })
  await revoke.click()
  await dialog.getByRole('button', { name: 'Revoke access' }).click()
  await expect(page.getByRole('status')).toContainText('Access revoked')
  await expect(revoke).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Refresh panels' })).toBeFocused()
  await expect(page.getByText('Family car · 5e52ffed')).toBeVisible()
  await page.getByRole('button', { name: 'Refresh panels' }).click()
  await expect(page.getByRole('button', { name: 'Refresh panels' })).toBeEnabled()
  await expect(page.getByText('Family car · 5e52ffed')).toBeVisible()
  expect(calls).toEqual([
    'GET ' + devices,
    'DELETE ' + devices + '/' + secondPanel.deviceId,
    'GET ' + devices,
  ])
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL(baseURL + '/login')
  await expect(page.getByRole('button', { name: 'Send login code' })).toBeVisible()
  await page.goto('/account')
  await expect(page).toHaveURL(baseURL + '/login')
  await expect(page.getByText(/Family car/)).toHaveCount(0)
})

test('linked panels reject invalid responses and refresh after an uncertain revocation', async ({
  page,
}) => {
  let attempt = 0
  await page.route(devices, (route) => {
    attempt += 1
    const devices =
      attempt === 1
        ? [{ ...firstPanel, deviceId: '../another/path' }]
        : attempt === 2
          ? [firstPanel]
          : []
    return route.fulfill({ headers, json: { devices } })
  })
  await page.route(devices + '/*', (route) => route.fulfill({ status: 200, headers }))
  await openPanels(page)
  await expect(page.getByRole('alert')).toContainText('load')
  await expect(page.getByRole('button', { name: /Revoke/ })).toHaveCount(0)
  const refresh = page.getByRole('button', { name: 'Refresh panels' })
  await refresh.click()
  await page.getByRole('button', { name: /Revoke Family car/ }).click()
  await page.getByRole('button', { name: 'Revoke access' }).click()
  await expect(page.getByRole('alert')).toContainText('confirm')
  await expect(page.getByText(/Access revoked/)).toHaveCount(0)
  await expect(page.getByRole('button', { name: /Revoke/ })).toHaveCount(0)
  await refresh.click()
  await expect(page.getByText('No linked panels.')).toBeVisible()
})

test('linked panels refuse a pending confirmation when the browser session changes', async ({
  page,
}) => {
  const calls: string[] = []
  await page.route(devices + '**', (route) => {
    calls.push(route.request().method())
    return route.fulfill({ headers, json: { devices: [firstPanel] } })
  })
  await openPanels(page)
  await page.getByRole('button', { name: /Revoke Family car/ }).click()
  await page.evaluate(() => {
    const session = JSON.parse(sessionStorage.getItem('velox.session')!)
    session.access_token = 'other-access'
    session.user.id = 'other'
    sessionStorage.setItem('velox.session', JSON.stringify(session))
  })
  await page.getByRole('button', { name: 'Revoke access' }).click()
  await expect(page.getByRole('alert')).toContainText('sign in again')
  await expect(page.getByText(/Family car/)).toHaveCount(0)
  expect(calls).toEqual(['GET'])
})

test('linked panels discard a delayed lookup after sign-out', async ({ page }) => {
  await page.route(devices, async (route) => {
    await page.evaluate(() => sessionStorage.removeItem('velox.session'))
    await route.fulfill({ headers, json: { devices: [firstPanel] } })
  })
  await openPanels(page)
  await expect(page.getByRole('alert')).toContainText('sign in again')
  await expect(page.getByText(/Family car/)).toHaveCount(0)
})

test('linked panels handle a panel already revoked from a second device', async ({ page }) => {
  await page.route(devices, (route) => route.fulfill({ headers, json: { devices: [firstPanel] } }))
  await page.route(devices + '/*', (route) => route.fulfill({ status: 410, headers }))
  await openPanels(page)
  await page.getByRole('button', { name: /Revoke Family car/ }).click()
  await page.getByRole('button', { name: 'Revoke access' }).click()
  await expect(page.getByRole('alert')).toContainText('no longer available')
  await expect(page.getByText(/Access revoked/)).toHaveCount(0)
  await expect(page.getByRole('button', { name: /Revoke/ })).toHaveCount(0)
})

const account = fixture.VITE_API_ORIGIN + '/v1/account'

async function privacy(page: Page) {
  await page.goto('/account')
  await requestCode(page)
  await verifyCode(page)
  await page.getByRole('button', { name: 'Privacy and data' }).click()
}

test('privacy download includes every section and never saves bearer credentials', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  const sections = ['panels', 'passengerSessions', 'usage', 'overrides', 'permissions', 'backups']
  let count = 0
  await page.route(account + '/export', async (route) => {
    const request = route.request()
    expect(request.headers().authorization).toBe('Bearer ' + accessToken)
    expect(request.method()).toBe('POST')
    expect(request.postDataJSON()).toEqual(count ? { section: sections[count], offset: 0, revision: 9 } : {})
    const section = sections[count++]
    const next = count === sections.length ? null : { section: sections[count], offset: 0, revision: 9 }
    await route.fulfill({ headers, json: {
      accountId: settings.accountId, email, section, entries: [{ record: count }], next,
    } })
  })
  await privacy(page)
  const [download] = await Promise.all([
    page.waitForEvent('download'),
    page.getByRole('button', { name: 'Download my data' }).click(),
  ])
  expect(download.suggestedFilename()).toBe('velox-account.json')
  const { readFile } = await import('node:fs/promises')
  const data = await readFile(await download.path(), 'utf8')
  expect(data).not.toContain(accessToken)
  expect(data).not.toContain('fixture-refresh')
  expect(JSON.parse(data).pages.map((entry: { section: string }) => entry.section)).toEqual(sections)
  expect(count).toBe(sections.length)
})

test('an interrupted or foreign export never creates a partial download', async ({ page }) => {
  let downloads = 0
  page.on('download', () => downloads++)
  let first = true
  await page.route(account + '/export', async (route) => {
    if (first) {
      first = false
      return route.fulfill({ status: 409, headers })
    }
    return route.fulfill({ headers, json: {
      accountId: 'another-driver', email, section: 'panels', entries: [], next: null,
    } })
  })
  await privacy(page)
  const download = page.getByRole('button', { name: 'Download my data' })
  await download.click()
  await expect(page.getByRole('alert')).toContainText('backups changed')
  await download.click()
  await expect(page.getByRole('alert')).toContainText('could not finish')
  expect(downloads).toBe(0)
})

test('account deletion needs exact confirmation and clears the tab only after acceptance', async ({ page }) => {
  await observeAuth(page)
  const logouts: { scope: string | null; bearer: string; key: string }[] = []
  page.on('request', request => {
    const url = new URL(request.url())
    if (url.pathname === '/auth/v1/logout') logouts.push({
      scope: url.searchParams.get('scope'), bearer: request.headers().authorization, key: request.headers().apikey,
    })
  })
  let requests = 0
  await page.setViewportSize({ width: 375, height: 667 })
  await page.route(account, async (route) => {
    const request = route.request()
    expect(request.headers().authorization).toBe('Bearer ' + accessToken)
    expect(request.method()).toBe('DELETE')
    expect(request.postDataJSON()).toEqual({ confirmation: 'DELETE' })
    requests++
    if (requests === 2) {
      await rotate(page)
      // Simulate replacement of the stored owner before the DELETE is acknowledged,
      // without notifying the current session subscriber.
      await page.evaluate(() => {
        const next = JSON.parse(sessionStorage.getItem('velox.session')!)
        next.user.id = 'other'
        next.access_token = 'other-access'
        sessionStorage.setItem('velox.session', JSON.stringify(next))
      })
    }
    await route.fulfill({ status: requests === 1 ? 403 : 202, headers })
  })
  await privacy(page)
  const start = page.getByRole('button', { name: 'Delete account', exact: true })
  await start.click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('offline copies')
  expect(await dialog.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true)
  const confirm = dialog.getByRole('button', { name: 'Permanently delete account' })
  const word = dialog.getByLabel('Type DELETE to confirm')
  await word.fill('delete')
  await expect(confirm).toBeDisabled()
  await word.fill('DELETE')
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  expect(requests).toBe(0)
  await page.setViewportSize({ width: 800, height: 480 })
  await start.click()
  await expect(word).toHaveValue('')
  await word.fill('DELETE')
  await confirm.click()
  await expect(dialog.getByRole('alert')).toContainText('fresh email code')
  await expect(confirm).toBeDisabled()
  expect(requests).toBe(1)
  expect(await page.evaluate(() => sessionStorage.getItem('velox.session'))).toBeTruthy()
  await word.fill('DELETE')
  await confirm.click()
  await expect(page).toHaveURL(baseURL + '/login')
  // A document redirect can reach /login before the lazy account screen finishes loading.
  await page.getByLabel('Email address').waitFor()
  await expect(page.getByRole('status')).toContainText('Deletion requested')
  expect(await page.evaluate(() => sessionStorage.getItem('velox.session'))).toBeNull()
  expect(requests).toBe(2)
  expect(logouts).toEqual([{
    scope: 'global', bearer: 'Bearer ' + accessToken, key: fixture.VITE_SUPABASE_PUBLISHABLE_KEY,
  }])
})

const settingsUrl = account + '/settings'
const dockLabels = ['Home', 'Voice', 'Maps', 'Quieter', 'Louder', 'Mute', 'Play', 'Next']
async function openSettings(page: Page) {
  await page.goto('/account')
  const toggle = page.getByRole('button', { name: 'Cockpit settings' })
  // The account route loads after the shell. Wait for the signed-out form before checking access.
  await page.getByLabel('Email address').waitFor()
  await expect(toggle).toHaveCount(0)
  await requestCode(page)
  await verifyCode(page)
  await expect(toggle).toHaveAttribute('aria-expanded', 'false')
  await toggle.press('Enter')
  return page.getByRole('region', { name: 'Cockpit settings' })
}

test('cockpit settings show retained copies, permissions, conflicts and dock order on small screens', async ({ page }) => {
  await page.route(settingsUrl, route => {
    expect(route.request().method()).toBe('GET')
    expect(route.request().headers().authorization).toBe('Bearer ' + accessToken)
    expect(route.request().headers().cookie).toBeUndefined()
    return route.fulfill({ headers, json: settings })
  })
  await page.setViewportSize({ width: 320, height: 568 })
  const area = await openSettings(page)
  const appearance = area.getByRole('group', { name: 'Appearance' })
  const controls = area.getByRole('group', { name: 'Driving controls' })
  for (const text of ['No panels enabled', 'Revision ' + settings.appearance.revision, 'Elegant',
    'Night mode', '85% brightness', 'Competing version 1', 'Sport', 'Competing version 2', 'Deleted'])
    await expect(appearance).toContainText(text)
  for (const text of ['2 panels enabled', 'Miles', 'Right-hand drive'])
    await expect(controls).toContainText(text)
  await expect(controls.getByRole('listitem')).toHaveText(dockLabels)
  await expect(area).toContainText('Restore on this panel')
  await expect(area).toContainText('Receive future changes automatically')
  await expect(appearance.getByRole('button')).toHaveCount(0)
  await expect(controls.getByRole('button', { name: 'Edit driving controls' })).toBeEnabled()
  for (const size of [{ width: 320, height: 568 }, { width: 640, height: 320 }]) {
    await page.setViewportSize(size)
    await expect(area.getByRole('button', { name: 'Refresh settings' })).toBeEnabled()
    expect(await area.evaluate(el => el.scrollWidth <= el.clientWidth &&
      document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
})

test('cockpit settings refresh while open, distinguish deleted and missing copies, and close when hidden', async ({ page }) => {
  await page.clock.install()
  let calls = 0
  const empty = { enabledPanels: 1, revision: null, value: null, alternatives: [] }
  await page.route(settingsUrl, route => route.fulfill({ headers, json: ++calls === 1 ? settings :
    { ...settings, appearance: empty, controls: { ...empty, revision: '15' } } }))
  const area = await openSettings(page)
  await expect(area).toContainText('Elegant')
  await page.clock.fastForward(15_100)
  const appearance = area.getByRole('group', { name: 'Appearance' })
  await expect(appearance).toContainText('No cloud copy yet')
  await expect(appearance).toContainText('1 panel enabled')
  await expect(area.getByRole('group', { name: 'Driving controls' })).toContainText('Deleted')
  await expect(area).not.toContainText('Elegant')
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
  await expect(area.getByRole('group')).toHaveCount(0)
  await page.clock.fastForward(31_000)
  expect(calls).toBe(2)
})

test('cockpit settings clear failed, malformed and wrong-owner responses and allow manual recovery', async ({ page }) => {
  let calls = 0
  await page.route(settingsUrl, route => {
    switch (++calls) {
      case 2: return route.abort()
      case 3: return route.fulfill({ headers, json: { ...settings, scenes: [] } })
      case 4: return route.fulfill({ headers, json: { ...settings, accountId: '85ef567f-9357-4536-8b6c-7bf771a7e244' } })
      case 5: return route.fulfill({ headers, status: 401 })
      default: return route.fulfill({ headers, json: settings })
    }
  })
  const area = await openSettings(page)
  await expect(area).toContainText('Elegant')
  const refresh = area.getByRole('button', { name: 'Refresh settings' })
  for (const text of ['unavailable', 'unavailable', 'sign in again', 'sign in again']) {
    await refresh.click()
    await expect(area.getByRole('alert')).toContainText(text)
    await expect(area.getByRole('group')).toHaveCount(0)
  }
  await refresh.click()
  await expect(area).toContainText('Elegant')
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL(baseURL + '/login')
  await expect(area).toHaveCount(0)
})

test('cockpit settings discard a pending response if the active driver changes', async ({ page }) => {
  await page.route(settingsUrl, async route => {
    await page.evaluate(() => {
      const session = JSON.parse(sessionStorage.getItem('velox.session')!)
      session.user.id = 'other'
      sessionStorage.setItem('velox.session', JSON.stringify(session))
    })
    await route.fulfill({ headers, json: settings })
  })
  const area = await openSettings(page)
  await expect(area.getByRole('alert')).toContainText('sign in again')
  await expect(area.getByRole('group')).toHaveCount(0)
})

test('cockpit settings use the renewed session without reopening or losing focus', async ({ page }) => {
  await observeAuth(page)
  await page.route(settingsUrl, route => {
    const renewed = route.request().headers().authorization === 'Bearer ' + accessToken + '-rotated'
    return route.fulfill({ headers, json: renewed
      ? { ...settings, controls: { ...settings.controls, enabledPanels: 1 } }
      : settings })
  })
  const area = await openSettings(page)
  await expect(area).toContainText('2 panels enabled')
  await page.keyboard.press('Tab')
  const refresh = area.getByRole('button', { name: 'Refresh settings' })
  await expect(refresh).toBeFocused()
  await rotate(page)
  await expect(area).toContainText('1 panel enabled')
  await expect(refresh).toBeFocused()
})

const editUrl = settingsUrl + '/edit'
const savedLook = { ...settings.appearance, enabledPanels: 1, revision: '9007199254740993', alternatives: [] }
const nextLook = { theme: 'Futuristic', light: 'Day' }
const nextRevision = '9007199254740994'

async function openEditor(page: Page, name: string) {
  const area = await openSettings(page)
  const edit = area.getByRole('button', { name })
  await expect(edit).toBeEnabled()
  await edit.click()
  const dialog = page.getByRole('dialog')
  const radio = (name: string) => dialog.getByRole('radio', { name, exact: true })
  const review = dialog.getByRole('button', { name: 'Review changes' })
  const save = dialog.getByRole('button', { name: 'Save to cloud' })
  return { area, edit, dialog, radio, review, save }
}

const openAppearance = (page: Page) => openEditor(page, 'Edit appearance')
const openControls = (page: Page) => openEditor(page, 'Edit driving controls')

const competingLook = {
  ...savedLook, alternatives: [{ theme: 'Sport', light: 'System', skipStartupAnimation: true }, null],
}

test('resolve a cloud conflict by explicitly keeping a competing theme after review', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  const writes: unknown[] = []
  const choice = competingLook.alternatives[0]
  await page.route(settingsUrl, route => route.fulfill({ headers, json: {
    ...settings, appearance: writes.length
      ? { ...savedLook, value: choice, revision: nextRevision } : competingLook,
  } }))
  await page.route(editUrl, route => {
    writes.push(route.request().postDataJSON())
    return route.fulfill({ headers, json: { revision: nextRevision } })
  })
  const area = await openSettings(page)
  await expect(area.getByRole('button', { name: 'Resolve appearance' })).toBeEnabled()
  await area.getByRole('button', { name: 'Resolve appearance' }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByRole('radio')).toHaveCount(3)
  await expect(dialog.getByRole('radio', { checked: true })).toHaveCount(0)
  const review = dialog.getByRole('button', { name: 'Review choice' })
  await expect(review).toBeDisabled()
  await expect(dialog.getByRole('radio', { name: /Latest copy.*Startup animation on/ })).toBeVisible()
  await dialog.getByRole('radio', { name: /Competing version 1.*Sport.*Startup animation off/ }).click()
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
  await review.click()
  await expect(dialog.getByRole('heading')).toBeFocused()
  await expect(dialog).toContainText('Sport')
  await expect(dialog).toContainText('Startup animation off')
  await expect(dialog).toContainText(/other cloud copies/i)
  await expect(dialog).toContainText('while Settings is open')
  await dialog.getByRole('button', { name: 'Back' }).click()
  await expect(dialog.getByRole('radio', { name: /Sport/ })).toBeChecked()
  await review.click()
  expect(writes).toHaveLength(0)
  await dialog.getByRole('button', { name: 'Keep this copy' }).click()
  await expect(area).toContainText('Saved to cloud')
  await expect(area).toContainText('Open Settings on the panel')
  await expect(area).not.toContainText('Competing version')
  await expect(area.getByRole('button', { name: 'Edit appearance' })).toBeEnabled()
  expect(writes).toEqual([{
    expectedAccountId: settings.accountId, category: 'appearance', revision: competingLook.revision,
    resolve: true, value: choice,
  }])
})

test('resolve a cloud conflict with spoken labels for copies differing only in dock order', async ({ page }) => {
  const { controls } = settings
  const other = { ...controls.value, order: ['Voice', 'Home', ...controls.value.order.slice(2)] }
  await page.route(settingsUrl, route => route.fulfill({ headers, json: {
    ...settings, controls: { ...controls, alternatives: [other] },
  } }))
  const area = await openSettings(page)
  await area.getByRole('button', { name: 'Resolve driving controls' }).click()
  const choices = page.getByRole('dialog').getByRole('radio')
  await expect(choices.first()).toHaveAccessibleName(/Latest copy.*Home.*Voice.*Maps.*Quieter.*Louder.*Mute.*Play.*Next/)
  await expect(choices.last()).toHaveAccessibleName(/Competing version 1.*Voice.*Home.*Maps.*Quieter.*Louder.*Mute.*Play.*Next/)
})

for (const deletion of [true, false]) {
  test('resolve a cloud conflict for driving controls with ' + (deletion ? 'a deletion' : 'the latest order'), async ({ page }) => {
    await page.setViewportSize({ width: 640, height: 320 })
    const writes: unknown[] = []
    const controls = { ...settings.controls, alternatives: [null, { ...settings.controls.value, miles: false }] }
    const value = deletion ? null : controls.value
    await page.route(settingsUrl, route => route.fulfill({ headers, json: {
      ...settings, controls: writes.length ? { ...controls, value, revision: '13', alternatives: [] } : controls,
    } }))
    await page.route(editUrl, route => {
      writes.push(route.request().postDataJSON())
      return route.fulfill({ headers, json: { revision: '13' } })
    })
    const area = await openSettings(page)
    await expect(area.getByRole('button', { name: 'Resolve appearance' })).toHaveCount(0)
    const open = area.getByRole('button', { name: 'Resolve driving controls' })
    await open.press('Enter')
    const dialog = page.getByRole('dialog')
    const choice = dialog.getByRole('radio', { name: deletion ? /Deleted/ : /Latest copy.*Miles/ })
    const review = dialog.getByRole('button', { name: 'Review choice' })
    const keep = dialog.getByRole('button', { name: deletion ? 'Keep deletion' : 'Keep this copy' })
    await choice.press('Space')
    await expect(choice).toBeChecked()
    await review.press('Enter')
    if (deletion) await expect(dialog).toContainText('resets this category to its defaults')
    else await expect(dialog.getByRole('listitem')).toHaveText(dockLabels)
    await page.keyboard.press('Escape')
    await expect(open).toBeFocused()
    await open.press('Enter')
    await expect(review).toBeDisabled()
    await choice.press('Space')
    await review.press('Enter')
    expect(writes).toHaveLength(0)
    await keep.press('Enter')
    await expect(area).toContainText('Saved to cloud')
    if (deletion) await expect(area).toContainText('Deletion kept')
    await expect(area.getByRole('group', { name: 'Driving controls' })).not.toContainText('Competing version')
    expect(writes).toEqual([{
      expectedAccountId: settings.accountId, category: 'controls', revision: '12', resolve: true, value,
    }])
  })
}

for (const outcome of ['new revision', 'withdrawn', 'lost reply', 'denied'] as const) {
  test('resolve a cloud conflict safely after ' + outcome, async ({ page }) => {
    await page.clock.install()
    let writes = 0
    let refresh = false
    await page.route(settingsUrl, route => route.fulfill({ headers, json: {
      ...settings, appearance: refresh
        ? { ...competingLook, ...(outcome === 'withdrawn' ? { enabledPanels: 0 } : { revision: nextRevision }) }
        : competingLook,
    } }))
    await page.route(editUrl, route => {
      writes++
      return outcome === 'denied' ? route.fulfill({ headers, status: 403 }) : route.abort()
    })
    const area = await openSettings(page)
    await area.getByRole('button', { name: 'Resolve appearance' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByRole('radio', { name: /Sport/ }).click()
    await dialog.getByRole('button', { name: 'Review choice' }).click()
    const keep = dialog.getByRole('button', { name: 'Keep this copy' })
    refresh = true
    const submitting = outcome === 'lost reply' || outcome === 'denied'
    if (submitting) await keep.click()
    else await page.clock.fastForward(15_100)
    if (outcome === 'denied') {
      await expect(dialog).toHaveCount(0)
      await expect(area.getByRole('group')).toHaveCount(0)
    } else {
      await expect(dialog.getByRole('alert')).toContainText(submitting ? /confirm/i : /changed/i)
      await page.clock.fastForward(31_000)
      await expect(keep).toBeDisabled()
      await expect(dialog).toContainText('Sport')
      await dialog.getByRole('button', { name: 'Cancel' }).click()
      await expect(area).not.toContainText('Saved to cloud')
    }
    expect(writes).toBe(submitting ? 1 : 0)
  })
}

test('driving controls editor saves exact units, side and a reordered eight-button dock', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  const writes: unknown[] = []
  const order = ['Voice', 'Home', ...settings.controls.value.order.slice(2)]
  const next = { miles: false, rightDriver: false, order }
  const controls = { ...settings.controls, revision: savedLook.revision }
  await page.route(settingsUrl, route => route.fulfill({ headers, json: {
    ...settings, controls: writes.length ? { ...controls, revision: nextRevision, value: next } : controls,
  } }))
  await page.route(editUrl, route => {
    expect(route.request().headers().authorization).toBe('Bearer ' + accessToken)
    writes.push(route.request().postDataJSON())
    return route.fulfill({ headers, json: { revision: nextRevision } })
  })
  const { area, dialog, radio, review, save } = await openControls(page)
  const select = (name: string) => dialog.getByRole('button', { name: 'Select ' + name })
  for (const name of ['Miles', 'Right']) await expect(radio(name)).toBeChecked()
  await expect(review).toBeDisabled()
  await expect(dialog.getByRole('button', { name: /^Select / })).toHaveCount(8)
  const x = (name: string) => select(name).evaluate(el => el.getBoundingClientRect().x)
  expect(await x('Home')).toBeGreaterThan(await x('Voice'))
  await radio('Kilometers').click()
  await radio('Left').click()
  expect(await x('Home')).toBeLessThan(await x('Voice'))
  await select('Voice').click()
  await dialog.getByRole('button', { name: 'Move Voice earlier' }).click()
  expect(await x('Voice')).toBeLessThan(await x('Home'))
  await expect(dialog.getByRole('button', { name: 'Move Voice earlier' })).toBeDisabled()
  const fits = () => dialog.evaluate(el => el.scrollWidth <= el.clientWidth && el.scrollHeight <= el.clientHeight)
  expect(await fits()).toBe(true)
  await review.click()
  expect(await fits()).toBe(true)
  await expect(dialog.getByRole('list', { name: 'Proposed dock order' }).getByRole('listitem'))
    .toHaveText(['Voice', 'Home', ...dockLabels.slice(2)])
  await expect(dialog.getByRole('list', { name: 'Original dock order' }).getByRole('listitem'))
    .toHaveText(dockLabels)
  await dialog.getByRole('button', { name: 'Back', exact: true }).click()
  await expect(radio('Left')).toBeChecked()
  await review.click()
  expect(writes).toHaveLength(0)
  await save.click()
  await expect(area).toContainText('Saved to cloud')
  await expect(area.getByRole('group', { name: 'Driving controls' })).toContainText('Revision ' + nextRevision)
  expect(writes).toEqual([{
    expectedAccountId: settings.accountId, category: 'controls', revision: controls.revision,
    resolve: false, value: next,
  }])
})

test('driving controls editor supports keyboard changes across rows and cancel on a short panel', async ({ page }) => {
  await page.setViewportSize({ width: 640, height: 320 })
  await page.route(settingsUrl, route => route.fulfill({ headers, json: { ...settings, appearance: savedLook } }))
  const { dialog, edit, radio, review } = await openControls(page)
  const button = (name: string) => dialog.getByRole('button', { name })
  await expect(dialog.getByRole('heading')).toBeFocused()
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth && el.scrollHeight <= el.clientHeight)).toBe(true)
  await button('Select Quieter').press('Enter')
  const later = button('Move Quieter later')
  for (let i = 0; i < 4; i++) await later.press('Space')
  await expect(later).toBeFocused()
  await expect(later).toBeDisabled()
  await expect(dialog).toContainText('Quieter · 8 of 8')
  await later.press('Enter')
  await expect(dialog).toContainText('Quieter · 8 of 8')
  for (let i = 0; i < 4; i++) await button('Move Quieter earlier').press('Space')
  await expect(review).toBeDisabled()
  await radio('Right').press('ArrowLeft')
  await expect(radio('Left')).toBeChecked()
  await review.press('Enter')
  await expect(dialog.getByRole('heading')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(edit).toBeFocused()
  await edit.press('Enter')
  await expect(radio('Right')).toBeChecked()
  await expect(review).toBeDisabled()
})

for (const reason of ['stale', 'withdrawn', 'conflict', 'reply lost'] as const) {
  test('driving controls editor preserves a reviewed draft without retrying after ' + reason, async ({ page }) => {
    await page.clock.install()
    const { controls } = settings
    let reads = 0
    let writes = 0
    const changed = {
      ...controls,
      ...(reason === 'withdrawn' ? { enabledPanels: 0 }
        : reason === 'conflict' ? { alternatives: [null] } : { revision: '13' }),
    }
    await page.route(settingsUrl, route => route.fulfill({ headers, json: {
      ...settings, appearance: { ...savedLook, revision: String(++reads) }, controls: reads > 2 ? changed : controls,
    } }))
    await page.route(editUrl, route => { writes++; return route.abort() })
    const { dialog, radio, review, save, area } = await openControls(page)
    await radio('Kilometers').click()
    await review.click()
    await page.clock.fastForward(15_100)
    await expect(page.getByText('Latest copy · Revision 2', { exact: true })).toBeAttached()
    await expect(save).toBeEnabled()
    if (reason === 'reply lost') await save.click()
    else await page.clock.fastForward(15_100)
    await expect(dialog.getByRole('alert')).toContainText(reason === 'reply lost' ? /confirm/i : /changed/i)
    await page.clock.fastForward(31_000)
    await expect(dialog).toContainText('Kilometers')
    await expect(save).toBeDisabled()
    await dialog.getByRole('button', { name: 'Cancel' }).click()
    await expect(area).not.toContainText('Saved to cloud')
    expect(writes).toBe(reason === 'reply lost' ? 1 : 0)
  })
}

test('driving controls editor needs its own current copy and permission even when appearance is editable', async ({ page }) => {
  const controls = settings.controls
  const copies = [
    { ...controls, enabledPanels: 0 },
    { ...controls, alternatives: [null] },
    { ...controls, value: null },
    { ...controls, revision: null, value: null },
  ]
  await page.route(settingsUrl, route => route.fulfill({ headers, json: {
    ...settings, appearance: savedLook, controls: copies.shift(),
  } }))
  const area = await openSettings(page)
  for (const label of ['No panels enabled', 'Competing version', 'Deleted', 'No cloud copy yet']) {
    const group = area.getByRole('group', { name: 'Driving controls' })
    await expect(group).toContainText(label)
    await expect(group.getByRole('button', { name: 'Edit driving controls' })).toHaveCount(0)
    await expect(area.getByRole('button', { name: 'Edit appearance' })).toBeEnabled()
    if (copies.length) await area.getByRole('button', { name: 'Refresh settings' }).click()
  }
})

test('appearance editor reviews one exact cloud change on a narrow screen', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  const writes: unknown[] = []
  await page.route(settingsUrl, route => route.fulfill({ headers, json: {
    ...settings, appearance: writes.length ? { ...savedLook, revision: nextRevision, value: nextLook } : savedLook,
  } }))
  await page.route(editUrl, route => {
    const request = route.request()
    expect(request.method()).toBe('POST')
    expect(request.headers().authorization).toBe('Bearer ' + accessToken)
    expect(request.headers()['content-type']).toContain('application/json')
    expect(request.headers().cookie).toBeUndefined()
    writes.push(request.postDataJSON())
    return route.fulfill({ headers, json: { revision: nextRevision } })
  })
  const { area, dialog, radio, review, save } = await openAppearance(page)
  for (const name of ['Elegant', 'Night', '85%']) await expect(radio(name)).toBeChecked()
  for (const name of ['Futuristic', 'Day', 'Panel']) await radio(name).click()
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth && el.getBoundingClientRect().right <= innerWidth)).toBe(true)
  await review.click()
  await expect(dialog).toContainText('Futuristic')
  await dialog.getByRole('button', { name: 'Back', exact: true }).click()
  await expect(radio('Panel')).toBeChecked()
  await review.click()
  expect(writes).toHaveLength(0)
  await save.click()
  await expect(dialog).toHaveCount(0)
  await expect(area).toContainText('Saved to cloud')
  await expect(area).toContainText('Revision ' + nextRevision)
  await expect(area).toContainText('Futuristic')
  expect(writes).toEqual([{
    expectedAccountId: settings.accountId, category: 'appearance', revision: savedLook.revision,
    resolve: false, value: nextLook,
  }])
})

for (const enabled of [true, false]) {
  test('appearance editor saves startup animation ' + (enabled ? 'on' : 'off') + ' after review', async ({ page }) => {
    const off = { ...savedLook.value, skipStartupAnimation: true }
    const original = enabled ? off : savedLook.value
    const value = enabled ? savedLook.value : off
    const writes: unknown[] = []
    await page.route(settingsUrl, route => route.fulfill({ headers, json: {
      ...settings, appearance: writes.length
        ? { ...savedLook, value, revision: nextRevision } : { ...savedLook, value: original },
    } }))
    await page.route(editUrl, route => {
      writes.push(route.request().postDataJSON())
      return route.fulfill({ headers, json: { revision: nextRevision } })
    })
    const { area, dialog, review, save } = await openAppearance(page)
    const toggle = dialog.getByRole('switch', { name: 'Startup animation', exact: true })
    await expect(toggle).toBeChecked({ checked: !enabled })
    await expect(toggle).toHaveAccessibleDescription(/reduced motion.*panel.*spoken greeting/i)
    await expect(review).toBeDisabled()
    await toggle.press('Space')
    await expect(toggle).toBeChecked({ checked: enabled })
    const proposed = 'Startup animation ' + (enabled ? 'on' : 'off')
    await expect(dialog).toContainText(proposed)
    await review.click()
    await expect(dialog.getByRole('switch')).toHaveCount(0)
    await expect(dialog).toContainText(proposed)
    await expect(dialog).toContainText('Startup animation ' + (enabled ? 'off' : 'on'))
    await dialog.getByRole('button', { name: 'Back' }).click()
    await toggle.click()
    await expect(review).toBeDisabled()
    await toggle.click()
    await review.click()
    expect(writes).toHaveLength(0)
    await save.click()
    await expect(area).toContainText('Saved to cloud')
    await expect(area.getByRole('group', { name: 'Appearance' })).toContainText(proposed)
    expect(writes).toEqual([{
      expectedAccountId: settings.accountId, category: 'appearance', revision: savedLook.revision,
      resolve: false, value,
    }])
  })
}

test('appearance editor fits all options on a short panel and supports keyboard changes', async ({ page }) => {
  await page.setViewportSize({ width: 640, height: 320 })
  await page.route(settingsUrl, route => route.fulfill({ headers, json: { ...settings, appearance: savedLook } }))
  const { dialog, radio, review, edit } = await openAppearance(page)
  await page.evaluate(() => document.fonts.ready)
  await expect(review).toBeDisabled()
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth && el.scrollHeight <= el.clientHeight)).toBe(true)
  await radio('Elegant').press('ArrowLeft')
  await expect(radio('Futuristic')).toBeChecked()
  await review.press('Enter')
  await expect(dialog.getByRole('heading')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(edit).toBeFocused()
})

test('appearance editor requires a permitted, unambiguous, existing copy', async ({ page }) => {
  const copies = [
    { ...savedLook, enabledPanels: 0 },
    { ...savedLook, alternatives: [null] },
    { ...savedLook, value: null },
    { ...savedLook, revision: null, value: null },
  ]
  await page.route(settingsUrl, route => route.fulfill({ headers, json: { ...settings, appearance: copies.shift() } }))
  const area = await openSettings(page)
  for (const label of ['No panels enabled', 'Competing version', 'Deleted', 'No cloud copy yet']) {
    await expect(area.getByRole('group', { name: 'Appearance' })).toContainText(label)
    await expect(area.getByRole('button', { name: 'Edit appearance', disabled: false })).toHaveCount(0)
    if (copies.length) await area.getByRole('button', { name: 'Refresh settings' }).click()
  }
})

async function reviewAppearance(page: Page) {
  const editor = await openAppearance(page)
  await editor.radio('Sport').click()
  await editor.review.click()
  await expect(editor.save).toBeEnabled()
  return editor
}

test('appearance editor discards unsaved choices on cancel and when hidden', async ({ page }) => {
  await page.route(settingsUrl, route => route.fulfill({ headers, json: { ...settings, appearance: savedLook } }))
  const { area, edit, dialog, radio } = await reviewAppearance(page)
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  await edit.click()
  await expect(radio('Elegant')).toBeChecked()
  await radio('Futuristic').click()
  expect(await page.evaluate(() => JSON.stringify([location.href, localStorage, sessionStorage]))).not.toContain('Futuristic')
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
  await expect(dialog).toHaveCount(0)
  await expect(area.getByRole('group')).toHaveCount(0)
})

test('appearance editor blocks a stale confirmation after polling without rebasing the draft', async ({ page }) => {
  await page.clock.install()
  let reads = 0
  await page.route(settingsUrl, route => route.fulfill({ headers, json: {
    ...settings, appearance: ++reads === 1 ? savedLook : { ...savedLook, revision: nextRevision, value: nextLook },
  } }))
  const { dialog, radio, review, save } = await openAppearance(page)
  await radio('Sport').click()
  await dialog.getByRole('switch', { name: 'Startup animation' }).click()
  await review.click()
  await expect(save).toBeEnabled()
  await page.clock.fastForward(15_100)
  await expect(dialog).toContainText(/changed/i)
  await expect(dialog).toContainText('Sport')
  await expect(dialog).toContainText('Startup animation off')
  await expect(dialog.getByRole('button', { name: 'Save to cloud', disabled: false })).toHaveCount(0)
})

for (const [outcome, message] of [
  [409, /changed/i], [429, /limit/i], ['connection lost', /confirm/i], ['reply lost', /confirm/i],
] as const) {
  test('appearance editor keeps the reviewed draft and never resubmits after ' + outcome, async ({ page }) => {
    await page.clock.install()
    let writes = 0
    const committed = { ...savedLook, revision: nextRevision, value: { ...savedLook.value, theme: 'Sport' } }
    await page.route(settingsUrl, route => route.fulfill({ headers, json: {
      ...settings, appearance: writes && outcome === 'reply lost' ? committed : savedLook,
    } }))
    await page.route(editUrl, route => {
      writes++
      return typeof outcome === 'number' ? route.fulfill({ headers, status: outcome }) : route.abort()
    })
    const { area, dialog, save } = await reviewAppearance(page)
    await save.click()
    await expect(dialog).toContainText(message)
    await page.clock.fastForward(31_000)
    await expect(dialog).toContainText('Sport')
    await expect(dialog.getByRole('button', { name: 'Save to cloud', disabled: false })).toHaveCount(0)
    await dialog.getByRole('button', { name: 'Cancel' }).click()
    if (outcome === 'reply lost') await expect(area).toContainText('Revision ' + nextRevision)
    await expect(area).not.toContainText('Saved to cloud')
    expect(writes).toBe(1)
  })
}

test('appearance editor never queues a cloud write while offline', async ({ page }) => {
  await page.route(settingsUrl, route => route.fulfill({ headers, json: { ...settings, appearance: savedLook } }))
  const { dialog, save } = await reviewAppearance(page)
  await page.evaluate(() => { Object.defineProperty(navigator, 'onLine', { value: false }) })
  await save.click()
  await expect(dialog).toContainText(/offline|connect/i)
  await expect(dialog).toContainText('Sport')
})

for (const outcome of [200, 409, 'lost'] as const) {
  test('appearance editor waits for a fresh copy after ' + outcome, async ({ page }) => {
    let sent = false
    let reads = 0
    let resume!: () => void
    const waiting = new Promise<void>(resolve => { resume = resolve })
    await page.route(settingsUrl, async route => {
      if (sent) {
        reads++
        await waiting
      }
      const appearance = sent ? { ...savedLook, revision: nextRevision, value: nextLook } : savedLook
      await route.fulfill({ headers, json: { ...settings, appearance } })
    })
    await page.route(editUrl, route => {
      sent = true
      return outcome === 'lost' ? route.abort() : route.fulfill({ headers, status: outcome, json: { revision: nextRevision } })
    })
    const { area, dialog, save, edit } = await reviewAppearance(page)
    await save.click()
    await expect.poll(() => reads).toBe(1)
    if (outcome !== 200) await dialog.getByRole('button', { name: 'Cancel' }).click()
    await expect(dialog).toHaveCount(0)
    try {
      expect(await edit.count()).toBe(0)
      await expect(area.getByRole('button', { name: 'Refresh settings' })).toBeFocused()
    } finally { resume() }
    await expect(edit).toBeEnabled()
    await expect(area).toContainText('Revision ' + nextRevision)
  })
}

for (const outcome of ['lost read', 'withdrawal'] as const) {
  test('appearance editor returns focus when unavailable after ' + outcome, async ({ page }) => {
    await page.clock.install()
    let reads = 0
    await page.route(settingsUrl, route => {
      if (++reads === 1) return route.fulfill({ headers, json: { ...settings, appearance: savedLook } })
      if (outcome === 'lost read') return route.abort()
      return route.fulfill({ headers, json: { ...settings, appearance: { ...savedLook, enabledPanels: 0 } } })
    })
    const { dialog, area, save } = await reviewAppearance(page)
    await page.clock.fastForward(15_100)
    await expect(dialog.getByRole('alert')).toContainText(outcome === 'lost read' ? /refresh/i : /changed/i)
    await expect(dialog).not.toContainText('Current backup')
    await expect(save).toBeDisabled()
    await dialog.getByRole('button', { name: 'Cancel' }).click()
    await expect(area.getByRole('button', { name: 'Refresh settings' })).toBeFocused()
  })
}

test('appearance editor times out a stalled save and ignores a late response', async ({ page }) => {
  await page.clock.install()
  await page.route(settingsUrl, route => route.fulfill({ headers, json: { ...settings, appearance: savedLook } }))
  let resume!: () => void
  const waiting = new Promise<void>(resolve => { resume = resolve })
  let calls = 0
  await page.route(editUrl, async route => {
    calls++
    await waiting
    await route.fulfill({ headers, json: { revision: nextRevision } })
  })
  const { area, dialog, save } = await reviewAppearance(page)
  await save.click()
  await expect.poll(() => calls).toBe(1)
  await page.clock.fastForward(12_500)
  await expect(dialog.getByRole('alert')).toContainText('confirm')
  resume()
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  await page.clock.fastForward(16_000)
  await expect(area).toContainText('Revision ' + savedLook.revision)
  await expect(area).not.toContainText('Saved to cloud')
  expect(calls).toBe(1)
})

for (const denial of [401, 403, 'changed driver', 'sign-out'] as const) {
  test('appearance editor clears the draft and stops polling on ' + denial, async ({ page }) => {
    await page.clock.install()
    let reads = 0
    let writes = 0
    await page.route(settingsUrl, route => {
      reads++
      return route.fulfill({ headers, json: { ...settings, appearance: savedLook } })
    })
    await page.route(editUrl, async route => {
      writes++
      if (denial === 'sign-out') await page.evaluate(() => sessionStorage.removeItem('velox.session'))
      await route.fulfill({ headers, status: typeof denial === 'number' ? denial : 200, json: { revision: nextRevision } })
    })
    const { area, dialog, save } = await reviewAppearance(page)
    if (denial === 'changed driver') await page.evaluate(() => {
      const session = JSON.parse(sessionStorage.getItem('velox.session')!)
      session.user.id = 'other'
      sessionStorage.setItem('velox.session', JSON.stringify(session))
    })
    await save.click()
    await expect(dialog).toHaveCount(0)
    await expect(area.getByRole('alert')).toContainText('sign in again')
    await expect(area.getByRole('group')).toHaveCount(0)
    await page.clock.fastForward(31_000)
    expect(reads).toBe(1)
    expect(writes).toBe(denial === 'changed driver' ? 0 : 1)
  })
}

const usage = fixture.VITE_API_ORIGIN + '/v1/usage'
async function openUsage(page: Page) {
  await page.goto('/account')
  await expect(page.getByRole('button', { name: 'Service usage' })).toHaveCount(0)
  await requestCode(page)
  await verifyCode(page)
  const toggle = page.getByRole('button', { name: 'Service usage' })
  await expect(toggle).toHaveAttribute('aria-expanded', 'false')
  await toggle.press('Enter')
  await expect(toggle).toHaveAttribute('aria-expanded', 'true')
  return page.getByRole('region', { name: 'Service usage' })
}

test('service usage shows only this driver’s allowances, UTC dates and accessible controls', async ({ page }) => {
  let calls = 0
  await page.route(usage, async route => {
    const request = route.request()
    expect(request.method()).toBe('GET')
    expect(request.headers().authorization).toBe('Bearer ' + accessToken)
    expect(request.headers().cookie).toBeUndefined()
    calls++
    await route.fulfill({ headers, json: limits })
  })
  const area = await openUsage(page)
  const traffic = area.getByRole('group', { name: 'Live traffic' })
  await expect(traffic).toContainText('3 of 12 requests used')
  await expect(traffic).toContainText('9 remaining')
  await expect(traffic).toContainText('Available')
  await expect(traffic).toContainText('2028-03-06 00:00:00 UTC')
  await expect(traffic).toContainText('Custom limit ends 2028-03-05 18:10:30 UTC')
  const weather = area.getByRole('group', { name: 'Weather' })
  await expect(weather).toContainText('Paused')
  await expect(weather).toContainText('2028-04-01 00:00:00 UTC')
  await expect(weather).not.toContainText('Custom limit')
  const hosting = area.getByRole('group', { name: 'Passenger hosting' })
  await expect(hosting).toContainText('Limit reached')
  await expect(hosting).toContainText('7 of 5 sessions used')
  const storage = area.getByRole('group', { name: 'Backup storage' })
  await expect(storage).toContainText('1.25 of 5 MiB used')
  await expect(storage).toContainText('3.75 MiB free')
  await expect(storage).toContainText('Delete cloud item')
  await expect(storage).not.toContainText('UTC')
  expect(calls).toBe(1)

  for (const [width, height] of [[320, 630], [915, 412], [1280, 720]]) {
    await page.setViewportSize({ width, height })
    await page.evaluate(() => document.fonts.ready)
    expect(await area.evaluate(node => node.scrollWidth <= node.clientWidth)).toBe(true)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
  await page.keyboard.press('Tab')
  const refresh = area.getByRole('button', { name: 'Refresh usage' })
  await expect(refresh).toBeFocused()
  await refresh.press('Space')
  await expect(traffic).toBeVisible()
  await expect(refresh).toBeFocused()
  expect(calls).toBe(2)
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
  await expect(area.getByRole('group')).toHaveCount(0)
})

test('service usage clears old counters on failure and safely recovers', async ({ page }) => {
  const invalid = structuredClone(limits)
  invalid.services.weather.remaining++
  let calls = 0
  await page.route(usage, route => {
    switch (++calls) {
      case 1: return route.fulfill({ headers, json: limits })
      case 2: return route.fulfill({ headers, status: 503 })
      case 3: return route.fulfill({ headers, json: invalid })
      case 4: return route.abort()
      case 5: return route.fulfill({ headers, status: 401 })
      default: return route.fulfill({ headers, json: limits })
    }
  })
  const area = await openUsage(page)
  const refresh = area.getByRole('button', { name: 'Refresh usage' })
  await expect(area.getByRole('group')).toHaveCount(4)
  for (const message of [/unavailable/, /unavailable/, /unavailable/, /sign in again/]) {
    await refresh.click()
    await expect(area.getByRole('alert')).toContainText(message)
    await expect(area.getByRole('group')).toHaveCount(0)
  }
  await refresh.click()
  await expect(area.getByRole('group')).toHaveCount(4)
})

test('service usage discards a pending result after the active owner changes', async ({ page }) => {
  await page.route(usage, async route => {
    await page.evaluate(() => {
      const session = JSON.parse(sessionStorage.getItem('velox.session')!)
      session.user.id = 'different-driver'
      sessionStorage.setItem('velox.session', JSON.stringify(session))
    })
    await route.fulfill({ headers, json: limits })
  })
  const area = await openUsage(page)
  await expect(area.getByRole('alert')).toContainText('sign in again')
  await expect(area.getByRole('group')).toHaveCount(0)
})

// Use the real auth client's per-page event channel to rotate only the credential.
async function observeAuth(page: Page) {
  await page.addInitScript(() => {
    window.BroadcastChannel = class extends BroadcastChannel {
      constructor(name: string) {
        super(name)
        if (name.startsWith('velox.')) Reflect.set(window, 'fixtureAuth', name)
      }
    }
  })
}

async function rotate(page: Page) {
  await page.evaluate(async () => {
    const session = JSON.parse(sessionStorage.getItem('velox.session')!)
    session.access_token += '-rotated'
    sessionStorage.setItem('velox.session', JSON.stringify(session))
    const name = Reflect.get(window, 'fixtureAuth')
    if (!name) throw new Error('Missing auth channel')
    const channel = new BroadcastChannel(name)
    channel.postMessage({ event: 'TOKEN_REFRESHED', session })
    channel.close()
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  })
}

async function inspectPanel(page: Page) {
  await page.goto('/scan#pair=' + token)
  await page.getByRole('link', { name: 'Log in to review' }).click()
  await requestCode(page)
  await verifyCode(page)
  await expect(page.getByRole('heading', { name: 'Test panel' })).toBeVisible()
}

test('refresh before and during approval uses the latest owner token without inspecting twice', async ({ page, server }) => {
  await observeAuth(page)
  await inspectPanel(page)
  await rotate(page)
  let approvals = 0
  await page.route('**/approve', async route => {
    expect(route.request().headers().authorization).toBe('Bearer ' + accessToken + '-rotated')
    approvals++
    await rotate(page)
    await route.fulfill({ status: 204, headers })
  })
  await page.getByRole('button', { name: 'Approve sign-in' }).click()
  await expect(page.getByText(/Panel sign-in approved/)).toBeVisible()
  expect(server.calls.filter(call => call.path === pair)).toHaveLength(1)
  expect(approvals).toBe(1)
})

test('an unreported identity change blocks approval before the request', async ({ page, server }) => {
  await inspectPanel(page)
  await page.evaluate(() => sessionStorage.removeItem('velox.session'))
  await page.getByRole('button', { name: 'Approve sign-in' }).click()
  await expect(page.getByRole('alert')).toContainText('Sign in again')
  expect(server.calls.some(call => call.path.endsWith('/approve'))).toBe(false)
})

test('token rotation during revocation keeps the same panel list and reports success', async ({ page }) => {
  await observeAuth(page)
  await page.route(devices, route => route.fulfill({ headers, json: { devices: [firstPanel] } }))
  await page.route(devices + '/*', async route => {
    await rotate(page)
    await route.fulfill({ headers, status: 204 })
  })
  await openPanels(page)
  await page.getByRole('button', { name: /Revoke Family car/ }).click()
  await page.getByRole('button', { name: 'Revoke access' }).click()
  await expect(page.getByText(/Access revoked for/)).toBeVisible()
})

test('blocked tab storage leaves login, signup and account usable without a session', async ({ page }) => {
  await page.addInitScript(() => {
    Object.defineProperty(window, 'sessionStorage', { get() { throw new DOMException('Blocked', 'SecurityError') } })
  })
  for (const path of ['/login', '/signup', '/account']) {
    await page.goto(path)
    await expect(page.getByText(/Account access is unavailable/)).toBeVisible()
    await expect(page.getByLabel('Email address')).toBeDisabled()
  }
})

test('remote sign-out failure clears tab data and warns the next driver', async ({ page }) => {
  await page.route('**/auth/v1/logout*', route => route.fulfill({ status: 400, headers, json: { msg: 'Unavailable' } }))
  await page.goto('/login')
  await requestCode(page)
  await verifyCode(page)
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page.getByText(/Sign-out could not be confirmed/)).toBeVisible({ timeout: 12000 })
  expect(await page.evaluate(() => sessionStorage.getItem('velox.session'))).toBeNull()
})

test('OTP throttling covers verify and changing email', async ({ page }) => {
  await page.route('**/auth/v1/verify', route => route.fulfill({ status: 429, headers, json: { msg: 'Slow down' } }))
  await page.goto('/login')
  await requestCode(page)
  await verifyCode(page)
  await expect(page.getByRole('button', { name: 'Verify code' })).toBeDisabled()
  await page.getByRole('button', { name: 'Change email' }).click()
  await expect(page.getByRole('button', { name: /Retry in/ })).toBeDisabled()
})

test('an error on a later camera frame stops capture and restores manual input', async ({ page }) => {
  await page.goto('/scan')
  await page.evaluate(() => {
    const original = CanvasRenderingContext2D.prototype.getImageData
    let frames = 0
    CanvasRenderingContext2D.prototype.getImageData = function (...args) {
      if (++frames > 1) throw new Error('Decoder unavailable')
      return original.apply(this, args)
    }
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', {
      value: async () => {
        const canvas = document.createElement('canvas')
        const feed = canvas.captureStream(10)
        const track = feed.getVideoTracks()[0]
        Object.defineProperty(window, 'fixtureTrack', { get: () => track.readyState })
        canvas.getContext('2d')!.fillRect(0, 0, 4, 4)
        return feed
      },
    })
  })
  await page.getByRole('button', { name: 'Start camera' }).click()
  await expect(page.getByText(/Camera could not read the image/)).toBeVisible()
  await expect(page.getByRole('button', { name: 'Start camera' })).toBeEnabled()
  expect(await page.evaluate(() => Reflect.get(window, 'fixtureTrack'))).toBe('ended')
})
