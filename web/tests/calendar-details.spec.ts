import { expect, test, type Page } from '@playwright/test'
import type { CalendarEvent } from '../src/calendar-model'

const self = { handle: 'ava', display_name: 'Ava Tan' }
const maya = { handle: 'maya', display_name: 'Maya Chen' }

async function setup(page: Page) {
  const start = new Date(2028, 1, 18, 10, 30).getTime()
  await page.clock.setFixedTime(new Date(start - 5 * 60_000))
  const invitation: CalendarEvent = {
    id: 'review',
    kind: 'meeting',
    title: 'Design review',
    description: 'Bring your notes',
    location: 'Room Five',
    organizer: maya.handle,
    start,
    end: start + 3600_000,
    alertMinutes: 15,
    participants: [
      { ...maya, response: 'accepted' },
      { ...self, response: 'pending' },
    ],
  }
  const owned: CalendarEvent = {
    ...invitation,
    id: 'planning',
    title: 'Planning session',
    organizer: self.handle,
    participants: [{ ...self, response: 'accepted' }],
  }
  const posts: string[] = []
  const inbox = {
    self,
    topic: 'test',
    threads: [
      {
        peer: maya.handle,
        title: maya.display_name,
        state: 'connected',
        messages: [],
        unread: 0,
        seen: 0,
      },
    ],
    invites: [],
    invitationCount: 1,
    meetingWindows: [
      { id: 'planning', start, end: owned.end },
      { id: 'daily', start: start - 3600000, end: start + 60000 },
    ],
    calendarAlerts: [{ id: 'planning', title: 'Planning session', start }],
  }
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname
    if (path === '/api/calendar/meetings') {
      const past = new URL(route.request().url()).searchParams.get('history') === 'true'
      return route.fulfill({
        json: past
          ? [
              {
                ...owned,
                id: 'past',
                title: 'Previous review',
                start: start - 86400000,
                end: start - 82800000,
              },
            ]
          : [owned, ...(invitation.participants[1].response === 'accepted' ? [invitation] : [])],
      })
    }
    if (path === '/api/calendar/availability')
      return route.fulfill({ json: [{ start, end: start + 3600_000 }] })
    if (path === '/api/calendar')
      return route.fulfill({ json: posts.includes('cancel') ? [] : [owned] })
    if (path === '/api/calendar/invitations') {
      const visible = ['ignored', 'pending'].includes(invitation.participants[1].response)
      return route.fulfill({ json: visible ? [invitation] : [] })
    }
    if (path === '/api/calendar/events/review/respond' && route.request().method() === 'POST') {
      const { response } = route.request().postDataJSON()
      posts.push(response)
      invitation.participants[1].response = response
      inbox.invitationCount = 0
    }
    if (path === '/api/calendar/events/planning/cancel' && route.request().method() === 'POST')
      posts.push('cancel')
    await route.fulfill({ json: path === '/api/inbox' ? inbox : {} })
  })
  await page.route('**/events/test', (route) => route.abort())
  await page.goto('/')
  return posts
}

