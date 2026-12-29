import { expect, test } from 'vitest'
import { connections } from '../../connect-policy'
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

test('only scanner documents can request camera access', () => {
  for (const path of ['/', '/account', '/scan', '/scan/', '/scan/other', '/passenger/', '/login']) {
    const applicable = headers.filter(rule => new RegExp('^' + rule.source + '$').test(path))
      .flatMap(rule => rule.headers)
    const policies = applicable.filter(rule => rule.key === 'Permissions-Policy')
    expect(policies).toHaveLength(1)
    expect(policies[0].value.includes('camera=(self)')).toBe(['/scan', '/scan/'].includes(path))
    expect(applicable.find(rule => rule.key === 'X-Frame-Options')?.value).toBe('DENY')
    expect(applicable.find(rule => rule.key === 'Cross-Origin-Opener-Policy')?.value).toBe('same-origin')
    expect(applicable.find(rule => rule.key === 'Content-Security-Policy')?.value).toContain("base-uri 'none'")
  }
})
