import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { createRoot } from 'react-dom/client'
import {
  Ban,
  Check,
  ArrowUpRight,
  Sparkles,
  Ellipsis,
  Pin,
  PinOff,
  Inbox,
  MessageCircle,
  PanelLeftClose,
  PanelLeftOpen,
  UserRound,
  MonitorSmartphone,
  LockKeyhole,
  LogOut,
  SquareCheckBig,
  Search,
  ArrowUp,
  SquarePen,
  UserMinus,
  UserPlus,
  UsersRound,
  X,
} from 'lucide-react'
import '@fontsource-variable/inter'
import './style.css'
import './brand.css'
import './floating.css'
import { useCalls } from './calls'
import { ticket, TicketPicker, MessageBody, previewText } from './tickets'
import { Avatar, RelayMark, ThemeSwitch } from './brand'
import { useTyping } from './typing'
import {
  call,
  logout,
  useInbox,
  Rejected,
  when,
  type Info,
  type Inbox as InboxData,
  type Thread,
  type Send,
  type Lookup,
  type Message,
} from './api'
import { Access, Action, Field, Settings } from './account'
import { Help, Restricted, Review } from './support'
import { Settings2, LifeBuoy, ShieldCheck, Plus } from 'lucide-react'

const clock = new Intl.DateTimeFormat('en', { hour: 'numeric', minute: '2-digit' })
const day = new Intl.DateTimeFormat('en', { month: 'short', day: 'numeric', year: 'numeric' })
const date = (time: number) =>
  day.format(time) === day.format(Date.now()) ? 'Today' : day.format(time)
const tail = (t: Thread) => t.messages.at(-1)

function CreateMenu({ choose }: { choose: (action: 'Add contact' | 'New group') => void }) {
  const id = useId()
  const root = useRef<HTMLDivElement>(null)
  const trigger = useRef<HTMLButtonElement>(null)
  const [mode, setMode] = useState<'hover' | 'open'>()
  useEffect(() => {
    if (!mode) return
    function outside(event: PointerEvent) {
      if (!root.current?.contains(event.target as Node)) setMode(undefined)
    }
    function escape(event: KeyboardEvent) {
      if (event.key !== 'Escape') return
      event.preventDefault()
      if (root.current?.contains(document.activeElement)) trigger.current?.focus()
      setMode(undefined)
    }
    document.addEventListener('pointerdown', outside)
    document.addEventListener('keydown', escape, true)
    return () => {
      document.removeEventListener('pointerdown', outside)
      document.removeEventListener('keydown', escape, true)
    }
  }, [mode])
  function select(action: 'Add contact' | 'New group') {
    setMode(undefined)
    trigger.current?.focus()
    choose(action)
  }
  return (
    <div
      className="dock-create"
      ref={root}
      onPointerLeave={() => {
        if (mode === 'hover') setMode(undefined)
      }}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node)) setMode(undefined)
      }}
    >
      <button
        className="create-trigger"
        aria-label="Create"
        ref={trigger}
        aria-expanded={!!mode}
        aria-controls={id}
        onPointerEnter={(event) => {
          if (event.pointerType === 'mouse' && !mode) setMode('hover')
        }}
        onClick={() => setMode(mode === 'open' ? undefined : 'open')}
      >
        <Plus />
      </button>
      {mode && (
        <div
          className="create-options"
          id={id}
          role="group"
          aria-label="Create options"
          onFocus={() => setMode('open')}
        >
          <div>
            <button onClick={() => select('Add contact')}>
              <UserPlus />
              Add contact
            </button>
            <button onClick={() => select('New group')}>
              <UsersRound />
              New group
            </button>
          </div>
        </div>
      )}
    </div>
  )
}

