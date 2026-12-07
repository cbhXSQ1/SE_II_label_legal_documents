import { saveSession, clearSession } from '@/utils/session'
import { IDENTITY_SYSTEM } from '@/utils/dict'
import { describeIdentity, accountOptions, makeSession, requireSession } from './db'

const ok = (data, allowedActions = []) => ({ success: true, message: '成功', data, allowedActions })
const fail = (message) => ({ success: false, message, data: null, allowedActions: [] })

function now() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

// —— 登录与身份 ——
function login(ctx) {
  const { account, password } = ctx.body || {}
  const acc = ctx.db.accounts.find((a) => a.account === account)
  if (!acc || acc.password !== password) return fail('账号或密码错误')
  if (acc.status === 'DISABLED') return fail('账号已停用，请联系管理员')
  const options = accountOptions(acc)
  if (options.length === 0) return fail('没有可进入的系统，请联系管理员')

  const session = makeSession(acc, null, null)
  if (options.length === 1) {
    const opt = options[0]
    session.system = opt.system
    session.identity = opt.identity
    session.systemName = opt.systemName
    session.identityName = opt.identityName
  }
  ctx.db.session = session
  saveSession(session)
  return ok({
    single: options.length === 1,
    identity: options.length === 1 ? options[0] : null,
    options,
    ...session
  })
}

function select(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { system, identity } = ctx.body || {}
  const acc = r.account
  if (!acc.roles.includes(identity) || IDENTITY_SYSTEM[identity] !== system) {
    return fail('当前账号没有这个身份')
  }
  const opt = describeIdentity(identity)
  const session = { ...r.session, system, identity, systemName: opt.systemName, identityName: opt.identityName }
  ctx.db.session = session
  saveSession(session)
  return ok(session)
}

function logout(ctx) {
  ctx.db.session = null
  clearSession()
  return ok(null)
}

function apply(ctx) {
  return ok({ applicationId: 'a' + Date.now() })
}

function options(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const acc = r.account
  return ok({
    name: acc.name,
    options: accountOptions(acc),
    currentSystem: r.session.system,
    currentIdentity: r.session.identity
  })
}

// —— 任务 ——
function myTasks(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const s = r.session
  const tasks = ctx.db.tasks.filter((t) => {
    if (s.identity === 'TASK_MANAGER') return t.managerId === s.accountId
    if (s.identity === 'ANNOTATOR') return t.annotatorIds.includes(s.accountId)
    if (s.identity === 'ARBITER') return t.arbiterId === s.accountId
    return false
  })
  return ok({ tasks: tasks.map((t) => ({
    id: t.id,
    name: t.name,
    guide: t.guide,
    due: t.due,
    status: t.status,
    teaching: t.teaching,
    annotators: t.annotators,
    annotatorIds: t.annotatorIds,
    arbiter: t.arbiter,
    arbiterId: t.arbiterId,
    documentId: t.documentId
  })) })
}

// —— 文书 ——
function documentDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const doc = ctx.db.documents.find((d) => d.id === path.id)
  if (!doc) return fail('文书不存在')
  const reasonText = path.id === 'D1' ? ctx.db.D1.reasonText : ctx.db.docSegmentsOf(path.id).map((p) => p[0]).join('')
  return ok({ ...doc, reasonText, caseInfo: path.id === 'D1' ? ctx.db.D1.caseInfo : null })
}

// —— 标注 ——
function loadAnnotation(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = ctx.params || {}
  const key = taskId + ':' + documentId
  const saved = ctx.db.annotations[key]
  let data
  if (saved) data = saved
  else if (documentId === 'D1') {
    data = { pieces: ctx.db.D1.pieces, segments: ctx.db.D1.segments, relations: ctx.db.D1.relations, diagram: ctx.db.D1.diagram }
  } else {
    data = ctx.db.buildAnnotation(ctx.db.docSegmentsOf(documentId))
  }
  const content = JSON.parse(JSON.stringify(data))
  return ok({ content, submitted: !!(data && data.submitted), round: 'STRUCTURED' })
}

