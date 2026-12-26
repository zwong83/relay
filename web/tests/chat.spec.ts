import { test, expect, chromium, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'

const headers = { 'X-Relay': '1' }
const password = 'test only ' + randomUUID()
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
        const timer = setInterval(() => {
          ctx.fillText(String(Date.now()), 20, 20)
          if (stream.getTracks()[0].readyState === 'ended') clearInterval(timer)
        }, 100)
        return stream
      }
    })
    await a.getByTitle('Share screen').click()
    await expect(b.locator('.remote-feed')).toBeVisible()
    await expect
      .poll(() => b.locator('.remote-feed').evaluate((el) => (el as HTMLVideoElement).videoWidth))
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
    await a.getByText('Invite MAYA').click()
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

test('Report, restricted evidence, suspension and independent appeal', async ({
  page: a,
  browser,
}) => {
  const reviewer = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  const subject = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  await join(a, 'iris')
  await join(subject, 'noah')
  await join(reviewer, 'owner')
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
  const ref = (
    await (
      await post(a, '', {
        kind: 'Report',
        target: 'noah',
        category: 'Threats',
        evidence: 'Controlled test',
      })
    ).json()
  ).ref
  expect((await subject.request.get('/api/support/' + ref, { headers })).ok()).toBeFalsy()
  await post(reviewer, '/' + ref, { action: 'claim' })
  await post(reviewer, '/' + ref, { action: 'permanent', outcome: 'Reviewed' })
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
  await page.getByLabel('Current password').fill(password)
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
  const updated = 'another passphrase ' + randomUUID()
  await page.locator('[name=password]').fill(updated)
  await page.locator('[name=confirm]').fill(updated)
  await page.getByRole('button', { name: 'Reset password' }).click()
  await page.getByLabel('Username or email').fill(email)
  await page.locator('[name=password]').fill(updated)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByTitle('Account settings')).toContainText('Taylor Tan')
})
