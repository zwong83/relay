import { useEffect, useId, useState, type ChangeEventHandler, type ReactNode } from 'react'
import {
  ArrowRight,
  Circle,
  CircleCheck,
  CircleX,
  Eye,
  EyeOff,
  Mail,
  ShieldCheck,
  Monitor,
  LogOut,
  MessageCircle,
  UsersRound,
  ArrowUpRight,
} from 'lucide-react'
import { call, logout, when, cleanDrafts, type Self, type Info, type Device } from './api'
import { Avatar, RelayMark } from './brand'
import { StatusEditor, UserStatus } from './status'
export type Data = Record<string, string>
export function Action({
  label,
  run,
  children,
  primary = false,
}: {
  label: string
  run: (data: Data) => Promise<unknown>
  children?: ReactNode
  primary?: boolean
}) {
  const [busy, b] = useState(false),
    [error, e] = useState(''),
    [note, n] = useState('')
  return (
    <form
      className="stack"
      onSubmit={async (ev) => {
        ev.preventDefault()
        const data = Object.fromEntries(new FormData(ev.currentTarget)) as Data
        b(true)
        e('')
        n('')
        try {
          const result = await run(data)
          if (typeof result === 'string') n(result)
        } catch (err) {
          e((err as Error).message)
        } finally {
          b(false)
        }
      }}
    >
      {children}
      {error && <p role="alert">{error}</p>}
      {note && <p role="status">{note}</p>}
      <button className={primary ? 'primary' : 'secondary'} disabled={busy}>
        {busy ? 'Working…' : label}
        {primary && <ArrowRight />}
      </button>
    </form>
  )
}
export function Field({
  label,
  name,
  type = 'text',
  value,
  optional = false,
}: {
  label: string
  name: string
  type?: string
  value?: string
  optional?: boolean
}) {
  return (
    <label>
      {label}
      {type === 'area' ? (
        <textarea name={name} defaultValue={value} required={!optional} rows={3} />
      ) : (
        <input
          name={name}
          type={type}
          defaultValue={value}
          autoComplete="off"
          required={!optional}
        />
      )}
    </label>
  )
}
function PasswordField({
  label,
  name,
  autoComplete,
  describedBy,
  invalid,
  onChange,
}: {
  label: string
  name: 'password' | 'confirm' | 'current'
  autoComplete: 'current-password' | 'new-password'
  describedBy?: string
  invalid?: boolean
  onChange?: ChangeEventHandler<HTMLInputElement>
}) {
  const id = useId()
  const [visible, setVisible] = useState(false)
  const action =
    (visible ? 'Hide ' : 'Show ') +
    (name === 'confirm' ? 'password confirmation' : label.toLowerCase())
  return (
    <div className="password-field">
      <label htmlFor={id}>{label}</label>
      <div className="password-control">
        <input
          id={id}
          name={name}
          type={visible ? 'text' : 'password'}
          autoComplete={autoComplete}
          autoCapitalize="none"
          spellCheck={false}
          required
          aria-describedby={describedBy}
          aria-invalid={invalid}
          onChange={onChange}
        />
        <button
          type="button"
          aria-label={action}
          title={action}
          aria-controls={id}
          onMouseDown={(event) => event.preventDefault()}
          onClick={() => setVisible((shown) => !shown)}
        >
          {visible ? <EyeOff aria-hidden="true" /> : <Eye aria-hidden="true" />}
        </button>
      </div>
    </div>
  )
}

export const current = (
  <PasswordField name="current" label="Current password" autoComplete="current-password" />
)

function passwordChecks(value: string) {
  const length = Array.from(value).length
  const rules = [
    { label: 'At least 8 characters', met: length >= 8 },
    { label: 'At least one lowercase letter', met: /\p{Ll}/u.test(value) },
    { label: 'At least one uppercase letter', met: /\p{Lu}/u.test(value) },
    { label: 'At least one number', met: /\p{Nd}/u.test(value) },
    { label: 'At least one symbol (such as !, @ or #)', met: /[\p{P}\p{S}]/u.test(value) },
  ]
  return { rules, tooLong: length > 128 }
}