function saveDraft(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, pieces, segments, relations, diagram } = ctx.body || {}
  ctx.db.annotations[taskId + ':' + documentId] = { pieces, segments, relations, diagram }
  return ok({ savedAt: now() })
}

function submit(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, pieces, segments, relations, diagram } = ctx.body || {}
  ctx.db.annotations[taskId + ':' + documentId] = { pieces, segments, relations, diagram, submitted: true }
  return ok({ submittedAt: now() }, ['查看最终版本'])
}

// —— 裁定 ——
function compare(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const diff = ctx.db.adjudication
  const items = diff.diffs.map((d) => ({ type: d.kind, object: d.target, valueA: d.a, valueB: d.b, note: d.desc }))
  return ok({
    agreement: 97,
    difference: 3,
    versionA: diff.versionA,
    versionB: diff.versionB,
    items
  }, ['进入裁定冲突', '切换标注员对'])
}

function decide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null, ['继续裁定', '查看未裁定项'])
}

// —— 任务管理 / 文书 / 导出 ——
const nameOf = (db, id) => {
  const a = db.accounts.find((x) => x.id === id)
  return a ? a.name : id
}

function documentList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const docs = ctx.db.documents.map((d) => ({ ...d }))
  return ok({ records: docs, total: docs.length, page: 1, size: 20 })
}

function userList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const identity = ctx.params.identity
  const users = []
  for (const a of ctx.db.accounts) {
    if (identity && !a.roles.includes(identity)) continue
    for (const role of a.roles) {
      if (identity && role !== identity) continue
      users.push({ id: a.id, name: a.name, identity: role })
    }
  }
  return ok({ users })
}

function guideList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const versions = [{ version: ctx.db.guide.version, importedAt: ctx.db.guide.importedAt, operator: ctx.db.guide.operator, scope: ctx.db.guide.scope }]
  return ok({ versions })
}

function uploadDocument(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { title, type, caseNo } = ctx.body || {}
  const id = 'D' + (ctx.db.documents.length + 1)
  const doc = { id, taskId: '', title: title || '未命名文书', caseNo: caseNo || '', type: type || '原始判决书' }
  ctx.db.documents.push(doc)
  return ok({ documentId: id, title: doc.title, caseNo: doc.caseNo, type: doc.type, reasonText: '', caseInfo: null, duplicated: false })
}

function createTask(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { name, description, deadline, guideVersion, documentId, annotatorIds, arbiterId, draft } = ctx.body || {}
  if (!annotatorIds || annotatorIds.length < 2) return fail('至少需要两名标注员')
  if (!arbiterId) return fail('请选择一名仲裁员')
  const id = 'T' + (ctx.db.tasks.length + 1)
  ctx.db.tasks.push({
    id, name: name || '未命名任务', guide: guideVersion || 'v1.2', documentId,
    annotators: annotatorIds.map((x) => nameOf(ctx.db, x)),
    annotatorIds, arbiter: nameOf(ctx.db, arbiterId), arbiterId,
    managerId: r.session.accountId, due: deadline || '',
    status: draft ? 'DRAFT' : 'PUBLISHED', teaching: false
  })
  return ok({ taskId: id })
}

function publishTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  t.status = 'PUBLISHED'
  return ok(null)
}

function withdrawTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  t.status = 'WITHDRAWN'
  return ok(null)
}

function taskProgress(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  const total = (t.annotatorIds || []).length
  const submitted = t.status === 'CONFIRMED' || t.status === 'STRUCTURED_PENDING' ? total : 0
  return ok({
    due: total,
    submitted,
    unsubmitted: total - submitted,
    conflictCount: t.status === 'STRUCTURED_PENDING' ? 3 : 0,
    confirmedCount: t.status === 'CONFIRMED' ? 1 : 0,
    annotators: (t.annotators || []).map((n, i) => ({
      id: (t.annotatorIds || [])[i], name: n,
      submittedAt: submitted ? '2026-09-28 14:20' : '',
      status: submitted ? '已提交' : '未提交'
    }))
  })
}

