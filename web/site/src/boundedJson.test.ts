import { afterEach, describe, expect, it, vi } from 'vitest'
import { readBoundedJson, ResponseTooLargeError } from './boundedJson'
import { inventory, MAX_LINKED_DEVICES } from './LinkedPanels'
import { collectExportParts, ExportLimitError, type ExportCursor, type ExportPage } from './AccountPrivacy'

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  vi.resetModules()
})

describe('readBoundedJson', () => {
  it('rejects oversized Content-Length without reading the stream and cancels body', async () => {
    let pulled = false
    let cancelled = false
    const stream = new ReadableStream<Uint8Array>({
      pull() {
        pulled = true
      },
      cancel() {
        cancelled = true
      },
    })
    const response = new Response(stream, { headers: { 'content-length': '1025' } })
    await expect(readBoundedJson(response, 1024)).rejects.toBeInstanceOf(ResponseTooLargeError)
    expect(pulled).toBe(false)
    expect(cancelled).toBe(true)
  })

  it('rejects invalid or negative Content-Length headers', async () => {
    for (const bad of ['-1', '12abc', '1.5', '']) {
      const response = new Response('{"ok":true}', { headers: { 'content-length': bad } })
      await expect(readBoundedJson(response, 1024)).rejects.toBeInstanceOf(ResponseTooLargeError)
    }
  })

  it('rejects oversized chunked stream without Content-Length and cancels reader', async () => {
    let cancelled = false
    const encoder = new TextEncoder()
    let index = 0
    const chunks = [encoder.encode('{"a":"' + 'x'.repeat(40)), encoder.encode('y'.repeat(40) + '"}')]
    const stream = new ReadableStream<Uint8Array>({
      pull(controller) {
        if (index < chunks.length) controller.enqueue(chunks[index++])
        else controller.close()
      },
      cancel() {
        cancelled = true
      },
    })
    const response = new Response(stream)
    await expect(readBoundedJson(response, 50)).rejects.toBeInstanceOf(ResponseTooLargeError)
    expect(cancelled).toBe(true)
  })

  it('rejects spoofed small Content-Length when streamed bytes exceed limit', async () => {
    let cancelled = false
    const stream = new ReadableStream<Uint8Array>({
      pull(controller) {
        controller.enqueue(new TextEncoder().encode('{"a":"' + 'z'.repeat(80) + '"}'))
      },
      cancel() {
        cancelled = true
      },
    })
    const response = new Response(stream, { headers: { 'content-length': '10' } })
    await expect(readBoundedJson(response, 32)).rejects.toBeInstanceOf(ResponseTooLargeError)
    expect(cancelled).toBe(true)
  })

  it('accepts exact-limit payloads for both streamed and null-body fallback responses', async () => {
    const payload = '{"ok":true}'
    const size = new TextEncoder().encode(payload).byteLength
    expect(await readBoundedJson(new Response(payload), size)).toEqual({ ok: true })
    const minimal = {
      headers: new Headers(),
      body: null,
      arrayBuffer: async () => new TextEncoder().encode(payload).buffer,
    } as unknown as Response
    expect(await readBoundedJson(minimal, size)).toEqual({ ok: true })
    await expect(readBoundedJson(minimal, size - 1)).rejects.toBeInstanceOf(ResponseTooLargeError)
  })

  it('rejects invalid UTF-8 and invalid JSON', async () => {
    const badUtf8 = new Response(new Uint8Array([0xff, 0xfe, 0xfd]))
    await expect(readBoundedJson(badUtf8, 64)).rejects.toThrow()
    const badJson = new Response('{not-json')
    await expect(readBoundedJson(badJson, 64)).rejects.toThrow()
  })
})

describe('LinkedPanels inventory device cap', () => {
  const makeDevice = (index: number) => ({
    deviceId: `00000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
    panelName: `Panel ${index}`,
    expiresAt: '2027-01-01T00:00:00Z',
  })

  it('accepts up to 100 unique devices and rejects more than 100', () => {
    expect(MAX_LINKED_DEVICES).toBe(100)
    const atCap = Array.from({ length: 100 }, (_, i) => makeDevice(i))
    expect(inventory.safeParse({ devices: atCap }).success).toBe(true)
    const overCap = Array.from({ length: 101 }, (_, i) => makeDevice(i))
    expect(inventory.safeParse({ devices: overCap }).success).toBe(false)
  })
})

describe('AccountPrivacy collectExportParts ceilings', () => {
  const account = { id: 'driver-1', email: 'driver@example.test' }
  const allSections = ['panels', 'passengerSessions', 'usage', 'overrides', 'permissions', 'backups'] as const

  it('stops cleanly at the page ceiling without completing export', async () => {
    let calls = 0
    const fetchPage = async (next: ExportCursor | null): Promise<ExportPage> => {
      calls += 1
      return {
        accountId: account.id,
        email: account.email,
        section: 'panels',
        entries: [{ id: calls }],
        next: { section: 'panels', revision: 1, offset: (next?.offset ?? 0) + 1 },
      }
    }
    await expect(
      collectExportParts(fetchPage, account, { maxPages: 3, maxBytes: 1024 * 1024 }),
    ).rejects.toBeInstanceOf(ExportLimitError)
    expect(calls).toBe(3)
  })

  it('stops cleanly at the byte ceiling without completing export', async () => {
    let calls = 0
    const fetchPage = async (next: ExportCursor | null): Promise<ExportPage> => {
      calls += 1
      return {
        accountId: account.id,
        email: account.email,
        section: 'panels',
        entries: [{ blob: 'x'.repeat(200) }],
        next: { section: 'panels', revision: 1, offset: (next?.offset ?? 0) + 1 },
      }
    }
    await expect(
      collectExportParts(fetchPage, account, { maxPages: 10, maxBytes: 500 }),
    ).rejects.toBeInstanceOf(ExportLimitError)
    expect(calls).toBeLessThanOrEqual(2)
  })

  it('assembles a valid multi-section JSON export when within limits', async () => {
    const fetchPage = async (next: ExportCursor | null): Promise<ExportPage> => {
      const idx = next ? allSections.indexOf(next.section) : 0
      const section = allSections[idx]
      const following = allSections[idx + 1]
      return {
        accountId: account.id,
        email: account.email,
        section,
        entries: [{ section }],
        next: following ? { section: following, revision: 1, offset: 0 } : null,
      }
    }
    const parts = await collectExportParts(fetchPage, account, { maxPages: 10, maxBytes: 1024 * 1024 })
    const text = await new Blob(parts).text()
    const parsed = JSON.parse(text)
    expect(parsed.format).toBe('velox-1')
    expect(parsed.pages).toHaveLength(allSections.length)
  })
})

describe('invitations.connect bounded JSON enforcement', () => {
  it('rejects oversized invitation responses cleanly', async () => {
    vi.stubEnv('VITE_API_ORIGIN', 'https://api.velox.test')
    vi.stubGlobal('fetch', vi.fn(async () => new Response('{"panelName":"' + 'a'.repeat(20_000) + '"}', { status: 200 })))
    const { ResponseTooLargeError: FreshResponseTooLargeError } = await import('./boundedJson')
    const { connect } = await import('./invitations')
    await expect(
      connect({ purpose: 'join', token: 'a'.repeat(32) }, undefined, false, new AbortController().signal),
    ).rejects.toBeInstanceOf(FreshResponseTooLargeError)
  })
})
