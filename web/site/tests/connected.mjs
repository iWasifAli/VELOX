// Launched by the isolated SQLx test. Keep the reserved HTTPS origins in Chromium so it
// enforces cookie scope. Only the identity service and head-unit controls are simulated.
import assert from 'node:assert/strict'
import { execFile } from 'node:child_process'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createInterface } from 'node:readline'
import { promisify } from 'node:util'
import { chromium } from '@playwright/test'

const [root, port, java, classpath] = process.argv.slice(2)
assert.match(port, /^\d+$/)
const jwt = readFileSync(0, 'utf8')
const user = JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url').toString())
const service = 'http://127.0.0.1:' + port
const site = 'https://site.velox.test'
const identity = 'https://identity.velox.test'
const email = 'driver@example.test'
const browser = await chromium.launch({
  executablePath: process.env.CHROMIUM_PATH || (existsSync('/usr/bin/chromium') ? '/usr/bin/chromium' : undefined),
})
const unexpected = []
const panelName = 'Test panel'

async function client(driver) {
  const page = await browser.newPage({ viewport: { width: 390, height: 844 }, serviceWorkers: 'block' })
  page.setDefaultTimeout(60000)
  await page.route('**/*', async (route) => {
    const request = route.request()
    const { origin, pathname } = new URL(request.url())
    if (origin === site) {
      const asset = ['/login', '/account', '/scan', '/'].includes(pathname)
        ? 'index.html' : pathname === '/passenger/' ? 'passenger/index.html' : pathname
      if (/^(\/?(passenger\/)?assets\/[a-zA-Z0-9._-]+|(passenger\/)?index\.html|\/(mark\.svg|\w+\.webp))$/.test(asset))
        return route.fulfill({ path: join(root, asset), headers: { 'referrer-policy': 'no-referrer' } })
    }
    if (driver && origin === identity && request.method() === 'POST') {
      const headers = { 'access-control-allow-origin': site }
      if (pathname === '/auth/v1/otp') return route.fulfill({ headers, json: {} })
      if (pathname === '/auth/v1/verify') return route.fulfill({
        headers,
        json: { access_token: jwt, refresh_token: 'fixture-refresh', token_type: 'bearer',
          expires_at: user.exp, expires_in: user.exp - Math.floor(Date.now() / 1000), user: { id: user.sub, email } },
      })
    }
    if (origin === 'https://api.velox.test' && pathname.startsWith('/v1/')) {
      const headers = {}
      for (const name of ['origin', 'content-type', 'authorization', 'cookie']) {
        const value = await request.headerValue(name)
        if (value) headers[name] = value
      }
      if ((!driver && headers.authorization) || (driver && headers.cookie)) {
        unexpected.push('cross-role credentials')
        return route.abort()
      }
      const res = await fetch(service + pathname, { method: request.method(), headers,
        body: request.postDataBuffer(), redirect: 'error' })
      const responseHeaders = Object.fromEntries(res.headers)
      for (const name of ['content-length', 'transfer-encoding', 'connection']) delete responseHeaders[name]
      return route.fulfill({ status: res.status, headers: responseHeaders, body: Buffer.from(await res.arrayBuffer()) })
    }
    unexpected.push([request.method(), request.resourceType(), origin === identity ? 'identity' : 'unknown'])
    return route.abort()
  })
  return page
}

let device
async function panel(path, status, body) {
  const headers = {}
  if (device) headers.authorization = 'Bearer ' + device
  if (body) headers['content-type'] = 'application/json'
  const response = await fetch(service + '/v1/' + path, {
    method: body ? 'POST' : 'GET', headers, body: JSON.stringify(body), redirect: 'error',
  })
  assert.equal(response.status, status)
  return status === 204 ? null : response.json()
}

function checkOneWrite(before, after) {
  // Midnight UTC can fall on either side of the browser write.
  if (after.resetAtMs === before.resetAtMs) assert.equal(after.used, before.used + 1)
  else assert.ok(after.resetAtMs > before.resetAtMs && (after.used === 0 || after.used === 1))
}

