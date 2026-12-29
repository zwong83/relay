import { useEffect, useState } from 'react'
import { Check, Copy, KeyRound, Plus, RefreshCw, Save, UserPlus, UsersRound } from 'lucide-react'
import { call, type Profile as Person } from './api'
import { Avatar } from './brand'
import { Builder, Picture, single } from './notification-builder'
import {
  NotificationCard,
  StandardNotification,
  type StandardCard,
  type Layout,
} from './notifications'

type Profile = { name: string; description: string; avatar: string }
type Channel = Profile & { id: string; revision: number }
type Template = { id: string; name: string; channel: string; layout: Layout }
type Application = {
  id: string
  name: string
  enabled?: boolean
  sampleRecipient?: string
  maintainers: Person[]
  channels: Channel[]
  templates: Template[]
}
const starter: Layout = {
  rowGap: 6,
  rows: [
    single({ type: 'heading', text: '{{title}}' }),
    single({ type: 'text', text: '{{summary}}' }),
    {
      gap: 12,
      columns: [
        { span: 6, component: { type: 'field', label: 'Assigned to', text: '{{owner}}' } },
        {
          span: 6,
          component: { type: 'badge', text: '{{status}}', variant: 'success', align: 'right' },
        },
      ],
    },
  ],
}
const samples: Record<string, string> = {
  title: 'Release ready',
  summary: 'The latest build passed all checks.',
  owner: 'Alex',
  status: 'Ready',
  date: '29 Dec 2026',
}
const variable = /\{\{([A-Za-z][\w.]{0,63})}}/g

function StandardExample({
  app,
  profile,
  channelId,
}: {
  app: Application
  profile: Profile
  channelId?: string
}) {
  const [copied, setCopied] = useState(false)
  const [copyError, setCopyError] = useState(false)
  const example: Omit<StandardCard, 'kind'> = {
    title: 'New issue assigned',
    description: 'Fix the email verification issue',
    fields: [
      { label: 'Issue', value: 'DEV-1024' },
      { label: 'Assigned by', value: 'Alex Wong' },
      { label: 'Priority', value: 'High' },
    ],
    status: { text: 'In progress', variant: 'warning' },
    progress: 65,
    footer: 'Engineering · Sprint 12',
  }
  const payload = {
    channelId: channelId || 'CHANNEL_ID',
    recipientId: app.sampleRecipient || 'USERNAME',
    eventId: 'DEV-1024-assigned-001',
    ...example,
  }
  const body = JSON.stringify(payload, null, 2)
  async function copyBody() {
    try {
      await navigator.clipboard.writeText(body)
      setCopyError(false)
      setCopied(true)
    } catch {
      setCopyError(true)
      setCopied(false)
    }
  }
  return (
    <div className="nt-work nt-example">
      <div className="nt-canvas">
        <div className="nt-line">
          <Avatar name={profile.name || app.name} image={profile.avatar} />
          <div>
            <strong>{profile.name || app.name}</strong>
            <p>{profile.description}</p>
          </div>
        </div>
        <StandardNotification card={{ kind: 'standard', ...example }} />
      </div>
      <div className="nt-inspector">
        <div className="nt-line">
          <strong>POST /api/v1/notifications</strong>
          <button onClick={copyBody}>
            {copied ? <Check /> : <Copy />}
            {copied ? 'Copied' : 'Copy JSON'}
          </button>
        </div>
        {copyError && <small role="alert">Select the JSON below to copy it manually.</small>}
        <p>
          Use the channel ID, an approved username, a unique event ID and a title. All other card
          details are optional.
        </p>
        {!channelId && <p role="status">Save the channel to get its ID.</p>}
        <pre>
          Authorization: Bearer &lt;application-token&gt;{'\n'}Content-Type: application/json
          {'\n\n'}
          {body}
        </pre>
      </div>
    </div>
  )
}

