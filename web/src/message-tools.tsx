import { useEffect, useRef, useState } from 'react'
import {
  Copy,
  Download,
  Ellipsis,
  Forward,
  Pin,
  PinOff,
  Reply,
  RotateCcw,
  SquareCheck,
  SquarePen,
  Trash2,
  X,
} from 'lucide-react'
import { call, type Attachment, type Message, type Thread } from './api'

export const messageText = (m: Message) =>
  m.recalled
    ? 'Message recalled'
    : m.meeting
      ? m.meeting.id === null
        ? 'Meeting invitation · ' + m.meeting.response
        : 'Meeting invitation · ' + m.meeting.title
      : [m.body, ...(m.attachments ?? []).map((file) => file.name)].filter(Boolean).join('\n')
export const fileSize = (size: number) =>
  size < 1024
    ? size + ' B'
    : size < 1024 * 1024
      ? (size / 1024).toFixed(1) + ' KB'
      : (size / (1024 * 1024)).toFixed(1) + ' MB'

async function attachmentBlob(peer: string, file: Attachment) {
  const response = await fetch('/api/threads/' + peer + '/attachments/' + file.id, {
    headers: { 'X-Relay': '1' },
  })
  if (!response.ok)
    throw new Error('Attachment unavailable. Refresh the conversation and try again.')
  return response.blob()
}

