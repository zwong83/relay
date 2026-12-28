import { useEffect, useRef, useState } from 'react'
import { BellRing, CalendarDays, Check, MapPin, Video, X } from 'lucide-react'
import { call, type CalendarAlert, type Self } from './api'
import { Avatar } from './brand'
import { timeLabel, type CalendarEvent, type EventKind } from './calendar-model'
import './calendar-details.css'

type DetailsProps = {
  event?: CalendarEvent
  self: Self
  revision: object
  refresh: () => Promise<void>
  close: () => void
  onChange: () => void
}

const kinds: Record<EventKind, string> = {
  meeting: 'Meeting',
  holiday: 'Public holiday',
  leave: 'Leave',
  activity: 'Activity',
}
const day = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
type Action = 'accepted' | 'ignored' | 'rejected' | 'cancel'

function when(start: number, end: number) {
  const midnight = (ms: number) => new Date(ms).setHours(0, 0, 0, 0) === ms
  // End instants are exclusive. Render the final occupied local date for all-day events.
  if (midnight(start) && midnight(end)) return day.formatRange(start, end - 1) + ' · All day'
  const lastDate = day.format(start) === day.format(end) ? '' : day.format(end) + ' · '
  return day.format(start) + ' · ' + timeLabel(start) + ' – ' + lastDate + timeLabel(end)
}

function EventSummary({
  event,
  me,
  busy,
  act,
}: {
  event: CalendarEvent
  me: string
  busy: boolean
  act: (action: Action) => void
}) {
  const [confirm, setConfirm] = useState(false)
  const { title, kind, description, start, end, location, alertMinutes, organizer, participants } =
    event
  const response = participants.find((p) => p.handle === me)?.response
  const owner = organizer === me
  const invited = !owner && (response === 'pending' || response === 'ignored')
  return (
    <div className="calendar-summary" role="group" aria-label={title}>
      <small>
        {kinds[kind]}
        {response === 'ignored' && ' · Ignored'}
      </small>
      <h2>{title}</h2>
      <div className="calendar-fact">
        <CalendarDays />
        <span>{when(start, end)}</span>
      </div>
      {location && (
        <div className="calendar-fact">
          {location === 'Online' ? <Video /> : <MapPin />}
          {location}
        </div>
      )}
      {kind !== 'holiday' && (
        <div className="calendar-fact">
          <BellRing />
          {alertMinutes
            ? alertMinutes + (alertMinutes === 1 ? ' minute' : ' minutes') + ' before'
            : 'Reminders off'}
        </div>
      )}
      {description && <p>{description}</p>}
      {participants.length > 0 && (
        <>
          <h3>Participants · {participants.length}</h3>
          <ul aria-label="Participants">
            {participants.map((p) => (
              <li key={p.handle}>
                <Avatar name={p.display_name} image={p.avatar} />
                <span>
                  {p.display_name}
                  <small>@{p.handle}</small>
                </span>
                <small>{p.handle === organizer ? 'Organizer' : p.response}</small>
              </li>
            ))}
          </ul>
        </>
      )}
      {invited && (
        <div className="calendar-responses">
          <button disabled={busy} className="primary" onClick={() => act('accepted')}>
            <Check />
            Accept
          </button>
          {response === 'pending' && (
            <button disabled={busy} onClick={() => act('ignored')}>
              Ignore
            </button>
          )}
          <button className="calendar-negative" disabled={busy} onClick={() => act('rejected')}>
            Reject
          </button>
        </div>
      )}
      {owner &&
        (confirm ? (
          <>
            <p>Cancel this event for everyone? This cannot be undone.</p>
            <div className="calendar-responses">
              <button disabled={busy} onClick={() => setConfirm(false)}>
                Keep event
              </button>
              <button disabled={busy} className="calendar-negative" onClick={() => act('cancel')}>
                Confirm cancellation
              </button>
            </div>
          </>
        ) : (
          <button className="calendar-negative" onClick={() => setConfirm(true)}>
            Cancel event
          </button>
        ))}
    </div>
  )
}