function ConversationAvatar({
  thread,
  index,
  selected,
  expanded,
  arrival,
  me,
  open,
}: {
  thread: Thread
  index: number
  selected: boolean
  expanded: boolean
  arrival?: number
  me: string
  open: () => void
}) {
  const root = useRef<HTMLDivElement>(null)
  const id = useId()
  const [position, setPosition] = useState<{ left: number; top: number; incoming?: number } | null>(
    null,
  )
  const last = tail(thread)
  // A hover preview belongs to the avatar's previous position in the stack.
  useLayoutEffect(() => setPosition(null), [index, expanded])
  useEffect(() => {
    if (!arrival || expanded) return
    const el = root.current!
    const rect = el.getBoundingClientRect()
    const rail = el.parentElement!.getBoundingClientRect()
    if (rect.top + 32 < rail.top || rect.top + 32 > rail.bottom) return
    setPosition((current) =>
      current && !current.incoming
        ? current
        : {
            left: rect.right + 10,
            top: Math.max(8, Math.min(rect.top, innerHeight - 120)),
            incoming: arrival,
          },
    )
    return () => setPosition((current) => (current?.incoming ? null : current))
  }, [arrival, expanded])
  function preview() {
    if (expanded) return
    const rect = root.current!.getBoundingClientRect()
    setPosition({
      left: Math.max(12, Math.min(rect.right + 12, innerWidth - 312)),
      top: Math.max(12, Math.min(rect.top, innerHeight - 320)),
    })
  }
  useEffect(() => {
    if (!position) return
    const dismiss = (event: Event) => {
      if (event instanceof KeyboardEvent && event.key !== 'Escape') return
      if (event.type === 'pointerdown' && root.current?.contains(event.target as Node)) return
      if (
        event.type === 'scroll' &&
        position.incoming &&
        event.target instanceof HTMLElement &&
        event.target === root.current?.parentElement &&
        event.target.scrollTop === 0
      )
        return
      setPosition(null)
    }
    document.addEventListener('pointerdown', dismiss)
    document.addEventListener('keydown', dismiss)
    window.addEventListener('resize', dismiss)
    window.addEventListener('scroll', dismiss, true)
    return () => {
      document.removeEventListener('pointerdown', dismiss)
      document.removeEventListener('keydown', dismiss)
      window.removeEventListener('resize', dismiss)
      window.removeEventListener('scroll', dismiss, true)
    }
  }, [position])
  return (
    <div
      className="avatar-conversation"
      ref={root}
      onPointerEnter={(e) => {
        if (e.pointerType !== 'touch') preview()
      }}
      onPointerLeave={(e) => {
        if (e.pointerType !== 'touch' && !root.current?.contains(document.activeElement))
          setPosition(null)
      }}
      onFocusCapture={preview}
      onBlurCapture={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget as Node)) setPosition(null)
      }}
    >
      <button
        className={'thread ' + (selected ? 'active' : '')}
        aria-label={
          thread.title +
          (thread.unread ? ', ' + thread.unread + ' unread messages' : '') +
          (thread.pinnedAt ? ', pinned' : '')
        }
        aria-current={selected ? 'true' : undefined}
        aria-describedby={position ? id : undefined}
        onClick={() => {
          setPosition(null)
          open()
        }}
      >
        <span className="avatar-ring">
          <Avatar name={thread.title} image={thread.avatar} group={!!thread.members} />
          {!!thread.pinnedAt && (
            <span className="pin-marker" aria-hidden="true">
              <Pin />
            </span>
          )}
          {thread.unread > 0 && (
            <span className="unread-dot" aria-hidden="true">
              {thread.unread > 99 ? '99+' : thread.unread}
            </span>
          )}
        </span>
        {expanded && (
          <>
            <span className="avatar-name">
              {thread.title}
              <small>
                {last
                  ? (last.author === me ? 'You: ' : thread.members ? last.name + ': ' : '') +
                    previewText(last.body)
                  : 'No messages yet'}
              </small>
            </span>
            {last && (
              <time>
                {date(last.time) === 'Today'
                  ? clock.format(last.time)
                  : new Date(last.time).toLocaleDateString(undefined, {
                      month: 'short',
                      day: 'numeric',
                    })}
              </time>
            )}
          </>
        )}
      </button>
      {!expanded && (
        <button
          className="preview-trigger"
          aria-label={'Preview latest message from ' + thread.title}
          aria-describedby={position ? id : undefined}
          onClick={preview}
        >
          <Ellipsis />
        </button>
      )}
      {position?.incoming &&
        position.incoming === arrival &&
        last &&
        createPortal(
          <div
            id={id}
            role="status"
            className="arrival"
            style={{ left: position.left, top: position.top }}
          >
            <strong>
              {last.name}
              {thread.members ? ' · ' + thread.title : ''}
            </strong>
            <p>{previewText(last.body)}</p>
          </div>,
          document.body,
        )}
      {position &&
        !position.incoming &&
        createPortal(
          <div id={id} role="tooltip" className="message-preview" style={position}>
            <div className="preview-heading">
              <Avatar name={thread.title} image={thread.avatar} group={!!thread.members} />
              <div>
                <strong>{thread.title}</strong>
                <small>{thread.members ? 'Private group' : '@' + thread.peer}</small>
              </div>
              {thread.unread > 0 && <span className="preview-unread">{thread.unread} unread</span>}
            </div>
            <div className="preview-meta">
              <span>Latest message</span>
              {last && <time>{clock.format(last.time)}</time>}
            </div>
            <p>
              {last ? (
                <>
                  <strong>{last.author === me ? 'You' : last.name.split(' ')[0]}</strong> ·{' '}
                  {previewText(last.body)}
                </>
              ) : thread.closed ? (
                'This conversation is archived.'
              ) : (
                'No messages yet. Say hello.'
              )}
            </p>
            <div className="preview-footer">
              Select the avatar to open the conversation <ArrowUpRight />
            </div>
          </div>,
          document.body,
        )}
    </div>
  )
}

function Modal({
  title,
  close,
  children,
}: {
  title: string
  close: () => void
  children: ReactNode
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    dialog.current?.showModal()
  }, [])
  return (
    <dialog
      className={
        title === 'Conversation details' ? 'drawer' : title === 'Account' ? 'account-menu' : ''
      }
      ref={dialog}
      onCancel={close}
      aria-label={title}
      onClick={(event) => {
        if (event.target !== event.currentTarget || !event.currentTarget.className) return
        const box = event.currentTarget.getBoundingClientRect()
        if (
          event.clientX < box.left ||
          event.clientX > box.right ||
          event.clientY < box.top ||
          event.clientY > box.bottom
        )
          close()
      }}
    >
      <header>
        <strong>{title}</strong>
        <button onClick={close} aria-label="Close">
          <X />
        </button>
      </header>
      <section>{children}</section>
    </dialog>
  )
}

