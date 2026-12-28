import { useLayoutEffect, useRef, useState, type CSSProperties } from 'react'
import { CircleCheck, TriangleAlert } from 'lucide-react'
import {
  addDays,
  clockTime,
  dateKey,
  dayRange,
  localMinutes,
  slotTimes,
  type CalendarEvent,
  type Period,
} from './calendar-model'
import './calendar-timeline.css'

type Props = {
  now: number
  days: Date[]
  date: Date
  self: { display_name: string }
  events: CalendarEvent[]
  busy?: Period[]
  contact?: string
  openDay: (day: Date) => void
  openEvent: (event: CalendarEvent) => void
  create: (date: Date, minute: number) => void
}
const slots = Array.from({ length: 48 }, (_, i) => i * 30)
const shortDate = new Intl.DateTimeFormat('en-US', {
  weekday: 'short',
  day: 'numeric',
  month: 'short',
})
const weekday = new Intl.DateTimeFormat('en-US', { weekday: 'short' })
const percent = (minutes: number) => (minutes / 1440) * 100 + '%'

function onDay<T extends Period>(items: T[], day: Date) {
  const start = day.getTime()
  const end = addDays(day, 1).getTime()
  return items
    .filter((item) => item.start < end && item.end > start)
    .map((item) => {
      const from = item.start <= start ? 0 : localMinutes(item.start)
      const to = item.end >= end ? 1440 : localMinutes(item.end)
      return { item, from, to, allDay: item.start <= start && item.end >= end }
    })
}

// Reserve separate lanes only for events in the same overlapping cluster.
function positionEvents<T>(items: { item: T; from: number; to: number; allDay: boolean }[]) {
  const timed = items.filter((e) => !e.allDay).sort((a, b) => a.from - b.from || b.to - a.to)
  let group = { until: 0, ends: [] as number[] }
  return timed
    .map(({ item, from, to }) => {
      if (from >= group.until) group = { until: 0, ends: [] }
      const gap = group.ends.findIndex((t) => t <= from)
      const lane = gap < 0 ? group.ends.length : gap
      // Keep short events and events across a repeated local hour tappable.
      const until = Math.min(1440, Math.max(from + 18, to))
      group.ends[lane] = until
      group.until = Math.max(group.until, until)
      return { item, from, until, lane, group }
    })
    .map(({ item, from, until, lane, group }) => ({
      item,
      style: {
        top: percent(from),
        height: percent(until - from),
        left: (lane / group.ends.length) * 100 + '%',
        width: 100 / group.ends.length + '%',
      },
    }))
}

function SlotColumn({
  day,
  past,
  compare,
  selected,
  choose,
}: {
  day: Date
  past: boolean
  compare: boolean
  selected?: number
  choose: (minute: number) => void
}) {
  const [focused, setFocused] = useState(9 * 60)
  return (
    <div className="cal-slots">
      {slots.map((minute) => {
        const label = clockTime(minute)
        const valid = localMinutes(Date.parse(dateKey(day) + 'T' + label)) === minute
        return (
          <button
            key={minute}
            disabled={past || !valid}
            tabIndex={focused === minute ? 0 : -1}
            aria-label={
              compare ? 'Select ' + label : 'Create event on ' + dateKey(day) + ' at ' + label
            }
            aria-pressed={compare ? selected === minute : undefined}
            onFocus={() => setFocused(minute)}
            onKeyDown={(e) => {
              if (e.key !== 'ArrowUp' && e.key !== 'ArrowDown') return
              e.preventDefault()
              const step = e.key === 'ArrowUp' ? 'previousElementSibling' : 'nextElementSibling'
              let next = e.currentTarget[step]
              while (next?.hasAttribute('disabled')) next = next[step]
              if (next instanceof HTMLButtonElement) next.focus()
            }}
            onClick={() => choose(minute)}
          >
            <span>{label}</span>
          </button>
        )
      })}
    </div>
  )
}

