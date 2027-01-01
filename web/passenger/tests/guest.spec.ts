import { expect, test, type Page } from '@playwright/test'

const requestId = 'c649de4b-545c-42d1-9e17-e2f115df8afa'
const path = './#request=' + requestId
const api = 'https://api.velox.test/v1/passenger/requests/' + requestId
const host = 'http://127.0.0.1:5188'
const tracks = [
  { id: 'a', title: 'Night road', artist: 'Coastal route' },
  { id: 'b', title: 'Early light', artist: 'Eastbound' },
  { id: 'c', title: 'Short detour', artist: 'North loop' },
]
type Entry = { id: string; trackId: string; status: string }
function room() {
  return {
    label: 'Guest 4321',
    status: 'approved',
    expiresAt: new Date(Date.now() + 60000).toISOString(),
    tracks,
    requests: [] as Entry[],
  }
}
function mock(
  page: Page,
  respond: (body?: Entry) => {
    status?: number
    json?: unknown
    body?: string
    headers?: Record<string, string>
    abort?: boolean
  },
) {
  return page.route('https://api.velox.test/**', async (route) => {
    const req = route.request()
    const headers: Record<string, string> = {
      'Access-Control-Allow-Origin': host,
      'Access-Control-Allow-Credentials': 'true',
      'Access-Control-Allow-Headers': 'content-type',
      'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
      'Access-Control-Expose-Headers': 'Retry-After',
    }
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204, headers })
    expect(req.headers().authorization).toBeUndefined()
    expect(req.headers().referer).toBeUndefined()
    expect(req.url()).toBe(req.method() === 'POST' ? api + '/songs' : api)
    const res = respond(req.method() === 'POST' ? req.postDataJSON() : undefined)
    if (res.abort) return route.abort()
    const mergedHeaders = { ...headers, ...res.headers }
    if (res.body !== undefined) {
      await route.fulfill({
        status: res.status ?? 200,
        body: res.body,
        contentType: 'application/json',
        headers: mergedHeaders,
      })
      return
    }
    await route.fulfill({ status: res.status ?? 200, json: res.json ?? {}, headers: mergedHeaders })
  })
}

test('invalid links never contact the guest API or reuse the previous receipt', async ({
  page,
}) => {
  let calls = 0
  await mock(page, () => {
    calls++
    return { json: room() }
  })
  await page.goto(path)
  await expect(page.getByText('Night road')).toBeVisible()
  await page.evaluate(() => {
    location.hash = '#request=malformed'
  })
  await expect(page.getByRole('link', { name: 'Open scanner' })).toHaveAttribute('href', '/scan')
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Scan a music invitation' })).toBeVisible()
  await expect(page.getByRole('status')).not.toContainText(/park(ed|ing)?/i)
  expect(calls).toBe(1)
})

test('shows no music before admission, filters and confirms a request only after panel acknowledgement', async ({
  page,
}) => {
  const data = room()
  let admitted = false
  await mock(page, (song) => {
    if (!song) return { json: admitted ? data : { ...data, status: 'pending', tracks: [] } }
    const entry = { ...song, status: 'pending' }
    data.requests.push(entry)
    return { status: 202, json: entry }
  })
  await page.goto(path)
  await expect(page.getByText('Waiting for the driver')).toBeVisible()
  await expect(page.getByRole('status')).not.toContainText(/park(ed|ing)?/i)
  await expect(page.getByText(data.label)).toBeVisible()
  expect(new URL(page.url()).hash).toBe('')
  await expect(page.getByText('Night road')).toHaveCount(0)
  admitted = true
  const input = page.getByRole('searchbox')
  await input.fill('coastal')
  await expect(page.getByRole('listitem')).toHaveCount(1)
  await page.getByRole('button', { name: 'Request Night road' }).click()
  await expect(page.getByRole('button', { name: 'Pending Night road' })).toBeDisabled()
  data.requests[0].status = 'queued'
  await expect(page.getByRole('button', { name: 'Queued Night road' })).toBeDisabled()
  await page.getByRole('button', { name: 'Clear search' }).click()
  await page.getByRole('button', { name: /My requests/ }).click()
  await expect(page.getByRole('listitem')).toHaveCount(1)
  await page.reload()
  await expect(page.getByRole('button', { name: 'Queued Night road' })).toBeDisabled()
})