function exportTasks(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const tasks = ctx.db.tasks.filter((t) => t.status === 'CONFIRMED' && t.managerId === r.session.accountId)
  return ok({ tasks: tasks.map((t) => ({ id: t.id, name: t.name, confirmedAt: '2026-09-15 10:00', annotatorCount: (t.annotators || []).length, guideVersion: t.guide })) })
}

function exportCreate(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { fileName } = ctx.body || {}
  return ok({ exportId: 'e' + Date.now(), downloadUrl: '/mock/' + (fileName || 'export') + '.zip' })
}

// —— 文件 / 通知 / 指南解析 / 教师录分 ——
function fileUpload(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const file = ctx.body && ctx.body.file
  const name = (file && file.name) || '上传文件.docx'
  return ok({ fileId: 'f' + Date.now(), fileName: name, format: 'docx' })
}

function notificationList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const notis = (ctx.db.notifications || []).filter((n) => n.receiverId === r.session.accountId)
  return ok({ records: notis, total: notis.length, page: 1, size: 20 })
}

function notificationRead(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { notificationId } = ctx.body || {}
  const n = (ctx.db.notifications || []).find((x) => x.id === notificationId)
  if (n) n.read = true
  return ok(null)
}

function guideParse(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const p = ctx.db.guide.parsed
  return ok({ content: { nonProps: p.nonProps, props: p.props, relations: p.relations, diagramRules: [] } })
}

function teacherScore(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null)
}

// —— 裁定：冲突列表 / 专家 / 图示审查 / 最终版本 ——
function conflicts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const diffs = ctx.db.adjudication.diffs
  const conflicts = diffs.map((d) => ({ conflictId: d.id, differenceType: d.kind, differenceObject: d.target, valueA: d.a, valueB: d.b, note: d.desc, decided: !!d.resolved }))
  return ok({ conflicts, decidedCount: conflicts.filter((c) => c.decided).length, undecidedCount: conflicts.filter((c) => !c.decided).length })
}

function expertQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const qs = (ctx.db.expertQuestions || []).filter((q) => q.expertId === r.session.accountId)
  return ok({ records: qs, total: qs.length, page: 1, size: 20 })
}

function expertReply(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { questionId } = ctx.body || {}
  const q = (ctx.db.expertQuestions || []).find((x) => x.id === questionId)
  if (q) q.status = 'REPLIED'
  return ok(null)
}

function diagramReview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null)
}

function finalView(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const fv = ctx.db.finalVersion
  return ok(fv ? { guideVersion: fv.guideVersion, confirmedBy: fv.confirmedBy, confirmedAt: fv.confirmedAt, status: fv.status } : null)
}

function finalConfirm(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null)
}

// —— 通用分页 ——
function page(list, pageNum = 1, size = 20) {
  const total = list.length
  const start = (pageNum - 1) * size
  return { records: list.slice(start, start + size), total, page: pageNum, size }
}

// —— 管理后台 ——
function adminApplications(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.applications.filter((a) => a.status === 'PENDING'), Number(ctx.params.page) || 1))
}
function adminReview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { applicationId, action, note } = ctx.body || {}
  const app = ctx.db.applications.find((x) => x.id === applicationId)
  if (app) app.status = action === 'APPROVE' ? 'APPROVED' : action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  return ok(null)
}
function adminAccounts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.accounts.map((a) => ({ id: a.id, account: a.account, name: a.name, unit: a.unit, status: a.status, roles: a.roles }))
  return ok(page(list, Number(ctx.params.page) || 1))
}
function adminUpdateRoles(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { accountId, roles, status } = ctx.body || {}
  const acc = ctx.db.accounts.find((x) => x.id === accountId)
  if (acc) { if (roles) acc.roles = roles; if (status) acc.status = status }
  return ok(null)
}
function adminGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const versions = [{ version: ctx.db.guide.version, importedAt: ctx.db.guide.importedAt, operator: ctx.db.guide.operator, scope: ctx.db.guide.scope, status: '可用' }]
  return ok({ versions, latest: ctx.db.guide.version })
}
function adminImportGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ version: (ctx.body || {}).version || ctx.db.guide.version })
}
function adminOverview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const tasks = ctx.db.tasks.map((t) => ({
    id: t.id, name: t.name, publisher: nameOf(ctx.db, t.managerId), publishedAt: '2026-09-01', deadline: t.due,
    due: (t.annotators || []).length,
    submitted: t.status === 'CONFIRMED' || t.status === 'STRUCTURED_PENDING' ? (t.annotators || []).length : 0,
    unsubmitted: 0, conflictCount: t.status === 'STRUCTURED_PENDING' ? 3 : 0,
    confirmedCount: t.status === 'CONFIRMED' ? 1 : 0
  }))
  return ok({ taskCount: tasks.length, conflictCount: 3, tasks })
}

