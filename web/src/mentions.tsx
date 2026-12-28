import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type ComponentProps,
  type RefObject,
} from 'react'
import { AtSign, Check, UsersRound } from 'lucide-react'
import type { Profile } from './api'
import { Avatar } from './brand'
import { UserStatus } from './status'
import './mentions.css'

type Props = Pick<ComponentProps<'textarea'>, 'placeholder' | 'onPaste' | 'onBlur' | 'readOnly'> & {
  inputRef: RefObject<HTMLTextAreaElement | null>
  members?: Profile[]
  me: string
  value: string
  change: (value: string) => void
  send: () => void
}

type Trigger = { start: number; end: number; query: string }

function triggerAt(value: string, caret: number): Trigger | undefined {
  const match = /(?:^|[\s(\[{'“‘",:;!?])@([\p{L}\p{M}\p{N}_.]*)$/u.exec(value.slice(0, caret))
  if (!match) return
  return {
    start: caret - match[1].length - 1,
    end: caret,
    query: match[1].toLowerCase(),
  }
}

const memberTag = (handle: string) => (handle === 'all' ? '@{all}' : '@' + handle)

export function MessageInput({ inputRef, members, me, value, change, send, ...props }: Props) {
  const id = useId()
  const list = useRef<HTMLDivElement>(null)
  const multiButton = useRef<HTMLButtonElement>(null)
  const nextCaret = useRef<number | null>(null)
  const [trigger, setTrigger] = useState<Trigger>()
  const [index, setIndex] = useState(0)
  const [selection, setSelection] = useState<string[]>()
  const others = members?.filter((person) => person.handle !== me) ?? []
  const open = !!trigger && !!others.length && !props.readOnly
  const selected = selection?.filter((tag) => others.some((p) => memberTag(p.handle) === tag))
  const options = open
    ? others
        .filter(
          (p) =>
            p.handle.includes(trigger.query) ||
            p.display_name.toLowerCase().includes(trigger.query),
        )
        .map((p) => ({
          tag: memberTag(p.handle),
          name: p.display_name,
          image: p.avatar,
          status: p.status,
        }))
    : []
  if (open && !selected && 'all'.startsWith(trigger.query)) {
    const everyone = { tag: '@all', name: 'Everyone', image: undefined, status: undefined }
    if (!trigger.query || trigger.query === 'all') options.unshift(everyone)
    else options.push(everyone)
  }
  const active = Math.min(index, options.length - 1)
  useEffect(() => {
    list.current?.children[active]?.scrollIntoView({ block: 'nearest' })
  }, [active, trigger?.query])
  useLayoutEffect(() => {
    const input = inputRef.current
    if (input && nextCaret.current !== null) {
      const caret = nextCaret.current
      nextCaret.current = null
      input.focus()
      input.setSelectionRange(caret, caret)
    }
  })

  function show(next?: Trigger) {
    if (next && next.start === trigger?.start && next.query === trigger.query) return
    setTrigger(next)
    setIndex(0)
    if (!next || next.start !== trigger?.start) setSelection(undefined)
  }
  function track(input: HTMLTextAreaElement) {
    if (!others.length || input.selectionStart !== input.selectionEnd) return show()
    show(triggerAt(input.value, input.selectionStart))
  }
  function insert(start: number, end: number, text: string, begin = false) {
    const before = value.slice(0, start) + text
    const rest = value.slice(end)
    const next = before + (begin && rest && !/^\s/.test(rest) ? ' ' : '') + rest
    nextCaret.current = before.length + (!begin && rest.startsWith(' ') ? 1 : 0)
    change(next)
    show(begin ? triggerAt(next, before.length) : undefined)
  }
  function commit(tags: string[]) {
    if (!trigger || !tags.length) return
    const rest = value.slice(trigger.end)
    const space = /^[\s,;.!?)]/.test(rest) ? '' : ' '
    insert(trigger.start, trigger.end, tags.join(' ') + space)
  }
  function choose(tag: string) {
    if (!selected) return commit([tag])
    setSelection(selected.includes(tag) ? selected.filter((t) => t !== tag) : [...selected, tag])
  }

  return (
    <>
      <textarea
        {...props}
        ref={inputRef}
        aria-label="Message"
        rows={1}
        value={value}
        aria-autocomplete={others.length ? 'list' : undefined}
        aria-controls={open ? id : undefined}
        aria-activedescendant={active >= 0 ? id + '-' + active : undefined}
        onChange={(e) => {
          change(e.currentTarget.value)
          track(e.currentTarget)
        }}
        onSelect={(e) => track(e.currentTarget)}
        onBlur={(e) => {
          if (e.relatedTarget !== multiButton.current || !e.relatedTarget) show()
          props.onBlur?.(e)
        }}
        onKeyDown={(e) => {
          if (e.nativeEvent.isComposing) return
          if (open && e.key === 'Escape') {
            e.preventDefault()
            show()
          } else if (open && options.length && ['ArrowDown', 'ArrowUp'].includes(e.key)) {
            e.preventDefault()
            setIndex((active + (e.key === 'ArrowDown' ? 1 : -1) + options.length) % options.length)
          } else if (open && e.key === 'Tab' && !e.shiftKey && multiButton.current) {
            e.preventDefault()
            if (selected?.length) commit(selected)
            else multiButton.current.focus()
          } else if (
            open &&
            !e.shiftKey &&
            e.key === 'Enter' &&
            (options.length || selected?.length)
          ) {
            e.preventDefault()
            if (selected?.length && !options.length) commit(selected)
            else choose(options[active].tag)
          } else if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault()
            show()
            send()
          }
        }}
      />
      {!!others.length && (
        <button
          type="button"
          className="attach"
          title="Mention members"
          aria-label="Mention members"
          aria-expanded={open}
          onMouseDown={(e) => e.preventDefault()}
          disabled={props.readOnly}
          onClick={() => {
            if (open) return show()
            const input = inputRef.current!
            const start = input.selectionStart
            const prefix = start && !/\s/.test(value[start - 1]) ? ' @' : '@'
            insert(start, input.selectionEnd, prefix, true)
          }}
        >
          <AtSign />
        </button>
      )}
      {open && (
        <div className="mention-popup" onMouseDown={(e) => e.preventDefault()}>
          <div className="mention-heading">
            <strong>Mention</strong>
            {others.length > 1 && (
              <button
                type="button"
                ref={multiButton}
                onBlur={(e) => {
                  if (e.relatedTarget !== inputRef.current) show()
                }}
                onKeyDown={(e) => {
                  if (e.key === 'Escape') {
                    e.preventDefault()
                    show()
                    inputRef.current?.focus()
                  }
                }}
                onClick={() => {
                  setSelection(selected ? undefined : [])
                  setIndex(0)
                  inputRef.current?.focus()
                }}
              >
                {selected ? 'Cancel' : 'Select multiple'}
              </button>
            )}
          </div>
          <div
            ref={list}
            id={id}
            role="listbox"
            aria-label="Group mentions"
            aria-multiselectable={!!selected}
          >
            {options.map(({ tag, name, image, status }, i) => (
              <button
                key={tag}
                id={id + '-' + i}
                type="button"
                tabIndex={-1}
                role="option"
                aria-selected={selected ? selected.includes(tag) : active === i}
                className={active === i ? 'active' : ''}
                onClick={() => choose(tag)}
              >
                {tag === '@all' ? (
                  <span className="mention-all">
                    <UsersRound />
                  </span>
                ) : (
                  <Avatar name={name} image={image} />
                )}
                <span className="mention-label">
                  <strong>
                    {name}
                    <UserStatus status={status} />
                  </strong>
                  <small>{tag}</small>
                </span>
                {selected && (
                  <span className="mention-check">{selected.includes(tag) && <Check />}</span>
                )}
              </button>
            ))}
          </div>
          {!options.length && <p role="status">No matching members</p>}
          {selected && (
            <button
              type="button"
              className="primary"
              disabled={!selected.length}
              onClick={() => commit(selected)}
            >
              Mention {selected.length} {selected.length === 1 ? 'member' : 'members'}
            </button>
          )}
        </div>
      )}
    </>
  )
}
