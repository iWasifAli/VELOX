import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const ROOT = resolve(import.meta.dirname, '..')

describe('admin deployment security configuration', () => {
  it('sets strict security and no-store headers in vercel.json', () => {
    const config = JSON.parse(readFileSync(resolve(ROOT, 'vercel.json'), 'utf8')) as {
      headers: Array<{ source: string; headers: Array<{ key: string; value: string }> }>
    }
    const globalRule = config.headers.find((rule) => rule.source === '/(.*)')
    expect(globalRule).toBeDefined()

    const map = new Map(globalRule!.headers.map((h) => [h.key, h.value]))
    expect(map.get('Cache-Control')).toBe('private, no-store')
    expect(map.get('X-Content-Type-Options')).toBe('nosniff')
    expect(map.get('X-Frame-Options')).toBe('DENY')
    expect(map.get('Cross-Origin-Opener-Policy')).toBe('same-origin')
    expect(map.get('Referrer-Policy')).toBe('no-referrer')
    expect(map.get('Permissions-Policy')).toBe('camera=(), microphone=(), geolocation=()')

    const csp = map.get('Content-Security-Policy') ?? ''
    expect(csp).toContain("default-src 'self'")
    expect(csp).toContain("script-src 'self'")
    expect(csp).toContain("connect-src 'self'")
    expect(csp).toContain("frame-ancestors 'none'")
    expect(csp).toContain("base-uri 'none'")
    expect(csp).toContain("object-src 'none'")
    expect(csp).toContain("form-action 'self'")
    expect(csp).not.toContain('unsafe-eval')
  })

  it('sets noindex and no-referrer meta tags in index.html', () => {
    const html = readFileSync(resolve(ROOT, 'index.html'), 'utf8')
    expect(html).toContain('<meta name="robots" content="noindex,nofollow,noarchive" />')
    expect(html).toContain('<meta name="referrer" content="no-referrer" />')
  })
})
