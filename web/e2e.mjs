// Live browser check. Set HUB_URL, ADMIN_PASSWORD, and ASK_LIVE=1 to also call the model.
import { chromium } from 'playwright'
import assert from 'node:assert/strict'
const browser = await chromium.launch({ channel: 'chrome' })
try {
  const page = await browser.newPage({ viewport: { width: 1360, height: 870 } })
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.setDefaultTimeout(26000)
  await page.goto(process.env.HUB_URL || 'http://localhost:18630')
  await page.locator('.copy').first().waitFor()
  await page.getByRole('button', { name: '登录' }).click()
  await page.getByPlaceholder('3–28 位字母、数字或下划线').fill('admin')
  await page.getByPlaceholder('至少 8 位密码').fill(process.env.ADMIN_PASSWORD)
  await page.locator('.dialog .primary').click()
  await page.getByLabel('个人菜单').waitFor()
  await page.locator('.chips button').filter({ hasText: '技术' }).click()
  await page.locator('.copy').first().filter({ hasText: '缓存' }).waitFor()
  await page.locator('.toggle').click()
  assert.equal(await page.locator('.toggle').getAttribute('aria-checked'), 'false')
  await page.locator('.search input').fill('时间分块')
  await page.locator('.search input').press('Enter')
  await page.locator('.copy').filter({ hasText: '时间分块' }).first().click()
  await page.locator('.prose').waitFor()
  if (process.env.ASK_LIVE === '1') {
    await page.locator('.qa textarea').fill('作者每天上午的专注时间是从几点到几点？')
    await page.getByLabel('发送').click()
    await page.locator('.cite').first().waitFor({ timeout: 85000 })
    await page.locator('.cite').first().click()
    await page.locator('.prose .lit').waitFor()
    assert.match(await page.locator('.prose .lit').innerText(), /9:30/)
    await page.waitForTimeout(600)
    await page.screenshot({ path: '/tmp/gh-qa.png' })
  }
  await page.getByLabel('个人菜单').click()
  await page.getByText('管理后台').click()
  await page.locator('.line').first().waitFor()
  await page.getByText('用户管理').click()
  await page.getByText(/@admin/).waitFor()
  await page.getByText('写文章').click()
  await page.locator('.editor .title').fill('测试预览')
  await page.locator('.editor textarea').fill('## 在线预览\n\n<script>alert(1)</script>\n\n**粗体**')
  await page.getByText('预览', { exact: true }).click()
  assert.equal(await page.locator('.editor .prose h2').innerText(), '在线预览')
  assert.equal(await page.locator('.editor .prose script').count(), 0)
  assert.deepEqual(errors, [])
  console.log(
    'Browser login, filters, search, article, admin, editor and safe Markdown OK. Live citation:',
    process.env.ASK_LIVE === '1',
  )
} finally {
  await browser.close()
}
