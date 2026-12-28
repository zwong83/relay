import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
  type ReactNode,
} from 'react'
import { createPortal } from 'react-dom'
import { Check, Palette, Plus, Smile, Sticker, Trash2, Undo2, X } from 'lucide-react'
import { call } from './api'
import './emoji.css'

type Choice = { emoji: string; color?: string }
type Badge = Required<Choice>
type PickerProps = {
  mode: 'compose' | 'react'
  anchor: HTMLElement
  allowCustom: boolean
  onPick: (choice: Choice) => void
  onClose: () => void
}

const categories = {
  Popular: '👍 ❤️ 😂 🙌 😮 😢 🔥 👏 😍 🎉 💯 😊 🤔 🙏',
  Faces:
    '😀 😃 😄 😁 😆 😅 🤣 🙂 😉 😇 🥰 😘 😋 😎 🤩 🥳 😏 😌 😴 🤗 🤭 🤫 🫡 🧐 🤓 😬 😜 🙃 😭 🥺 😔 😓 😞 😩 😱 😳 😤 😡 🤯 🤒 🤢 🫠',
  Gestures: '👋 ✋ 🤚 ✌️ 🤝 🤞 👌 👎 🤟 🤘 💪 👊 ✊ 🫶',
  Hearts: '🩷 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 💕 💖 💗 💘',
  'Nature & food':
    '🐶 🐱 🐻 🐼 🐰 🦊 🐥 🌻 🌸 🌹 🌱 ☀️ 🌙 🌈 🍎 🍓 🍉 🍒 🍕 🍔 🍟 🥑 🍜 🍰 🎂 ☕ 🥂 🍻',
  'Objects & symbols': '⭐ ✨ ⚡ 💥 💡 🚀 🎯 🏆 🎁 🎈 🎵 🎮 ⚽ 📸 ✅ ❌ ⚠️ 👀 💬 ❓ 😺',
}

function textColor(color: string) {
  const [r, g, b] = [1, 3, 5].map((start) => {
    const channel = parseInt(color.slice(start, start + 2), 16) / 255
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  })
  const luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
  // Choose the higher contrast of black and white at their relative luminance crossover.
  return luminance > 0.179 ? '#000' : '#fff'
}

export function WordEmoji({ emoji, color }: Badge) {
  return (
    <span
      className="word-emoji"
      dir="auto"
      style={{ backgroundColor: color, color: textColor(color) }}
    >
      {emoji}
    </span>
  )
}

const badgeKey = ({ emoji, color }: Badge) => emoji + color.toLowerCase()

const Library = createContext<{
  badges?: Badge[]
  saved: ReadonlySet<string>
  loadError: string
  load: (refresh?: boolean) => void
  change: (action: 'save' | 'remove', badge: Badge) => Promise<void>
} | null>(null)

export function EmojiLibrary({ children }: { children: ReactNode }) {
  const [badges, setBadges] = useState<Badge[]>()
  const [loadError, setLoadError] = useState('')
  const loaded = useRef(false)
  const revision = useRef(0)
  const saved = useMemo(() => new Set(badges?.map(badgeKey)), [badges])
  const load = useCallback((refresh = false) => {
    if (loaded.current && !refresh) return
    loaded.current = true
    setLoadError('')
    const request = ++revision.current
    call<Badge[]>('emoji')
      .then((items) => {
        if (request === revision.current) setBadges(items)
      })
      .catch((err) => {
        if (request !== revision.current) return
        loaded.current = false
        setLoadError(err.message)
      })
  }, [])
  const change = useCallback(async (action: 'save' | 'remove', badge: Badge) => {
    await call(action === 'save' ? 'emoji' : 'emoji/remove', badge)
    // Ignore any older library snapshot that is still in flight.
    revision.current++
    setBadges((items = []) => {
      const rest = items.filter((item) => badgeKey(item) !== badgeKey(badge))
      return action === 'save' ? [badge, ...rest] : rest
    })
  }, [])
  const value = useMemo(
    () => ({ badges, saved, loadError, load, change }),
    [badges, saved, loadError, load, change],
  )
  return <Library.Provider value={value}>{children}</Library.Provider>
}

