import fs from 'node:fs'
import path from 'node:path'

const BASE = process.env.E2E_BASE || 'http://127.0.0.1:18082'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || '123456'
const GUIDE_DIR = path.resolve('..', '课件')
function findDefaultGuide() {
  if (process.env.GUIDE_DOCX) return process.env.GUIDE_DOCX
  if (!fs.existsSync(GUIDE_DIR)) return path.join(GUIDE_DIR, 'v1.2 指南.docx')
  const file = fs.readdirSync(GUIDE_DIR)
    .filter((name) => /^v1\.2.*\.docx$/i.test(name))
    .sort()[0]
  return file ? path.join(GUIDE_DIR, file) : path.join(GUIDE_DIR, 'v1.2 指南.docx')
}
const GUIDE_DOCX = findDefaultGuide()
const CASE_TXT = process.env.E2E_CASE || path.resolve('e2e', 'fixtures', 'case.txt')
// 每次运行使用独立账号，脚本可在同一数据库上重复执行而不会撞账号唯一约束。
const RUN_ID = (process.env.E2E_RUN_ID || Date.now().toString(36))
  .replace(/[^A-Za-z0-9]/g, '').slice(0, 12)
const ACCOUNTS = {
  manager: 'e2e_mgr_' + RUN_ID,
  liu: 'e2e_liu_' + RUN_ID,
  chen: 'e2e_chen_' + RUN_ID,
  wang: 'e2e_wang_' + RUN_ID,
  teacher: 'e2e_teacher_' + RUN_ID,
  student: 'e2e_student_' + RUN_ID
}
const NAMES = {
  manager: 'E2E任务管理者-' + RUN_ID,
  liu: 'E2E标注甲-' + RUN_ID,
  chen: 'E2E标注乙-' + RUN_ID,
  wang: 'E2E仲裁-' + RUN_ID,
  teacher: 'E2E教师-' + RUN_ID,
  student: 'E2E学生-' + RUN_ID
}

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
  if (current.length > 0) {
    // 末尾换行等空白并入最后一段，既不丢字符（避免未覆盖区间冲突），也不产生空段落。
    if (!current.trim() && chunks.length > 0) {
      chunks[chunks.length - 1] += current
    } else {
      chunks.push(current)
    }
  }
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
  console.log('E2E_BASE=' + BASE)
  console.log('E2E_RUN_ID=' + RUN_ID)
  console.log('GUIDE_DOCX=' + GUIDE_DOCX)
  if (!fs.existsSync(GUIDE_DOCX)) fail('指南文件', '不存在：' + GUIDE_DOCX)
  if (!fs.existsSync(CASE_TXT)) fail('文书样本', '不存在：' + CASE_TXT)

  // 1. 真实申请 → 审批创建账号（不使用任何预置业务账号）
  const requests = [
    { account: ACCOUNTS.manager, name: NAMES.manager, system: 'ANNOTATION', identity: 'TASK_MANAGER' },
    { account: ACCOUNTS.liu, name: NAMES.liu, system: 'ANNOTATION', identity: 'ANNOTATOR' },
    { account: ACCOUNTS.chen, name: NAMES.chen, system: 'ANNOTATION', identity: 'ANNOTATOR' },
    { account: ACCOUNTS.wang, name: NAMES.wang, system: 'ANNOTATION', identity: 'ARBITER' },
    { account: ACCOUNTS.teacher, name: NAMES.teacher, system: 'TEACHING', identity: 'TEACHER' },
    { account: ACCOUNTS.student, name: NAMES.student, system: 'TEACHING', identity: 'STUDENT' }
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
  if (parsed.canSave !== true) {
    fail('指南解析可保存', JSON.stringify(parsed.errors || []))
  }
  const guideList = await expect('查询指南版本列表', call('/app/guide/list', { token: admin }))
  const guideExists = (guideList.versions || []).some((item) => item.version === 'v1.2')
  if (guideExists) {
    pass('导入手册 v1.2', '已存在，跳过重复导入')
  } else {
    await expect('导入手册 v1.2', call('/app/admin/guide/import', {
      method: 'POST', token: admin,
      body: { version: 'v1.2', scope: '全部任务', fileId: guideFileId, content: parsed.content }
    }))
  }

  // 3. 真实上传文书并创建任务
  const manager = await login(ACCOUNTS.manager, credentials[ACCOUNTS.manager], 'ANNOTATION', 'TASK_MANAGER')
  const documentFileId = await uploadFile(manager, CASE_TXT, 'e2e-case-' + RUN_ID + '.txt', 'DOCUMENT')
  const document = await expect('保存文书', call('/app/document/upload', {
    method: 'POST', token: manager,
    body: {
      fileId: documentFileId, type: 'DOCUMENT',
      title: 'E2E 劳务合同纠纷判决书-' + RUN_ID, caseNo: '(2026)E2E' + RUN_ID + '号'
    }
  }))
  const documentId = document.documentId

  const annotators = await expect('查询标注员账号', call('/app/user/list?identity=ANNOTATOR&size=100', { token: manager }))
  const arbiterUsers = await expect('查询仲裁员账号', call('/app/user/list?identity=ARBITER&size=100', { token: manager }))
  const annotatorAccounts = (annotators.records || annotators.users || [])
    .filter((item) => [NAMES.liu, NAMES.chen].includes(item.name))
  const arbiterAccount = (arbiterUsers.records || arbiterUsers.users || [])
    .find((item) => item.name === NAMES.wang)
  if (annotatorAccounts.length !== 2) fail('查询标注员账号', '期望 2 个，实际 ' + annotatorAccounts.length)
  if (!arbiterAccount) fail('查询仲裁员账号', '未找到 ' + ACCOUNTS.wang)
  const chenAccount = annotatorAccounts.find((item) => item.name === NAMES.chen)
  if (!chenAccount) fail('查询标注员账号', '未找到 ' + ACCOUNTS.chen)

  const taskData = await expect('创建并发布完整流程任务', call('/app/task/create', {
    method: 'POST', token: manager,
    body: {
      name: 'E2E-完整流程-' + RUN_ID,
      description: '干净库真实 E2E [' + RUN_ID + ']：申请建号→导入指南→上传文书→切分→裁定→结构化→图示→确认',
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
  const liu = await login(ACCOUNTS.liu, credentials[ACCOUNTS.liu], 'ANNOTATION', 'ANNOTATOR')
  const chen = await login(ACCOUNTS.chen, credentials[ACCOUNTS.chen], 'ANNOTATION', 'ANNOTATOR')
  const wang = await login(ACCOUNTS.wang, credentials[ACCOUNTS.wang], 'ANNOTATION', 'ARBITER')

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
  pass('冲突数量', pending.length)
  for (const conflict of pending) {
    const values = conflict.values || []
    // 与前端 DecideView 一致：优先采用“有覆盖且值非空”的标注员结果。
    const picked = values.find((value) => value.covered !== false
      && ((value.value || '').trim() || (value.type || '').trim())) || values[0]
    const pickedName = picked && (picked.annotatorName || picked.annotatorId) || '区间确认'
    // 双方都没有覆盖的边界区间没有可采纳值，按原文区间确认切分，保证裁定结果非空。
    const pickedValue = picked
      ? String(picked.value || picked.type || '').trim()
      : ''
    const result = pickedValue || `切分 [${conflict.start},${conflict.end})`
    const payloadB = JSON.stringify({
      selectedAnnotatorId: picked?.annotatorId || '',
      selectedValue: result,
      values
    })
    await expect('裁定切分冲突 ' + conflict.conflictId, call('/app/adjudication/decide', {
      method: 'POST', token: wang,
      body: {
        taskId, documentId, round: 'CUTTING', conflictId: conflict.conflictId,
        differenceType: conflict.differenceType || '切分标注',
        differenceObject: `${conflict.start}:${conflict.end}`,
        valueA: result, valueB: payloadB,
        method: pickedValue ? '选择 ' + pickedName : '按原文区间确认', result,
        reason: pickedValue
          ? 'E2E 自动裁定：采用 ' + pickedName + ' 的区间结果'
          : 'E2E 自动裁定：双方均未覆盖，按原文区间确认切分',
        expertReplyId: null
      }
    }), result)
  }
  const afterDecisions = await expect('裁定后复查冲突', call(
    `/app/adjudication/interval-conflicts?taskId=${taskId}&documentId=${documentId}&round=CUTTING`,
    { token: wang }
  ))
  const stillPending = (afterDecisions.conflicts || []).filter((item) => !item.decided)
  if (stillPending.length > 0) {
    fail('裁定后复查冲突', '仍有 ' + stillPending.length + ' 条未裁定：'
      + stillPending.map((item) => item.conflictId).join(','))
  }

  const unified = await expect('生成统一切分', call('/app/adjudication/unified-cut', {
    method: 'POST', token: wang,
    body: { taskId, documentId, sourceAnnotatorId: chenAccount.id }
  }), 'source=' + chenAccount.name)
  if (!unified.cutVersionId) fail('生成统一切分', '未返回统一切分版本编号')
  if (unified.sourceAnnotatorId !== chenAccount.id) {
    fail('生成统一切分', '来源标注员 ' + unified.sourceAnnotatorId + '，期望 ' + chenAccount.id)
  }
  const status2 = await expect('统一切分后状态', call('/app/task/' + taskId, { token: manager }))
  // 裁定完成 + 统一切分落库后，后端只关闭切分轮并开启结构化轮，任务仍保持
  // CUTTING_CONFIRMED，待两名标注员提交结构化后才进入 STRUCTURED_PENDING。
  if (status2.status !== 'CUTTING_CONFIRMED') fail('统一切分后状态', '实际 ' + status2.status)

  // 结构化轮沿用统一切分（chen 的切分）覆盖全文，避免留下未覆盖尾段被当成冲突。
  const structuredSegments = allSegments.map((segment, i) => ({
    ...segment, id: 'P' + (i + 1), type: i % 2 === 0 ? 'SF' : 'SM'
  }))
  const structuredRelations = structuredSegments.slice(1).map((segment, i) => ({
    id: 'R' + (i + 1), type: 'S', members: ['P1', segment.id],
    formal: `S(P1,${segment.id})`
  }))
  const structuredDiagramNodes = structuredSegments.map((segment, i) => ({
    id: segment.id, type: segment.type, x: 120 + i * 140, y: 120
  }))
  const structuredDiagramRelNodes = structuredRelations.map((relation, i) => ({
    id: relation.id, type: relation.type, x: 120 + i * 140, y: 60
  }))
  const structuredDiagramEdges = structuredRelations.flatMap((relation) => ([
    { from: relation.members[0], to: relation.id, type: relation.type, arrow: false },
    { from: relation.members[1], to: relation.id, type: relation.type, arrow: false },
    { from: relation.id, to: relation.members[1], type: relation.type, arrow: true }
  ]))
  const structuredBody = {
    taskId, documentId, round: 'STRUCTURED', content: null,
    pieces: [], segments: structuredSegments,
    relations: structuredRelations,
    diagram: [{
      id: 'E2E-DIAGRAM',
      nodes: structuredDiagramNodes,
      relNodes: structuredDiagramRelNodes,
      edges: structuredDiagramEdges
    }],
    requestId: 'st-' + RUN_ID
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
  const reviews = await expect('图示审查已持久化', call(
    `/app/adjudication/diagram-reviews?taskId=${taskId}&documentId=${documentId}`, { token: wang }
  ))
  if (!Array.isArray(reviews) || reviews.length === 0) fail('图示审查已持久化', '审查记录为空')
  const latestReview = reviews[reviews.length - 1]
  if (latestReview.result !== '通过') fail('图示审查已持久化', '最新结果 ' + latestReview.result)

  const readiness = await expect('最终确认门禁', call('/app/adjudication/final-readiness?taskId=' + taskId, { token: wang }))
  if (readiness.ready !== true) fail('最终确认门禁', JSON.stringify(readiness.documents?.[0]?.blockers))
  await expect('任务级最终确认', call('/app/adjudication/final-confirm-task', {
    method: 'POST', token: wang, body: { taskId }
  }))
  const status4 = await expect('确认后状态', call('/app/task/' + taskId, { token: manager }))
  if (status4.status !== 'CONFIRMED') fail('确认后状态', '实际 ' + status4.status)
  const finalVersion = await expect('最终版本已生成', call(
    `/app/adjudication/final?taskId=${taskId}&documentId=${documentId}`, { token: manager }
  ))
  if (!finalVersion.content || !finalVersion.content.cutVersionId) {
    fail('最终版本已生成', '缺少 cutVersionId: ' + JSON.stringify(finalVersion))
  }
  if (finalVersion.status !== 'CONFIRMED') fail('最终版本已生成', '状态 ' + finalVersion.status)
  const guidesAfter = await expect('指南 v1.2 已生效', call('/app/guide/list', { token: admin }))
  if (!(guidesAfter.versions || []).some((item) => item.version === 'v1.2')) {
    fail('指南 v1.2 已生效', '版本列表中没有 v1.2')
  }
  const exports = await expect('导出列表可见', call('/app/export/tasks', { token: manager }))
  if (!(exports.tasks || []).some((item) => item.id === taskId)) fail('导出列表可见', '未找到任务')

  console.log('E2E_TASK_ID=' + taskId)
  console.log('E2E_RESULT=PASS (' + results.length + ' checks)')
}

main().catch((error) => {
  console.error('E2E_RESULT=FAIL:', error.message)
  process.exit(1)
})
