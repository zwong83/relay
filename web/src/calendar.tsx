import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import {
  CalendarDays,
  CalendarCheck,
  ChevronLeft,
  ChevronRight,
  Clock3,
  Inbox,
  Plus,
  Search,
  Users,
  X,
} from 'lucide-react'
import { call, type Profile, type Self } from './api'
import { Avatar } from './brand'
import {
  addDays,
  clockTime,
  dateKey,
  dayRange,
  localMinutes,
  zone,
  type CalendarEvent,
  type Period,
} from './calendar-model'
import { CalendarDetails } from './calendar-details'
import { EventEditor } from './event-editor'
import './calendar.css'
import { CalendarTimeline } from './calendar-timeline'

type CalendarProps = {
  self: Self
  contacts: Profile[]
  invitationCount: number
  refresh: () => Promise<void>
  close: () => void
  revision: object
  initialPeer?: string
  initialDate?: Date
  reminders?: ReactNode
}

const views = ['Month', 'Week', 'Day'] as const
type View = (typeof views)[number]
type NewEvent = { date: Date; minute?: number }
const labels = {
  meeting: 'Meeting',
  leave: 'Leave',
  holiday: 'Public holiday',
  activity: 'Activity',
}
const fullDate = new Intl.DateTimeFormat('en-US', { dateStyle: 'full' })
const shortDate = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' })
const monthTitle = new Intl.DateTimeFormat('en-US', { month: 'long', year: 'numeric' })
const weekday = new Intl.DateTimeFormat('en-US', { weekday: 'short' })

function move(date: Date, view: View, direction: number) {
  if (view !== 'Month') return addDays(date, direction * (view === 'Day' ? 1 : 7))
  const month = date.getMonth() + direction
  const end = new Date(date.getFullYear(), month + 1, 0)
  return new Date(date.getFullYear(), month, Math.min(date.getDate(), end.getDate()))
}

function visibleDays(date: Date, view: View) {
  if (view === 'Day') return [addDays(date, 0)]
  const first = view === 'Week' ? date : new Date(date.getFullYear(), date.getMonth(), 1)
  const offset = (first.getDay() + 6) % 7
  const monday = addDays(first, -offset)
  const days = new Date(date.getFullYear(), date.getMonth() + 1, 0).getDate()
  const count = view === 'Week' ? 7 : Math.ceil((days + offset) / 7) * 7
  return Array.from({ length: count }, (_, i) => addDays(monday, i))
}

type Schedule = { path: string; events?: CalendarEvent[]; busy?: Period[]; error?: string }

function useSchedule(ownPath: string, availability: string | undefined, revision: object) {
  const path = availability ?? ownPath
  const [result, setResult] = useState<Schedule>()
  const [attempt, retry] = useState(0)
  useEffect(() => {
    let active = true
    async function load() {
      try {
        const [events, busy] = await Promise.all([
          call<CalendarEvent[]>(ownPath),
          availability ? call<Period[]>(availability) : undefined,
        ])
        if (active) setResult({ path, events, busy })
      } catch (error) {
        if (active) setResult({ path, error: (error as Error).message })
      }
    }
    void load()
    return () => {
      active = false
    }
  }, [path, ownPath, availability, revision, attempt])
  // Never render a previous person's schedule while the new date or contact is loading.
  return { data: result?.path === path ? result : undefined, reload: () => retry((n) => n + 1) }
}

