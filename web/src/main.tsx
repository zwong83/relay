import { useEffect, useRef, useState, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import {
  ArrowLeft,
  AudioLines,
  Ban,
  Check,
  ChevronDown,
  ChevronsUpDown,
  CircleUserRound,
  ContactRound,
  Ellipsis,
  Inbox,
  Menu,
  MessageCircle,
  MessageSquare,
  Search,
  SendHorizontal,
  SquarePen,
  UserMinus,
  UserPlus,
  UsersRound,
  X,
} from 'lucide-react'
import '@fontsource-variable/inter'
import './style.css'
import { request, useInbox, unread, Rejected, type Profile, type Thread, type Send } from './api'

const byHandle: Record<string, Profile> = {}
const clock = new Intl.DateTimeFormat('en', { hour: 'numeric', minute: '2-digit' })
const day = new Intl.DateTimeFormat('en', { month: 'short', day: 'numeric', year: 'numeric' })
const date = (time: number) =>
  day.format(time) === day.format(Date.now()) ? 'Today' : day.format(time)
const tail = (t: Thread) => t.messages.at(-1)

function Avatar({ id }: { id: string }) {
  return (
    <span aria-hidden="true" className={'avatar ' + id}>
      {byHandle[id].name
        .split(' ')
        .map((w) => w[0])
        .join('')}
    </span>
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
    <dialog ref={dialog} onCancel={close} aria-label={title}>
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
  refresh,
  back,
  details,
}: {
  thread: Thread
  me: string
  refresh: () => void
  back: () => void
  details: () => void
}) {
  const { peer, messages, state } = thread
  const key = 'relay.draft.' + me + '.' + peer
  const [draft, setDraft] = useState(sessionStorage.getItem(key) ?? '')
  const [retry, setRetry] = useState<Send | null>(
    JSON.parse(sessionStorage.getItem(key + '.retry') ?? 'null'),
  )
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const scroll = useRef<HTMLDivElement>(null)
  const bottom = useRef(true)
  const last = tail(thread)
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
    if (bottom.current || last.author === me) el.scrollTop = el.scrollHeight
    const mark = () => {
      bottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < 10
      if (
        el.clientHeight > 0 &&
        document.visibilityState === 'visible' &&
        bottom.current &&
        thread.seen < last.id
      ) {
        void request('threads/' + peer + '/read/' + last.id, me, 'POST')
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
  }, [last?.id, thread.seen, me, peer, refresh])

  async function send() {
    if (!draft.trim() || busy) return
    const input = retry ?? { body: draft, requestId: crypto.randomUUID() }
    setError('')
    setBusy(true)
    pending(input)
    try {
      await request('threads/' + peer + '/messages', me, 'POST', input)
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
      <header>
        <button className="mobile" onClick={back} aria-label="Back to messages">
          <ArrowLeft />
        </button>
        <Avatar id={peer} />
        <strong>{byHandle[peer].name}</strong>
        <small>@{peer}</small>
        <button title="Conversation details" onClick={details}>
          <Ellipsis />
        </button>
      </header>
      <div className="history" ref={scroll} role="log" aria-label="Conversation">
        <div className="intro">
          <Avatar id={peer} />
          <h2>{byHandle[peer].name}</h2>
          <p>
            {messages.length
              ? 'This is the beginning of your conversation.'
              : 'No messages yet. Send a message to get started.'}
          </p>
        </div>
        {messages.map((m, i) => {
          const prev = messages[i - 1]
          const divider = !prev || date(prev.time) !== date(m.time)
          const group = !divider && m.author === prev.author && m.time - prev.time < 180000
          return (
            <div key={m.id}>
              {divider && <div className="divider">{date(m.time)}</div>}
              <article className={group ? 'follow' : ''}>
                {!group && <Avatar id={m.author} />}
                <div>
                  {!group && (
                    <div className="author">
                      <strong>{byHandle[m.author].name}</strong>
                      {m.author === me && <em>You</em>} <small>{clock.format(m.time)}</small>
                    </div>
                  )}
                  <div className="body">{m.body}</div>
                </div>
              </article>
            </div>
          )
        })}
      </div>
      <footer>
        {error && <p role="alert">{error}</p>}
        {retry && !busy && (
          <p role="status">Unconfirmed · Retry to check this send without duplicating it.</p>
        )}
        {state === 'connected' ? (
          <form
            onSubmit={(e) => {
              e.preventDefault()
              void send()
            }}
          >
            <textarea
              aria-label="Message"
              rows={1}
              placeholder={'Message ' + byHandle[peer].name + '…'}
              value={draft}
              onChange={(e) => edit(e.target.value)}
              readOnly={!!retry || busy}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
                  e.preventDefault()
                  void send()
                }
              }}
            />
            <button
              className="primary"
              aria-label={retry ? 'Retry' : 'Send'}
              disabled={!draft.trim() || busy}
            >
              {busy ? 'Sending…' : retry ? 'Retry' : <SendHorizontal />}
            </button>
          </form>
        ) : (
          <button className="muted" onClick={details}>
            Messaging unavailable · View contact options
          </button>
        )}
      </footer>
    </main>
  )
}

