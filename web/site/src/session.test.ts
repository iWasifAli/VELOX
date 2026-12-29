import type { SupabaseClient } from '@supabase/supabase-js'
import { afterEach, expect, test, vi } from 'vitest'
import { endSession, timerDelay } from './session'

afterEach(() => {
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

test('a stalled provider cannot block local sign-out beyond five seconds', async () => {
  vi.useFakeTimers()
  const replace = vi.fn()
  const storage = { removeItem: vi.fn(), setItem: vi.fn() }
  vi.stubGlobal('window', { location: { replace }, setTimeout })
  vi.stubGlobal('sessionStorage', storage)
  const signOut = vi.fn(() => new Promise(() => {}))
  const operation = endSession({ auth: { signOut } } as unknown as SupabaseClient)
  await vi.advanceTimersByTimeAsync(5000)
  await operation
  expect(signOut).toHaveBeenCalledWith({ scope: 'local' })
  expect(storage.removeItem.mock.calls).toEqual([['velox.session'], ['velox.scan']])
  expect(storage.setItem).toHaveBeenCalledWith('velox.signout-warning', '1')
  expect(replace).toHaveBeenCalledWith('/login')
})

test('accepted deletion redirects with a warning even when storage and logout throw', async () => {
  const replace = vi.fn()
  const blocked = vi.fn(() => { throw new Error('Access denied') })
  vi.stubGlobal('window', { location: { replace }, setTimeout })
  vi.stubGlobal('sessionStorage', { removeItem: blocked, setItem: blocked })
  const client = { auth: { admin: { signOut: blocked } } } as unknown as SupabaseClient
  await endSession(client, 'deleted-user')
  expect(blocked).toHaveBeenCalledWith('deleted-user', 'global')
  expect(blocked).toHaveBeenCalledWith('velox.session')
  expect(blocked).toHaveBeenCalledWith('velox.scan')
  expect(replace).toHaveBeenCalledWith('/login#closed-warning')
})

test('far future QR and account deadlines do not overflow the browser timer', () => {
  expect(timerDelay(Date.now() + 3_000_000_000)).toBe(2_147_483_647)
  expect(timerDelay(Date.now() - 1)).toBe(0)
})
