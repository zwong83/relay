import { useEffect, useLayoutEffect, useRef, useState, type FormEvent } from 'react'
import {
  Bell,
  BellOff,
  CalendarPlus,
  Check,
  MapPin,
  Palmtree,
  PartyPopper,
  Plus,
  Sparkles,
  UsersRound,
  Video,
  X,
} from 'lucide-react'
import { call, type Profile, type Self } from './api'
import { Avatar } from './brand'
import { dateKey, slotTimes, zone, type EventDraft, type EventKind } from './calendar-model'
import { Dropdown } from './dropdown'
import './event-editor.css'

type EditorProps = {
  meetingOnly?: boolean
  self: Self
  contacts: Profile[]
  initialGuest?: Profile
  date: Date
  today: string
  initialMinute?: number
  onCreated: (event: EventDraft) => void
  close: () => void
}

const kinds = [
  { value: 'meeting', title: 'Meeting', Icon: UsersRound, hint: 'Invite your contacts' },
  { value: 'activity', title: 'Activity', Icon: Sparkles, hint: 'Personal plans' },
  { value: 'leave', title: 'Leave', Icon: Palmtree, hint: 'Time away' },
  { value: 'holiday', title: 'Holiday', Icon: PartyPopper, hint: 'A day off' },
]
const alerts = [0, 5, 10, 15, 30, 60, 1440].map((minutes) => ({
  value: String(minutes),
  title:
    minutes === 0
      ? 'Off'
      : minutes === 1440
        ? '1 day'
        : minutes === 60
          ? '1 hour'
          : minutes + ' minutes',
  Icon: minutes ? Bell : BellOff,
  hint: '',
}))

function defaultTimes(day: string) {
  const now = new Date()
  const hour = day === dateKey(now) ? Math.min(23, now.getHours() + 1) : 9
  return slotTimes(hour * 60)
}

function localTime(day: string, time: string, nextDay = false) {
  const date = new Date(day + 'T' + time)
  // Local wall times skipped during daylight saving changes must not silently shift.
  if (dateKey(date) !== day || date.toTimeString().slice(0, 5) !== time) return NaN
  if (nextDay) date.setDate(date.getDate() + 1)
  return date.getTime()
}

function useConflicts(organizer: string, guests: string[], start: number, end: number) {
  const [busy, setBusy] = useState<string[]>([])
  const [notice, setNotice] = useState('')
  useEffect(() => {
    setBusy([])
    setNotice('')
    if (!organizer || !(end > start) || end - start > 86400000) return
    let current = true
    setNotice('Checking availability…')
    const timer = window.setTimeout(() => {
      call<string[]>('calendar/conflicts', {
        participants: [organizer, ...guests],
        start,
        end,
        zone,
      })
        .then((result) => {
          if (!current) return
          setBusy(result)
          setNotice(result.length ? 'Schedules overlap. You can still create this meeting.' : '')
        })
        .catch(() => {
          if (current) setNotice('Couldn’t check availability. You can still create this meeting.')
        })
    }, 200)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [organizer, guests, start, end])
  return { busy, notice }
}

function Participants({
  self,
  contacts,
  selected,
  setSelected,
  busy,
}: {
  self: Self
  contacts: Profile[]
  selected: string[]
  setSelected: (people: string[]) => void
  busy: string[]
}) {
  const [open, setOpen] = useState(false)
  const [search, setSearch] = useState('')
  const people = [
    self,
    ...selected.map(
      (handle) =>
        contacts.find((p) => p.handle === handle) ?? {
          handle,
          display_name: handle,
          avatar: undefined,
        },
    ),
  ]
  const matches = contacts.filter((p) =>
    (p.display_name + ' @' + p.handle).toLowerCase().includes(search.trim().toLowerCase()),
  )
  const remove = (handle: string) => setSelected(selected.filter((name) => name !== handle))

  return (
    <div className="event-guests">
      <div className="event-guest-heading">
        <strong>Participants · {people.length}</strong>
        <button
          type="button"
          aria-expanded={open}
          onClick={() => {
            setOpen(!open)
            setSearch('')
          }}
        >
          {open ? (
            <>
              <Check />
              Done
            </>
          ) : (
            <>
              <Plus />
              Add participants
            </>
          )}
        </button>
      </div>
      {open && (
        <div className="event-contacts">
          <input
            aria-label="Search contacts"
            type="search"
            placeholder="Search contacts"
            autoFocus
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') e.preventDefault()
              if (e.key === 'Escape') {
                e.preventDefault()
                setOpen(false)
              }
            }}
          />
          {selected.length >= 100 && <small>Up to 100 contacts per meeting.</small>}
          <div>
            {matches.map(({ handle, display_name, avatar }) => (
              <label key={handle}>
                <Avatar name={display_name} image={avatar} />
                <span>
                  {display_name}
                  <small>@{handle}</small>
                </span>
                <input
                  type="checkbox"
                  aria-label={'@' + handle}
                  checked={selected.includes(handle)}
                  disabled={selected.length >= 100 && !selected.includes(handle)}
                  onChange={(e) =>
                    e.target.checked ? setSelected([...selected, handle]) : remove(handle)
                  }
                />
              </label>
            ))}
            {!matches.length && (
              <p>
                {contacts.length ? 'No matching contacts.' : 'Connect with someone to invite them.'}
              </p>
            )}
          </div>
        </div>
      )}
      <ul>
        {people.map(({ handle, display_name, avatar }) => (
          <li key={handle} title={display_name + ' · @' + handle}>
            <div>
              <Avatar name={display_name} image={avatar} />
              {busy.includes(handle) && <small className="event-conflict">Conflict</small>}
              {handle !== self.handle && (
                <button
                  type="button"
                  aria-label={'Remove @' + handle}
                  onClick={() => remove(handle)}
                >
                  <X />
                </button>
              )}
            </div>
            <span>{display_name}</span>
            <small>{handle === self.handle ? 'Organizer' : '@' + handle}</small>
          </li>
        ))}
      </ul>
    </div>
  )
}