// —— 教师 ——
function teacherPoints(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.knowledgePoints.filter((k) => k.teacherId === r.session.accountId), Number(ctx.params.page) || 1))
}
function teacherSavePoint(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, name, category, description, difficulty } = ctx.body || {}
  if (ctx.db.knowledgePoints.some((k) => k.name === name && k.id !== id)) return fail('知识点名称已经存在')
  if (id) { const k = ctx.db.knowledgePoints.find((x) => x.id === id); if (k) Object.assign(k, { name, category, description, difficulty }) }
  else ctx.db.knowledgePoints.push({ id: 'kp' + (ctx.db.knowledgePoints.length + 1), teacherId: r.session.accountId, name, category, description, difficulty, materialCount: 0, questionCount: 0 })
  return ok({ id: id || ('kp' + ctx.db.knowledgePoints.length) })
}
function teacherDeletePoint(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  ctx.db.knowledgePoints = ctx.db.knowledgePoints.filter((k) => k.id !== (ctx.body || {}).id)
  return ok(null)
}
function teacherMaterials(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.materials.filter((m) => m.teacherId === r.session.accountId)))
}
function teacherSaveMaterial(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, title, type, guideVersion, pointIds, classId, publish } = ctx.body || {}
  const m = { id: id || ('m' + (ctx.db.materials.length + 1)), teacherId: r.session.accountId, title, type, guideVersion, points: pointIds, classId, status: publish ? '已发布' : '草稿', publishedAt: '2026-09-20 10:00' }
  if (id) { const old = ctx.db.materials.find((x) => x.id === id); if (old) Object.assign(old, m) } else ctx.db.materials.push(m)
  return ok({ id: m.id })
}
function teacherMaterialStatus(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, status } = ctx.body || {}
  const m = ctx.db.materials.find((x) => x.id === id)
  if (m) m.status = status
  return ok(null)
}
function teacherQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.questions.filter((q) => q.teacherId === r.session.accountId)))
}
function teacherSaveQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, type, stem, guideVersion, difficulty, pointIds, options, answer } = ctx.body || {}
  const q = { id: id || ('q' + (ctx.db.questions.length + 1)), classId: 'c1', teacherId: r.session.accountId, type, stem, difficulty, points: pointIds, options, answer, version: 1, status: '已发布' }
  if (id) { const old = ctx.db.questions.find((x) => x.id === id); if (old) Object.assign(old, q) } else ctx.db.questions.push(q)
  return ok({ id: q.id, version: 1 })
}
function teacherExercises(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.exercises.filter((e) => e.teacherId === r.session.accountId)))
}
function teacherSaveExercise(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, name, description, deadline, allowRedo, guideVersion, classId, questionIds } = ctx.body || {}
  const e = { id: id || ('e' + (ctx.db.exercises.length + 1)), teacherId: r.session.accountId, name, description, deadline, allowRedo, guideVersion, classId, questionIds, status: '已发布', publishedAt: '2026-09-21 09:00' }
  if (id) { const old = ctx.db.exercises.find((x) => x.id === id); if (old) Object.assign(old, e) } else ctx.db.exercises.push(e)
  return ok({ id: e.id })
}
function teacherClassLearning(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const students = [{ id: 'u5', name: '张三', materials: 1, exercises: 1, scores: [87.5], weakPoints: ['支持关系'] }]
  return ok({ students, threshold: 60 })
}
function teacherThreshold(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null)
}
function teacherTargeted(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ points: ['支持关系'], questions: ctx.db.questions })
}
function teacherFeedback(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { answerId, feedback } = ctx.body || {}
  const a = ctx.db.answers.find((x) => x.id === answerId)
  if (a) { a.teacherFeedback = { teacher: r.session.name, time: '2026-09-22 21:05', text: feedback }; a.status = '已批改' }
  return ok(null)
}