test('a lost submission can be retried with one UUID and revoked guests lose the list', async ({
  page,
}) => {
  const sent: Entry[] = []
  await mock(page, (song) => {
    if (!song) return { json: room() }
    if (song.trackId === 'b') return { status: 410 }
    sent.push(song)
    return sent.length === 1
      ? { abort: true }
      : { status: 202, json: { ...song, status: 'queued' } }
  })
  await page.goto(path)
  await page.getByRole('button', { name: 'Request Night road' }).click()
  await page.getByRole('button', { name: 'Retry Night road' }).click()
  await expect(page.getByRole('button', { name: 'Queued Night road' })).toBeVisible()
  expect(sent).toHaveLength(2)
  expect(sent[0]).toEqual(sent[1])
  expect(Object.keys(sent[0]).sort()).toEqual(['id', 'trackId'])
  await page.getByRole('button', { name: 'Request Early light' }).click()
  await expect(page.getByText('Session closed')).toBeVisible()
  await expect(page.getByRole('status')).not.toContainText(/park(ed|ing)?/i)
  await expect(page.getByRole('listitem')).toHaveCount(0)
  await page.reload()
  await expect(page.getByText('Scan a music invitation')).toBeVisible()
})

test('unavailable tracks are identified across phone, landscape and desktop layouts', async ({
  page,
}) => {
  await mock(page, (song) => (song ? { status: 409 } : { json: room() }))
  await page.goto(path)
  await page.getByRole('button', { name: 'Request Short detour' }).click()
  await expect(page.getByRole('button', { name: 'Unavailable Short detour' })).toBeDisabled()
  for (const [width, height] of [
    [320, 680],
    [390, 844],
    [800, 480],
    [1024, 600],
    [1440, 880],
  ]) {
    await page.setViewportSize({ width, height })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
})

test('denied access and expiry hide every track', async ({ page }) => {
  let denied = true
  await mock(page, () =>
    denied ? { status: 403 } : { json: { ...room(), expiresAt: new Date(0).toISOString() } },
  )
  await page.goto(path)
  await expect(page.getByText('Access declined')).toBeVisible()
  denied = false
  await page.goto('./?expired#request=' + requestId)
  await expect(page.getByText('Session expired')).toBeVisible()
  await expect(page.getByRole('status')).not.toContainText(/park(ed|ing)?/i)
  await expect(page.getByRole('listitem')).toHaveCount(0)
})

test('an unavailable API hides the list until a fresh guest read succeeds', async ({ page }) => {
  let broken = true
  await mock(page, () => (broken ? { status: 503 } : { json: room() }))
  await page.goto(path)
  await expect(page.getByText('Connection interrupted')).toBeVisible()
  await expect(page.getByRole('listitem')).toHaveCount(0)
  broken = false
  await page.getByRole('button', { name: 'Check again' }).click()
  await expect(page.getByText('Night road')).toBeVisible()
})

test('8-viewport responsive accessibility and keyboard-only journey', async ({ page }) => {
  const data = room()
  await mock(page, (song) => {
    if (!song) return { json: data }
    const entry = { ...song, status: 'queued' }
    data.requests.push(entry)
    return { status: 202, json: entry }
  })
  await page.goto(path)
  await expect(page.getByRole('heading', { name: 'Pick a song' })).toBeVisible()

  const viewports: [number, number][] = [
    [320, 640],
    [390, 844],
    [600, 1024],
    [768, 1024],
    [1024, 600],
    [1024, 768],
    [1440, 900],
    [1920, 720],
  ]

  for (const [width, height] of viewports) {
    await page.setViewportSize({ width, height })
    const noOverflow = await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    )
    expect(noOverflow, `horizontal overflow at ${width}x${height}`).toBe(true)

    await expect(page.getByRole('banner')).toBeVisible()
    await expect(page.getByRole('main')).toBeVisible()
    await expect(page.getByRole('region', { name: 'Shared music' })).toBeVisible()

    for (const locator of [
      page.getByRole('button', { name: /All songs/ }),
      page.getByRole('button', { name: /My requests/ }),
      page.getByRole('searchbox', { name: 'Search songs or artists' }),
      page.getByRole('button', { name: 'Request Night road' }),
    ]) {
      await expect(locator).toBeVisible()
      const box = await locator.boundingBox()
      expect(box, `missing bounding box at ${width}x${height}`).not.toBeNull()
      expect(box!.x, `left clipped at ${width}x${height}`).toBeGreaterThanOrEqual(0)
      expect(box!.x + box!.width, `right clipped at ${width}x${height}`).toBeLessThanOrEqual(
        width + 0.5,
      )
      expect(box!.height, `touch target < 44px at ${width}x${height}`).toBeGreaterThanOrEqual(44)
    }
  }

  // Keyboard-only Tab / Enter journey with visible focus indicator.
  await page.setViewportSize({ width: 1024, height: 768 })
  let reachedRequest = false
  for (let i = 0; i < 12; i++) {
    await page.keyboard.press('Tab')
    const focused = await page.evaluate(() => {
      const el = document.activeElement as HTMLElement | null
      if (!el) return null
      const style = getComputedStyle(el)
      return {
        label: el.getAttribute('aria-label') || el.textContent?.trim() || '',
        outlineWidth: parseFloat(style.outlineWidth || '0'),
        outlineStyle: style.outlineStyle,
      }
    })
    if (focused?.label === 'Request Night road') {
      expect(focused.outlineStyle).not.toBe('none')
      expect(focused.outlineWidth).toBeGreaterThan(0)
      reachedRequest = true
      break
    }
  }
  expect(reachedRequest).toBe(true)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('button', { name: 'Queued Night road' })).toBeDisabled()

  // Navigate back to "My requests" via Shift+Tab and activate with Enter.
  let reachedMine = false
  for (let i = 0; i < 10; i++) {
    await page.keyboard.press('Shift+Tab')
    const label = await page.evaluate(() => document.activeElement?.textContent?.trim() || '')
    if (label.startsWith('My requests')) {
      reachedMine = true
      break
    }
  }
  expect(reachedMine).toBe(true)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('button', { name: /My requests/ })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  await expect(page.getByRole('listitem')).toHaveCount(1)
})

