import { expect, test, type Page } from '@playwright/test'
import type { EventDraft } from '../src/calendar-model'

test.use({ timezoneId: 'Asia/Kuala_Lumpur' })

async function openEditor(page: Page, fromContact = false) {
  const self = { handle: 'alex', display_name: 'Alex Morgan', email: 'alex@relay.test' }
  const threads = [
    { peer: 'maya', title: 'Maya Chen' },
    { peer: 'joey', title: 'Jo Walker' },
  ].map((person) => ({ ...person, state: 'connected', seen: 0, unread: 0, messages: [] }))
  const created: EventDraft[] = []
  const checks: { participants: string[]; start: number; end: number; zone: string }[] = []
  await page.route('**/events/**', (route) => route.abort())
  await page.route('**/api/**', async (route) => {
    const request = route.request()
    switch (new URL(request.url()).pathname) {
      case '/api/auth/info':
        return route.fulfill({ json: { local: false, support: 'support@relay.test' } })
      case '/api/inbox':
        return route.fulfill({ json: { self, threads, invites: [], topic: 'calendar-test' } })
      case '/api/calendar/conflicts':
        checks.push(request.postDataJSON())
        return route.fulfill({ json: checks.at(-1)!.participants.includes('maya') ? ['maya'] : [] })
      case '/api/calendar/events':
        created.push(request.postDataJSON())
        return route.fulfill({ json: { id: 'event' } })
      default:
        return route.fulfill({ json: [] })
    }
  })
  await page.goto('/')
  await page.getByRole('button', { name: 'Calendar', exact: true }).click()
  if (fromContact)
    await page.getByRole('button', { name: 'View availability for Maya Chen' }).click()
  await page.getByRole('button', { name: 'New event', exact: true }).click()
  const editor = page.getByRole('dialog', { name: 'New event' })
  await expect(editor).toBeVisible()
  return { editor, created, checks }
}

test('New events start no earlier than today in the calendar time zone', async ({ page }) => {
  await page.clock.setFixedTime(new Date('2029-05-13T16:30:00Z'))
  const { editor, created } = await openEditor(page)
  const date = editor.getByLabel('Date', { exact: true })
  const create = editor.getByRole('button', { name: 'Create event' })
  await expect(date).toHaveAttribute('min', '2029-05-14')
  await date.fill('2029-05-13')
  await expect(editor.getByRole('alert')).toHaveText('Choose today or a later date.')
  await expect(create).toBeDisabled()
  await editor.getByRole('combobox', { name: 'Event type' }).click()
  await editor.getByRole('option', { name: /Leave/ }).click()
  await expect(create).toBeDisabled()
  await expect(editor.getByLabel('End date')).toHaveAttribute('min', '2029-05-14')
  await editor.getByLabel('Title').fill('Day off')
  await editor.getByLabel('Start date').fill('2029-05-14')
  await create.click()
  await expect(editor).toHaveCount(0)
  expect(created).toEqual([
    expect.objectContaining({
      start: Date.parse('2029-05-13T16:00:00Z'),
      zone: 'Asia/Kuala_Lumpur',
    }),
  ])
})

test('An open event editor updates the earliest date at local midnight', async ({ page }) => {
  await page.clock.install({ time: new Date('2029-05-14T15:59:30Z') })
  const { editor } = await openEditor(page)
  const date = editor.getByLabel('Date', { exact: true })
  await expect(date).toHaveValue('2029-05-14')
  await page.clock.fastForward(60000)
  await expect(date).toHaveAttribute('min', '2029-05-15')
  await expect(editor.getByRole('button', { name: 'Create event' })).toBeDisabled()
  await date.fill('2029-05-15')
  await expect(editor.getByRole('button', { name: 'Create event' })).toBeEnabled()
})

