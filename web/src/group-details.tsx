import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import {
  ArrowLeft,
  Camera,
  Check,
  CircleHelp,
  ChevronDown,
  Copy,
  Crown,
  Globe,
  Link2,
  LockKeyhole,
  LogOut,
  Pencil,
  Plus,
  Search,
  Share2,
  ShieldCheck,
  Trash2,
  UserMinus,
  UsersRound,
} from 'lucide-react'
import { call, when, type Thread } from './api'
import { Action, Field } from './account'
import { Avatar } from './brand'
import { UserStatus } from './status'
import { Visibility, visibilityLabel } from './group-access'

type Member = NonNullable<Thread['members']>[number]
type Props = {
  group: Thread
  me: string
  contacts: Thread[]
  portraits: Map<string, string | undefined>
  refresh: () => Promise<void>
  close: () => void
  succession: () => void
  options: ReactNode
}

function MemberGrid({
  members,
  owner,
  portraits,
  select,
  selected,
}: {
  members: Member[]
  owner?: string
  portraits: Props['portraits']
  select: (handle: string) => void
  selected: string
}) {
  const grid = useRef<HTMLDivElement>(null)
  const [expanded, expand] = useState(false)
  const [limit, setLimit] = useState(8)
  useLayoutEffect(() => {
    const node = grid.current!
    const observer = new ResizeObserver(() => {
      const columns = getComputedStyle(node).gridTemplateColumns.split(' ').length
      setLimit(columns * 2)
    })
    observer.observe(node)
    return () => observer.disconnect()
  }, [])
  const sorted = [...members].sort(
    (a, b) => Number(b.handle === owner) - Number(a.handle === owner),
  )
  return (
    <>
      <div className="member-grid" ref={grid}>
        {sorted.slice(0, expanded ? undefined : limit).map((person) => (
          <button
            key={person.handle}
            aria-pressed={selected === person.handle}
            onClick={() => select(person.handle)}
            title={person.display_name + ' · @' + person.handle}
          >
            <Avatar name={person.display_name} image={portraits.get(person.handle)} />
            <span>{person.display_name}</span>
            <UserStatus status={person.status} />
            {person.handle === owner ? (
              <small>
                <Crown />
                Owner
              </small>
            ) : (
              person.is_admin && (
                <small>
                  <ShieldCheck />
                  Admin
                </small>
              )
            )}
          </button>
        ))}
      </div>
      {members.length > limit && (
        <button className="show-members" aria-expanded={expanded} onClick={() => expand(!expanded)}>
          {expanded ? 'Show fewer' : 'View all ' + members.length + ' members'}
          <ChevronDown />
        </button>
      )}
    </>
  )
}

function ContactPicker({
  group,
  contacts,
  sharing,
  back,
  refresh,
}: Pick<Props, 'group' | 'contacts' | 'refresh'> & {
  sharing: boolean
  back: () => void
}) {
  const [query, search] = useState('')
  const [busy, setBusy] = useState('')
  const [error, fail] = useState('')
  const [sent, setSent] = useState<string[]>([])
  const [copied, setCopied] = useState('')
  const attempts = useRef(new Map<string, string>())
  const path = 'groups/' + group.peer + '/'
  const results = contacts.filter(
    (c) =>
      (c.title + ' @' + c.peer).toLowerCase().includes(query.trim().toLowerCase()) &&
      !group.members?.some((person) => person.handle === c.peer),
  )
  async function send(peer?: string) {
    setBusy(peer || 'copy')
    fail('')
    try {
      if (sharing) {
        const { key } = await call<{ key: string }>(path + 'share', {})
        const body = location.origin + '/#/join/' + key
        if (!peer) {
          setCopied(body)
          await navigator.clipboard.writeText(body)
          return
        }
        const requestId = attempts.current.get(peer) || crypto.randomUUID()
        attempts.current.set(peer, requestId)
        await call('threads/' + peer + '/messages', { requestId, body: '#/join/' + key })
        setSent((prev) => [...prev, peer])
      } else await call(path + 'invite', { target: peer })
      await refresh()
    } catch (e) {
      fail((e as Error).message)
    } finally {
      setBusy('')
    }
  }
  return (
    <div className="group-picker">
      <button className="group-back" onClick={back}>
        <ArrowLeft /> Group details
      </button>
      <h3>{sharing ? 'Share group' : 'Invite contacts'}</h3>
      <p>
        {sharing
          ? group.visibility === 'public'
            ? 'Anyone with this link can join.'
            : 'The owner or an admin reviews each request.'
          : 'Your invitations allow contacts to join directly for seven days.'}
      </p>
      {sharing && (
        <>
          <button className="primary" disabled={!!busy} onClick={() => send()}>
            {copied && !error ? <Check /> : <Copy />}
            {copied && !error ? 'Link copied' : 'Copy group link'}
          </button>
          {copied && (
            <input
              className="group-url"
              aria-label="Group link"
              readOnly
              value={copied}
              onFocus={(e) => e.target.select()}
            />
          )}
          <h4>Send a group card</h4>
        </>
      )}
      <label className="group-search">
        <Search />
        <input
          type="search"
          aria-label="Search contacts"
          placeholder="Search contacts"
          value={query}
          onChange={(e) => search(e.target.value)}
        />
      </label>
      {error && <p role="alert">{error}</p>}
      {!results.length && <p>{query ? 'No matching contacts.' : 'No other contacts to invite.'}</p>}
      {results.map((c) => {
        const done = sharing ? sent.includes(c.peer) : group.pending?.includes(c.peer)
        const label = sharing ? (done ? 'Sent' : 'Send') : done ? 'Invited' : 'Invite'
        return (
          <div className="group-person" key={c.peer}>
            <Avatar name={c.title} image={c.avatar} />
            <span>
              {c.title}
              <UserStatus status={c.status} />
              <small>@{c.peer}</small>
            </span>
            <button
              className={done ? 'group-soft' : 'primary'}
              disabled={!!busy || done}
              aria-label={label + ' ' + c.title}
              onClick={() => send(c.peer)}
            >
              {label}
            </button>
          </div>
        )
      })}
    </div>
  )
}

