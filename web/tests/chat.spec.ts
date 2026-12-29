import { test, expect, chromium, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { mkdir, writeFile } from 'node:fs/promises'

const headers = { 'X-Relay': '1' }
const password = 'Test only 9!' + randomUUID()
const mail = 'http://127.0.0.1:4324/api/v1'
async function join(p: Page, handle: string) {
  const email = handle + '@relay.test'
  await p.goto('/')
  await p.getByText('Join with invite').click()
  await p.getByLabel('Email', { exact: true }).fill(email)
  await p.getByText('Send verification code').click()
  await expect(p.getByRole('status')).toContainText('Check your inbox')
  const inbox = await (await p.request.get(mail + '/messages')).json()
  const id = inbox.messages.find((m: any) => m.To[0].Address === email).ID
  const text = (await (await p.request.get(mail + '/message/' + id)).json()).Text
  await p.getByLabel('Verification code', { exact: true }).fill(text.match(/code is (\w+)/)[1])
  await p.getByLabel('Display name').fill(handle.toUpperCase())
  await p.getByLabel('Username', { exact: true }).fill(handle)
  await p.getByRole('checkbox').check()
  await p.locator('[name=password]').fill(password)
  await p.locator('[name=confirm]').fill(password)
  await p.getByRole('button', { name: 'Create account' }).click()
  await login(p, handle)
}

async function login(p: Page, handle: string) {
  await p.getByLabel('Username or email').fill(handle)
  await p.locator('[name=password]').fill(password)
  await p.getByRole('button', { name: 'Sign in', exact: true }).click()
}

async function send(p: Page, text: string) {
  await p.getByRole('textbox', { name: 'Message', exact: true }).fill(text)
  await p.getByRole('button', { name: 'Send', exact: true }).click()
  await expect(p.locator('article').last()).toContainText(text)
}

async function connect(a: Page, b: Page, handle: string, contact: string) {
  await join(a, handle)
  await join(b, contact)
  await a.getByRole('button', { name: 'Create', exact: true }).click()
  await a.locator('aside').getByRole('button', { name: 'Add contact' }).click()
  await a.getByLabel('Exact username').fill(contact)
  await a.getByText('Find contact').click()
  await a.getByRole('button', { name: 'Connect', exact: true }).click()
  await b.locator('nav').getByText('Requests').click()
  await b.getByText('Accept', { exact: true }).click()
  await a.getByLabel('Close', { exact: true }).click()
  await expect(a.getByRole('textbox', { name: 'Message', exact: true })).toBeVisible()
}

test('Meetings let accepted guests join, hear the host and leave', async ({ baseURL }, info) => {
  const browser = await chromium.launch({
    channel: process.env.RELAY_BROWSER || 'chrome',
    args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'],
  })
  try {
    const host = await browser.newPage({ baseURL, colorScheme: 'dark' })
    const guest = await browser.newPage({ baseURL, colorScheme: 'light' })
    await connect(host, guest, 'drew', 'sage')
    const start = Date.now()
    const meeting = {
      kind: 'meeting',
      title: 'Design review',
      description: 'Weekly check-in',
      location: 'Online',
      start,
      end: start + 3600000,
      alertMinutes: 0,
      participants: ['sage'],
      zone: 'UTC',
    }
    const created = await host.request.post('/api/calendar/events', { headers, data: meeting })
    expect(created.ok()).toBeTruthy()
    const { id } = await created.json()
    const reply = await guest.request.post('/api/calendar/events/' + id + '/respond', {
      headers,
      data: { response: 'accepted' },
    })
    expect(reply.ok()).toBeTruthy()
    const later = start + 86400000
    const next = await host.request.post('/api/calendar/events', {
      headers,
      data: {
        ...meeting,
        title: 'Planning workshop',
        location: 'Cedar',
        start: later,
        end: later + 3600000,
      },
    })
    expect(next.ok()).toBeTruthy()
    await guest.setViewportSize({ width: 320, height: 690 })
    const room = (page: Page) => page.getByRole('dialog', { name: 'Meeting room' })
    for (const page of [host, guest]) {
      await page.getByRole('button', { name: 'Meetings', exact: true }).click()
      const list = page.getByRole('dialog', { name: 'Meetings', exact: true })
      await expect(list.getByText('Design review')).toBeVisible()
      await expect(list.getByText('Planning workshop')).toHaveCount(page === host ? 1 : 0)
      await expect(list.getByRole('button', { name: 'Join' })).toHaveCount(1)
      expect(await list.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
      await page.screenshot({
        animations: 'disabled',
        path: info.outputPath(page === host ? 'meetings.png' : 'meetings-mobile.png'),
      })
      await list.getByRole('button', { name: 'Join' }).click()
      await expect(room(page).getByRole('button', { name: 'Unmute' })).toBeVisible()
    }
    await expect(room(host).getByText('SAGE')).toBeVisible()
    await room(host).getByRole('button', { name: 'Unmute' }).click()
    await expect
      .poll(
        () =>
          room(guest)
            .locator('audio')
            .evaluateAll((els) => (els[0] as HTMLAudioElement)?.currentTime ?? 0),
        { timeout: 20000 },
      )
      .toBeGreaterThan(0)
    await room(host).getByRole('button', { name: 'Mute', exact: true }).click()
    await guest.screenshot({ animations: 'disabled', path: info.outputPath('room-mobile.png') })
    await room(guest).getByRole('button', { name: 'Leave' }).click()
    await expect(room(host).getByText('SAGE')).toHaveCount(0)
    await room(host).getByRole('button', { name: 'Leave' }).click()
    await guest.getByRole('button', { name: 'New meeting' }).click()
    const editor = guest.getByRole('dialog', { name: 'New meeting' })
    await expect(editor.getByRole('combobox', { name: 'Event type' })).toHaveCount(0)
    await editor.getByLabel('Title', { exact: true }).fill('Standup from Meetings')
    // Today's 09:00 slot may already have ended, which removes it from pending invitations.
    const date = editor.getByLabel('Date', { exact: true })
    const tomorrow = new Date(await date.inputValue())
    tomorrow.setUTCDate(tomorrow.getUTCDate() + 1)
    await date.fill(tomorrow.toISOString().slice(0, 10))
    await editor.getByLabel('Start time').fill('09:00')
    await editor.getByLabel('End time').fill('10:00')
    await editor.getByRole('button', { name: 'Add participants' }).click()
    await editor.getByLabel('@drew').check()
    await editor.getByRole('button', { name: 'Done' }).click()
    await editor.getByRole('button', { name: 'Create meeting' }).click()
    await expect(editor).toHaveCount(0)
    await expect(guest.getByText('Standup from Meetings', { exact: true }).first()).toBeVisible()
    await guest.getByRole('button', { name: 'Close meetings' }).click()
    await guest.getByRole('button', { name: 'Calendar', exact: true }).click()
    const calendar = guest.getByRole('dialog', { name: 'Calendar', exact: true })
    await calendar.getByRole('button', { name: 'Day', exact: true }).click()
    await calendar.getByRole('button', { name: 'Next day', exact: true }).click()
    await expect(calendar.getByText('Standup from Meetings', { exact: true })).toBeVisible()
    await expect(host.getByRole('button', { name: 'Invitations', exact: true })).toContainText('1')
  } finally {
    await browser.close()
  }
})

test('Calendar keeps leave private and allows an overlapping meeting invitation', async ({
  browser,
  baseURL,
}, info) => {
  const timezoneId = 'Asia/Kuala_Lumpur'
  const owner = await browser.newPage({ baseURL, timezoneId, colorScheme: 'dark' })
  const guest = await browser.newPage({
    baseURL,
    timezoneId,
    viewport: { width: 390, height: 844 },
  })
  const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
  const start = Date.parse('2029-05-14T09:00:00+08:00')
  const end = start + 3600000
  const month = '/api/calendar?from=2029-05-01&to=2029-06-01&zone=Asia%2FKuala_Lumpur'
  try {
    await connect(owner, guest, 'ren', 'sol')
    const leave = await guest.request.post('/api/calendar/events', {
      headers,
      data: {
        kind: 'leave',
        title: 'Private appointment',
        description: 'Personal details',
        location: '',
        start,
        end,
        participants: [],
        alertMinutes: 0,
      },
    })
    expect(leave.ok()).toBeTruthy()
    const availability = await owner.request.get(
      '/api/calendar/availability?peer=sol&date=2029-05-14&zone=Asia%2FKuala_Lumpur',
      { headers },
    )
    expect(await availability.json()).toEqual([{ start, end }])
    await button(owner, 'Calendar').click()
    await button(owner, 'View availability for SOL').click()
    await owner.getByLabel('Choose date', { exact: true }).fill('2029-05-14')
    await expect(owner.getByText('Busy', { exact: true }).first()).toBeVisible()
    await expect(owner.getByText('Private appointment')).toHaveCount(0)
    await owner.screenshot({ path: info.outputPath('busy.png') })
    await button(owner, 'Select 09:30').click()
    await expect(owner.getByRole('status').filter({ hasText: 'Conflict' })).toBeVisible()
    const calendar = owner.getByRole('dialog', { name: 'Calendar', exact: true })
    await calendar.getByRole('button', { name: 'Create', exact: true }).click()
    const editor = owner.getByRole('dialog', { name: 'New event' })
    await editor.getByLabel('Title', { exact: true }).fill('Project kickoff')
    await editor.getByLabel('Description', { exact: true }).fill('Review the launch plan')
    await expect(editor.getByLabel('Date', { exact: true })).toHaveValue('2029-05-14')
    await expect(editor.getByLabel('Start time', { exact: true })).toHaveValue('09:30')
    await expect(editor.getByLabel('End time', { exact: true })).toHaveValue('10:30')
    await button(owner, 'Room').click()
    await editor.getByLabel('Room name', { exact: true }).fill('Cedar')
    await expect(button(owner, 'Remove @sol')).toBeVisible()
    await expect(editor.getByText('Conflict', { exact: true }).first()).toBeVisible()
    await owner.screenshot({ path: info.outputPath('conflict.png') })
    await button(owner, 'Create event').click()
    await expect(editor).toHaveCount(0)
    await expect(owner.getByText('Project kickoff', { exact: true }).first()).toBeVisible()
    await owner.screenshot({ path: info.outputPath('calendar.png') })
    await button(owner, 'Close calendar').click()
    const card = (page: Page) =>
      page.locator('article').getByRole('button', { name: /Meeting invitation.*Project kickoff/ })
    await expect(card(owner)).toContainText('Awaiting response')
    await expect(card(guest)).toContainText('Review invitation')
    await expect(card(guest)).toContainText('Cedar')
    await guest.screenshot({ path: info.outputPath('chat-invitation.png'), animations: 'disabled' })
    await owner.screenshot({ path: info.outputPath('sent-invitation.png'), animations: 'disabled' })
    await guest.setViewportSize({ width: 320, height: 680 })
    expect(await card(guest).evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
    await card(guest).click()
    const details = guest.getByRole('dialog', { name: 'Event details' })
    for (const name of ['Accept', 'Ignore', 'Reject'])
      await expect(details.getByRole('button', { name, exact: true })).toBeVisible()
    await guest.keyboard.press('Escape')
    await guest.setViewportSize({ width: 390, height: 844 })
    const inviteList = guest.getByRole('dialog', { name: 'Meeting invitations' })
    await button(guest, 'Calendar').click()
    await button(guest, 'Invitations').click()
    for (const content of ['Project kickoff', 'Cedar', 'Review the launch plan', 'REN', 'SOL'])
      await expect(inviteList).toContainText(content)
    await guest.screenshot({ path: info.outputPath('invitation.png') })
    await button(guest, 'Ignore').click()
    await expect(button(guest, 'Ignore')).toHaveCount(0)
    await guest.keyboard.press('Escape')
    await button(guest, 'Close calendar').click()
    await expect(card(guest)).toContainText('Ignored')
    await expect(card(owner)).toContainText('Awaiting response')
    await guest.reload()
    await card(guest).click()
    await expect(details).toContainText('Review the launch plan')
    const before = await (await guest.request.get(month, { headers })).json()
    expect(before.map((event: { kind: string }) => event.kind)).toEqual(['holiday', 'leave'])
    await details.getByRole('button', { name: 'Accept', exact: true }).click()
    await expect(details).toHaveCount(0)
    await expect(card(guest)).toContainText('Accepted')
    await expect(card(owner)).toContainText('Accepted')
    await expect
      .poll(async () => {
        const events = await (await guest.request.get(month, { headers })).json()
        return events.map((event: { title: string }) => event.title)
      })
      .toContain('Project kickoff')
    const response = await owner.request.get(month, { headers })
    const meeting = (await response.json()).find(
      (event: { kind: string }) => event.kind === 'meeting',
    )
    expect(meeting.participants).toContainEqual(
      expect.objectContaining({ handle: 'sol', response: 'accepted' }),
    )
    const cancel = await owner.request.post('/api/calendar/events/' + meeting.id + '/cancel', {
      headers,
      data: {},
    })
    expect(cancel.ok()).toBeTruthy()
    await expect(guest.locator('article')).toContainText('Meeting cancelled')
    await expect(owner.locator('article')).toContainText('Meeting cancelled')
    expect(await (await guest.request.get(month, { headers })).json()).toEqual(before)
  } finally {
    await owner.close()
    await guest.close()
  }
})

test('Emoji messages and shared reactions with live counts and names', async ({
  page: a,
  browser,
  baseURL,
}, testInfo) => {
  const b = await browser.newPage({ baseURL })
  const insert = a.getByRole('button', { name: 'Insert emoji' })
  const input = a.getByRole('textbox', { name: 'Message', exact: true })
  const picker = a.getByRole('dialog', { name: 'Choose emoji' })
  const submit = a.getByRole('button', { name: 'Send', exact: true })
  const message = (p: Page) => p.locator('article').first()
  const reaction = (p: Page, name: string) =>
    message(p).getByRole('button', { name: name + ' reaction', exact: true })
  try {
    await connect(a, b, 'alice', 'bruno')
    await input.fill('Hi !')
    await input.press('ArrowLeft')
    await expect(insert).toBeVisible()
    await insert.click()
    await picker.getByRole('button', { name: '😀', exact: true }).click()
    await expect(input).toHaveValue('Hi 😀!')
    await submit.click()
    await expect(message(b)).toContainText('Hi 😀!')

    const react = message(a).getByRole('button', { name: 'Add reaction' })
    await react.click()
    await a.screenshot({ path: testInfo.outputPath('reaction-picker.png') })
    await picker.getByRole('button', { name: '👍', exact: true }).click()
    await expect(reaction(b, '👍')).toContainText('1')
    await expect(reaction(b, '👍')).toHaveAttribute('aria-pressed', 'false')
    await expect(message(b).getByRole('button', { name: /Save emoji/ })).toHaveCount(0)
    await reaction(b, '👍').click()
    await expect(reaction(a, '👍')).toContainText('2')
    await expect(reaction(a, '👍')).toHaveAttribute('aria-pressed', 'true')
    await b.setViewportSize({ width: 390, height: 844 })
    await message(b).getByRole('button', { name: 'Who reacted' }).click()
    const names = b.getByRole('dialog', { name: 'Reactions' })
    await expect(names).toContainText('ALICE')
    await expect(names).toContainText('BRUNO')
    await b.screenshot({
      path: testInfo.outputPath('reaction-names-mobile.png'),
      animations: 'disabled',
    })
    await reaction(a, '👍').click()
    await expect(names).not.toContainText('ALICE')
    await expect(names).toContainText('@bruno')
    await b.keyboard.press('Escape')
    await expect(reaction(b, '👍')).toContainText('1')
    await reaction(b, '👍').click()
    await expect(reaction(a, '👍')).toHaveCount(0)

    await input.fill('Keep this draft')
    await insert.click()
    await picker.getByRole('button', { name: 'Custom', exact: true }).click()
    await picker.getByRole('button', { name: 'Create emoji' }).click()
    await picker.getByRole('textbox', { name: 'Emoji text' }).fill('Great work')
    await picker.getByLabel('Custom color', { exact: true }).fill('#6546bf')
    await a.screenshot({ path: testInfo.outputPath('word-editor.png') })
    await picker.getByRole('button', { name: 'Save emoji' }).click()
    await picker.getByRole('button', { name: 'Great work', exact: true }).click()
    await a.getByRole('button', { name: 'Remove custom emoji' }).click()
    await expect(input).toHaveValue('Keep this draft')
    await insert.click()
    await picker.getByRole('button', { name: 'Custom', exact: true }).click()
    await picker.getByRole('button', { name: 'Great work', exact: true }).click()
    await submit.click()
    await expect(input).toHaveValue('Keep this draft')
    const badge = b.locator('article').last().locator('.word-emoji')
    await expect(badge).toHaveText('Great work')
    await expect(badge).toHaveCSS('background-color', 'rgb(101, 70, 191)')
    await b.getByRole('button', { name: 'Save emoji Great work', exact: true }).click()
    await expect(b.getByRole('button', { name: 'Saved emoji Great work' })).toBeVisible()
    await b.reload()
    await b.getByRole('button', { name: 'Insert emoji' }).click()
    const library = b.getByRole('dialog', { name: 'Choose emoji' })
    await library.getByRole('button', { name: 'Custom', exact: true }).click()
    const saved = library.getByRole('button', { name: 'Great work', exact: true })
    await expect(saved.locator('.word-emoji')).toHaveCSS('background-color', 'rgb(101, 70, 191)')
    await b.keyboard.press('Escape')
    await a.reload()
    await react.click()
    await picker.getByRole('button', { name: 'Custom', exact: true }).click()
    await picker.getByRole('button', { name: 'Great work', exact: true }).click()
    await reaction(b, 'Great work').click()
    await expect(reaction(a, 'Great work')).toContainText('2')
    await expect(reaction(b, 'Great work')).toContainText('2')
    await message(b).getByRole('button', { name: 'Who reacted' }).click()
    await expect(names.getByRole('button', { name: 'Saved emoji Great work' })).toBeDisabled()
    await b.keyboard.press('Escape')

    await react.click()
    await picker.getByRole('button', { name: 'Custom', exact: true }).click()
    await picker.getByRole('button', { name: 'Create emoji' }).click()
    await picker.getByRole('textbox', { name: 'Emoji text' }).fill('Love this')
    await picker.getByLabel('Custom color', { exact: true }).fill('#ffbc75')
    await picker.getByRole('button', { name: 'Save emoji' }).click()
    await picker.getByRole('button', { name: 'Love this', exact: true }).click()
    await expect(reaction(b, 'Love this')).toContainText('1')
    const saveReaction = message(b).getByRole('button', { name: 'Save emoji Love this' })
    await expect(saveReaction).toBeVisible()
    await b.screenshot({ path: testInfo.outputPath('save-reaction.png') })
    await saveReaction.click()
    await expect(message(b).getByRole('button', { name: 'Saved emoji Love this' })).toBeDisabled()
    await expect(reaction(b, 'Love this')).toHaveAttribute('aria-pressed', 'false')
    await expect(reaction(b, 'Love this')).toContainText('1')
    const custom = await (await b.request.get('/api/emoji', { headers })).json()
    expect(custom).toEqual([
      { emoji: 'Love this', color: '#ffbc75' },
      { emoji: 'Great work', color: '#6546bf' },
    ])
    await b.screenshot({ path: testInfo.outputPath('emoji-mobile.png') })
    await a.screenshot({ path: testInfo.outputPath('emoji-desktop.png') })
    expect(await b.evaluate(() => document.body.scrollWidth)).toBe(390)
    await b.setViewportSize({ width: 320, height: 640 })
    const compact = b.getByRole('textbox', { name: 'Message', exact: true })
    expect(await compact.evaluate((field) => field.clientWidth)).toBeGreaterThan(175)
    await b.getByRole('button', { name: 'Insert emoji' }).click()
    await b.getByRole('button', { name: '👍', exact: true }).click()
    await expect(compact).toHaveValue('👍')
    await b.screenshot({ path: testInfo.outputPath('emoji-compact.png') })
    expect(await b.evaluate(() => document.body.scrollWidth)).toBe(320)

    await message(b).getByRole('button', { name: 'Add reaction' }).click()
    await library.getByRole('button', { name: 'Custom', exact: true }).click()
    await saved.hover()
    const remove = library.getByRole('button', { name: 'Remove Great work from my emoji' })
    await expect(remove).toHaveCSS('opacity', '1')
    await b.screenshot({ path: testInfo.outputPath('emoji-grid.png') })
    await remove.click()
    await expect(remove).toHaveCount(0)
    await library.getByRole('button', { name: 'Undo' }).click()
    await expect(remove).toBeEnabled()
    await saved.hover()
    await remove.click()
    await expect(remove).toHaveCount(0)
    await expect(library.getByRole('button', { name: 'Love this', exact: true })).toBeVisible()
    await expect(saved).toHaveCount(0)
    await b.keyboard.press('Escape')
    await expect(compact).toHaveValue('👍')
    await expect(reaction(b, 'Great work')).toContainText('2')
    await expect(b.getByRole('button', { name: 'Save emoji Great work' })).toHaveCount(2)
    await b.reload()
    await b.getByRole('button', { name: 'Insert emoji' }).click()
    await library.getByRole('button', { name: 'Custom', exact: true }).click()
    await expect(library.getByRole('button', { name: 'Love this', exact: true })).toBeVisible()
    await expect(saved).toHaveCount(0)
    await b.keyboard.press('Escape')
    await message(b).getByRole('button', { name: 'Save emoji Great work' }).click()
    await expect(b.getByRole('button', { name: 'Saved emoji Great work' })).toHaveCount(2)
  } finally {
    await b.close()
  }
})

test('Message actions, quoted replies, private pins and durable folder and image uploads', async ({
  page: a,
  browser,
}, testInfo) => {
  const b = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  try {
    await connect(a, b, 'devon', 'skye')
    await send(a, 'First draft')
    await expect(b.locator('article')).toHaveCount(1)
    const id = (await a.locator('article').first().getAttribute('title'))!.replace(
      'Message ID ',
      '',
    )
    async function action(page: Page, message: string, label: string) {
      await page.getByLabel('Actions for message ' + message, { exact: true }).click()
      await page
        .getByRole('group', { name: 'Message actions', exact: true })
        .getByRole('button', { name: label, exact: true })
        .click()
    }
    await action(a, id, 'Edit')
    await a.getByRole('textbox', { name: 'Message', exact: true }).fill('Corrected message')
    await a.getByRole('button', { name: 'Save edit', exact: true }).click()
    await expect(b.locator('article .body')).toHaveText('Corrected message')
    await action(b, id, 'Reply')
    await send(b, 'Quoted reply')
    await expect(a.locator('article').last().locator('blockquote')).toContainText(
      'Corrected message',
    )
    await action(a, id, 'Pin message')
    await expect(a.locator('.pinned-messages')).toContainText('1 pinned message')
    await expect(b.locator('.pinned-messages')).toHaveCount(0)
    await a.reload()
    await expect(a.locator('.pinned-messages')).toContainText('1 pinned message')
    await a.context().grantPermissions(['clipboard-read', 'clipboard-write'])
    await action(a, id, 'Copy')
    await expect
      .poll(() => a.evaluate(() => navigator.clipboard.readText()))
      .toBe('Corrected message')
    await action(a, id, 'Forward')
    await a
      .getByRole('dialog', { name: 'Forward messages' })
      .getByLabel('SKYE', { exact: true })
      .check()
    await a
      .getByRole('dialog', { name: 'Forward messages' })
      .getByRole('button', { name: 'Forward', exact: true })
      .click()
    await expect(b.locator('article').last()).toContainText('Forwarded')
    await expect(b.locator('article')).toHaveCount(3)
    await action(a, id, 'Select')
    const replyId = (await a.locator('article').nth(1).getAttribute('title'))!.replace(
      'Message ID ',
      '',
    )
    await a.getByLabel('Select message ' + replyId, { exact: true }).check()
    await expect(a.getByRole('group', { name: 'Selected messages' })).toContainText('2 selected')
    await a.setViewportSize({ width: 390, height: 844 })
    expect(await a.evaluate(() => document.body.scrollWidth)).toBe(390)
    await a.screenshot({ path: testInfo.outputPath('message-selection-mobile.png') })
    await a.setViewportSize({ width: 1280, height: 720 })
    a.once('dialog', (dialog) => dialog.accept())
    await a
      .getByRole('group', { name: 'Selected messages' })
      .getByRole('button', { name: 'Delete', exact: true })
      .click()
    await expect(a.locator('article')).toHaveCount(1)
    await expect(b.locator('article')).toHaveCount(3)
    const forwardedId = (await a.locator('article').first().getAttribute('title'))!.replace(
      'Message ID ',
      '',
    )
    a.once('dialog', (dialog) => dialog.accept())
    await action(a, forwardedId, 'Recall for everyone')
    await expect(b.locator('article').last()).toContainText('Message recalled')

    const folder = testInfo.outputPath('project')
    await mkdir(folder + '/docs', { recursive: true })
    await writeFile(folder + '/docs/notes.txt', 'Preserved folder file')
    await writeFile(folder + '/readme.txt', 'Root file')
    await a.getByLabel('Add attachment', { exact: true }).click()
    await expect(a.getByRole('button', { name: 'Upload folder', exact: true })).toBeVisible()
    await a.getByLabel('Upload folder', { exact: true }).setInputFiles(folder)
    await expect(a.locator('.staged-files')).toContainText('project/docs/notes.txt')
    await a.route('**/api/threads/skye/messages/upload', (route) => route.abort(), { times: 1 })
    await a.getByRole('button', { name: 'Send', exact: true }).click()
    await expect(a.getByRole('button', { name: 'Check status' })).toBeVisible()
    await a.reload()
    await a.getByRole('button', { name: 'Retry', exact: true }).click()
    await expect(b.locator('article').last()).toContainText('project/docs/notes.txt')
    await expect(b.locator('article')).toHaveCount(4)
    const download = b.waitForEvent('download')
    await b.getByTitle('Download project/docs/notes.txt').click()
    expect((await download).suggestedFilename()).toBe('notes.txt')
    await a.getByLabel('Upload images', { exact: true }).setInputFiles({
      name: 'pixel.png',
      mimeType: 'image/png',
      buffer: Buffer.from(
        'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aB1sAAAAASUVORK5CYII=',
        'base64',
      ),
    })
    await a.getByRole('button', { name: 'Send', exact: true }).click()
    await expect(b.getByRole('img', { name: 'pixel.png', exact: true })).toBeVisible()
    await b.reload()
    await expect(b.getByRole('img', { name: 'pixel.png', exact: true })).toBeVisible()
    await b.setViewportSize({ width: 390, height: 844 })
    expect(await b.evaluate(() => document.body.scrollWidth)).toBe(390)
    await b.screenshot({ path: testInfo.outputPath('messages-mobile.png') })
    const imageId = (await a.locator('article').last().getAttribute('title'))!.replace(
      'Message ID ',
      '',
    )
    await action(b, imageId, 'Pin message')
    for (let i = 0; i < 52; i++) {
      const response = await a.request.post('/api/threads/skye/messages', {
        headers,
        data: { body: 'History ' + i, requestId: randomUUID() },
      })
      expect(response.ok()).toBeTruthy()
    }
    await expect(b.locator('article').last()).toContainText('History 51')
    await b.reload()
    await expect(b.locator('article')).toHaveCount(50)
    await b.locator('.pinned-messages summary').click()
    await b
      .locator('.pinned-messages')
      .getByRole('button', { name: 'DEVON: pixel.png', exact: true })
      .click()
    await expect(
      b
        .getByRole('dialog', { name: 'Pinned message' })
        .getByRole('img', { name: 'pixel.png', exact: true }),
    ).toBeVisible()
    await b
      .getByRole('dialog', { name: 'Pinned message' })
      .getByLabel('Close', { exact: true })
      .click()
    await b.getByRole('button', { name: 'Load earlier messages', exact: true }).click()
    await expect(b.locator('article')).toHaveCount(57)
    const edited = await a.request.post('/api/threads/skye/messages/' + imageId + '/action', {
      headers,
      data: { action: 'edit', body: 'Updated attachment caption' },
    })
    expect(edited.ok()).toBeTruthy()
    await expect(b.locator('#message-' + imageId)).toContainText('Updated attachment caption')
    const recalled = await a.request.post('/api/threads/skye/messages/' + imageId + '/action', {
      headers,
      data: { action: 'recall' },
    })
    expect(recalled.ok()).toBeTruthy()
    await expect(b.locator('#message-' + imageId)).toContainText('Message recalled')
    await expect(b.getByRole('img', { name: 'pixel.png', exact: true })).toHaveCount(0)
    const batchStatus = await a.evaluate(async () => {
      const form = new FormData()
      form.append('requestId', crypto.randomUUID())
      form.append('body', 'Small folder')
      for (let index = 0; index < 100; index++)
        form.append(
          'files',
          new Blob(['File ' + index], { type: 'text/plain' }),
          'folder/file-' + index + '.txt',
        )
      return (
        await fetch('/api/threads/skye/messages/upload', {
          method: 'POST',
          headers: { 'X-Relay': '1' },
          body: form,
        })
      ).status
    })
    expect(batchStatus).toBe(200)
  } finally {
    await b.close()
  }
})

test('Connected peers share an issue, call, change media and hang up', async ({ baseURL }) => {
  const browser = await chromium.launch({
    channel: process.env.RELAY_BROWSER || 'chrome',
    args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'],
  })
  try {
    const a = await browser.newPage({ baseURL }),
      b = await browser.newPage({ baseURL })
    await join(a, 'fran')
    await join(b, 'liam')
    await a.getByRole('button', { name: 'Create', exact: true }).hover()
    await a.locator('aside').getByRole('button', { name: 'Add contact' }).click()
    await a.getByLabel('Exact username').fill('liam')
    await a.getByText('Find contact').click()
    await a.getByRole('button', { name: 'Connect', exact: true }).click()
    await b.locator('nav').getByText('Requests').click()
    await b.getByText('Accept', { exact: true }).click()
    await a.getByLabel('Close', { exact: true }).click()
    await a.getByTitle('Share ticket').click()
    const url =
      'https://localhost:5174/w/' +
      randomUUID() +
      '/p/' +
      randomUUID() +
      '/issues/00000000-0000-4000-8000-000000000142'
    await a
      .getByLabel('DevFlow ticket')
      .fill('DevFlow ' + url + '\nImprove checkout validation\nIn Progress\nFran')
    await a.getByText('Add to message').click()
    await a.getByRole('button', { name: 'Send', exact: true }).click()
    await expect(b.locator('article .ticket')).toHaveAttribute('href', url)
    await expect(b.locator('article .ticket')).toContainText('DF-142')
    await a.getByTitle('Voice call').click()
    await b.setViewportSize({ width: 390, height: 844 })
    await b.getByRole('button', { name: 'Search chats' }).click()
    await b.getByRole('button', { name: 'Incoming call' }).click()
    await b.getByRole('button', { name: 'Accept', exact: true }).click()
    await expect(a.getByTitle('Share screen')).toBeEnabled({ timeout: 12000 })
    await expect
      .poll(() => b.locator('audio').evaluate((el) => (el as HTMLAudioElement).currentTime))
      .toBeGreaterThan(0)
    if (process.env.RELAY_CAPTURE) await a.screenshot({ path: '../output/option-a/call.png' })
    await a.getByTitle('Mute').click()
    await a.getByTitle('Unmute').click()
    await a.getByTitle('Start video').click()
    await expect(b.locator('.remote-feed')).toBeVisible({ timeout: 9000 })
    await a.getByTitle('Stop video').click()
    await expect(b.locator('.remote-feed')).toBeHidden()
    // Supply a generated screen instead of selecting the host desktop.
    await a.evaluate(() => {
      const canvas = document.createElement('canvas')
      canvas.width = 640
      canvas.height = 360
      const ctx = canvas.getContext('2d')!
      navigator.mediaDevices.getDisplayMedia = async () => {
        const stream = canvas.captureStream(10)
        // Signal screen content so WebRTC prioritizes resolution over frame rate.
        stream.getVideoTracks()[0].contentHint = 'detail'
        const timer = setInterval(() => {
          ctx.fillStyle = 'white'
          ctx.fillRect(0, 0, canvas.width, canvas.height)
          ctx.fillStyle = 'black'
          ctx.fillText(String(Date.now()), 20, 20)
          if (stream.getTracks()[0].readyState === 'ended') clearInterval(timer)
        }, 100)
        return stream
      }
    })
    await a.getByTitle('Share screen').click()
    await expect(b.locator('.remote-feed')).toBeVisible()
    await expect
      .poll(() => b.locator('.remote-feed').evaluate((el) => (el as HTMLVideoElement).videoWidth), {
        timeout: 15000,
      })
      .toBe(640)
    await a.getByTitle('Stop sharing').click()
    await b.getByTitle('End call').click()
    await expect(a.getByTitle('Voice call')).toBeVisible()
    await b.getByTitle('Video call').click()
    await a.getByRole('button', { name: 'Accept video' }).click()
    await expect(a.locator('.remote-feed')).toBeVisible({ timeout: 12000 })
    await expect(b.locator('.remote-feed')).toBeVisible({ timeout: 12000 })
    await expect
      .poll(() => a.locator('.remote-feed').evaluate((el) => (el as HTMLVideoElement).videoWidth))
      .toBeGreaterThan(0)
    await a.getByTitle('End call').click()
    await expect(b.getByTitle('Voice call')).toBeVisible()
  } finally {
    await browser.close()
  }
})

async function publicGroup(owner: Page, handle: string, title: string) {
  await join(owner, handle)
  await expect(owner.getByTitle('Account settings')).toBeVisible()
  const group = await owner.request.post('/api/groups', {
    headers,
    data: { title, visibility: 'public' },
  })
  expect(group.ok()).toBeTruthy()
  const { id } = await group.json()
  const share = await owner.request.post('/api/groups/' + id + '/share', { headers, data: {} })
  const { key } = await share.json()
  await owner.reload()
  return async (page: Page, name: string) => {
    await join(page, name)
    await expect(page.getByTitle('Account settings')).toBeVisible()
    const joined = await page.request.post('/api/groups/access/' + key, { headers, data: {} })
    expect(joined.ok()).toBeTruthy()
    await page.reload()
  }
}

test('Group mute is personal, mentions bypass it and read totals update live', async ({
  page: owner,
  browser,
  baseURL,
}, testInfo) => {
  const reader = await browser.newPage({ baseURL })
  const muted = await browser.newPage({ baseURL })
  try {
    const enter = await publicGroup(owner, 'anna', 'Studio')
    await enter(reader, 'felix')
    await enter(muted, 'ada')
    await muted.getByRole('button', { name: 'Mute group', exact: true }).click()
    const unmute = muted.getByRole('button', { name: 'Unmute group', exact: true })
    await expect(unmute).toBeVisible()
    await muted.reload()
    await expect(unmute).toBeVisible()
    await expect(reader.getByRole('button', { name: 'Mute group', exact: true })).toBeVisible()
    await muted.request.post('/api/groups', { headers, data: { title: 'Other chat' } })
    await muted.locator('aside').getByRole('button', { name: 'Other chat', exact: true }).click()
    await muted.getByTitle('Search chats').click()
    const preview = muted.locator('aside .thread').filter({ hasText: 'Studio' })
    await owner.getByTitle('Account settings').click()
    await owner.getByRole('button', { name: 'Profile', exact: true }).click()
    const status = owner.getByRole('textbox', { name: 'Status', exact: true })
    await status.fill('Sketching ✏️')
    await owner.getByRole('button', { name: 'Save status' }).click()
    await expect(owner.locator('.account-summary')).toContainText('Sketching ✏️')
    await owner.keyboard.press('Escape')
    await send(owner, 'New draft for @felix')
    await expect(reader.locator('article .author')).toContainText('Sketching ✏️')
    const receipts = owner.locator('article .message-receipt')
    await expect(receipts.first()).toHaveText('1 read · 1 unread', { timeout: 10000 })
    await expect(preview).toContainText('Mentions only')
    await expect(preview).not.toContainText('New draft')
    await send(owner, 'Can you check this @ada?')
    await expect(preview).toContainText('Can you check this')
    await send(owner, 'Private preview check')
    await expect(preview).toContainText('Mentions only')
    await expect(preview).not.toContainText('Private preview check')
    await send(owner, '@all Meeting at 3')
    await expect(preview).toContainText('Meeting at 3')
    await preview.click()
    await expect(muted.locator('article')).toHaveCount(4)
    await expect(receipts).toHaveText(Array(4).fill('All read'), { timeout: 10000 })
    await owner.screenshot({ path: testInfo.outputPath('read-receipts.png') })
    await unmute.click()
    await expect(muted.getByRole('button', { name: 'Mute group', exact: true })).toBeVisible()
  } finally {
    await reader.close()
    await muted.close()
  }
})

test('Group mentions support everyone, multiple members and an empty solo group', async ({
  page: owner,
  browser,
  baseURL,
}, testInfo) => {
  const lin = await browser.newPage({ baseURL })
  const amir = await browser.newPage({ baseURL })
  try {
    const enter = await publicGroup(owner, 'zoe', 'Book club')
    const input = owner.getByRole('textbox', { name: 'Message', exact: true })
    const list = owner.getByRole('listbox', { name: 'Group mentions' })
    await input.fill('@')
    await expect(list).toHaveCount(0)
    await input.clear()
    await enter(lin, 'lin.chen')
    await enter(amir, 'amir')
    await owner.reload()
    await input.fill('hi@work')
    await expect(list).toHaveCount(0)
    await input.fill('Hi everyone')
    await input.press('Home')
    await owner.getByRole('button', { name: 'Mention members' }).click()
    await input.press('ArrowDown')
    await input.press('Enter')
    await expect(input).toHaveValue('@amir Hi everyone')
    await input.fill('Hey @')
    await input.press('Escape')
    await expect(list).toHaveCount(0)
    await input.fill('@')
    await input.press('Tab')
    await expect(owner.getByRole('button', { name: 'Select multiple' })).toBeFocused()
    await owner.keyboard.press('Enter')
    await input.press('Enter')
    await input.press('ArrowDown')
    await input.press('Enter')
    await input.press('Tab')
    await expect(input).toHaveValue('@amir @lin.chen ')
    await input.fill('Hello @')
    await expect(list.getByRole('option')).toHaveCount(3)
    await expect(list).not.toContainText('@zoe')
    await owner.getByRole('button', { name: 'Select multiple' }).click()
    await list.getByText('@lin.chen', { exact: true }).click()
    await list.getByText('@amir', { exact: true }).click()
    await owner.screenshot({ path: testInfo.outputPath('mentions.png') })
    await owner.getByRole('button', { name: 'Mention 2 members' }).click()
    await expect(input).toHaveValue('Hello @lin.chen @amir ')
    await input.press('Enter')
    await expect(lin.locator('article mark')).toHaveCount(2)
    await expect(lin.locator('article mark.for-you')).toHaveText('@lin.chen')
    await expect(amir.locator('article mark.for-you')).toHaveText('@amir')
    await owner.setViewportSize({ width: 360, height: 740 })
    await input.fill('@li')
    await expect(list.getByRole('option')).toHaveCount(1)
    await input.press('Enter')
    await expect(input).toHaveValue('@lin.chen ')
    await input.clear()
    await owner.getByRole('button', { name: 'Mention members' }).click()
    await expect(list).toBeVisible()
    await owner.screenshot({ path: testInfo.outputPath('mentions-mobile.png') })
    await list.getByText('@all', { exact: true }).click()
    await expect(input).toHaveValue('@all ')
    await input.pressSequentially('Tomorrow?')
    await input.press('Enter')
    for (const page of [lin, amir])
      await expect(page.locator('article').last().locator('mark.for-you')).toHaveText('@all')
    await lin.screenshot({ path: testInfo.outputPath('mentions-received.png') })
    await lin.request.post('/api/groups', { headers, data: { title: 'Other chat' } })
    await lin.locator('aside').getByRole('button', { name: 'Other chat', exact: true }).click()
    await send(owner, 'Ping @lin.chen')
    const groupButton = lin.locator('aside').getByRole('button', { name: /^Book club,/ })
    await expect(groupButton.locator('.unread-dot')).toHaveText('@ 1')
    await groupButton.click()
    await expect(lin.locator('aside .unread-dot')).toHaveCount(0)
  } finally {
    await lin.close()
    await amir.close()
  }
})

test('Group photo, shared card, admin review and public link', async ({
  page: a,
  browser,
  baseURL,
}) => {
  const b = await browser.newPage({ baseURL })
  const c = await browser.newPage({ baseURL })
  try {
    await join(a, 'jules')
    await join(b, 'remy')
    await join(c, 'kai')
    await a.request.post('/api/contacts/remy/request', { headers, data: {} })
    await b.request.post('/api/contacts/jules/accept', { headers, data: {} })
    await a.reload()
    await b.reload()
    await a.getByRole('button', { name: 'Create', exact: true }).click()
    await a.locator('aside').getByRole('button', { name: 'New group' }).click()
    await a.getByLabel('Group name').fill('Studio')
    await a.getByLabel('Description').fill('Meet on Fridays')
    await a.getByText('Create group', { exact: true }).click()
    await expect(a.locator('.group-profile')).toContainText('Meet on Fridays')
    await a.getByLabel('Group photo', { exact: true }).setInputFiles({
      name: 'studio.png',
      mimeType: 'image/png',
      buffer: await a.locator('.group-profile .avatar').screenshot(),
    })
    await expect(a.locator('.group-photo img')).toBeVisible()
    await a.getByRole('button', { name: 'Share group' }).click()
    await a.context().grantPermissions(['clipboard-read', 'clipboard-write'])
    await a.getByText('Copy group link').click()
    await expect(a.getByText('Link copied')).toBeVisible()
    const link = await a.evaluate(() => navigator.clipboard.readText())
    await a.getByRole('button', { name: 'Send REMY' }).click()
    await a.getByRole('button', { name: 'Group details' }).click()
    await b.locator('.group-card').click()
    await expect(b.locator('.group-access')).toContainText('Studio')
    await b.getByText('Request to join').click()
    await expect(b.locator('.group-access')).toContainText('Request sent')
    await a.locator('.group-requests').getByText('Accept').click()
    await b.getByText('Open group', { exact: true }).click()
    await a.locator('.member-grid').getByText('REMY').click()
    await a.getByText('Make admin', { exact: false }).click()
    await expect(a.locator('.member-grid')).toContainText('Admin')
    await c.goto(link)
    await c.getByText('Request to join').click()
    await b.locator('nav').getByText('Requests').click()
    await b.locator('.review-group').click()
    await expect(b.locator('.group-details')).not.toContainText('Edit group')
    await b.locator('.group-requests').getByText('Reject').click()
    await expect(b.locator('.group-requests')).toHaveCount(0)
    await expect(c.locator('.group-access')).toContainText('Your request was declined.')
    await a.getByRole('button', { name: 'Edit group' }).click()
    await a.getByRole('combobox', { name: 'Group access' }).click()
    await a.getByRole('option', { name: /Public/ }).click()
    await a.getByText('Save changes').click()
    await expect(a.locator('.group-profile')).toContainText('Public group')
    await c.reload()
    await c.getByText('Join group', { exact: true }).click()
    await expect(c.locator('main header')).toContainText('Studio')
    await expect(a.locator('.member-grid')).toContainText('KAI')
  } finally {
    await b.close()
    await c.close()
  }
})

test('Verified contacts, direct chat and group membership periods', async ({
  page: a,
  browser,
}) => {
  const b = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  await join(a, 'alex')
  await join(b, 'maya')
  await expect(a.getByText('Live updates')).toBeVisible()
  await a.getByRole('button', { name: 'Create', exact: true }).click()
  await a.locator('aside').getByRole('button', { name: 'Add contact' }).click()
  await a.getByLabel('Exact username').fill('MaYa')
  await a.getByText('Find contact').click()
  await a.getByRole('button', { name: 'Connect', exact: true }).click()
  await b.locator('nav').getByText('Requests').click()
  await b.getByText('Accept', { exact: true }).click()
  await a.getByLabel('Close', { exact: true }).click()
  await b.getByRole('textbox', { name: 'Message', exact: true }).fill('Thinking about it')
  await expect(a.locator('.typing-indicator')).toContainText('MAYA is typing')
  await expect(a.locator('.typing-dots i')).toHaveCount(3)
  await b.getByRole('textbox', { name: 'Message', exact: true }).fill('')
  await expect(a.locator('.typing-indicator')).toHaveCount(0)
  await send(a, 'Meet at eight?')
  await expect(b.locator('article')).toContainText('Meet at eight?')
  await b.reload()
  await expect(b.locator('article')).toHaveCount(1)
  await send(b, 'Yes, see you then!')
  await expect(a.locator('article').last()).toContainText('Yes, see you then!')
  await a.route('**/api/threads/maya/messages', (route) => route.abort(), { times: 1 })
  await a.getByRole('textbox', { name: 'Message', exact: true }).fill('Checking delivery')
  await a.getByRole('button', { name: 'Send', exact: true }).click()
  await a.getByRole('button', { name: 'Check status' }).click()
  await expect(a.getByText(/No confirmation yet/)).toBeVisible()
  await expect(a.locator('article')).toHaveCount(2)
  await a.getByRole('button', { name: 'Retry', exact: true }).click()
  await expect(b.locator('article')).toHaveCount(3)
  await expect(a.locator('article')).toHaveCount(3)
  await a.route('**/api/inbox', (route) => route.abort())
  for (let i = 0; i < 52; i++) {
    const response = await b.request.post('/api/threads/alex/messages', {
      headers,
      data: { body: 'Missed ' + i, requestId: randomUUID() },
    })
    expect(response.ok()).toBeTruthy()
  }
  await a.unroute('**/api/inbox')
  await a.evaluate(() => window.dispatchEvent(new Event('focus')))
  await expect(a.locator('article').last()).toContainText('Missed 51')
  await a.getByRole('button', { name: 'Load earlier unread messages' }).click()
  await expect(a.locator('article')).toHaveCount(55)
  await expect(a.locator('article').nth(3)).toContainText('Missed 0')
  await a.getByRole('button', { name: 'Create', exact: true }).hover()
  await a.getByRole('button', { name: 'New group' }).click()
  await a.getByLabel('Group name').fill('Photo walk')
  await a.getByText('Create group', { exact: true }).click()
  await expect(a.getByRole('dialog', { name: 'Conversation details' })).toBeVisible()
  await a.getByLabel('Close', { exact: true }).click()
  await send(a, 'Before invitation')
  await a.getByTitle('Pin conversation').click()
  await expect(a.locator('.thread').first()).toHaveAccessibleName('Photo walk, pinned')
  await a.reload()
  await expect(a.getByTitle('Unpin conversation')).toBeVisible()
  await a.getByTitle('Unpin conversation').click()
  await expect(a.getByTitle('Pin conversation')).toBeVisible()
  async function invite() {
    await a.getByTitle('Conversation details').click()
    await a.getByRole('button', { name: 'Invite contacts' }).click()
    await expect(a.getByRole('button', { name: 'Invite MAYA' })).toBeVisible()
    await a.getByLabel('Search contacts').fill('maya')
    await a.getByRole('button', { name: 'Invite MAYA' }).click()
    await expect(a.getByRole('button', { name: 'Invited MAYA' })).toBeVisible()
    await a.getByLabel('Close', { exact: true }).click()
    await b.locator('nav').getByText('Requests').click()
    await b.getByText('Join', { exact: true }).click()
    await expect(b.locator('main header')).toContainText('Photo walk')
    await expect(b.locator('article')).toHaveCount(0)
  }
  await invite()
  await b.getByRole('textbox', { name: 'Message', exact: true }).fill('A group draft')
  await expect(a.locator('.typing-indicator')).toContainText('MAYA is typing')
  await b.getByRole('textbox', { name: 'Message', exact: true }).fill('')
  await expect(a.locator('.typing-indicator')).toHaveCount(0)
  await send(b, 'First admission')
  await expect(a.getByText('First admission', { exact: true }).first()).toBeVisible()
  await a.getByTitle('Conversation details').click()
  await a.locator('.member-grid').getByRole('button', { name: 'MAYA' }).click()
  a.once('dialog', (d) => d.accept())
  await a.getByRole('button', { name: 'Remove', exact: true }).click()
  await expect(b.getByText('Photo walk')).toHaveCount(0)
  await expect(b.getByText('Conversation no longer available.')).toBeVisible()
  await a.getByLabel('Close', { exact: true }).click()
  await invite()
  await send(a, 'Second admission')
  await expect(b.locator('article')).toHaveCount(1)
  await b.setViewportSize({ width: 320, height: 680 })
  await b
    .locator('aside')
    .getByRole('button', { name: /^Photo walk/ })
    .click()
  await expect(b.locator('article')).toContainText('Second admission')
  await b.locator('aside').getByRole('button', { name: /^ALEX/ }).click()
  await send(a, 'Meet outside the studio')
  await expect(b.locator('.arrival')).toContainText('Meet outside the studio')
  await expect(b.locator('main header')).toContainText('ALEX')
  await expect(b.locator('.unread-dot')).toHaveText('1')
  await b.keyboard.press('Escape')
  await expect(b.locator('.arrival')).toHaveCount(0)
  await expect(b.locator('.unread-dot')).toHaveText('1')
  expect(await b.evaluate(() => document.body.scrollWidth)).toBe(320)
  await b.close()
})

let reviewerRegistered = false
async function openReviewer(page: Page) {
  if (reviewerRegistered) {
    await page.goto('/')
    await login(page, 'owner')
  } else {
    await join(page, 'owner')
    reviewerRegistered = true
  }
}

test('Notification studio publishes read-only cards through the application API', async ({
  page,
}, info) => {
  await openReviewer(page)
  await page.getByTitle('Account settings').click()
  await page.getByText('Notification studio').click()
  const studio = page.getByRole('dialog')
  await studio.getByLabel('Application name').fill('Build bot')
  await studio.getByText('Create application', { exact: true }).click()
  await studio.getByRole('button', { name: 'Profile', exact: true }).click()
  await studio.getByLabel('Channel name').fill('Builds')
  await studio.getByLabel('Description').fill('Deployment updates')
  await expect(studio.getByLabel('Format')).toHaveValue('standard')
  await expect(studio.getByText('Design', { exact: true })).toHaveCount(0)
  const saveChannel = page.waitForResponse((r) => r.url().endsWith('/notification-studio/save'))
  await studio.getByRole('button', { name: 'Save channel' }).click()
  const channel = await (await saveChannel).json()
  expect(channel.templateId).toBeUndefined()
  await expect(studio.locator('pre')).toContainText(channel.channelId)
  await expect(studio.locator('pre')).not.toContainText('templateId')
  await expect(studio.locator('.nt-standard')).toContainText('New issue assigned')
  await page.screenshot({ path: info.outputPath('standard-example.png') })
  await studio.getByLabel('Format').selectOption({ label: '+ New template' })
  await studio.getByText('Design', { exact: true }).click()
  await studio.getByRole('button', { name: 'Divider', exact: true }).click()
  await expect(studio.getByLabel('Row 2 column 1 divider')).toBeVisible()
  await studio.getByRole('button', { name: 'Undo' }).click()
  await expect(studio.getByLabel('Row 2 column 1 text')).toBeVisible()
  await studio.getByTitle('Columns 8/4').click()
  await studio
    .getByRole('button', { name: 'Progress', exact: true })
    .dragTo(studio.getByLabel('Row 1 column 2 empty'))
  await expect(studio.getByLabel('Row 1 column 2 progress')).toContainText('65%')
  await studio.getByTitle('Align right').click()
  await studio.getByLabel('Width', { exact: true }).press('ArrowLeft')
  await page.screenshot({ path: info.outputPath('builder.png') })
  await studio.getByText('Preview', { exact: true }).click()
  await expect(studio.locator('.nt-card')).toContainText('Release ready')
  const response = page.waitForResponse((r) => r.url().endsWith('/notification-studio/save'))
  await studio.getByText('Save template').click()
  const saved = await response
  expect(saved.ok(), await saved.text()).toBeTruthy()
  const ids = await saved.json()
  await studio.getByText('API JSON', { exact: true }).click()
  await expect(studio.locator('pre').first()).toContainText(ids.templateId)
  await studio.getByText('Access', { exact: true }).click()
  await studio.getByText('Issue token').click()
  const token = await studio.getByLabel('Application token').inputValue()
  await studio.getByLabel('Close', { exact: true }).click()
  await page.request.post('/api/groups', { headers, data: { title: 'Other chat' } })
  const other = page.locator('aside').getByRole('button', { name: 'Other chat', exact: true })
  await other.click()
  async function publish(eventId: string) {
    const response = await page.request.post('/api/v1/notifications', {
      headers: { Authorization: 'Bearer ' + token },
      data: {
        ...ids,
        recipientId: 'owner',
        eventId,
        data: { title: eventId, summary: 'All checks passed', owner: 'Sam', status: 'Ready' },
      },
    })
    expect(response.ok(), await response.text()).toBeTruthy()
  }
  // Keep the pointer off the dock so a hover tooltip doesn't replace the incoming preview.
  await page.getByRole('textbox', { name: 'Message', exact: true }).click()
  const standard = await page.request.post('/api/v1/notifications', {
    headers: { Authorization: 'Bearer ' + token },
    data: {
      channelId: channel.channelId,
      recipientId: 'owner',
      eventId: 'issue-42',
      title: 'New issue assigned',
      description: 'Fix the email verification issue',
      fields: [
        { label: 'Issue', value: 'DEV-1024' },
        { label: 'Assigned by', value: 'Alex Wong' },
      ],
      status: { text: 'In progress', variant: 'warning' },
      progress: 0,
      footer: 'Engineering',
    },
  })
  expect(standard.ok(), await standard.text()).toBeTruthy()
  await expect(page.locator('.arrival')).toContainText('New issue assigned · DEV-1024')
  await page.getByTitle('Search chats').click()
  const thread = page.locator('aside .thread').filter({ hasText: 'Builds' })
  await expect(thread).toContainText('New issue assigned · DEV-1024')
  await thread.click()
  await expect(page.locator('main')).toContainText('Deployment updates')
  const card = page.locator('main .nt-standard')
  await expect(card.locator('dt')).toHaveText(['Issue', 'Assigned by'])
  await expect(card.locator('dd')).toHaveText(['DEV-1024', 'Alex Wong'])
  await expect(card.locator('.nt-badge.warning')).toHaveText('In progress')
  await expect(card.getByRole('progressbar')).toHaveAttribute('value', '0')
  await expect(card).toContainText('Engineering')
  await page.screenshot({ path: info.outputPath('standard-card.png') })
  await expect(page.getByRole('textbox', { name: 'Message', exact: true })).toHaveCount(0)
  await page.getByTitle('Mute notifications').click()
  await page.getByTitle('Pin conversation').click()
  await expect(page.getByTitle('Unpin conversation')).toBeVisible()
  await other.click()
  await publish('Build 43')
  await expect(thread).toContainText('Muted')
  await expect(thread).toHaveAttribute('aria-label', /1 unread messages, muted, pinned/)
  await expect(thread).not.toContainText('Build 43')
  await thread.click()
  await page.reload()
  await expect(page.locator('main .nt-card')).toHaveCount(2)
  await expect(page.locator('main .nt-card').last()).toContainText('All checks passed')
  await expect(page.locator('main .nt-card').last().locator('progress')).toHaveAttribute(
    'value',
    '65',
  )
  await page.setViewportSize({ width: 390, height: 844 })
  await expect(card).toContainText('DEV-1024')
  expect(await card.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBeTruthy()
  await page.screenshot({ path: info.outputPath('notifications.png') })
  await page.getByTitle('Unmute notifications').click()
  await page.getByTitle('Unpin conversation').click()
  await expect(page.getByTitle('Pin conversation')).toBeVisible()
})

test('Notification studio lets maintainers manage recipients without sharing tokens', async ({
  page,
  browser,
  baseURL,
}, info) => {
  const robin = await browser.newPage({ baseURL })
  try {
    await openReviewer(page)
    await page.getByTitle('Account settings').click()
    await join(robin, 'robin')
    await robin.getByTitle('Account settings').click()
    await expect(robin.getByText('Notification studio')).toHaveCount(0)
    const created = await page.request.post('/api/notification-studio/application', {
      headers,
      data: { action: 'create', name: 'Release team', recipients: ['owner'] },
    })
    const { id } = await created.json()
    const saved = await page.request.post('/api/notification-studio/save', {
      headers,
      data: { appId: id, profile: { name: 'Release notes' } },
    })
    expect(saved.ok()).toBeTruthy()
    await page.getByText('Notification studio').click()
    const admin = page.getByRole('dialog', { name: 'Notification studio' })
    await admin.getByLabel('Application').selectOption(id)
    await admin.getByRole('button', { name: 'Maintainers' }).click()
    await admin.getByLabel('Relay username').fill('@robin')
    await admin.getByText('Add maintainer').click()
    await expect(admin.getByRole('button', { name: 'Remove @robin' })).toBeVisible()
    await page.screenshot({ path: info.outputPath('maintainers.png') })
    await admin.getByRole('button', { name: 'Recipients', exact: true }).click()
    await expect(admin.getByText('1 recipient', { exact: true })).toBeVisible()
    await robin.getByText('Notification studio').click()
    const editor = robin.getByRole('dialog', { name: 'Notification studio' })
    await expect(editor.getByLabel('Application').locator('option')).toHaveCount(1)
    await expect(editor.getByRole('button', { name: 'Access', exact: true })).toHaveCount(0)
    await editor.getByRole('button', { name: 'Recipients', exact: true }).click()
    await expect(editor.getByText('@owner', { exact: true })).toBeVisible()
    await expect(editor.getByText('Issue token')).toHaveCount(0)
    const search = editor.getByLabel('Search recipients')
    await search.fill('robin')
    await expect(editor.getByText('No matching recipients')).toBeVisible()
    await search.fill('@OwN')
    await expect(editor.getByText('@owner', { exact: true })).toBeVisible()
    await search.clear()
    await editor
      .getByLabel('Recipient usernames')
      .fill(Array.from({ length: 101 }, (_, i) => 'user' + i).join(','))
    await expect(editor.getByText('Add up to 100 recipients per request.')).toBeVisible()
    await expect(editor.getByRole('button', { name: 'Add recipients', exact: true })).toBeDisabled()
    await editor.getByLabel('Recipient usernames').fill('@robin')
    await editor.getByRole('button', { name: 'Add recipient', exact: true }).click()
    await expect(editor.getByRole('button', { name: 'Remove @robin' })).toBeVisible()
    await robin.screenshot({ path: info.outputPath('recipients.png') })
    // The reviewer still sees the original list. Removing owner must preserve Robin's addition.
    await expect(admin.getByText('@robin', { exact: true })).toHaveCount(0)
    page.once('dialog', (d) => d.accept())
    await admin.getByRole('button', { name: 'Remove @owner' }).click()
    await expect(admin.getByText('@robin', { exact: true })).toBeVisible()
    await expect(admin.getByText('@owner', { exact: true })).toHaveCount(0)
    robin.once('dialog', (d) => d.accept())
    await editor.getByRole('button', { name: 'Remove @robin' }).click()
    await expect(editor.getByText('No recipients yet')).toBeVisible()
    page.once('dialog', (d) => d.accept())
    await admin.getByRole('button', { name: 'Remove @robin' }).click()
    await expect(admin.getByText('@robin was already removed')).toBeVisible()
    await admin.getByLabel('Recipient usernames').fill('@owner')
    await admin.getByRole('button', { name: 'Add recipient', exact: true }).click()
    await expect(admin.getByText('1 recipient added')).toBeVisible()
    await editor.getByLabel('Recipient usernames').fill('@owner, @robin')
    await editor.getByRole('button', { name: 'Add recipients', exact: true }).click()
    await expect(editor.getByText('1 recipient added')).toBeVisible()
    await expect(editor.getByText('2 recipients')).toBeVisible()
    await editor.getByLabel('Recipient usernames').fill('@robin')
    await editor.getByRole('button', { name: 'Add recipient', exact: true }).click()
    await expect(editor.getByText('Already on the recipient list')).toBeVisible()
    await editor.getByRole('button', { name: 'Profile', exact: true }).click()
    await editor.getByLabel('Channel name').fill('Release updates')
    await editor.getByText('Save channel').click()
    await expect(editor.getByText('Channel saved')).toBeVisible()
    await admin.getByRole('button', { name: 'Profile', exact: true }).click()
    await admin.getByLabel('Channel name').fill('Outdated')
    await admin.getByText('Save channel').click()
    await expect(admin.getByRole('alert')).toContainText('channel changed')
    page.once('dialog', (d) => d.accept())
    await admin.getByRole('button', { name: 'Reload latest changes' }).click()
    await expect(admin.getByLabel('Channel name')).toHaveValue('Release updates')
    await admin.getByText('Maintainers', { exact: true }).click()
    page.once('dialog', (d) => d.accept())
    await admin.getByRole('button', { name: 'Remove @robin' }).click()
    await expect(editor.getByRole('alert')).toContainText('no longer have access')
    await expect(editor.getByLabel('Channel name')).toHaveCount(0)
  } finally {
    await robin.close()
  }
})

test('Report, restricted evidence, suspension and independent appeal', async ({
  page: a,
  browser,
}) => {
  const reviewer = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  const subject = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  await join(a, 'iris')
  await join(subject, 'noah')
  await openReviewer(reviewer)
  await reviewer.getByTitle('Account settings').click()
  await expect(reviewer.getByText('Review queue')).toBeVisible()
  expect((await reviewer.request.get('/api/operations', { headers })).ok()).toBeTruthy()
  expect((await a.request.get('/api/operations', { headers })).status()).toBe(409)
  await expect(subject.getByText('Live updates')).toBeVisible()
  const post = async (p: Page, path: string, data: object) => {
    const res = await p.request.post('/api/support' + path, { headers, data })
    expect(res.status(), await res.text()).toBe(200)
    return res
  }
  await a.getByTitle('Account settings').click()
  await a.getByText('Support & my cases').click()
  await a.getByLabel('Username to report').fill('noah')
  const category = a.getByRole('combobox', { name: 'Category' })
  await category.click()
  await a.getByRole('option', { name: /^Threats/ }).click()
  await a.getByLabel('Details for the assigned reviewer').fill('Controlled test')
  const report = a.waitForResponse(
    (r) => r.url().endsWith('/api/support') && r.request().method() === 'POST',
  )
  await a.getByText('Submit report').click()
  const { ref } = await (await report).json()
  expect((await subject.request.get('/api/support/' + ref, { headers })).ok()).toBeFalsy()
  await reviewer.getByText('Review queue').click()
  await reviewer.locator('button.case').filter({ hasText: ref }).click()
  await expect(reviewer.getByText('Report · Threats')).toBeVisible()
  await reviewer.getByLabel('Outcome sent to requester').fill('Reviewed')
  await reviewer.getByText('Record decision').click()
  await expect(reviewer.getByRole('alert')).toContainText('Choose a decision')
  const action = reviewer.getByRole('combobox', { name: 'Action' })
  await action.press('Enter')
  await action.press('End')
  await action.press('Enter')
  await expect(action).toContainText('Suspend permanently')
  await reviewer.getByText('Record decision').click()
  await expect(subject.getByText('Welcome back')).toBeVisible()
  await login(subject, 'noah')
  await expect(subject.getByText('Account suspended')).toBeVisible()
  await subject.getByLabel('Details for the assigned reviewer').fill('Please review')
  await subject.getByText('Submit appeal').click()
  await expect(subject.getByRole('status')).toContainText('Received')
  const appeal = (
    await (await reviewer.request.get('/api/support/queue', { headers })).json()
  ).find((t: any) => t.kind === 'Appeal')
  await post(reviewer, '/' + appeal.ref, { action: 'claim' })
  await post(reviewer, '/' + appeal.ref, { action: 'approve', outcome: 'Restored' })
  await subject.reload()
  await login(subject, 'noah')
  await expect(subject.getByText('Live updates')).toBeVisible()
  await reviewer.close()
  await subject.close()
})

test('Profile editing, deactivation, verified recovery and resetting a password', async ({
  page,
}) => {
  const handle = 'taylor'
  const email = handle + '@relay.test'
  await join(page, handle)
  await page.getByTitle('Account settings').click()
  await page.getByRole('button', { name: 'Profile', exact: true }).click()
  await page.getByLabel('Display name').fill('Taylor Tan')
  await page.getByLabel('Bio').fill('Testing messages in 中文')
  await page.getByText('Save profile').click()
  await expect(page.getByRole('status')).toContainText('Profile saved')
  await page.getByText('Delete', { exact: true }).click()
  await page.getByLabel('Current password', { exact: true }).fill(password)
  await page.getByRole('checkbox').check()
  page.once('dialog', (d) => d.accept())
  await page.getByText('Deactivate account', { exact: true }).click()
  await expect(page.getByText('Welcome back')).toBeVisible()
  async function proof() {
    await page.getByLabel('Email', { exact: true }).fill(email)
    await page.getByText('Send verification code').click()
    await expect(page.getByRole('status')).toContainText('Check your inbox')
    const inbox = await (await page.request.get(mail + '/messages')).json()
    const id = inbox.messages.find((m: any) => m.To[0].Address === email).ID
    const body = (await (await page.request.get(mail + '/message/' + id)).json()).Text
    await page.getByLabel('Verification code', { exact: true }).fill(body.match(/code is (\w+)/)[1])
  }
  await page.getByText('Restore account', { exact: true }).click()
  await proof()
  await page.getByRole('button', { name: 'Restore account' }).click()
  await page.getByText('Forgot password?').click()
  await proof()
  const fresh = page.locator('[name=password]')
  const checks = page.locator('.password-checks li')
  const pending = checks.getByRole('img', { name: 'Not met' })
  const completed = checks.getByRole('img', { name: 'Met', exact: true })
  await expect(pending).toHaveCount(5)
  await expect(checks.filter({ hasText: 'Not met' })).toHaveCount(0)
  await fresh.fill('River12 ')
  await expect(pending).toHaveCount(1)
  await expect(completed).toHaveCount(4)
  await expect(checks.last().getByRole('img', { name: 'Not met' })).toBeVisible()
  expect(await fresh.evaluate((input: HTMLInputElement) => input.checkValidity())).toBe(false)
  await fresh.fill('Zb9#' + 'x'.repeat(125))
  expect(await fresh.evaluate((input: HTMLInputElement) => input.checkValidity())).toBe(false)
  const updated = 'Zb9#' + randomUUID().slice(0, 4)
  await fresh.fill(updated)
  await expect(pending).toHaveCount(0)
  await expect(completed).toHaveCount(5)
  await expect(checks.getByText('Met', { exact: true })).toHaveCount(0)
  expect(await fresh.evaluate((input: HTMLInputElement) => input.checkValidity())).toBe(true)
  const confirmation = page.locator('[name=confirm]')
  const indicator = page.locator('.password-match')
  await expect(indicator).toBeEmpty()
  await confirmation.fill(updated + ' ')
  await expect(indicator).toHaveText('Passwords do not match')
  expect(await confirmation.evaluate((input: HTMLInputElement) => input.checkValidity())).toBe(
    false,
  )
  await confirmation.fill(updated)
  await expect(indicator).toHaveText('Passwords match')
  await fresh.fill(updated + 'x')
  await expect(indicator).toHaveText('Passwords do not match')
  await fresh.fill(updated)
  await expect(indicator).toHaveText('Passwords match')
  await page.getByRole('button', { name: 'Reset password' }).click()
  await page.getByLabel('Username or email').fill(email)
  await page.locator('[name=password]').fill(updated)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByTitle('Account settings')).toContainText('Taylor Tan')
})