test('Compact navigation shows pending invitations and lets users dismiss reminders', async ({
  page,
}, info) => {
  await page.setViewportSize({ width: 320, height: 680 })
  await setup(page)
  const nav = page.getByRole('navigation')
  const meetings = nav.getByRole('button', { name: 'Meetings', exact: true })
  await expect(meetings).toContainText('1')
  await expect(meetings.locator('.meeting-dot')).toBeVisible()
  await expect(meetings.locator('.meeting-bell')).toBeVisible()
  expect(await nav.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  const reminder = page.getByRole('status').filter({ hasText: 'Planning session' })
  await expect(reminder).toBeVisible()
  await page.getByTitle('Conversation details').click({ trial: true })
  await page.screenshot({ path: info.outputPath('compact-nav.png') })
  await reminder.getByRole('button', { name: 'Dismiss reminder for Planning session' }).click()
  await expect(meetings.locator('.meeting-bell')).toHaveCount(0)
  await expect(reminder).toHaveCount(0)
  await page.reload()
  await expect(nav).toBeVisible()
  await expect(reminder).toHaveCount(0)
  await page.getByTitle('Contacts').click()
  const button = page.getByRole('button', { name: 'View availability for Maya Chen' })
  await expect(button).toBeVisible()
  const contacts = page.getByRole('dialog', { name: 'Contacts' })
  expect(await contacts.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  const message = contacts.getByRole('button', { name: 'Message', exact: true })
  expect(await button.evaluate((el) => el.offsetTop)).toBe(
    await message.evaluate((el) => el.offsetTop),
  )
  await page.screenshot({ path: info.outputPath('compact-contacts.png') })
  await button.click()
  const calendar = page.getByRole('dialog', { name: 'Calendar', exact: true })
  await expect(calendar.getByText('Busy', { exact: true })).toBeVisible()
  await expect(calendar.getByRole('button', { name: 'Month', exact: true })).toHaveCount(0)
})

test('Standalone Meetings shows personal history, invitations, countdowns and live indicators', async ({
  page,
}, info) => {
  await setup(page)
  const nav = page.getByRole('navigation')
  const button = nav.getByRole('button', { name: 'Meetings', exact: true })
  await expect(button).toHaveAccessibleDescription(
    /Meeting in progress.*Starting at.*1 pending invitation/,
  )
  for (const width of [320, 375, 390, 768, 920, 1024, 1366]) {
    await page.setViewportSize({ width, height: 780 })
    expect(
      await nav.locator('.primary-links').evaluate((el) => el.scrollWidth <= el.clientWidth),
    ).toBe(true)
    await expect(button).toBeInViewport()
  }
  await page.screenshot({ animations: 'disabled', path: info.outputPath('meetings-nav.png') })
  await button.click()
  const list = page.getByRole('dialog', { name: 'Meetings', exact: true })
  await expect(list.getByText('In 5 min')).toBeVisible()
  await list.getByRole('button', { name: 'History' }).click()
  await expect(list.getByText('Previous review')).toBeVisible()
  await expect(list.getByText('Planning session')).toHaveCount(0)
  await expect(list.getByRole('button', { name: 'Join' })).toHaveCount(0)
  await list.getByText('Previous review').click()
  const details = page.getByRole('dialog', { name: 'Event details' })
  await expect(details).toBeVisible()
  await expect(details.getByRole('button', { name: 'Cancel event' })).toHaveCount(0)
  await details.getByRole('button', { name: 'Close' }).click()
  await list.getByRole('button', { name: 'Upcoming' }).click()
  const invites = list.getByRole('button', { name: 'Invitations' })
  await expect(invites).toContainText('1')
  await invites.click()
  await page.getByRole('button', { name: 'Accept', exact: true }).click()
  await expect(page.getByText('No meeting invitations.')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(invites).not.toContainText('1')
  await expect(list.getByText('Design review')).toBeVisible()
  await list.getByRole('button', { name: 'Close meetings' }).click()
  await expect(button.locator('em')).toHaveCount(0)
})

test('Invitations include meeting details and participants and allow accepting after ignoring', async ({
  page,
}, info) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await page.emulateMedia({ colorScheme: 'dark' })
  const posts = await setup(page)
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  const open = page.getByRole('button', { name: 'Invitations', exact: true })
  await open.click()
  const dialog = page.getByRole('dialog', { name: 'Meeting invitations' })
  await expect(dialog).toContainText('Design review')
  for (const detail of ['Bring your notes', 'Room Five', '10:30', '11:30', '15 minutes', '2028'])
    await expect(dialog).toContainText(detail)
  const people = dialog.getByRole('list', { name: 'Participants' })
  await expect(people).toContainText('Maya Chen')
  await expect(people).toContainText('Ava Tan')
  await expect(people.locator('.avatar')).toHaveCount(2)
  await expect(dialog.getByRole('button', { name: 'Cancel event' })).toHaveCount(0)
  expect(await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  await page.screenshot({ path: info.outputPath('invitation.png') })
  await dialog.getByRole('button', { name: 'Ignore', exact: true }).click()
  await expect(dialog).toContainText('Ignored')
  await page.keyboard.press('Escape')
  await open.click()
  await dialog.getByRole('button', { name: 'Accept', exact: true }).click()
  await expect(dialog).not.toContainText('Design review')
  expect(posts).toEqual(['ignored', 'accepted'])
})

test('Reject removes an invitation and does not cancel a meeting', async ({ page }) => {
  const posts = await setup(page)
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  await page.getByRole('button', { name: 'Invitations', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: 'Meeting invitations' })
  await dialog.getByRole('button', { name: 'Reject', exact: true }).click()
  await expect(dialog).not.toContainText('Design review')
  expect(posts).toEqual(['rejected'])
})

test('An incoming message stays unread until the calendar is closed', async ({ page }) => {
  await setup(page)
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  const calendar = page.getByRole('dialog', { name: 'Calendar', exact: true })
  await expect(calendar).toBeVisible()
  let reads = 0
  await page.route('**/api/threads/maya/read/1', (route) => {
    reads++
    return route.fulfill({ json: {} })
  })
  await page.route('**/api/inbox', (route) =>
    route.fulfill({
      json: {
        self,
        invites: [],
        topic: 'test',
        threads: [
          {
            peer: maya.handle,
            title: maya.display_name,
            state: 'connected',
            unread: reads ? 0 : 1,
            seen: reads ? 1 : 0,
            messages: [
              {
                id: 1,
                name: maya.display_name,
                author: maya.handle,
                time: Date.now(),
                body: 'New message',
                requestId: 'new',
                attachments: [],
              },
            ],
          },
        ],
      },
    }),
  )
  await page.evaluate(() => window.dispatchEvent(new Event('focus')))
  await expect(page.locator('article').filter({ hasText: 'New message' })).toBeAttached()
  await expect(calendar.getByRole('status').filter({ hasText: 'Planning session' })).toHaveCount(0)
  expect(reads).toBe(0)
  await calendar.getByRole('button', { name: 'Close calendar' }).click()
  await expect.poll(() => reads).toBe(1)
})

test('Only a confirmed organizer cancellation removes an event', async ({ page }) => {
  const posts = await setup(page)
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  await page.getByTitle(/^Planning session · /).click()
  const dialog = page.getByRole('dialog', { name: 'Event details' })
  const cancel = dialog.getByRole('button', { name: 'Cancel event' })
  await expect(cancel).toBeVisible()
  await cancel.click()
  await dialog.getByRole('button', { name: 'Keep event' }).click()
  expect(posts).toHaveLength(0)
  await cancel.click()
  await dialog.getByRole('button', { name: 'Confirm cancellation' }).click()
  await expect(dialog).toHaveCount(0)
  expect(posts).toEqual(['cancel'])
})

test('Reminders remain accessible while viewing the calendar', async ({ page }) => {
  await setup(page)
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  const calendar = page.getByRole('dialog', { name: 'Calendar', exact: true })
  const dismiss = calendar.getByRole('button', { name: 'Dismiss reminder for Planning session' })
  await expect(dismiss).toBeVisible()
  await dismiss.click()
  await calendar.getByRole('button', { name: 'Close calendar' }).click()
  await expect(page.getByRole('status').filter({ hasText: 'Planning session' })).toHaveCount(0)
})

test('Public holidays show the inclusive dates and cannot be cancelled', async ({ page }) => {
  await setup(page)
  const holiday: CalendarEvent = {
    id: 'holiday',
    kind: 'holiday',
    title: 'Spring Festival',
    organizer: '',
    participants: [],
    start: new Date(2028, 1, 18).getTime(),
    end: new Date(2028, 1, 20).getTime(),
    location: '',
    description: '',
    alertMinutes: 0,
  }
  await page.route('**/api/calendar?*', (route) => route.fulfill({ json: [holiday] }))
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  await page.getByText('Spring Festival', { exact: true }).first().click()
  const dialog = page.getByRole('dialog', { name: 'Event details' })
  await expect(dialog).toContainText('All day')
  await expect(dialog).toContainText('19')
  await expect(dialog).not.toContainText('Feb 20')
  await expect(dialog.getByRole('button', { name: 'Cancel event' })).toHaveCount(0)
})
