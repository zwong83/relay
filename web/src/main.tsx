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
import {
  call,
  useInbox,
  unread,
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
import { Settings2, LifeBuoy, ShieldCheck, Hash, Plus } from 'lucide-react'

const clock = new Intl.DateTimeFormat('en', { hour: 'numeric', minute: '2-digit' })
const day = new Intl.DateTimeFormat('en', { month: 'short', day: 'numeric', year: 'numeric' })
const date = (time: number) =>
  day.format(time) === day.format(Date.now()) ? 'Today' : day.format(time)
const tail = (t: Thread) => t.messages.at(-1)

function Avatar({ name, image, group = false }: { name: string; image?: string; group?: boolean }) {
  const color = ['maya', 'leo', 'iris', 'alex', 'sofia', 'noah'][name.charCodeAt(0) % 6]
  return (
    <span aria-hidden="true" className={'avatar ' + color}>
      {group ? (
        <Hash />
      ) : image ? (
        <img alt="" src={image} />
      ) : (
        name
          .trim()
          .split(/\s+/)
          .slice(0, 2)
          .map((x) => Array.from(x)[0])
          .join('')
      )}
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
  const [error, setError] = useState('')
  const scroll = useRef<HTMLDivElement>(null)
  const bottom = useRef(true)
  const last = tail(thread)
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
      <header>
        <button className="mobile" onClick={back} aria-label="Back to messages">
          <ArrowLeft />
        </button>
        <Avatar name={thread.title} image={thread.avatar} group={!!thread.members} />
        <strong>{thread.title}</strong>
        <small>
          {thread.members
            ? thread.members.length + ' members'
            : peer.startsWith('~')
              ? ''
              : '@' + peer}
        </small>
        <button title="Conversation details" onClick={details}>
          <Ellipsis />
        </button>
      </header>
      <div className="history" ref={scroll} role="log" aria-label="Conversation">
        {messages.length === 50 && !end ? (
          <button disabled={loading} onClick={older}>
            {needsHistory ? 'Load earlier unread messages' : 'Load earlier messages'}
          </button>
        ) : (
          <div className="intro">
            <Avatar name={thread.title} image={thread.avatar} group={!!thread.members} />
            <h2>{thread.title}</h2>
            <p>
              {messages.length
                ? 'This is the beginning of your conversation.'
                : 'No messages yet. Send a message to get started.'}
            </p>
          </div>
        )}
        {combined.map((m, i) => {
          const prev = combined[i - 1]
          const divider = !prev || date(prev.time) !== date(m.time)
          const group = !divider && m.author === prev.author && m.time - prev.time < 180000
          return (
            <div key={m.id}>
              {divider && <div className="divider">{date(m.time)}</div>}
              <article title={'Message ID ' + m.id} className={group ? 'follow' : ''}>
                {!group && (
                  <Avatar name={m.name} image={peer === m.author ? thread.avatar : undefined} />
                )}
                <div>
                  {!group && (
                    <div className="author">
                      <strong>{m.name}</strong>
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
          <p role="status">
            {receipt || 'Unconfirmed. Check whether Relay received your message.'}
            <button disabled={checking} onClick={checkReceipt}>
              {checking ? 'Checking…' : 'Check status'}
            </button>
          </p>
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
              placeholder={'Message ' + thread.title + '…'}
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
              disabled={!draft.trim() || busy || checking}
            >
              {busy ? 'Sending…' : retry ? 'Retry' : <SendHorizontal />}
            </button>
          </form>
        ) : (
          <button className="muted" onClick={details}>
            {state === 'archived'
              ? 'Read-only archive · Details'
              : 'Messaging unavailable · View contact options'}
          </button>
        )}
      </footer>
    </main>
  )
}

type Panel =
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
  const [filter, setFilter] = useState(false)
  const [mobile, setMobile] = useState(false)
  const [menu, setMenu] = useState(false)
  const contacts = threads.filter((t) => !t.members && t.state === 'connected')
  const requests = threads.filter((t) => ['sent', 'received'].includes(t.state))
  const chats = threads
    .filter((t) => t.messages.length || t.members || t.state === 'connected')
    .sort((a, b) => (tail(b)?.time ?? 0) - (tail(a)?.time ?? 0))
  const visible = chats.filter(
    (t) =>
      (!filter || t.unread) &&
      (t.title + ' ' + t.peer).toLowerCase().includes(query.toLowerCase().trim()),
  )
  const current = chats.find((t) => t.peer === selection) ?? (!selection ? chats[0] : undefined)
  const pending = requests.filter((t) => t.state === 'received').length + invites.length
  useEffect(() => {
    if (!selection && current) setSelection(current.peer)
  }, [selection, current])
  const previous = useRef('')
  useEffect(() => {
    if (selection && !current && previous.current === selection) {
      setPanel(undefined)
      setMobile(false)
      setSelection('')
      fail('Conversation no longer available.')
    }
    previous.current = current?.peer ?? ''
  }, [selection, current])
  function modal(next?: Panel) {
    setPanel(next)
    setMenu(false)
    setResult(undefined)
    fail('')
  }
  function open(peer: string) {
    setSelection(peer)
    setMobile(true)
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
          <div className="row" key={p.handle}>
            <Avatar name={p.display_name} />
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
  return (
    <div className={'shell' + (mobile && current ? ' reading' : '') + (menu ? ' menu' : '')}>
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
          Requests{pending > 0 && <em>{pending}</em>}
        </button>
        <button onClick={() => modal('New group')}>
          <Plus />
          New group
        </button>
        <div className="label">Groups</div>
        {threads
          .filter((t) => t.members)
          .map((t) => (
            <button className="groupLink" key={t.peer} onClick={() => open(t.peer)}>
              <Hash />
              {t.title}
            </button>
          ))}
        {!threads.some((t) => t.members) && <small className="hint">No groups yet</small>}
        <div className="status">
          <i className={!online ? 'offline' : live ? 'live' : ''} />
          {!online ? 'Reconnecting…' : live ? 'Live updates' : 'Periodic updates'}
        </div>
        {self.reviewer && (
          <button onClick={() => modal('Review queue')}>
            <ShieldCheck />
            Review queue
          </button>
        )}
        <button onClick={() => modal('Support')}>
          <LifeBuoy />
          Support
        </button>
        <button className="profile" onClick={() => modal('Settings')} title="Account settings">
          <Avatar name={self.display_name} image={self.avatar} />
          <span>
            {self.display_name}
            <small>@{me}</small>
          </span>
          <Settings2 />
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
              <Avatar name={t.title} image={t.avatar} group={!!t.members} />
              <span>
                {t.title}
                <small>
                  {last
                    ? (last.author === me ? 'You: ' : '') + last.body
                    : t.closed
                      ? 'Archived'
                      : 'Start chatting'}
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
                {t.unread > 0 && <b>{t.unread}</b>}
              </div>
            </button>
          )
        })}
        {!visible.length && (
          <p className="empty">
            {query ? 'No matches' : filter ? 'All caught up' : 'No conversations yet'}
          </p>
        )}
        {pending > 0 && (
          <button onClick={() => modal('Requests')}>
            <Inbox />
            {pending} pending
          </button>
        )}
        <button className="add" onClick={() => modal('Add contact')}>
          <UserPlus />
          Add contact
        </button>
      </aside>
      {current ? (
        <Conversation
          key={current.peer + ':' + current.period_id + ':' + mobile}
          thread={current}
          me={me}
          refresh={refresh}
          back={() => setMobile(false)}
          details={() => modal('Conversation details')}
        />
      ) : (
        <main className="splash">
          <ContactRound />
          <h2>Start a conversation</h2>
          <p>Connect by username or invite contacts to a private group.</p>
          <button className="primary" onClick={() => modal('Add contact')}>
            Add contact
          </button>
          <button onClick={() => modal('New group')}>Create group</button>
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
        <Modal title={panel} close={() => modal()}>
          {panel === 'Settings' && <Settings user={self} refresh={refresh} />}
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
        <AudioLines className="mark" />
        Opening Relay…<button onClick={() => location.reload()}>Retry</button>
      </div>
    )
  if (!inbox) return <Access info={info} refresh={refresh} />
  if (inbox.restricted) return <Restricted user={inbox.self} info={info} />
  return <App key={inbox.self.handle} inbox={inbox} info={info} session={session} />
}
createRoot(document.getElementById('root')!).render(<Root />)