function Conversation({
  thread,
  me,
  portraits,
  togglePin,
  calls,
  refresh,
  details,
}: {
  thread: Thread
  me: string
  portraits: ReadonlyMap<string, string | undefined>
  togglePin: () => Promise<void>
  calls: ReturnType<typeof useCalls>
  refresh: () => void
  details: () => void
}) {
  const { peer, messages, state } = thread
  const key = 'relay.draft.' + JSON.stringify([me, peer, thread.period_id])
  const [history, extend] = useState<Message[]>([])
  const previousPage = useRef(messages)
  const windowVersion = useRef(0)
  useEffect(() => {
    const earlier = previousPage.current
    previousPage.current = messages
    // A reconnect can jump past an entire page. Only merge overlapping pages.
    if (earlier.length && (!messages.length || earlier.at(-1)!.id < messages[0].id)) {
      windowVersion.current++
      extend([])
      atEnd(false)
      return
    }
    if (messages.length === 50 && earlier.length && earlier[0].id < messages[0].id) {
      extend((items) => [...items, ...earlier.filter((m) => m.id < messages[0].id)])
    }
  }, [messages])
  const [loading, setLoading] = useState(false)
  const [end, atEnd] = useState(false)
  const combined = [...history.filter((m) => m.id < (messages[0]?.id ?? 0)), ...messages]
  async function older() {
    const el = scroll.current!
    const version = windowVersion.current
    setLoading(true)
    try {
      const more = await call<Message[]>('threads/' + peer + '?before=' + combined[0].id)
      if (version !== windowVersion.current) return
      const previous = el.scrollHeight
      extend((old) => [...more, ...old])
      atEnd(more.length < 50)
      requestAnimationFrame(() => {
        el.scrollTop += el.scrollHeight - previous
      })
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setLoading(false)
    }
  }
  const [draft, setDraft] = useState(sessionStorage.getItem(key) ?? '')
  const [retry, setRetry] = useState<Send | null>(
    JSON.parse(sessionStorage.getItem(key + '.retry') ?? 'null'),
  )
  const [busy, setBusy] = useState(false)
  const [sharing, setSharing] = useState(false)
  const [pinning, setPinning] = useState(false)
  const pinLabel = thread.pinnedAt ? 'Unpin conversation' : 'Pin conversation'
  const [error, setError] = useState('')
  const scroll = useRef<HTMLDivElement>(null)
  const bottom = useRef(true)
  const last = tail(thread)
  const typing = useTyping(peer, state === 'connected', last?.id)
  useEffect(() => {
    const el = scroll.current!
    const observer = new ResizeObserver(() => {
      if (bottom.current) el.scrollTop = el.scrollHeight
    })
    observer.observe(el)
    return () => observer.disconnect()
  }, [])
  const needsHistory =
    thread.unread > combined.filter((m) => m.id > thread.seen && m.author !== me).length
  function edit(value: string) {
    sessionStorage.setItem(key, value)
    setDraft(value)
  }
  function pending(value: Send | null) {
    sessionStorage.setItem(key + '.retry', JSON.stringify(value))
    setRetry(value)
  }
  useEffect(() => {
    if (retry && messages.some((m) => m.author === me && m.requestId === retry.requestId)) {
      pending(null)
      edit('')
    }
  }, [messages, retry])
  useEffect(() => {
    const el = scroll.current
    if (!el || !last) return
    if (!loading && (bottom.current || last.author === me)) el.scrollTop = el.scrollHeight
    const mark = () => {
      bottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < 10
      if (
        el.clientHeight > 0 &&
        document.visibilityState === 'visible' &&
        bottom.current &&
        !needsHistory &&
        thread.seen < last.id
      ) {
        void call('threads/' + peer + '/read/' + last.id, {})
          .then(refresh)
          .catch(() => {})
      }
    }
    mark()
    document.addEventListener('visibilitychange', mark)
    el.addEventListener('scroll', mark)
    return () => {
      document.removeEventListener('visibilitychange', mark)
      el.removeEventListener('scroll', mark)
    }
  }, [last?.id, thread.seen, me, peer, refresh, needsHistory])

  const [checking, setChecking] = useState(false)
  const [receipt, setReceipt] = useState('')
  async function checkReceipt() {
    if (!retry || busy || checking) return
    setChecking(true)
    setError('')
    try {
      const result = await call<{ accepted: boolean }>(
        'threads/' + peer + '/messages/' + retry.requestId,
      )
      if (result.accepted) {
        pending(null)
        edit('')
        refresh()
      } else {
        setReceipt('No confirmation yet. Retry uses the same message ID.')
      }
    } catch {
      setReceipt('Status unavailable. Check again when connected.')
    } finally {
      setChecking(false)
    }
  }
  async function send() {
    if (!draft.trim() || busy || checking) return
    typing.stop()
    setReceipt('')
    const input = retry ?? { body: draft, requestId: crypto.randomUUID() }
    setError('')
    setBusy(true)
    pending(input)
    try {
      await call('threads/' + peer + '/messages', input)
      edit('')
      pending(null)
    } catch (e) {
      if (e instanceof Rejected) {
        pending(null)
        setError(e.message)
      }
    } finally {
      refresh()
      setBusy(false)
    }
  }

  return (
    <main>
      <header className="conversation-header">
        <Avatar name={thread.title} image={thread.avatar} group={!!thread.members} />
        <button
          className="conversation-heading"
          onClick={details}
          aria-label={'View details for ' + thread.title}
        >
          <strong>{thread.title}</strong>
          <small>
            {thread.members
              ? thread.members.length +
                (thread.members.length === 1 ? ' member' : ' members') +
                ' · Private group'
              : peer.startsWith('~')
                ? 'Retained conversation'
                : '@' + peer + ' · Direct message'}
          </small>
        </button>
        {calls.buttons(thread)}
        <button
          title={pinLabel}
          aria-label={pinLabel}
          className={thread.pinnedAt ? 'pin active' : 'pin'}
          disabled={pinning}
          onClick={async () => {
            setPinning(true)
            try {
              await togglePin()
            } finally {
              setPinning(false)
            }
          }}
        >
          {thread.pinnedAt ? <PinOff /> : <Pin />}
        </button>
        <button title="Conversation details" aria-label="Conversation details" onClick={details}>
          <Ellipsis />
        </button>
      </header>
      {calls.panel}
      <div className="history" ref={scroll} role="log" aria-label="Conversation">
        {messages.length === 50 && !end ? (
          <button disabled={loading} onClick={older}>
            {needsHistory ? 'Load earlier unread messages' : 'Load earlier messages'}
          </button>
        ) : (
          !messages.length && (
            <div className="intro">
              <Avatar name={thread.title} image={thread.avatar} group={!!thread.members} />
              <span className="eyebrow">
                {thread.members ? 'Your shared space' : 'Just the two of you'}
              </span>
              <h2>{thread.title}</h2>
              <p>No messages yet. Send a message to get started.</p>
            </div>
          )
        )}
        {combined.map((m, i) => {
          const prev = combined[i - 1]
          const divider = !prev || date(prev.time) !== date(m.time)
          const group = !divider && m.author === prev.author && m.time - prev.time < 180000
          const mine = m.author === me
          const image = peer === m.author ? thread.avatar : portraits.get(m.author)
          return (
            <div key={m.id}>
              {divider && <div className="divider">{date(m.time)}</div>}
              <article
                title={'Message ID ' + m.id}
                className={(mine ? 'mine' : 'theirs') + (group ? ' follow' : '')}
              >
                {!group && <Avatar name={m.name} image={image} />}
                <div className="message-content">
                  {!group && thread.members && (
                    <div className="author">
                      <strong>{mine ? 'You' : m.name}</strong>
                      <small>{clock.format(m.time)}</small>
                    </div>
                  )}
                  <MessageBody body={m.body} />
                </div>
                {!thread.members && !group && <time>{clock.format(m.time)}</time>}
              </article>
            </div>
          )
        })}
      </div>
      <footer>
        <div className="typing-status">
          {typing.people.length > 0 && (
            <div className="typing-indicator" role="status" aria-live="polite">
              <span className="typing-dots" aria-hidden="true">
                <i />
                <i />
                <i />
              </span>
              <span>
                {typing.people.length === 1
                  ? typing.people[0].name + ' is typing'
                  : typing.people.length === 2
                    ? typing.people.map((p) => p.name).join(' and ') + ' are typing'
                    : typing.people[0].name +
                      ' and ' +
                      (typing.people.length - 1) +
                      ' others are typing'}
              </span>
            </div>
          )}
        </div>
        {error && <p role="alert">{error}</p>}
        {retry && !busy && (
          <p role="status">
            {receipt || 'Unconfirmed. Check whether Relay received your message.'}
            <button disabled={checking} onClick={checkReceipt}>
              {checking ? 'Checking…' : 'Check status'}
            </button>
          </p>
        )}
        {state === 'connected' ? (
          <>
            {sharing && (
              <TicketPicker recipient={thread.title} close={() => setSharing(false)} stage={edit} />
            )}
            <form
              onSubmit={(e) => {
                e.preventDefault()
                void send()
              }}
            >
              {ticket(draft) ? (
                <div className="staged">
                  <MessageBody body={draft} />
                  <button
                    type="button"
                    aria-label="Remove ticket"
                    disabled={busy || !!retry}
                    onClick={() => edit('')}
                  >
                    <X />
                  </button>
                </div>
              ) : (
                <>
                  <button
                    type="button"
                    className="attach"
                    disabled={busy || !!retry || !!draft.trim()}
                    aria-label="Share ticket"
                    title={
                      draft.trim()
                        ? 'Send or clear your draft before adding a ticket'
                        : 'Share ticket'
                    }
                    onClick={() => setSharing(true)}
                  >
                    <SquareCheckBig />
                  </button>
                  <textarea
                    aria-label="Message"
                    rows={1}
                    placeholder={'Message ' + thread.title + '…'}
                    value={draft}
                    onChange={(e) => {
                      edit(e.target.value)
                      typing.change(e.target.value)
                    }}
                    onBlur={typing.stop}
                    readOnly={!!retry || busy}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
                        e.preventDefault()
                        void send()
                      }
                    }}
                  />
                </>
              )}
              <button
                className="primary"
                aria-label={retry ? 'Retry' : 'Send'}
                disabled={!draft.trim() || busy || checking}
              >
                {busy ? 'Sending…' : retry ? 'Retry' : <ArrowUp />}
              </button>
            </form>
          </>
        ) : (
          <button className="muted" onClick={details}>
            {state === 'archived'
              ? 'Read-only archive · Details'
              : 'Messaging unavailable · View contact options'}
          </button>
        )}
        {state === 'connected' && (
          <div className="composer-hint">
            <span>
              <kbd>Enter</kbd> to send · <kbd>Shift ↵</kbd> for a new line
            </span>
          </div>
        )}
      </footer>
    </main>
  )
}

