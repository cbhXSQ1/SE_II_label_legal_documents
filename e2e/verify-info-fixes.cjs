const { chromium } = require('E:/course_study/软工II/label_legal_document/frontend/node_modules/playwright-core')
const BASE = 'http://localhost:5173'
const CHROME = 'C:/Users/lenovo/AppData/Local/ms-playwright/chromium-1243/chrome-win64/chrome.exe'
const OUT = 'E:/course_study/软工II/label_legal_document/e2e/artifacts/info-audit/fixes'
const fs = require('fs')
fs.mkdirSync(OUT, { recursive: true })
const UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i

async function login(page, account, cardIndex = 0) {
  await page.goto(BASE + '/login')
  await page.locator('input').nth(0).fill(account)
  await page.locator('input').nth(1).fill('123456')
  await page.locator('.login-btn').click()
  await page.waitForTimeout(1200)
  if (page.url().includes('/select')) {
    await page.locator('.card button').nth(cardIndex).click()
    await page.waitForTimeout(1000)
  }
}

async function pageInfo(page, url, shot) {
  await page.goto(BASE + url)
  await page.waitForTimeout(1800)
  if (shot) await page.screenshot({ path: `${OUT}/${shot}`, fullPage: true })
  const body = await page.locator('body').innerText()
  return body
}

function uuidHits(text) {
  return Array.from(new Set(String(text).match(new RegExp(UUID, 'gi')) || []))
}

;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME })
  const results = []

  // 1440 checks
  let ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  let page = await ctx.newPage()

  await login(page, 'wang')
  let body = await pageInfo(page, '/arbiter/decide?taskId=3f2263ce-a663-4b0a-99c8-2205e05177d2', '1440-decide-confirmed.png')
  results.push(['decide-confirmed-has-taskname', body.includes('已确认') && !body.includes('任务尚未进入裁定阶段')])
  results.push(['decide-confirmed-counts', /已裁定|未裁定|情况/.test(body)])
  body = await pageInfo(page, '/arbiter/decide?taskId=3f2263ce-a663-4b0a-99c8-2205e05177d2', '1440-decide-confirmed-2.png')
  results.push(['decide-confirmed-uuid-free', uuidHits(body).length === 0, uuidHits(body).slice(0, 5)])

  body = await pageInfo(page, '/arbiter/review?taskId=3f2263ce-a663-4b0a-99c8-2205e05177d2', '1440-review-confirmed.png')
  const svgCount = await page.locator('svg').count()
  results.push(['review-diagram-visible', svgCount > 0 && !body.includes('尚未生成可审查图示'), { svgCount, snippet: body.slice(0, 200) }])
  results.push(['review-uuid-free', uuidHits(body).length === 0, uuidHits(body).slice(0, 5)])
  body = await pageInfo(page, '/', '1440-arbiter-home.png')
  results.push(['arbiter-home-cards', body.includes('等待标注') && body.includes('已撤回') && body.includes('待裁定')])

  await login(page, 'sun')
  body = await pageInfo(page, '/expert/questions', '1440-expert-questions.png')
  results.push(['expert-draft-question-hidden', !body.includes('f1de4b64')])
  results.push(['expert-question-content-visible', body.includes('问题说明') && body.includes('指南')])
  results.push(['expert-uuid-free', uuidHits(body).length === 0, uuidHits(body).slice(0, 5)])
  const replyBtns = page.locator('button', { hasText: '回复' })
  if (await replyBtns.count()) {
    await replyBtns.first().click()
    await page.waitForTimeout(1000)
    const dlg = await page.locator('.el-dialog').innerText().catch(() => '')
    await page.screenshot({ path: `${OUT}/1440-expert-reply-dialog.png`, fullPage: true })
    results.push(['expert-reply-dialog-content', dlg.includes('仲裁员的问题说明') && dlg.includes('各标注员结果')])
    results.push(['expert-reply-segments', await page.locator('.el-dialog .node-index, .el-dialog svg').count() > 0])
  }

  await login(page, 'qian')
  body = await pageInfo(page, '/', '1440-manager-home.png')
  results.push(['manager-home-cards', body.includes('等待标注') && body.includes('已撤回') && body.includes('待裁定')])
  body = await pageInfo(page, '/task/list', '1440-manager-list.png')
  results.push(['manager-list-search', body.includes('搜索') || body.includes('任务名称')])

  await login(page, 'zhao')
  body = await pageInfo(page, '/teacher/feedback', '1440-teacher-feedback.png')
  const feedbackBtn = page.locator('button', { hasText: '填写反馈' })
  if (await feedbackBtn.count()) {
    await feedbackBtn.first().click()
    await page.waitForTimeout(900)
    const dlgText = await page.locator('.el-dialog').innerText().catch(() => '')
    await page.screenshot({ path: `${OUT}/1440-teacher-feedback-dialog.png`, fullPage: true })
    results.push(['feedback-diff-rendered', dlgText.includes('差异') && (await page.locator('.diff-list').count()) >= 0])
  }
  body = await pageInfo(page, '/teacher/class-learning', '1440-class-learning.png')
  results.push(['class-learning-no-raw-status', !/GRADED|SUBMITTED/.test(body)])

  await login(page, 'zhangsan', 1)
  body = await pageInfo(page, '/student/materials', '1440-student-materials.png')
  results.push(['student-materials-uuid-free', uuidHits(body).length === 0, uuidHits(body).slice(0, 5)])
  body = await pageInfo(page, '/student/exercises', '1440-student-exercises.png')
  results.push(['student-exercises-no-raw-status', !/GRADED|SUBMITTED/.test(body)])

  await login(page, 'zhangsan', 0)
  await pageInfo(page, '/annotate', '1440-annotator-picker.png')
  const placeholders = await page.locator('input').evaluateAll((els) => els.map((el) => el.placeholder || ''))
  results.push(['annotator-picker-search', placeholders.some((value) => value.includes('搜索任务名称'))])

  await ctx.close()

  // 1024 checks
  ctx = await browser.newContext({ viewport: { width: 1024, height: 800 } })
  page = await ctx.newPage()
  await login(page, 'sun')
  body = await pageInfo(page, '/expert/questions', '1024-expert-questions.png')
  const actionBox = await page.locator('button', { hasText: '回复' }).first().boundingBox().catch(() => null)
  results.push(['1024-expert-action-visible', !!actionBox && actionBox.x + actionBox.width <= 1024, actionBox])

  await login(page, 'zhangsan', 1)
  body = await pageInfo(page, '/student/materials', '1024-student-materials.png')
  const openBox = await page.locator('button', { hasText: '打开学习' }).first().boundingBox().catch(() => null)
  results.push(['1024-student-materials-action-visible', !!openBox && openBox.x + openBox.width <= 1024, openBox])

  await login(page, 'zhao')
  body = await pageInfo(page, '/teacher/class-learning', '1024-class-learning.png')
  const tableWidth = await page.locator('.el-table').first().evaluate((el) => ({ scroll: el.scrollWidth, client: el.clientWidth })).catch(() => null)
  results.push(['1024-class-learning-fits', !!tableWidth && tableWidth.scroll <= tableWidth.client + 4, tableWidth])

  await ctx.close()
  await browser.close()
  console.log(JSON.stringify(results, null, 2))
})().catch((e) => { console.error(e); process.exit(1) })
