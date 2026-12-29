import { it, expect } from 'vitest'
import { parseRelease, secureOrigin } from './config'
import { parseInvite } from './invitations'
const origin = 'https://velox.test'
const token = 'x'.repeat(22)
const apk = {
  VITE_APK_PUBLISHED: 'true',
  VITE_RELEASE_ORIGIN: 'https://github.com',
  VITE_APK_VERSION: '1.2.3',
  VITE_APK_SHA256: 'f'.repeat(64),
  VITE_APK_PATH: '/iWasifAli/VELOX/releases/download/v1.2.3/velox.apk',
}
it('shows a release only with a safe absolute path and complete metadata', () => {
  expect(parseRelease(apk)?.url).toBe('https://github.com' + apk.VITE_APK_PATH)
  for (const name of Object.keys(apk)) expect(parseRelease({ ...apk, [name]: undefined })).toBeNull()
  for (const path of [
    '//foreign.test/file.apk',
    '/../v2.apk',
    '/file.apk?ref=1',
    '/file.exe',
    '/foo/%2f.apk',
    '/iWasifAli/VELOX/releases/download/v3.2.1/velox.apk',
  ]) {
    expect(parseRelease({ ...apk, VITE_APK_PATH: path })).toBeNull()
  }
})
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
