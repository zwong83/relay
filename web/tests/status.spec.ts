import { expect, test, type Page } from '@playwright/test'

async function setup(page: Page) {
  const self = { handle: 'ava', display_name: 'Ava Tan', status: '', bio: 'Hello' }
  const group = {
    peer: 'g-tea',
    title: 'Tea club',
    description: '',
    state: 'connected',
    owner_id: 'ava',
    visibility: 'private',
    messages: [],
    unread: 0,
    seen: 0,
    members: [self, { handle: 'maya', display_name: 'Maya', status: '📚 Reading' }],
  }
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname
    if (path === '/api/account/status') self.status = route.request().postDataJSON().status
    await route.fulfill({
      json:
        path === '/api/inbox'
          ? { self, threads: [group], invites: [], topic: 'test' }
          : path === '/api/account/devices'
            ? []
            : {},
    })
  })
  await page.route('**/events/**', (route) => route.abort())
  await page.goto('/')
}

async function openProfile(page: Page) {
  await setup(page)
  await page.getByTitle('Account settings').click()
  await page.getByRole('button', { name: 'Profile', exact: true }).click()
  const status = page.getByRole('textbox', { name: 'Status', exact: true })
  const save = page.getByRole('button', { name: 'Save status' })
  return { status, save }
}

test('Set a status without losing unsaved profile edits', async ({ page }) => {
  const { status, save } = await openProfile(page)
  await page.getByLabel('Bio').fill('Unsaved biography')
  await expect(status).toBeVisible()
  await status.fill('🧋 Tea break')
  await save.click()
  await expect(page.locator('.account-summary')).toContainText('🧋 Tea break')
  await expect(page.getByLabel('Bio')).toHaveValue('Unsaved biography')
})

test('Choose a preset, set emoji-only status and clear it on mobile', async ({ page }, info) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await page.emulateMedia({ colorScheme: 'dark' })
  const { status, save } = await openProfile(page)
  const preset = page.getByRole('button', { name: '🎯 Focusing' })
  await expect(preset).toBeVisible()
  await preset.click()
  await expect(status).toHaveValue('🎯 Focusing')
  await save.click()
  const summary = page.locator('.account-summary')
  await expect(summary).toContainText('🎯 Focusing')
  await page.screenshot({ path: info.outputPath('profile-mobile.png') })
  await status.fill('🧋'.repeat(61))
  await expect(save).toBeDisabled()
  await status.fill('🧋'.repeat(60))
  await save.click()
  await expect(summary).toContainText('🧋'.repeat(60))
  await expect.poll(() => summary.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  await page.getByRole('button', { name: 'Clear status' }).click()
  await expect(summary).not.toContainText('🧋')
  await expect(status).toHaveValue('')
})

test('Status remains editable if saving fails', async ({ page }) => {
  const { status, save } = await openProfile(page)
  await page.route(
    '**/api/account/status',
    (route) => route.fulfill({ status: 409, json: { error: 'Try again shortly.' } }),
    { times: 1 },
  )
  await status.fill('Busy')
  await save.click()
  await expect(page.getByRole('alert')).toHaveText('Try again shortly.')
  await expect(status).toHaveValue('Busy')
  await save.click()
  await expect(page.locator('.account-summary')).toContainText('Busy')
})

test('Group members show their status in mentions and details', async ({ page }) => {
  await setup(page)
  await page.getByRole('textbox', { name: 'Message', exact: true }).fill('@maya')
  await expect(page.getByRole('option')).toContainText('📚 Reading')
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: 'Conversation details' }).click()
  const member = page.locator('.member-grid').getByRole('button', { name: /Maya/ })
  await expect(member).toContainText('📚 Reading')
  await member.click()
  await expect(page.locator('.group-member-info')).toContainText('📚 Reading')
})
