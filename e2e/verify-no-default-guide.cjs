const { chromium } = require('E:/course_study/软工II/label_legal_document/frontend/node_modules/playwright-core')
const BASE = 'http://localhost:5173'
const CHROME = 'C:/Users/lenovo/AppData/Local/ms-playwright/chromium-1243/chrome-win64/chrome.exe'
const OUT = 'E:/course_study/软工II/label_legal_document/e2e/artifacts/info-audit/no-default-guide'
const fs = require('fs')
fs.mkdirSync(OUT, { recursive: true })

async function login(page, account, cardIndex = 0) {
  await page.goto(BASE + '/login')
  await page.waitForTimeout(600)
  await page.locator('input').nth(0).fill(account)
  await page.locator('input').nth(1).fill('123456')
  await page.locator('.login-btn').click({ force: true })
  await page.waitForTimeout(1500)
  if (page.url().includes('/select')) {
    await page.locator('.card button').nth(cardIndex).click({ force: true })
    await page.waitForTimeout(1000)
  }
}
async function guideInputValue(page) {
  const item = page.locator('.el-form-item').filter({ hasText: '指南版本' }).filter({ has: page.locator('input') }).first()
  if (!(await item.count())) return '__MISSING__'
  return item.locator('input').first().inputValue().catch(() => '')
}

;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME })
  const results = []
  let ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  let page = await ctx.newPage()

  await page.goto(BASE + '/login')
  await page.waitForTimeout(800)
  const loginText = await page.locator('body').innerText()
  results.push(['login-no-current-guide', !loginText.includes('当前指南版本')])

  await login(page, 'qian')
  await page.goto(BASE + '/task/list')
  await page.waitForTimeout(1800)
  await page.locator('button', { hasText: '新建任务' }).click({ force: true })
  await page.waitForTimeout(800)
  results.push(['task-create-guide-empty', (await guideInputValue(page)) === ''])
  await page.screenshot({ path: `${OUT}/1440-task-create.png`, fullPage: true })
  await page.keyboard.press('Escape')

  await login(page, 'zhao')
  await page.goto(BASE + '/teacher/materials')
  await page.waitForTimeout(1800)
  await page.locator('button', { hasText: '新建学习材料' }).click({ force: true })
  await page.waitForTimeout(800)
  results.push(['material-create-guide-empty', (await guideInputValue(page)) === ''])
  await page.keyboard.press('Escape')

  await page.goto(BASE + '/teacher/exercises')
  await page.waitForTimeout(1800)
  await page.locator('button', { hasText: '新建练习任务' }).first().click({ force: true })
  await page.waitForTimeout(800)
  results.push(['exercise-create-guide-empty', (await guideInputValue(page)) === ''])
  await page.keyboard.press('Escape')

  const questionTab = page.locator('.el-tabs__item', { hasText: '题目池' })
  if (await questionTab.count()) {
    await questionTab.first().click({ force: true })
    await page.waitForTimeout(700)
  }

  await page.goto(BASE + '/teacher/targeted')
  await page.waitForTimeout(2000)
  results.push(['targeted-guide-empty', (await guideInputValue(page)) === ''])
  await page.screenshot({ path: `${OUT}/1440-targeted.png`, fullPage: true })

  await login(page, 'admin')
  await page.goto(BASE + '/admin/guide')
  await page.waitForTimeout(2000)
  const adminText = await page.locator('body').innerText()
  await page.screenshot({ path: `${OUT}/1440-admin-guide.png`, fullPage: true })
  results.push(['admin-guide-no-current', !adminText.includes('当前生效') && !adminText.includes('设为当前') && !adminText.includes('归档')])
  results.push(['admin-guide-reference-column', adminText.includes('引用') && adminText.includes('删除')])

  await ctx.close()

  ctx = await browser.newContext({ viewport: { width: 1024, height: 800 } })
  page = await ctx.newPage()
  await login(page, 'admin')
  await page.goto(BASE + '/admin/guide')
  await page.waitForTimeout(1800)
  const deleteBox = await page.locator('button', { hasText: '删除' }).first().boundingBox().catch(() => null)
  results.push(['1024-guide-delete-visible', !!deleteBox && deleteBox.x + deleteBox.width <= 1024, deleteBox])
  await page.screenshot({ path: `${OUT}/1024-admin-guide.png`, fullPage: true })
  await ctx.close()
  await browser.close()
  console.log(JSON.stringify(results, null, 2))
})().catch((e) => { console.error(e); process.exit(1) })