function NewPasswordFields() {
  const id = useId()
  const matchId = useId()
  const [matches, setMatches] = useState<boolean>()
  const [{ rules, tooLong }, setChecks] = useState(() => passwordChecks(''))

  function checkMatch(input: HTMLInputElement) {
    const fields = input.form!.elements
    const password = fields.namedItem('password') as HTMLInputElement
    const confirm = fields.namedItem('confirm') as HTMLInputElement
    const match = confirm.value ? password.value === confirm.value : undefined
    confirm.setCustomValidity(match === false ? 'Passwords do not match.' : '')
    setMatches(match)
  }

  return (
    <>
      <div className="new-password">
        <PasswordField
          label="Password"
          name="password"
          autoComplete="new-password"
          describedBy={id}
          onChange={({ currentTarget }) => {
            const checks = passwordChecks(currentTarget.value)
            const missing = checks.rules.find((rule) => !rule.met)
            currentTarget.setCustomValidity(
              checks.tooLong ? 'Maximum 128 characters.' : (missing?.label ?? ''),
            )
            setChecks(checks)
            checkMatch(currentTarget)
          }}
        />
        <div className="password-checks" id={id} aria-live="polite">
          <ul>
            {rules.map(({ label, met }) => (
              <li key={label} className={met ? 'met' : undefined}>
                {met ? (
                  <CircleCheck role="img" aria-label="Met" />
                ) : (
                  <Circle role="img" aria-label="Not met" />
                )}
                <span>{label}</span>
              </li>
            ))}
          </ul>
          <p className={tooLong ? 'over-limit' : undefined}>
            Maximum 128 characters. Spaces do not count as symbols.
          </p>
        </div>
      </div>
      <div>
        <PasswordField
          name="confirm"
          label="Confirm password"
          autoComplete="new-password"
          describedBy={matchId}
          invalid={matches === false}
          onChange={({ currentTarget }) => checkMatch(currentTarget)}
        />
        <div
          id={matchId}
          className="password-match"
          data-match={matches}
          aria-live="polite"
          aria-atomic="true"
        >
          {matches === true && (
            <>
              <CircleCheck aria-hidden="true" />
              Passwords match
            </>
          )}
          {matches === false && (
            <>
              <CircleX aria-hidden="true" />
              Passwords do not match
            </>
          )}
        </div>
      </div>
    </>
  )
}
export function Verification({ purpose }: { purpose: string }) {
  const [status, show] = useState(''),
    [busy, setBusy] = useState(false)
  return (
    <>
      <Field
        name="email"
        label={['Recovery', 'Email'].includes(purpose) ? 'New email' : 'Email'}
        type="email"
      />
      <button
        type="button"
        className="secondary"
        disabled={busy}
        onClick={async (e) => {
          const form = e.currentTarget.form!
          const data = new FormData(form)
          const email = data.get('email'),
            current = data.get('current')
          setBusy(true)
          try {
            await call('auth/code', { email, current, purpose })
            show('Check your inbox. Eligible addresses receive a code valid for 15 minutes.')
          } catch (err) {
            show((err as Error).message)
          } finally {
            setBusy(false)
          }
        }}
      >
        <Mail />
        {busy ? 'Sending…' : 'Send verification code'}
      </button>
      {status && <p role="status">{status}</p>}
      <Field name="code" label="Verification code" />
    </>
  )
}
function deviceName(ua: string) {
  const browser = ['Edg', 'Firefox', 'Chrome', 'Safari'].find((b) => ua.includes(b))
  const os = ['Android', 'iPhone', 'iPad', 'Windows', 'Mac', 'Linux'].find((x) => ua.includes(x))
  return (browser === 'Edg' ? 'Edge' : (browser ?? 'Browser')) + ' · ' + (os ?? 'Other')
}
function Devices({ items, choose }: { items: Device[]; choose: (id: string) => Promise<void> }) {
  const [error, setError] = useState('')
  return (
    <>
      {items.map((d) => (
        <button
          type="button"
          className="row"
          key={d.id}
          onClick={async () => {
            if (!confirm('End access on this device?')) return
            try {
              await choose(d.id)
            } catch (e) {
              setError((e as Error).message)
            }
          }}
        >
          <Monitor />
          <span>
            {deviceName(d.label)} {d.present ? '· Current' : ''}
            <small>{when(d.last_used)}</small>
          </span>
          <LogOut />
        </button>
      ))}
      {error && <p role="alert">{error}</p>}
    </>
  )
}
export function Access({ info, refresh }: { info: Info; refresh: () => void }) {
  const [page, set] = useState('Sign in'),
    [note, show] = useState(''),
    [devices, list] = useState<Device[]>([])
  function change(p: string) {
    set(p)
    show('')
    list([])
  }
  const login = page === 'Sign in'
  async function submit(d: Data) {
    if (login) {
      const result = await call<{ devices?: Device[] }>('auth/login', d)
      if (result.devices) {
        list(result.devices)
        return
      }
      cleanDrafts()
      refresh()
    } else {
      await call('auth/' + page.toLowerCase(), d)
      change('Sign in')
      show(
        page === 'Register'
          ? 'Account verified. Sign in to start messaging.'
          : 'Account updated. Sign in again.',
      )
    }
  }
  return (
    <div className="access">
      <div className="welcome">
        <div className="brand">
          <RelayMark className="mark" />
          Relay
        </div>
        <div className="connection-art" aria-hidden="true">
          <div className="art-orbit art-orbit-one" />
          <div className="art-orbit art-orbit-two" />
          <div className="art-orbit art-orbit-three" />
          <div className="art-core">
            <RelayMark />
          </div>
          <span className="art-node node-one">J</span>
          <span className="art-node node-two">M</span>
          <span className="art-node node-three">
            <UsersRound />
          </span>
          <div className="art-note note-one">
            <MessageCircle />
            <span>
              A little hello.<small>A whole lot of connection.</small>
            </span>
          </div>
          <div className="art-note note-two">
            <span className="note-dot" />
            <span>Good company. Great conversations.</span>
          </div>
          <span className="art-caption">Closer, even from here.</span>
        </div>
        <div className="promise">
          <span className="eyebrow">Your people. Your space.</span>
          <h1>
            Stay in the
            <br />
            <span>conversation.</span>
          </h1>
          <p>
            For the quick hellos and the long catch-ups.
            <br />
            Bring your people a little closer.
          </p>
          <div className="welcome-tags">
            <span>
              <MessageCircle />
              Direct messages
            </span>
            <span>
              <UsersRound />
              Public &amp; private groups
            </span>
          </div>
        </div>
      </div>
      <div className="entry">
        <div className="entry-overline">
          <span className="entry-symbol">
            <RelayMark />
          </span>{' '}
          A space to connect <ArrowUpRight />
        </div>
        <h2>
          {login
            ? 'Welcome back'
            : page === 'Register'
              ? 'Create your account'
              : page === 'Reset'
                ? 'Reset password'
                : 'Restore account'}
        </h2>
        <p>
          {note ||
            (login
              ? 'Your conversations are right where you left them.'
              : page === 'Register'
                ? 'Use the email address on your invitation.'
                : page === 'Restore'
                  ? 'Recover a deactivated account within 30 days.'
                  : 'Request a code to choose a new password.')}
        </p>
        <Action
          key={page}
          label={
            login
              ? page
              : page === 'Register'
                ? 'Create account'
                : page === 'Reset'
                  ? 'Reset password'
                  : 'Restore account'
          }
          primary
          run={submit}
        >
          {login ? (
            <>
              <Field name="login" label="Username or email" />
              <PasswordField name="password" label="Password" autoComplete="current-password" />
            </>
          ) : (
            <>
              <Verification purpose={page} />
              {page === 'Register' && (
                <>
                  <Field name="name" label="Display name" />
                  <Field name="handle" label="Username" />
                  <label className="check">
                    <input type="checkbox" required value="yes" name="adult" />I am at least 18
                    years old
                  </label>
                </>
              )}
              {page !== 'Restore' && <NewPasswordFields />}
            </>
          )}
          {devices.length > 0 && (
            <>
              <p>Five devices are active. Select one to sign out before continuing.</p>
              <Devices
                items={devices}
                choose={async (id) => {
                  const form = document.querySelector<HTMLFormElement>('.entry form')!
                  await submit({ ...(Object.fromEntries(new FormData(form)) as Data), replace: id })
                }}
              />
              <button type="button" onClick={() => list([])}>
                Cancel
              </button>
            </>
          )}
        </Action>
        <div className="links">
          {login ? (
            <>
              <button onClick={() => change('Register')}>Join with invite</button>
              <button onClick={() => change('Reset')}>Forgot password?</button>
              <button onClick={() => change('Restore')}>Restore account</button>
            </>
          ) : (
            <button onClick={() => change('Sign in')}>Back to sign in</button>
          )}
        </div>
        {info.local && (
          <div className="local">
            <ShieldCheck />
            <p>
              Local testing · Join with alex@relay.test, maya@relay.test or owner@relay.test. Check{' '}
              <a href="http://127.0.0.1:4314" target="_blank" rel="noreferrer">
                test mail
              </a>{' '}
              for codes. Use fictional details only.
            </p>
          </div>
        )}
        <small>Lost email access? Contact {info.support}</small>
      </div>
    </div>
  )
}

