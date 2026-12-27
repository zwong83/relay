import { useEffect, useState } from 'react'
import {
  Activity,
  Ban,
  ChevronDown,
  CircleCheck,
  CircleX,
  Clock,
  EyeOff,
  Flag,
  ImageOff,
  MailWarning,
  MessageSquareWarning,
  ShieldAlert,
  TriangleAlert,
  UserRoundX,
} from 'lucide-react'
import { Dropdown, type Choice } from './dropdown'
import { call, logout, when, type Info, type Self } from './api'
import { Action, Field, Verification, current, type Data } from './account'
type Ticket = {
  owner?: string
  ref: string
  kind: string
  target: string
  category: string
  severity: string
  reporter: string
  evidence: string
  outcome: string
  stage: string
  opened: number
  due_at: number
  responded?: number
  audit: { actor: string; activity: string; at_ms: number }[]
}
const categories: Choice[] = [
  { title: 'Spam', hint: 'Unwanted or repetitive messages', Icon: MailWarning },
  { title: 'Harassment', hint: 'Bullying or targeted abuse', Icon: MessageSquareWarning },
  { title: 'Impersonation', hint: 'Pretending to be someone else', Icon: UserRoundX },
  { title: 'Fraud or scams', hint: 'Attempts to trick or defraud you', Icon: ShieldAlert },
  { title: 'Inappropriate content', hint: 'Offensive or disturbing material', Icon: ImageOff },
  { title: 'Threats', hint: 'Threats of harm or violence', Icon: TriangleAlert },
  {
    title: 'Privacy violations',
    hint: 'Sharing personal information without consent',
    Icon: EyeOff,
  },
  { title: 'Other misconduct', hint: 'Something else you want to report', Icon: Flag },
].map((category) => ({ ...category, value: category.title }))

function decisions(kind: string): Choice[] {
  const options = [
    { value: 'dismiss', title: 'Dismiss', hint: 'Take no further action', Icon: CircleX },
  ]
  if (kind === 'Report') {
    options.push(
      {
        value: 'temporary',
        title: 'Suspend temporarily',
        hint: 'Restrict access until the expiry below',
        Icon: Clock,
      },
      {
        value: 'permanent',
        title: 'Suspend permanently',
        hint: 'Restrict access without an expiry',
        Icon: Ban,
      },
    )
  } else {
    options.push({
      value: 'approve',
      title: 'Approve ' + kind,
      hint: 'Grant the request after review',
      Icon: CircleCheck,
    })
  }
  return options
}

export function Help({
  user,
  info,
  start = 'Report',
  target = '',
  restricted = false,
}: {
  user: Self
  info: Info
  start?: string
  target?: string
  restricted?: boolean
}) {
  const [kind, set] = useState(start),
    [tickets, list] = useState<Ticket[]>([])
  const [error, fail] = useState('')
  const load = () =>
    call<Ticket[]>('support')
      .then(list)
      .catch((e) => fail(e.message))
  useEffect(() => {
    void load()
  }, [])
  const options = restricted
    ? ['Appeal', 'My cases']
    : ['Report', 'Privacy', 'Recovery', 'My cases']
  if (start === 'Succession') options.unshift(start)
  return (
    <>
      <div className="tabs">
        {options.map((x) => (
          <button key={x} className={kind === x ? 'selected' : ''} onClick={() => set(x)}>
            {x}
          </button>
        ))}
      </div>
      {kind === 'My cases' ? (
        <>
          <button onClick={load}>Refresh cases</button>
          {error && <p role="alert">{error}</p>}
          {!tickets.length && <p>No requests yet.</p>}
          {tickets.map((t) => (
            <div key={t.ref} className="case">
              <strong>
                {t.kind} · {t.stage}
              </strong>
              <p>
                {t.ref} · {when(t.opened)}
              </p>
              <p>{t.outcome}</p>
            </div>
          ))}
        </>
      ) : (
        <Action
          key={kind}
          label={'Submit ' + kind.toLowerCase()}
          primary
          run={async (d) => {
            const result = await call<{ ref: string; severity: string }>('support', {
              ...d,
              kind,
              target: kind === 'Appeal' ? user.sanction : kind === 'Succession' ? target : d.target,
            })
            await load()
            return (
              'Received · ' +
              result.ref +
              (result.severity === 'Critical'
                ? ' · Critical escalation requested. If you face immediate danger, contact local emergency services.'
                : '')
            )
          }}
        >
          {kind === 'Report' && (
            <>
              <Field
                label="Username to report"
                name="target"
                value={target.startsWith('g-') ? '' : target}
              />
              <Dropdown label="Category" name="category" options={categories} defaultValue="Spam" />
              <label className="check">
                <input type="checkbox" name="urgent" value="yes" />
                Immediate safety or account compromise
              </label>
            </>
          )}
          {kind === 'Recovery' && (
            <>
              <p>
                Request manual review for lost email access. Verify control of this session and your
                new address.
              </p>
              {current}
              <Verification purpose="Recovery" />
            </>
          )}
          {kind === 'Privacy' && (
            <>
              <p>
                For a message deletion request, include the message ID shown in the conversation.
              </p>
              {current}
            </>
          )}
          {kind === 'Succession' && (
            <label className="check">
              <input name="consent" type="checkbox" required value="yes" />I agree to take ownership
              if approved
            </label>
          )}
          <Field name="evidence" label="Details for the assigned reviewer" type="area" />
          <small>Do not include passwords or verification codes.</small>
        </Action>
      )}
      <p>If this form fails, contact {info.support} for support, privacy requests or appeals.</p>
    </>
  )
}