function Preview({
  app,
  profile,
  channelId,
  templateId,
  layout,
  api,
}: {
  app: Application
  profile: Profile
  channelId?: string
  templateId?: string
  layout: Layout
  api: boolean
}) {
  const [values, setValues] = useState<Record<string, string>>({})
  const keys = Array.from(
    new Set(Array.from(JSON.stringify(layout).matchAll(variable), (m) => m[1])),
  )
  const progress = layout.rows.flatMap((r) => r.columns.map((c) => c.component?.value))
  const data = Object.fromEntries(
    keys.map((k) => [
      k,
      values[k] ??
        (progress.includes('{{' + k + '}}')
          ? '75'
          : Object.hasOwn(samples, k)
            ? samples[k]
            : 'Sample'),
    ]),
  )
  const resolved = JSON.parse(JSON.stringify(layout), (_, v) =>
    typeof v === 'string' ? v.replace(variable, (_, k) => data[k]) : v,
  )
  const payload = {
    channelId: channelId || 'CHANNEL_ID',
    recipientId: app.sampleRecipient || 'USERNAME',
    eventId: 'release-001',
    templateId: templateId || 'TEMPLATE_ID',
    data,
  }
  return (
    <div className="nt-work">
      <div className="nt-canvas">
        {api ? (
          <>
            <strong>POST /api/v1/notifications</strong>
            <p>
              Send JSON with the Authorization header shown below. Use a unique event ID for each
              delivery.
            </p>
            <pre>
              Authorization: Bearer &lt;application-token&gt;{'\n'}Content-Type: application/json
              {'\n\n'}
              {JSON.stringify(payload, null, 2)}
            </pre>
            <details>
              <summary>Inline layout JSON</summary>
              <pre>{JSON.stringify(layout, null, 2)}</pre>
            </details>
          </>
        ) : (
          <>
            <div className="nt-line">
              <Avatar name={profile.name || app.name} image={profile.avatar} />
              <div>
                <strong>{profile.name}</strong>
                <p>{profile.description}</p>
              </div>
            </div>
            <NotificationCard layout={resolved} />
          </>
        )}
      </div>
      <div className="nt-inspector">
        <strong>Sample data</strong>
        {!keys.length && <p>Use {'{{name}}'} in your content to add a variable.</p>}
        {keys.map((k) => (
          <label key={k}>
            {k}
            <input
              value={data[k]}
              onChange={(e) => setValues({ ...values, [k]: e.target.value })}
            />
          </label>
        ))}
      </div>
    </div>
  )
}

function usernames(text: string) {
  return text
    .split(/[,\s]+/)
    .filter(Boolean)
    .map((s) => s.replace(/^@/, ''))
}

type RecipientPage = {
  recipients: Person[]
  total: number
  page: number
  pageSize: number
}

function recipientRange({ page, pageSize, total }: RecipientPage, query: string) {
  if (!total) return query.trim() ? 'No matching recipients' : 'No recipients yet'
  if (total === 1) return '1 recipient'
  if (total <= pageSize) return total + ' recipients'
  const start = (page - 1) * pageSize + 1
  const end = Math.min(page * pageSize, total)
  return `${start}–${end} of ${total} recipients`
}

type RecipientChange =
  | { action: 'add-recipient' | 'remove-recipient'; handle: string }
  | { action: 'add-recipients'; recipients: string[] }

