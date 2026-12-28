import { useId, useState } from 'react'
import { call } from './api'
import './status.css'

const presets = ['👋 Available', '🎯 Focusing', '📅 In a meeting', '☕ On a break']
const limit = 60

export function UserStatus({ status }: { status?: string }) {
  return status ? (
    <bdi className="user-status" title={status}>
      {status}
    </bdi>
  ) : null
}

export function StatusEditor({
  status = '',
  refresh,
}: {
  status?: string
  refresh: () => Promise<void>
}) {
  const countId = useId()
  const audienceId = useId()
  const [draft, setDraft] = useState<string>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const value = draft ?? status
  const trimmed = value.trim()
  const count = Array.from(trimmed).length
  const canSave = !busy && count <= limit && trimmed !== status

  function edit(next: string) {
    setDraft(next)
    setError('')
    setNotice('')
  }

  async function save(next: string) {
    if (busy) return
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await call('account/status', { status: next })
      await refresh()
      setDraft(undefined)
      setNotice(next ? 'Status saved.' : 'Status cleared.')
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update status.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <form
      className="stack status-editor"
      onSubmit={(event) => {
        event.preventDefault()
        if (canSave) void save(trimmed)
      }}
    >
      <label>
        <span className="status-label">
          Status
          <span id={countId}>
            {count > limit && 'Too long · '}
            {count}/{limit}
          </span>
        </span>
        <input
          aria-label="Status"
          aria-describedby={countId + ' ' + audienceId}
          aria-invalid={count > limit}
          placeholder="Add text or emoji"
          disabled={busy}
          value={value}
          onChange={(e) => edit(e.target.value)}
        />
        <span id={audienceId} className="status-audience">
          Visible to your contacts and group members.
        </span>
      </label>
      <div className="status-presets" role="group" aria-label="Suggested statuses">
        {presets.map((preset) => (
          <button
            key={preset}
            type="button"
            disabled={busy}
            aria-pressed={trimmed === preset}
            onClick={() => edit(preset)}
          >
            {preset}
          </button>
        ))}
      </div>
      <div className="status-actions">
        <button className="secondary" disabled={!canSave}>
          Save status
        </button>
        {status && (
          <button type="button" disabled={busy} onClick={() => void save('')}>
            Clear status
          </button>
        )}
      </div>
      {notice && <span role="status">{notice}</span>}
      {error && <span role="alert">{error}</span>}
    </form>
  )
}
