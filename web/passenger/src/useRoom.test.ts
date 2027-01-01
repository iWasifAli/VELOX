import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { HttpError, MAX_RETRY_SECONDS, parseRetryAfter, type Room } from './api'
import {
  MAX_TIMEOUT_MS,
  createRoomController,
  scheduleUntil,
  timerDelay,
  type RoomSnapshot,
} from './useRoom'

const url = 'https://api.velox.test/v1/passenger/requests/0bb2b1bc-fb3d-430a-820b-887c0b04a715'
const track = { id: 't-1', title: 'Night road', artist: 'Coastal route' }

function makeRoom(overrides: Partial<Room> = {}): Room {
  return {
    status: 'approved',
    label: 'Guest 4321',
    expiresAt: new Date(Date.now() + 60_000).toISOString(),
    tracks: [track],
    requests: [],
    ...overrides,
  }
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2030-01-01T00:00:00.000Z'))
})

afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('timerDelay and scheduleUntil (W1)', () => {
  test('clamps delays to [0, MAX_TIMEOUT_MS] and re-arms across 30-day deadlines', () => {
    const now = Date.now()
    expect(timerDelay(now - 500, now)).toBe(0)
    expect(timerDelay(now + 5_000, now)).toBe(5_000)
    expect(timerDelay(now + 30 * 86_400_000, now)).toBe(MAX_TIMEOUT_MS)

    const delays: number[] = []
    const onDue = vi.fn()
    const deadline = now + 30 * 86_400_000
    const cancel = scheduleUntil(
      deadline,
      onDue,
      (fn, delay) => {
        delays.push(delay)
        return setTimeout(fn, delay)
      },
      (id) => clearTimeout(id),
    )

    expect(delays).toEqual([MAX_TIMEOUT_MS])
    vi.advanceTimersByTime(MAX_TIMEOUT_MS)
    expect(onDue).not.toHaveBeenCalled()
    expect(delays).toHaveLength(2)
    expect(delays[1]).toBe(30 * 86_400_000 - MAX_TIMEOUT_MS)

    vi.advanceTimersByTime(delays[1])
    expect(onDue).toHaveBeenCalledTimes(1)
    cancel()
  })
})