export function EventEditor({
  meetingOnly = false,
  self,
  contacts,
  initialGuest,
  date,
  today,
  initialMinute,
  onCreated,
  close,
}: EditorProps) {
  const dialog = useRef<HTMLDialogElement>(null)
  const heading = meetingOnly ? 'New meeting' : 'New event'
  const [kind, setKind] = useState<EventKind>('meeting')
  const [day, setDay] = useState(dateKey(date))
  const [lastDay, setLastDay] = useState(day)
  const [times, setTimes] = useState(() =>
    initialMinute === undefined ? defaultTimes(day) : slotTimes(initialMinute),
  )
  const [allDay, setAllDay] = useState(false)
  const [online, setOnline] = useState(true)
  const [guests, setGuests] = useState<string[]>(initialGuest ? [initialGuest.handle] : [])
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const meeting = kind === 'meeting'
  const start = localTime(day, allDay ? '00:00' : times.from)
  const end = localTime(meeting ? day : lastDay, allDay ? '00:00' : times.to, allDay)
  const past = day < today
  const { busy, notice } = useConflicts(meeting && !past ? self.handle : '', guests, start, end)
  const invalid = !Number.isFinite(start + end)
    ? 'Choose a valid local date and time.'
    : past
      ? 'Choose today or a later date.'
      : start >= end
        ? 'The event must end after it starts.'
        : meeting && end - start > 86400000
          ? 'Choose a meeting of up to 24 hours.'
          : end - start > 366 * 86400000
            ? 'Choose up to 366 days.'
            : ''

  useLayoutEffect(() => {
    const node = dialog.current!
    node.showModal()
    return () => node.close()
  }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (saving || invalid) return
    const fields = new FormData(event.currentTarget)
    const value = (name: string) => String(fields.get(name) || '').trim()
    const draft: EventDraft = {
      kind,
      title: value('title'),
      description: value('description'),
      location: meeting && online ? 'Online' : value('location'),
      start,
      end,
      zone,
      alertMinutes: Number(value('alertMinutes')),
      participants: meeting ? guests : [],
    }
    if (!draft.title) return setError('Enter a title.')
    if (meeting && !draft.location) return setError('Enter a room name.')
    setError('')
    setSaving(true)
    try {
      await call('calendar/events', draft)
    } catch (e) {
      setError((e as Error).message)
      setSaving(false)
      return
    }
    onCreated(draft)
  }

  return (
    <dialog
      ref={dialog}
      className="event-editor"
      aria-label={heading}
      onCancel={(event) => {
        event.preventDefault()
        if (!saving) close()
      }}
    >
      <header>
        <CalendarPlus />
        <strong>{heading}</strong>
        <button type="button" aria-label="Close event editor" disabled={saving} onClick={close}>
          <X />
        </button>
      </header>
      <form className="stack" onSubmit={submit}>
        <fieldset disabled={saving}>
          <div className={meetingOnly ? undefined : 'event-pair'}>
            {!meetingOnly && (
              <Dropdown
                name="kind"
                label="Event type"
                defaultValue="meeting"
                options={kinds}
                onChange={(next) => {
                  setKind(next as EventKind)
                  setAllDay(next === 'leave' || next === 'holiday')
                }}
              />
            )}
            <Dropdown
              name="alertMinutes"
              label="Alert before start"
              defaultValue="15"
              options={alerts}
            />
          </div>
          <label>
            Title
            <input
              name="title"
              placeholder={meetingOnly ? 'Give your meeting a title' : 'Give your event a title'}
              maxLength={120}
              required
              autoFocus
            />
          </label>
          <label>
            Description
            <textarea
              rows={2}
              name="description"
              placeholder="Add an agenda or notes"
              maxLength={2000}
            />
          </label>
          {!meeting && (
            <label className="check">
              <input
                type="checkbox"
                checked={allDay}
                onChange={(e) => setAllDay(e.target.checked)}
              />
              All day
            </label>
          )}
          <div className={meeting ? 'event-times' : 'event-pair'}>
            <label>
              {meeting ? 'Date' : 'Start date'}
              <input
                type="date"
                required
                min={today}
                value={day}
                onChange={(e) => {
                  const next = e.target.value
                  if (day === lastDay || lastDay < next) setLastDay(next)
                  setDay(next)
                }}
              />
            </label>
            {!meeting && (
              <label>
                End date
                <input
                  type="date"
                  required
                  min={past ? today : day}
                  value={lastDay}
                  onChange={(e) => setLastDay(e.target.value)}
                />
              </label>
            )}
            {!allDay && (
              <>
                <label>
                  Start time
                  <input
                    type="time"
                    required
                    value={times.from}
                    onChange={(e) => setTimes({ ...times, from: e.target.value })}
                  />
                </label>
                <label>
                  End time
                  <input
                    type="time"
                    required
                    value={times.to}
                    onChange={(e) => setTimes({ ...times, to: e.target.value })}
                  />
                </label>
              </>
            )}
          </div>
          {invalid && <p role="alert">{invalid}</p>}
          {meeting ? (
            <>
              <div className="event-location" role="group" aria-label="Location">
                <strong>Location</strong>
                <button type="button" aria-pressed={online} onClick={() => setOnline(true)}>
                  <Video />
                  Online
                </button>
                <button type="button" aria-pressed={!online} onClick={() => setOnline(false)}>
                  <MapPin />
                  Room
                </button>
              </div>
              {!online && (
                <input
                  aria-label="Room name"
                  name="location"
                  placeholder="Room name"
                  maxLength={160}
                  required
                />
              )}
              <Participants
                self={self}
                contacts={contacts}
                selected={guests}
                setSelected={setGuests}
                busy={busy}
              />
            </>
          ) : (
            <label>
              Location
              <input name="location" maxLength={160} placeholder="Optional" />
            </label>
          )}
        </fieldset>
        <div className="event-submit">
          {error && <p role="alert">{error}</p>}
          {meeting && (
            <p role="status" className={busy.length ? 'event-overlap' : ''}>
              {notice}
            </p>
          )}
          <button type="button" disabled={saving} onClick={close}>
            Cancel
          </button>
          <button className="primary" disabled={saving || !!invalid}>
            {saving ? 'Creating…' : meetingOnly ? 'Create meeting' : 'Create event'}
          </button>
        </div>
      </form>
    </dialog>
  )
}