export function GroupDetails({
  group,
  me,
  contacts,
  portraits,
  refresh,
  close,
  succession,
  options,
}: Props) {
  const [view, setView] = useState<'main' | 'edit' | 'share' | 'invite'>('main')
  const [selected, select] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, fail] = useState('')
  const [note, status] = useState('')
  const photo = useRef<HTMLInputElement>(null)
  const memberInfo = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => {
    memberInfo.current?.scrollIntoView({ block: 'nearest' })
  }, [selected])
  const owner = group.owner_id === me
  const editable = owner && !group.closed
  const members = group.members!
  const person = members.find((p) => p.handle === selected)
  const admins = members.filter((p) => p.is_admin).length
  const path = 'groups/' + group.peer + '/'
  const open = (next: typeof view) => {
    setView(next)
    select('')
    fail('')
    status('')
  }
  async function act(action: string, target?: string, file?: File) {
    fail('')
    status('')
    setBusy(true)
    try {
      const payload = new FormData()
      if (file) payload.append('file', file)
      await call(path + action, file ? payload : { target })
      await refresh()
      if (action === 'close' || action === 'leave') close()
      if (action === 'reset-link') status('Previous links and cards have been disabled.')
      if (action === 'picture') status('Group photo updated.')
    } catch (e) {
      fail((e as Error).message)
    } finally {
      setBusy(false)
    }
  }
  if (!group.closed && (view === 'share' || (owner && view === 'invite')))
    return (
      <ContactPicker
        group={group}
        contacts={contacts}
        sharing={view === 'share'}
        refresh={refresh}
        back={() => open('main')}
      />
    )
  if (editable && view === 'edit')
    return (
      <>
        <button className="group-back" onClick={() => open('main')}>
          <ArrowLeft />
          Group details
        </button>
        <Action
          label="Save changes"
          primary
          run={async (data) => {
            await call(path + 'edit', data)
            await refresh()
            open('main')
          }}
        >
          <Field label="Name" name="title" value={group.title} />
          <Field
            label="Description"
            name="description"
            type="area"
            value={group.description}
            optional
          />
          <Visibility value={group.visibility} />
        </Action>
        {group.avatar && (
          <button disabled={busy} onClick={() => act('remove-picture')}>
            Remove photo
          </button>
        )}
        <button
          disabled={busy}
          onClick={() => {
            if (confirm('Disable all existing group links and cards?')) void act('reset-link')
          }}
        >
          <Link2 />
          Reset group link
        </button>
        {note && <p role="status">{note}</p>}
        {error && <p role="alert">{error}</p>}
      </>
    )
  return (
    <div className="group-details">
      <div className="group-profile detail-profile">
        <div className="group-photo detail-portrait">
          <Avatar name={group.title} image={group.avatar} group />
          {editable && (
            <>
              <button
                className="primary"
                aria-label="Set group photo"
                title="Set group photo · PNG or JPEG up to 1 MB"
                disabled={busy}
                onClick={() => photo.current?.click()}
              >
                <Camera />
              </button>
              <input
                hidden
                type="file"
                accept="image/png,image/jpeg"
                ref={photo}
                aria-label="Group photo"
                onChange={(e) => {
                  const file = e.target.files?.[0]
                  e.target.value = ''
                  if (file) void act('picture', undefined, file)
                }}
              />
            </>
          )}
        </div>
        <h2>{group.title}</h2>
        <small>
          {group.visibility === 'public' ? <Globe /> : <LockKeyhole />}
          {visibilityLabel(group)}
        </small>
        {group.description && <p>{group.description}</p>}
      </div>
      {!group.closed ? (
        <div className="group-buttons detail-quick">
          {editable && (
            <button className="group-soft" onClick={() => open('edit')}>
              <Pencil />
              Edit group
            </button>
          )}
          <button className="primary" onClick={() => open('share')}>
            <Share2 />
            Share group
          </button>
        </div>
      ) : (
        <p>Read-only until {when(group.closed + 30 * 86400000)}</p>
      )}
      {note && <p role="status">{note}</p>}
      {error && <p role="alert">{error}</p>}
      {!group.closed && group.successor === me && (
        <>
          <p>You have been offered ownership.</p>
          <div className="group-buttons">
            <button disabled={busy} onClick={() => act('refuse')}>
              Decline ownership
            </button>
            <button className="primary" disabled={busy} onClick={() => act('take')}>
              Accept ownership
            </button>
          </div>
        </>
      )}
      {!!group.requests?.length && (
        <div className="group-requests">
          <h3>Join requests · {group.requests.length}</h3>
          {group.requests.map((r) => (
            <div key={r.handle}>
              <div className="group-person">
                <Avatar name={r.display_name} />
                <span>
                  {r.display_name}
                  <small>
                    @{r.handle} · {when(r.requested_at)}
                  </small>
                </span>
              </div>
              <div className="group-buttons">
                <button
                  className="group-soft"
                  disabled={busy}
                  onClick={() => act('reject', r.handle)}
                >
                  Reject
                </button>
                <button
                  className="primary"
                  disabled={busy}
                  onClick={() => act('approve', r.handle)}
                >
                  Accept
                </button>
              </div>
            </div>
          ))}
        </div>
      )}
      <div className="detail-members">
        <div className="group-heading">
          <UsersRound />
          <h3>Members</h3>
          <small>{members.length}/100</small>
          {editable && (
            <button
              className="primary"
              aria-label="Invite contacts"
              disabled={members.length >= 100}
              onClick={() => open('invite')}
            >
              <Plus />
              Invite
            </button>
          )}
        </div>
        <MemberGrid
          members={members}
          owner={group.owner_id}
          portraits={portraits}
          selected={selected}
          select={(handle) => select(selected === handle ? '' : handle)}
        />
        {person && (
          <div className="group-member-info" ref={memberInfo}>
            <strong>
              {person.display_name}
              <UserStatus status={person.status} />
            </strong>{' '}
            · @{person.handle}
            <small>
              {person.handle === group.owner_id ? 'Owner' : person.is_admin ? 'Admin' : 'Member'}
            </small>
            {editable && person.handle !== me && (
              <>
                <button
                  disabled={busy || (!person.is_admin && admins >= 3)}
                  onClick={() => act(person.is_admin ? 'demote' : 'promote', person.handle)}
                >
                  <ShieldCheck />
                  {person.is_admin ? 'Remove admin role' : 'Make admin'} ({admins}/3)
                </button>
                <button
                  disabled={busy || group.successor === person.handle}
                  onClick={() => act('offer', person.handle)}
                >
                  <Crown />
                  {group.successor === person.handle ? 'Ownership offered' : 'Offer ownership'}
                </button>
                <button
                  className="group-danger"
                  disabled={busy}
                  onClick={() => {
                    if (confirm('Remove this member and end their access?'))
                      void act('remove', person.handle)
                  }}
                >
                  <UserMinus />
                  Remove
                </button>
              </>
            )}
          </div>
        )}
        {editable && members.length > 1 && !person && (
          <p className="group-hint">Select a member to manage roles · {admins}/3 admins</p>
        )}
      </div>
      {options}
      {!group.closed && (
        <div className="detail-list">
          {!owner && (
            <button onClick={succession}>
              <CircleHelp /> Owner unavailable? Request help
            </button>
          )}
          {owner && (
            <button
              className="group-danger"
              disabled={busy}
              onClick={() => {
                if (confirm('Close this group? The read-only archive will expire after 30 days.'))
                  void act('close')
              }}
            >
              <Trash2 />
              Close group
            </button>
          )}
          <button
            className="group-danger"
            disabled={busy}
            onClick={() => {
              if (confirm('Leave and lose access to this group history?')) void act('leave')
            }}
          >
            <LogOut />
            Leave group
          </button>
        </div>
      )}
    </div>
  )
}
