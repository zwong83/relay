import { useEffect, useRef, useState, type ReactNode } from 'react'
import type { Message } from './api'
import { ArrowUpRight, SquareCheckBig, X } from 'lucide-react'
import { GroupCard, groupKey } from './group-access'

const config = (import.meta as ImportMeta & { env: Record<string, string> }).env
const origin = config.VITE_DEVFLOW_ORIGIN || 'https://localhost:5174'
const uuid = '[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}'
const issuePath = new RegExp('^/w/' + uuid + '/p/' + uuid + '/issues/(' + uuid + ')/?$', 'i')

// Only display explicit, user-shared fields. Never fetch a private issue or forward credentials.
export function ticket(text: string) {
  const [link, title, status, assignee, ...extra] = text.trim().split(/\r?\n/)
  if (!link.startsWith('DevFlow ') && !link.startsWith(origin + '/')) return
  if (
    extra.length ||
    (title !== undefined &&
      (!title.trim() || !assignee || !['Backlog', 'Todo', 'In Progress', 'Done'].includes(status)))
  )
    return
  try {
    const url = new URL(link.replace(/^DevFlow /, ''))
    const id = issuePath.exec(url.pathname)?.[1]
    if (!id || url.origin !== origin || url.username || url.password || url.search || url.hash)
      return
    const key = 'DF-' + id.slice(-10).toUpperCase().replace(/^0+/, '').padStart(3, '0')
    return { key, href: url.href, title, status, assignee }
  } catch {
    return
  }
}

export function previewText(text: string) {
  if (groupKey(text)) return 'Group invitation'
  const item = ticket(text)
  return item ? item.key + ' · ' + (item.title || 'DevFlow issue') : text
}

function highlight(body: string, mentions: Message['mentions']) {
  if (!mentions?.length) return body
  const parts: ReactNode[] = []
  let cursor = 0
  for (const { start, end, you } of mentions) {
    parts.push(body.slice(cursor, start))
    parts.push(
      <mark key={start} className={you ? 'for-you' : undefined}>
        {body.slice(start, end)}
      </mark>,
    )
    cursor = end
  }
  return [...parts, body.slice(cursor)]
}

export function MessageBody({ body, mentions }: Pick<Message, 'body' | 'mentions'>) {
  const key = groupKey(body)
  if (key) return <GroupCard key={key} token={key} />
  const item = ticket(body)
  if (!item) return <div className="body">{highlight(body, mentions)}</div>
  return (
    <a className="ticket" href={item.href} target="_blank" rel="noopener noreferrer">
      <span>
        <SquareCheckBig />
        DevFlow · {item.key}
        <ArrowUpRight />
      </span>
      <strong>{item.title || 'Open issue in DevFlow'}</strong>
      {item.status && (
        <span>
          <b>{item.status}</b>
          {item.assignee}
        </span>
      )}
      <small>
        {item.status ? 'Shared snapshot · ' : ''}
        {origin}
      </small>
    </a>
  )
}

export function TicketPicker({
  close,
  stage,
  recipient,
}: {
  close: () => void
  stage: (value: string) => void
  recipient: string
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [value, set] = useState('')
  useEffect(() => {
    dialog.current?.showModal()
  }, [])
  const valid = ticket(value)
  return (
    <dialog ref={dialog} onCancel={close} aria-label="Share ticket">
      <header>
        <strong>Share ticket with {recipient}</strong>
        <button onClick={close} aria-label="Close">
          <X />
        </button>
      </header>
      <section>
        <p>
          Choose “Copy for Relay” on a DevFlow issue, or paste its link to share the link alone.
        </p>
        <div className="stack">
          <label>
            DevFlow ticket
            <textarea
              rows={4}
              value={value}
              onChange={(e) => set(e.target.value)}
              placeholder={origin + '/w/…/p/…/issues/…'}
            />
          </label>
        </div>
        {valid ? (
          <>
            <MessageBody body={value} />
            <p>
              Everyone in this chat can read the shared details. Opening the issue requires DevFlow
              access.
            </p>
          </>
        ) : (
          value.trim() && <p role="alert">Use a DevFlow issue link from {origin}.</p>
        )}
        <button
          className="primary"
          disabled={!valid}
          onClick={() => {
            stage(value.trim())
            close()
          }}
        >
          Add to message
        </button>
      </section>
    </dialog>
  )
}
