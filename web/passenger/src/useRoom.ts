import { useEffect, useRef, useState } from 'react'
import { endReason, forgetReceipt, getRoom, HttpError, submit } from './api'
import type { End, Entry, Room } from './api'

export type Connection = 'checking' | 'live' | 'offline' | 'limited'

export const MAX_TIMEOUT_MS = 2_147_483_647

export function timerDelay(deadline: number, now = Date.now()): number {
  if (!Number.isFinite(deadline)) return 0
  return Math.min(MAX_TIMEOUT_MS, Math.max(0, deadline - now))
}

export function scheduleUntil<T = ReturnType<typeof setTimeout>>(
  deadline: number,
  onDue: () => void,
  setTimer: (fn: () => void, delay: number) => T = (fn, delay) =>
    globalThis.setTimeout(fn, delay) as T,
  clearTimer: (id: T) => void = (id) =>
    globalThis.clearTimeout(id as ReturnType<typeof setTimeout>),
): () => void {
  let cancelled = false
  let timer: T | undefined

  function arm() {
    if (cancelled) return
    const delay = timerDelay(deadline)
    timer = setTimer(() => {
      timer = undefined
      if (cancelled) return
      if (!Number.isFinite(deadline) || Date.now() >= deadline) {
        onDue()
      } else {
        arm()
      }
    }, delay)
  }

  arm()

  return () => {
    cancelled = true
    if (timer !== undefined) {
      clearTimer(timer)
      timer = undefined
    }
  }
}

export type RoomSnapshot = {
  connection: Connection
  room: Room | undefined
  end: End | undefined
  requests: Entry[]
}

export type RoomDeps = {
  getRoom?: typeof getRoom
  submit?: typeof submit
  forgetReceipt?: typeof forgetReceipt
  randomUUID?: () => string
  isOnline?: () => boolean
  isHidden?: () => boolean
}

export type RoomController = {
  request: (trackId: string) => Promise<void>
  reconnect: () => void
  handleEnvironmentChange: () => void
  dispose: () => void
  getSnapshot: () => RoomSnapshot
}

