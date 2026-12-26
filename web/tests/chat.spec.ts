import { test, expect, type Page } from '@playwright/test'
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

test('Verified contacts, direct chat and group membership periods', async ({
  page: a,
  browser,
}) => {
  const b = await browser.newPage({ baseURL: 'http://127.0.0.1:4320' })
  await join(a, 'alex')
  await join(b, 'maya')
  await expect(a.getByText('Live updates')).toBeVisible()
  await a.locator('aside').getByText('Add contact').click()
  await a.getByLabel('Exact username').fill('MaYa')
  await a.getByText('Find contact').click()
  await a.getByRole('button', { name: 'Connect', exact: true }).click()
  await b.locator('nav').getByText('Requests').click()
  await b.getByText('Accept', { exact: true }).click()
  await a.getByLabel('Close', { exact: true }).click()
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
  await a.getByRole('button', { name: 'New group' }).click()
  await a.getByLabel('Group name').fill('Photo walk')
  await a.getByText('Create group', { exact: true }).click()
  await expect(a.getByRole('dialog', { name: 'Conversation details' })).toBeVisible()
  await a.getByLabel('Close', { exact: true }).click()
  await send(a, 'Before invitation')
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
  await send(b, 'First admission')
  await expect(a.getByText('First admission', { exact: true }).first()).toBeVisible()
  await a.getByTitle('Conversation details').click()
  a.once('dialog', (d) => d.accept())
  await a.getByRole('button', { name: 'Remove', exact: true }).click()
  await expect(b.getByText('Photo walk')).toHaveCount(0)
  await a.getByLabel('Close', { exact: true }).click()
  await invite()
  await send(a, 'Second admission')
  await expect(b.locator('article')).toHaveCount(1)
  await b.setViewportSize({ width: 320, height: 680 })
  await b.getByLabel('Back to messages').click()
  await b.locator('aside').getByText('Photo walk').click()
  await expect(b.locator('article')).toContainText('Second admission')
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