export function CalendarPanel({
  self,
  contacts,
  invitationCount,
  refresh,
  close,
  revision,
  initialPeer,
  initialDate,
  reminders,
}: CalendarProps) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [peer, setPeer] = useState(initialPeer)
  const [date, setDate] = useState(() => addDays(initialDate ?? new Date(), 0))
  const [mode, setMode] = useState<View>(initialDate && !initialPeer ? 'Day' : 'Month')
  const [search, setSearch] = useState('')
  const [choosing, setChoosing] = useState(false)
  const [overlay, show] = useState<'invitations' | CalendarEvent>()
  const [draft, startEvent] = useState<NewEvent>()
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = window.setTimeout(() => setNow(Date.now()), 60000 - (Date.now() % 60000))
    return () => clearTimeout(timer)
  }, [now])
  const today = addDays(new Date(now), 0)
  const person = contacts.find((contact) => contact.handle === peer)
  const query = search.trim().toLowerCase().replace(/^@/, '')
  const matches = contacts.filter((contact) =>
    (contact.display_name + ' ' + contact.handle).toLowerCase().includes(query),
  )
  const view = peer ? 'Day' : mode
  const days = visibleDays(date, view)
  const last = days[days.length - 1]
  const viewEnd = view === 'Month' ? new Date(date.getFullYear(), date.getMonth() + 1, 0) : last
  const ownPath =
    'calendar?' +
    new URLSearchParams({ from: dateKey(days[0]), to: dateKey(addDays(last, 1)), zone })
  const availability = peer
    ? 'calendar/availability?' + new URLSearchParams({ peer, date: dateKey(date), zone })
    : undefined
  const { data, reload } = useSchedule(ownPath, availability, revision)
  function openDay(day: Date) {
    setDate(day)
    setMode('Day')
  }
  const activeEvent =
    typeof overlay === 'object' ? data?.events?.find((event) => event.id === overlay.id) : undefined
  useEffect(() => {
    if (typeof overlay === 'object' && data?.events && !activeEvent) show(undefined)
  }, [overlay, data, activeEvent])
  const title =
    view === 'Month'
      ? monthTitle.format(date)
      : view === 'Week'
        ? shortDate.formatRange(days[0], last) + ', ' + last.getFullYear()
        : fullDate.format(date)
  useEffect(() => {
    const element = dialog.current!
    element.showModal()
    return () => element.close()
  }, [])

  function switchCalendar(handle?: string) {
    setPeer(handle)
    setChoosing(false)
    setSearch('')
  }

  return (
    <>
      <dialog
        className="calendar-panel"
        ref={dialog}
        aria-label="Calendar"
        onCancel={(e) => {
          if (choosing) {
            e.preventDefault()
            setChoosing(false)
          } else close()
        }}
      >
        {reminders}
        <div className="cal-frame">
          <div className="cal-top">
            <div className="cal-brand">
              <CalendarDays /> Calendar
            </div>
            <button
              className="cal-people"
              aria-label="Calendars"
              title="Calendars"
              aria-expanded={choosing}
              onClick={() => setChoosing(!choosing)}
            >
              <Users />
            </button>
            <button
              className="cal-invites"
              aria-label="Invitations"
              aria-description={invitationCount + ' invitations'}
              title="Invitations"
              onClick={() => show('invitations')}
            >
              <Inbox />
              <span>Invitations</span>
              {invitationCount > 0 && <b>{invitationCount}</b>}
            </button>
            <button
              className="primary"
              aria-label="New event"
              title={viewEnd < today ? 'Choose today or a later date.' : 'New event'}
              disabled={viewEnd < today}
              onClick={() => startEvent({ date: date < today ? today : date })}
            >
              <Plus />
              <span>New event</span>
            </button>
            <button aria-label="Close calendar" title="Close calendar" onClick={close}>
              <X />
            </button>
          </div>
          <div className={'cal-side' + (choosing ? ' open' : '')}>
            <button aria-pressed={!peer} onClick={() => switchCalendar()}>
              <CalendarCheck /> My calendar
            </button>
            <strong>Contacts</strong>
            <label>
              <Search />
              <input
                type="search"
                aria-label="Search contacts"
                placeholder="Search contacts"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
            </label>
            <div className="cal-contacts">
              {matches.map((contact) => (
                <button
                  key={contact.handle}
                  aria-label={'View availability for ' + contact.display_name}
                  aria-pressed={peer === contact.handle}
                  onClick={() => switchCalendar(contact.handle)}
                >
                  <Avatar name={contact.display_name} image={contact.avatar} />
                  <span>
                    {contact.display_name}
                    <small>@{contact.handle}</small>
                  </span>
                </button>
              ))}
              {!matches.length && <p>{query ? 'No matching contacts' : 'No contacts yet'}</p>}
            </div>
          </div>
          <div className="cal-work">
            <div className="cal-toolbar">
              <div className="cal-heading">
                <h2 aria-live="polite">{title}</h2>
                {peer && (
                  <button className="cal-people" onClick={() => switchCalendar()}>
                    My calendar
                  </button>
                )}
              </div>
              <div className="cal-arrows">
                <button onClick={() => setDate(addDays(new Date(), 0))}>Today</button>
                {[-1, 1].map((dir) => (
                  <button
                    key={dir}
                    aria-label={(dir < 0 ? 'Previous ' : 'Next ') + view.toLowerCase()}
                    onClick={() => setDate(move(date, view, dir))}
                  >
                    {dir < 0 ? <ChevronLeft /> : <ChevronRight />}
                  </button>
                ))}
              </div>
              {peer ? (
                <input
                  aria-label="Choose date"
                  type="date"
                  value={dateKey(date)}
                  onChange={(e) => {
                    if (e.target.value) setDate(new Date(e.target.value + 'T00:00:00'))
                  }}
                />
              ) : (
                <div className="cal-modes">
                  {views.map((item) => (
                    <button key={item} aria-pressed={item === view} onClick={() => setMode(item)}>
                      {item}
                    </button>
                  ))}
                </div>
              )}
            </div>
            <div className="cal-scroll" key={availability ?? ownPath}>
              {!data ? (
                <p role="status">Loading schedule…</p>
              ) : data.error ? (
                <div role="alert">
                  {data.error}
                  <button onClick={reload}>Retry</button>
                </div>
              ) : view === 'Month' ? (
                <MonthGrid
                  today={today}
                  days={days}
                  date={date}
                  events={data.events ?? []}
                  openDay={openDay}
                  openEvent={show}
                  create={(day) => startEvent({ date: day })}
                />
              ) : (
                <CalendarTimeline
                  now={now}
                  days={days}
                  date={date}
                  events={data.events ?? []}
                  busy={data.busy}
                  self={self}
                  contact={person?.display_name || peer}
                  create={(date, minute) => startEvent({ date, minute })}
                  openDay={openDay}
                  openEvent={show}
                />
              )}
            </div>
            <div className="cal-key">
              {!peer &&
                Object.entries(labels).map(([kind, label]) => (
                  <span key={kind} data-kind={kind}>
                    {label}
                  </span>
                ))}
              <small>
                <Clock3 /> {zone.replaceAll('_', ' ')}
              </small>
            </div>
          </div>
        </div>
      </dialog>
      {draft ? (
        <EventEditor
          today={dateKey(today)}
          self={self}
          contacts={contacts}
          initialGuest={person}
          date={draft.date}
          initialMinute={draft.minute}
          close={() => startEvent(undefined)}
          onCreated={(event) => {
            startEvent(undefined)
            switchCalendar()
            setDate(addDays(new Date(event.start), 0))
            reload()
            void refresh()
          }}
        />
      ) : (
        overlay && (
          <CalendarDetails
            event={overlay === 'invitations' ? undefined : (activeEvent ?? overlay)}
            me={self.handle}
            revision={revision}
            refresh={refresh}
            close={() => show(undefined)}
            onChange={reload}
          />
        )
      )}
    </>
  )
}

