import fs from 'node:fs'
import path from 'node:path'

const BASE = process.env.E2E_BASE || 'http://127.0.0.1:8080'
const FILE = process.env.REAL_DOC || path.resolve('e2e', 'fixtures', 'real-judgment.txt')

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
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let json = null
  try { json = await res.json() } catch (e) {}
  return { status: res.status, json }
}
async function expect(name, promise, detail) {
  const result = await promise
  if (!result.json || result.json.success !== true) {
    fail(name, result.json?.message || ('HTTP ' + result.status))
  }
  pass(name, detail === undefined ? '' : String(detail))
  return result.json.data
}
async function login(account) {
  return expect('登录 ' + account, call('/app/auth/login', {
    method: 'POST', body: { account, password: '123456' }
  }))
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
  let offset = 0
  return splitSentences(text).map((chunk, index) => {
    const segment = { id: 'P' + (index + 1), text: chunk, start: offset, end: offset + chunk.length }
    offset += chunk.length
    return segment
  })
}
function autoLayout(rels, segs) {
  const propSet = new Set()
  const expand = (id) => {
    if (id.startsWith('P')) { propSet.add(id); return [id] }
    const rel = rels.find((x) => x.id === id)
    if (rel) return rel.members.flatMap((member) => expand(member))
    return []
  }
  rels.forEach((rel) => rel.members.forEach((member) => expand(member)))
  const props = [...propSet].sort((a, b) => Number(a.slice(1)) - Number(b.slice(1)))
  const typeOf = Object.fromEntries((segs || []).map((segment) => [segment.id, segment.type || '']))
  const COLS = 3
  const nodes = props.map((id, index) => ({
    id,
    type: typeOf[id] || '',
    x: 130 + (index % COLS) * 250,
    y: 120 + Math.floor(index / COLS) * 170
  }))
  const pos = Object.fromEntries(nodes.map((node) => [node.id, node]))
  const relNodes = []
  const edges = []
  rels.forEach((rel) => {
    const members = rel.members.map((member) => expand(member)[0]).filter((member) => pos[member])
    if (!members.length) return
    const cx = members.reduce((sum, member) => sum + pos[member].x, 0) / members.length
    const cy = members.reduce((sum, member) => sum + pos[member].y, 0) / members.length
    const kind = rel.type === 'S' ? 'support' : rel.type === 'A' ? 'attack' : 'plus'
    relNodes.push({ id: rel.id, kind, type: rel.type, x: Math.round(cx), y: Math.round(cy) - 58 })
    members.forEach((member) => edges.push({ from: member, to: rel.id, type: rel.type, arrow: false }))
    if (['S', 'A', 'M'].includes(rel.type) && members.length >= 2) {
      edges.push({ from: rel.id, to: members[1], type: rel.type, arrow: true })
    }
  })
  return [{ id: 'real-2024', title: '真实判决论证图示', nodes, relNodes, edges }]
}

