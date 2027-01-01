import { spawnSync } from 'node:child_process'
import { mkdtempSync, readdirSync, readFileSync, rmSync, statSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { expect, test } from 'vitest'
import { connections, publishableKey } from '../../connect-policy'
import { headers } from '../vercel.json'

test('only explicit production API origins join the same-origin connection policy', () => {
  const api = 'https://api.velox.test'
  const identity = 'https://identity.velox.test'
  const policy = (...hosts: string[]) => connections(...hosts).transformIndexHtml()[0].attrs.content
  expect(policy()).toBe("connect-src 'self'")
  expect(policy(api)).toBe("connect-src 'self' " + api)
  expect(policy(api, identity)).toBe("connect-src 'self' " + api + ' ' + identity)
  for (const bad of ['http://api.test', 'https://*.test', api + '/path', api + '; img-src *', 'https://user@api.test'])
    expect(() => policy(bad)).toThrow()
})

test('publishableKey accepts blank or valid sb_publishable_ keys and rejects secrets or malformed keys', () => {
  expect(() => publishableKey(undefined)).not.toThrow()
  expect(() => publishableKey('')).not.toThrow()
  expect(() => publishableKey('sb_publishable_browser_fixture')).not.toThrow()
  for (const bad of [
    'sb_secret_1234567890abcdef',
    'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.sig',
    'sb_publishable_short',
    'sb_publishable_bad space',
    'sb_publishable_' + 'a'.repeat(201),
  ]) {
    expect(() => publishableKey(bad)).toThrow(/sb_publishable_/)
  }
})

test('vite build fails closed when VITE_SUPABASE_PUBLISHABLE_KEY contains a secret key', () => {
  const secret = 'sb_secret_fixture_must_fail_12345'
  const outDir = mkdtempSync(join(tmpdir(), 'velox-site-sec1-'))
  try {
    const result = spawnSync(
      process.execPath,
      [resolve('node_modules/vite/bin/vite.js'), 'build', '--outDir', outDir],
      {
        cwd: resolve('.'),
        env: { ...process.env, VITE_SUPABASE_PUBLISHABLE_KEY: secret },
        encoding: 'utf8',
      },
    )
    expect(result.status).not.toBe(0)
    const walk = (dir: string): string[] =>
      readdirSync(dir).flatMap((entry) => {
        const full = join(dir, entry)
        return statSync(full).isDirectory() ? walk(full) : [full]
      })
    for (const file of walk(outDir)) {
      expect(readFileSync(file, 'utf8')).not.toContain(secret)
    }
  } finally {
    rmSync(outDir, { recursive: true, force: true })
  }
})

test('only scanner documents can request camera access and all routes enforce security headers', () => {
  for (const path of ['/', '/account', '/scan', '/scan/', '/scan/other', '/passenger/', '/login']) {
    const applicable = headers.filter(rule => new RegExp('^' + rule.source + '$').test(path))
      .flatMap(rule => rule.headers)
    const policies = applicable.filter(rule => rule.key === 'Permissions-Policy')
    expect(policies).toHaveLength(1)
    const isScan = ['/scan', '/scan/'].includes(path)
    expect(policies[0].value.includes('camera=(self)')).toBe(isScan)
    expect(policies[0].value.includes('camera=()')).toBe(!isScan)
    expect(policies[0].value).toContain('microphone=()')
    expect(policies[0].value).toContain('geolocation=()')
    expect(applicable.find(rule => rule.key === 'Referrer-Policy')?.value).toBe('no-referrer')
    expect(applicable.find(rule => rule.key === 'X-Content-Type-Options')?.value).toBe('nosniff')
    expect(applicable.find(rule => rule.key === 'X-Frame-Options')?.value).toBe('DENY')
    expect(applicable.find(rule => rule.key === 'Cross-Origin-Opener-Policy')?.value).toBe('same-origin')
    expect(applicable.find(rule => rule.key === 'Content-Security-Policy')?.value).toContain("base-uri 'none'")
  }
})