export function Restricted({ user, info }: { user: Self; info: Info }) {
  return (
    <div className="restricted">
      <h2>Account suspended</h2>
      <p>
        {user.reason} · {user.sanction}
      </p>
      <p>
        {user.suspended_until > 8640000000000000
          ? 'Permanent restriction'
          : 'Ends ' + when(user.suspended_until)}
      </p>
      <Help user={user} info={info} start="Appeal" restricted />
      <button onClick={logout}>Sign out</button>
    </div>
  )
}

export function Review() {
  const [metrics, setMetrics] = useState<{
    operations: Record<string, { success: number; failures: number; p95: string }>
    cohort: { eligible: number; activated: number }
    direct: { threads: number; replied: number }
    start: number
    end: number
    overdue: number
  }>()
  const [queue, list] = useState<Ticket[]>([]),
    [ticket, open] = useState<Ticket>(),
    [error, fail] = useState('')
  const load = () =>
    call<Ticket[]>('support/queue')
      .then(list)
      .catch((e) => fail(e.message))
  useEffect(() => {
    void load()
  }, [])
  async function inspect(t: Ticket) {
    try {
      if (t.stage === 'Submitted') await call('support/' + t.ref, { action: 'claim' })
      open(await call<Ticket>('support/' + t.ref))
      await load()
    } catch (e) {
      fail((e as Error).message)
    }
  }
  async function decide(d: Data) {
    if (!ticket) return
    if (!d.action) throw new Error('Choose a decision before recording it.')
    const until = d.expiry ? String(Date.parse(d.expiry)) : undefined
    await call('support/' + ticket.ref, { ...d, until })
    open(undefined)
    await load()
  }
  if (!ticket)
    return (
      <>
        <details
          className="disclosure"
          onToggle={(e) => {
            if (e.currentTarget.open)
              void call<NonNullable<typeof metrics>>('operations')
                .then(setMetrics)
                .catch((e) => fail(e.message))
          }}
        >
          <summary>
            <Activity aria-hidden="true" />
            Service activity
            <ChevronDown aria-hidden="true" />
          </summary>
          {metrics && (
            <>
              <p>Server timing since restart · p95 upper bounds</p>
              {Object.entries(metrics.operations).map(([name, m]) => (
                <p key={name}>
                  {name} · {m.success} successful · {m.failures} failed · {m.p95}
                </p>
              ))}
              <p>Overdue first responses · {metrics.overdue}</p>
              <p>
                {when(metrics.start)} – {when(metrics.end)}
              </p>
              <p>
                Direct activation ·{' '}
                {metrics.cohort.eligible
                  ? metrics.cohort.activated + ' / ' + metrics.cohort.eligible
                  : 'No data'}
              </p>
              <p>
                Reciprocal conversations ·{' '}
                {metrics.direct.threads
                  ? metrics.direct.replied + ' / ' + metrics.direct.threads
                  : 'No data'}
              </p>
            </>
          )}
        </details>
        <p>
          Review reports, appeals, and support cases. Claim a case to see its submitted evidence.
          All access is recorded.
        </p>
        <button onClick={load}>Refresh queue</button>
        {error && <p role="alert">{error}</p>}
        {!queue.length && <p>No cases assigned or waiting.</p>}
        {queue.map((t) => (
          <button className="case" key={t.ref} onClick={() => inspect(t)}>
            <strong>
              {t.severity} · {t.kind}
            </strong>
            <p>
              {t.stage} · {t.ref}
            </p>
            <small>{t.responded ? 'Response ' + when(t.responded) : 'Due ' + when(t.due_at)}</small>
          </button>
        ))}
      </>
    )
  const t = ticket
  return (
    <>
      <button onClick={() => open(undefined)}>← Queue</button>
      <h3>
        {t.kind} · {t.category || t.severity}
      </h3>
      <p>
        {t.ref} · {t.stage}
      </p>
      <p>
        Submitted by @{t.reporter} · Subject {t.target}
      </p>
      <div className="case">{t.evidence}</div>
      {t.stage === 'Under Review' && t.owner && (
        <Action
          label={'Contact owner @' + t.owner}
          run={async () => {
            await call('support/' + t.ref, { action: 'contact-owner' })
            await inspect(t)
            return 'Outreach recorded. Resolve disputes before any approval.'
          }}
        />
      )}
      {t.stage === 'Under Review' ? (
        <Action label="Record decision" primary run={decide}>
          <Dropdown
            label="Action"
            name="action"
            options={decisions(t.kind)}
            placeholder="Choose a decision"
          />
          {t.kind === 'Report' && (
            <Field
              name="expiry"
              label="Temporary expiry · local time"
              type="datetime-local"
              optional
            />
          )}
          {t.kind === 'Succession' && (
            <Field name="owner" label="Owner contacted · username" optional />
          )}
          {t.kind === 'Privacy' && (
            <Field
              name="message"
              label="Only for approved erasure · author’s message ID"
              optional
            />
          )}
          {['Privacy', 'Recovery', 'Succession'].includes(t.kind) && (
            <label className="check">
              <input name="verified" type="checkbox" value="yes" />
              Verified evidence, completed required outreach and confirmed no outstanding dispute
            </label>
          )}
          <Field name="outcome" label="Outcome sent to requester" type="area" />
        </Action>
      ) : (
        <>
          <p>{t.outcome}</p>
          {t.stage !== 'Closed' && (
            <Action label="Close case" run={() => decide({ action: 'close' })} />
          )}
        </>
      )}
      <h4>Review history</h4>
      {t.audit.map((a, i) => (
        <p key={i}>
          {when(a.at_ms)} · {a.actor} · {a.activity}
        </p>
      ))}
    </>
  )
}
