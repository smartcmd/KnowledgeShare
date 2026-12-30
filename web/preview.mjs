import { chromium } from 'playwright'
const browser = await chromium.launch({ channel: 'chrome', headless: true })
try {
  const page = await browser.newPage({ viewport: { width: 1380, height: 950 } })
  page.on('pageerror', (err) => console.log('error', err.message))
  page.on('console', (msg) => {
    if (msg.type() === 'error') console.log(msg.text().slice(0, 150))
  })
  await page.goto(process.argv[2], { timeout: 30000 })
  await page.waitForSelector('.post', { timeout: 17000 })
  await page.waitForSelector('.feature', { timeout: 9000 })
  await page.waitForFunction(() => [...document.images].every((i) => i.complete && i.naturalWidth > 0))
  await page.screenshot({ path: '/tmp/ghhome.png' })
  await page.setViewportSize({ width: 390, height: 844 })
  await page.screenshot({ path: '/tmp/ghphone.png' })
  console.log('mobile width', await page.evaluate(() => document.documentElement.scrollWidth))
  await page.locator('.copy').first().click()
  await page.locator('.prose h2').first().waitFor()
  await page.setViewportSize({ width: 1280, height: 860 })
  await page.screenshot({ path: '/tmp/ghread.png' })
} finally {
  await browser.close()
}
