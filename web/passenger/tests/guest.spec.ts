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
  respond: (body?: Entry) => { status?: number; json?: unknown; abort?: boolean },
) {
  return page.route('https://api.velox.test/**', async (route) => {
    const req = route.request()
    const headers = {
      'Access-Control-Allow-Origin': host,
      'Access-Control-Allow-Credentials': 'true',
      'Access-Control-Allow-Headers': 'content-type',
      'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    }
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204, headers })
    expect(req.headers().authorization).toBeUndefined()
    expect(req.headers().referer).toBeUndefined()
    expect(req.url()).toBe(req.method() === 'POST' ? api + '/songs' : api)
    const res = respond(req.method() === 'POST' ? req.postDataJSON() : undefined)
    if (res.abort) return route.abort()
    await route.fulfill({ status: res.status ?? 200, json: res.json ?? {}, headers })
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