export function Settings({
  user,
  refresh,
  initialPage,
}: {
  user: Self
  refresh: () => Promise<void>
  initialPage: string
}) {
  const [items, list] = useState<Device[]>([])
  const load = () => call<Device[]>('account/devices').then(list)
  useEffect(() => {
    void load().catch(() => {})
  }, [])
  const [page, set] = useState(initialPage)
  return (
    <>
      <div className="account-summary">
        <Avatar name={user.display_name} image={user.avatar} />
        <div>
          <strong>
            {user.display_name}
            <UserStatus status={user.status} />
          </strong>
          <p>@{user.handle}</p>
        </div>
        <span className="account-badge">Personal account</span>
      </div>
      <div className="tabs">
        {['Profile', 'Devices', 'Security', 'Delete'].map((x) => (
          <button key={x} className={x === page ? 'selected' : ''} onClick={() => set(x)}>
            {x}
          </button>
        ))}
      </div>
      {page === 'Profile' && (
        <>
          <StatusEditor status={user.status} refresh={refresh} />
          <Action
            label="Save profile"
            primary
            run={async (data) => {
              await call('account/profile', data)
              refresh()
              return 'Profile saved.'
            }}
          >
            <Field name="name" label="Display name" value={user.display_name} />
            <Field name="bio" label="Bio" type="area" value={user.bio} optional />
          </Action>
          <Action
            label="Upload picture"
            run={async () => {
              const input = document.querySelector<HTMLInputElement>('#picture')!
              const form = new FormData()
              form.append('file', input.files![0])
              await call('account/picture', form)
              refresh()
              return 'Picture updated.'
            }}
          >
            <label>
              Profile picture · JPEG or PNG, up to 1 MB
              <input required id="picture" type="file" accept="image/png,image/jpeg" />
            </label>
          </Action>
          <p>
            @{user.handle} · {user.email}
          </p>
          {user.reviewer && (
            <Action
              label="Send invitation"
              run={async (d) => {
                await call('account/invite', d)
                return 'Invitation sent.'
              }}
            >
              <Field name="email" label="Invite another adult" type="email" />
            </Action>
          )}
        </>
      )}
      {page === 'Devices' && (
        <>
          <p>Select a device to end that session.</p>
          <Devices
            items={items}
            choose={async (id) => {
              await call('account/revoke', { id })
              refresh()
              await load()
            }}
          />
          <Action
            label="Sign out everywhere"
            run={async () => {
              if (confirm('Sign out on every device?')) {
                await call('account/revoke', { id: 'all' })
                refresh()
              }
            }}
          />
        </>
      )}
      {page === 'Security' && (
        <>
          <Action
            label="Change password and sign out"
            run={async (d) => {
              await call('account/password', d)
              refresh()
            }}
          >
            {current}
            <NewPasswordFields />
          </Action>
          <Action
            label="Change email"
            run={async (d) => {
              await call('account/email', d)
              refresh()
              return 'Email updated.'
            }}
          >
            {current}
            <Verification purpose="Email" />
          </Action>
        </>
      )}
      {page === 'Delete' && (
        <Action
          label="Deactivate account"
          run={async (d) => {
            const result = await call<{ expires: number }>('account/delete', d)
            cleanDrafts()
            alert('Restore your account before ' + when(result.expires))
            refresh()
          }}
        >
          <p>
            Transfer or close groups you own first. All devices will sign out. After 30 days your
            personal details are removed. Retained messages may remain under Deleted User.
          </p>
          {current}
          <label className="check">
            <input required type="checkbox" />I understand the recovery window
          </label>
        </Action>
      )}
      <button onClick={() => void logout()}>
        <LogOut />
        Sign out
      </button>
    </>
  )
}
