const { chromium } = require('E:/course_study/软工II/label_legal_document/frontend/node_modules/playwright-core')
const BASE = 'http://localhost:5173'
const CHROME = 'C:/Users/lenovo/AppData/Local/ms-playwright/chromium-1243/chrome-win64/chrome.exe'
const OUT = 'E:/course_study/软工II/label_legal_document/e2e/artifacts/info-audit/unfinished'
const fs = require('fs')
fs.mkdirSync(OUT, { recursive: true })

async function login(page, account, cardIndex = 0) {
  await page.goto(BASE + '/login')
  await page.waitForTimeout(600)
  await page.locator('input').nth(0).fill(account)
  await page.locator('input').nth(1).fill('123456')
  await page.locator('.login-btn').click({ force: true })
  await page.waitForTimeout(1600)
  if (page.url().includes('/select')) {
    await page.locator('.card button').nth(cardIndex).click({ force: true })
    await page.waitForTimeout(1000)
  }
}

;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME })
  const results = []
  let ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  let page = await ctx.newPage()

  await login(page, 'admin')
  await page.goto(BASE + '/admin/guide')
  await page.waitForTimeout(2000)
  let body = await page.locator('body').innerText()
  await page.screenshot({ path: `${OUT}/1440-admin-guide.png`, fullPage: true })
  results.push(['guide-label-counts', body.includes('标签数') && body.includes('非命题')])
  results.push(['guide-manage-entry', body.includes('管理')])
  const manage = page.locator('button', { hasText: '管理' }).first()
  if (await manage.count()) {
    await manage.click()
    await page.waitForTimeout(500)
    const menu = await page.locator('.el-dropdown-menu:visible').innerText().catch(() => '')
    await page.screenshot({ path: `${OUT}/1440-admin-guide-menu.png`, fullPage: true })
    results.push(['guide-menu-actions', menu.includes('设为当前') || menu.includes('归档') || menu.includes('恢复')])
    await page.keyboard.press('Escape')
  }

  await login(page, 'qian')
  await page.goto(BASE + '/export')
  await page.waitForTimeout(2200)
  body = await page.locator('body').innerText()
  await page.screenshot({ path: `${OUT}/1440-export.png`, fullPage: true })
  results.push(['export-document-volume', body.includes('文书 / 数据量') && body.includes('切分') && body.includes('要素')])
  results.push(['export-status', body.includes('已导出') || body.includes('未导出')])
  const uuid = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i
  results.push(['export-uuid-free', !uuid.test(body)])

  await login(page, 'zhao')
  await page.goto(BASE + '/teacher/feedback')
  await page.waitForTimeout(3000)
  body = await page.locator('body').innerText()
  await page.screenshot({ path: `${OUT}/1440-teacher-feedback.png`, fullPage: true })
  results.push(['feedback-status-filter', body.includes('批改状态')])
  results.push(['feedback-class-column', body.includes('班级')])

  await ctx.close()

  ctx = await browser.newContext({ viewport: { width: 1024, height: 800 } })
  page = await ctx.newPage()
  await login(page, 'qian')
  await page.goto(BASE + '/export')
  await page.waitForTimeout(1800)
  const exportBox = await page.locator('.el-table__body tr').first().locator('button', { hasText: '导出' }).boundingBox().catch(() => null)
  results.push(['1024-export-action-visible', !!exportBox && exportBox.x + exportBox.width <= 1024, exportBox])
  await page.screenshot({ path: `${OUT}/1024-export.png`, fullPage: true })

  await login(page, 'admin')
  await page.goto(BASE + '/admin/guide')
  await page.waitForTimeout(1800)
  const manageBox = await page.locator('button', { hasText: '管理' }).first().boundingBox().catch(() => null)
  results.push(['1024-guide-manage-visible', !!manageBox && manageBox.x + manageBox.width <= 1024, manageBox])

  await ctx.close()
  await browser.close()
  console.log(JSON.stringify(results, null, 2))
})().catch((e) => { console.error(e); process.exit(1) })