function Recipients({
  app,
  update,
}: {
  app: Application
  update: (change: RecipientChange) => Promise<boolean>
}) {
  const [entry, setEntry] = useState('')
  const additions = [...new Set(usernames(entry))]
  const overLimit = additions.length > 100
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(1)
  const [result, setResult] = useState<RecipientPage>()
  const [error, setError] = useState('')
  // Edits and manual refreshes replace the application object. Ignore any older searches.
  useEffect(() => {
    let current = true
    setResult(undefined)
    setError('')
    const timer = setTimeout(
      async () => {
        const params = new URLSearchParams({ appId: app.id, q: query, page: String(page) })
        try {
          const data = await call<RecipientPage>('notification-studio/recipients?' + params)
          if (current) setResult(data)
        } catch (e) {
          if (current) setError((e as Error).message)
        }
      },
      query ? 220 : 0,
    )
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [app, query, page])
  return (
    <div className="nt-recipients">
      <div className="nt-form nt-team">
        <strong>
          <UsersRound />
          Recipients · {app.name}
        </strong>
        <p>
          Recipients can receive messages from all channels. Removing someone keeps their message
          history.
        </p>
        <form
          onSubmit={async (e) => {
            e.preventDefault()
            if (!additions.length || overLimit) return
            const saved = await update(
              additions.length === 1
                ? { action: 'add-recipient', handle: additions[0] }
                : { action: 'add-recipients', recipients: additions },
            )
            if (saved) setEntry('')
          }}
        >
          <label>
            Recipient usernames
            <input
              placeholder="@alex, @maya"
              autoComplete="off"
              value={entry}
              onChange={(e) => setEntry(e.target.value)}
            />
          </label>
          <button className="nt-primary" disabled={!additions.length || overLimit}>
            <UserPlus />
            {additions.length > 1 ? 'Add recipients' : 'Add recipient'}
          </button>
        </form>
        <small role={overLimit ? 'alert' : undefined}>Add up to 100 recipients per request.</small>
      </div>
      <div className="nt-form nt-directory">
        <label>
          Search recipients
          <input
            type="search"
            placeholder="Username or display name"
            maxLength={100}
            value={query}
            onChange={(e) => {
              setQuery(e.target.value)
              setPage(1)
            }}
          />
        </label>
        {error && <p role="alert">{error}</p>}
        {!error && !result && <small>Loading recipients…</small>}
        {result && (
          <div className="nt-line nt-pages">
            <small aria-live="polite">{recipientRange(result, query)}</small>
            {result.total > result.pageSize && (
              <>
                <button disabled={result.page === 1} onClick={() => setPage(result.page - 1)}>
                  Previous
                </button>
                <button
                  disabled={result.page * result.pageSize >= result.total}
                  onClick={() => setPage(result.page + 1)}
                >
                  Next
                </button>
              </>
            )}
          </div>
        )}
        {result && result.total > 0 && (
          <div className="nt-results">
            {result.recipients.map(({ handle, display_name }) => (
              <div key={handle} className="nt-person">
                <Avatar name={display_name} />
                <div>
                  <strong>{display_name}</strong>
                  <small>@{handle}</small>
                </div>
                <button
                  aria-label={'Remove @' + handle}
                  onClick={() => {
                    if (
                      confirm(
                        'Stop sending notifications from ' + app.name + ' to @' + handle + '?',
                      )
                    )
                      void update({ action: 'remove-recipient', handle })
                  }}
                >
                  Remove
                </button>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  )
}

function Maintainers({
  app,
  reviewer,
  me,
  update,
}: {
  app: Application
  reviewer: boolean
  me: string
  update: (action: 'add-maintainer' | 'remove-maintainer', handle: string) => Promise<boolean>
}) {
  const [username, setUsername] = useState('')
  const handle = username.trim().replace(/^@/, '')
  const alreadyAdded = app.maintainers.some((person) => person.handle === handle)
  return (
    <div className="nt-form nt-team">
      <strong>
        <UsersRound /> Maintainers · {app.name}
      </strong>
      <p>
        Maintainers can edit channels, templates and recipients in this application. Only reviewers
        manage maintainers and API tokens.
      </p>
      {reviewer && (
        <form
          onSubmit={async (e) => {
            e.preventDefault()
            if (handle && !alreadyAdded && (await update('add-maintainer', handle))) setUsername('')
          }}
        >
          <label>
            Relay username
            <input
              value={username}
              placeholder="@username"
              maxLength={31}
              autoComplete="off"
              onChange={(e) => setUsername(e.target.value)}
            />
          </label>
          <button className="nt-primary" disabled={!handle || alreadyAdded}>
            <UserPlus />
            Add maintainer
          </button>
        </form>
      )}
      {alreadyAdded && <small role="status">This person is already a maintainer.</small>}
      {!app.maintainers.length && <p>Only reviewers can manage this application.</p>}
      {app.maintainers.map((person) => (
        <div key={person.handle} className="nt-person">
          <Avatar name={person.display_name} image={person.avatar} />
          <div>
            <strong>
              {person.display_name}
              {person.handle === me ? ' (you)' : ''}
            </strong>
            <small>@{person.handle}</small>
          </div>
          {reviewer && (
            <button
              aria-label={'Remove @' + person.handle}
              onClick={() => {
                if (confirm('Remove @' + person.handle + ' as a maintainer of ' + app.name + '?'))
                  void update('remove-maintainer', person.handle)
              }}
            >
              Remove
            </button>
          )}
        </div>
      ))}
    </div>
  )
}

export function NotificationStudio({
  me,
  reviewer,
  assignments,
}: {
  me: string
  reviewer: boolean
  assignments: string[]
}) {
  const [apps, setApps] = useState<Application[]>()
  const [appId, setAppId] = useState('')
  const [channelId, setChannel] = useState<string>()
  const [revision, setRevision] = useState<number>()
  const [templateId, setTemplate] = useState<string>()
  const standard = templateId === undefined
  const [appName, setAppName] = useState('')
  const [audience, setAudience] = useState(me)
  const initialRecipients = [...new Set(usernames(audience))]
  const [token, setToken] = useState('')
  const [tab, setTab] = useState('Profile')
  const [profile, setProfile] = useState<Profile>({ name: '', description: '', avatar: '' })
  const [name, setName] = useState('')
  const [layout, setLayout] = useState(starter)
  const [busy, setBusy] = useState(false)
  const [dirty, setDirty] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const visibleApps = reviewer ? apps : apps?.filter((a) => assignments.includes(a.id))
  const app = visibleApps?.find((a) => a.id === appId)
  const tabs = [
    ...(standard ? [] : ['Design']),
    'Profile',
    ...(standard ? [] : ['Preview']),
    'API JSON',
    'Recipients',
    'Maintainers',
    ...(reviewer ? ['Access'] : []),
  ]
  function load(application?: Application, channel?: Channel) {
    setAppId(application?.id ?? '')
    setAudience(me)
    setChannel(channel?.id)
    setRevision(channel?.revision)
    setTemplate(undefined)
    setProfile({
      name: channel?.name || application?.name || '',
      description: channel?.description || '',
      avatar: channel?.avatar || '',
    })
    setName('Status update')
    setLayout(starter)
    setDirty(false)
    setError('')
    setNotice('')
    setTab('Profile')
  }
  function choose(a?: Application) {
    if (!mayDiscard()) return
    setToken('')
    load(a, a?.channels[0])
  }
  function mayDiscard() {
    return !dirty || confirm('Discard unsaved notification changes?')
  }
  async function run(fn: () => Promise<void>) {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await fn()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }
  async function reload() {
    const items = await call<Application[]>('notification-studio')
    setApps(items)
    return items
  }
  function start() {
    void run(async () => {
      choose((await reload())[0])
    })
  }
  useEffect(start, [])
  async function configure(action: 'create' | 'issue' | 'revoke') {
    if (
      (action === 'revoke' || (action === 'issue' && app?.enabled)) &&
      !confirm('The current token will stop working immediately. Continue?')
    )
      return
    await run(async () => {
      const result = await call<{ id: string; token: string }>('notification-studio/application', {
        appId,
        action,
        ...(action === 'create' ? { name: appName, recipients: initialRecipients } : {}),
      })
      setToken(result.token)
      const items = await reload()
      if (action === 'create') {
        load(items.find((a) => a.id === result.id))
        setAppName('')
      } else setNotice(action === 'issue' ? 'Token issued' : 'Token revoked')
    })
  }
  async function updateRecipients(change: RecipientChange) {
    if (!app) return false
    let succeeded = false
    await run(async () => {
      const { sampleRecipient, changed } = await call<{ sampleRecipient: string; changed: number }>(
        'notification-studio/application',
        { appId, ...change },
      )
      setApps((items) =>
        items?.map((item) => (item.id === appId ? { ...item, sampleRecipient } : item)),
      )
      if (change.action === 'remove-recipient') {
        setNotice('@' + change.handle + (changed ? ' removed' : ' was already removed'))
      } else if (!changed) {
        setNotice('Already on the recipient list')
      } else {
        setNotice(changed === 1 ? '1 recipient added' : changed + ' recipients added')
      }
      succeeded = true
    })
    return succeeded
  }
  async function updateTeam(action: 'add-maintainer' | 'remove-maintainer', handle: string) {
    let succeeded = false
    await run(async () => {
      await call('notification-studio/application', { appId, action, handle })
      await reload()
      setNotice(
        '@' +
          handle +
          (action === 'add-maintainer' ? ' added as a maintainer' : ' removed from maintainers'),
      )
      succeeded = true
    })
    return succeeded
  }
  function refreshStudio() {
    if (!mayDiscard()) return
    void run(async () => {
      const items = await reload()
      const latest = items.find((a) => a.id === appId) ?? items[0]
      const channel = latest?.channels.find((c) => c.id === channelId) ?? latest?.channels[0]
      const template = latest?.templates.find((t) => t.id === templateId)
      load(latest, channel)
      if (template) {
        setTemplate(template.id)
        setName(template.name)
        setLayout(template.layout)
      }
      if (latest?.id === appId && ['Maintainers', 'Recipients', 'Access'].includes(tab)) setTab(tab)
      if (latest?.id !== appId) setToken('')
      setNotice('Loaded latest changes')
    })
  }
  function save() {
    void run(async () => {
      const saved = await call<{ channelId: string; revision: number; templateId?: string }>(
        'notification-studio/save',
        {
          appId,
          channelId,
          revision,
          profile,
          ...(standard
            ? {}
            : { templateId: templateId || undefined, template: { name, ...layout } }),
        },
      )
      setChannel(saved.channelId)
      setRevision(saved.revision)
      setTemplate(saved.templateId)
      setDirty(false)
      await reload()
      setNotice(standard ? 'Channel saved' : 'Template saved')
      if (standard) setTab('API JSON')
    })
  }
  if (!apps)
    return error ? (
      <>
        <p role="alert">{error}</p>
        <button onClick={start}>Retry</button>
      </>
    ) : (
      <p role="status">Loading applications…</p>
    )
  if (!reviewer && !app)
    return (
      <div className="nt-form">
        <p role="alert">You no longer maintain this application.</p>
        <button onClick={refreshStudio}>Reload applications</button>
      </div>
    )
  return (
    <fieldset disabled={busy} data-dirty={dirty}>
      <div className="nt-toolbar">
        {!!visibleApps?.length && (
          <label>
            Application
            <select
              value={appId}
              onChange={(e) => choose(apps.find((a) => a.id === e.target.value))}
            >
              {visibleApps.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name}
                </option>
              ))}
              {reviewer && <option value="">+ New application</option>}
            </select>
          </label>
        )}
        {app && (
          <>
            <label>
              Channel
              <select
                value={channelId || ''}
                onChange={(e) => {
                  const c = app.channels.find((c) => c.id === e.target.value)
                  if (mayDiscard()) load(app, c)
                }}
              >
                {app.channels.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
                <option value="">+ New channel</option>
              </select>
            </label>
            <label>
              Format
              <select
                aria-label="Format"
                value={templateId ?? 'standard'}
                onChange={(e) => {
                  if (!standard) {
                    if (!mayDiscard()) return
                    load(
                      app,
                      app.channels.find((c) => c.id === channelId),
                    )
                  }
                  const id = e.target.value
                  const t = app.templates.find((t) => t.id === id)
                  setTemplate(id === 'standard' ? undefined : id)
                  setName(t?.name ?? 'Status update')
                  setLayout(t?.layout ?? starter)
                  setTab(id === 'standard' ? 'Profile' : 'Design')
                  setError('')
                  setNotice('')
                }}
              >
                <option value="standard">Standard card</option>
                {app.templates
                  .filter((t) => t.channel === channelId)
                  .map((t) => (
                    <option key={t.id} value={t.id}>
                      {t.name}
                    </option>
                  ))}
                <option value="">+ New template</option>
              </select>
            </label>
            {!['Maintainers', 'Recipients', 'Access'].includes(tab) && (
              <button
                className="nt-primary"
                disabled={(!standard && !name.trim()) || !profile.name.trim()}
                onClick={save}
              >
                <Save /> {standard ? 'Save channel' : 'Save template'}
              </button>
            )}
          </>
        )}
      </div>
      {app && (
        <div className="nt-tabs">
          {tabs.map((t) => (
            <button
              key={t}
              aria-pressed={tab === t}
              onClick={() => {
                setTab(t)
                setNotice('')
                setError('')
              }}
            >
              {t}
            </button>
          ))}
          <button
            className="nt-reload"
            title="Reload latest changes"
            aria-label="Reload latest changes"
            onClick={refreshStudio}
          >
            <RefreshCw />
          </button>
        </div>
      )}
      {error && <p role="alert">{error}</p>}
      {notice && (
        <div role="status" className="nt-line">
          <Check />
          {notice}
        </div>
      )}
      {app && tab === 'Recipients' ? (
        <Recipients key={app.id} app={app} update={updateRecipients} />
      ) : app && tab === 'Maintainers' ? (
        <Maintainers key={app.id} app={app} reviewer={reviewer} me={me} update={updateTeam} />
      ) : !app || tab === 'Access' ? (
        <div className="nt-form">
          {!app && (
            <>
              <strong>Create an application</strong>
              <label>
                Application name
                <input
                  maxLength={64}
                  placeholder="Release monitor"
                  value={appName}
                  onChange={(e) => setAppName(e.target.value)}
                />
              </label>
              <label>
                Recipient usernames
                <textarea rows={2} value={audience} onChange={(e) => setAudience(e.target.value)} />
              </label>
              <p>
                Enter up to 100 Relay usernames separated by commas. You can add more recipients
                after creation.
              </p>
              {initialRecipients.length > 100 && (
                <small role="alert">Add up to 100 recipients per request.</small>
              )}
              <button
                className="nt-primary"
                disabled={!appName.trim() || initialRecipients.length > 100}
                onClick={() => configure('create')}
              >
                <Plus />
                Create application
              </button>
            </>
          )}
          {app && reviewer && (
            <>
              <strong>API token</strong>
              <p>Use this server-side token to manage channels and send notifications.</p>
              <div className="nt-line">
                <button onClick={() => configure('issue')}>
                  <KeyRound />
                  {app.enabled ? 'Rotate token' : 'Issue token'}
                </button>
                {app.enabled && <button onClick={() => configure('revoke')}>Revoke token</button>}
              </div>
              {token && (
                <label>
                  Copy this token now. It will only be shown in this session.
                  <input
                    aria-label="Application token"
                    value={token}
                    readOnly
                    onFocus={(e) => e.target.select()}
                  />
                </label>
              )}
            </>
          )}
        </div>
      ) : (
        <>
          {!standard && (
            <div hidden={tab !== 'Design'}>
              <Builder
                key={[appId, channelId, templateId].join('/')}
                layout={layout}
                change={(v) => {
                  setLayout(v)
                  setDirty(true)
                  setNotice('')
                }}
              />
            </div>
          )}
          {tab === 'Profile' && (
            <div
              className="nt-form"
              onChange={() => {
                setDirty(true)
                setNotice('')
              }}
            >
              <div className="nt-line">
                <Avatar name={profile.name || app.name} image={profile.avatar} />
                <strong>Channel profile</strong>
              </div>
              <Picture
                title="Profile picture"
                change={(avatar) => setProfile({ ...profile, avatar })}
              />
              {profile.avatar && (
                <button
                  onClick={() => {
                    setProfile({ ...profile, avatar: '' })
                    setDirty(true)
                  }}
                >
                  Remove picture
                </button>
              )}
              <label>
                Channel name
                <input
                  maxLength={64}
                  value={profile.name}
                  onChange={(e) => setProfile({ ...profile, name: e.target.value })}
                />
              </label>
              <label>
                Description
                <textarea
                  maxLength={300}
                  value={profile.description}
                  onChange={(e) => setProfile({ ...profile, description: e.target.value })}
                />
              </label>
              <p>Profile changes apply to all notifications in this channel.</p>
              {!standard && (
                <label>
                  Template name
                  <input maxLength={64} value={name} onChange={(e) => setName(e.target.value)} />
                </label>
              )}
            </div>
          )}
          {standard && tab === 'API JSON' && (
            <StandardExample app={app} profile={profile} channelId={channelId} />
          )}
          {!standard && (tab === 'Preview' || tab === 'API JSON') && (
            <>
              {tab === 'API JSON' && (!templateId || dirty) && (
                <p>Save this template before sending it.</p>
              )}
              <Preview
                api={tab === 'API JSON'}
                app={app}
                profile={profile}
                channelId={channelId}
                templateId={templateId}
                layout={layout}
              />
            </>
          )}
        </>
      )}
    </fieldset>
  )
}