type Panel =
  | 'Switch demo profile'
  | 'Add contact'
  | 'Contacts'
  | 'Requests'
  | 'Conversation details'
  | 'New message'
function App({ me, switchTo }: { me: string; switchTo: (id: string) => void }) {
  const { inbox, live, online, refresh } = useInbox(me)
  const [selection, setSelection] = useState('')
  const [panel, setPanel] = useState<Panel>()
  const [query, setQuery] = useState('')
  const [filter, setFilter] = useState(false)
  const [lookup, setLookup] = useState('')
  const [error, setError] = useState('')
  const [menu, setMenu] = useState(false)
  const [mobileChat, setMobileChat] = useState(false)
  const all = inbox?.threads ?? []
  const contacts = all.filter((t) => t.state === 'connected')
  const requests = all.filter((t) => ['sent', 'received'].includes(t.state))
  const chats = all
    .filter((t) => t.messages.length || t.state === 'connected')
    .sort((a, b) => (tail(b)?.time ?? 0) - (tail(a)?.time ?? 0))
  const visible = chats.filter(
    (t) =>
      (!filter || unread(t)) &&
      (byHandle[t.peer].name + ' ' + t.peer).toLowerCase().includes(query.trim().toLowerCase()),
  )
  const current = chats.find((t) => t.peer === selection) ?? chats[0]
  useEffect(() => {
    if (current && current.peer !== selection) setSelection(current.peer)
  }, [current?.peer, selection])
  if (!inbox)
    return (
      <div className="splash">
        {online ? 'Opening Relay…' : <button onClick={refresh}>Connection failed · Retry</button>}
      </div>
    )
  function modal(p?: Panel) {
    setPanel(p)
    setLookup('')
    setError('')
    setMenu(false)
  }
  function open(peer: string) {
    setSelection(peer)
    modal()
    setMobileChat(true)
  }
  function action(t: Thread, verb: string, label: string, icon?: ReactNode) {
    return (
      <button
        key={verb}
        onClick={async () => {
          setError('')
          try {
            await request('contacts/' + t.peer + '/' + verb, me, 'POST')
            await refresh()
            if (verb === 'accept') open(t.peer)
            if (verb === 'block' || verb === 'remove') modal()
          } catch (e) {
            setError((e as Error).message)
            void refresh()
          }
        }}
      >
        {icon}
        {label}
      </button>
    )
  }
  function row(t: Thread) {
    return (
      <div className="row" key={t.peer}>
        <Avatar id={t.peer} />
        <span>
          {byHandle[t.peer].name}
          <small>@{t.peer}</small>
        </span>
        {t.state === 'sent' && action(t, 'cancel', 'Cancel request')}
        {t.state === 'received' && (
          <>
            {action(t, 'decline', 'Decline')}
            {action(t, 'accept', 'Accept', <Check />)}
          </>
        )}
        {t.state === 'none' && action(t, 'request', 'Connect', <UserPlus />)}
        {t.state === 'cooldown' && <small>Try again after 7 days</small>}
        {t.state === 'blocked' && action(t, 'unblock', 'Unblock')}
        {t.state === 'connected' &&
          (panel === 'Conversation details' ? (
            action(t, 'remove', 'Remove', <UserMinus />)
          ) : (
            <button onClick={() => open(t.peer)}>
              <MessageCircle />
              Message
            </button>
          ))}
      </div>
    )
  }
  return (
    <div className={'shell' + (mobileChat && current ? ' reading' : '') + (menu ? ' menu' : '')}>
      <nav>
        <header>
          <AudioLines className="mark" />
          <b>Relay</b>
          <button className="mobile" onClick={() => setMenu(false)} aria-label="Close menu">
            <X />
          </button>
        </header>
        <button
          className="selected"
          onClick={() => {
            setMenu(false)
            setFilter(false)
            setQuery('')
          }}
        >
          <MessageSquare />
          Messages
        </button>
        <button onClick={() => modal('Contacts')}>
          <UsersRound />
          Contacts
        </button>
        <button onClick={() => modal('Requests')}>
          <Inbox />
          Requests{requests.some((t) => t.state === 'received') && <i />}
        </button>
        <div className="label">Direct messages</div>
        {contacts.map((t) => (
          <button key={t.peer} onClick={() => open(t.peer)}>
            <Avatar id={t.peer} />
            {byHandle[t.peer].name}
          </button>
        ))}
        <div className="status">
          <i className={!online ? 'offline' : live ? 'live' : ''} />
          {!online ? 'Reconnecting…' : live ? 'Live updates' : 'Periodic updates'}
        </div>
        <button
          className="profile"
          onClick={() => modal('Switch demo profile')}
          title="Switch demo profile"
        >
          <Avatar id={me} />
          <span>
            {byHandle[me].name}
            <small>Demo profile</small>
          </span>
          <ChevronsUpDown />
        </button>
      </nav>
      <aside>
        <header>
          <button className="mobile" aria-label="Menu" onClick={() => setMenu(true)}>
            <Menu />
          </button>
          <strong>Messages</strong>
          <button title="New message" onClick={() => modal('New message')}>
            <SquarePen />
          </button>
        </header>
        <label>
          <Search />
          <input
            value={query}
            placeholder="Find a conversation"
            onChange={(e) => setQuery(e.target.value)}
          />
        </label>
        <button className="filter" onClick={() => setFilter(!filter)}>
          {filter ? 'Unread' : 'All conversations'}
          <ChevronDown />
        </button>
        {visible.map((t) => {
          const last = tail(t)
          return (
            <button
              key={t.peer}
              className={'thread ' + (current?.peer === t.peer ? 'active' : '')}
              onClick={() => open(t.peer)}
            >
              <Avatar id={t.peer} />
              <span>
                {byHandle[t.peer].name}
                <small>
                  {last ? (last.author === me ? 'You: ' : '') + last.body : 'Start chatting'}
                </small>
              </span>
              <div>
                {last && (
                  <small>
                    {date(last.time) === 'Today'
                      ? clock.format(last.time)
                      : new Date(last.time).toLocaleDateString()}
                  </small>
                )}
                {unread(t) > 0 && <b>{unread(t)}</b>}
              </div>
            </button>
          )
        })}
        {!visible.length && (
          <p className="empty">
            {query ? 'No matches' : filter ? 'All caught up' : 'No conversations yet'}
          </p>
        )}
        <button className="add" onClick={() => modal('Add contact')}>
          <UserPlus />
          Add contact
        </button>
      </aside>
      {current ? (
        <Conversation
          key={current.peer + String(mobileChat)}
          thread={current}
          me={me}
          refresh={refresh}
          back={() => setMobileChat(false)}
          details={() => modal('Conversation details')}
        />
      ) : (
        <main className="splash">
          <ContactRound />
          <h2>Start a conversation</h2>
          <button className="primary" onClick={() => modal('Add contact')}>
            Add contact
          </button>
        </main>
      )}
      {!online && (
        <div className="notice" role="alert">
          Offline · Showing saved messages
        </div>
      )}
      {panel && (
        <Modal title={panel} close={() => modal()}>
          {panel === 'Switch demo profile' && (
            <>
              <p>
                Local sandbox · Use fictional data only. Open a second tab and choose another
                profile to chat.
              </p>
              {Object.values(byHandle).map((p) => (
                <button
                  className="row"
                  key={p.handle}
                  onClick={() => {
                    modal()
                    switchTo(p.handle)
                  }}
                >
                  <Avatar id={p.handle} />
                  <span>
                    {p.name}
                    <small>@{p.handle}</small>
                  </span>
                  {p.handle === me && <Check />}
                </button>
              ))}
            </>
          )}
          {panel === 'Add contact' && (
            <>
              <label>
                <CircleUserRound />
                <input
                  autoFocus
                  aria-label="Username"
                  placeholder="Exact username"
                  value={lookup}
                  onChange={(e) => setLookup(e.target.value)}
                />
              </label>
              {!lookup ? (
                <p>Enter an exact demo username, such as noah or iris.</p>
              ) : all.find((t) => t.peer === lookup.toLowerCase()) ? (
                all.filter((t) => t.peer === lookup.toLowerCase()).map(row)
              ) : (
                <p>No matching profile</p>
              )}
            </>
          )}
          {panel === 'Requests' &&
            (requests.length ? requests.map(row) : <p>No pending requests.</p>)}
          {(panel === 'Contacts' || panel === 'New message') && (
            <>
              {contacts.map(row)}
              {panel === 'Contacts' && all.filter((t) => t.state === 'blocked').map(row)}
              <button onClick={() => modal('Add contact')}>
                <UserPlus />
                Add contact
              </button>
            </>
          )}
          {panel === 'Conversation details' && current && (
            <>
              {row(current)}
              <p>
                Removing or blocking a contact stops new direct messages. Previous messages stay
                visible.
              </p>
              {current.state !== 'blocked' && action(current, 'block', 'Block contact', <Ban />)}
            </>
          )}
          {error && <p role="alert">{error}</p>}
        </Modal>
      )}
    </div>
  )
}

function Root() {
  const [me, setMe] = useState('')
  const [failed, setFailed] = useState(false)
  async function boot() {
    try {
      const users: Profile[] = await (await request('profiles', '')).json()
      for (const p of users) byHandle[p.handle] = p
      const saved = sessionStorage.getItem('relay.me')
      setMe(saved && byHandle[saved] ? saved : users[0].handle)
    } catch {
      setFailed(true)
    }
  }
  useEffect(() => {
    void boot()
  }, [])
  if (!me)
    return (
      <div className="splash">
        {failed ? <button onClick={boot}>Start the API and retry</button> : 'Opening Relay…'}
      </div>
    )
  return (
    <App
      key={me}
      me={me}
      switchTo={(id) => {
        sessionStorage.setItem('relay.me', id)
        setMe(id)
      }}
    />
  )
}

createRoot(document.getElementById('root')!).render(<Root />)