export function CalendarDetails({ event, self, revision, refresh, close, onChange }: DetailsProps) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [invitations, setInvitations] = useState<CalendarEvent[]>()
  const [busy, setBusy] = useState(false)
  const [loadError, setLoadError] = useState('')
  const [error, setError] = useState('')
  const [retry, setRetry] = useState(0)
  const label = event ? 'Event details' : 'Meeting invitations'
  useEffect(() => {
    const el = dialog.current!
    el.showModal()
    return () => el.close()
  }, [])
  useEffect(() => {
    if (event) return
    let active = true
    void call<CalendarEvent[]>('calendar/invitations')
      .then((items) => {
        if (!active) return
        setInvitations(items)
        setLoadError('')
      })
      .catch((err: Error) => {
        if (active) setLoadError(err.message)
      })
    return () => {
      active = false
    }
  }, [event, revision, retry])

  async function act(id: string, action: Action) {
    if (busy) return
    setBusy(true)
    setError('')
    try {
      const path = 'calendar/events/' + encodeURIComponent(id)
      if (action === 'cancel') await call(path + '/cancel', {})
      else await call(path + '/respond', { response: action })
      await refresh()
      onChange()
      if (event) close()
      else setRetry((v) => v + 1)
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const items = event ? [event] : invitations
  return (
    <dialog className="calendar-details" ref={dialog} aria-label={label} onCancel={close}>
      <header>
        <strong>{label}</strong>
        <button aria-label="Close" onClick={close}>
          <X />
        </button>
      </header>
      <section>
        {loadError && (
          <div role="alert">
            {loadError}
            <button onClick={() => setRetry((v) => v + 1)}>Retry</button>
          </div>
        )}
        {error && <div role="alert">{error}</div>}
        {!items && !loadError && <p role="status">Loading invitations…</p>}
        {items?.length === 0 && <p role="status">No meeting invitations.</p>}
        {items?.map((item) => (
          <EventSummary
            key={item.id}
            event={item}
            me={self.handle}
            busy={busy}
            act={(action) => void act(item.id, action)}
          />
        ))}
      </section>
    </dialog>
  )
}

export function CalendarReminders({
  me,
  alerts,
  open,
}: {
  me: string
  alerts: CalendarAlert[]
  open?: (date: Date) => void
}) {
  const key = 'relay.reminders.' + me
  const [dismissed, setDismissed] = useState<Record<string, number>>(() => {
    try {
      return JSON.parse(sessionStorage.getItem(key) ?? '{}') ?? {}
    } catch {
      return {}
    }
  })
  function dismiss(alert: CalendarAlert) {
    const active = Object.fromEntries(
      Object.entries(dismissed).filter(([, start]) => start > Date.now()),
    )
    const next = { ...active, [alert.id]: alert.start }
    setDismissed(next)
    try {
      sessionStorage.setItem(key, JSON.stringify(next))
    } catch {
      // In-memory dismissal still works when browser storage is unavailable.
    }
  }
  const visible = alerts.filter(
    (item) => dismissed[item.id] !== item.start && item.start > Date.now(),
  )
  if (!visible.length) return null
  return (
    <div className="calendar-reminders">
      {visible.map((item) => (
        <div key={item.id} role="status">
          {open ? (
            <button onClick={() => open(new Date(item.start))}>
              <BellRing />
              <span>
                <small>Starting at {timeLabel(item.start)}</small>
                {item.title}
              </span>
            </button>
          ) : (
            <span>
              <BellRing /> {item.title} · {timeLabel(item.start)}
            </span>
          )}
          <button aria-label={'Dismiss reminder for ' + item.title} onClick={() => dismiss(item)}>
            <X />
          </button>
        </div>
      ))}
    </div>
  )
}