test('privacy sentinels, headers, storage bounds and error body redaction', async ({ page }) => {
  const logs: string[] = []
  page.on('console', (msg) => logs.push(msg.text()))
  page.on('pageerror', (err) => logs.push(String(err)))

  let mode: 'ok' | '503' | '429' | '401' | '403' | '410' = 'ok'
  const sentinels = [
    'VELOX_SENTINEL_401_SECRET',
    'VELOX_SENTINEL_403_SECRET',
    'VELOX_SENTINEL_410_SECRET',
    'VELOX_SENTINEL_429_SECRET',
    'VELOX_SENTINEL_503_SECRET',
  ]

  await mock(page, () => {
    if (mode === 'ok') return { json: room() }
    const status = Number(mode)
    return {
      status,
      headers: status === 429 ? { 'Retry-After': '10' } : undefined,
      body: JSON.stringify({ error: `VELOX_SENTINEL_${mode}_SECRET`, detail: 'raw-backend-trace' }),
    }
  })

  await page.goto(path)
  await expect(page.getByText('Night road')).toBeVisible()

  // Verify privacy meta tags.
  await expect(page.locator('meta[name="referrer"]')).toHaveAttribute('content', 'no-referrer')
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', 'noindex,nofollow')

  // Verify storage bounds: zero localStorage, sessionStorage holds only the receipt.
  const storage = await page.evaluate(() => ({
    localKeys: Object.keys(localStorage),
    sessionEntries: Object.entries(sessionStorage),
  }))
  expect(storage.localKeys).toEqual([])
  expect(storage.sessionEntries).toEqual([['velox.passenger.receipt', requestId]])

  // Non-terminal errors: 503 and 429 must never leak response body sentinels.
  mode = '503'
  await page.goto('./?err503#request=' + requestId)
  await expect(page.getByText('Connection interrupted')).toBeVisible()

  mode = '429'
  await page.goto('./?err429#request=' + requestId)
  await expect(page.getByText('Taking a short break')).toBeVisible()

  // Terminal errors: 401, 403, 410 must clear sessionStorage and never leak body sentinels.
  for (const [statusMode, heading] of [
    ['401', 'Access declined'],
    ['403', 'Access declined'],
    ['410', 'Session closed'],
  ] as const) {
    mode = statusMode
    await page.goto(`./?err${statusMode}#request=${requestId}`)
    await expect(page.getByRole('heading', { name: heading })).toBeVisible()
    const afterTerminal = await page.evaluate(() => ({
      localLength: localStorage.length,
      sessionLength: sessionStorage.length,
      html: document.documentElement.innerHTML,
    }))
    expect(afterTerminal.localLength).toBe(0)
    expect(afterTerminal.sessionLength).toBe(0)
    for (const s of sentinels) {
      expect(afterTerminal.html).not.toContain(s)
    }
  }

  for (const s of sentinels) {
    expect(logs.join('\n')).not.toContain(s)
  }
})

