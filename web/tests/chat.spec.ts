import { test, expect, type Page } from '@playwright/test'

async function profile(page: Page, name: string) {
  await page.goto('/')
  await page.getByTitle('Switch demo profile').click()
  await page
    .getByRole('dialog')
    .getByRole('button', { name: new RegExp(name) })
    .click()
  await expect(page.locator('.profile')).toContainText(name)
  await expect(page.getByText('Live updates')).toBeVisible()
}

test('two participants accept, exchange text live and reopen history', async ({
  page,
  context,
}) => {
  const other = await context.newPage()
  await profile(page, 'Iris')
  await profile(other, 'Noah')
  await page.locator('aside').getByText('Add contact').click()
  await page.getByLabel('Username').fill('noah')
  await page.getByRole('button', { name: 'Connect', exact: true }).click()
  await page.getByLabel('Close', { exact: true }).click()
  await other.getByText('Requests', { exact: true }).click()
  await other.getByRole('button', { name: 'Accept' }).click()
  await page.getByRole('textbox', { name: 'Message', exact: true }).fill('Coffee at eight?')
  await page.getByRole('button', { name: 'Send', exact: true }).click()
  await expect(other.locator('article')).toHaveText(/Coffee at eight/, { timeout: 4000 })
  await other.reload()
  await expect(other.locator('article')).toHaveCount(1)
  await expect(other.locator('article')).toContainText('Coffee at eight?')
})

test('mobile navigation and drafts stay with the chosen person', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 680 })
  await page.goto('/')
  await page.locator('aside').getByText('Maya Chen').click()
  const editor = page.getByRole('textbox', { name: 'Message', exact: true })
  await editor.fill('Only for Maya')
  await page.getByLabel('Back to messages').click()
  await page.locator('aside').getByText('Leo Park').click()
  await expect(editor).toHaveValue('')
  await page.getByLabel('Back to messages').click()
  await page.locator('aside').getByText('Maya Chen').click()
  await expect(editor).toHaveValue('Only for Maya')
  expect(await page.evaluate(() => document.body.scrollWidth)).toBe(320)
})