test('Event editor shows conflicts by participant and still creates the meeting', async ({
  page,
}) => {
  const { editor, created, checks } = await openEditor(page)
  await editor.getByLabel('Title').fill('Sync')
  await editor.getByLabel('Description').fill('Weekly updates')
  await editor.getByLabel('Date', { exact: true }).fill('2030-01-05')
  await editor.getByLabel('Start time').fill('10:00')
  await editor.getByLabel('End time').fill('11:00')
  await editor.getByRole('button', { name: 'Room', exact: true }).click()
  await editor.getByLabel('Room name').fill('Boardroom')
  await editor.getByRole('combobox', { name: 'Alert before start' }).click()
  await editor.getByRole('option', { name: /30 minutes/ }).click()
  await editor.getByRole('button', { name: 'Add participants' }).click()
  await editor.getByRole('checkbox', { name: '@maya' }).check()
  await editor.getByRole('checkbox', { name: '@joey' }).check()
  await editor.getByRole('button', { name: 'Done' }).click()
  await expect(editor.getByRole('listitem').filter({ hasText: 'Maya Chen' })).toContainText(
    'Conflict',
  )
  await expect(editor.getByRole('listitem').filter({ hasText: 'Jo Walker' })).not.toContainText(
    'Conflict',
  )
  await expect(editor.getByText('Alex Morgan')).toBeVisible()
  await expect(editor.getByRole('status')).toContainText('still')
  const start = Date.parse('2030-01-05T02:00:00Z')
  const end = Date.parse('2030-01-05T03:00:00Z')
  await expect
    .poll(() => checks.at(-1))
    .toEqual({
      start,
      end,
      zone: 'Asia/Kuala_Lumpur',
      participants: ['alex', 'maya', 'joey'],
    })
  await editor.getByRole('button', { name: 'Create event' }).click()
  await expect(editor).toHaveCount(0)
  expect(created).toEqual([
    {
      kind: 'meeting',
      title: 'Sync',
      description: 'Weekly updates',
      start,
      end,
      location: 'Boardroom',
      zone: 'Asia/Kuala_Lumpur',
      alertMinutes: 30,
      participants: ['maya', 'joey'],
    },
  ])
})

test('Event editor validates local intervals and creates inclusive all-day leave', async ({
  page,
}) => {
  const { editor, created } = await openEditor(page)
  await page.setViewportSize({ width: 375, height: 700 })
  await editor.getByLabel('Title').fill('Time away')
  await editor.getByLabel('Start time').fill('12:00')
  await editor.getByLabel('End time').fill('11:00')
  await expect(editor.getByRole('button', { name: 'Create event' })).toBeDisabled()
  await editor.getByRole('combobox', { name: 'Event type' }).click()
  await editor.getByRole('option', { name: /Leave/ }).click()
  await expect(editor.getByRole('checkbox', { name: 'All day' })).toBeChecked()
  await expect(editor.getByRole('button', { name: 'Add participants' })).toHaveCount(0)
  await editor.getByLabel('Start date').fill('2030-04-05')
  await editor.getByLabel('End date').fill('2030-04-06')
  expect(await editor.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  await editor.getByRole('button', { name: 'Create event' }).click()
  await expect(editor).toHaveCount(0)
  expect(created).toEqual([
    expect.objectContaining({
      kind: 'leave',
      participants: [],
      title: 'Time away',
      start: Date.parse('2030-04-04T16:00:00Z'),
      end: Date.parse('2030-04-06T16:00:00Z'),
    }),
  ])
})

test('Scheduling from a contact starts with a removable guest', async ({ page }, info) => {
  await page.emulateMedia({ colorScheme: 'dark' })
  const { editor, created } = await openEditor(page, true)
  await editor.getByLabel('Title').fill('Design review')
  await editor.getByLabel('Description').fill('Look at the first round of sketches.')
  const conflict = editor.getByText('Conflict', { exact: true })
  const remove = editor.getByRole('button', { name: 'Remove @maya' })
  await expect(conflict).toBeVisible()
  for (const width of [1280, 320]) {
    await page.setViewportSize({ width, height: 720 })
    await conflict.scrollIntoViewIfNeeded()
    const tag = await conflict.boundingBox()
    const control = await remove.boundingBox()
    expect(tag!.width).toBeGreaterThan(tag!.height)
    expect(tag!.y).toBeGreaterThan(control!.y + control!.height)
    await expect(editor.getByRole('status')).toBeInViewport()
    expect(await editor.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
    await page.screenshot({ path: info.outputPath('meeting-' + width + '.png') })
  }
  await remove.click()
  await expect(conflict).toHaveCount(0)
  await editor.getByRole('button', { name: 'Create event' }).click()
  await expect(editor).toHaveCount(0)
  expect(created).toEqual([expect.objectContaining({ participants: [], location: 'Online' })])
})
