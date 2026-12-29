import { useEffect, useRef, useState } from 'react'
import {
  BellRing,
  CalendarCheck,
  ChevronRight,
  Globe,
  History,
  Inbox,
  MapPin,
  Plus,
  Video,
  X,
} from 'lucide-react'
import { call, type Self, type Profile, type MeetingWindow, type CalendarAlert } from './api'
import { Avatar } from './brand'
import { CalendarDetails } from './calendar-details'
import { addDays, dateKey, timeLabel, zone, type CalendarEvent } from './calendar-model'
import { MeetingJoin, useMeetingClock } from './meeting-room'
import { EventEditor } from './event-editor'
import './meetings.css'

const date = new Intl.DateTimeFormat(undefined, {
  weekday: 'short',
  month: 'short',
  day: 'numeric',
  year: 'numeric',
})
const short = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' })

export function MeetingButton({
  windows,
  alerts,
  count,
  open,
}: {
  windows: MeetingWindow[]
  alerts: CalendarAlert[]
  count: number
  open: () => void
}) {
  const now = useMeetingClock(windows)
  const ongoing = windows.some((item) => item.start <= now && now < item.end)
  const soon = alerts.find(
    (alert) => alert.start > now && windows.some((item) => item.id === alert.id),
  )
  const status = [
    ongoing && 'Meeting in progress',
    soon && 'Starting at ' + timeLabel(soon.start),
    count > 0 && count + (count === 1 ? ' pending invitation' : ' pending invitations'),
  ]
    .filter(Boolean)
    .join(' · ')
  return (
    <button
      className="meetings-link"
      aria-label="Meetings"
      aria-description={status || undefined}
      title={status ? 'Meetings · ' + status : 'Meetings'}
      onClick={open}
    >
      <Video />
      <span>Meetings</span>
      {ongoing && <i aria-hidden="true" className="meeting-dot" />}
      {soon && <BellRing aria-hidden="true" className="meeting-bell" />}
      {count > 0 && <em>{count > 99 ? '99+' : count}</em>}
    </button>
  )
}

function countdown(ms: number) {
  if (ms < 60000) return 'In under 1 min'
  const minutes = Math.ceil(ms / 60000)
  if (minutes < 60) return 'In ' + minutes + ' min'
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return 'In ' + hours + ' hr' + (minutes % 60 ? ' ' + (minutes % 60) + ' min' : '')
  const days = Math.floor(hours / 24)
  return (
    'In ' + days + (days === 1 ? ' day' : ' days') + (hours % 24 ? ' ' + (hours % 24) + ' hr' : '')
  )
}

type Props = {
  self: Self
  contacts: Profile[]
  invitationCount: number
  revision: object
  refresh: () => Promise<void>
  close: () => void
}

