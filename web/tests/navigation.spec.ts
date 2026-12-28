import { test, expect, type Page } from '@playwright/test'

async function conversations(page: Page, unread = 3) {
  const message = {
    id: 1,
    name: 'Maya Chen',
    author: 'maya',
    body: 'Coffee this weekend?',
    requestId: 'd1b7a526-f4da-429c-ae54-b47ec2c93048',
    time: Date.now(),
  }
  const inbox = {
    self: { handle: 'alex', display_name: 'Alex Morgan', email: 'alex@relay.test' },
    topic: 'navigation-test',
    invites: [],
    threads: Array.from({ length: 24 }, (_, i) => ({
      peer: i === 0 ? 'maya' : 'contact' + i,
      title: i === 0 ? 'Maya Chen' : 'Contact ' + i,
      state: 'connected',
      seen: 0,
      unread: i === 1 ? unread : 0,
      messages: [{ ...message, author: i === 0 ? 'maya' : 'contact' + i, name: 'Contact ' + i }],
    })),
  }
  const requests: string[] = []
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname
    requests.push(path)
    await route.fulfill({
      contentType: 'application/json',
      body: JSON.stringify(
        path === '/api/auth/info'
          ? { local: false, support: 'support@relay.test' }
          : path === '/api/inbox'
            ? inbox
            : path === '/api/account/devices' || path === '/api/emoji'
              ? []
              : {},
      ),
    })
  })
  await page.route('**/events/**', (route) => route.abort())
  await page.goto('/')
  await expect(page.locator('main header')).toContainText('Maya Chen')
  return { requests, inbox }
}

test('Avatar previews preserve unread state and support hover, keyboard and dismissal', async ({
  page,
}) => {
  const { requests } = await conversations(page)
  const avatar = page
    .locator('aside')
    .getByRole('button', { name: 'Contact 1, 3 unread messages', exact: true })
  await expect(avatar.locator('.unread-dot')).toBeVisible()
  await expect(avatar.locator('.unread-dot')).toHaveText('3')
  await avatar.hover()
  await expect(page.getByRole('tooltip')).toContainText('Coffee this weekend?')
  await expect(page.getByRole('tooltip')).toContainText('3 unread')
  await expect(page.locator('main header')).toContainText('Maya Chen')
  expect(requests.some((path) => path.startsWith('/api/threads/contact1/'))).toBe(false)
  await page.mouse.move(5, 400)
  await expect(page.getByRole('tooltip')).toHaveCount(0)
  await avatar.focus()
  await expect(page.getByRole('tooltip')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('tooltip')).toHaveCount(0)
  await expect(avatar.locator('.unread-dot')).toBeVisible()
  await avatar.click()
  await expect(page.locator('main header')).toContainText('Contact 1')
})

async function groupChat(page: Page) {
  const { inbox } = await conversations(page)
  const team = Object.assign(inbox.threads[1], {
    peer: 'g-team',
    title: 'Book club',
    muted: true,
    unreadMention: true,
    members: [
      inbox.self,
      { handle: 'maya', display_name: 'Maya Chen', status: '☕ On a break' },
      { handle: 'sam', display_name: 'Sam' },
    ],
  })
  Object.assign(team.messages[0], {
    author: 'maya',
    name: 'Maya Chen',
    body: 'Tuesday works',
    mentions: [{ start: 0, end: 7, you: false }],
    receipt: { read: 1, unread: 1 },
  })
  const refresh = () => page.evaluate(() => window.dispatchEvent(new Event('focus')))
  await refresh()
  const avatar = page.locator('aside .thread').filter({ has: page.locator('.avatar-group') })
  await expect(avatar).toHaveCount(1)
  return { team, avatar, refresh, inbox }
}

