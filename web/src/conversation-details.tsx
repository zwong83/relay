import { useState, type ReactNode } from 'react'
import {
  Ban,
  BellOff,
  CalendarDays,
  Check,
  ChevronRight,
  Flag,
  Pin,
  ShieldCheck,
  UserMinus,
  UserPlus,
} from 'lucide-react'
import type { Thread } from './api'
import { Avatar } from './brand'
import { UserStatus } from './status'
import './conversation-details.css'

export function ConversationOptions({
  thread,
  update,
  report,
}: {
  thread: Thread
  update: (path: string, data: object) => Promise<void>
  report: () => void
}) {
  const [pending, setPending] = useState(false)
  async function toggle(action: 'pin' | 'mute') {
    setPending(true)
    try {
      await update(
        'threads/' + thread.peer + '/' + action,
        action === 'pin' ? { pinned: !thread.pinnedAt } : { muted: !thread.muted },
      )
    } finally {
      setPending(false)
    }
  }
  return (
    <div className="detail-list" role="group" aria-label="Conversation preferences">
      <button
        role="switch"
        aria-checked={!!thread.pinnedAt}
        disabled={pending}
        onClick={() => toggle('pin')}
      >
        <Pin />
        Pin conversation
      </button>
      {!!thread.members && !thread.closed && (
        <button
          role="switch"
          aria-checked={!!thread.muted}
          disabled={pending}
          onClick={() => toggle('mute')}
        >
          <BellOff />
          Mute group
        </button>
      )}
      <button onClick={report}>
        <Flag />
        Report an interaction
        <ChevronRight />
      </button>
    </div>
  )
}

export function ContactDetails({
  contact,
  act,
  availability,
  children,
}: {
  contact: Thread
  act: (action: string) => void
  availability: () => void
  children: ReactNode
}) {
  const { peer, title, state, avatar, status, description } = contact
  const retained = peer.startsWith('~')
  return (
    <>
      <div className="detail-profile">
        <div className="detail-portrait">
          <Avatar name={title} image={avatar} />
        </div>
        <h2>{title}</h2>
        <div className="detail-handle">
          {retained ? 'Retained conversation' : '@' + peer}
          <UserStatus status={status} />
        </div>
        {description && <p>{description}</p>}
      </div>
      {!retained && (
        <div className="detail-quick">
          {state === 'connected' && (
            <button
              className="primary"
              aria-label={'View availability for ' + title}
              onClick={availability}
            >
              <CalendarDays />
              View availability
            </button>
          )}
          {state === 'blocked' && (
            <button className="group-soft" onClick={() => act('unblock')}>
              <ShieldCheck />
              Unblock
            </button>
          )}
          {state === 'sent' && (
            <button className="group-soft" onClick={() => act('cancel')}>
              Cancel request
            </button>
          )}
          {state === 'none' && (
            <button className="primary" onClick={() => act('request')}>
              <UserPlus />
              Connect
            </button>
          )}
          {state === 'cooldown' && <small>Seven-day wait after decline</small>}
          {state === 'received' && (
            <>
              <button className="group-soft" onClick={() => act('decline')}>
                Decline
              </button>
              <button className="primary" onClick={() => act('accept')}>
                <Check />
                Accept
              </button>
            </>
          )}
        </div>
      )}
      {children}
      {!retained && state !== 'blocked' && (
        <div className="detail-list detail-danger" role="group" aria-label="Contact controls">
          {state === 'connected' && (
            <button onClick={() => act('remove')} aria-label="Remove contact">
              <UserMinus />
              <span>
                Remove contact<small>Stops messaging and keeps your chat history.</small>
              </span>
            </button>
          )}
          <button onClick={() => act('block')} aria-label="Block contact">
            <Ban />
            <span>
              Block contact<small>You’ll still see each other in shared groups.</small>
            </span>
          </button>
        </div>
      )}
    </>
  )
}