function SharedFile({
  peer,
  file,
  fail,
}: {
  peer: string
  file: Attachment
  fail: (error: string) => void
}) {
  const [url, setUrl] = useState('')
  const [busy, setBusy] = useState(false)
  const [broken, setBroken] = useState(false)
  useEffect(() => {
    if (!file.type.startsWith('image/')) return
    let active = true
    let objectUrl = ''
    attachmentBlob(peer, file)
      .then((blob) => {
        if (!active) return
        objectUrl = URL.createObjectURL(blob)
        setUrl(objectUrl)
      })
      .catch(() => {
        if (active) setBroken(true)
      })
    return () => {
      active = false
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [peer, file.id])
  async function download() {
    setBusy(true)
    try {
      const blob = await attachmentBlob(peer, file)
      const link = document.createElement('a')
      const objectUrl = URL.createObjectURL(blob)
      link.href = objectUrl
      link.download = file.name.split('/').at(-1) || 'attachment'
      link.click()
      setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
    } catch (error) {
      fail((error as Error).message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="shared-file">
      {url && !broken && (
        <a
          href={url}
          target="_blank"
          rel="noopener noreferrer"
          aria-label={'Open image ' + file.name}
        >
          <img src={url} alt={file.name} loading="lazy" onError={() => setBroken(true)} />
        </a>
      )}
      {broken && <small>Image preview unavailable. You can still download the file.</small>}
      <button type="button" onClick={download} disabled={busy} title={'Download ' + file.name}>
        <Download />
        <span>
          {file.name}
          <small>{fileSize(file.size)}</small>
        </span>
      </button>
    </div>
  )
}

export function MessageAttachments({
  message,
  peer,
  fail,
}: {
  message: Message
  peer: string
  fail: (error: string) => void
}) {
  return (
    <>
      {message.attachments?.map((file) => (
        <SharedFile key={file.id} peer={peer} file={file} fail={fail} />
      ))}
    </>
  )
}

export type MessageCommand =
  | 'reply'
  | 'resend'
  | 'copy'
  | 'forward'
  | 'select'
  | 'pin'
  | 'unpin'
  | 'edit'
  | 'recall'
  | 'delete'
export function MessageActions({
  message,
  mine,
  connected,
  run,
}: {
  message: Message
  mine: boolean
  connected: boolean
  run: (command: MessageCommand) => void
}) {
  const root = useRef<HTMLDetailsElement>(null)
  useEffect(() => {
    const dismiss = (event: Event) => {
      if (event instanceof KeyboardEvent && event.key !== 'Escape') return
      if (event.type === 'pointerdown' && root.current?.contains(event.target as Node)) return
      if (root.current) root.current.open = false
    }
    document.addEventListener('pointerdown', dismiss)
    document.addEventListener('keydown', dismiss)
    return () => {
      document.removeEventListener('pointerdown', dismiss)
      document.removeEventListener('keydown', dismiss)
    }
  }, [])
  const options: [MessageCommand, string, typeof Reply][] = [
    ...((message.recalled
      ? []
      : [
          ...(connected
            ? ([['reply', 'Reply', Reply]] as [MessageCommand, string, typeof Reply][])
            : []),
          ['copy', 'Copy', Copy],
          ...(!message.meeting ? [['forward', 'Forward', Forward]] : []),
          ['select', 'Select', SquareCheck],
          [
            message.pinned ? 'unpin' : 'pin',
            message.pinned ? 'Unpin message' : 'Pin message',
            message.pinned ? PinOff : Pin,
          ],
          ...(mine && connected && !message.meeting
            ? [
                ...(!message.emojiColor ? [['edit', 'Edit', SquarePen]] : []),
                ['resend', 'Resend', RotateCcw],
                ['recall', 'Recall for everyone', RotateCcw],
              ]
            : []),
        ]) as [MessageCommand, string, typeof Reply][]),
    ['delete', 'Delete for me', Trash2],
  ]
  return (
    <details className="message-actions" ref={root}>
      <summary aria-label={'Actions for message ' + message.id} title="Message actions">
        <Ellipsis />
      </summary>
      <div className="message-options" role="group" aria-label="Message actions">
        {options.map(([command, label, Icon]) => (
          <button
            key={command}
            type="button"
            onClick={() => {
              if (root.current) root.current.open = false
              run(command)
            }}
          >
            <Icon />
            {label}
          </button>
        ))}
      </div>
    </details>
  )
}

export function ForwardMessages({
  threads,
  ids,
  peer,
  close,
  done,
}: {
  threads: Thread[]
  ids: number[]
  peer: string
  close: () => void
  done: () => void
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const requestId = useRef(crypto.randomUUID())
  const [chosen, setChosen] = useState<string[]>([])
  const [query, setQuery] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  // Freeze recipients after an uncertain request so retry keeps the same operation.
  const [attempted, setAttempted] = useState(false)
  useEffect(() => {
    dialog.current?.showModal()
  }, [])
  const targets = threads.filter(
    (t) => t.state === 'connected' && t.title.toLowerCase().includes(query.toLowerCase()),
  )
  return (
    <dialog
      ref={dialog}
      aria-label="Forward messages"
      onCancel={(event) => {
        if (busy) event.preventDefault()
        else close()
      }}
    >
      <header>
        <strong>Forward {ids.length === 1 ? 'message' : ids.length + ' messages'}</strong>
        <button onClick={close} disabled={busy} aria-label="Close">
          <X />
        </button>
      </header>
      <section className="forward-targets">
        <label>
          Search recipients
          <input value={query} onChange={(event) => setQuery(event.target.value)} />
        </label>
        {targets.map((thread) => (
          <label key={thread.peer}>
            <input
              type="checkbox"
              checked={chosen.includes(thread.peer)}
              disabled={busy || attempted || (!chosen.includes(thread.peer) && chosen.length >= 20)}
              onChange={(event) =>
                setChosen(
                  event.target.checked
                    ? [...chosen, thread.peer]
                    : chosen.filter((p) => p !== thread.peer),
                )
              }
            />
            {thread.title}
          </label>
        ))}
        {!targets.length && <p>No connected conversations found.</p>}
        {error && <p role="alert">{error}</p>}
        <button
          className="primary"
          disabled={!chosen.length || busy}
          onClick={async () => {
            setBusy(true)
            setAttempted(true)
            setError('')
            try {
              await call('threads/' + peer + '/messages/forward', {
                requestId: requestId.current,
                ids,
                peers: chosen,
              })
              done()
            } catch (error) {
              setError((error as Error).message + ' Retry to check this same forwarding request.')
            } finally {
              setBusy(false)
            }
          }}
        >
          {busy ? 'Forwarding…' : attempted ? 'Retry forward' : 'Forward'}
        </button>
      </section>
    </dialog>
  )
}

// Keep the exact files for an uncertain submission across a tab reload.
async function fileDatabase() {
  return new Promise<IDBDatabase>((resolve, reject) => {
    const request = indexedDB.open('relay-attachments', 1)
    request.onupgradeneeded = () => request.result.createObjectStore('pending')
    request.onsuccess = () => resolve(request.result)
    request.onerror = () =>
      reject(new Error('Unable to preserve attachments. Enable browser storage and retry.'))
  })
}
export async function pendingFiles(id: string, files?: File[] | null): Promise<File[]> {
  const db = await fileDatabase()
  try {
    return await new Promise<File[]>((resolve, reject) => {
      const tx = db.transaction('pending', files === undefined ? 'readonly' : 'readwrite')
      const store = tx.objectStore('pending')
      const request =
        files === undefined
          ? store.get(id)
          : files === null
            ? store.delete(id)
            : store.put(files, id)
      tx.oncomplete = () => resolve(files === undefined ? (request.result ?? []) : (files ?? []))
      tx.onerror = tx.onabort = () =>
        reject(new Error('Unable to preserve attachments. Check browser storage and retry.'))
    })
  } finally {
    db.close()
  }
}
