import { useEffect, useRef, useState } from 'react'
import { endReason, forgetReceipt, getRoom, HttpError, submit } from './api'
import type { End, Entry, Room } from './api'

type Connection = 'checking' | 'live' | 'offline' | 'limited'

export function useRoom(url: string) {
  const [connection, setConnection] = useState<Connection>('checking')
  const [room, setRoom] = useState<Room>()
  const [end, setEnd] = useState<End>()
  const [requests, setRequests] = useState<Entry[]>([])
  const [round, refresh] = useState(0)
  const awaitingPanel = requests.some((entry) => entry.status === 'pending')
  const busy = useRef(new Set<string>())
  const lifetime = useRef(new AbortController())
  const waitUntil = useRef(0)

  function close(reason: End) {
    lifetime.current.abort()
    forgetReceipt()
    setRoom(undefined)
    setRequests([])
    setEnd(reason)
  }

  function limited(error: unknown) {
    if (!(error instanceof HttpError) || error.status !== 429) return false
    waitUntil.current = Date.now() + error.retrySeconds * 1000
    setConnection('limited')
    return true
  }

  useEffect(() => {
    const controller = lifetime.current
    const checkAgain = () => {
      if (controller.signal.aborted) return
      setConnection(navigator.onLine ? 'checking' : 'offline')
      refresh((n) => n + 1)
    }
    window.addEventListener('online', checkAgain)
    window.addEventListener('offline', checkAgain)
    document.addEventListener('visibilitychange', checkAgain)
    return () => {
      controller.abort()
      window.removeEventListener('online', checkAgain)
      window.removeEventListener('offline', checkAgain)
      document.removeEventListener('visibilitychange', checkAgain)
    }
  }, [])

  useEffect(() => {
    if (!room) return
    const timeout = setTimeout(
      () => close('expired'),
      Math.max(0, Date.parse(room.expiresAt) - Date.now()),
    )
    return () => clearTimeout(timeout)
  }, [room?.expiresAt])

  useEffect(() => {
    if (end || document.hidden || !navigator.onLine) {
      if (!navigator.onLine) setConnection('offline')
      return
    }
    const poll = new AbortController()
    let timer: number
    async function read() {
      if (lifetime.current.signal.aborted || poll.signal.aborted) return
      const remaining = waitUntil.current - Date.now()
      if (remaining > 0) {
        setConnection('limited')
        timer = window.setTimeout(read, remaining)
        return
      }
      let delay = 4000
      try {
        const data = await getRoom(url, poll.signal)
        if (poll.signal.aborted || lifetime.current.signal.aborted) return
        if (Date.parse(data.expiresAt) <= Date.now()) return close('expired')
        setRoom(data)
        setConnection('live')
        // Browser-side receipts survive a short delay between POST and GET.
        setRequests((prior) => {
          if (data.status !== 'approved') return []
          const byId = new Map(prior.map((item) => [item.id, item]))
          for (const item of data.requests) byId.set(item.id, item)
          return [...byId.values()]
        })
        delay = data.status === 'pending' ? 2000 : awaitingPanel ? 750 : 10000
      } catch (error) {
        if (poll.signal.aborted || lifetime.current.signal.aborted) return
        const reason = endReason(error)
        if (reason) return close(reason)
        if (!limited(error)) setConnection('offline')
      }
      timer = window.setTimeout(read, delay)
    }
    void read()
    return () => {
      clearTimeout(timer)
      poll.abort()
    }
  }, [end, round, url, awaitingPanel])

  async function request(trackId: string) {
    if (connection !== 'live' || room?.status !== 'approved' || busy.current.has(trackId)) return
    if (Date.parse(room.expiresAt) <= Date.now()) return close('expired')
    const prior = requests.find((item) => item.trackId === trackId)
    if (prior && prior.status !== 'retry') return
    const body = { id: prior?.id ?? crypto.randomUUID(), trackId }
    const update = (status: Entry['status']) => {
      setRequests((items) => [...items.filter((item) => item.id !== body.id), { ...body, status }])
    }
    busy.current.add(trackId)
    update('sending')
    try {
      const accepted = await submit(url, lifetime.current.signal, body)
      if (!lifetime.current.signal.aborted) update(accepted.status)
    } catch (error) {
      if (lifetime.current.signal.aborted) return
      const reason = endReason(error)
      if (reason) return close(reason)
      limited(error)
      update(error instanceof HttpError && error.status === 409 ? 'unavailable' : 'retry')
    } finally {
      busy.current.delete(trackId)
      if (!lifetime.current.signal.aborted) refresh((n) => n + 1)
    }
  }

  return { connection, room, end, request, requests, reconnect: () => refresh((n) => n + 1) }
}
