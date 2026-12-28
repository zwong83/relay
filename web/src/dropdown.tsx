import { useId, useLayoutEffect, useRef, useState, type KeyboardEvent } from 'react'
import { Check, ChevronDown, type LucideIcon } from 'lucide-react'
import './dropdown.css'

export type Choice = {
  value: string
  title: string
  hint: string
  Icon: LucideIcon
}

function ChoiceLabel({ choice: { title, hint, Icon } }: { choice: Choice }) {
  return (
    <>
      <Icon aria-hidden="true" />
      <span>
        <strong>{title}</strong>
        <small>{hint}</small>
      </span>
    </>
  )
}

export function Dropdown({
  label,
  name,
  options,
  defaultValue,
  placeholder,
  onChange,
}: {
  label: string
  name: string
  options: Choice[]
  defaultValue?: string
  placeholder?: string
  onChange?: (value: string) => void
}) {
  const id = useId()
  const [value, setValue] = useState(defaultValue ?? '')
  const [active, setActive] = useState<number>()
  const list = useRef<HTMLDivElement>(null)
  const selected = options.findIndex((option) => option.value === value)
  const expanded = active !== undefined
  const first = Math.max(0, selected)
  useLayoutEffect(() => {
    if (expanded) list.current?.scrollIntoView({ block: 'nearest' })
  }, [expanded])
  useLayoutEffect(() => {
    if (active !== undefined) list.current?.children[active]?.scrollIntoView({ block: 'nearest' })
  }, [active])

  function choose(index: number) {
    setValue(options[index].value)
    setActive(undefined)
    onChange?.(options[index].value)
  }

  function navigate(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.ctrlKey || event.metaKey || event.altKey) return
    const last = options.length - 1
    switch (event.key) {
      case 'Escape':
        if (!expanded) return
        setActive(undefined)
        break
      case 'ArrowDown':
        setActive(active === undefined ? first : Math.min(last, active + 1))
        break
      case 'ArrowUp':
        setActive(active === undefined ? first : Math.max(0, active - 1))
        break
      case 'Home':
        setActive(0)
        break
      case 'End':
        setActive(last)
        break
      case 'Enter':
      case ' ':
        if (active === undefined) setActive(first)
        else choose(active)
        break
      default: {
        if (event.key.length !== 1) return
        const start = (active ?? selected) + 1
        const match = options.findIndex((_, offset) =>
          options[(start + offset) % options.length].title
            .toLowerCase()
            .startsWith(event.key.toLowerCase()),
        )
        if (match < 0) return
        setActive((start + match) % options.length)
      }
    }
    event.preventDefault()
  }

  return (
    <div className="dropdown">
      <label id={id + '-label'} htmlFor={id}>
        {label}
      </label>
      <input type="hidden" name={name} value={value} />
      <button
        id={id}
        type="button"
        role="combobox"
        aria-labelledby={id + '-label'}
        aria-expanded={expanded}
        aria-required={!!placeholder}
        aria-controls={id + '-list'}
        aria-activedescendant={expanded ? id + '-' + active : undefined}
        onClick={(event) => {
          event.currentTarget.focus()
          setActive(expanded ? undefined : first)
        }}
        onBlur={() => setActive(undefined)}
        onKeyDown={navigate}
      >
        {selected < 0 ? (
          <span className="muted">{placeholder}</span>
        ) : (
          <ChoiceLabel choice={options[selected]} />
        )}
        <ChevronDown aria-hidden="true" />
      </button>
      <div
        ref={list}
        id={id + '-list'}
        role="listbox"
        aria-labelledby={id + '-label'}
        hidden={!expanded}
        onMouseDown={(event) => event.preventDefault()}
      >
        {options.map((option, index) => (
          <div
            key={option.value}
            id={id + '-' + index}
            role="option"
            aria-selected={selected === index}
            className={active === index ? 'active' : undefined}
            onClick={() => choose(index)}
          >
            <ChoiceLabel choice={option} />
            {selected === index && <Check aria-hidden="true" />}
          </div>
        ))}
      </div>
    </div>
  )
}
