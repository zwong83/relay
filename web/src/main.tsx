import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { createRoot } from 'react-dom/client'
import {
  Ban,
  Bell,
  BellOff,
  CalendarDays,
  Check,
  ChevronDown,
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
  UserPlus,
  UsersRound,
  X,
  Paperclip,
  Image,
  File,
  Folder,
  Copy,
  Forward,
  Trash2,
} from 'lucide-react'
import '@fontsource-variable/inter'
import './style.css'
import './brand.css'
import './floating.css'
import './messages.css'
import './groups.css'
import { NotificationConversation } from './notifications'
import { NotificationStudio } from './notification-studio'
import { CalendarPanel } from './calendar'
import { CalendarReminders, MeetingMessage, useCalendarReminders } from './calendar-details'
import { MeetingButton, Meetings } from './meetings'
import { GroupDetails } from './group-details'
import { ContactDetails, ConversationOptions } from './conversation-details'
import { EmojiLibrary, SaveEmoji, WordEmoji } from './emoji'
import { UserStatus } from './status'
import { MessageInput } from './mentions'
import { EmojiButton, ReactionBar, ReactionNames, type Emoji } from './reactions'
import { GroupAccess, groupKey, Visibility, visibilityLabel } from './group-access'
import {
  MessageActions,
  MessageAttachments,
  ForwardMessages,
  messageText,
  fileSize,
  pendingFiles,
  type MessageCommand,
} from './message-tools'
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
function previewMessage(thread: Thread) {
  const last = tail(thread)
  // unreadMention may refer to an earlier message in the same group.
  return !thread.muted || last?.mentions?.some((mention) => mention.you) ? last : undefined
}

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
  const last = previewMessage(thread)
  const emptyPreview = thread.muted
    ? thread.kind === 'notification'
      ? 'Muted'
      : 'Muted · Mentions only'
    : undefined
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
          (thread.unreadMention ? ', mentioned you' : '') +
          (thread.muted ? ', muted' : '') +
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
          {thread.muted && (
            <span className="mute-marker" aria-hidden="true">
              <BellOff />
            </span>
          )}
          {!!thread.pinnedAt && (
            <span className="pin-marker" aria-hidden="true">
              <Pin />
            </span>
          )}
          {thread.unread > 0 && (
            <span className="unread-dot" aria-hidden="true">
              {(thread.unreadMention ? '@ ' : '') + (thread.unread > 99 ? '99+' : thread.unread)}
            </span>
          )}
        </span>
        {expanded && (
          <>
            <span className="avatar-name">
              <span className="contact-name">
                <span>{thread.title}</span>
                {thread.kind === 'notification' && <span className="nt-app">APP</span>}
                <UserStatus status={thread.status} />
              </span>
              <small>
                {last
                  ? (last.author === me ? 'You: ' : thread.members ? last.name + ': ' : '') +
                    previewText(messageText(last))
                  : (emptyPreview ?? 'No messages yet')}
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
              {thread.kind === 'notification' && <span className="nt-app">APP</span>}
              <UserStatus
                status={
                  thread.members?.find((m) => m.handle === last.author)?.status ?? thread.status
                }
              />
              {thread.members ? ' · ' + thread.title : ''}
            </strong>
            <p>{previewText(messageText(last))}</p>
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
                <strong>
                  {thread.title}
                  <UserStatus status={thread.status} />
                </strong>
                <small>
                  {thread.kind === 'notification'
                    ? 'App notifications'
                    : thread.members
                      ? visibilityLabel(thread)
                      : '@' + thread.peer}
                </small>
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
                  {previewText(messageText(last))}
                </>
              ) : (
                (emptyPreview ??
                (thread.closed ? 'This conversation is archived.' : 'No messages yet. Say hello.'))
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
  function dismiss() {
    if (
      dialog.current?.querySelector('[data-dirty="true"]') &&
      !confirm('Discard unsaved notification changes?')
    )
      return
    close()
  }
  useEffect(() => {
    dialog.current?.showModal()
  }, [])
  return (
    <dialog
      className={
        title === 'Conversation details'
          ? 'drawer'
          : title === 'Account'
            ? 'account-menu'
            : title === 'Notification studio'
              ? 'nt-studio'
              : ''
      }
      ref={dialog}
      onCancel={(event) => {
        event.preventDefault()
        dismiss()
      }}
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
          dismiss()
      }}
    >
      <header>
        <strong>{title}</strong>
        <button onClick={dismiss} aria-label="Close">
          <X />
        </button>
      </header>
      <section>{children}</section>
    </dialog>
  )
}