function teacherAnswers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.answers.map((a) => {
    const student = ctx.db.accounts.find((x) => x.id === a.studentId)
    const exercise = ctx.db.exercises.find((x) => x.id === a.exerciseId)
    return { id: a.id, student: student ? student.name : a.studentId, task: exercise ? exercise.name : a.exerciseId, submittedAt: a.submittedAt, score: a.score, status: a.status }
  })
  return ok({ answers: list })
}

// —— 学生 ——
function studentMaterials(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ materials: ctx.db.materials.filter((m) => m.status === '已发布').map((m) => ({ material: m, completionStatus: '未开始', duration: 0 })) })
}
function studentExercises(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ exercises: ctx.db.exercises.filter((e) => e.status === '已发布').map((e) => ({ exercise: e, completion: '已提交' })) })
}
function studentExerciseDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const e = ctx.db.exercises.find((x) => x.id === path.id)
  if (!e) return fail('练习任务不存在')
  const questions = e.questionIds.map((qid) => ctx.db.questions.find((q) => q.id === qid)).filter(Boolean)
  return ok({ ...e, questions })
}
function studentAnswerSubmit(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const id = 'a' + (ctx.db.answers.length + 1)
  ctx.db.answers.push({ id, studentId: r.session.accountId, exerciseId: (ctx.body || {}).exerciseId, score: 90, status: '待教师批改', submittedAt: '2026-09-22 20:18', differences: [], systemFeedback: '自动比对完成', teacherFeedback: null })
  return ok({ answerId: id, score: 90, status: '待教师批改', differences: [], systemFeedback: '自动比对完成' })
}
function studentAnswerDraft(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ savedAt: '2026-09-22 19:00' })
}
function studentAnswers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ answers: ctx.db.answers.filter((a) => a.studentId === r.session.accountId) })
}
function studentAnswerDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const a = ctx.db.answers.find((x) => x.id === path.id)
  if (!a) return fail('作答记录不存在')
  return ok({ answer: a, differences: a.differences, systemFeedback: a.systemFeedback, teacherFeedback: a.teacherFeedback })
}
function studentLearning(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ materials: [], answers: ctx.db.answers.filter((a) => a.studentId === r.session.accountId), stats: [{ pointId: 'kp1', practiceCount: 2, bestScore: 90, recentScore: 87.5, completion: '已提交' }] })
}

// —— 教学管理 ——
function teachingAdminImport(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ importId: 'im' + Date.now(), classCount: 1, studentCount: 2, duplicateStudentNos: [], missingRows: [], unmatchedTeachers: [] })
}
function teachingAdminImportResult(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ successClasses: 1, successStudents: 2, failedRows: [], downloadUrl: '' })
}
function teachingAdminClasses(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.classes.map((c) => ({ id: c.id, code: c.code, name: c.name, term: c.term, teacher: nameOf(ctx.db, c.teacherId), studentCount: c.studentCount }))))
}
function teachingAdminAccounts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.accounts.filter((a) => a.roles.some((role) => role === 'TEACHER' || role === 'STUDENT')).map((a) => ({ id: a.id, account: a.account, name: a.name, identity: a.roles[0], status: a.status, className: '法学2501班' }))
  return ok(page(list))
}
function teachingAdminApplications(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.applications.filter((a) => a.system === 'TEACHING' && a.status === 'PENDING')))
}
function teachingAdminReview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { applicationId, action } = ctx.body || {}
  const app = ctx.db.applications.find((x) => x.id === applicationId)
  if (app) app.status = action === 'APPROVE' ? 'APPROVED' : action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  return ok(null)
}