test('Contact details keep the profile legible and actions separate on narrow screens', async ({
  page,
}) => {
  const { inbox } = await conversations(page)
  const contact = inbox.threads[0]
  Object.assign(contact, { status: 'On a break', description: 'Coffee and long walks.' })
  await page.route('**/api/calendar**', (route) => route.fulfill({ json: [] }))
  await page.route('**/api/threads/maya/pin', async (route) => {
    Object.assign(contact, { pinnedAt: route.request().postDataJSON().pinned ? Date.now() : 0 })
    await route.fulfill({ body: '' })
  })
  await page.evaluate(() => window.dispatchEvent(new Event('focus')))
  await page.getByTitle('Conversation details').click()
  const panel = page.getByRole('dialog', { name: 'Conversation details' })
  const profile = panel.getByRole('heading', { name: 'Maya Chen' })
  await expect(panel).toContainText('On a break')
  await expect(panel).toContainText('Coffee and long walks.')
  for (const width of [1280, 768, 390, 320]) {
    await page.setViewportSize({ width, height: 680 })
    await expect(profile).toBeVisible()
    expect(
      await profile.evaluate(
        (el) => el.clientHeight <= parseFloat(getComputedStyle(el).lineHeight) + 1,
      ),
    ).toBe(true)
    expect(await panel.locator('section').evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(
      true,
    )
  }
  const pin = panel.getByRole('switch', { name: 'Pin conversation' })
  await pin.click()
  await expect(pin).toBeChecked()
  await expect(panel.getByRole('button', { name: 'Remove contact' })).toBeVisible()
  await expect(panel.getByRole('button', { name: 'Block contact' })).toBeVisible()
  const availability = page.waitForRequest('**/api/calendar/availability?peer=maya&**')
  await panel.getByRole('button', { name: /View availability/ }).click()
  await availability
  await expect(page.getByRole('dialog', { name: 'Calendar', exact: true })).toBeVisible()
})

test('Group details expand the member grid and share mute state with the chat header', async ({
  page,
}) => {
  const { team, avatar } = await groupChat(page)
  for (let i = 0; i < 12; i++)
    team.members.push({ handle: 'friend' + i, display_name: 'Friend ' + i })
  await page.route('**/api/threads/g-team/mute', async (route) => {
    team.muted = route.request().postDataJSON().muted
    await route.fulfill({ body: '' })
  })
  await page.evaluate(() => window.dispatchEvent(new Event('focus')))
  await avatar.click()
  await page.setViewportSize({ width: 320, height: 680 })
  await page.getByTitle('Conversation details').click()
  const panel = page.getByRole('dialog', { name: 'Conversation details' })
  await expect(panel.getByRole('button', { name: 'Edit group' })).toHaveCount(0)
  await panel.getByRole('button', { name: 'View all 15 members' }).click()
  await expect(panel.locator('.member-grid button')).toHaveCount(15)
  const member = panel.getByRole('button', { name: 'Friend 11' })
  await member.click()
  await expect(member).toHaveAttribute('aria-pressed', 'true')
  await expect(panel.locator('.group-member-info')).toContainText('@friend11')
  const mute = panel.getByRole('switch', { name: 'Mute group' })
  await expect(mute).toBeChecked()
  await mute.click()
  await expect(mute).not.toBeChecked()
  await panel.getByRole('button', { name: 'Close', exact: true }).click()
  await expect(page.getByTitle('Mute group')).toBeVisible()
})

test('Muted group hides ordinary previews despite an earlier unread mention', async ({ page }) => {
  const { team, avatar, refresh } = await groupChat(page)
  await avatar.hover()
  await expect(page.getByRole('tooltip')).toContainText('Muted')
  await expect(page.getByRole('tooltip')).not.toContainText('Tuesday works')
  await expect(avatar).toHaveAccessibleName(/muted/i)
  await page.getByTitle('Search chats').click()
  await expect(avatar).not.toContainText('Tuesday works')
  await page.getByTitle('Collapse chats').click()
  await page.mouse.move(500, 200)
  const latest = team.messages[0]
  Object.assign(latest, { id: 2, body: 'Ordinary update' })
  team.unread++
  await refresh()
  await expect(avatar).toHaveAccessibleName(/4 unread messages, mentioned you/)
  await expect(page.locator('.arrival')).toHaveCount(0)
  Object.assign(latest, {
    id: 3,
    body: '@all Surprise!',
    mentions: [{ start: 0, end: 4, you: true }],
  })
  await refresh()
  await expect(page.locator('.arrival')).toContainText('@all Surprise!')
  await avatar.hover()
  await expect(page.getByRole('tooltip')).toContainText('@all Surprise!')
  await page.getByTitle('Search chats').click()
  await expect(avatar).toContainText('@all Surprise!')
})

test('Group mute toggles only the current membership and keeps history visible', async ({
  page,
}) => {
  const { team, avatar } = await groupChat(page)
  await page.route('**/api/threads/g-team/mute', async (route) => {
    expect(route.request().method()).toBe('POST')
    team.muted = route.request().postDataJSON().muted
    await route.fulfill({ body: '' })
  })
  await avatar.click()
  await expect(page.locator('article')).toContainText('Tuesday works')
  await expect(page.getByRole('button', { name: 'Unmute group', exact: true })).toBeVisible()
  await page.getByRole('button', { name: 'Unmute group', exact: true }).click()
  await expect(avatar).not.toHaveAccessibleName(/muted/i)
  await avatar.hover()
  await expect(page.getByRole('tooltip')).toContainText('Tuesday works')
  await page.getByRole('button', { name: 'Mute group', exact: true }).click()
  await expect(avatar).toHaveAccessibleName(/muted/i)
})

test('Group read counts update in place including all read', async ({ page }) => {
  const { team, avatar, refresh } = await groupChat(page)
  await avatar.click()
  await expect(page.locator('article')).toContainText('1 read · 1 unread')
  Object.assign(team.messages[0], { receipt: { read: 2, unread: 0 } })
  await refresh()
  await expect(page.locator('article')).toContainText('All read')
  await expect(page.locator('article')).not.toContainText('1 unread')
})

test('Group chat and contact names display the current status', async ({ page }) => {
  const { avatar, inbox, refresh } = await groupChat(page)
  Object.assign(inbox.threads[0], { status: '☕ On a break' })
  await refresh()
  await expect(page.locator('main header')).toContainText('☕ On a break')
  await page.setViewportSize({ width: 320, height: 700 })
  const name = page.locator('main header .conversation-heading strong')
  expect(await name.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true)
  await avatar.click()
  await expect(page.locator('article .author')).toContainText('☕ On a break')
  await expect(page.getByTitle('Unmute group')).toBeVisible()
  expect(await page.evaluate(() => document.body.scrollWidth)).toBe(320)
})

test('Group chat can save received badge messages', async ({ page }) => {
  const { team, avatar, refresh } = await groupChat(page)
  Object.assign(team.messages[0], { body: 'Nice one', emojiColor: '#4876cb', mentions: [] })
  await refresh()
  await avatar.click()
  await page.getByRole('button', { name: 'Save emoji Nice one' }).click()
  await expect(page.getByRole('button', { name: 'Saved emoji Nice one' })).toBeDisabled()
})

test('Custom reactions can be saved independently on a narrow group chat', async ({ page }) => {
  const { team, avatar, refresh } = await groupChat(page)
  const emoji = 'Wonderful moment'
  const users = [{ handle: 'sam', name: 'Sam' }]
  Object.assign(team.messages[0], {
    reactions: ['#ffbc75', '#4876cb'].map((color) => ({ emoji, color, users })),
  })
  await refresh()
  await page.setViewportSize({ width: 320, height: 700 })
  await avatar.click()
  const bar = page.getByRole('group', { name: 'Message reactions' })
  const save = bar.getByRole('button', { name: 'Save emoji ' + emoji })
  await expect(save).toHaveCount(2)
  await expect(save.first()).toBeInViewport()
  expect(await bar.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  await save.first().press('Enter')
  await expect(bar.getByRole('button', { name: 'Saved emoji ' + emoji })).toBeDisabled()
  await expect(save).toHaveCount(1)
  await expect(save).toBeEnabled()
})

test('Removing a custom emoji can be retried and undone in the composer', async ({ page }) => {
  await conversations(page)
  const badge = { emoji: 'Wonderful moment', color: '#4876cb' }
  await page.route('**/api/emoji', (route) =>
    route.fulfill({ json: route.request().method() === 'GET' ? [badge] : {} }),
  )
  await page.route(
    '**/api/emoji/remove',
    (route) => route.fulfill({ status: 409, json: { error: 'Please retry.' } }),
    { times: 1 },
  )
  await page.getByRole('button', { name: 'Insert emoji' }).click()
  const picker = page.getByRole('dialog', { name: 'Choose emoji' })
  await picker.getByRole('button', { name: 'Custom', exact: true }).click()
  const pick = picker.getByRole('button', { name: badge.emoji, exact: true })
  const remove = picker.getByRole('button', { name: 'Remove Wonderful moment from my emoji' })
  await page.mouse.move(0, 0)
  await expect(remove).toHaveCSS('opacity', '0')
  await pick.focus()
  await page.keyboard.press('Tab')
  await expect(remove).toBeFocused()
  await expect(remove).toHaveCSS('opacity', '1')
  await remove.press('Enter')
  await expect(picker.getByRole('alert')).toHaveText('Please retry.')
  await pick.hover()
  await remove.click()
  await expect(picker.getByText('No saved emoji.')).toBeVisible()
  const undo = picker.getByRole('button', { name: 'Undo' })
  await expect(undo).toBeFocused()
  await undo.press('Enter')
  await expect(remove).toBeEnabled()
  await expect(pick).toBeFocused()
})

test('Large unread counts remain readable and expose the full count', async ({ page }) => {
  await conversations(page, 124)
  const avatar = page
    .locator('aside')
    .getByRole('button', { name: 'Contact 1, 124 unread messages', exact: true })
  await expect(avatar.locator('.unread-dot')).toHaveText('99+')
})

test('Vertical avatars filter and scroll without widening the page', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 760 })
  await conversations(page)
  await expect(page.locator('nav')).toBeVisible()
  expect(
    await page.locator('.avatar-scroll').evaluate((el) => el.scrollHeight > el.clientHeight),
  ).toBeTruthy()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(320)
  await page.getByTitle('Search chats').click()
  await page.getByRole('button', { name: /^Unread/ }).click()
  await expect(page.locator('.thread')).toHaveCount(1)
  await page.getByRole('button', { name: 'All messages', exact: true }).click()
  await expect(page.locator('.thread')).toHaveCount(24)
  await page.getByLabel('Find a conversation').fill('Contact 23')
  await expect(page.locator('.thread')).toHaveCount(1)
})

