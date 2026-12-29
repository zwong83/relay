import { useEffect, useRef, useState } from 'react'
import {
  Mic,
  MicOff,
  Phone,
  PhoneOff,
  ScreenShare,
  ScreenShareOff,
  Video,
  VideoOff,
  Maximize,
} from 'lucide-react'
import { call, type Thread } from './api'

type Invite = { id: string; peer: string; video: boolean; incoming: boolean; answer?: string }
type Session = {
  peer: string
  id?: string
  pc: RTCPeerConnection
  sound?: MediaStream
  remote: MediaStream
  audio?: MediaStreamTrack
  camera?: MediaStreamTrack
  screen?: MediaStreamTrack
  sender?: RTCRtpSender
  started?: number
  answered: boolean
  localOffer: boolean
  control: RTCDataChannel
  remoteVideo: boolean
  lastContact: number
  muted: boolean
}

function stop(stream: MediaStream) {
  stream.getTracks().forEach((t) => t.stop())
}

// Browsers can retain the final video frame after replaceTrack(null).
// Send an explicit on/off signal over the same peer connection.
function announce(s: Session) {
  if (s.control.readyState === 'open') s.control.send(s.camera || s.screen ? 'on' : 'off')
}

// Send a single complete description so no candidates are delivered out of order.
export async function gather(pc: RTCPeerConnection) {
  await pc.setLocalDescription()
  if (pc.iceGatheringState !== 'complete')
    await new Promise<void>((resolve) => {
      const done = () => {
        clearTimeout(timer)
        pc.removeEventListener('icegatheringstatechange', changed)
        resolve()
      }
      const timer = setTimeout(done, 5000)
      function changed() {
        if (pc.iceGatheringState === 'complete') done()
      }
      pc.addEventListener('icegatheringstatechange', changed)
    })
  return pc.localDescription!.sdp
}

export function Sound({ stream }: { stream: MediaStream }) {
  const ref = useRef<HTMLAudioElement>(null)
  const [blocked, setBlocked] = useState(false)
  useEffect(() => {
    const el = ref.current!
    el.srcObject = stream
    el.play().catch(() => setBlocked(true))
    return () => {
      el.srcObject = null
    }
  }, [stream])
  return (
    <>
      <audio ref={ref} autoPlay />
      {blocked && (
        <button
          onClick={() =>
            void ref.current
              ?.play()
              .then(() => setBlocked(false))
              .catch(() => {})
          }
        >
          Play call audio
        </button>
      )}
    </>
  )
}

function Feed({ stream, local = false }: { stream: MediaStream; local?: boolean }) {
  const ref = useRef<HTMLVideoElement>(null)
  useEffect(() => {
    const el = ref.current!
    el.srcObject = stream
    void el.play().catch(() => {})
    return () => {
      el.srcObject = null
    }
  }, [stream])
  return (
    <>
      <video
        ref={ref}
        playsInline
        autoPlay
        muted
        className={local ? 'local-feed' : 'remote-feed'}
      />
      {!local && document.fullscreenEnabled && (
        <button
          className="maximize"
          title="Full screen"
          onClick={() => void ref.current?.requestFullscreen().catch(() => {})}
        >
          <Maximize />
        </button>
      )}
    </>
  )
}

