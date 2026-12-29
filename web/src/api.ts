import { useCallback, useEffect, useRef, useState } from 'react'

export type Profile = { handle: string; display_name: string; avatar?: string; status?: string }
export type Self = Profile & {
  email: string
  bio: string
  reviewer: boolean
  notificationApps?: string[]
  suspended_until: number
  reason: string
  sanction: string
}
export type Device = { id: string; label: string; last_used: number; present: boolean }
export type Invite = { room: string; title: string; inviter: string; expires: number }
export type CalendarAlert = { id: string; title: string; start: number }
export type MeetingWindow = { id: string; start: number; end: number }
export type MeetingCard =
  | {
      id: string
      title: string
      start: number
      end: number
      location: string
      response: 'pending' | 'accepted' | 'ignored' | 'rejected'
    }
  | { id: null; response: 'rejected' | 'cancelled' | 'unavailable' }
export type Info = { support: string; local: boolean }
export type Lookup = Profile & { state: Thread['state'] }
export type Reaction = {
  emoji: string
  color?: string | null
  users: { handle: string; name: string }[]
}
export type Message = {
  notification?: import('./notifications').Notification
  id: number
  mentions?: { start: number; end: number; you: boolean }[]
  name: string
  author: string
  requestId: string
  body: string
  meeting?: MeetingCard | null
  emojiColor?: string | null
  reactions?: Reaction[]
  receipt?: { read: number; unread: number } | null
  time: number
  editedAt?: number
  recalled?: boolean
  pinned?: boolean
  forwarded?: boolean
  reply?: { id: number; name: string; body: string; recalled: boolean }
  attachments?: Attachment[]
}
export type Attachment = { id: string; name: string; type: string; size: number }
export type Thread = {
  kind?: 'notification'
  peer: string
  title: string
  description: string
  avatar?: string
  status?: string
  muted?: boolean
  unread: number
  unreadMention?: boolean
  pinnedAt?: number
  members?: (Profile & { is_admin?: boolean })[]
  visibility?: 'private' | 'public'
  requests?: (Profile & { requested_at: number })[]
  owner_id?: string
  successor?: string
  pending?: string[]
  period_id?: number
  closed?: number
  state: 'none' | 'sent' | 'received' | 'connected' | 'blocked' | 'cooldown' | 'archived'
  seen: number
  messages: Message[]
  pinnedMessages?: Message[]
}
export type Inbox = {
  topic: string
  threads: Thread[]
  self: Self
  invites: Invite[]
  invitationCount?: number
  calendarAlerts?: CalendarAlert[]
  meetingWindows?: MeetingWindow[]
  restricted?: boolean
}
export type Send = {
  requestId: string
  body: string
  replyId?: number
  files?: boolean
  emojiColor?: string
}
export const unread = (thread: Thread) => thread.unread

export class Rejected extends Error {}

export function cleanDrafts() {
  for (const key of Object.keys(sessionStorage))
    if (key.startsWith('relay.')) sessionStorage.removeItem(key)
  indexedDB.deleteDatabase('relay-attachments')
}
export async function call<T = void>(path: string, data?: object): Promise<T> {
  const upload = data instanceof FormData
  const res = await fetch('/api/' + path, {
    method: data ? 'POST' : 'GET',
    headers: upload ? { 'X-Relay': '1' } : { 'X-Relay': '1', 'Content-Type': 'application/json' },
    body: upload ? data : JSON.stringify(data),
    cache: 'no-store',
    signal: AbortSignal.timeout(12000),
  })
  if (res.status === 401) {
    cleanDrafts()
    window.dispatchEvent(new Event('signed-out'))
    throw new Rejected('Sign in again.')
  }
  const text = await res.text()
  if (!res.ok) {
    let error = 'Unable to reach Relay. Please retry.'
    try {
      error = JSON.parse(text).error || error
    } catch {}
    if (res.status === 429) error = 'Too many attempts. Wait a minute.'
    if (res.status === 413)
      error = 'Upload limit exceeded. Each file can be up to 10 MB; total up to 25 MB.'
    if (res.status < 500) throw new Rejected(error)
    throw new Error(error)
  }
  return (text ? JSON.parse(text) : undefined) as T
}
export async function logout() {
  await call('auth/logout', {})
  cleanDrafts()
  window.location.reload()
}
export const when = (n: number) => new Date(n).toLocaleString()
export function useInbox() {
  const [inbox, setInbox] = useState<Inbox>()
  const [online, setOnline] = useState(true)
  const [live, setLive] = useState(false)
  const [guest, setGuest] = useState(false)
  const sequence = useRef(0)
  const latest = useRef<Promise<void>>(Promise.resolve())
  const refresh = useCallback(() => {
    const id = ++sequence.current
    const task: Promise<void> = call<Inbox>('inbox')
      .then((data) => {
        if (id !== sequence.current) return latest.current
        setInbox(data)
        setGuest(false)
        setOnline(true)
      })
      .catch(() => {
        if (id === sequence.current) setOnline(false)
      })
    latest.current = task
    return task
  }, [])
  useEffect(() => {
    const reset = () => {
      ++sequence.current
      latest.current = Promise.resolve()
      setInbox(undefined)
      setGuest(true)
      setLive(false)
    }
    window.addEventListener('signed-out', reset)
    const reload = () => {
      void refresh()
    }
    window.addEventListener('pageshow', reload)
    reload()
    return () => {
      window.removeEventListener('signed-out', reset)
      window.removeEventListener('pageshow', reload)
    }
  }, [refresh])
  useEffect(() => {
    if (guest) return
    const timer = setInterval(refresh, live ? 15000 : 3000)
    window.addEventListener('focus', refresh)
    return () => {
      clearInterval(timer)
      window.removeEventListener('focus', refresh)
    }
  }, [refresh, live, guest])
  const topic = inbox?.topic
  useEffect(() => {
    if (!topic) return
    const stream = new EventSource('/events/' + topic)
    let scheduled: number | undefined
    stream.onmessage = () => {
      setLive(true)
      if (scheduled === undefined)
        scheduled = window.setTimeout(() => {
          scheduled = undefined
          void refresh()
        }, 60)
    }
    stream.onerror = () => setLive(false)
    stream.addEventListener('typing', () => window.dispatchEvent(new Event('relay-typing')))
    return () => {
      clearTimeout(scheduled)
      stream.close()
    }
  }, [topic, refresh])

  return { inbox, online, live, refresh, guest }
}
