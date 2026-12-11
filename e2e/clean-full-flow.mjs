import fs from 'node:fs'
import path from 'node:path'

const BASE = process.env.E2E_BASE || 'http://127.0.0.1:18082'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || '123456'
const GUIDE_DOCX = process.env.GUIDE_DOCX
  || path.resolve('..', '课件', 'v1.2 法律论证标注说明：字符、论证结构与标注图示指南（修订版）.docx')
const CASE_TXT = process.env.E2E_CASE || path.resolve('e2e', 'fixtures', 'case.txt')

const results = []
function pass(name, detail = '') {
  results.push({ name, ok: true })
  console.log('PASS', name, detail)
}
function fail(name, message) {
  results.push({ name, ok: false, message })
  console.error('FAIL', name, message)
  throw new Error(name + ': ' + message)
}
async function call(pathname, { method = 'GET', token, body } = {}) {
  const headers = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = token
  const res = await fetch(BASE + pathname, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body)
  })
  let json = null
  try { json = await res.json() } catch (e) {}
  return { status: res.status, json }
}
async function expect(name, promise, extra) {
  const result = await promise
  if (!result.json || result.json.success !== true) {
    fail(name, result.json?.message || ('HTTP ' + result.status))
  }
  pass(name, extra === undefined ? '' : String(extra))
  return result.json.data
}
async function login(account, password, system, identity) {
  const data = await expect('登录 ' + account, call('/app/auth/login', {
    method: 'POST', body: { account, password }
  }))
  const token = data.credential
  if (system && identity) {
    await expect(`选择身份 ${account} ${system}/${identity}`, call('/app/auth/select', {
      method: 'POST', token, body: { system, identity }
    }))
  }
  return token
}
async function uploadFile(token, filePath, fileName, type) {
  const buffer = fs.readFileSync(filePath)
  const form = new FormData()
  form.append('file', new Blob([buffer]), fileName)
  form.append('type', type)
  const res = await fetch(BASE + '/app/file/upload', {
    method: 'POST', headers: { Authorization: token }, body: form
  })
  const json = await res.json().catch(() => null)
  if (!json || json.success !== true) fail('上传文件 ' + fileName, json?.message || ('HTTP ' + res.status))
  pass('上传文件 ' + fileName)
  return json.data.fileId
}
function splitSentences(text) {
  const chunks = []
  let current = ''
  for (const ch of text) {
    current += ch
    if ('。；;'.includes(ch)) {
      chunks.push(current)
      current = ''
    }
  }
  if (current.trim()) chunks.push(current)
  return chunks
}
function segmentsFrom(text) {
  let chunks = splitSentences(text)
  if (chunks.length <= 1 && text.length > 1) {
    const middle = Math.max(1, Math.floor(text.length / 2))
    chunks = [text.slice(0, middle), text.slice(middle)]
  }
  let offset = 0
  return chunks.map((chunk, index) => {
    const segment = { id: 'P' + (index + 1), text: chunk, start: offset, end: offset + chunk.length }
    offset += chunk.length
    return segment
  })
}
function splitAtFirstComma(segments) {
  const first = segments[0]
  if (!first) return segments
  const index = first.text.indexOf('，')
  if (index <= 0 || index >= first.text.length - 1) return segments
  return [
    { ...first, id: 'P1', text: first.text.slice(0, index + 1), end: first.start + index + 1 },
    { ...first, id: 'P2', text: first.text.slice(index + 1), start: first.start + index + 1 },
    ...segments.slice(1).map((segment, i) => ({ ...segment, id: 'P' + (i + 3) }))
  ]
}

