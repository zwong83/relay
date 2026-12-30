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
type Publisher =
  | { status: 'unconfigured' }
  | {
      id: string
      status: 'pending' | 'ready'
      host: string
      port: number
      tls: boolean
      virtualHost: string
      username: string
      exchange: string
      routingKey: string
    }
type Application = {
  id: string
  name: string
  enabled?: boolean
  rabbitmq?: Publisher
  maintainers: Person[]
  channels: Channel[]
  templates: Template[]
}

function PublisherAccess({
  publisher,
  password,
  issue,
}: {
  publisher: Publisher
  password?: string
  issue: () => void
}) {
  const [reveal, setReveal] = useState(false)
  const [copied, setCopied] = useState(false)
  useEffect(() => {
    setCopied(false)
    setReveal(false)
  }, [password])
  if (publisher.status === 'unconfigured')
    return (
      <>
        <strong>RabbitMQ</strong>
        <p>Set up a dedicated publisher for this existing application.</p>
        <button onClick={issue}>Set up RabbitMQ</button>
      </>
    )
  return (
    <>
      <div className="nt-line">
        <strong>RabbitMQ</strong>
        <small role="status">{publisher.status === 'ready' ? 'Ready' : 'Setting up…'}</small>
      </div>
      {publisher.status === 'pending' && (
        <p>
          Relay will retry automatically if the broker is unavailable. Wait for Ready before
          publishing.
        </p>
      )}
      {password && (
        <>
          <label>
            Save this password now. It won’t be shown again.
            <input
              aria-label="RabbitMQ password"
              type={reveal ? 'text' : 'password'}
              readOnly
              value={password}
              onFocus={(e) => e.target.select()}
            />
          </label>
          <div className="nt-line">
            <button onClick={() => setReveal(!reveal)}>{reveal ? 'Hide' : 'Show'} password</button>
            <button
              onClick={async () => {
                try {
                  await navigator.clipboard.writeText(password)
                  setCopied(true)
                } catch {
                  setReveal(true)
                }
              }}
            >
              <Copy />
              {copied ? 'Copied' : 'Copy password'}
            </button>
          </div>
        </>
      )}
      <dl className="nt-publisher">
        {Object.entries({
          'Application ID': publisher.id,
          Broker: (publisher.tls ? 'amqps://' : 'amqp://') + publisher.host + ':' + publisher.port,
          'Virtual host': publisher.virtualHost,
          Username: publisher.username,
          Exchange: publisher.exchange,
          'Routing key': publisher.routingKey,
        }).map(([label, value]) => (
          <div key={label}>
            <dt>{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
      </dl>
      <button onClick={issue}>
        <KeyRound />
        Rotate RabbitMQ password
      </button>
    </>
  )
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
    recipientId: 'USERNAME',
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
          Replace USERNAME with an active Relay username. For a batch, replace recipientId with
          recipientIds and an array of up to 100 usernames. Use a unique event ID per request.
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
    recipientId: 'USERNAME',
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
              Replace USERNAME with an active Relay username. For a batch, replace recipientId with
              recipientIds and an array of up to 100 usernames. Use a unique event ID per request.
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
        Maintainers can edit channels and templates. Only reviewers manage maintainers and API
        tokens.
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
  const [credential, setCredential] = useState<{ id: string; password: string }>()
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
    'Maintainers',
    ...(reviewer ? ['Access'] : []),
  ]
  function load(application?: Application, channel?: Channel) {
    setAppId(application?.id ?? '')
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
    setCredential(undefined)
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
  useEffect(() => {
    if (tab !== 'Access' || app?.rabbitmq?.status !== 'pending') return
    let active = true
    const timer = setInterval(async () => {
      try {
        const items = await call<Application[]>('notification-studio')
        const updated = items.find((a) => a.id === appId)
        if (active && updated?.rabbitmq?.status === 'ready')
          setApps((current) => current?.map((a) => (a.id === appId ? updated : a)))
      } catch {
        // A transient failure will be retried on the next refresh.
      }
    }, 3000)
    return () => {
      active = false
      clearInterval(timer)
    }
  }, [tab, appId, app?.rabbitmq?.status, credential])
  async function configure(action: 'create' | 'issue' | 'revoke' | 'issue-rabbit') {
    if (
      action === 'issue-rabbit' &&
      app?.rabbitmq?.status !== 'unconfigured' &&
      !confirm(
        'Rotate the password and disconnect existing RabbitMQ publishers for this application?',
      )
    )
      return
    if (
      (action === 'revoke' || (action === 'issue' && app?.enabled)) &&
      !confirm('The current token will stop working immediately. Continue?')
    )
      return
    await run(async () => {
      const result = await call<{ id: string; token: string; rabbitPassword?: string }>(
        'notification-studio/application',
        action === 'create' ? { action, name: appName } : { action, appId },
      )
      if (action !== 'issue-rabbit') setToken(result.token)
      if (result.rabbitPassword) setCredential({ id: result.id, password: result.rabbitPassword })
      const items = await reload()
      if (action === 'create') {
        load(items.find((a) => a.id === result.id))
        setAppName('')
        if (result.rabbitPassword) setTab('Access')
      } else if (action !== 'issue-rabbit')
        setNotice(action === 'issue' ? 'Token issued' : 'Token revoked')
    })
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
      if (latest?.id === appId && ['Maintainers', 'Access'].includes(tab)) setTab(tab)
      if (latest?.id !== appId) {
        setToken('')
        setCredential(undefined)
      }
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
            {!['Maintainers', 'Access'].includes(tab) && (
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
      {app && tab === 'Maintainers' ? (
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
              <p>Relay generates a permanent application ID from the name and a unique number.</p>
              <button
                className="nt-primary"
                disabled={!appName.trim()}
                onClick={() => configure('create')}
              >
                <Plus />
                Create application
              </button>
            </>
          )}
          {app && reviewer && (
            <>
              {app.rabbitmq && (
                <PublisherAccess
                  key={app.id}
                  publisher={app.rabbitmq}
                  password={credential?.id === app.id ? credential.password : undefined}
                  issue={() => configure('issue-rabbit')}
                />
              )}
              {!app.rabbitmq && (
                <p>
                  Application ID <code>{app.id}</code>
                </p>
              )}
              <strong>HTTP API token</strong>
              <p>
                This server-side token can manage channels and send notifications to any active
                Relay user.
              </p>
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
