import { useEffect, useRef, useState } from 'react'
import { call } from './api'

type Typist = { handle: string; name: string; ttl: number }

export function useTyping(peer: string, enabled: boolean, lastMessage?: number) {
  const [people, setPeople] = useState<(Typist & { until: number })[]>([])
  const [tick, setTick] = useState(Date.now())
  const [clientId] = useState(() => crypto.randomUUID())
  const idle = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  const sent = useRef(0)
  const active = useRef(false)
  const queue = useRef(Promise.resolve())
  const reload = useRef<() => void>(() => {})

  function signal(value: boolean) {
    if (!enabled || (!value && !active.current)) return
    active.current = value
    sent.current = Date.now()
    queue.current = queue.current
      .catch(() => {})
      .then(async () => {
        await call('threads/' + peer + '/typing', { clientId, active: value })
      })
      .catch(() => {})
  }
  function stop() {
    clearTimeout(idle.current)
    signal(false)
  }
  function change(text: string) {
    if (!text.trim() || document.visibilityState !== 'visible') {
      stop()
      return
    }
    if (!active.current || Date.now() - sent.current > 1500) signal(true)
    clearTimeout(idle.current)
    idle.current = setTimeout(stop, 1800)
  }
  useEffect(() => {
    if (!enabled) {
      setPeople([])
      return
    }
    let disposed = false,
      fetching = false,
      pending = false
    async function load() {
      if (disposed || document.visibilityState !== 'visible') return
      if (fetching) {
        pending = true
        return
      }
      fetching = true
      try {
        const data = await call<Typist[]>('threads/' + peer + '/typing')
        if (!disposed && Array.isArray(data)) {
          setPeople(data.map((p) => ({ ...p, until: Date.now() + Math.min(p.ttl, 4000) })))
          setTick(Date.now())
        }
      } catch {
        if (!disposed) setPeople([])
      } finally {
        fetching = false
        if (pending && !disposed) {
          pending = false
          void load()
        }
      }
    }
    reload.current = () => {
      void load()
    }
    const visibility = () => {
      if (document.visibilityState !== 'visible') {
        stop()
        setPeople([])
      } else void load()
    }
    window.addEventListener('relay-typing', reload.current)
    document.addEventListener('visibilitychange', visibility)
    window.addEventListener('pagehide', stop)
    const poll = setInterval(load, 1500)
    const expiry = setInterval(() => setTick(Date.now()), 500)
    void load()
    return () => {
      disposed = true
      window.removeEventListener('relay-typing', reload.current)
      document.removeEventListener('visibilitychange', visibility)
      window.removeEventListener('pagehide', stop)
      clearInterval(poll)
      clearInterval(expiry)
      stop()
    }
  }, [peer, enabled])
  useEffect(() => {
    reload.current()
  }, [lastMessage])
  return { people: people.filter((p) => p.until > tick), change, stop }
}
