import type { Profile } from './api'

export type EventKind = 'meeting' | 'leave' | 'holiday' | 'activity'
export type CalendarParticipant = Profile & {
  response: 'accepted' | 'pending' | 'ignored' | 'rejected'
}
export type CalendarEvent = {
  id: string
  kind: EventKind
  title: string
  description: string
  location: string
  start: number
  end: number
  alertMinutes: number
  organizer: string
  participants: CalendarParticipant[]
}

export type EventDraft = Omit<CalendarEvent, 'id' | 'organizer' | 'participants'> & {
  participants: string[]
  zone: string
}

export const zone = Intl.DateTimeFormat().resolvedOptions().timeZone
const clock = new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' })
export const timeLabel = (ms: number) => clock.format(ms)

// The API takes local calendar dates, including on days that cross a UTC boundary.
export function dateKey(date: Date) {
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return date.getFullYear() + '-' + month + '-' + day
}

export type Period = { start: number; end: number }
export function addDays(date: Date, days: number) {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate() + days)
}

export function clockTime(minutes: number) {
  return (
    String(Math.floor(minutes / 60)).padStart(2, '0') + ':' + String(minutes % 60).padStart(2, '0')
  )
}

export function localMinutes(ms: number) {
  const date = new Date(ms)
  return date.getHours() * 60 + date.getMinutes()
}

export function slotTimes(minute: number) {
  return { from: clockTime(minute), to: clockTime(Math.min(minute + 60, 1439)) }
}

export function dayRange(period: Period, date: Date) {
  const midnight = date.getTime()
  const tomorrow = addDays(date, 1).getTime()
  if (period.start <= midnight && period.end >= tomorrow) return 'All day'
  return (
    clockTime(localMinutes(Math.max(period.start, midnight))) +
    ' – ' +
    (period.end >= tomorrow ? '24:00' : clockTime(localMinutes(period.end)))
  )
}
