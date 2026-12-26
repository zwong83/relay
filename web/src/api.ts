import { useCallback, useEffect, useRef, useState } from 'react'

export type Profile = { handle: string; name: string }
export type Message = { id: number; author: string; requestId: string; body: string; time: number }
export type Thread = {
  peer: string
  state: 'none' | 'sent' | 'received' | 'connected' | 'blocked' | 'cooldown'
  seen: number
  messages: Message[]
}
type Inbox = { topic: string; threads: Thread[] }
export type Send = { requestId: string; body: string }
export const unread = (thread: Thread) =>
  thread.messages.filter((m) => m.author === thread.peer && m.id > thread.seen).length

export class Rejected extends Error {}

export async function request(path: string, me: string, method = 'GET', data?: Send) {
  const res = await fetch('/api/' + path, {
    method,
    headers: { 'X-Demo': me, 'Content-Type': 'application/json' },
    body: JSON.stringify(data),
    cache: 'no-store',
    signal: AbortSignal.timeout(8000),
  })
  if (res.status === 409) throw new Rejected((await res.json()).error)
  if (!res.ok) throw new Error('Connection failed. Try again.')
  return res
}

export function useInbox(me: string) {
  const [inbox, setInbox] = useState<Inbox>()
  const [online, setOnline] = useState(true)
  const [live, setLive] = useState(false)
  const sequence = useRef(0)
  const refresh = useCallback(async () => {
    const id = ++sequence.current
    try {
      const data: Inbox = await (await request('inbox', me)).json()
      if (id === sequence.current) {
        setInbox(data)
        setOnline(true)
      }
    } catch {
      if (id === sequence.current) setOnline(false)
    }
  }, [me])

  useEffect(() => {
    void refresh()
    const timer = setInterval(refresh, live ? 30000 : 2500)
    window.addEventListener('focus', refresh)
    return () => {
      clearInterval(timer)
      window.removeEventListener('focus', refresh)
    }
  }, [refresh, live])

  const topic = inbox?.topic
  useEffect(() => {
    if (!topic) return
    const stream = new EventSource('/events/' + topic)
    stream.onmessage = () => {
      setLive(true)
      void refresh()
    }
    stream.onerror = () => setLive(false)
    return () => stream.close()
  }, [topic, refresh])

  return { inbox, online, live, refresh }
}