type Panel =
  | 'Account'
  | 'Contacts'
  | 'Requests'
  | 'Add contact'
  | 'New message'
  | 'New group'
  | 'Conversation details'
  | 'Settings'
  | 'Support'
  | 'Review queue'
  | 'Request ownership'
type State = ReturnType<typeof useInbox>

function App({ inbox, info, session }: { inbox: InboxData; info: Info; session: State }) {
  const { online, live, refresh } = session
  const { self, threads, invites } = inbox
  const me = self.handle
  const [selection, setSelection] = useState('')
  const [panel, setPanel] = useState<Panel>()
  const [query, setQuery] = useState('')
  const [error, fail] = useState('')
  const [result, setResult] = useState<Lookup>()
  const [filter, setFilter] = useState<'All' | 'Unread' | 'Groups' | 'Pinned'>('All')
  const [expanded, setExpanded] = useState(false)
  const [focus, setFocus] = useState(false)
  const [settingsPage, setSettingsPage] = useState('Profile')
  const calls = useCalls(threads, open)
  function showDock(show: boolean) {
    setExpanded(show)
    if (show) setFocus(false)
    else {
      setQuery('')
      setFilter('All')
    }
  }
  useEffect(() => {
    function shortcut(e: KeyboardEvent) {
      if (e.defaultPrevented || panel || document.querySelector('dialog[open]')) return
      if (e.key === 'Escape' && expanded) showDock(false)
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        showDock(true)
      }
    }
    document.addEventListener('keydown', shortcut)
    return () => document.removeEventListener('keydown', shortcut)
  }, [expanded, panel])
  const [arrival, setArrival] = useState<{ peer: string; id: number }>()
  const previousThreads = useRef(threads)
  const contacts = threads.filter((t) => !t.members && t.state === 'connected')
  const requests = threads.filter((t) => ['sent', 'received'].includes(t.state))
  const chats = threads
    .filter((t) => t.messages.length || t.members || t.state === 'connected')
    // Post IDs follow the same global order as inbox history, even for equal timestamps.
    .sort(
      (a, b) => (tail(b)?.id ?? 0) - (tail(a)?.id ?? 0) || (b.pinnedAt ?? 0) - (a.pinnedAt ?? 0),
    )
  const visible = chats.filter(
    (t) =>
      (filter === 'All' ||
        (filter === 'Unread' && t.unread) ||
        (filter === 'Groups' && t.members) ||
        (filter === 'Pinned' && t.pinnedAt)) &&
      (t.title + ' ' + t.peer).toLowerCase().includes(query.toLowerCase().trim()),
  )
  const pinned = visible.filter((t) => t.pinnedAt)
  const regular = visible.filter((t) => !t.pinnedAt)
  const pinnedList = useRef<HTMLDivElement>(null)
  const regularList = useRef<HTMLDivElement>(null)
  const newestPin = pinned.length ? tail(pinned[0])?.id : undefined
  const newestRegular = regular.length ? tail(regular[0])?.id : undefined
  useLayoutEffect(() => {
    if (pinnedList.current) pinnedList.current.scrollTop = 0
  }, [newestPin, filter, query])
  useLayoutEffect(() => {
    if (regularList.current) regularList.current.scrollTop = 0
  }, [newestRegular, filter, query])
  const current = chats.find((t) => t.peer === selection) ?? (!selection ? chats[0] : undefined)
  const portraits = new Map(contacts.map((t) => [t.peer, t.avatar]))
  portraits.set(me, self.avatar)
  for (const member of current?.members ?? []) {
    if (member.avatar) portraits.set(member.handle, member.avatar)
  }
  const pending = requests.filter((t) => t.state === 'received').length + invites.length
  useEffect(() => {
    const before = previousThreads.current
    previousThreads.current = threads
    if (before === threads || panel || document.hidden || query) return
    const latest = new Map(before.map((t) => [t.peer, tail(t)?.id ?? 0]))
    let incoming: typeof arrival
    for (const t of threads) {
      const m = tail(t)
      if (
        t.peer !== current?.peer &&
        t.state === 'connected' &&
        t.unread &&
        m &&
        m.author !== me &&
        m.id > (latest.get(t.peer) ?? 0) &&
        m.id > (incoming?.id ?? 0)
      ) {
        incoming = { peer: t.peer, id: m.id }
      }
    }
    if (incoming) setArrival(incoming)
  }, [threads, current, me, panel, query])
  useEffect(() => {
    if (!arrival) return
    const dismiss = () => setArrival(undefined)
    const timer = setTimeout(dismiss, 4500)
    document.addEventListener('visibilitychange', dismiss)
    return () => {
      clearTimeout(timer)
      document.removeEventListener('visibilitychange', dismiss)
    }
  }, [arrival])
  useEffect(() => {
    if (!selection && current) setSelection(current.peer)
  }, [selection, current])
  const previous = useRef('')
  useEffect(() => {
    if (selection && !current && previous.current === selection) {
      setPanel(undefined)
      setSelection('')
      fail('Conversation no longer available.')
    }
    previous.current = current?.peer ?? ''
  }, [selection, current])
  function modal(next?: Panel) {
    setArrival(undefined)
    setPanel(next)
    setResult(undefined)
    fail('')
  }
  function open(peer: string) {
    setSelection(peer)
    if (matchMedia('(max-width: 760px)').matches) showDock(false)
    modal()
  }
  async function run(path: string, after?: () => void, data: object = {}) {
    try {
      fail('')
      await call(path, data)
      await refresh()
      after?.()
    } catch (e) {
      fail((e as Error).message)
      void refresh()
    }
  }
  function row(p: string, title: string, state: Thread['state'], avatar?: string) {
    const action = (verb: string, label: string, icon?: ReactNode) => (
      <button
        onClick={() => {
          if (
            verb === 'block' &&
            !confirm(
              'Stop direct contact? You will still see each other in shared groups. You can leave a group or report an interaction separately.',
            )
          )
            return
          void run('contacts/' + p + '/' + verb, () => {
            if (verb === 'accept') open(p)
            else if (verb === 'request') modal('Requests')
            else if (panel === 'Conversation details' || panel === 'Add contact') modal()
          })
        }}
      >
        {icon}
        {label}
      </button>
    )
    return (
      <div className="row" key={p}>
        <Avatar name={title} image={avatar} />
        <span>
          {title}
          <small>{!p.startsWith('~') && '@' + p}</small>
        </span>
        {state === 'sent' && action('cancel', 'Cancel request')}
        {state === 'received' && (
          <>
            {action('decline', 'Decline')}
            {action('accept', 'Accept', <Check />)}
          </>
        )}
        {state === 'none' && !p.startsWith('~') && action('request', 'Connect', <UserPlus />)}
        {state === 'cooldown' && <small>Seven-day wait after decline</small>}
        {state === 'blocked' && action('unblock', 'Unblock')}
        {state === 'connected' &&
          (panel === 'Conversation details' ? (
            action('remove', 'Remove', <UserMinus />)
          ) : (
            <button onClick={() => open(p)}>
              <MessageCircle />
              Message
            </button>
          ))}
        {(panel === 'Conversation details' || state === 'received') &&
          state !== 'blocked' &&
          !p.startsWith('~') &&
          action('block', 'Block', <Ban />)}
      </div>
    )
  }
  function group(t: Thread) {
    const owner = t.owner_id === me
    const path = 'groups/' + t.peer + '/'
    const act = (a: string, target?: string) =>
      run(
        path + a,
        () => {
          if (a === 'leave' || a === 'close') modal()
        },
        { target },
      )
    return (
      <>
        <p>
          {t.description || 'Private group'} · {t.members!.length}/100 members
        </p>
        {t.closed ? (
          <p>Read-only until {when(t.closed + 30 * 86400000)}</p>
        ) : (
          <>
            {owner && (
              <details>
                <summary>Edit group</summary>
                <Action
                  label="Save changes"
                  run={async (d) => {
                    await call(path + 'edit', d)
                    await refresh()
                    return 'Group updated.'
                  }}
                >
                  <Field label="Name" name="title" value={t.title} />
                  <Field label="Description" name="description" value={t.description} optional />
                </Action>
              </details>
            )}
            {t.successor === me && (
              <>
                <p>You have been offered ownership.</p>
                <button onClick={() => act('take')}>Accept ownership</button>
                <button onClick={() => act('refuse')}>Decline ownership</button>
              </>
            )}
          </>
        )}
        {t.members!.map((p) => (
          <div className="row member-row" key={p.handle}>
            <Avatar name={p.display_name} image={portraits.get(p.handle)} />
            <span>
              {p.display_name}
              <small>
                @{p.handle} {t.owner_id === p.handle ? '· Owner' : ''}
              </small>
            </span>
            {owner && p.handle !== me && !t.closed && (
              <>
                <button disabled={t.successor === p.handle} onClick={() => act('offer', p.handle)}>
                  {t.successor === p.handle ? 'Offered' : 'Offer ownership'}
                </button>
                <button
                  onClick={() => {
                    if (confirm('Remove this member and end their access?'))
                      void act('remove', p.handle)
                  }}
                >
                  Remove
                </button>
              </>
            )}
          </div>
        ))}
        {!t.closed && (
          <>
            {owner ? (
              <>
                <h4>Invite contacts</h4>
                {contacts
                  .filter((c) => !t.members!.some((m) => m.handle === c.peer))
                  .map((c) => (
                    <button
                      key={c.peer}
                      disabled={t.pending?.includes(c.peer)}
                      onClick={() => act('invite', c.peer)}
                    >
                      <UserPlus />
                      {t.pending?.includes(c.peer) ? 'Invited' : 'Invite'} {c.title}
                    </button>
                  ))}
                <button
                  onClick={() => {
                    if (
                      confirm('Close this group? The read-only archive will expire after 30 days.')
                    )
                      void act('close')
                  }}
                >
                  Close group
                </button>
              </>
            ) : (
              <button onClick={() => modal('Request ownership')}>
                Owner unavailable? Request help
              </button>
            )}
            <button
              onClick={() => {
                if (confirm('Leave and lose access to this group history?')) void act('leave')
              }}
            >
              Leave group
            </button>
          </>
        )}
      </>
    )
  }
  const person = (t: Thread) => row(t.peer, t.title, t.state, t.avatar)
  const avatar = (t: Thread, index: number) => (
    <ConversationAvatar
      key={t.peer}
      index={index}
      thread={t}
      expanded={expanded}
      selected={current?.peer === t.peer}
      arrival={
        arrival?.peer === t.peer &&
        arrival.id === tail(t)?.id &&
        t.unread &&
        t.peer !== current?.peer
          ? arrival.id
          : undefined
      }
      me={me}
      open={() => open(t.peer)}
    />
  )
  return (
    <div
      className={
        'shell horizontal-shell avatar-rail-layout floating' +
        (expanded ? ' expanded' : '') +
        (focus ? ' focus-mode' : '') +
        (panel === 'Conversation details' ? ' inspecting' : '')
      }
    >
      <nav className="top-navigation" aria-label="Primary navigation">
        <header>
          <RelayMark className="mark" />
          <b>Relay</b>
        </header>
        <div
          className="status"
          title={!online ? 'Reconnecting…' : live ? 'Live updates' : 'Periodic updates'}
        >
          <i className={!online ? 'offline' : live ? 'live' : ''} />
          <span className="visually-hidden">
            {!online ? 'Reconnecting…' : live ? 'Live updates' : 'Periodic updates'}
          </span>
        </div>
        <div className="primary-links">
          <button
            title="Search chats"
            aria-label="Search chats"
            aria-expanded={expanded}
            onClick={() => showDock(!expanded)}
          >
            <Search />
          </button>
          <button title="Contacts" onClick={() => modal('Contacts')}>
            <UsersRound />
            <span>Contacts</span>
          </button>
          <button title="Requests" onClick={() => modal('Requests')}>
            <Inbox />
            <span>Requests</span>
            {pending > 0 && <em>{pending}</em>}
          </button>
          <button
            title={focus ? 'Show dock' : 'Focus mode'}
            aria-label={focus ? 'Show dock' : 'Focus mode'}
            aria-pressed={focus}
            onClick={() => {
              showDock(false)
              setFocus(!focus)
            }}
          >
            {focus ? <PanelLeftOpen /> : <PanelLeftClose />}
          </button>
        </div>
        <ThemeSwitch />
        <button
          className="profile"
          onClick={() => modal('Account')}
          title="Account settings"
          aria-label="Account settings"
        >
          <Avatar name={self.display_name} image={self.avatar} />
          <span className="visually-hidden">{self.display_name}</span>
        </button>
      </nav>
      <aside className="conversation-dock" aria-label="Conversations" hidden={focus}>
        {expanded && (
          <div className="conversation-controls">
            <div className="dock-title">
              <strong>Chats</strong>
              <button
                title="New message"
                aria-label="New message"
                onClick={() => modal('New message')}
              >
                <SquarePen />
              </button>
              <button
                title="Collapse chats"
                aria-label="Collapse chats"
                onClick={() => showDock(false)}
              >
                <PanelLeftClose />
              </button>
            </div>
            {calls.returnLabel && (
              <button
                className="mobile-call-link primary"
                aria-live="polite"
                onClick={() => showDock(false)}
              >
                {calls.returnLabel}
              </button>
            )}
            <label className="conversation-search">
              <Search />
              <input
                autoFocus
                value={query}
                aria-label="Find a conversation"
                placeholder="Find a conversation"
                onChange={(e) => setQuery(e.target.value)}
              />
            </label>
            <div className="conversation-tabs" role="group" aria-label="Filter conversations">
              {(['All', 'Unread', 'Groups', 'Pinned'] as const).map((name) => (
                <button
                  key={name}
                  aria-label={name === 'All' ? 'All messages' : name}
                  aria-pressed={filter === name}
                  className={filter === name ? 'selected' : ''}
                  onClick={() => setFilter(name)}
                >
                  {name}
                  {name === 'Unread' && <span>{chats.filter((t) => t.unread > 0).length}</span>}
                </button>
              ))}
            </div>
          </div>
        )}
        <div className="avatar-strip">
          {pinned.length > 0 && (
            <div className="avatar-scroll" role="group" aria-label="Pinned chats" ref={pinnedList}>
              {pinned.map(avatar)}
            </div>
          )}
          {pinned.length > 0 && regular.length > 0 && <hr className="pin-divider" />}
          {(regular.length > 0 || !visible.length) && (
            <div className="avatar-scroll" role="group" aria-label="Other chats" ref={regularList}>
              {regular.map(avatar)}
              {!visible.length && (
                <div className="dock-empty">
                  <MessageCircle />
                  <span>
                    {query
                      ? 'No matching conversations'
                      : filter === 'Groups'
                        ? 'No groups yet'
                        : filter === 'Pinned'
                          ? 'No pinned chats'
                          : filter === 'Unread'
                            ? 'You’re all caught up'
                            : 'Your next hello awaits. Add a contact to begin.'}
                  </span>
                </div>
              )}
            </div>
          )}
          <CreateMenu choose={modal} />
        </div>
      </aside>
      {current ? (
        <Conversation
          key={current.peer + ':' + current.period_id}
          thread={current}
          calls={calls}
          me={me}
          portraits={portraits}
          togglePin={() =>
            run('threads/' + current.peer + '/pin', undefined, { pinned: !current.pinnedAt })
          }
          refresh={refresh}
          details={() => modal('Conversation details')}
        />
      ) : (
        <main className="splash">
          {calls.panel}
          <div className="empty-art" aria-hidden="true">
            <span className="orbit orbit-one" />
            <span className="orbit orbit-two" />
            <span className="empty-art-icon">
              <RelayMark />
            </span>
            <span className="satellite satellite-one">
              <MessageCircle />
            </span>
            <span className="satellite satellite-two">
              <UsersRound />
            </span>
          </div>
          <span className="eyebrow">A little closer, every day</span>
          <h2>
            Your people.
            <br />
            <span>One shared space.</span>
          </h2>
          <p>
            A quick hello. A big idea. A conversation that matters.
            <br />
            Make space for all of it in Relay.
          </p>
          <div className="empty-actions">
            <button className="primary" onClick={() => modal('Add contact')}>
              <UserPlus />
              Add contact
              <ArrowUpRight />
            </button>
            <button className="secondary" onClick={() => modal('New group')}>
              <Plus />
              Create group
            </button>
          </div>
          <div className="welcome-features">
            <span>
              <MessageCircle />
              Direct messages
            </span>
            <span>
              <UsersRound />
              Private groups
            </span>
            <span>
              <Sparkles />
              Less noise, more connection
            </span>
          </div>
        </main>
      )}
      {!online && (
        <div className="notice" role="alert">
          Connection interrupted · Retrying
        </div>
      )}
      {!panel && error && (
        <button className="notice" onClick={() => fail('')}>
          {error} <X />
        </button>
      )}
      {panel && (
        <Modal key={panel} title={panel} close={() => modal()}>
          {panel === 'Account' && (
            <>
              <div className="account-summary">
                <Avatar name={self.display_name} image={self.avatar} />
                <div>
                  <strong>{self.display_name}</strong>
                  <p>@{me}</p>
                </div>
              </div>
              <button
                onClick={() => {
                  setSettingsPage('Profile')
                  modal('Settings')
                }}
              >
                <UserRound />
                Profile
              </button>
              <button
                onClick={() => {
                  setSettingsPage('Devices')
                  modal('Settings')
                }}
              >
                <MonitorSmartphone />
                Devices
              </button>
              <button
                onClick={() => {
                  setSettingsPage('Security')
                  modal('Settings')
                }}
              >
                <LockKeyhole />
                Security
              </button>
              <hr />
              <button onClick={() => modal('Support')}>
                <LifeBuoy />
                Support &amp; my cases
              </button>
              {self.reviewer && (
                <button onClick={() => modal('Review queue')}>
                  <ShieldCheck />
                  Review queue
                </button>
              )}
              <hr />
              <button onClick={() => void logout().catch((e) => fail(e.message))}>
                <LogOut />
                Sign out
              </button>
            </>
          )}
          {panel === 'Settings' && (
            <Settings user={self} refresh={refresh} initialPage={settingsPage} />
          )}
          {panel === 'Review queue' && <Review />}
          {panel === 'Support' && <Help user={self} info={info} target={current?.peer ?? ''} />}
          {panel === 'Request ownership' && (
            <Help user={self} info={info} start="Succession" target={current?.peer} />
          )}
          {panel === 'New group' && (
            <Action
              label="Create group"
              primary
              run={async (d) => {
                const room = await call<{ id: string }>('groups', d)
                await refresh()
                open(room.id)
                modal('Conversation details')
              }}
            >
              <Field name="title" label="Group name" />
              <Field name="description" label="Description" optional />
              <p>New members see messages sent after they join.</p>
            </Action>
          )}
          {panel === 'Add contact' && (
            <>
              <Action
                label="Find contact"
                primary
                run={async (d) => {
                  setResult(undefined)
                  setResult(await call<Lookup>('contacts?handle=' + encodeURIComponent(d.handle)))
                }}
              >
                <Field name="handle" label="Exact username" />
              </Action>
              {result && row(result.handle, result.display_name, result.state, result.avatar)}
            </>
          )}
          {panel === 'Requests' && (
            <>
              <p>
                Manage contact requests you’ve sent or received and invitations to private groups.
              </p>
              {requests.map(person)}
              {invites.map((i) => (
                <div className="row" key={i.room}>
                  <span>
                    {i.title}
                    <small>
                      From @{i.inviter} · expires {when(i.expires)}
                    </small>
                  </span>
                  <button onClick={() => run('groups/' + i.room + '/decline')}>Decline</button>
                  <button onClick={() => run('groups/' + i.room + '/accept', () => open(i.room))}>
                    Join
                  </button>
                </div>
              ))}
              {!requests.length && !invites.length && <p>No pending requests.</p>}
            </>
          )}
          {(panel === 'Contacts' || panel === 'New message') && (
            <>
              {contacts.map(person)}
              {panel === 'Contacts' && threads.filter((t) => t.state === 'blocked').map(person)}
              <button onClick={() => modal('Add contact')}>
                <UserPlus />
                Add contact
              </button>
              <button onClick={() => modal('New group')}>
                <Plus />
                New group
              </button>
            </>
          )}
          {panel === 'Conversation details' && current && (
            <>
              {current.members ? (
                group(current)
              ) : (
                <>
                  {person(current)}
                  <p>{current.description}</p>
                  <p>
                    Removing a contact ends sending. Earlier messages stay visible. Blocking does
                    not hide shared group messages.
                  </p>
                </>
              )}
              <button onClick={() => modal('Support')}>Report an interaction</button>
            </>
          )}
          {error && <p role="alert">{error}</p>}
        </Modal>
      )}
    </div>
  )
}

function Root() {
  const session = useInbox()
  const [info, set] = useState<Info>()
  useEffect(() => {
    void call<Info>('auth/info')
      .then(set)
      .catch(() => {})
  }, [])
  const { guest, inbox, refresh } = session
  if (!info || (!guest && !inbox))
    return (
      <div className="splash">
        <RelayMark className="mark" />
        Opening Relay…<button onClick={() => location.reload()}>Retry</button>
      </div>
    )
  if (!inbox || inbox.restricted)
    return (
      <>
        <ThemeSwitch />
        {inbox ? (
          <Restricted user={inbox.self} info={info} />
        ) : (
          <Access info={info} refresh={refresh} />
        )}
      </>
    )
  return <App key={inbox.self.handle} inbox={inbox} info={info} session={session} />
}
createRoot(document.getElementById('root')!).render(<Root />)