// —— 路由表 ——
const routes = [
  ['post', '/auth/login', login],
  ['post', '/auth/select', select],
  ['post', '/auth/logout', logout],
  ['post', '/auth/apply', apply],
  ['get', '/auth/options', options],
  ['get', '/user/list', userList],
  ['get', '/guide/list', guideList],
  ['get', '/task/my', myTasks],
  ['get', '/task/:id/progress', taskProgress],
  ['post', '/task/create', createTask],
  ['post', '/task/:id/publish', publishTask],
  ['post', '/task/:id/withdraw', withdrawTask],
  ['get', '/document/list', documentList],
  ['post', '/document/upload', uploadDocument],
  ['get', '/document/:id', documentDetail],
  ['get', '/annotation/load', loadAnnotation],
  ['post', '/annotation/draft', saveDraft],
  ['post', '/annotation/submit', submit],
  ['post', '/adjudication/compare', compare],
  ['post', '/adjudication/decide', decide],
  ['get', '/adjudication/conflicts', conflicts],
  ['get', '/adjudication/expert-questions', expertQuestions],
  ['post', '/adjudication/expert-reply', expertReply],
  ['post', '/adjudication/diagram-review', diagramReview],
  ['get', '/adjudication/final', finalView],
  ['post', '/adjudication/final-confirm', finalConfirm],
  ['get', '/export/tasks', exportTasks],
  ['post', '/export/create', exportCreate],
  ['post', '/file/upload', fileUpload],
  ['get', '/notification', notificationList],
  ['post', '/notification/read', notificationRead],
  ['post', '/admin/guide/parse', guideParse],
  ['post', '/teacher/score', teacherScore],
  ['get', '/admin/applications', adminApplications],
  ['post', '/admin/applications/review', adminReview],
  ['get', '/admin/accounts', adminAccounts],
  ['post', '/admin/accounts/roles', adminUpdateRoles],
  ['get', '/admin/guide', adminGuide],
  ['post', '/admin/guide/import', adminImportGuide],
  ['get', '/admin/overview', adminOverview],
  ['get', '/teacher/points', teacherPoints],
  ['post', '/teacher/points', teacherSavePoint],
  ['post', '/teacher/points/delete', teacherDeletePoint],
  ['get', '/teacher/materials', teacherMaterials],
  ['post', '/teacher/materials', teacherSaveMaterial],
  ['post', '/teacher/materials/status', teacherMaterialStatus],
  ['get', '/teacher/questions', teacherQuestions],
  ['post', '/teacher/questions', teacherSaveQuestion],
  ['get', '/teacher/exercises', teacherExercises],
  ['post', '/teacher/exercises', teacherSaveExercise],
  ['get', '/teacher/class-learning', teacherClassLearning],
  ['post', '/teacher/threshold', teacherThreshold],
  ['get', '/teacher/targeted', teacherTargeted],
  ['post', '/teacher/feedback', teacherFeedback],
  ['get', '/teacher/answers', teacherAnswers],
  ['get', '/student/materials', studentMaterials],
  ['get', '/student/exercises', studentExercises],
  ['get', '/student/exercise/:id', studentExerciseDetail],
  ['post', '/student/answer/draft', studentAnswerDraft],
  ['post', '/student/answer/submit', studentAnswerSubmit],
  ['get', '/student/answers', studentAnswers],
  ['get', '/student/answer/:id', studentAnswerDetail],
  ['get', '/student/learning', studentLearning],
  ['post', '/teaching-admin/import', teachingAdminImport],
  ['get', '/teaching-admin/import/:id/result', teachingAdminImportResult],
  ['get', '/teaching-admin/classes', teachingAdminClasses],
  ['get', '/teaching-admin/accounts', teachingAdminAccounts],
  ['get', '/teaching-admin/applications', teachingAdminApplications],
  ['post', '/teaching-admin/applications/review', teachingAdminReview]
]

