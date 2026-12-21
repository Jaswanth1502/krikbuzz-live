import { expect, test } from '@playwright/test'

// Runs against a live stack. Needs an ADMIN account: E2E_ADMIN_LOGIN / E2E_ADMIN_PASSWORD.
const ADMIN = { login: process.env.E2E_ADMIN_LOGIN, password: process.env.E2E_ADMIN_PASSWORD }
const uid = `${Date.now()}`.slice(-8)

async function login(page, login, password) {
  await page.goto('/login')
  await page.getByLabel('Username or email').fill(login)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Log in' }).click()
  await expect(page.getByRole('button', { name: 'Log out' })).toBeVisible()
}

async function signup(page, name) {
  await page.goto('/signup')
  await page.getByLabel('Email').fill(`${name}@example.test`)
  await page.getByLabel('Username').fill(name)
  await page.getByLabel('Password').fill('e2e-password-1')
  await page.getByRole('button', { name: 'Sign up' }).click()
  await expect(page).toHaveURL(/\/matches$/)
}

async function createMatch(page, intervalMs) {
  await page.goto('/admin/simulator')
  await page.getByRole('button', { name: 'Create demo teams' }).click()
  await expect(page.getByText('Created two demo teams')).toBeVisible()
  await page.getByLabel('Ball interval (ms)').fill(String(intervalMs))
  await page.getByRole('button', { name: 'Create match' }).click()
  const text = await page.getByText(/Created simulated match #\d+/).textContent()
  return text.match(/#(\d+)/)[1]
}

async function startMatch(page, id) {
  await page.goto('/admin/simulator')
  await page.locator('li', { hasText: `#${id} ` }).getByRole('button', { name: 'Start' }).click()
  await expect(page.getByText(`Match #${id} started.`)).toBeVisible()
}

test.beforeAll(() => {
  if (!ADMIN.login || !ADMIN.password) throw new Error('Set E2E_ADMIN_LOGIN and E2E_ADMIN_PASSWORD')
})

test('guests are sent to log in for protected pages', async ({ page }) => {
  await page.goto('/admin')
  await expect(page).toHaveURL(/\/login$/)
  await page.goto('/profile')
  await expect(page).toHaveURL(/\/login$/)
})

test('a simulated match plays live: score, scorecard, commentary, analytics and chat update in the browser', async ({ page, browser }) => {
  await login(page, ADMIN.login, ADMIN.password)
  const id = await createMatch(page, 400)
  await startMatch(page, id)

  await page.goto(`/matches/${id}/live`)
  await expect(page.getByText('Simulated').first()).toBeVisible()
  const score = page.locator('.font-mono.text-2xl').filter({ hasText: '/' }).first()
  await expect(score).toBeVisible()
  const first = await score.textContent()
  await expect.poll(async () => score.textContent(), { timeout: 20_000 }).not.toBe(first) // live updates arrive

  await page.getByRole('link', { name: 'Scorecard' }).click()
  await expect(page.getByRole('row').nth(1)).toContainText(/Player/)
  await page.getByRole('link', { name: 'Commentary' }).click()
  await expect(page.getByRole('listitem').first()).toContainText(' to ')
  await page.getByRole('link', { name: 'Analytics' }).click()
  await expect(page.getByText('Worm: cumulative runs')).toBeVisible()
  await expect(page.locator('.recharts-line-curve').first()).toBeVisible()

  // a second fan sees a chat message the moment it is sent
  const fan = await browser.newContext()
  const fanPage = await fan.newPage()
  await signup(fanPage, `fan${uid}`)
  await fanPage.goto(`/matches/${id}/chat`)
  await page.getByRole('link', { name: 'Fan chat' }).click()
  const msg = `Lovely cover drive ${uid}`
  await page.getByLabel('Message').fill(msg)
  await page.getByRole('button', { name: 'Send' }).click()
  await expect(fanPage.getByText(msg)).toBeVisible({ timeout: 10_000 })
  await page.getByLabel('Message').fill('visit www.spam.com')
  await page.getByRole('button', { name: 'Send' }).click()
  await expect(page.getByText('Links are not allowed in match chat')).toBeVisible()
  await fan.close()
})

test('predictions lock at the start, settle at the end and reach the leaderboard', async ({ page, browser }) => {
  await login(page, ADMIN.login, ADMIN.password)
  const id = await createMatch(page, 50)

  const fan = await browser.newContext()
  const fanPage = await fan.newPage()
  const name = `pred${uid}`
  await signup(fanPage, name)
  await fanPage.goto(`/matches/${id}/predictions`)
  await fanPage.getByLabel('Match winner').selectOption({ index: 1 })
  await fanPage.getByRole('button', { name: 'Predict' }).first().click()
  await expect(fanPage.getByText('Prediction saved')).toBeVisible()

  await startMatch(page, id)
  await fanPage.reload()
  await expect(fanPage.getByText('Predictions are locked for this match.')).toBeVisible({ timeout: 10_000 })

  // 50 ms per ball: a T20 finishes in well under a minute
  await expect.poll(async () => {
    await fanPage.reload()
    await fanPage.getByText(/Your pick:/).waitFor()
    return fanPage.getByText(/Your pick: .* (WON|LOST)/).count()
  }, { timeout: 75_000, intervals: [3000] }).toBe(1)

  const won = await fanPage.getByText(/Your pick: .* WON/).count()
  await fanPage.goto(`/leaderboard?scope=MATCH&ref=${id}`)
  if (won) {
    await expect(fanPage.getByRole('row', { name: new RegExp(name) })).toContainText('10')
  } else {
    await expect(fanPage.getByRole('row', { name: new RegExp(name) })).toContainText('0/1')
  }
  await fanPage.goto('/profile')
  await expect(fanPage.getByRole('row').nth(1)).toContainText(/WON|LOST/)
  await fan.close()
})
