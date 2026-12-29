import { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { LogOut, MapPin, Mic, MicOff, Radio } from 'lucide-react'
import { call } from './api'
import { Avatar } from './brand'
import { Sound } from './calls'
import { timeLabel, type CalendarEvent, type Period } from './calendar-model'
import { MeetingAudio, type Attendee } from './meeting-audio'

export function useMeetingClock(events: Period[]) {
  const [, tick] = useState(0)
  const now = Date.now()
  let next = now + 60000 - (now % 60000)
  for (const event of events) {
    if (event.start > now) next = Math.min(next, event.start)
    if (event.end > now) next = Math.min(next, event.end)
  }
  useEffect(() => {
    const timer = setTimeout(() => tick((v) => v + 1), Math.max(1, next - Date.now()))
    return () => clearTimeout(timer)
  }, [next])
  return now
}

type Props = { event: CalendarEvent; me: string }

export function MeetingJoin({ event, me }: Props) {
  const now = useMeetingClock([event])
  const [open, setOpen] = useState(false)
  if (now < event.start || now >= event.end) return null
  return (
    <>
      <button
        className="primary meeting-join"
        aria-description={event.title}
        title={event.location === 'Online' ? 'Join with microphone off' : 'Join in person'}
        onClick={() => setOpen(true)}
      >
        Join
      </button>
      {open &&
        createPortal(
          <MeetingRoom event={event} me={me} leave={() => setOpen(false)} />,
          document.body,
        )}
    </>
  )
}

function MeetingRoom({ event, me, leave }: Props & { leave: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const audio = useRef<MeetingAudio | undefined>(undefined)
  const [peers, setPeers] = useState<Attendee[]>()
  const [streams, setStreams] = useState<Record<string, MediaStream>>({})
  const [enabled, setEnabled] = useState(false)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [warning, setWarning] = useState('')
  const online = event.location === 'Online'
  const path = 'calendar/meetings/' + encodeURIComponent(event.id)

  useEffect(() => {
    const el = dialog.current!
    el.showModal()
    let active = true
    let session: string | undefined
    let timer: number
    function disconnect() {
      active = false
      clearTimeout(timer)
      audio.current?.close()
      audio.current = undefined
      if (session) {
        void call(path + '/leave', { session }).catch(() => {})
        session = undefined
      }
    }
    async function sync() {
      try {
        if (!session) {
          const joined = await call<{ session: string }>(path + '/join', {})
          session = joined.session
          if (!active) return disconnect()
          if (online && window.RTCPeerConnection) {
            audio.current = new MeetingAudio(
              session,
              (id, stream) => setStreams((s) => ({ ...s, [id]: stream })),
              setWarning,
            )
          } else if (online) setWarning('Audio is unavailable in this browser.')
        }
        const others = await call<Attendee[]>(path + '/sync', {
          session,
          descriptions: audio.current?.descriptions(),
        })
        if (!active) return
        setPeers(others)
        setStreams((prev) =>
          Object.fromEntries(
            Object.entries(prev).filter(([id]) => others.some((p) => p.session === id)),
          ),
        )
        audio.current?.sync(others)
        timer = window.setTimeout(sync, online ? 1500 : 4000)
      } catch (err) {
        if (active) setError((err as Error).message)
        disconnect()
      }
    }
    void sync()
    return () => {
      disconnect()
      el.close()
    }
  }, [path, online])

  async function toggle() {
    if (!audio.current || pending) return
    setPending(true)
    try {
      await audio.current.microphone(!enabled)
      setEnabled(!enabled)
      setWarning('')
    } catch {
      setWarning('Could not use the microphone. Check browser permissions and try again.')
    } finally {
      setPending(false)
    }
  }

  return (
    <dialog ref={dialog} className="meeting-room" aria-label="Meeting room" onCancel={leave}>
      <div className="room-intro">
        <small>
          {online ? <Radio /> : <MapPin />}
          {online ? 'Voice meeting' : event.location}
        </small>
        <h2>{event.title}</h2>
        <p>Ends at {timeLabel(event.end)}</p>
      </div>
      {error ? (
        <p role="alert">{error}</p>
      ) : !peers ? (
        <p role="status">Joining…</p>
      ) : (
        <>
          <strong>In the meeting · {peers.length + 1}</strong>
          <ul>
            {[me, ...peers.map((p) => p.handle)].map((handle) => {
              const person = event.participants.find((p) => p.handle === handle)
              return (
                <li key={handle}>
                  <Avatar name={person?.display_name || handle} image={person?.avatar} />
                  {person?.display_name || handle}
                  {handle === me && ' (you)'}
                  {handle === event.organizer && <small>Organizer</small>}
                </li>
              )
            })}
          </ul>
          {peers.map(
            (p) => streams[p.session] && <Sound key={p.session} stream={streams[p.session]} />,
          )}
          {warning && <p role="alert">{warning}</p>}
        </>
      )}
      <div className="room-controls">
        {!error && peers && online && (
          <button disabled={pending || !audio.current} onClick={toggle}>
            {enabled ? (
              <>
                <Mic />
                Mute
              </>
            ) : (
              <>
                <MicOff />
                Unmute
              </>
            )}
          </button>
        )}
        <button onClick={leave}>
          <LogOut />
          {error ? 'Close' : 'Leave'}
        </button>
      </div>
    </dialog>
  )
}