// 接口 → 允许的身份（不在表里的接口 = 任何已登录用户可访问）
const ROLE_MAP = {
  // 管理后台
  '/admin/applications': ['ADMIN'], '/admin/applications/review': ['ADMIN'], '/admin/accounts': ['ADMIN'],
  '/admin/accounts/roles': ['ADMIN'], '/admin/guide/parse': ['ADMIN'], '/admin/guide/import': ['ADMIN'],
  '/admin/guide': ['ADMIN'], '/admin/overview': ['ADMIN'],
  // 教师
  '/teacher/points': ['TEACHER'], '/teacher/points/delete': ['TEACHER'], '/teacher/materials': ['TEACHER'],
  '/teacher/materials/status': ['TEACHER'], '/teacher/questions': ['TEACHER'], '/teacher/exercises': ['TEACHER'],
  '/teacher/class-learning': ['TEACHER'], '/teacher/threshold': ['TEACHER'], '/teacher/targeted': ['TEACHER'],
  '/teacher/score': ['TEACHER'], '/teacher/feedback': ['TEACHER'],
  // 学生
  '/student/materials': ['STUDENT'], '/student/exercises': ['STUDENT'], '/student/exercise/:id': ['STUDENT'],
  '/student/answer/draft': ['STUDENT'], '/student/answer/submit': ['STUDENT'], '/student/answers': ['STUDENT'],
  '/student/answer/:id': ['STUDENT'], '/student/learning': ['STUDENT'],
  // 教学管理
  '/teaching-admin/import': ['TEACHING_ADMIN'], '/teaching-admin/import/:id/result': ['TEACHING_ADMIN'],
  '/teaching-admin/classes': ['TEACHING_ADMIN'], '/teaching-admin/accounts': ['TEACHING_ADMIN'],
  '/teaching-admin/applications': ['TEACHING_ADMIN'], '/teaching-admin/applications/review': ['TEACHING_ADMIN'],
  // 任务
  '/task/create': ['TASK_MANAGER'], '/task/:id/publish': ['TASK_MANAGER'], '/task/:id/update': ['TASK_MANAGER'],
  '/task/:id/withdraw': ['TASK_MANAGER'], '/task/:id/reopen': ['TASK_MANAGER'],
  '/task/my': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER'], '/task/:id/progress': ['TASK_MANAGER', 'ARBITER'],
  // 文书
  '/document/list': ['TASK_MANAGER', 'TEACHER'], '/document/upload': ['TASK_MANAGER', 'TEACHER'],
  '/document/:id': ['TASK_MANAGER', 'TEACHER', 'ANNOTATOR', 'ARBITER'],
  // 标注
  '/annotation/guide': ['ANNOTATOR', 'TASK_MANAGER', 'ARBITER'], '/annotation/confirm-guide': ['ANNOTATOR'],
  '/annotation/load': ['ANNOTATOR', 'ARBITER'], '/annotation/draft': ['ANNOTATOR'], '/annotation/submit': ['ANNOTATOR'],
  // 裁定
  '/adjudication/compare': ['ARBITER'], '/adjudication/conflicts': ['ARBITER'], '/adjudication/decide': ['ARBITER'],
  '/adjudication/expert-question': ['ARBITER'], '/adjudication/expert-questions': ['EXPERT'], '/adjudication/expert-reply': ['EXPERT'],
  '/adjudication/diagram-review': ['ARBITER'], '/adjudication/final': ['ARBITER', 'TASK_MANAGER', 'ANNOTATOR'], '/adjudication/final-confirm': ['ARBITER'],
  // 导出
  '/export/tasks': ['TASK_MANAGER'], '/export/create': ['TASK_MANAGER'], '/export/import': ['TASK_MANAGER']
}

export function matchRoute(method, url) {
  for (const [m, pattern, handler] of routes) {
    if (m !== method) continue
    const keys = []
    const regex = new RegExp(
      '^' + pattern.replace(/:[^/]+/g, (k) => { keys.push(k.slice(1)); return '([^/]+)' }) + '$'
    )
    const match = url.match(regex)
    if (match) {
      const pathParams = {}
      keys.forEach((k, i) => { pathParams[k] = decodeURIComponent(match[i + 1]) })
      const roles = ROLE_MAP[pattern]
      return (ctx) => {
        if (roles && roles.length > 0) {
          const identity = ctx.db.session && ctx.db.session.identity
          if (!identity || !roles.includes(identity)) {
            return { success: false, message: '当前身份无权访问该接口', data: null, allowedActions: [] }
          }
        }
        return handler(ctx, pathParams)
      }
    }
  }
  return null
}
