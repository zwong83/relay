import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import {
  Bell,
  BellOff,
  Pin,
  PinOff,
  LockKeyhole,
  CircleCheck,
  Info,
  TriangleAlert,
  CircleAlert,
} from 'lucide-react'
import { Avatar } from './brand'
import { call, when, type Message, type Thread } from './api'
import './notifications.css'

export type Block = {
  type:
    | 'heading'
    | 'text'
    | 'field'
    | 'fields'
    | 'date'
    | 'badge'
    | 'progress'
    | 'list'
    | 'divider'
    | 'spacer'
    | 'image'
    | 'footer'
  text?: string
  label?: string
  src?: string
  value?: number | string
  variant?: string
  items?: (string | { label: string; value: string })[]
  align?: 'left' | 'center' | 'right'
  padding?: number
  width?: number
}
export type Row = { gap: number; columns: { span: number; component?: Block }[] }
export type Layout = { rowGap: number; rows: Row[] }

export type StandardCard = {
  kind: 'standard'
  title: string
  description?: string
  fields?: { label: string; value: string }[]
  status?: { text: string; variant: 'success' | 'info' | 'warning' | 'danger' }
  progress?: number
  image?: { src: string; alt: string }
  footer?: string
}
export type Notification = StandardCard | Layout

export function StandardNotification({ card }: { card: StandardCard }) {
  const { title, description, fields, status, progress, image, footer } = card
  const StatusIcon =
    status &&
    { success: CircleCheck, info: Info, warning: TriangleAlert, danger: CircleAlert }[
      status.variant
    ]
  return (
    <div className="nt-card nt-standard">
      <div className="nt-card-title">
        <strong className="nt-heading">{title}</strong>
        {status && StatusIcon && (
          <span className={'nt-badge ' + status.variant}>
            <StatusIcon aria-hidden="true" />
            {status.text}
          </span>
        )}
      </div>
      {description && <div className="nt-description">{description}</div>}
      {image && <img src={image.src} alt={image.alt} />}
      {!!fields?.length && (
        <dl>
          {fields.map(({ label, value }, i) => (
            <div key={i}>
              <dt>{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
      )}
      {progress !== undefined && (
        <div className="nt-progress">
          <progress aria-label="Progress" max={100} value={progress} />
          <span>{progress}%</span>
        </div>
      )}
      {footer && <small className="nt-footnote">{footer}</small>}
    </div>
  )
}

function contents(b: Block) {
  switch (b.type) {
    case 'heading':
      return <strong className="nt-heading">{b.text}</strong>
    case 'field':
      return (
        <>
          <small>{b.label}</small>
          {b.text}
        </>
      )
    case 'fields':
    case 'list':
      return b.items?.map((v, i) =>
        typeof v === 'string' ? (
          <div key={i}>• {v}</div>
        ) : (
          <div key={i}>
            <small>{v.label}</small>
            {v.value}
          </div>
        ),
      )
    case 'date':
    case 'footer':
      return <small>{b.text}</small>
    case 'badge':
      return <span className={'nt-badge ' + b.variant}>{b.text}</span>
    case 'image':
      return b.src ? <img src={b.src} alt={b.text} /> : <small>Select an image</small>
    case 'progress':
      return (
        <>
          <progress aria-label="Progress" max={100} value={Number(b.value) || 0} />
          {b.value}%
        </>
      )
    case 'divider':
      return <hr />
    case 'spacer':
      return <div style={{ height: 8 }} />
    default:
      return b.text
  }
}
export function Content({ block: b }: { block: Block }) {
  return (
    <div
      className="nt-block"
      style={{
        width: (b.width ?? 100) + '%',
        textAlign: b.align,
        paddingBlock: b.padding ?? 4,
        marginInlineStart: b.align === 'right' || b.align === 'center' ? 'auto' : 0,
        marginInlineEnd: b.align === 'center' ? 'auto' : 0,
      }}
    >
      {contents(b)}
    </div>
  )
}
export const grid = (row: Row) => ({
  gridTemplateColumns: row.columns.map((c) => 'minmax(0,' + c.span + 'fr)').join(' '),
  gap: row.gap,
})
export function NotificationCard({ layout }: { layout: Layout }) {
  return (
    <div className="nt-card" style={{ gap: layout.rowGap }}>
      {layout.rows.map((row, i) => (
        <div key={i} className="nt-row" style={grid(row)}>
          {row.columns.map((c, j) => (
            <div key={j}>{c.component && <Content block={c.component} />}</div>
          ))}
        </div>
      ))}
    </div>
  )
}

export function NotificationConversation({
  thread: t,
  refresh,
  callPanel,
  active,
}: {
  thread: Thread
  refresh: () => Promise<void>
  callPanel: React.ReactNode
  active: boolean
}) {
  const base = 'threads/' + t.peer
  const history = useRef<HTMLDivElement>(null)
  const follow = useRef(true)
  const [atEnd, setAtEnd] = useState(true)
  const [older, setOlder] = useState<Message[]>([])
  const [done, setDone] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const last = t.messages.at(-1)?.id
  const first = t.messages[0]?.id
  const previousPage = useRef(t.messages)
  // Preserve the start of the window when a new delivery pushes a card off the inbox page.
  useLayoutEffect(() => {
    const previous = previousPage.current
    previousPage.current = t.messages
    if (first > previous[0]?.id && (older.length || !follow.current)) {
      setOlder((existing) => [...existing, ...previous.filter((m) => m.id < first)])
    }
  }, [first, t.messages, older.length])
  const messages = [...older.filter((m) => m.id < first), ...t.messages]
  const offset = useRef<number | undefined>(undefined)
  useLayoutEffect(() => {
    const el = history.current!
    if (offset.current != null) {
      el.scrollTop = el.scrollHeight - offset.current
      offset.current = undefined
    } else if (follow.current) el.scrollTop = el.scrollHeight
  }, [last, older])
  useEffect(() => {
    if (!active || !atEnd || !last || last <= t.seen) return
    const read = () => {
      if (!document.hidden)
        void call(base + '/read/' + last, {})
          .then(refresh)
          .catch((e) => setError(e.message))
    }
    read()
    document.addEventListener('visibilitychange', read)
    return () => document.removeEventListener('visibilitychange', read)
  }, [base, last, t.seen, active, atEnd, refresh])
  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }
  async function loadMore() {
    const more = await call<Message[]>(base + '?before=' + messages[0].id)
    const el = history.current!
    offset.current = el.scrollHeight - el.scrollTop
    setDone(more.length < 50)
    setOlder((existing) => [...more, ...existing])
  }
  const mute = t.muted ? 'Unmute notifications' : 'Mute notifications'
  const pin = t.pinnedAt ? 'Unpin conversation' : 'Pin conversation'
  return (
    <main>
      <header className="conversation-header">
        <Avatar name={t.title} image={t.avatar} />
        <div className="conversation-heading">
          <strong className="contact-name">
            <span>{t.title}</span>
            <span className="nt-app">APP</span>
          </strong>
          <small title={t.description}>{t.description || 'Notifications'}</small>
        </div>
        <button
          className={t.muted ? 'mute active' : 'mute'}
          disabled={busy}
          aria-label={mute}
          title={mute}
          onClick={() => run(() => call(base + '/mute', { muted: !t.muted }).then(refresh))}
        >
          {t.muted ? <BellOff /> : <Bell />}
        </button>
        <button
          className={t.pinnedAt ? 'pin active' : 'pin'}
          disabled={busy}
          aria-label={pin}
          title={pin}
          onClick={() => run(() => call(base + '/pin', { pinned: !t.pinnedAt }).then(refresh))}
        >
          {t.pinnedAt ? <PinOff /> : <Pin />}
        </button>
      </header>
      {callPanel}
      <div
        ref={history}
        className="history"
        onScroll={(e) => {
          const el = e.currentTarget
          follow.current = el.scrollHeight - el.scrollTop - el.clientHeight < 12
          setAtEnd(follow.current)
        }}
      >
        {!done && t.messages.length === 50 && (
          <button disabled={busy} onClick={() => run(loadMore)}>
            Earlier notifications
          </button>
        )}
        {messages.map((m) => (
          <div className="nt-message" key={m.id}>
            <time>{when(m.time)}</time>
            {m.notification &&
              ('kind' in m.notification ? (
                <StandardNotification card={m.notification} />
              ) : (
                <NotificationCard layout={m.notification} />
              ))}
          </div>
        ))}
      </div>
      {error && <p role="alert">{error}</p>}
      <div className="nt-readonly">
        <LockKeyhole /> Read-only notifications{t.muted ? ' · Muted' : ''}
      </div>
    </main>
  )
}