test('Theme persists and the full-height dock has one hover and keyboard disclosure', async ({
  page,
}) => {
  await page.emulateMedia({ colorScheme: 'light' })
  await conversations(page)
  await page.getByTitle('Switch to dark mode').click()
  await page.reload()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')
  await page.getByTitle('Switch to light mode').click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'light')
  const create = page.getByRole('button', { name: 'Create', exact: true })
  const options = page.getByRole('group', { name: 'Create options' })
  await expect(create).toHaveCount(1)
  await expect(options).toBeHidden()
  await create.hover()
  await expect(options.getByRole('button')).toHaveText(['Add contact', 'New group'])
  await options.getByText('Add contact').hover()
  await page.mouse.move(5, 5)
  await expect(options).toBeHidden()
  await page.getByTitle('Search chats').click()
  await create.focus()
  await page.keyboard.press('Enter')
  await page.keyboard.press('Tab')
  await expect(options.getByText('Add contact')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(create).toBeFocused()
  await expect(options).toBeHidden()
  await expect(page.getByTitle('Collapse chats')).toBeVisible()
})

test('New arrivals lead regular chats while pins stay visible above the divider', async ({
  page,
}) => {
  const { inbox } = await conversations(page)
  const rail = page.getByRole('group', { name: 'Other chats' })
  const rows = page.locator('aside .thread')
  const divider = page.locator('aside hr.pin-divider')
  await expect(divider).toHaveCount(0)
  const refresh = () => page.evaluate(() => window.dispatchEvent(new Event('focus')))
  Object.assign(inbox.threads[0], { pinnedAt: Date.now() })
  await refresh()
  await expect(rows.first()).toHaveAccessibleName('Maya Chen, pinned')
  await expect(divider).toBeVisible()
  await rail.evaluate((el) => {
    el.scrollTop = el.scrollHeight
  })
  await expect(rows.first()).toBeInViewport()
  await expect(rows.nth(1)).not.toBeInViewport()
  for (const [id, index] of [
    [2, 23],
    [3, 5],
    [4, 23],
  ]) {
    const t = inbox.threads[index]
    t.messages.push({ ...t.messages[0], id, body: 'Update ' + id })
    t.unread++
    await refresh()
    await expect(rows.first()).toHaveAccessibleName('Maya Chen, pinned')
    await expect(rows.nth(1)).toHaveAccessibleName(
      'Contact ' + index + ', ' + t.unread + ' unread messages',
    )
    await expect(rows.nth(1)).toBeInViewport()
    await expect(page.locator('.arrival')).toContainText('Update ' + id)
    await expect(page.locator('main header')).toContainText('Maya Chen')
  }
  await expect(rows).toHaveCount(24)
  await expect(rows.nth(2)).toHaveAccessibleName('Contact 5, 1 unread messages')
  await page.getByTitle('Search chats').click()
  await expect(rows.first()).toContainText('Maya Chen')
  await expect(divider).toBeVisible()
  await expect(rows.nth(1)).toContainText('Update 4')
  await page.getByRole('button', { name: 'Pinned', exact: true }).click()
  await expect(divider).toHaveCount(0)
  await expect(rows).toHaveCount(1)
  await expect(rows.first()).toContainText('Maya Chen')
  await page.getByTitle('Collapse chats').click()
  inbox.threads.splice(1)
  await refresh()
  await expect(rows).toHaveCount(1)
  const dock = (await page.locator('aside').boundingBox())!
  const main = (await page.locator('main').boundingBox())!
  expect(dock.y).toBeCloseTo(main.y)
  expect(dock.height).toBeCloseTo(main.height)
  const plus = (await page.locator('.create-trigger').boundingBox())!
  expect(dock.y + dock.height - plus.y - plus.height).toBeLessThan(24)
})

