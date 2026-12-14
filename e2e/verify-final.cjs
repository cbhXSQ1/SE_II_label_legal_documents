const { chromium } = require('E:/course_study/软工II/label_legal_document/frontend/node_modules/playwright-core')
const BASE = 'http://localhost:5173'
const CHROME = 'C:/Users/lenovo/AppData/Local/ms-playwright/chromium-1243/chrome-win64/chrome.exe'
const OUT = 'E:/course_study/软工II/label_legal_document/e2e/artifacts/info-audit/final'
const fs = require('fs')
fs.mkdirSync(OUT, { recursive: true })

async function login(page, account, cardIndex = 0) {
  await page.goto(BASE + '/login')
  await page.locator('input').nth(0).fill(account)
  await page.locator('input').nth(1).fill('123456')
  await page.locator('.login-btn').click()
  await page.waitForTimeout(1300)
  if (page.url().includes('/select')) {
    await page.locator('.card button').nth(cardIndex).click()
    await page.waitForTimeout(900)
  }
}

;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME })
  const results = []
  let ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  let page = await ctx.newPage()

  await login(page, 'qian')
  await page.goto(BASE + '/')
  await page.waitForTimeout(3500)
  let body = await page.locator('body').innerText()
  await page.screenshot({ path: `${OUT}/1440-manager-home.png`, fullPage: true })
  const statNums = await page.locator('.stat .num, .workbench-stat .num').allInnerTexts().catch(() => [])
  results.push(['manager-home-cards', body.includes('待裁定冲突') && body.includes('待统一 / 确认')])
  results.push(['manager-home-active-more', body.includes('还有') && body.includes('条进行中任务')])
  results.push(['manager-home-date', body.includes('周一')])
  await page.goto(BASE + '/task/list')
  await page.waitForTimeout(1800)
  body = await page.locator('body').innerText()
  results.push(['manager-list-status-filter', body.includes('全部状态')])
  results.push(['manager-list-people-column', body.includes('标注员') || body.includes('人员')])

  await login(page, 'admin')
  await page.goto(BASE + '/admin/guide')
  await page.waitForTimeout(1800)
  body = await page.locator('body').innerText()
  await page.screenshot({ path: `${OUT}/1440-admin-guide.png`, fullPage: true })
  results.push(['admin-guide-label-counts', body.includes('标签数') && body.includes('非命题 6')])

  await login(page, 'zhao')
  await page.goto(BASE + '/teacher/feedback')
  await page.waitForTimeout(1800)
  body = await page.locator('body').innerText()
  results.push(['teacher-feedback-student-select', body.includes('全部学生') || body.includes('先选择班级')])

  await login(page, 'zhangsan', 1)
  await page.goto(BASE + '/student/answer?exerciseId=e2&redo=1')
  await page.waitForTimeout(2200)
  const docLen = await page.locator('.doc-text').first().innerText().then((t) => t.length).catch(() => 0)
  results.push(['student-answer-doc', docLen > 20])
  await page.screenshot({ path: `${OUT}/1440-student-answer.png`, fullPage: true })

  await ctx.close()

  ctx = await browser.newContext({ viewport: { width: 1024, height: 800 } })
  page = await ctx.newPage()
  await login(page, 'qian')
  await page.goto(BASE + '/task/list')
  await page.waitForTimeout(1800)
  body = await page.locator('body').innerText()
  const peopleHeader = await page.locator('.el-table__header th', { hasText: '人员' }).count()
  results.push(['1024-manager-list-people', peopleHeader > 0])
  await page.screenshot({ path: `${OUT}/1024-manager-list.png`, fullPage: true })

  await ctx.close()
  await browser.close()
  console.log(JSON.stringify({ results, statNums }, null, 2))
})().catch((e) => { console.error(e); process.exit(1) })