export function Meetings({ self, contacts, invitationCount, revision, refresh, close }: Props) {
  const me = self.handle
  const [history, setHistory] = useState(false)
  const [overlay, show] = useState<'create' | 'invitations'>()
  const dialog = useRef<HTMLDialogElement>(null)
  const [items, setItems] = useState<CalendarEvent[]>()
  const [error, setError] = useState('')
  const [retry, setRetry] = useState(0)
  const [selected, select] = useState<string>()
  const now = useMeetingClock(items ?? [])
  useEffect(() => {
    const el = dialog.current!
    el.showModal()
    return () => el.close()
  }, [])
  useEffect(() => {
    let active = true
    call<CalendarEvent[]>(history ? 'calendar/meetings?history=true' : 'calendar/meetings')
      .then((result) => {
        if (!active) return
        setItems(result)
        setError('')
      })
      .catch((err: Error) => {
        if (active) setError(err.message)
      })
    return () => {
      active = false
    }
  }, [revision, retry, history])

  function switchList(past: boolean) {
    if (history === past) return
    setItems(undefined)
    setError('')
    select(undefined)
    setHistory(past)
    dialog.current?.scrollTo(0, 0)
  }

  const groups = new Map<string, CalendarEvent[]>()
  const today = dateKey(new Date(now))
  const tomorrow = dateKey(addDays(new Date(now), 1))
  for (const event of items ?? []) {
    if (!history && event.end <= now) continue
    const key = dateKey(new Date(event.start))
    const heading = history
      ? date.format(event.start)
      : event.start <= now
        ? 'In progress'
        : key === today
          ? 'Today'
          : key === tomorrow
            ? 'Tomorrow'
            : date.format(event.start)
    if (!groups.has(heading)) groups.set(heading, [])
    groups.get(heading)!.push(event)
  }
  const detail = items?.find((item) => item.id === selected && (history || item.end > now))
  return (
    <>
      <dialog className="meetings-page" aria-label="Meetings" ref={dialog} onCancel={close}>
        <header>
          <h1>
            <Video /> Meetings
          </h1>
          <button className="primary" onClick={() => show('create')}>
            <Plus />
            New meeting
          </button>
          <button aria-label="Close meetings" title="Close meetings" onClick={close}>
            <X />
          </button>
        </header>
        <div className="meetings-content">
          <div className="meetings-bar">
            <div className="meeting-modes" role="group" aria-label="Meeting list">
              <button aria-pressed={!history} onClick={() => switchList(false)}>
                <CalendarCheck />
                Upcoming
              </button>
              <button aria-pressed={history} onClick={() => switchList(true)}>
                <History />
                History
              </button>
            </div>
            <button
              className="meeting-invites"
              aria-label="Invitations"
              aria-description={invitationCount + ' pending invitations'}
              onClick={() => show('invitations')}
            >
              <Inbox />
              Invitations
              {invitationCount > 0 && <em>{invitationCount > 99 ? '99+' : invitationCount}</em>}
            </button>
          </div>
          {error && (
            <div role="alert">
              {error}
              <button onClick={() => setRetry((v) => v + 1)}>Retry</button>
            </div>
          )}
          {!items && !error && <p role="status">Loading meetings…</p>}
          {items && !error && !groups.size && (
            <div className="meetings-empty" role="status">
              <CalendarCheck />
              <strong>{history ? 'No past meetings' : 'No upcoming meetings'}</strong>
              <p>
                {history
                  ? 'Your meetings will appear here after they end.'
                  : 'Meetings you organize or accept will appear here.'}
              </p>
            </div>
          )}
          {Array.from(groups, ([heading, events]) => (
            <section key={heading} className={heading === 'In progress' ? 'meeting-live' : ''}>
              <h2>
                {heading}
                <span>{events.length}</span>
              </h2>
              <div className="meetings-group">
                {events.map((event) => {
                  const host = event.participants.find((p) => p.handle === event.organizer)
                  const people = event.participants.filter((p) => p.response === 'accepted')
                  const live = !history && event.start <= now
                  const startsIn = !live && !history ? countdown(event.start - now) : ''
                  const day = dateKey(new Date(event.start))
                  return (
                    <div className="meeting-row" key={event.id}>
                      <button
                        className="meeting-info"
                        onClick={() => select(event.id)}
                        aria-label={'View details for ' + event.title}
                        aria-description={[timeLabel(event.start), event.location, startsIn]
                          .filter(Boolean)
                          .join(' · ')}
                      >
                        <span className="meeting-time">
                          <strong>
                            {live && day !== today && short.format(event.start) + ' '}
                            {timeLabel(event.start)}
                          </strong>
                          <small>
                            {day !== dateKey(new Date(event.end)) && short.format(event.end) + ' '}
                            {timeLabel(event.end)}
                          </small>
                        </span>
                        <span className="meeting-name">
                          <strong>{event.title}</strong>
                          {startsIn && <small className="meeting-countdown">{startsIn}</small>}
                          <small>
                            {event.location === 'Online' ? <Video /> : <MapPin />}
                            {event.location}
                          </small>
                          <small>
                            Hosted by{' '}
                            {event.organizer === me
                              ? 'you'
                              : (host?.display_name ?? event.organizer)}
                          </small>
                        </span>
                        <span
                          className="meeting-faces"
                          title={people.map((p) => p.display_name).join(', ')}
                        >
                          {people.slice(0, 3).map((p) => (
                            <Avatar key={p.handle} name={p.display_name} image={p.avatar} />
                          ))}
                          {people.length > 3 && <small>+{people.length - 3}</small>}
                        </span>
                        {!live && <ChevronRight />}
                      </button>
                      {live && <MeetingJoin me={me} event={event} />}
                    </div>
                  )
                })}
              </div>
            </section>
          ))}
          <small className="meeting-zone">
            <Globe />
            {zone.replaceAll('_', ' ')}
          </small>
        </div>
      </dialog>
      {overlay === 'create' && (
        <EventEditor
          meetingOnly
          self={self}
          contacts={contacts}
          date={new Date(now)}
          today={today}
          close={() => show(undefined)}
          onCreated={(event) => {
            show(undefined)
            switchList(event.end <= Date.now())
            setRetry((v) => v + 1)
            void refresh()
          }}
        />
      )}
      {overlay === 'invitations' && (
        <CalendarDetails
          me={me}
          revision={revision}
          refresh={refresh}
          close={() => show(undefined)}
          onChange={() => setRetry((v) => v + 1)}
        />
      )}
      {detail && (
        <CalendarDetails
          event={detail}
          me={me}
          revision={revision}
          refresh={refresh}
          close={() => select(undefined)}
          onChange={() => setRetry((v) => v + 1)}
        />
      )}
    </>
  )
}