export function useCalls(threads: Thread[], open: (peer: string) => void) {
  const [client] = useState(() => crypto.randomUUID())
  const active = useRef<Session | null>(null)
  const [incoming, ring] = useState<Invite>()
  const [error, fail] = useState('')
  const [busy, setBusy] = useState(false)
  const [, render] = useState(0)
  const update = () => render((n) => n + 1)
  function hangup(id: string) {
    void call('calls/end', { id, client }).catch(() => {})
  }
  function finish(session: Session, reason = '', notify = true) {
    if (active.current !== session) return
    active.current = null
    if (notify && session.id) hangup(session.id)
    session.pc.close()
    session.audio?.stop()
    session.camera?.stop()
    session.screen?.stop()
    stop(session.remote)
    if (session.sound) stop(session.sound)
    setBusy(false)
    fail(reason)
    update()
  }
  useEffect(() => {
    let disposed = false
    let timer: number
    async function poll() {
      const session = active.current
      try {
        if (session && !session.id) return
        const state = await call<Partial<Invite>>('calls/status', { client })
        if (disposed || active.current !== session) return
        if (!session) {
          ring(state?.incoming ? (state as Invite) : undefined)
          return
        }
        if (session.id !== state?.id) {
          finish(session, 'Call ended.', false)
          return
        }
        session.lastContact = Date.now()
        if (session.localOffer && state.answer && !session.answered) {
          session.answered = true
          try {
            await session.pc.setRemoteDescription({ type: 'answer', sdp: state.answer })
          } catch {
            finish(session, 'Could not connect the call.')
          }
        }
        update()
      } catch {
        if (session && Date.now() - session.lastContact > 17000)
          finish(session, 'Call connection lost.')
      } finally {
        if (!disposed) timer = window.setTimeout(poll, active.current ? 950 : 2400)
      }
    }
    function leave() {
      if (active.current) finish(active.current)
    }
    void poll()
    window.addEventListener('pagehide', leave)
    return () => {
      disposed = true
      clearTimeout(timer)
      window.removeEventListener('pagehide', leave)
      leave()
    }
  }, [client])

  async function begin(peer: string, video: boolean, invite?: Invite) {
    if (active.current) return
    fail('')
    if (!navigator.mediaDevices?.getUserMedia || !window.RTCPeerConnection) {
      fail('Calls need a supported browser on HTTPS or localhost.')
      return
    }
    const pc = new RTCPeerConnection()
    const control = pc.createDataChannel('visual', { negotiated: true, id: 0 })
    const session: Session = {
      pc,
      peer,
      control,
      remoteVideo: false,
      remote: new MediaStream(),
      answered: false,
      localOffer: !invite,
      lastContact: Date.now(),
      muted: false,
    }
    control.onopen = () => announce(session)
    control.onmessage = (e) => {
      session.remoteVideo = e.data === 'on'
      update()
    }
    active.current = session
    ring(undefined)
    update()
    pc.ontrack = (e) => {
      const track = e.track
      if (track.kind === 'audio') session.sound = new MediaStream([track])
      else session.remote.addTrack(track)
      track.onmute = track.onunmute = track.onended = update
      update()
    }
    pc.onconnectionstatechange = () => {
      if (active.current !== session) return
      if (pc.connectionState === 'connected') session.started ??= Date.now()
      if (pc.connectionState === 'failed')
        finish(session, 'Call failed. Check your network and try again.')
      update()
    }
    try {
      const media = await navigator.mediaDevices.getUserMedia({ audio: true, video })
      if (active.current !== session) {
        stop(media)
        return
      }
      session.audio = media.getAudioTracks()[0]
      session.camera = media.getVideoTracks()[0]
      session.audio.onended = () => finish(session, 'Microphone disconnected.')
      if (session.camera)
        session.camera.onended = () => {
          session.camera = undefined
          announce(session)
          update()
        }
      if (invite) {
        const { offer } = await call<{ offer: string }>('calls/accept', { client, id: invite.id })
        session.id = invite.id
        if (active.current !== session) {
          hangup(invite.id)
          return
        }
        await pc.setRemoteDescription({ type: 'offer', sdp: offer })
      }
      pc.addTrack(session.audio, media)
      // Negotiate a video slot even on audio calls. Screen and camera can then
      // replace each other without giving either participant a second stream.
      const slot =
        pc.getTransceivers().find((t) => t.receiver.track.kind === 'video') ??
        pc.addTransceiver('video')
      slot.direction = 'sendrecv'
      session.sender = slot.sender
      await slot.sender.replaceTrack(session.camera ?? null)
      const sdp = await gather(pc)
      if (active.current !== session) return
      if (invite) {
        await call('calls/answer', { id: invite.id, client, answer: sdp })
        session.answered = true
      } else {
        const state = await call<Invite>('calls/start', { client, peer, offer: sdp, video })
        session.id = state.id
        if (active.current !== session) {
          hangup(state.id)
          return
        }
      }
      session.lastContact = Date.now()
      update()
    } catch (e) {
      finish(
        session,
        e instanceof DOMException
          ? 'Could not start the call. Check your microphone and camera permissions.'
          : (e as Error).message,
      )
    }
  }

  async function visual(s: Session, kind: 'camera' | 'screen') {
    if (!s.sender || busy) return
    fail('')
    setBusy(true)
    let track: MediaStreamTrack | undefined
    try {
      if (s[kind]) {
        await s.sender.replaceTrack(null)
        s[kind]?.stop()
        s[kind] = undefined
      } else {
        const stream =
          kind === 'camera'
            ? await navigator.mediaDevices.getUserMedia({ video: true })
            : await navigator.mediaDevices.getDisplayMedia({ video: true, audio: false })
        track = stream.getVideoTracks()[0]
        if (active.current !== s) {
          stop(stream)
          return
        }
        await s.sender.replaceTrack(track)
        s.camera?.stop()
        s.screen?.stop()
        s.camera = s.screen = undefined
        s[kind] = track
        track.onended = () => {
          if (s[kind] === track) {
            s[kind] = undefined
            announce(s)
            update()
          }
        }
      }
    } catch {
      track?.stop()
      if (active.current === s)
        fail(kind === 'camera' ? 'Camera unavailable.' : 'Screen sharing cancelled or unavailable.')
    } finally {
      if (active.current === s) {
        announce(s)
        setBusy(false)
      }
    }
  }

  function buttons(t: Thread) {
    if (t.members || t.state !== 'connected' || active.current || incoming) return null
    return (
      <>
        <button
          title="Voice call"
          aria-label="Voice call"
          onClick={() => void begin(t.peer, false)}
        >
          <Phone />
        </button>
        <button title="Video call" aria-label="Video call" onClick={() => void begin(t.peer, true)}>
          <Video />
        </button>
      </>
    )
  }
  const s = active.current
  const peer = s?.peer ?? incoming?.peer
  const person = threads.find((t) => t.peer === peer && !t.members && t.state === 'connected')
  useEffect(() => {
    if (s && !person) finish(s)
  }, [s, person])
  const seconds = s?.started ? Math.floor((Date.now() - s.started) / 1000) : 0
  const duration = [Math.floor(seconds / 60), seconds % 60]
    .map((n) => String(n).padStart(2, '0'))
    .join(':')
  const visible =
    s?.remoteVideo && s.remote.getVideoTracks().some((t) => t.readyState === 'live' && !t.muted)
  const local = s?.screen ?? s?.camera
  const [stream, setStream] = useState<MediaStream>()
  useEffect(() => {
    setStream(local ? new MediaStream([local]) : undefined)
  }, [local])
  const panel = (
    <>
      {error && (
        <button role="alert" className="call-error" onClick={() => fail('')}>
          {error} ×
        </button>
      )}
      {incoming && !s && person && (
        <div className="call-bar" role="status">
          <strong>
            {person.title} · Incoming {incoming.video ? 'video' : 'voice'} call
          </strong>
          <button
            className="primary"
            onClick={() => {
              open(incoming.peer)
              void begin(incoming.peer, incoming.video, incoming)
            }}
          >
            {incoming.video ? 'Accept video' : 'Accept'}
          </button>
          <button
            className="end"
            onClick={() => {
              hangup(incoming.id)
              ring(undefined)
            }}
          >
            Decline
          </button>
        </div>
      )}
      {s && (
        <div className="active-call">
          <div className="call-bar">
            <button onClick={() => open(s.peer)}>
              <Phone />
              {person?.title} ·{' '}
              {s.started
                ? duration
                : !s.id
                  ? 'Preparing…'
                  : s.answered
                    ? 'Connecting…'
                    : 'Calling…'}
            </button>
            <button
              title={s.muted ? 'Unmute' : 'Mute'}
              disabled={!s.audio}
              onClick={() => {
                if (s.audio) s.audio.enabled = s.muted
                s.muted = !s.muted
                update()
              }}
            >
              {s.muted ? <MicOff /> : <Mic />}
              <span>{s.muted ? 'Unmute' : 'Mute'}</span>
            </button>
            <button
              title={s.camera ? 'Stop video' : 'Start video'}
              disabled={busy || !s.started || !!s.screen}
              onClick={() => void visual(s, 'camera')}
            >
              {s.camera ? <VideoOff /> : <Video />}
              <span>{s.camera ? 'Stop video' : 'Start video'}</span>
            </button>
            <button
              title={s.screen ? 'Stop sharing' : 'Share screen'}
              className="share"
              disabled={busy || !s.started}
              onClick={() => void visual(s, 'screen')}
            >
              {s.screen ? <ScreenShareOff /> : <ScreenShare />}
              <span>{s.screen ? 'Stop sharing' : 'Share screen'}</span>
            </button>
            <button
              title="End call"
              aria-label="End call"
              className="end"
              onClick={() => finish(s)}
            >
              <PhoneOff />
            </button>
          </div>
          <div className={'feeds' + (visible ? ' receiving' : '') + (local ? ' sending' : '')}>
            {s.sound && <Sound stream={s.sound} />}
            {visible && <Feed stream={s.remote} />}
            {local && stream && <Feed stream={stream} local />}
          </div>
        </div>
      )}
    </>
  )
  return {
    buttons,
    panel,
    returnLabel: s ? 'Return to call' : incoming && person ? 'Incoming call' : undefined,
  }
}
