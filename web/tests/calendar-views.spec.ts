import { expect, test, type Page } from '@playwright/test'

test.use({ channel: process.env.RELAY_BROWSER || 'chrome', timezoneId: 'Asia/Kuala_Lumpur' })

test('Calendar formats local days without UTC date shifts', async ({ page }) => {
  await page.goto('/src/calendar-model.ts')
  const values = await page.evaluate(async () => {
    const model = await import(location.href)
    const day = new Date('2028-02-28T16:15:00Z')
    return [model.zone, model.dateKey(day), model.timeLabel(day.getTime())]
  })
  expect(values).toEqual(['Asia/Kuala_Lumpur', '2028-02-29', expect.stringMatching(/(12|00):15/)])
})

const calendar = (page: Page) => page.getByRole('dialog', { name: 'Calendar', exact: true })
const at = (time: string) => Date.parse('2028-02-29T' + time + ':00+08:00')
const events = ['meeting', 'activity', 'leave', 'holiday'].map((kind, i) => ({
  id: 'event-' + i,
  kind,
  title: ['Design review', 'Sketch session', 'Personal leave', 'Festival'][i],
  description: '',
  location: 'Online',
  start: at('10:00') - i * 86400000,
  end: at('11:30') - i * 86400000,
  alertMinutes: 0,
  organizer: i === 3 ? '' : 'alex',
  participants: [],
}))

async function openCalendar(page: Page, schedule = events) {
  await page.clock.setFixedTime(new Date(at('08:30')))
  const requests: URL[] = []
  const inbox = {
    self: { handle: 'alex', display_name: 'Alex Morgan', email: 'alex@relay.test' },
    topic: 'calendar-test',
    invitationCount: 3,
    invites: [],
    threads: [
      { peer: 'maya', title: 'Maya Chen' },
      { peer: 'eli', title: 'Eli Parker' },
    ].map((thread) => ({ ...thread, state: 'connected', seen: 0, unread: 0, messages: [] })),
  }
  await page.route('**/events/**', (route) => route.abort())
  await page.route('**/api/**', async (route) => {
    const url = new URL(route.request().url())
    requests.push(url)
    const from = url.searchParams.get('from') ?? ''
    const to = url.searchParams.get('to') ?? ''
    if (url.pathname === '/api/calendar') {
      const epoch = (day: string) => Date.parse(day + 'T00:00:00+08:00')
      await route.fulfill({
        json: schedule.filter((e) => e.end > epoch(from) && e.start < epoch(to)),
      })
    } else if (url.pathname === '/api/calendar/availability') {
      const busy =
        url.searchParams.get('date') === '2028-02-29' && url.searchParams.get('peer') === 'maya'
      await route.fulfill({ json: busy ? [{ start: at('09:00'), end: at('11:30') }] : [] })
    } else if (url.pathname === '/api/inbox') await route.fulfill({ json: inbox })
    else if (url.pathname === '/api/auth/info') await route.fulfill({ json: { local: false } })
    else await route.fulfill({ json: [] })
  })
  await page.goto('/')
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  await expect(calendar(page)).toBeVisible()
  return requests
}

test('Meetings update at the start and end and support in-person attendance', async ({ page }) => {
  await openCalendar(page)
  const meeting = {
    ...events[0],
    location: 'Cedar',
    participants: [{ handle: 'alex', display_name: 'Alex Morgan', response: 'accepted' }],
  }
  await page.route('**/api/calendar/meetings', (route) => route.fulfill({ json: [meeting] }))
  await page.route('**/api/calendar/meetings/event-0/join', (route) =>
    route.fulfill({ json: { session: 'room' } }),
  )
  await page.clock.install({ time: new Date(at('09:59') + 30_000) })
  await calendar(page).getByRole('button', { name: 'Close calendar' }).click()
  await page.getByRole('navigation').getByRole('button', { name: 'Meetings', exact: true }).click()
  const list = page.getByRole('dialog', { name: 'Meetings', exact: true })
  const join = list.getByRole('button', { name: 'Join' })
  await expect(list.getByText('Design review')).toBeVisible()
  await expect(list.getByText('In under 1 min')).toBeVisible()
  await expect(join).toHaveCount(0)
  await list.getByText('Design review').click()
  const details = page.getByRole('dialog', { name: 'Event details' })
  await expect(details.getByText('Cedar')).toBeVisible()
  await details.getByRole('button', { name: 'Close' }).click()
  await page.clock.fastForward(61000)
  await expect(list.getByText('In progress')).toBeVisible()
  await join.click()
  const room = page.getByRole('dialog', { name: 'Meeting room' })
  await expect(room.getByText('Cedar')).toBeVisible()
  await expect(room.getByText('Alex Morgan (you)')).toBeVisible()
  await expect(room.getByRole('button', { name: 'Unmute' })).toHaveCount(0)
  await page.clock.fastForward(90 * 60000)
  await expect(room).toHaveCount(0)
  await expect(list.getByText('No upcoming meetings')).toBeVisible()
  await list.getByRole('button', { name: 'Close meetings' }).click()
  await expect(page.getByRole('navigation')).toBeVisible()
})