async function main() {
  if (!fs.existsSync(FILE)) fail('真实文书样本', '不存在：' + FILE)
  const text = fs.readFileSync(FILE, 'utf8').trim()

  const manager = await login('qian')
  await expect('选择任务管理者身份', call('/app/auth/select', {
    method: 'POST', token: manager.credential,
    body: { system: 'ANNOTATION', identity: 'TASK_MANAGER' }
  }))

  const fileId = await uploadFile(manager.credential, FILE, '真实判决理由-2024沪0116民初8908号.txt', 'DOCUMENT')
  const document = await expect('保存真实判决文书', call('/app/document/upload', {
    method: 'POST', token: manager.credential,
    body: {
      fileId, type: 'DOCUMENT',
      title: '真实判决理由：房屋租赁合同纠纷（2024沪0116民初8908号）',
      caseNo: '（2024）沪0116民初8908号'
    }
  }))
  const documentId = document.documentId

  const annotators = await expect('查询标注员', call('/app/user/list?identity=ANNOTATOR&size=100', { token: manager.credential }))
  const arbiters = await expect('查询仲裁员', call('/app/user/list?identity=ARBITER&size=100', { token: manager.credential }))
  const annotatorList = annotators.records || annotators.users || annotators.list || (Array.isArray(annotators) ? annotators : [])
  const arbiterList = arbiters.records || arbiters.users || arbiters.list || (Array.isArray(arbiters) ? arbiters : [])
  const liuUser = annotatorList.find((item) => item.name === '刘标注') || annotatorList[0]
  const chenUser = annotatorList.find((item) => item.name === '陈标注') || annotatorList[1]
  const wangUser = arbiterList.find((item) => item.name === '王仲裁') || arbiterList[0]
  if (!liuUser || !chenUser || !wangUser) fail('查询账号', '缺少标注员或仲裁员')

  const task = await expect('创建真实判决任务', call('/app/task/create', {
    method: 'POST', token: manager.credential,
    body: {
      name: '真实判决·房屋租赁（2024沪0116民初8908号）',
      description: '用真实裁判文书走查切分、结构化与论证图示',
      deadline: '2027-06-30 23:59:59',
      guideVersion: 'v1.3',
      documentId,
      documentIds: [documentId],
      annotatorIds: [liuUser.id, chenUser.id],
      arbiterId: wangUser.id,
      draft: false,
      workflow: {
        template: 'FULL', cuttingRequired: true, structuredRequired: true,
        diagramReviewRequired: true, arbitrationRequired: true
      }
    }
  }))
  const taskId = task.taskId

  const liu = await login('liu')
  await expect('选择标注员甲身份', call('/app/auth/select', {
    method: 'POST', token: liu.credential, body: { system: 'ANNOTATION', identity: 'ANNOTATOR' }
  }))
  const chen = await login('chen')
  await expect('选择标注员乙身份', call('/app/auth/select', {
    method: 'POST', token: chen.credential, body: { system: 'ANNOTATION', identity: 'ANNOTATOR' }
  }))
  const wang = await login('wang')
  await expect('选择仲裁员身份', call('/app/auth/select', {
    method: 'POST', token: wang.credential, body: { system: 'ANNOTATION', identity: 'ARBITER' }
  }))

  const segments = segmentsFrom(text)
  if (segments.length < 8) fail('真实文书切分', '段落数量过少：' + segments.length)
  const cutBody = {
    taskId, documentId, round: 'CUTTING', content: null,
    pieces: [], relations: [], diagram: []
  }
  await expect('标注甲提交切分', call('/app/annotation/submit', {
    method: 'POST', token: liu.credential,
    body: { ...cutBody, segments: segments.map((s) => ({ ...s, type: '' })), requestId: 'real-cut-liu-' + Date.now() }
  }))
  await expect('标注乙提交切分', call('/app/annotation/submit', {
    method: 'POST', token: chen.credential,
    body: { ...cutBody, segments: segments.map((s) => ({ ...s, type: '' })), requestId: 'real-cut-chen-' + Date.now() }
  }))

  const cuttingConflicts = await expect('读取切分冲突', call(
    `/app/adjudication/interval-conflicts?taskId=${taskId}&documentId=${documentId}&round=CUTTING`,
    { token: wang.credential }
  ))
  for (const conflict of (cuttingConflicts.conflicts || []).filter((item) => !item.decided)) {
    await expect('裁定切分冲突 ' + conflict.conflictId, call('/app/adjudication/decide', {
      method: 'POST', token: wang.credential,
      body: {
        taskId, documentId, round: 'CUTTING', conflictId: conflict.conflictId,
        differenceType: conflict.differenceType, differenceObject: conflict.differenceObject,
        valueA: conflict.valueA, valueB: conflict.valueB, method: '认可甲',
        result: conflict.valueA || '认可甲', reason: '真实文书走查', expertReplyId: null
      }
    }))
  }

  await expect('生成统一切分', call('/app/adjudication/unified-cut', {
    method: 'POST', token: wang.credential,
    body: { taskId, documentId, sourceAnnotatorId: liuUser.id }
  }))

  const baseTypes = ['SM', 'SM', 'SM', 'SM', 'SM', 'SM', 'SM', 'SM', 'SF', 'SM', 'SM', 'SM']
  const chenTypes = [...baseTypes]
  chenTypes[3] = 'SF'
  const relations = [
    { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
    { id: 'R2', type: 'S', members: ['P3', 'P4'], formal: 'S(P3, P4)' },
    { id: 'R3', type: 'S', members: ['P4', 'P6'], formal: 'S(P4, P6)' },
    { id: 'R4', type: 'S', members: ['P5', 'P6'], formal: 'S(P5, P6)' },
    { id: 'R5', type: 'S', members: ['P9', 'P10'], formal: 'S(P9, P10)' },
    { id: 'R6', type: 'S', members: ['P10', 'P11'], formal: 'S(P10, P11)' },
    { id: 'R7', type: 'J', members: ['P6', 'P7', 'P8'], formal: 'J(P6, P7, P8)' },
    { id: 'R8', type: 'S', members: ['P11', 'P12'], formal: 'S(P11, P12)' }
  ]
  const structuredLiu = segments.map((segment, index) => ({ ...segment, type: baseTypes[index] || 'SM' }))
  const structuredChen = segments.map((segment, index) => ({ ...segment, type: chenTypes[index] || 'SM' }))
  const diagram = autoLayout(relations, structuredLiu)
  const structuredBody = {
    taskId, documentId, round: 'STRUCTURED', content: null,
    pieces: [], relations, diagram
  }
  await expect('标注甲提交结构化（含真实图示）', call('/app/annotation/submit', {
    method: 'POST', token: liu.credential,
    body: { ...structuredBody, segments: structuredLiu, requestId: 'real-st-liu-' + Date.now() }
  }))
  await expect('标注乙提交结构化（制造类型冲突）', call('/app/annotation/submit', {
    method: 'POST', token: chen.credential,
    body: { ...structuredBody, segments: structuredChen, requestId: 'real-st-chen-' + Date.now() }
  }))

  const structuredConflicts = await expect('读取结构化冲突', call(
    `/app/adjudication/interval-conflicts?taskId=${taskId}&documentId=${documentId}&round=STRUCTURED`,
    { token: wang.credential }
  ))
  const pending = (structuredConflicts.conflicts || []).filter((item) => !item.decided)
  console.log('STRUCTURED_CONFLICTS=' + pending.length)
  for (const conflict of pending) {
    await expect('裁定结构化冲突 ' + conflict.conflictId, call('/app/adjudication/decide', {
      method: 'POST', token: wang.credential,
      body: {
        taskId, documentId, round: 'STRUCTURED', conflictId: conflict.conflictId,
        differenceType: conflict.differenceType, differenceObject: conflict.differenceObject,
        valueA: conflict.valueA, valueB: conflict.valueB, method: '认可甲',
        result: conflict.valueA || 'SM', reason: '真实文书走查', expertReplyId: null
      }
    }))
  }

  const loaded = await expect('读取持久化图示', call(
    `/app/annotation/load?taskId=${taskId}&documentId=${documentId}`,
    { token: wang.credential }
  ))
  if (loaded.diagramId) {
    await expect('图示审查通过', call('/app/adjudication/diagram-review', {
      method: 'POST', token: wang.credential,
      body: { taskId, documentId, diagramId: loaded.diagramId, passed: true, errors: [] }
    }))
  }

  const readiness = await call(`/app/adjudication/final-readiness?taskId=${taskId}`, { token: wang.credential })
  console.log('READINESS=' + JSON.stringify(readiness.json?.data || readiness.json))
  if (readiness.json?.data?.ready === true) {
    await expect('最终确认任务', call('/app/adjudication/final-confirm-task', {
      method: 'POST', token: wang.credential, body: { taskId }
    }))
  }

  console.log('REAL_TASK_ID=' + taskId)
  console.log('REAL_DOCUMENT_ID=' + documentId)
  console.log('REAL_RESULT=PASS (' + results.length + ' checks)')
}

main().catch((error) => {
  console.error('REAL_RESULT=FAIL:', error.message)
  process.exit(1)
})