export function SaveEmoji({ emoji, color }: Badge) {
  const library = useContext(Library)!
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  useEffect(library.load, [library.load])
  const saved = library.saved.has(badgeKey({ emoji, color }))
  const label = saved ? 'Saved emoji ' : saving ? 'Saving emoji ' : 'Save emoji '

  async function save() {
    setSaving(true)
    setError('')
    try {
      await library.change('save', { emoji, color })
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <>
      <button
        className="save-emoji"
        type="button"
        title={saved ? 'Saved to custom emoji' : 'Add to custom emoji'}
        aria-label={label + emoji}
        aria-live="polite"
        aria-busy={saving}
        disabled={saving || saved}
        onClick={save}
      >
        {saved ? <Check /> : <Plus />}
      </button>
      {error && !saved && (
        <small role="alert" className="save-emoji-error">
          {error}
        </small>
      )}
    </>
  )
}

const colors = {
  Mint: '#7be1c7',
  Blue: '#70b8ff',
  Violet: '#8045cf',
  Pink: '#ff8ab8',
  Coral: '#ff906a',
  Gold: '#ffd166',
}

function CreateEmoji({ save, cancel }: { save: () => void; cancel: () => void }) {
  const { change } = useContext(Library)!
  const [text, setText] = useState('')
  const [color, setColor] = useState(colors.Mint)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const emoji = text.trim()
  const length = [...emoji].length
  const valid =
    length <= 16 &&
    emoji.split(' ').every((word) => /^[\p{L}\p{N}][\p{L}\p{N}\p{Mn}\p{Mc}]*$/u.test(word))

  async function create() {
    if (!valid || busy) return
    setBusy(true)
    setError('')
    try {
      await change('save', { emoji, color })
      save()
    } catch (e) {
      setError((e as Error).message)
      setBusy(false)
    }
  }

  return (
    <form
      className="emoji-editor"
      onSubmit={(event) => {
        event.preventDefault()
        event.stopPropagation()
        void create()
      }}
    >
      <div className="emoji-preview" aria-label="Preview">
        <WordEmoji emoji={valid ? emoji : 'Nice work'} color={color} />
      </div>
      <div className="emoji-entry">
        <input
          type="text"
          autoFocus
          disabled={busy}
          aria-label="Emoji text"
          aria-invalid={!!text && !valid}
          aria-describedby="emoji-hint"
          placeholder="Emoji text"
          value={text}
          onChange={(event) => setText(event.target.value)}
        />
        <small>{length}/16</small>
      </div>
      <small id="emoji-hint">Use letters, numbers and single spaces.</small>
      <div className="emoji-palette" role="group" aria-label="Background color">
        {Object.entries(colors).map(([name, value]) => (
          <button
            key={name}
            type="button"
            aria-label={name}
            title={name}
            aria-pressed={color === value}
            disabled={busy}
            onClick={() => setColor(value)}
          >
            <span style={{ backgroundColor: value, color: textColor(value) }}>
              {color === value && <Check />}
            </span>
          </button>
        ))}
        <label title="Custom color" style={{ borderColor: color }}>
          <Palette />
          <input
            type="color"
            aria-label="Custom color"
            value={color}
            disabled={busy}
            onChange={(event) => setColor(event.target.value)}
          />
        </label>
      </div>
      {error && <p role="alert">{error}</p>}
      <div className="emoji-actions">
        <button type="button" onClick={cancel} disabled={busy}>
          Cancel
        </button>
        <button className="primary" disabled={busy || !valid}>
          {busy ? 'Saving…' : 'Save emoji'}
        </button>
      </div>
    </form>
  )
}

function CustomEmoji({ mode, pick }: { mode: PickerProps['mode']; pick: (value: Badge) => void }) {
  const { badges, load, loadError, change } = useContext(Library)!
  const [view, setView] = useState<'library' | 'create' | 'saved' | 'cancelled'>('library')
  const [removed, setRemoved] = useState<Badge>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const undoButton = useRef<HTMLButtonElement>(null)

  useEffect(() => load(true), [load])
  useLayoutEffect(() => {
    if (removed) undoButton.current?.focus()
  }, [removed])

  async function update(action: 'save' | 'remove', badge: Badge) {
    if (busy) return
    setError('')
    setBusy(true)
    try {
      await change(action, badge)
      setRemoved(action === 'remove' ? badge : undefined)
      setView(action === 'remove' ? 'library' : 'saved')
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  if (loadError)
    return (
      <>
        <p role="alert">{loadError}</p>
        <button type="button" onClick={() => load(true)}>
          Retry
        </button>
      </>
    )
  if (!badges) return <p role="status">Loading custom emoji…</p>
  if (view === 'create')
    return <CreateEmoji save={() => setView('saved')} cancel={() => setView('cancelled')} />

  return (
    <>
      <p>{mode === 'react' ? 'Choose a word to react.' : 'Send a word as a separate message.'}</p>
      <button
        type="button"
        autoFocus={view === 'cancelled'}
        className="emoji-new"
        disabled={busy}
        onClick={() => {
          setError('')
          setRemoved(undefined)
          setView('create')
        }}
      >
        <Plus /> Create emoji
      </button>
      {error && <p role="alert">{error}</p>}
      {removed && (
        <div className="emoji-undo" role="status">
          <span>
            Removed <WordEmoji {...removed} />
          </span>
          <button
            ref={undoButton}
            type="button"
            disabled={busy}
            onClick={() => update('save', removed)}
          >
            <Undo2 /> Undo
          </button>
        </div>
      )}
      <div className="emoji-library">
        {badges.map((badge, index) => (
          <div className="emoji-tile" key={badgeKey(badge)}>
            <button
              className="emoji-pick"
              autoFocus={view === 'saved' && index === 0}
              type="button"
              disabled={busy}
              onClick={() => pick(badge)}
            >
              <WordEmoji {...badge} />
            </button>
            <button
              className="emoji-remove"
              type="button"
              title="Remove from my emoji"
              aria-label={`Remove ${badge.emoji} from my emoji`}
              aria-disabled={busy}
              onClick={() => update('remove', badge)}
            >
              <Trash2 />
            </button>
          </div>
        ))}
      </div>
      {!badges.length && <p>No saved emoji.</p>}
    </>
  )
}

function moveFocus(event: KeyboardEvent<HTMLDivElement>) {
  const steps: Record<string, number> = { ArrowUp: -7, ArrowDown: 7, ArrowLeft: -1, ArrowRight: 1 }
  const step = steps[event.key]
  if (!step || !(event.target instanceof HTMLButtonElement)) return
  event.preventDefault()
  const options = Array.from(event.currentTarget.querySelectorAll('button'))
  options[options.indexOf(event.target) + step]?.focus()
}

export function EmojiPicker({ mode, anchor, allowCustom, onPick, onClose }: PickerProps) {
  const popup = useRef<HTMLDivElement>(null)
  const [custom, setCustom] = useState(false)
  useLayoutEffect(() => {
    const panel = popup.current!
    function position() {
      const rect = anchor.getBoundingClientRect()
      const height = window.visualViewport?.height ?? innerHeight
      const offset = window.visualViewport?.offsetTop ?? 0
      panel.style.maxHeight = Math.min(385, height - 16) + 'px'
      const left = rect.left + (rect.width - panel.offsetWidth) / 2
      const top =
        rect.top - offset > height + offset - rect.bottom
          ? rect.top - panel.offsetHeight - 8
          : rect.bottom + 8
      panel.style.left = Math.max(8, Math.min(left, innerWidth - panel.offsetWidth - 8)) + 'px'
      panel.style.top =
        Math.max(offset + 8, Math.min(top, offset + height - panel.offsetHeight - 8)) + 'px'
    }
    const resize = new ResizeObserver(position)
    resize.observe(panel)
    window.addEventListener('resize', position)
    window.visualViewport?.addEventListener('resize', position)
    window.visualViewport?.addEventListener('scroll', position)
    document.addEventListener('scroll', position, true)
    position()
    panel.focus({ preventScroll: true })
    return () => {
      resize.disconnect()
      window.removeEventListener('resize', position)
      window.visualViewport?.removeEventListener('resize', position)
      window.visualViewport?.removeEventListener('scroll', position)
      document.removeEventListener('scroll', position, true)
    }
  }, [anchor])

  useEffect(() => {
    function outside(event: Event) {
      const node = event.target as Node
      if (!popup.current?.contains(node) && !anchor.contains(node)) onClose()
    }
    document.addEventListener('pointerdown', outside)
    document.addEventListener('focusin', outside)
    return () => {
      document.removeEventListener('pointerdown', outside)
      document.removeEventListener('focusin', outside)
    }
  }, [anchor, onClose])

  function dismiss() {
    anchor.focus({ preventScroll: true })
    onClose()
  }
  function pick(choice: Choice) {
    onPick(choice)
    dismiss()
  }

  return createPortal(
    <div
      ref={popup}
      className="emoji-picker"
      role="dialog"
      aria-label="Choose emoji"
      tabIndex={-1}
      onKeyDown={(event) => {
        if (event.key === 'Escape') {
          event.stopPropagation()
          dismiss()
        }
      }}
    >
      <div className="emoji-toolbar">
        <button type="button" aria-pressed={!custom} onClick={() => setCustom(false)}>
          <Smile /> Emoji
        </button>
        <button type="button" aria-pressed={custom} onClick={() => setCustom(true)}>
          <Sticker /> Custom
        </button>
        <button type="button" aria-label="Close emoji picker" onClick={dismiss}>
          <X />
        </button>
      </div>
      {custom ? (
        <div key="custom" className="emoji-scroll">
          {allowCustom ? (
            <CustomEmoji mode={mode} pick={pick} />
          ) : (
            <p>Custom emoji are sent as separate messages. Finish your current message first.</p>
          )}
        </div>
      ) : (
        <div key="emoji" className="emoji-scroll" onKeyDown={moveFocus}>
          {Object.entries(categories).map(([title, icons]) => (
            <div key={title} role="group" aria-label={title}>
              <h4>{title}</h4>
              <div className="emoji-grid">
                {icons.split(' ').map((emoji) => (
                  <button key={emoji} type="button" onClick={() => pick({ emoji })}>
                    {emoji}
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>
      )}
    </div>,
    document.body,
  )
}
