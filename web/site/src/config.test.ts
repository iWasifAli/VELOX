import { it, expect } from 'vitest'
import { secureOrigin } from './config'
import { parseInvite } from './invitations'
const origin = 'https://velox.test'
const token = 'x'.repeat(22)
it('requires a clean HTTPS origin', () => {
  expect(secureOrigin(origin)).toBe(origin)
  for (const value of ['http://velox.test', origin + '/', origin + '#hash', 'https://user@velox.test'])
    expect(secureOrigin(value)).toBeNull()
})
it('accepts exactly one valid first-party scan purpose', () => {
  for (const purpose of ['pair', 'join']) {
    for (const length of [21, 22, 128, 129]) {
      const value = 'a'.repeat(length)
      expect(parseInvite(origin + '/scan#' + purpose + '=' + value, origin)).toEqual(
        length >= 22 && length <= 128 ? { purpose, token: value } : null,
      )
    }
  }
  for (const link of [
    'https://foreign.test/scan#pair=' + token,
    origin + '/scan#join=' + token + '&pair=' + token,
    origin + '/scan?pair=' + token,
  ]) {
    expect(parseInvite(link, origin)).toBeNull()
  }
})
