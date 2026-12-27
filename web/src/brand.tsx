import { useState } from 'react'
import { Hash, Moon, Sun } from 'lucide-react'

export function Avatar({
  name,
  image,
  group = false,
}: {
  name: string
  image?: string
  group?: boolean
}) {
  const colors = ['maya', 'leo', 'iris', 'alex', 'sofia', 'noah']
  const color = colors[(name.charCodeAt(0) + (name.charCodeAt(1) || 0)) % colors.length]
  return (
    <span aria-hidden="true" className={'avatar ' + color + (group ? ' avatar-group' : '')}>
      {group && !image ? (
        <Hash />
      ) : image ? (
        <img alt="" src={image} />
      ) : (
        name
          .trim()
          .split(/\s+/)
          .slice(0, 2)
          .map((x) => Array.from(x)[0])
          .join('')
      )}
    </span>
  )
}

type Theme = 'light' | 'dark'
function applyTheme(theme: Theme) {
  document.documentElement.dataset.theme = theme
  document
    .querySelector('meta[name="theme-color"]')
    ?.setAttribute('content', theme === 'dark' ? '#111f24' : '#eff4f7')
}

let initial: Theme = matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
try {
  const saved = localStorage.getItem('relay.theme')
  if (saved === 'dark' || saved === 'light') initial = saved
} catch {
  // The switch still works when browser storage is disabled.
}
applyTheme(initial)

export function ThemeSwitch() {
  const [dark, setDark] = useState(document.documentElement.dataset.theme === 'dark')
  const label = dark ? 'Switch to light mode' : 'Switch to dark mode'
  function toggle() {
    const next = dark ? 'light' : 'dark'
    applyTheme(next)
    setDark(!dark)
    try {
      localStorage.setItem('relay.theme', next)
    } catch {
      // Keep the current page preference.
    }
  }
  return (
    <button className="theme-switch" title={label} aria-label={label} onClick={toggle}>
      {dark ? <Sun /> : <Moon />}
    </button>
  )
}

export function RelayMark({ className = '' }: { className?: string }) {
  return (
    <svg
      className={'relay-mark ' + className}
      viewBox="0 0 32 32"
      fill="none"
      aria-hidden="true"
      focusable="false"
    >
      <path
        d="M8 25V7h9a6 6 0 0 1 0 12H8m9 0 7 6"
        stroke="currentColor"
        strokeWidth="3.2"
        strokeLinecap="square"
        strokeLinejoin="round"
      />
    </svg>
  )
}