function eventsOnDay(events: CalendarEvent[], day: Date) {
  const end = addDays(day, 1).getTime()
  return events
    .filter((event) => event.end > day.getTime() && event.start < end)
    .sort((a, b) => a.start - b.start || a.end - b.end)
}

function MonthGrid({
  today,
  days,
  date,
  events,
  openDay,
  openEvent,
  create,
}: {
  today: Date
  days: Date[]
  date: Date
  events: CalendarEvent[]
  openDay: (day: Date) => void
  openEvent: (event: CalendarEvent) => void
  create: (day: Date) => void
}) {
  const [agenda, setAgenda] = useState<Date>()
  return (
    <>
      <div className="cal-grid cal-month">
        {days.map((day) => {
          const key = dateKey(day)
          const items = eventsOnDay(events, day)
          return (
            <div
              key={key}
              className={'cal-cell' + (day.getMonth() !== date.getMonth() ? ' other' : '')}
            >
              <button
                className="cal-date"
                aria-label={fullDate.format(day)}
                aria-current={key === dateKey(today) ? 'date' : undefined}
                onClick={() => (items.length ? setAgenda(day) : openDay(day))}
              >
                <small>{weekday.format(day)}</small>
                <b>{day.getDate()}</b>
              </button>
              <div className="cal-entries">
                {items.slice(0, 2).map((event) => (
                  <EventEntry key={event.id} event={event} day={day} open={openEvent} />
                ))}
                {items.length > 2 && (
                  <button className="cal-more" onClick={() => setAgenda(day)}>
                    +{items.length - 2} more
                  </button>
                )}
              </div>
            </div>
          )
        })}
      </div>
      {agenda && (
        <DayAgenda
          day={agenda}
          past={agenda < today}
          events={eventsOnDay(events, agenda)}
          close={() => setAgenda(undefined)}
          openEvent={openEvent}
          timeline={() => openDay(agenda)}
          create={() => {
            setAgenda(undefined)
            create(agenda)
          }}
        />
      )}
    </>
  )
}

function DayAgenda({
  day,
  past,
  events,
  close,
  openEvent,
  timeline,
  create,
}: {
  day: Date
  past: boolean
  events: CalendarEvent[]
  close: () => void
  openEvent: (event: CalendarEvent) => void
  timeline: () => void
  create: () => void
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const element = dialog.current!
    element.showModal()
    return () => element.close()
  }, [])
  return (
    <dialog ref={dialog} className="cal-agenda" aria-label={fullDate.format(day)} onCancel={close}>
      <header>
        <div>
          <strong>{fullDate.format(day)}</strong>
          <small>
            {events.length} {events.length === 1 ? 'event' : 'events'}
          </small>
        </div>
        <button aria-label="Close agenda" onClick={close}>
          <X />
        </button>
      </header>
      <ul aria-label="Events">
        {events.map((event) => (
          <li key={event.id}>
            <button data-kind={event.kind} onClick={() => openEvent(event)}>
              <span>
                <small>
                  {dayRange(event, day)} · {labels[event.kind]}
                </small>
                <strong>{event.title}</strong>
              </span>
              <ChevronRight />
            </button>
          </li>
        ))}
      </ul>
      <div className="cal-agenda-actions">
        <button onClick={timeline}>
          <Clock3 />
          View timeline
        </button>
        <button className="primary" disabled={past} onClick={create}>
          <Plus />
          New event
        </button>
      </div>
    </dialog>
  )
}

function EventEntry({
  event,
  day,
  open,
}: {
  event: CalendarEvent
  day: Date
  open: (event: CalendarEvent) => void
}) {
  const range = dayRange(event, day)
  const start = event.start < day.getTime() ? 'Continues' : clockTime(localMinutes(event.start))
  return (
    <button
      data-kind={event.kind}
      title={event.title + ' · ' + range}
      aria-label={event.title + ' · ' + range}
      onClick={() => open(event)}
    >
      <strong>{event.title}</strong>
      <small>{range === 'All day' ? range : start}</small>
    </button>
  )
}