describe('createRoomController (S5 & W1)', () => {
  test('hides catalog, clears requests, forgets receipt and stops polling when room expires', async () => {
    const forgetReceipt = vi.fn()
    const expiresAt = new Date(Date.now() + 15_000).toISOString()
    const getRoom = vi.fn(async () =>
      makeRoom({
        expiresAt,
        requests: [
          { id: '11111111-1111-4111-8111-111111111111', trackId: track.id, status: 'queued' },
        ],
      }),
    )
    let latest: RoomSnapshot | undefined
    const controller = createRoomController(url, (s) => (latest = s), { getRoom, forgetReceipt })

    await vi.advanceTimersByTimeAsync(0)
    expect(latest?.connection).toBe('live')
    expect(latest?.room?.tracks).toHaveLength(1)
    expect(latest?.requests).toHaveLength(1)

    await vi.advanceTimersByTimeAsync(15_000)
    expect(latest?.end).toBe('expired')
    expect(latest?.room).toBeUndefined()
    expect(latest?.requests).toEqual([])
    expect(forgetReceipt).toHaveBeenCalledTimes(1)

    const callsAfterExpiry = getRoom.mock.calls.length
    await vi.advanceTimersByTimeAsync(30_000)
    expect(getRoom.mock.calls.length).toBe(callsAfterExpiry)
    controller.dispose()
  })

  test('immediately expires when server returns an already-expired expiresAt', async () => {
    const forgetReceipt = vi.fn()
    const getRoom = vi.fn(async () =>
      makeRoom({ expiresAt: new Date(Date.now() - 1000).toISOString() }),
    )
    let latest: RoomSnapshot | undefined
    const controller = createRoomController(url, (s) => (latest = s), { getRoom, forgetReceipt })

    await vi.advanceTimersByTimeAsync(0)
    expect(latest?.end).toBe('expired')
    expect(latest?.room).toBeUndefined()
    expect(latest?.requests).toEqual([])
    expect(forgetReceipt).toHaveBeenCalledTimes(1)
    controller.dispose()
  })

  test('expiresAt > 25 days (30 days) does not overflow setTimeout or prematurely close', async () => {
    const forgetReceipt = vi.fn()
    const thirtyDaysMs = 30 * 86_400_000
    const expiresAt = new Date(Date.now() + thirtyDaysMs).toISOString()
    const getRoom = vi.fn(async () => makeRoom({ expiresAt }))
    let latest: RoomSnapshot | undefined
    const controller = createRoomController(url, (s) => (latest = s), { getRoom, forgetReceipt })

    await vi.advanceTimersByTimeAsync(0)
    expect(latest?.connection).toBe('live')
    expect(latest?.end).toBeUndefined()

    // Advance 60 seconds — must stay live and not prematurely expire.
    await vi.advanceTimersByTimeAsync(60_000)
    expect(latest?.end).toBeUndefined()
    expect(latest?.room?.tracks).toHaveLength(1)
    controller.dispose()

    // Verify full 30-day re-arming with polling paused (hidden tab) so fake timers jump cleanly.
    let hidden = false
    const farExpiresAt = new Date(Date.now() + thirtyDaysMs).toISOString()
    const getRoomFar = vi.fn(async () => makeRoom({ expiresAt: farExpiresAt }))
    const forgetFar = vi.fn()
    let farState: RoomSnapshot | undefined
    const farController = createRoomController(url, (s) => (farState = s), {
      getRoom: getRoomFar,
      forgetReceipt: forgetFar,
      isHidden: () => hidden,
    })

    await vi.advanceTimersByTimeAsync(0)
    expect(farState?.connection).toBe('live')
    hidden = true
    farController.handleEnvironmentChange()

    await vi.advanceTimersByTimeAsync(MAX_TIMEOUT_MS)
    expect(farState?.end).toBeUndefined()
    expect(farState?.room?.tracks).toHaveLength(1)

    await vi.advanceTimersByTimeAsync(thirtyDaysMs - MAX_TIMEOUT_MS - 1)
    expect(farState?.end).toBeUndefined()

    await vi.advanceTimersByTimeAsync(1)
    expect(farState?.end).toBe('expired')
    expect(farState?.room).toBeUndefined()
    expect(forgetFar).toHaveBeenCalledTimes(1)
    farController.dispose()
  })

  test('ends session on 410 (poll and submit) and blocks on 403', async () => {
    const forgetPoll410 = vi.fn()
    let state1: RoomSnapshot | undefined
    const c1 = createRoomController(url, (s) => (state1 = s), {
      getRoom: vi.fn(async () => {
        throw new HttpError(410)
      }),
      forgetReceipt: forgetPoll410,
    })
    await vi.advanceTimersByTimeAsync(0)
    expect(state1?.end).toBe('ended')
    expect(forgetPoll410).toHaveBeenCalledTimes(1)
    c1.dispose()

    const forget403 = vi.fn()
    let state2: RoomSnapshot | undefined
    const c2 = createRoomController(url, (s) => (state2 = s), {
      getRoom: vi.fn(async () => {
        throw new HttpError(403)
      }),
      forgetReceipt: forget403,
    })
    await vi.advanceTimersByTimeAsync(0)
    expect(state2?.end).toBe('blocked')
    expect(forget403).toHaveBeenCalledTimes(1)
    c2.dispose()

    const forgetSubmit410 = vi.fn()
    let state3: RoomSnapshot | undefined
    const c3 = createRoomController(url, (s) => (state3 = s), {
      getRoom: vi.fn(async () => makeRoom()),
      submit: vi.fn(async () => {
        throw new HttpError(410)
      }),
      forgetReceipt: forgetSubmit410,
    })
    await vi.advanceTimersByTimeAsync(0)
    expect(state3?.connection).toBe('live')
    await c3.request(track.id)
    expect(state3?.end).toBe('ended')
    expect(state3?.room).toBeUndefined()
    expect(forgetSubmit410).toHaveBeenCalledTimes(1)
    c3.dispose()
  })

  test('reuses exact UUID on retry after failed submit and marks 409 as unavailable', async () => {
    const uuids = [
      '11111111-1111-4111-8111-111111111111',
      '22222222-2222-4222-8222-222222222222',
    ]
    const randomUUID = vi.fn(() => uuids.shift()!)
    const sentIds: string[] = []
    const submit = vi.fn(async (_u, _s, body) => {
      sentIds.push(body.id)
      if (sentIds.length === 1) throw new TypeError('network down')
      return { id: body.id, trackId: body.trackId, status: 'queued' as const }
    })
    const getRoom = vi.fn(async () =>
      makeRoom({ tracks: [track, { id: 't-2', title: 'Early light', artist: 'Eastbound' }] }),
    )
    let latest: RoomSnapshot | undefined
    const controller = createRoomController(url, (s) => (latest = s), {
      getRoom,
      submit,
      randomUUID,
    })

    await vi.advanceTimersByTimeAsync(0)
    await controller.request(track.id)
    expect(latest?.requests).toEqual([
      { id: '11111111-1111-4111-8111-111111111111', trackId: track.id, status: 'retry' },
    ])

    await controller.request(track.id)
    expect(sentIds).toEqual([
      '11111111-1111-4111-8111-111111111111',
      '11111111-1111-4111-8111-111111111111',
    ])
    expect(randomUUID).toHaveBeenCalledTimes(1)
    expect(latest?.requests).toEqual([
      { id: '11111111-1111-4111-8111-111111111111', trackId: track.id, status: 'queued' },
    ])

    submit.mockRejectedValueOnce(new HttpError(409))
    await controller.request('t-2')
    expect(latest?.requests.find((r) => r.trackId === 't-2')?.status).toBe('unavailable')
    controller.dispose()
  })

  test('clamps 429 Retry-After: 9999999999 to 900s with zero immediate repolls and 0.001 to 1s', async () => {
    const getRoomHuge = vi
      .fn<typeof import('./api').getRoom>()
      .mockRejectedValueOnce(new HttpError(429, parseRetryAfter('9999999999')))
      .mockResolvedValue(makeRoom({ expiresAt: new Date(Date.now() + 3_600_000).toISOString() }))
    let stateHuge: RoomSnapshot | undefined
    const cHuge = createRoomController(url, (s) => (stateHuge = s), { getRoom: getRoomHuge })

    await vi.advanceTimersByTimeAsync(0)
    expect(stateHuge?.connection).toBe('limited')
    expect(getRoomHuge).toHaveBeenCalledTimes(1)

    // No repoll at 4s or anywhere before 900s.
    await vi.advanceTimersByTimeAsync((MAX_RETRY_SECONDS - 1) * 1000)
    expect(getRoomHuge).toHaveBeenCalledTimes(1)

    await vi.advanceTimersByTimeAsync(1000)
    expect(getRoomHuge).toHaveBeenCalledTimes(2)
    expect(stateHuge?.connection).toBe('live')
    cHuge.dispose()

    // Fractional 0.001s must wait at least 1s.
    const getRoomSmall = vi
      .fn<typeof import('./api').getRoom>()
      .mockRejectedValueOnce(new HttpError(429, parseRetryAfter('0.001')))
      .mockResolvedValue(makeRoom())
    const cSmall = createRoomController(url, () => {}, { getRoom: getRoomSmall })

    await vi.advanceTimersByTimeAsync(0)
    expect(getRoomSmall).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(999)
    expect(getRoomSmall).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(getRoomSmall).toHaveBeenCalledTimes(2)
    cSmall.dispose()
  })

  test('429 on submit respects backoff without issuing an immediate getRoom repoll', async () => {
    const getRoom = vi.fn(async () => makeRoom())
    const submit = vi.fn(async () => {
      throw new HttpError(429, 17)
    })
    let latest: RoomSnapshot | undefined
    const controller = createRoomController(url, (s) => (latest = s), { getRoom, submit })

    await vi.advanceTimersByTimeAsync(0)
    expect(getRoom).toHaveBeenCalledTimes(1)

    await controller.request(track.id)
    expect(latest?.connection).toBe('limited')
    expect(getRoom).toHaveBeenCalledTimes(1)

    await vi.advanceTimersByTimeAsync(16_999)
    expect(getRoom).toHaveBeenCalledTimes(1)

    await vi.advanceTimersByTimeAsync(1)
    expect(getRoom).toHaveBeenCalledTimes(2)
    expect(latest?.connection).toBe('live')
    controller.dispose()
  })

  test('follows polling cadences (pending 2s, approved idle 10s, pending song 750ms) and stops on dispose', async () => {
    let currentRoom: Room = makeRoom({ status: 'pending', tracks: [], requests: [] })
    const getRoom = vi.fn(async () => currentRoom)
    const controller = createRoomController(url, () => {}, { getRoom })

    // Pending room -> 2000ms cadence
    await vi.advanceTimersByTimeAsync(0)
    expect(getRoom).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1999)
    expect(getRoom).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(getRoom).toHaveBeenCalledTimes(2)

    // Switch to approved idle -> 10000ms cadence
    currentRoom = makeRoom({ status: 'approved', tracks: [track], requests: [] })
    await vi.advanceTimersByTimeAsync(2000)
    expect(getRoom).toHaveBeenCalledTimes(3)
    await vi.advanceTimersByTimeAsync(9999)
    expect(getRoom).toHaveBeenCalledTimes(3)
    await vi.advanceTimersByTimeAsync(1)
    expect(getRoom).toHaveBeenCalledTimes(4)

    // Switch to approved with pending song request -> 750ms cadence
    currentRoom = makeRoom({
      status: 'approved',
      tracks: [track],
      requests: [
        { id: '11111111-1111-4111-8111-111111111111', trackId: track.id, status: 'pending' },
      ],
    })
    await vi.advanceTimersByTimeAsync(10_000)
    expect(getRoom).toHaveBeenCalledTimes(5)
    await vi.advanceTimersByTimeAsync(749)
    expect(getRoom).toHaveBeenCalledTimes(5)
    await vi.advanceTimersByTimeAsync(1)
    expect(getRoom).toHaveBeenCalledTimes(6)

    // Dispose stops all future polls
    controller.dispose()
    await vi.advanceTimersByTimeAsync(30_000)
    expect(getRoom).toHaveBeenCalledTimes(6)
  })
})
