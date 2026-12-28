import { useState } from 'react'
import { Smile, SmilePlus, UsersRound } from 'lucide-react'
import type { Reaction } from './api'
import { EmojiPicker, SaveEmoji, WordEmoji } from './emoji'

export type Emoji = Pick<Reaction, 'emoji' | 'color'>

export function EmojiButton({
  mode,
  disabled,
  allowCustom = true,
  onPick,
}: {
  mode: 'compose' | 'react'
  disabled: boolean
  allowCustom?: boolean
  onPick: (value: Emoji) => void
}) {
  const [anchor, setAnchor] = useState<HTMLButtonElement>()
  const label = mode === 'compose' ? 'Insert emoji' : 'Add reaction'
  return (
    <>
      <button
        type="button"
        className={mode === 'compose' ? 'attach' : 'add-reaction'}
        title={label}
        aria-label={label}
        aria-haspopup="dialog"
        aria-expanded={!!anchor}
        disabled={disabled}
        onClick={(event) => setAnchor(anchor ? undefined : event.currentTarget)}
      >
        {mode === 'compose' ? <Smile /> : <SmilePlus />}
      </button>
      {anchor && (
        <EmojiPicker
          mode={mode}
          anchor={anchor}
          allowCustom={allowCustom}
          onPick={onPick}
          onClose={() => setAnchor(undefined)}
        />
      )}
    </>
  )
}

function EmojiMark({ emoji, color }: Emoji) {
  return color ? (
    <WordEmoji emoji={emoji} color={color} />
  ) : (
    <span className="reaction-glyph">{emoji}</span>
  )
}

export function ReactionBar({
  reactions,
  me,
  disabled,
  toggle,
  showNames,
}: {
  reactions: Reaction[]
  me: string
  disabled: boolean
  toggle: (value: Emoji) => void
  showNames: () => void
}) {
  return (
    <div className="reaction-bar" role="group" aria-label="Message reactions">
      {reactions.map(({ emoji, color, users }) => {
        const names = users.map((user) => user.name).join(', ')
        return (
          <div className="reaction-item" key={JSON.stringify([emoji, color])}>
            <button
              type="button"
              className="reaction-chip"
              aria-label={emoji + ' reaction'}
              aria-description={users.length + ' · ' + names}
              title={names}
              aria-pressed={users.some((user) => user.handle === me)}
              disabled={disabled}
              onClick={() => toggle({ emoji, color })}
            >
              <EmojiMark emoji={emoji} color={color} />
              {users.length}
            </button>
            {color && <SaveEmoji emoji={emoji} color={color} />}
          </div>
        )
      })}
      <button
        type="button"
        className="reaction-people"
        aria-label="Who reacted"
        aria-haspopup="dialog"
        title="Who reacted"
        onClick={showNames}
      >
        <UsersRound />
      </button>
    </div>
  )
}

export function ReactionNames({ reactions }: { reactions: Reaction[] }) {
  return (
    <div className="reaction-names" aria-live="polite">
      {!reactions.length && <p>No reactions yet.</p>}
      {reactions.map(({ emoji, color, users }) => (
        <div key={JSON.stringify([emoji, color])}>
          <strong>
            <EmojiMark emoji={emoji} color={color} />
            {users.length}
            {color && <SaveEmoji emoji={emoji} color={color} />}
          </strong>
          <ul>
            {users.map(({ handle, name }) => (
              <li key={handle}>
                <bdi>{name}</bdi>
                <small>@{handle}</small>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </div>
  )
}