export function CalendarTimeline({
  now,
  days,
  date,
  self,
  contact,
  busy,
  events,
  openDay,
  openEvent,
  create,
}: Props) {
  const [selected, select] = useState<number>()
  const scroll = useRef<HTMLDivElement>(null)
  const week = days.length > 1
  const compare = busy !== undefined
  const columns = days.map((day) => ({ day, items: onDay(events, day) }))
  const occupied = onDay(busy ?? [], date)
  const allDay =
    columns.some((c) => c.items.some((e) => e.allDay)) || occupied.some((e) => e.allDay)
  const today = dateKey(new Date(now))
  const minute = localMinutes(now)
  const showNow = days.some((day) => dateKey(day) === today)
  const past = dateKey(date) < today
  const times = selected === undefined || past ? undefined : slotTimes(selected)
  const overlap =
    times &&
    [...events, ...(busy ?? [])].some(
      (item) =>
        item.start < Date.parse(dateKey(date) + 'T' + times.to) &&
        item.end > Date.parse(dateKey(date) + 'T' + times.from),
    )
  // A date change remounts the timeline. Background refreshes should keep the user's scroll position.
  useLayoutEffect(() => {
    const el = scroll.current!
    const grid = el.querySelector<HTMLElement>('.cal-hours')!
    const head = el.querySelector<HTMLElement>('.cal-time-head')!
    const observer = new ResizeObserver(() =>
      el.style.setProperty('--head', head.offsetHeight + 'px'),
    )
    observer.observe(head)
    const first = Math.min(
      ...[...columns.flatMap((c) => c.items), ...occupied]
        .filter((e) => !e.allDay && (e.from > 0 || e.to < 480))
        .map((e) => e.from),
    )
    const anchor = Number.isFinite(first) ? first : dateKey(date) === today ? minute : 540
    el.scrollTop = (Math.max(0, anchor - 80) * grid.clientHeight) / 1440
    if (week) {
      const index = days.findIndex((d) => dateKey(d) === dateKey(date))
      el.scrollLeft = Math.max(
        0,
        (index - 1) * grid.querySelector<HTMLElement>('.cal-lane')!.clientWidth,
      )
    }
    return () => observer.disconnect()
  }, [])
  useLayoutEffect(() => {
    if (selected !== undefined)
      scroll.current?.querySelector('.cal-selection')?.scrollIntoView({ block: 'nearest' })
  }, [selected])
  const busyBlock = (period: Period, style?: CSSProperties) => (
    <div key={period.start} className="cal-block cal-occupied" style={style}>
      <span className="cal-block-label">
        <strong>Busy</strong>
        <small>{dayRange(period, date)}</small>
      </span>
    </div>
  )
  const eventBlock = (event: CalendarEvent, day: Date, style?: CSSProperties) => {
    const range = dayRange(event, day)
    return (
      <button
        key={event.id}
        className="cal-block"
        data-kind={event.kind}
        style={style}
        title={event.title + ' · ' + range}
        onClick={() => openEvent(event)}
      >
        <span className="cal-block-label">
          <strong>{event.title}</strong>
          {style && <small>{range}</small>}
          {style && event.location && <span>{event.location}</span>}
        </span>
      </button>
    )
  }
  return (
    <div className="cal-timeline">
      <div className="cal-time-scroll" ref={scroll}>
        <div
          className={'cal-sheet' + (week ? ' cal-week' : '')}
          style={{ '--columns': compare ? 2 : days.length } as CSSProperties}
        >
          <div className="cal-time-head">
            <small>
              {
                new Intl.DateTimeFormat('en', { timeZoneName: 'shortOffset' })
                  .formatToParts(date)
                  .find((p) => p.type === 'timeZoneName')?.value
              }
            </small>
            {days.map((day) =>
              week ? (
                <button
                  key={dateKey(day)}
                  onClick={() => openDay(day)}
                  aria-current={dateKey(day) === today ? 'date' : undefined}
                >
                  {weekday.format(day)} <b>{day.getDate()}</b>
                </button>
              ) : (
                <strong key={dateKey(day)}>{self.display_name}</strong>
              ),
            )}
            {compare && <strong>{contact}</strong>}
            {allDay && (
              <>
                <small>All day</small>
                {columns.map(({ day, items }) => (
                  <div key={dateKey(day)}>
                    {items.filter((e) => e.allDay).map((e) => eventBlock(e.item, day))}
                  </div>
                ))}
                {compare && (
                  <div>{occupied.filter((e) => e.allDay).map((e) => busyBlock(e.item))}</div>
                )}
              </>
            )}
          </div>
          <div className="cal-hours">
            <div className="cal-ruler" aria-hidden="true">
              {showNow && (
                <span className="cal-now-label" style={{ top: percent(minute) }}>
                  {clockTime(minute)}
                </span>
              )}
              {slots
                .filter((m) => m % 60 === 0)
                .map((m) => (
                  <small key={m}>{clockTime(m)}</small>
                ))}
            </div>
            {columns.map(({ day, items }) => (
              <div
                key={dateKey(day)}
                className="cal-lane"
                role="region"
                aria-label={week ? shortDate.format(day) : self.display_name}
              >
                <SlotColumn
                  day={day}
                  past={dateKey(day) < today}
                  compare={compare}
                  selected={times ? selected : undefined}
                  choose={(m) => (compare ? select(m) : create(day, m))}
                />
                {positionEvents(items).map(({ item, style }) => eventBlock(item, day, style))}
              </div>
            ))}
            {compare && (
              <div className="cal-lane cal-peer-hours" role="region" aria-label={contact}>
                {positionEvents(occupied).map(({ item, style }) => busyBlock(item, style))}
              </div>
            )}
            {selected !== undefined && times && (
              <div
                className="cal-selection"
                style={{ top: percent(selected), height: percent(Math.min(60, 1440 - selected)) }}
              >
                <strong>
                  {times.from} – {times.to}
                </strong>
              </div>
            )}
            {showNow && <div className="cal-now" style={{ top: percent(minute) }} />}
          </div>
        </div>
      </div>
      {compare && (
        <div className="cal-choice">
          {past ? (
            <small>Choose today or a later date to plan a meeting.</small>
          ) : selected !== undefined && times ? (
            <>
              <div role="status">
                <strong>
                  {shortDate.format(date)} · {times.from} – {times.to}
                </strong>
                {overlap ? (
                  <small className="warning">
                    <TriangleAlert />
                    Conflict · You can still invite
                  </small>
                ) : (
                  <small>
                    <CircleCheck />
                    No conflicts
                  </small>
                )}
              </div>
              <button className="primary" onClick={() => create(date, selected)}>
                Create
              </button>
            </>
          ) : (
            <small>{!busy.length ? 'No busy times. ' : ''}Tap a time to plan a meeting.</small>
          )}
        </div>
      )}
    </div>
  )
}