function Conversation({
  thread,
  calendarOpen,
  threads,
  me,
  portraits,
  togglePin,
  toggleMute,
  calls,
  refresh,
  details,
}: {
  thread: Thread
  calendarOpen: boolean
  threads: Thread[]
  me: string
  portraits: ReadonlyMap<string, string | undefined>
  togglePin: () => Promise<void>
  toggleMute: () => Promise<void>
  calls: ReturnType<typeof useCalls>
  refresh: () => Promise<void>
  details: () => void
}) {
  const { peer, messages, state } = thread
  const statuses = new Map(thread.members?.map((member) => [member.handle, member.status]))
  const key = 'relay.draft.' + JSON.stringify([me, peer, thread.period_id])
  const [history, extend] = useState<Message[]>([])
  const historyIds = useRef<number[]>([])
  historyIds.current = history.map((message) => message.id)
  useEffect(() => {
    let active = true
    const ids = historyIds.current
    if (ids.length) {
      void (async () => {
        const updated: Message[] = []
        for (let start = 0; start < ids.length; start += 1000)
          updated.push(
            ...(await call<Message[]>('threads/' + peer + '/messages/lookup', {
              ids: ids.slice(start, start + 1000),
            })),
          )
        if (active)
          extend((old) => [...updated, ...old.filter((message) => !ids.includes(message.id))])
      })().catch(() => {})
    }
    return () => {
      active = false
    }
  }, [messages, peer])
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
  const [muting, setMuting] = useState(false)
  const muteLabel = thread.muted ? 'Unmute group' : 'Mute group'
  const pinLabel = thread.pinnedAt ? 'Unpin conversation' : 'Pin conversation'
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [reply, setReply] = useState<Message>()
  const [editing, setEditing] = useState<Message>()
  const [editBody, setEditBody] = useState('')
  const [files, setFiles] = useState<File[]>([])
  const [selected, setSelected] = useState<number[]>([])
  const [forwarding, setForwarding] = useState<number[]>()
  const [acting, setActing] = useState(false)
  const [reacting, setReacting] = useState(false)
  const [reactionId, setReactionId] = useState<number>()
  const reactionMessage = combined.find((m) => m.id === reactionId && !m.recalled)
  const [word, setWord] = useState<{ emoji: string; color: string }>()
  const badge = retry?.emojiColor ? { emoji: retry.body, color: retry.emojiColor } : word
  const imageInput = useRef<HTMLInputElement>(null)
  const fileInput = useRef<HTMLInputElement>(null)
  const folderInput = useRef<HTMLInputElement>(null)
  const attachmentMenu = useRef<HTMLDetailsElement>(null)
  const messageInput = useRef<HTMLTextAreaElement>(null)
  useEffect(() => {
    folderInput.current?.setAttribute('webkitdirectory', '')
  }, [state])
  const selectedMessages = combined.filter((message) => selected.includes(message.id))
  const [showPins, setShowPins] = useState(false)
  const [pinnedPreviewId, setPinnedPreviewId] = useState<number>()
  const pinnedPreview = thread.pinnedMessages?.find((message) => message.id === pinnedPreviewId)
  async function clearSubmission() {
    if (retry?.files) void pendingFiles(retry.requestId, null).catch(() => {})
    pending(null)
    if (badge) setWord(undefined)
    else edit('')
    setFiles([])
    setReply(undefined)
  }
  async function toggleReaction(id: number, { emoji, color }: Emoji) {
    if (reacting || state !== 'connected') return
    setReacting(true)
    setError('')
    try {
      await call('threads/' + peer + '/messages/' + id + '/reactions', { emoji, color })
    } catch (e) {
      setError((e as Error).message)
    } finally {
      await refresh()
      setReacting(false)
    }
  }
  function stageFiles(list: FileList | null) {
    if (!list) return
    const added = Array.from(list).map((file) =>
      file.webkitRelativePath
        ? new globalThis.File([file], file.webkitRelativePath, {
            type: file.type,
            lastModified: file.lastModified,
          })
        : file,
    )
    const all = [...files, ...added]
    if (
      all.length > 100 ||
      all.some((file) => file.size > 10 * 1024 * 1024) ||
      all.reduce((sum, file) => sum + file.size, 0) > 25 * 1024 * 1024
    ) {
      setError('Choose up to 100 files, up to 10 MB each and 25 MB in total.')
      return
    }
    setError('')
    setFiles(all)
    if (attachmentMenu.current) attachmentMenu.current.open = false
  }
  async function perform(ids: number[], action: string, body?: string) {
    if (acting) return
    setActing(true)
    setError('')
    setNotice('')
    try {
      await call('threads/' + peer + '/messages/actions', { ids, action, body })
      if (action === 'delete') {
        extend((old) => old.filter((message) => !ids.includes(message.id)))
        setSelected([])
      }
      setNotice(
        action === 'delete'
          ? 'Deleted for you.'
          : action === 'recall'
            ? 'Message recalled for everyone.'
            : action === 'edit'
              ? 'Message updated.'
              : action === 'pin'
                ? 'Message pinned for you.'
                : 'Message unpinned.',
      )
      await refresh()
      return true
    } catch (error) {
      setError((error as Error).message)
      return false
    } finally {
      setActing(false)
    }
  }
  async function copyMessages(items: Message[]) {
    try {
      await navigator.clipboard.writeText(
        items
          .map((item) => {
            const text = messageText(item)
            const key = groupKey(text)
            return key ? location.origin + '/#/join/' + key : text
          })
          .join('\n\n'),
      )
      setNotice(items.length === 1 ? 'Message copied.' : 'Messages copied.')
    } catch {
      setError('Unable to copy. Select the message text and copy it with your browser.')
    }
  }
  function command(message: Message, action: MessageCommand) {
    if (acting || busy) return
    if ((action === 'reply' || action === 'edit') && retry) {
      setError('Check the pending message status first.')
      return
    }
    if (action === 'reply') {
      setReply(message)
      setEditing(undefined)
      messageInput.current?.focus()
    }
    if (action === 'edit') {
      setEditing(message)
      setEditBody(message.body)
      messageInput.current?.focus()
    }
    if (action === 'copy') void copyMessages([message])
    if (action === 'forward') setForwarding([message.id])
    if (action === 'resend') {
      setActing(true)
      setError('')
      void call('threads/' + peer + '/messages/forward', {
        ids: [message.id],
        peers: [peer],
        requestId: crypto.randomUUID(),
      })
        .then(() => {
          setNotice('Message resent.')
          refresh()
        })
        .catch((error: Error) =>
          setError(error.message + ' Check the conversation before resending again.'),
        )
        .finally(() => setActing(false))
    }
    if (action === 'select')
      setSelected((ids) =>
        ids.includes(message.id) || ids.length >= 100 ? ids : [...ids, message.id],
      )
    if (action === 'pin' || action === 'unpin') void perform([message.id], action)
    if (
      (action === 'delete' || action === 'recall') &&
      confirm(
        action === 'recall'
          ? 'Recall this message for everyone? Its text and attachments will be removed.'
          : 'Delete this message only for you?',
      )
    )
      void perform([message.id], action)
  }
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
  function changeText(value: string) {
    if (editing) setEditBody(value)
    else {
      edit(value)
      typing.change(value)
    }
  }
  function insertEmoji({ emoji, color }: Emoji) {
    const input = messageInput.current
    if (!input || input.readOnly) return
    if (color) {
      setWord({ emoji, color })
      return
    }
    const { selectionStart, selectionEnd, value } = input
    changeText(value.slice(0, selectionStart) + emoji + value.slice(selectionEnd))
    const caret = selectionStart + emoji.length
    requestAnimationFrame(() => {
      input.focus()
      input.setSelectionRange(caret, caret)
    })
  }
  function pending(value: Send | null) {
    sessionStorage.setItem(key + '.retry', JSON.stringify(value))
    setRetry(value)
  }
  useEffect(() => {
    if (retry && messages.some((m) => m.author === me && m.requestId === retry.requestId)) {
      void clearSubmission()
    }
  }, [messages, retry])
  useLayoutEffect(() => {
    // Reactions can change the height of an existing message without a new ID.
    const el = scroll.current
    if (el && bottom.current) el.scrollTop = el.scrollHeight
  }, [messages, history])
  useEffect(() => {
    const el = scroll.current
    if (!el || !last) return
    if (!loading && (bottom.current || last.author === me)) el.scrollTop = el.scrollHeight
    const mark = () => {
      bottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < 10
      if (
        !calendarOpen &&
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
  }, [last?.id, thread.seen, me, peer, refresh, needsHistory, calendarOpen])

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
        void clearSubmission()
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
    if (busy || checking || acting) return
    if (editing) {
      if (!editBody.trim() && !editing.attachments?.length) return
      if (await perform([editing.id], 'edit', editBody)) setEditing(undefined)
      return
    }
    if (!retry && !badge && !draft.trim() && !files.length) return
    typing.stop()
    setReceipt('')
    const input: Send = retry ?? {
      body: badge?.emoji ?? draft,
      emojiColor: badge?.color,
      requestId: crypto.randomUUID(),
      replyId: reply?.id,
      files: files.length > 0,
    }
    setError('')
    setBusy(true)
    try {
      if (input.files) {
        const uploading = retry ? await pendingFiles(input.requestId) : files
        if (!uploading.length)
          throw new Rejected(
            'Pending files are unavailable. Check message status before submitting again.',
          )
        if (!retry) await pendingFiles(input.requestId, uploading)
        pending(input)
        const data = new FormData()
        data.append('requestId', input.requestId)
        data.append('body', input.body)
        if (input.replyId) data.append('replyId', String(input.replyId))
        uploading.forEach((file) => data.append('files', file, file.name))
        await call('threads/' + peer + '/messages/upload', data)
        void pendingFiles(input.requestId, null).catch(() => {})
      } else {
        pending(input)
        await call('threads/' + peer + '/messages', input)
      }
      void clearSubmission()
    } catch (e) {
      if (e instanceof Rejected) {
        pending(null)
        setError(e.message)
      } else if (
        !sessionStorage.getItem(key + '.retry') ||
        sessionStorage.getItem(key + '.retry') === 'null'
      ) {
        setError((e as Error).message)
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
          <strong className="contact-name">
            <span>{thread.title}</span>
            <UserStatus status={thread.status} />
          </strong>
          <small>
            {thread.members
              ? thread.members.length +
                (thread.members.length === 1 ? ' member' : ' members') +
                ' · ' +
                visibilityLabel(thread)
              : peer.startsWith('~')
                ? 'Retained conversation'
                : '@' + peer + ' · Direct message'}
          </small>
        </button>
        {calls.buttons(thread)}
        {thread.members && state === 'connected' && (
          <button
            title={muteLabel}
            aria-label={muteLabel}
            className={thread.muted ? 'mute active' : 'mute'}
            disabled={muting}
            onClick={async () => {
              setMuting(true)
              try {
                await toggleMute()
              } finally {
                setMuting(false)
              }
            }}
          >
            {thread.muted ? <BellOff /> : <Bell />}
          </button>
        )}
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
      {reactionMessage && (
        <Modal title="Reactions" close={() => setReactionId(undefined)}>
          <ReactionNames reactions={reactionMessage.reactions ?? []} />
        </Modal>
      )}
      {!!thread.pinnedMessages?.length && (
        <details
          className="pinned-messages disclosure"
          open={showPins}
          onToggle={(event) => setShowPins(event.currentTarget.open)}
        >
          <summary>
            <Pin size={13} /> {thread.pinnedMessages.length} pinned{' '}
            {thread.pinnedMessages.length === 1 ? 'message' : 'messages'} · Only you
            <ChevronDown aria-hidden="true" />
          </summary>
          {thread.pinnedMessages.map((message) => (
            <div key={message.id}>
              <button
                onClick={() => {
                  const element = document.getElementById('message-' + message.id)
                  if (element) element.scrollIntoView({ block: 'center', behavior: 'smooth' })
                  else setPinnedPreviewId(message.id)
                }}
              >
                {message.name}: {messageText(message).slice(0, 120)}
              </button>
              <button
                aria-label={'Unpin message ' + message.id}
                disabled={acting}
                onClick={() => void perform([message.id], 'unpin')}
              >
                <PinOff size={14} />
              </button>
            </div>
          ))}
        </details>
      )}
      {pinnedPreview && (
        <Modal title="Pinned message" close={() => setPinnedPreviewId(undefined)}>
          <p>
            <strong>{pinnedPreview.name}</strong> · {when(pinnedPreview.time)}
          </p>
          {pinnedPreview.meeting ? (
            <MeetingMessage
              meeting={pinnedPreview.meeting}
              me={me}
              mine={pinnedPreview.author === me}
              refresh={refresh}
            />
          ) : pinnedPreview.emojiColor ? (
            <WordEmoji emoji={pinnedPreview.body} color={pinnedPreview.emojiColor} />
          ) : (
            pinnedPreview.body && (
              <MessageBody body={pinnedPreview.body} mentions={pinnedPreview.mentions} />
            )
          )}
          <MessageAttachments message={pinnedPreview} peer={peer} fail={setError} />
          <button
            onClick={() => {
              command(pinnedPreview, 'reply')
              setPinnedPreviewId(undefined)
            }}
            disabled={state !== 'connected'}
          >
            Reply
          </button>
          {!pinnedPreview.meeting && (
            <button
              onClick={() => {
                setForwarding([pinnedPreview.id])
                setPinnedPreviewId(undefined)
              }}
            >
              Forward
            </button>
          )}
        </Modal>
      )}
      {selected.length > 0 && (
        <div className="selection-bar" role="group" aria-label="Selected messages">
          <strong>{selectedMessages.length} selected</strong>
          <button
            disabled={!selectedMessages.length}
            onClick={() => void copyMessages(selectedMessages)}
          >
            <Copy size={15} />
            Copy
          </button>
          <button
            disabled={
              !selectedMessages.length || selectedMessages.some((m) => m.recalled || m.meeting)
            }
            onClick={() => setForwarding(selectedMessages.map((m) => m.id))}
          >
            <Forward size={15} />
            Forward
          </button>
          <button
            disabled={acting || !selectedMessages.length}
            onClick={() => {
              if (confirm('Delete ' + selectedMessages.length + ' selected messages only for you?'))
                void perform(
                  selectedMessages.map((m) => m.id),
                  'delete',
                )
            }}
          >
            <Trash2 size={15} />
            Delete
          </button>
          <button aria-label="Cancel selection" onClick={() => setSelected([])}>
            <X size={15} />
          </button>
        </div>
      )}
      {forwarding && (
        <ForwardMessages
          threads={threads}
          ids={forwarding}
          peer={peer}
          close={() => setForwarding(undefined)}
          done={() => {
            setForwarding(undefined)
            setSelected([])
            setNotice('Messages forwarded.')
            refresh()
          }}
        />
      )}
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
              <h2>
                {thread.title}
                <UserStatus status={thread.status} />
              </h2>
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
                id={'message-' + m.id}
                title={'Message ID ' + m.id}
                className={
                  (mine ? 'mine' : 'theirs') +
                  (group ? ' follow' : '') +
                  (selected.includes(m.id) ? ' selected' : '')
                }
              >
                <div className="message-row">
                  {selected.length > 0 && (
                    <input
                      className="message-select"
                      type="checkbox"
                      aria-label={'Select message ' + m.id}
                      checked={selected.includes(m.id)}
                      disabled={!selected.includes(m.id) && selected.length >= 100}
                      onChange={(event) =>
                        setSelected(
                          event.target.checked
                            ? [...selected, m.id]
                            : selected.filter((id) => id !== m.id),
                        )
                      }
                    />
                  )}
                  {!group && <Avatar name={m.name} image={image} />}
                  <div className="message-content">
                    {!group && thread.members && (
                      <div className="author">
                        <strong>
                          {mine ? 'You' : m.name}
                          <UserStatus status={statuses.get(m.author)} />
                        </strong>
                        <small>{clock.format(m.time)}</small>
                      </div>
                    )}
                    {m.forwarded && !m.recalled && (
                      <small className="message-meta">Forwarded</small>
                    )}
                    {m.reply && (
                      <blockquote className="message-quote">
                        <strong>{m.reply.name}</strong>
                        <small>
                          {m.reply.recalled ? 'Message recalled' : m.reply.body || 'Attachment'}
                        </small>
                      </blockquote>
                    )}
                    {m.recalled ? (
                      <div className="message-recalled">Message recalled</div>
                    ) : m.meeting ? (
                      <MeetingMessage meeting={m.meeting} mine={mine} me={me} refresh={refresh} />
                    ) : (
                      <>
                        {m.emojiColor && !mine ? (
                          <div className="received-emoji">
                            <WordEmoji emoji={m.body} color={m.emojiColor} />
                            <SaveEmoji emoji={m.body} color={m.emojiColor} />
                          </div>
                        ) : m.emojiColor ? (
                          <WordEmoji emoji={m.body} color={m.emojiColor} />
                        ) : (
                          m.body && <MessageBody body={m.body} mentions={m.mentions} />
                        )}
                        <MessageAttachments message={m} peer={peer} fail={setError} />
                      </>
                    )}
                    {(!!m.editedAt || m.pinned) && (
                      <small className="message-meta">
                        {m.pinned && (
                          <>
                            <Pin /> Pinned ·{' '}
                          </>
                        )}
                        {m.editedAt ? 'Edited · ' : ''}
                        {clock.format(m.time)}
                      </small>
                    )}
                  </div>
                  {!thread.members && !group && <time>{clock.format(m.time)}</time>}
                  <div className="message-controls">
                    {!m.recalled && state === 'connected' && !selected.length && (
                      <EmojiButton
                        mode="react"
                        disabled={reacting}
                        onPick={(emoji) => toggleReaction(m.id, emoji)}
                      />
                    )}
                    <MessageActions
                      message={m}
                      mine={mine}
                      connected={state === 'connected'}
                      run={(action) => command(m, action)}
                    />
                  </div>
                </div>
                {thread.members && !m.recalled && m.receipt && (
                  <small className="message-receipt">
                    {m.receipt.unread === 0
                      ? 'All read'
                      : m.receipt.read + ' read · ' + m.receipt.unread + ' unread'}
                  </small>
                )}
                {!m.recalled && !!m.reactions?.length && (
                  <ReactionBar
                    reactions={m.reactions}
                    me={me}
                    disabled={state !== 'connected' || reacting}
                    toggle={(emoji) => toggleReaction(m.id, emoji)}
                    showNames={() => setReactionId(m.id)}
                  />
                )}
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
        {notice && (
          <p role="status" className="message-meta">
            {notice}
            <button aria-label="Dismiss message notification" onClick={() => setNotice('')}>
              <X size={12} />
            </button>
          </p>
        )}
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
            {(editing || reply) && (
              <div className="compose-context">
                <span>
                  <strong>{editing ? 'Edit message' : 'Reply to ' + reply!.name}</strong>
                  <small>{messageText((editing || reply)!).slice(0, 140)}</small>
                </span>
                <button
                  aria-label={editing ? 'Cancel edit' : 'Cancel reply'}
                  disabled={busy || acting || !!retry}
                  onClick={() => {
                    setEditing(undefined)
                    setReply(undefined)
                  }}
                >
                  <X />
                </button>
              </div>
            )}
            {files.length > 0 && (
              <div className="staged-files" aria-label="Attachments to send">
                {files.map((file, i) => (
                  <div key={i}>
                    <span>
                      {file.name} <small>{fileSize(file.size)}</small>
                    </span>
                    <button
                      type="button"
                      aria-label={'Remove attachment ' + file.name}
                      disabled={busy || !!retry}
                      onClick={() => setFiles(files.filter((_, index) => index !== i))}
                    >
                      <X size={14} />
                    </button>
                  </div>
                ))}
              </div>
            )}
            <input
              hidden
              type="file"
              accept="image/*"
              multiple
              ref={imageInput}
              aria-label="Upload images"
              onChange={(event) => {
                stageFiles(event.target.files)
                event.target.value = ''
              }}
            />
            <input
              hidden
              type="file"
              multiple
              ref={fileInput}
              aria-label="Upload files"
              onChange={(event) => {
                stageFiles(event.target.files)
                event.target.value = ''
              }}
            />
            <input
              hidden
              type="file"
              multiple
              ref={folderInput}
              aria-label="Upload folder"
              onChange={(event) => {
                stageFiles(event.target.files)
                event.target.value = ''
              }}
            />
            {sharing && (
              <TicketPicker recipient={thread.title} close={() => setSharing(false)} stage={edit} />
            )}
            <form
              onDragOver={(event) => {
                if (!busy && !retry && !editing && !badge) event.preventDefault()
              }}
              onDrop={(event) => {
                event.preventDefault()
                if (!busy && !retry && !editing && !badge) stageFiles(event.dataTransfer.files)
              }}
              onSubmit={(e) => {
                e.preventDefault()
                void send()
              }}
            >
              {!editing && !badge && (
                <details className="attachment-picker" ref={attachmentMenu}>
                  <summary aria-label="Add attachment" title="Add attachment">
                    <Paperclip />
                  </summary>
                  <div className="message-options" role="group" aria-label="Attachment options">
                    <button
                      type="button"
                      disabled={busy || !!retry}
                      onClick={() => imageInput.current?.click()}
                    >
                      <Image />
                      Upload image
                    </button>
                    <button
                      type="button"
                      disabled={busy || !!retry}
                      onClick={() => fileInput.current?.click()}
                    >
                      <File />
                      Upload file
                    </button>
                    <button
                      type="button"
                      disabled={busy || !!retry}
                      onClick={() => folderInput.current?.click()}
                    >
                      <Folder />
                      Upload folder
                    </button>
                  </div>
                </details>
              )}
              {badge && !editing ? (
                <div className="staged">
                  <WordEmoji {...badge} />
                  <button
                    type="button"
                    aria-label="Remove custom emoji"
                    disabled={busy || !!retry}
                    onClick={() => setWord(undefined)}
                  >
                    <X />
                  </button>
                </div>
              ) : ticket(draft) && !editing ? (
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
                    disabled={busy || !!retry || !!draft.trim() || !!editing || !!files.length}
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
                  <MessageInput
                    inputRef={messageInput}
                    members={thread.members}
                    me={me}
                    placeholder={'Message ' + thread.title + '…'}
                    value={editing ? editBody : draft}
                    change={changeText}
                    onPaste={(event) => {
                      if (event.clipboardData.files.length && !busy && !retry && !editing) {
                        event.preventDefault()
                        stageFiles(event.clipboardData.files)
                      }
                    }}
                    onBlur={typing.stop}
                    readOnly={!!retry || busy || acting}
                    send={send}
                  />
                  <EmojiButton
                    mode="compose"
                    disabled={busy || !!retry || acting}
                    allowCustom={!editing && !files.length}
                    onPick={insertEmoji}
                  />
                </>
              )}
              <button
                className="primary"
                aria-label={editing ? 'Save edit' : retry ? 'Retry' : 'Send'}
                disabled={
                  (editing
                    ? !editBody.trim() && !editing.attachments?.length
                    : !retry && !badge && !draft.trim() && !files.length) ||
                  busy ||
                  checking ||
                  acting
                }
              >
                {busy ? 'Sending…' : editing ? 'Save' : retry ? 'Retry' : <ArrowUp />}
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
  | 'Calendar'
  | 'Meetings'
  | 'Contacts'
  | 'Requests'
  | 'Add contact'
  | 'New message'
  | 'New group'
  | 'Conversation details'
  | 'Settings'
  | 'Support'
  | 'Review queue'
  | 'Notification studio'
  | 'Request ownership'
type State = ReturnType<typeof useInbox>

function App({ inbox, info, session }: { inbox: InboxData; info: Info; session: State }) {
  const { online, live, refresh } = session
  const { self, threads, invites } = inbox
  const me = self.handle
  const canManageNotifications = self.reviewer || !!self.notificationApps?.length
  const [joinKey, setJoinKey] = useState(() => groupKey(location.href))
  useEffect(() => {
    const readLink = () => setJoinKey(groupKey(location.href))
    window.addEventListener('hashchange', readLink)
    return () => window.removeEventListener('hashchange', readLink)
  }, [])
  function dismissLink() {
    history.replaceState(null, '', location.pathname + location.search)
    setJoinKey(undefined)
  }
  const [selection, setSelection] = useState('')
  const [panel, setPanel] = useState<Panel>()
  const [calendar, setCalendar] = useState<{ peer?: string; date?: Date }>({})
  const [query, setQuery] = useState('')
  const [error, fail] = useState('')
  const [result, setResult] = useState<Lookup>()
  const [filter, setFilter] = useState<'All' | 'Unread' | 'Groups' | 'Pinned'>('All')
  const [expanded, setExpanded] = useState(false)
  const [focus, setFocus] = useState(false)
  const [settingsPage, setSettingsPage] = useState('Profile')
  const chatThreads = threads.filter((t) => t.kind !== 'notification')
  const calls = useCalls(chatThreads, open)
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
  const contacts = chatThreads.filter((t) => !t.members && t.state === 'connected')
  const scheduleContacts = contacts.map(({ peer, title, avatar, status }) => ({
    handle: peer,
    display_name: title,
    avatar,
    status,
  }))
  const reminders = useCalendarReminders(me, inbox.calendarAlerts ?? [])
  const meetingWindows = inbox.meetingWindows ?? []
  const invitationCount = inbox.invitationCount ?? 0
  const requests = threads.filter((t) => ['sent', 'received'].includes(t.state))
  const chats = threads
    .filter((t) => t.messages.length || t.members || t.state === 'connected')
    // Notifications and chat messages have independent IDs.
    .sort(
      (a, b) =>
        (tail(b)?.time ?? 0) - (tail(a)?.time ?? 0) ||
        (tail(b)?.id ?? 0) - (tail(a)?.id ?? 0) ||
        (b.pinnedAt ?? 0) - (a.pinnedAt ?? 0),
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
  const newestPin = pinned.length ? pinned[0].peer + ':' + tail(pinned[0])?.id : undefined
  const newestRegular = regular.length ? regular[0].peer + ':' + tail(regular[0])?.id : undefined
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
  const reviewGroups = threads.filter((t) => t.requests?.length)
  const pending =
    reviewGroups.reduce((total, t) => total + t.requests!.length, 0) +
    requests.filter((t) => t.state === 'received').length +
    invites.length
  useEffect(() => {
    const before = previousThreads.current
    previousThreads.current = threads
    if (before === threads || panel || document.hidden || query) return
    const latest = new Map(before.map((t) => [t.peer, tail(t)?.id ?? 0]))
    let incoming: typeof arrival
    let latestTime = 0
    for (const t of threads) {
      const m = previewMessage(t)
      if (
        t.peer !== current?.peer &&
        t.state === 'connected' &&
        t.unread &&
        m &&
        m.author !== me &&
        m.id > (latest.get(t.peer) ?? 0) &&
        (m.time > latestTime || (m.time === latestTime && m.id > (incoming?.id ?? 0)))
      ) {
        latestTime = m.time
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
  function openCalendar(peer?: string, date?: Date) {
    setCalendar({ peer, date })
    modal('Calendar')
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
  function changeContact(p: string, verb: string) {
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
  }
  const options = panel === 'Conversation details' && current && (
    <ConversationOptions
      thread={current}
      update={(path, data) => run(path, undefined, data)}
      report={() => modal('Support')}
    />
  )
  function row(p: string, title: string, state: Thread['state'], avatar?: string, status?: string) {
    const action = (verb: string, label: string, icon?: ReactNode) => (
      <button onClick={() => changeContact(p, verb)}>
        {icon}
        {label}
      </button>
    )
    return (
      <div className="row" key={p}>
        <Avatar name={title} image={avatar} />
        <span>
          {title}
          <UserStatus status={status} />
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
        {state === 'connected' && panel === 'Contacts' && (
          <button
            className="availability-link"
            title={'View availability for ' + title}
            aria-label={'View availability for ' + title}
            onClick={() => openCalendar(p)}
          >
            <CalendarDays />
          </button>
        )}
        {state === 'connected' && (
          <button onClick={() => open(p)} aria-label="Message" title="Message">
            <MessageCircle />
            <span>Message</span>
          </button>
        )}
        {state === 'received' && !p.startsWith('~') && action('block', 'Block', <Ban />)}
      </div>
    )
  }
  const person = (t: Thread) => row(t.peer, t.title, t.state, t.avatar, t.status)
  const avatar = (t: Thread, index: number) => (
    <ConversationAvatar
      key={t.peer}
      index={index}
      thread={t}
      expanded={expanded}
      selected={current?.peer === t.peer}
      arrival={
        arrival?.peer === t.peer &&
        arrival.id === previewMessage(t)?.id &&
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
          <button title="Calendar" aria-label="Calendar" onClick={() => openCalendar()}>
            <CalendarDays />
            <span>Calendar</span>
          </button>
          <MeetingButton
            windows={meetingWindows}
            alerts={reminders.visible}
            count={invitationCount}
            open={() => modal('Meetings')}
          />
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
      {current?.kind === 'notification' ? (
        <NotificationConversation
          key={current.peer}
          thread={current}
          refresh={refresh}
          callPanel={calls.panel}
          active={!panel && !joinKey && !(expanded && matchMedia('(max-width: 760px)').matches)}
        />
      ) : current ? (
        <Conversation
          key={current.peer + ':' + current.period_id}
          thread={current}
          calendarOpen={panel === 'Calendar' || panel === 'Meetings'}
          threads={chatThreads}
          calls={calls}
          me={me}
          portraits={portraits}
          togglePin={() =>
            run('threads/' + current.peer + '/pin', undefined, { pinned: !current.pinnedAt })
          }
          toggleMute={() =>
            run('threads/' + current.peer + '/mute', undefined, { muted: !current.muted })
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
              Groups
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
      {joinKey && (
        <Modal key={joinKey} title="Group invitation" close={dismissLink}>
          <GroupAccess
            token={joinKey}
            threads={threads}
            refresh={refresh}
            open={(id) => {
              dismissLink()
              open(id)
            }}
          />
        </Modal>
      )}
      {!panel && !joinKey && (
        <CalendarReminders
          {...reminders}
          open={(item) =>
            meetingWindows.some((w) => w.id === item.id)
              ? modal('Meetings')
              : openCalendar(undefined, new Date(item.start))
          }
        />
      )}
      {panel === 'Meetings' && !joinKey && (
        <Meetings
          self={self}
          contacts={scheduleContacts}
          invitationCount={invitationCount}
          refresh={refresh}
          revision={inbox}
          close={() => modal()}
        />
      )}
      {panel === 'Calendar' && !joinKey && (
        <CalendarPanel
          self={self}
          reminders={<CalendarReminders {...reminders} />}
          contacts={scheduleContacts}
          invitationCount={invitationCount}
          refresh={refresh}
          close={() => modal()}
          revision={inbox}
          initialPeer={calendar.peer}
          initialDate={calendar.date}
        />
      )}
      {panel && panel !== 'Calendar' && panel !== 'Meetings' && !joinKey && (
        <Modal key={panel} title={panel} close={() => modal()}>
          {panel === 'Account' && (
            <>
              <div className="account-summary">
                <Avatar name={self.display_name} image={self.avatar} />
                <div>
                  <strong>
                    {self.display_name}
                    <UserStatus status={self.status} />
                  </strong>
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
              {canManageNotifications && (
                <button onClick={() => modal('Notification studio')}>
                  <Bell />
                  Notification studio
                </button>
              )}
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
          {panel === 'Notification studio' &&
            (canManageNotifications ? (
              <NotificationStudio
                me={me}
                reviewer={self.reviewer}
                assignments={self.notificationApps ?? []}
              />
            ) : (
              <p role="alert">You no longer have access to Notification studio.</p>
            ))}
          {panel === 'Support' && (
            <Help
              user={self}
              info={info}
              target={current?.kind === 'notification' ? '' : (current?.peer ?? '')}
            />
          )}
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
              <Visibility />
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
              {result &&
                row(result.handle, result.display_name, result.state, result.avatar, result.status)}
            </>
          )}
          {panel === 'Requests' && (
            <>
              <p>Manage contact requests, group invitations and requests to join your groups.</p>
              {reviewGroups.map((t) => (
                <button
                  className="review-group"
                  key={t.peer}
                  onClick={() => {
                    open(t.peer)
                    modal('Conversation details')
                  }}
                >
                  <Avatar group name={t.title} image={t.avatar} />
                  <span>
                    {t.title}
                    <small>Join requests · {t.requests!.length}</small>
                  </span>
                  <ArrowUpRight />
                </button>
              ))}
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
              {!reviewGroups.length && !requests.length && !invites.length && (
                <p>No pending requests.</p>
              )}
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
                <GroupDetails
                  key={current.peer}
                  options={options}
                  group={current}
                  me={me}
                  contacts={contacts}
                  portraits={portraits}
                  refresh={refresh}
                  close={() => modal()}
                  succession={() => modal('Request ownership')}
                />
              ) : (
                <ContactDetails
                  contact={current}
                  act={(verb) => changeContact(current.peer, verb)}
                  availability={() => openCalendar(current.peer)}
                >
                  {options}
                </ContactDetails>
              )}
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
  return (
    <EmojiLibrary key={inbox.self.handle}>
      <App inbox={inbox} info={info} session={session} />
    </EmojiLibrary>
  )
}
createRoot(document.getElementById('root')!).render(<Root />)