test('Pinned chats sort independently, stay scrollable and lose the divider after unpinning', async ({
  page,
}) => {
  await page.setViewportSize({ width: 390, height: 760 })
  const { inbox } = await conversations(page)
  const refresh = () => page.evaluate(() => window.dispatchEvent(new Event('focus')))
  const pins = page.getByRole('group', { name: 'Pinned chats' })
  const regular = page.getByRole('group', { name: 'Other chats' })
  for (const t of inbox.threads.slice(0, 12)) Object.assign(t, { pinnedAt: Date.now() })
  await refresh()
  await expect(pins.locator('.thread')).toHaveCount(12)
  await expect(regular.locator('.thread').first()).toBeInViewport()
  await pins.evaluate((el) => {
    el.scrollTop = el.scrollHeight
  })
  await expect(pins.locator('.thread').last()).toBeInViewport()
  const t = inbox.threads[4]
  t.messages.push({ ...t.messages[0], id: 10, body: 'New pinned message' })
  t.unread++
  await refresh()
  await expect(pins.locator('.thread').first()).toHaveAccessibleName(/Contact 4,/)
  await expect(pins.locator('.thread').first()).toBeInViewport()
  await expect(regular.locator('.thread').first()).toHaveAccessibleName('Contact 12')
  for (const thread of inbox.threads) Object.assign(thread, { pinnedAt: undefined })
  await refresh()
  await expect(pins).toHaveCount(0)
  await expect(page.locator('.pin-divider')).toHaveCount(0)
  await expect(regular.locator('.thread').first()).toHaveAccessibleName(/Contact 4,/)
})