async function main() {
  if (!fs.existsSync(GUIDE_DOCX)) fail('指南文件', '不存在：' + GUIDE_DOCX)
  if (!fs.existsSync(CASE_TXT)) fail('文书样本', '不存在：' + CASE_TXT)

  // 1. 真实申请 → 审批创建账号（不使用任何预置业务账号）
  const requests = [
    { account: 'e2e_manager', name: 'E2E任务管理者', system: 'ANNOTATION', identity: 'TASK_MANAGER' },
    { account: 'e2e_liu', name: 'E2E标注甲', system: 'ANNOTATION', identity: 'ANNOTATOR' },
    { account: 'e2e_chen', name: 'E2E标注乙', system: 'ANNOTATION', identity: 'ANNOTATOR' },
    { account: 'e2e_wang', name: 'E2E仲裁', system: 'ANNOTATION', identity: 'ARBITER' },
    { account: 'e2e_zhao', name: 'E2E教师', system: 'TEACHING', identity: 'TEACHER' },
    { account: 'e2e_student', name: 'E2E学生', system: 'TEACHING', identity: 'STUDENT' }
  ]
  const applications = []
  for (const request of requests) {
    const data = await expect('提交申请 ' + request.account, call('/app/auth/apply', {
      method: 'POST',
      body: {
        name: request.name, unit: 'E2E验证', account: request.account,
        system: request.system, identity: request.identity, note: 'E2E 自动申请'
      }
    }))
    applications.push({ ...request, applicationId: data.applicationId })
  }

  const admin = await login('admin', ADMIN_PASSWORD)
  await expect('管理员选择 ADMIN', call('/app/auth/select', {
    method: 'POST', token: admin, body: { system: 'ADMIN', identity: 'ADMIN' }
  }))
  const credentials = {}
  for (const application of applications.filter((item) => item.system === 'ANNOTATION')) {
    const data = await expect('审批标注系统账号 ' + application.account, call('/app/admin/applications/review', {
      method: 'POST', token: admin,
      body: {
        applicationId: application.applicationId, action: 'APPROVE',
        roles: [application.identity], note: 'E2E 审批'
      }
    }))
    if (!data?.temporaryPassword) fail('审批返回临时密码 ' + application.account, '缺少 temporaryPassword')
    credentials[application.account] = data.temporaryPassword
  }

  await expect('管理员选择 TEACHING_ADMIN', call('/app/auth/select', {
    method: 'POST', token: admin, body: { system: 'TEACHING', identity: 'TEACHING_ADMIN' }
  }))
  for (const application of applications.filter((item) => item.system === 'TEACHING')) {
    const data = await expect('审批教学系统账号 ' + application.account, call('/app/teaching-admin/applications/review', {
      method: 'POST', token: admin,
      body: {
        applicationId: application.applicationId, action: 'APPROVE',
        identity: application.identity, note: 'E2E 审批'
      }
    }))
    if (!data?.temporaryPassword) fail('审批返回临时密码 ' + application.account, '缺少 temporaryPassword')
    credentials[application.account] = data.temporaryPassword
  }

  // 2. 真实导入指南
  await expect('管理员切回 ADMIN', call('/app/auth/select', {
    method: 'POST', token: admin, body: { system: 'ADMIN', identity: 'ADMIN' }
  }))
  const guideFileId = await uploadFile(admin, GUIDE_DOCX, path.basename(GUIDE_DOCX), 'GUIDE')
  const parsed = await expect('解析真实指南 docx', call('/app/admin/guide/parse', {
    method: 'POST', token: admin, body: { fileId: guideFileId }
  }))
  if (parsed.canSave !== true) fail('指南解析可保存', JSON.stringify(parsed.errors || []))
  await expect('导入手册 v1.2', call('/app/admin/guide/import', {
    method: 'POST', token: admin,
    body: { version: 'v1.2', scope: '全部任务', fileId: guideFileId, content: parsed.content }
  }))

  // 3. 真实上传文书并创建任务
  const manager = await login('e2e_manager', credentials.e2e_manager, 'ANNOTATION', 'TASK_MANAGER')
  const documentFileId = await uploadFile(manager, CASE_TXT, 'e2e-case.txt', 'DOCUMENT')
  const document = await expect('保存文书', call('/app/document/upload', {
    method: 'POST', token: manager,
    body: {
      fileId: documentFileId, type: 'DOCUMENT',
      title: 'E2E 劳务合同纠纷判决书', caseNo: '(2026)E2E001号'
    }
  }))
  const documentId = document.documentId

  const annotators = await expect('查询标注员账号', call('/app/user/list?identity=ANNOTATOR&size=100', { token: manager }))
  const arbiterUsers = await expect('查询仲裁员账号', call('/app/user/list?identity=ARBITER&size=100', { token: manager }))
  const annotatorAccounts = (annotators.records || annotators.list || annotators || [])
    .filter((item) => ['e2e_liu', 'e2e_chen'].includes(item.account))
  const arbiterAccount = (arbiterUsers.records || arbiterUsers.list || arbiterUsers || [])
    .find((item) => item.account === 'e2e_wang')
  if (annotatorAccounts.length !== 2) fail('查询标注员账号', '期望 2 个，实际 ' + annotatorAccounts.length)
  if (!arbiterAccount) fail('查询仲裁员账号', '未找到 e2e_wang')

  const taskData = await expect('创建并发布完整流程任务', call('/app/task/create', {
    method: 'POST', token: manager,
    body: {
      name: 'E2E-完整流程-' + Date.now(),
      description: '干净库真实 E2E：申请建号→导入指南→上传文书→切分→裁定→结构化→图示→确认',
      deadline: '2026-12-31 23:59:59',
      guideVersion: 'v1.2',
      documentId,
      documentIds: [documentId],
      annotatorIds: annotatorAccounts.map((item) => item.id),
      arbiterId: arbiterAccount.id,
      draft: false,
      workflow: {
        template: 'FULL', cuttingRequired: true, structuredRequired: true,
        diagramReviewRequired: true, arbitrationRequired: true
      }
    }
  }))
  const taskId = taskData.taskId

  // 4. 完整标注/裁定/结构化/图示/确认
  const liu = await login('e2e_liu', credentials.e2e_liu, 'ANNOTATION', 'ANNOTATOR')
  const chen = await login('e2e_chen', credentials.e2e_chen, 'ANNOTATION', 'ANNOTATOR')
  const wang = await login('e2e_wang', credentials.e2e_wang, 'ANNOTATION', 'ARBITER')

  const text = fs.readFileSync(CASE_TXT, 'utf8')
  const allSegments = segmentsFrom(text)
  const cutBody = {
    taskId, documentId, round: 'CUTTING', content: null,
    pieces: [], relations: [], diagram: [], requestId: 'cut-' + Date.now()
  }
  await expect('标注甲提交切分（含额外逗号切分）', call('/app/annotation/submit', {
    method: 'POST', token: liu,
    body: { ...cutBody, segments: splitAtFirstComma(allSegments).map((s) => ({ ...s, type: '' })) }
  }))
  await expect('标注乙提交切分', call('/app/annotation/submit', {
    method: 'POST', token: chen,
    body: {
      ...cutBody, segments: allSegments.map((s) => ({ ...s, type: '' })),
      requestId: 'cut-chen-' + Date.now()
    }
  }))
  const status1 = await expect('切分后状态', call('/app/task/' + taskId, { token: manager }))
  if (status1.status !== 'CUTTING_PENDING') fail('切分后状态', '实际 ' + status1.status)

  const conflicts = await expect('切分区间对照', call(
    `/app/adjudication/interval-conflicts?taskId=${taskId}&documentId=${documentId}&round=CUTTING`,
    { token: wang }
  ))
  const pending = (conflicts.conflicts || []).filter((item) => !item.decided)
  if (pending.length === 0) fail('切分冲突', '干净库 E2E 未产生冲突')
  for (const conflict of pending) {
    await expect('裁定切分冲突 ' + conflict.conflictId, call('/app/adjudication/decide', {
      method: 'POST', token: wang,
      body: {
        taskId, documentId, round: 'CUTTING', conflictId: conflict.conflictId,
        differenceType: conflict.differenceType, differenceObject: conflict.differenceObject,
        valueA: conflict.valueA, valueB: conflict.valueB, method: '认可甲',
        result: conflict.valueA || conflict.values?.[0]?.value || '认可甲',
        reason: 'E2E 自动裁定', expertReplyId: null
      }
    }))
  }

  await expect('生成统一切分', call('/app/adjudication/unified-cut', {
    method: 'POST', token: wang,
    body: { taskId, documentId, sourceAnnotatorId: annotatorAccounts[0].id }
  }))
  const status2 = await expect('统一切分后状态', call('/app/task/' + taskId, { token: manager }))
  if (status2.status !== 'CUTTING_CONFIRMED') fail('统一切分后状态', '实际 ' + status2.status)

  const structuredSegments = allSegments.slice(0, 2).map((segment, i) => ({
    ...segment, id: 'P' + (i + 1), type: i === 0 ? 'SF' : 'SM'
  }))
  const structuredBody = {
    taskId, documentId, round: 'STRUCTURED', content: null,
    pieces: [], segments: structuredSegments,
    relations: [{ id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1,P2)' }],
    diagram: [{
      id: 'E2E-DIAGRAM',
      nodes: [{ id: 'P1', type: 'SF', x: 120, y: 100 }, { id: 'P2', type: 'SM', x: 360, y: 100 }],
      relNodes: [{ id: 'R1', type: 'S', x: 240, y: 60 }],
      edges: [{ from: 'P1', to: 'R1' }, { from: 'P2', to: 'R1' }, { from: 'R1', to: 'P2' }]
    }],
    requestId: 'st-' + Date.now()
  }
  await expect('标注甲提交结构化', call('/app/annotation/submit', { method: 'POST', token: liu, body: structuredBody }))
  await expect('标注乙提交结构化', call('/app/annotation/submit', {
    method: 'POST', token: chen, body: { ...structuredBody, requestId: 'st-chen-' + Date.now() }
  }))
  const status3 = await expect('结构化后状态', call('/app/task/' + taskId, { token: manager }))
  if (status3.status !== 'STRUCTURED_PENDING') fail('结构化后状态', '实际 ' + status3.status)

  const loaded = await expect('仲裁员读取持久化图示', call(`/app/annotation/load?taskId=${taskId}&documentId=${documentId}`, { token: wang }))
  if (!loaded.diagramId) fail('持久化 diagramId', '未返回')
  await expect('图示审查通过', call('/app/adjudication/diagram-review', {
    method: 'POST', token: wang,
    body: { taskId, documentId, diagramId: loaded.diagramId, passed: true, errors: [] }
  }))

  const readiness = await expect('最终确认门禁', call('/app/adjudication/final-readiness?taskId=' + taskId, { token: wang }))
  if (readiness.ready !== true) fail('最终确认门禁', JSON.stringify(readiness.documents?.[0]?.blockers))
  await expect('任务级最终确认', call('/app/adjudication/final-confirm-task', {
    method: 'POST', token: wang, body: { taskId }
  }))
  const status4 = await expect('确认后状态', call('/app/task/' + taskId, { token: manager }))
  if (status4.status !== 'CONFIRMED') fail('确认后状态', '实际 ' + status4.status)
  const exports = await expect('导出列表可见', call('/app/export/tasks', { token: manager }))
  if (!(exports.tasks || []).some((item) => item.id === taskId)) fail('导出列表可见', '未找到任务')

  console.log('E2E_TASK_ID=' + taskId)
  console.log('E2E_RESULT=PASS (' + results.length + ' checks)')
}

main().catch((error) => {
  console.error('E2E_RESULT=FAIL:', error.message)
  process.exit(1)
})