export function createRoomController(
  url: string,
  onChange: (snapshot: RoomSnapshot) => void,
  deps: RoomDeps = {},
): RoomController {
  const fetchRoom = deps.getRoom ?? getRoom
  const submitSong = deps.submit ?? submit
  const clearReceipt = deps.forgetReceipt ?? forgetReceipt
  const randomUUID = deps.randomUUID ?? (() => crypto.randomUUID())
  const isOnline =
    deps.isOnline ?? (() => (typeof navigator === 'undefined' ? true : navigator.onLine !== false))
  const isHidden =
    deps.isHidden ?? (() => (typeof document === 'undefined' ? false : Boolean(document.hidden)))

  let connection: Connection = 'checking'
  let room: Room | undefined
  let end: End | undefined
  let requests: Entry[] = []
  const busy = new Set<string>()
  const lifetime = new AbortController()
  let waitUntil = 0
  let disposed = false
  let pollController: AbortController | undefined
  let cancelPollTimer: (() => void) | undefined
  let cancelExpiryTimer: (() => void) | undefined
  let expiryFor: string | undefined

  function snapshot(): RoomSnapshot {
    return { connection, room, end, requests }
  }

  function emit() {
    if (!disposed) onChange(snapshot())
  }

  function stopPoll() {
    cancelPollTimer?.()
    cancelPollTimer = undefined
    pollController?.abort()
    pollController = undefined
  }

  function stopExpiry() {
    cancelExpiryTimer?.()
    cancelExpiryTimer = undefined
    expiryFor = undefined
  }

  function close(reason: End) {
    if (end || disposed) return
    lifetime.abort()
    stopPoll()
    stopExpiry()
    clearReceipt()
    room = undefined
    requests = []
    end = reason
    emit()
  }

  function armExpiry(expiresAt: string) {
    if (expiryFor === expiresAt) return
    stopExpiry()
    expiryFor = expiresAt
    const deadline = Date.parse(expiresAt)
    cancelExpiryTimer = scheduleUntil(deadline, () => close('expired'))
  }

  function limited(error: unknown) {
    if (!(error instanceof HttpError) || error.status !== 429) return false
    waitUntil = Math.max(waitUntil, Date.now() + error.retrySeconds * 1000)
    connection = 'limited'
    emit()
    return true
  }

  function schedulePoll(deadline: number) {
    cancelPollTimer?.()
    cancelPollTimer = scheduleUntil(deadline, () => {
      cancelPollTimer = undefined
      void pollOnce()
    })
  }

  async function pollOnce() {
    const poll = pollController
    if (disposed || end || lifetime.signal.aborted || !poll || poll.signal.aborted) return
    if (!isOnline()) {
      if (connection !== 'offline') {
        connection = 'offline'
        emit()
      }
      return
    }
    if (isHidden()) return

    if (waitUntil > Date.now()) {
      if (connection !== 'limited') {
        connection = 'limited'
        emit()
      }
      schedulePoll(waitUntil)
      return
    }

    try {
      const data = await fetchRoom(url, poll.signal)
      if (disposed || end || poll.signal.aborted || lifetime.signal.aborted) return
      if (Date.parse(data.expiresAt) <= Date.now()) return close('expired')
      room = data
      connection = 'live'
      // Browser-side receipts survive a short delay between POST and GET.
      if (data.status !== 'approved') {
        requests = []
      } else {
        const byId = new Map(requests.map((item) => [item.id, item]))
        for (const item of data.requests) byId.set(item.id, item)
        requests = [...byId.values()]
      }
      armExpiry(data.expiresAt)
      emit()
      const awaitingPanel = requests.some((entry) => entry.status === 'pending')
      const delay = data.status === 'pending' ? 2000 : awaitingPanel ? 750 : 10000
      schedulePoll(Date.now() + delay)
    } catch (error) {
      if (disposed || end || poll.signal.aborted || lifetime.signal.aborted) return
      const reason = endReason(error)
      if (reason) return close(reason)
      if (limited(error)) {
        schedulePoll(waitUntil)
        return
      }
      connection = 'offline'
      emit()
      schedulePoll(Date.now() + 4000)
    }
  }

  function startPoll() {
    stopPoll()
    if (disposed || end) return
    if (!isOnline()) {
      if (connection !== 'offline') {
        connection = 'offline'
        emit()
      }
      return
    }
    if (isHidden()) return
    pollController = new AbortController()
    void pollOnce()
  }

  function handleEnvironmentChange() {
    if (disposed || end || lifetime.signal.aborted) return
    if (!isOnline()) {
      stopPoll()
      connection = 'offline'
      emit()
      return
    }
    if (isHidden()) {
      stopPoll()
      return
    }
    if (waitUntil > Date.now()) {
      stopPoll()
      connection = 'limited'
      emit()
      pollController = new AbortController()
      schedulePoll(waitUntil)
      return
    }
    connection = 'checking'
    emit()
    startPoll()
  }

  function reconnect() {
    if (disposed || end || lifetime.signal.aborted) return
    if (!isOnline()) {
      stopPoll()
      connection = 'offline'
      emit()
      return
    }
    if (waitUntil > Date.now()) {
      stopPoll()
      connection = 'limited'
      emit()
      if (!isHidden()) {
        pollController = new AbortController()
        schedulePoll(waitUntil)
      }
      return
    }
    startPoll()
  }

  async function request(trackId: string) {
    if (
      disposed ||
      end ||
      connection !== 'live' ||
      room?.status !== 'approved' ||
      busy.has(trackId)
    ) {
      return
    }
    if (Date.parse(room.expiresAt) <= Date.now()) return close('expired')
    const prior = requests.find((item) => item.trackId === trackId)
    if (prior && prior.status !== 'retry') return
    const body = { id: prior?.id ?? randomUUID(), trackId }
    const update = (status: Entry['status']) => {
      requests = [...requests.filter((item) => item.id !== body.id), { ...body, status }]
      emit()
    }
    busy.add(trackId)
    update('sending')
    let wasLimited = false
    try {
      const accepted = await submitSong(url, lifetime.signal, body)
      if (!disposed && !end && !lifetime.signal.aborted) update(accepted.status)
    } catch (error) {
      if (disposed || end || lifetime.signal.aborted) return
      const reason = endReason(error)
      if (reason) return close(reason)
      wasLimited = limited(error)
      update(error instanceof HttpError && error.status === 409 ? 'unavailable' : 'retry')
    } finally {
      busy.delete(trackId)
    }
    if (disposed || end || lifetime.signal.aborted) return
    if (wasLimited) {
      stopPoll()
      if (isOnline() && !isHidden()) {
        pollController = new AbortController()
        schedulePoll(waitUntil)
      }
      return
    }
    startPoll()
  }

  function dispose() {
    disposed = true
    lifetime.abort()
    stopPoll()
    stopExpiry()
  }

  startPoll()

  return {
    request,
    reconnect,
    handleEnvironmentChange,
    dispose,
    getSnapshot: snapshot,
  }
}

export function useRoom(url: string) {
  const [state, setState] = useState<RoomSnapshot>({
    connection: 'checking',
    room: undefined,
    end: undefined,
    requests: [],
  })
  const controllerRef = useRef<RoomController | null>(null)

  useEffect(() => {
    const controller = createRoomController(url, setState)
    controllerRef.current = controller
    const checkAgain = () => controller.handleEnvironmentChange()
    window.addEventListener('online', checkAgain)
    window.addEventListener('offline', checkAgain)
    document.addEventListener('visibilitychange', checkAgain)
    return () => {
      controller.dispose()
      if (controllerRef.current === controller) controllerRef.current = null
      window.removeEventListener('online', checkAgain)
      window.removeEventListener('offline', checkAgain)
      document.removeEventListener('visibilitychange', checkAgain)
    }
  }, [url])

  return {
    connection: state.connection,
    room: state.room,
    end: state.end,
    requests: state.requests,
    request: (trackId: string) => controllerRef.current?.request(trackId) ?? Promise.resolve(),
    reconnect: () => controllerRef.current?.reconnect(),
  }
}