test('passenger channel parity and Retry-After backoff enforcement', async ({ page }) => {
  await page.clock.install()

  const longRoom = () => ({ ...room(), expiresAt: new Date(Date.now() + 3_600_000).toISOString() })
  let calls = 0
  let scenario: 'ok' | 'huge429' | 'retry17' = 'ok'
  await mock(page, () => {
    calls++
    if (scenario === 'huge429') {
      return { status: 429, headers: { 'Retry-After': '9999999999' } }
    }
    if (scenario === 'retry17') {
      if (calls === 1) return { status: 429, headers: { 'Retry-After': '17' } }
      return { json: longRoom() }
    }
    return { json: longRoom() }
  })

  // 1. Channel parity in approved view: zero playback, download, or account controls.
  await page.goto(path)
  await expect(page.getByText('Night road')).toBeVisible()
  await expect(page.getByText('The driver controls playback.')).toBeVisible()
  await expect(page.locator('audio, video, a[download]')).toHaveCount(0)

  const controlNames = await page.evaluate(() =>
    Array.from(document.querySelectorAll('button, a, input')).map(
      (el) => el.getAttribute('aria-label') || el.textContent?.trim() || '',
    ),
  )
  for (const name of controlNames) {
    expect(name).not.toMatch(
      /\b(play|pause|skip|next|previous|volume|mute|download|sign in|log in|account|settings|admin)\b/i,
    )
  }

  // 2. Huge Retry-After (9999999999) must clamp and NOT busy-loop poll over 60s.
  calls = 0
  scenario = 'huge429'
  await page.goto('./?huge429#request=' + requestId)
  await expect(page.getByText('Taking a short break')).toBeVisible()
  expect(calls).toBe(1)
  await page.clock.runFor(60_000)
  expect(calls).toBe(1)

  // 3. Retry-After: 17 holds off for 16s and recovers after 17s.
  calls = 0
  scenario = 'retry17'
  await page.goto('./?retry17#request=' + requestId)
  await expect(page.getByText('Taking a short break')).toBeVisible()
  expect(calls).toBe(1)
  await page.clock.runFor(16_000)
  expect(calls).toBe(1)
  await page.clock.runFor(1_500)
  await expect(page.getByText('Night road')).toBeVisible()
  expect(calls).toBeGreaterThanOrEqual(2)
})