const button = (page, name) => page.getByRole('button', { name })
let stage = 'loading the browser'
try {
  const driver = await client(true)
  const passenger = await client(false)
  stage = 'approving the parked panel'
  const pairing = await panel('auth/pairing', 201, { panelName })
  await driver.goto(site + '/scan#pair=' + pairing.token)
  await driver.getByRole('link', { name: 'Log in to review' }).click()
  await driver.getByLabel('Email address').fill(email)
  await button(driver, 'Send login code').click()
  await driver.getByLabel('Verification code').fill('123456')
  await button(driver, 'Verify code').click()
  await driver.getByRole('heading', { name: panelName }).waitFor()
  const exchange = 'auth/pairing/' + pairing.token + '/exchange'
  await panel(exchange, 202, { proof: pairing.proof })
  await button(driver, 'Approve sign-in').click()
  await driver.getByText(/Panel sign-in approved/).waitFor()
  const registered = await panel(exchange, 200, { proof: pairing.proof })
  device = registered.accessToken

  stage = 'requesting passenger access'
  const session = await panel('passenger/sessions', 201, { panelName,
    tracks: [{ id: 'one', title: 'First title', artist: 'Test artist' }] })
  const host = 'passenger/sessions/' + session.sessionId
  const invite = await panel(host + '/invitations', 201, {})
  await passenger.goto(site + '/scan#join=' + invite.token)
  await button(passenger, 'Request to join').click()
  await passenger.getByRole('link', { name: 'Open music session' }).click()
  await passenger.getByText(/Waiting for/i).first().waitFor()
  assert.equal(await passenger.getByText('First title').count(), 0)
  const { guests } = await panel(host, 200)
  assert.equal(guests.length, 1)
  assert.equal(guests[0].status, 'pending')

  stage = 'admitting the guest and confirming a song'
  await panel(host + '/guests/' + guests[0].requestId, 204, { status: 'approved' })
  await button(passenger, 'Request First title').click()
  await button(passenger, 'Pending First title').waitFor()
  const queued = (await panel(host, 200)).requests
  assert.equal(queued.length, 1)
  assert.equal(queued[0].trackId, 'one')
  await panel(host + '/songs/' + queued[0].id, 204, { status: 'queued' })
  await button(passenger, 'Queued First title').waitFor()

  stage = 'reviewing a panel backup in the signed-in browser'
  await driver.goto(site + '/account')
  await button(driver, 'Cockpit settings').click()
  const settings = driver.getByRole('region', { name: 'Cockpit settings' })
  const appearance = settings.getByRole('group', { name: 'Appearance' })
  const controls = settings.getByRole('group', { name: 'Driving controls' })
  await appearance.getByText('No panels enabled').waitFor()
  assert.ok((await settings.innerText()).includes('Preview local backup'))
  assert.equal(await settings.getByText('Restore on this panel').count(), 0)
  const grant = await panel('sync/consent', 200, {
    category: 'appearance', version: 0, enabled: true, erase: false,
  })
  const change = {
    category: 'appearance', recordId: 'default', version: grant.version,
    baseRevision: 0, mutationId: crypto.randomUUID(), resolve: false,
    value: { theme: 'Elegant', light: 'Night', brightness: 85 },
  }
  const saved = await panel('sync', 200, change)
  assert.equal(saved.status, 'complete')
  await button(settings, 'Refresh settings').click()
  await appearance.getByText('1 panel enabled').waitFor()
  await appearance.getByText('Elegant').waitFor()
  await settings.getByText('Restore on this panel').waitFor()
  assert.ok((await appearance.innerText()).includes('Revision ' + saved.revision))
  await controls.getByText('No panels enabled').waitFor()

  stage = 'reviewing and saving the theme and startup animation in the signed-in browser'
  const edit = button(settings, 'Edit appearance')
  await edit.click()
  const dialog = driver.getByRole('dialog')
  const startup = dialog.getByRole('switch', { name: 'Startup animation', exact: true })
  assert.ok(await startup.isChecked())
  await startup.click()
  await dialog.getByRole('radio', { name: 'Clean', exact: true }).click()
  await button(dialog, 'Review changes').click()
  await dialog.getByText('Startup animation off', { exact: true }).waitFor()
  const before = (await panel('sync', 200)).dailyWrites
  await button(dialog, 'Save to cloud').click()
  await settings.getByText(/Saved to cloud/).waitFor()
  await appearance.getByText('Clean', { exact: true }).waitFor()
  const revision = saved.revision + 1
  assert.ok((await appearance.innerText()).includes('Revision ' + revision))

  stage = 'retrieving the browser edit on the original panel'
  assert.deepEqual(await panel('sync/revisions', 200), { appearance: String(revision) })
  const updated = await panel('sync/pull', 200, {
    category: change.category, version: grant.version, cursor: saved.revision,
  })
  assert.deepEqual(updated.records, [{
    recordId: change.recordId, revision, value: { ...change.value, theme: 'Clean', skipStartupAnimation: true }, alternatives: [],
  }])
  checkOneWrite(before, (await panel('sync', 200)).dailyWrites)

  stage = 'authorizing and uploading driving controls on the panel'
  const controlsGrant = await panel('sync/consent', 200, {
    category: 'controls', version: 0, enabled: true, erase: false,
  })
  const order = ['Voice', 'Home', 'Maps', 'Softer', 'Louder', 'Mute', 'Play', 'Next']
  const original = await panel('sync', 200, {
    category: 'controls', recordId: 'default', version: controlsGrant.version,
    baseRevision: 0, mutationId: crypto.randomUUID(), resolve: false,
    value: { miles: false, rightDriver: false, order },
  })
  assert.equal(original.status, 'complete')
  await button(settings, 'Refresh settings').click()
  await controls.getByText('1 panel enabled').waitFor()
  await controls.getByText('Kilometers', { exact: true }).waitFor()
  assert.ok((await controls.innerText()).includes('Left-hand drive'))

  stage = 'reviewing and saving driving controls in the signed-in browser'
  const editControls = button(settings, 'Edit driving controls')
  await editControls.click()
  await dialog.getByRole('radio', { name: 'Miles', exact: true }).click()
  await dialog.getByRole('radio', { name: 'Right', exact: true }).click()
  await button(dialog, 'Select Home').click()
  await button(dialog, 'Move Home earlier').click()
  await button(dialog, 'Review changes').click()
  const beforeControls = (await panel('sync', 200)).dailyWrites
  await button(dialog, 'Save to cloud').click()
  await controls.getByText('Miles', { exact: true }).waitFor()
  await settings.getByText(/Saved to cloud/).waitFor()
  const controlsRevision = original.revision + 1
  const summary = await controls.innerText()
  assert.ok(summary.includes('Right-hand drive') && summary.includes('Revision ' + controlsRevision))

  stage = 'retrieving the saved units, driver side and dock order on the panel'
  assert.deepEqual(await panel('sync/revisions', 200), {
    appearance: String(revision), controls: String(controlsRevision),
  })
  const result = await panel('sync/pull', 200, {
    category: 'controls', version: controlsGrant.version, cursor: original.revision,
  })
  assert.deepEqual(result.records, [{
    recordId: 'default', revision: controlsRevision, alternatives: [],
    value: { miles: true, rightDriver: true, order: ['Home', 'Voice', ...order.slice(2)] },
  }])
  if (java) {
    stage = 'checking the saved appearance and controls using the Kotlin backup client'
    // Keep the panel token out of command lines, browser storage and test logs.
    const restore = promisify(execFile)(java, ['-Xmx384m', '-cp', classpath, 'work.velox.launcher.sync.BrowserRestore'], {
      encoding: 'utf8', timeout: 90_000, killSignal: 'SIGKILL', env: {},
    })
    const child = restore.child
    child.stdin.on('error', () => child.kill('SIGKILL'))
    const confirmed = 'restored appearance and controls\n'

    async function save(editor, group, choice, lighting, enableStartup = false) {
      await editor.click()
      if (enableStartup) {
        assert.ok(!await startup.isChecked())
        await startup.click()
      }
      await dialog.getByRole('radio', { name: choice, exact: true }).click()
      if (lighting) await dialog.getByRole('radio', { name: lighting, exact: true }).click()
      await button(dialog, 'Review changes').click()
      const usage = (await panel('sync', 200)).dailyWrites
      await button(dialog, 'Save to cloud').click()
      await settings.getByText(/Saved to cloud/).waitFor()
      await group.getByText(choice, { exact: true }).waitFor()
      checkOneWrite(usage, (await panel('sync', 200)).dailyWrites)
    }

    async function sendEdits() {
      const lines = createInterface({ input: child.stdout })[Symbol.asyncIterator]()
      child.stdin.write([port, registered.deviceId, device, revision, controlsRevision, ''].join('\n'))
      assert.ok((await lines.next()).value === 'ready')
      checkOneWrite(beforeControls, (await panel('sync', 200)).dailyWrites)
      stage = 'editing both categories while the panel accepts only appearance'
      await save(edit, appearance, 'Modern')
      await save(editControls, controls, 'Kilometers')
      child.stdin.write('inspect\n')
      assert.ok((await lines.next()).value === 'seen')
      stage = 'superseding the advertised appearance before the panel applies it'
      await save(edit, appearance, 'Clean', 'Day', true)
      child.stdin.end('apply\n')
    }

    try {
      const [{ stdout }] = await Promise.all([restore, sendEdits()])
      assert.ok(stdout === 'ready\nseen\n' + confirmed)
      process.stdout.write(confirmed)
    } finally {
      if (child.exitCode === null && child.signalCode === null) child.kill('SIGKILL')
      await restore.catch(() => {})
    }
  } else {
    checkOneWrite(beforeControls, (await panel('sync', 200)).dailyWrites)
  }

  stage = 'receiving a competing offline version after the browser edit'
  const conflict = await panel('sync', 200, {
    ...change, baseRevision: saved.revision, mutationId: crypto.randomUUID(), value: { theme: 'Sport', light: 'Day' },
  })
  assert.equal(conflict.status, 'conflict')
  assert.deepEqual((await panel('sync', 200)).categories.controls, controlsGrant)
  await appearance.getByText('Sport').waitFor()
  await appearance.getByText('Clean', { exact: true }).waitFor()
  assert.equal(await edit.count(), 0)
  await controls.getByText('1 panel enabled').waitFor()
  await editControls.waitFor()

  stage = 'keeping the competing theme and pulling only the confirmed choice'
  const resolveTheme = button(settings, 'Resolve appearance')
  await resolveTheme.click()
  await dialog.getByRole('radio', { name: /Sport/ }).click()
  await button(dialog, 'Review choice').click()
  const beforeResolution = (await panel('sync', 200)).dailyWrites
  await button(dialog, 'Keep this copy').click()
  await settings.getByText(/Saved to cloud/).waitFor()
  await edit.waitFor()
  await appearance.getByText('Sport').waitFor()
  assert.equal(await resolveTheme.count(), 0)
  checkOneWrite(beforeResolution, (await panel('sync', 200)).dailyWrites)
  const resolved = await panel('sync/pull', 200, {
    category: change.category, version: grant.version, cursor: conflict.revision,
  })
  assert.deepEqual(resolved.records, [{
    recordId: change.recordId, revision: conflict.revision + 1,
    value: { theme: 'Sport', light: 'Day' }, alternatives: [],
  }])

  stage = 'reviewing a competing controls deletion and a later offline theme'
  const deletion = await panel('sync', 200, {
    category: 'controls', recordId: 'default', version: controlsGrant.version,
    baseRevision: original.revision, mutationId: crypto.randomUUID(), resolve: false, value: null,
  })
  assert.equal(deletion.status, 'conflict')
  const later = await panel('sync', 200, {
    ...change, baseRevision: revision, mutationId: crypto.randomUUID(), value: updated.records[0].value,
  })
  assert.equal(later.status, 'conflict')
  await button(settings, 'Refresh settings').click()
  await resolveTheme.waitFor()
  await button(settings, 'Resolve driving controls').click()
  await dialog.getByRole('radio', { name: /Deleted/ }).click()
  await button(dialog, 'Review choice').click()
  await dialog.getByText(/resets this category/).waitFor()
  const beforeDeletion = (await panel('sync', 200)).dailyWrites
  await button(dialog, 'Keep deletion').click()
  await settings.getByText(/Saved to cloud/).waitFor()
  await controls.getByText('Deleted').waitFor()
  assert.equal(await controls.getByRole('button').count(), 0)
  checkOneWrite(beforeDeletion, (await panel('sync', 200)).dailyWrites)
  assert.deepEqual(await panel('sync/revisions', 200), {
    appearance: String(later.revision), controls: String(later.revision + 1),
  })
  const removed = await panel('sync/pull', 200, {
    category: 'controls', version: controlsGrant.version, cursor: deletion.revision,
  })
  assert.deepEqual(removed.records, [{
    recordId: 'default', revision: later.revision + 1, value: null, alternatives: [],
  }])
  // The panel can make a new backup after the confirmed deletion.
  const replacement = await panel('sync', 200, {
    category: 'controls', recordId: 'default', version: controlsGrant.version,
    baseRevision: removed.records[0].revision, mutationId: crypto.randomUUID(),
    resolve: false, value: result.records[0].value,
  })
  assert.equal(replacement.status, 'complete')
  await button(settings, 'Refresh settings').click()
  await editControls.waitFor()
  await resolveTheme.waitFor()

  stage = 'revoking the panel and closing guest access'
  await button(driver, 'Linked panels').click()
  await button(driver, /Revoke Test panel/).click()
  await button(driver, 'Revoke access').click()
  await driver.getByText(/Access revoked/).waitFor()
  stage = 'checking revoked panel credentials'
  await panel(host, 401)
  await panel('sync', 401)
  await panel('sync/revisions', 401)
  await button(settings, 'Refresh settings').click()
  await appearance.getByText('No panels enabled').waitFor()
  await appearance.getByText('Clean', { exact: true }).waitFor()
  await appearance.getByText('Sport').waitFor()
  assert.equal(await edit.count(), 0)
  assert.equal(await resolveTheme.count(), 0)
  await controls.getByText('No panels enabled').waitFor()
  await controls.getByText('Miles', { exact: true }).waitFor()
  assert.equal(await editControls.count(), 0)
  stage = 'checking that a guest loses access'
  await passenger.getByText('Session closed').waitFor()
  assert.equal(await passenger.getByText('First title').count(), 0)
  assert.deepEqual(unexpected, [])
} catch (error) {
  // Browser error details can include invitation URLs. Keep the transcript free of them.
  console.error('Connected browser test failed while ' + stage, error.name, typeof error.actual === 'number' ? error.actual : '', unexpected)
  process.exitCode = 1
} finally {
  await browser.close()
}