test('Personal calendar shows every event kind and switches month, week and day', async ({
  page,
}, info) => {
  const requests = await openCalendar(page)
  const view = calendar(page)
  await expect(view.getByRole('button', { name: 'Month', exact: true })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  for (const event of events)
    await expect(view.getByText(event.title, { exact: true })).toBeVisible()
  const month = requests.find((r) => r.pathname === '/api/calendar')!
  expect(month.searchParams.get('zone')).toBe('Asia/Kuala_Lumpur')
  expect(month.searchParams.get('from')! <= '2028-02-01').toBe(true)
  expect(month.searchParams.get('to')! >= '2028-03-01').toBe(true)
  const titles = await view
    .locator('.cal-month .cal-entries strong')
    .evaluateAll((nodes) =>
      nodes.filter((n) => n.scrollWidth > n.clientWidth).map((n) => n.textContent),
    )
  expect(titles).toEqual([])
  await page.screenshot({ animations: 'disabled', path: info.outputPath('month.png') })
  await view.getByRole('button', { name: 'Next month' }).click()
  await expect(view).toContainText('March 2028')
  await view.getByRole('button', { name: 'Today' }).click()
  await view.getByRole('button', { name: 'Week', exact: true }).click()
  await expect(view.getByText('Design review', { exact: true })).toBeVisible()
  await expect(view).not.toContainText('Festival')
  await page.screenshot({ animations: 'disabled', path: info.outputPath('week.png') })
  await view.getByRole('button', { name: 'Day', exact: true }).click()
  await expect(view.getByText('Design review', { exact: true })).toBeVisible()
  await expect(view).not.toContainText('Sketch session')
  await view.getByRole('button', { name: 'Previous day' }).click()
  await expect(view).toContainText('Sketch session')
  await view.getByRole('button', { name: 'Close calendar' }).click()
  await expect(view).toHaveCount(0)
})

test('Contact availability only shows busy intervals on the requested date', async ({
  page,
}, info) => {
  const requests = await openCalendar(page)
  const view = calendar(page)
  await expect(view).toContainText('Design review')
  await view.getByRole('searchbox', { name: 'Search contacts' }).fill('may')
  await expect(view.getByRole('button', { name: /Eli Parker/ })).toHaveCount(0)
  await view.getByRole('button', { name: 'View availability for Maya Chen' }).click()
  await expect(view.getByRole('region', { name: 'Alex Morgan' })).toContainText('Design review')
  await expect(view.getByRole('region', { name: 'Maya Chen' })).not.toContainText('Design review')
  await expect(view.getByRole('button', { name: 'Month', exact: true })).toHaveCount(0)
  await expect(view.getByRole('button', { name: 'Week', exact: true })).toHaveCount(0)
  await expect(view.getByText('Busy', { exact: true })).toBeVisible()
  await expect(view).toContainText('9:00')
  await expect(view).toContainText('11:30')
  await page.screenshot({ animations: 'disabled', path: info.outputPath('availability.png') })
  await view.getByLabel('Choose date').fill('2029-04-16')
  await expect(view).toContainText('No busy times')
  const url = requests.filter((r) => r.pathname.endsWith('/availability')).at(-1)!
  expect(Object.fromEntries(url.searchParams)).toMatchObject({
    peer: 'maya',
    date: '2029-04-16',
    zone: 'Asia/Kuala_Lumpur',
  })
  await view.getByRole('button', { name: 'My calendar', exact: true }).click()
  await expect(view.getByRole('button', { name: 'Month', exact: true })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
})

test('A narrow calendar keeps controls in view and dates open their agenda', async ({
  page,
}, info) => {
  await page.setViewportSize({ width: 320, height: 680 })
  await page.emulateMedia({ colorScheme: 'dark' })
  await openCalendar(page)
  const view = calendar(page)
  await expect(view.getByRole('button', { name: 'New event' })).toBeVisible()
  await expect(view.getByRole('button', { name: 'Invitations' })).toBeVisible()
  await expect(view.getByRole('button', { name: 'Meetings', exact: true })).toHaveCount(0)
  for (const width of [375, 390, 461]) {
    await page.setViewportSize({ width, height: 680 })
    expect(await view.locator('.cal-top').evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(
      true,
    )
  }
  await page.setViewportSize({ width: 320, height: 680 })
  const card = view.getByRole('button', { name: /Design review/ })
  await expect(card).toHaveAccessibleName(/Design review · 10:00/)
  expect((await card.locator('strong').boundingBox())!.width).toBeGreaterThan(25)
  await page.screenshot({ animations: 'disabled', path: info.outputPath('compact.png') })
  expect(await view.locator('.cal-brand').evaluate((el) => el.clientHeight)).toBeLessThan(30)
  expect(await view.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  await view.getByRole('button', { name: /February 29, 2028/ }).click()
  const agenda = page.getByRole('dialog', { name: /February 29, 2028/ })
  await expect(agenda).toContainText('Design review')
  await expect(agenda).toContainText('10:00 – 11:30')
  await agenda.getByRole('button', { name: 'View timeline' }).click()
  await expect(view.getByRole('button', { name: 'Day', exact: true })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  await expect(view.getByText('Design review', { exact: true })).toBeVisible()
  await view.getByRole('button', { name: 'Calendars', exact: true }).click()
  await view.getByRole('button', { name: 'View availability for Maya Chen' }).click()
  await expect(view.getByText('Busy', { exact: true })).toBeVisible()
  await page.screenshot({ animations: 'disabled', path: info.outputPath('compact-contact.png') })
})

test('Past days remain viewable without offering event creation', async ({ page }) => {
  await openCalendar(page)
  const view = calendar(page)
  await view.getByRole('button', { name: /February 28, 2028/ }).click()
  const agenda = page.getByRole('dialog', { name: /February 28, 2028/ })
  await expect(agenda.getByText('Sketch session')).toBeVisible()
  await expect(agenda.getByRole('button', { name: 'New event' })).toBeDisabled()
  await agenda.getByRole('button', { name: 'View timeline' }).click()
  await expect(view.getByRole('button', { name: 'New event' })).toBeDisabled()
  const yesterday = view.getByRole('button', { name: 'Create event on 2028-02-28 at 09:00' })
  await expect(yesterday).toBeDisabled()
  await view.getByRole('button', { name: 'Week', exact: true }).click()
  await expect(yesterday).toBeDisabled()
  await expect(
    view.getByRole('button', { name: 'Create event on 2028-02-29 at 07:00' }),
  ).toBeEnabled()
  await view.getByRole('button', { name: 'View availability for Maya Chen' }).click()
  await view.getByLabel('Choose date').fill('2028-02-28')
  await expect(view.getByRole('button', { name: 'Select 09:30' })).toBeDisabled()
  await expect(view.getByText('Choose today or a later date to plan a meeting.')).toBeVisible()
})

test('Day and week time slots open an editable meeting on the chosen date', async ({ page }) => {
  await openCalendar(page)
  const view = calendar(page)
  const editor = page.getByRole('dialog', { name: 'New event' })
  await view.getByRole('button', { name: 'Week', exact: true }).click()
  await view.getByRole('button', { name: 'Create event on 2028-03-01 at 14:30' }).click()
  await expect(editor.getByLabel('Date', { exact: true })).toHaveValue('2028-03-01')
  await expect(editor.getByLabel('Start time')).toHaveValue('14:30')
  await expect(editor.getByLabel('End time')).toHaveValue('15:30')
  await editor.getByRole('button', { name: 'Close event editor' }).click()
  await view.getByRole('button', { name: 'Day', exact: true }).click()
  await view.getByRole('button', { name: 'Create event on 2028-02-29 at 23:30' }).press('Enter')
  await expect(editor.getByLabel('Start time')).toHaveValue('23:30')
  await expect(editor.getByLabel('End time')).toHaveValue('23:59')
})

test.describe('Phone calendar', () => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } })
  test('Month cards open details and overlapping events have separate tap targets', async ({
    page,
  }, info) => {
    const second = { ...events[1], start: at('10:30'), end: at('11:00') }
    const holiday = { ...events[3], start: at('00:00') - 86400000, end: at('00:00') }
    await openCalendar(page, [events[0], second, holiday, events[2]])
    const view = calendar(page)
    const card = view.getByRole('button', { name: /Design review/ })
    await expect(card.getByText('10:00')).toBeHidden()
    const title = card.locator('strong')
    await expect(title).toHaveCSS('text-overflow', 'ellipsis')
    await expect(title).toHaveCSS('white-space', 'nowrap')
    expect(await title.evaluate((el) => el.scrollWidth > el.clientWidth)).toBe(true)
    await expect(view.getByRole('button', { name: /Festival · All day/ })).toBeVisible()
    await page.screenshot({ path: info.outputPath('month-cards.png'), animations: 'disabled' })
    await card.tap()
    await expect(page.getByRole('dialog', { name: 'Event details' })).toContainText('Design review')
    await page.keyboard.press('Escape')
    await view.getByRole('button', { name: 'Day', exact: true }).tap()
    const other = view.getByRole('button', { name: /Sketch session/ })
    await expect(other).toBeVisible()
    const a = (await card.boundingBox())!
    const b = (await other.boundingBox())!
    expect(a.x + a.width).toBeLessThanOrEqual(b.x + 1)
    await other.tap()
    await expect(page.getByRole('dialog', { name: 'Event details' })).toContainText(
      'Sketch session',
    )
  })
  test('A busy date opens a scrollable agenda and preserves the list after viewing details', async ({
    page,
  }, info) => {
    const schedule = Array.from({ length: 15 }, (_, index) => ({
      ...events[0],
      id: 'session-' + index,
      title: 'Session ' + (index + 1),
      start: at('07:00') + index * 3600000,
      end: at('07:30') + index * 3600000,
    }))
    await openCalendar(page, [...schedule.reverse(), events[1]])
    const view = calendar(page)
    await expect(view.getByRole('button', { name: '+13 more' })).toBeVisible()
    await view.getByRole('button', { name: /February 29, 2028/ }).tap()
    const agenda = page.getByRole('dialog', { name: /February 29, 2028/ })
    const list = agenda.getByRole('list')
    await expect(list.getByRole('listitem')).toHaveCount(15)
    await expect(list.getByRole('listitem').first()).toContainText('Session 1')
    expect(await list.evaluate((el) => el.scrollHeight > el.clientHeight)).toBe(true)
    await page.screenshot({ path: info.outputPath('agenda.png'), animations: 'disabled' })
    await list.getByRole('button', { name: /Session 15/ }).tap()
    await expect(page.getByRole('dialog', { name: 'Event details' })).toContainText('Session 15')
    await page.keyboard.press('Escape')
    await expect(agenda).toBeVisible()
    await expect(list.getByRole('listitem').last()).toBeInViewport()
    await agenda.getByRole('button', { name: 'Close agenda' }).tap()
    await expect(agenda).toHaveCount(0)
    await view.getByRole('button', { name: '+13 more' }).tap()
    await expect(agenda).toContainText('15 events')
  })
  test('Tap to compare availability, then create with the selected guest and time', async ({
    page,
  }, info) => {
    await openCalendar(page)
    const view = calendar(page)
    await view.getByRole('button', { name: 'Calendars', exact: true }).tap()
    await view.getByRole('button', { name: /View availability for Maya/ }).tap()
    await view.getByRole('button', { name: 'Select 09:30' }).tap()
    await expect(view.getByRole('status')).toContainText('Conflict')
    await view.getByRole('button', { name: 'Select 12:00' }).tap()
    await expect(view.getByRole('status')).toContainText('No conflicts')
    await page.screenshot({ path: info.outputPath('comparison.png') })
    await view.getByRole('button', { name: 'Create', exact: true }).tap()
    const editor = page.getByRole('dialog', { name: 'New event' })
    await expect(editor.getByLabel('Start time')).toHaveValue('12:00')
    await expect(editor.getByLabel('End time')).toHaveValue('13:00')
    await expect(editor.getByRole('button', { name: 'Remove @maya' })).toBeVisible()
  })
})

test('Busy six-week month keeps spillovers, full days and the overflow agenda accessible', async ({
  page,
}, info) => {
  const holiday = {
    ...events[3],
    title: 'Public holiday',
    start: at('00:00'),
    end: at('00:00') + 86400000,
  }
  const schedule = [holiday, events[0], { ...events[1], start: at('11:30'), end: at('12:00') }]
  await openCalendar(page, schedule)
  const view = calendar(page)
  await expect(view.getByRole('button', { name: /Public holiday/ })).toHaveAttribute(
    'title',
    /All day/,
  )
  await expect(view.getByRole('button', { name: /Public holiday/ })).not.toContainText('12:00 AM')
  await view.getByRole('button', { name: '+1 more' }).click()
  const agenda = page.getByRole('dialog', { name: /February 29, 2028/ })
  await expect(agenda.getByText('Sketch session', { exact: true })).toBeVisible()
  await agenda.getByRole('button', { name: 'View timeline' }).click()
  await view.getByRole('button', { name: 'Next day' }).click()
  await expect(view.getByRole('button', { name: /Public holiday/ })).toHaveCount(0)
  await view.getByRole('button', { name: 'Month', exact: true }).click()
  await view.getByRole('button', { name: 'Next month' }).click()
  await expect(view.getByRole('button', { name: /April 30, 2028/ })).toBeVisible()
  await view.getByRole('button', { name: 'Next month' }).click()
  await view.getByRole('button', { name: 'Next month' }).click()
  await view.getByRole('button', { name: 'Next month' }).click()
  await expect(view.getByRole('button', { name: /August 6, 2028/ })).toBeVisible()
  await page.screenshot({ animations: 'disabled', path: info.outputPath('six-weeks.png') })
})

test('An open event reflects remote updates and closes after cancellation', async ({ page }) => {
  const schedule = [{ ...events[0] }]
  await openCalendar(page, schedule)
  await calendar(page)
    .getByRole('button', { name: /Design review/ })
    .click()
  const details = page.getByRole('dialog', { name: 'Event details' })
  await expect(details).toContainText('Design review')
  schedule[0].description = 'Bring sketches'
  await page.evaluate(() => window.dispatchEvent(new Event('focus')))
  await expect(details).toContainText('Bring sketches')
  schedule.length = 0
  await page.evaluate(() => window.dispatchEvent(new Event('focus')))
  await expect(details).toHaveCount(0)
  await expect(calendar(page)).not.toContainText('Design review')
})

test('Unavailable contact data never looks like free time and retry keeps the chosen day', async ({
  page,
}) => {
  await openCalendar(page)
  const view = calendar(page)
  await expect(view).toContainText('Design review')
  await page.route(
    '**/api/calendar/availability?**',
    (route) =>
      route.fulfill({
        status: 503,
        json: { error: 'Availability temporarily unavailable' },
      }),
    { times: 1 },
  )
  await view.getByRole('button', { name: 'View availability for Maya Chen' }).click()
  await expect(view.getByRole('alert')).toContainText('temporarily unavailable')
  await expect(view).not.toContainText('Design review')
  await expect(view).not.toContainText('No busy times')
  await view.getByRole('button', { name: 'Retry' }).click()
  await expect(view.getByText('Busy', { exact: true })).toBeVisible()
  await expect(view.getByLabel('Choose date')).toHaveValue('2028-02-29')
})
