import { useEffect, useState } from 'react'
import { ArrowUpRight, Globe, LockKeyhole } from 'lucide-react'
import { call, type Thread } from './api'
import { Dropdown } from './dropdown'
import { Avatar } from './brand'

type Preview = Pick<Thread, 'title' | 'description' | 'avatar' | 'visibility'> & {
  id: string
  requested: boolean
  count: number
}

export const visibilityLabel = (group: Pick<Thread, 'visibility'>) =>
  group.visibility === 'public' ? 'Public group' : 'Private group'

const accessOptions = [
  {
    value: 'private',
    title: 'Private',
    hint: 'Owner or admin approval required',
    Icon: LockKeyhole,
  },
  { value: 'public', title: 'Public', hint: 'Anyone with the link can join', Icon: Globe },
]

export function Visibility({ value = 'private' }: { value?: Thread['visibility'] }) {
  return (
    <Dropdown label="Group access" name="visibility" options={accessOptions} defaultValue={value} />
  )
}

export function groupKey(text: string) {
  const prefix = text.startsWith('#/join/') ? '#/join/' : location.origin + '/#/join/'
  if (!text.startsWith(prefix)) return
  const key = text.slice(prefix.length)
  return /^[a-f0-9]{64}$/.test(key) ? key : undefined
}

function usePreview(token: string, refreshOn?: Thread[], submitted = false) {
  const [group, setGroup] = useState<Preview>()
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    call<Preview>('groups/access/' + token)
      .then((data) => {
        if (active) {
          setGroup(data)
          setError('')
        }
      })
      .catch((e) => {
        if (active) setError(e.message)
      })
    return () => {
      active = false
    }
  }, [token, refreshOn, submitted])
  return { group, error }
}

export function GroupCard({ token }: { token: string }) {
  const { group, error } = usePreview(token)
  return (
    <a className="group-card" href={'#/join/' + token}>
      <Avatar group name={group?.title || 'Group'} image={group?.avatar} />
      <span>
        <strong>{group?.title || 'Group invitation'}</strong>
        <small>{group ? visibilityLabel(group) + ' · View group' : error || 'Loading…'}</small>
      </span>
      <ArrowUpRight />
    </a>
  )
}

export function GroupAccess({
  token,
  threads,
  open,
  refresh,
}: {
  token: string
  threads: Thread[]
  open: (id: string) => void
  refresh: () => Promise<void>
}) {
  const [submitted, setSubmitted] = useState(false)
  const { group, error } = usePreview(token, threads, submitted)
  const [previouslyPending, setPreviouslyPending] = useState(false)
  useEffect(() => {
    if (group?.requested) setPreviouslyPending(true)
  }, [group])
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  if (error) return <p role="alert">Couldn’t open this group. {error}</p>
  if (!group) return <p role="status">Loading group…</p>
  const joined = threads.some((t) => t.peer === group.id && !t.closed)
  const direct = group.visibility === 'public'
  const pending = !direct && group.requested
  async function enter() {
    setBusy(true)
    setFailure('')
    setSubmitted(false)
    try {
      const result = await call<{ joined: boolean; id: string }>('groups/access/' + token, {})
      if (result.joined) {
        await refresh()
        open(result.id)
      } else setSubmitted(true)
    } catch (e) {
      setFailure((e as Error).message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="group-access">
      <Avatar group name={group.title} image={group.avatar} />
      <h2>{group.title}</h2>
      <small>
        {direct ? <Globe /> : <LockKeyhole />} {visibilityLabel(group)} · {group.count}/100 members
      </small>
      {group.description && <p>{group.description}</p>}
      {joined ? (
        <button className="primary" onClick={() => open(group.id)}>
          Open group
        </button>
      ) : pending ? (
        <p role="status">Request sent. The owner or an admin will review it.</p>
      ) : group.count >= 100 ? (
        <p>This group is full.</p>
      ) : (
        <>
          {previouslyPending && !direct && <p role="status">Your request was declined.</p>}
          <p>
            {!direct && 'The owner or an admin must approve your request. '}You’ll see messages sent
            after you join.
          </p>
          <button className="primary" disabled={busy} onClick={enter}>
            {busy ? 'Working…' : direct ? 'Join group' : 'Request to join'}
          </button>
        </>
      )}
      {failure && <p role="alert">{failure}</p>}
    </div>
  )
}