test('Messages align against opposite edges in both themes and at phone widths', async ({
  page,
}) => {
  await conversations(page)
  await page.route('**/api/inbox', async (route) => {
    const messages = [
      { id: 1, name: 'Maya Chen', author: 'maya', time: Date.now(), body: 'Hello!' },
      { id: 2, name: 'Alex Morgan', author: 'alex', time: Date.now(), body: 'Yes!' },
      { id: 3, name: 'Alex Morgan', author: 'alex', time: Date.now(), body: 'a'.repeat(4000) },
    ]
    await route.fulfill({
      json: {
        self: { handle: 'alex', display_name: 'Alex Morgan' },
        threads: [
          { peer: 'maya', title: 'Maya Chen', state: 'connected', unread: 0, seen: 3, messages },
        ],
        invites: [],
        topic: 'edges',
      },
    })
  })
  await page.reload()
  await expect(page.locator('article')).toHaveCount(3)
  for (const width of [1440, 320]) {
    await page.setViewportSize({ width, height: 800 })
    for (let i = 0; i < 2; i++) {
      await page.locator('.theme-switch').click()
      const history = page.locator('.history')
      const rect = (await history.boundingBox())!
      const incoming = (await page.locator('.theirs .avatar').boundingBox())!
      const outgoing = (await page.locator('.mine .avatar').boundingBox())!
      expect(incoming.x - rect.x).toBeLessThan(40)
      expect(rect.x + rect.width - outgoing.x - outgoing.width).toBeLessThan(40)
      expect(await history.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBeTruthy()
    }
  }
})

test('Focus mode, group filter and account permissions', async ({ page }) => {
  await conversations(page)
  await page.getByTitle('Focus mode').click()
  await expect(page.locator('aside')).toBeHidden()
  await page.keyboard.press('Control+k')
  await expect(page.getByLabel('Find a conversation')).toBeFocused()
  await page.getByRole('button', { name: 'Groups', exact: true }).click()
  await expect(page.getByText('No groups yet')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.locator('.thread')).toHaveCount(24)
  await page.getByTitle('Account settings').click()
  await expect(page.getByText('Review queue')).toHaveCount(0)
  await page.getByText('Devices', { exact: true }).click()
  await expect(page.getByText('Sign out everywhere')).toBeVisible()
})

test.describe('Touch preview', () => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } })
  test('Custom emoji grid offers removal without hover or picking the emoji', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 680 })
    await conversations(page)
    const badges = ['Hello', 'Nice work', 'Wonderful moment', 'Bravo'].map((emoji) => ({
      emoji,
      color: '#4876cb',
    }))
    await page.route('**/api/emoji', (route) => route.fulfill({ json: badges }))
    await page.getByRole('button', { name: 'Insert emoji' }).tap()
    const picker = page.getByRole('dialog', { name: 'Choose emoji' })
    await picker.getByRole('button', { name: 'Custom', exact: true }).tap()
    const tiles = picker.locator('.emoji-tile')
    await expect(tiles).toHaveCount(4)
    const positions = await tiles.evaluateAll((items) =>
      items.map((item) => [item.getBoundingClientRect().x, item.getBoundingClientRect().y]),
    )
    expect(positions[0][1]).toBe(positions[1][1])
    expect(positions[0][0]).toBe(positions[2][0])
    expect(positions[2][1]).toBeGreaterThan(positions[0][1])
    const remove = picker.getByRole('button', { name: 'Remove Wonderful moment from my emoji' })
    await expect(remove).toHaveCSS('opacity', '1')
    await remove.tap()
    await expect(tiles).toHaveCount(3)
    await expect(picker.getByRole('button', { name: 'Undo' })).toBeVisible()
    await expect(
      page.getByRole('button', { name: 'Remove custom emoji', exact: true }),
    ).toHaveCount(0)
  })
  test('Muted group touch preview hides ordinary messages', async ({ page }) => {
    const { team, refresh } = await groupChat(page)
    await page.getByRole('button', { name: 'Preview latest message from Book club' }).tap()
    await expect(page.getByRole('tooltip')).toContainText('Mentions only')
    await expect(page.getByRole('tooltip')).not.toContainText('Tuesday works')
    Object.assign(team.messages[0], {
      body: '@alex Tuesday works',
      mentions: [{ start: 0, end: 5, you: true }],
    })
    await refresh()
    await expect(page.getByRole('tooltip')).toContainText('@alex Tuesday works')
  })
  test('Tap the plus to choose an action or tap outside to dismiss', async ({ page }) => {
    await conversations(page)
    const plus = page.getByRole('button', { name: 'Create', exact: true })
    await plus.tap()
    await expect(page.getByText('New group', { exact: true })).toBeVisible()
    await page.locator('.history').tap()
    await expect(plus).toHaveAttribute('aria-expanded', 'false')
    await plus.tap()
    await page.getByRole('button', { name: 'New group', exact: true }).tap()
    await expect(page.getByLabel('Group name')).toBeVisible()
  })
  test('Latest message is available through an explicit touch target', async ({ page }) => {
    await conversations(page)
    await page
      .getByRole('button', { name: 'Preview latest message from Contact 1', exact: true })
      .tap()
    await expect(page.getByRole('tooltip')).toContainText('Coffee this weekend?')
    await expect(page.locator('main header')).toContainText('Maya Chen')
    await page.locator('main header').tap()
    await expect(page.getByRole('tooltip')).toHaveCount(0)
  })
})
