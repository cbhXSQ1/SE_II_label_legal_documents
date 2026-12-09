import { saveSession, clearSession } from '@/utils/session'
import { IDENTITY_SYSTEM } from '@/utils/dict'
import {
  DOCUMENT_EXTENSIONS,
  DOCUMENT_UNSUPPORTED,
  MATERIAL_EXTENSIONS,
  MATERIAL_UNSUPPORTED,
  extensionOf
} from '@/utils/uploadRules'
import { roleCombinationError } from '@/utils/roles'
import { normalizeWorkflow, minAnnotators } from '@/utils/workflow'
import { describeIdentity, accountOptions, makeSession, requireSession } from './db'
import { buildZipBlob } from './zipBuilder'

const ok = (data, allowedActions = []) => ({ success: true, message: '成功', data, allowedActions })
const fail = (message) => ({ success: false, message, data: null, allowedActions: [] })

// 真实可打开的 xlsx 模板（与后端 /teaching-admin/import/template 的表头和列顺序一致）
const TEACHING_IMPORT_TEMPLATE_BASE64 = 'UEsDBBQAAAAIAHe9h10KCHnMCwEAAKgCAAATAAAAW0NvbnRlbnRfVHlwZXNdLnhtbK2SvU4DMRCEe57CchvFTigQQndJEaAEivAAi2/vzor/5HXC3dvjcwIFCqRJZdk7M99o5Wo9WMMOGEl7V/OlWHCGTvlGu67m79vn+T1nlMA1YLzDmo9IfL26qbZjQGLZ7KjmfUrhQUpSPVog4QO6PGl9tJDyNXYygNpBh/J2sbiTyruELs3TlMFX1SO2sDeJPQ35+VgkoiHONkfhxKo5hGC0gpTn8uCaX5T5iSCys2io14FmWcDlWcI0+Rtw8r3mzUTdIHuDmF7AZpUcjPz0cffh/U78H3KmpW9brbDxam+zRVCICA31iMkaUU5hQbvZZX4RkyzH8spFfvIv9KA0GqRrb6GEfpNl+WirL1BLAwQUAAAACAB3vYddBlnHgrEAAAAoAQAACwAAAF9yZWxzLy5yZWxzjc+xDoIwEAbg3adobpeCgzGGwmJMWA0+QG2PQoBe01aFt7ejGgfHy/33/bmyXuaJPdCHgayAIsuBoVWkB2sEXNvz9gAsRGm1nMiigBUD1NWmvOAkY7oJ/eACS4gNAvoY3ZHzoHqcZcjIoU2bjvwsYxq94U6qURrkuzzfc/9uQPVhskYL8I0ugLWrw39s6rpB4YnUfUYbf1R8JZIsvcEoYJn4k/x4IxqzhAKvSv7xYPUCUEsDBBQAAAAIAHe9h12WOM2p2AAAACgBAAAPAAAAeGwvd29ya2Jvb2sueG1sjY89TsRADIV7TjFyz06WAqEoyTYIaXs4wJBxNqPN2JE9/B1iBQXUdFDtBbhPlGswsGxPZVtP7/N71eoxDuYeRQNTDctFAQapZR9oU8PN9dXpBRhNjrwbmLCGJ1RYNSfVA8v2lnlrsp+0hj6lsbRW2x6j0wWPSFnpWKJL+ZSN1VHQee0RUxzsWVGc2+gCwYFQyn8Y3HWhxUtu7yJSOkAEB5dyeu3DqNBUvx/0bxpyMaeen/fz1+e0/5hf36eX3bR7y61+9LXPpcFIGfIia78E21T2iLDHls03UEsDBBQAAAAIAHe9h13gQpaKxwAAAKgBAAAaAAAAeGwvX3JlbHMvd29ya2Jvb2sueG1sLnJlbHOtkM2qwjAQhfc+RZi9ndaFyMW0m8sFt6IPENLpD7ZJyIw/fXuDoii4uAtXw5lhvnM46+oyDupEkXvvNBRZDoqc9XXvWg373d98BYrFuNoM3pGGiRiqcrbe0mAk/XDXB1YJ4lhDJxJ+ENl2NBrOfCCXLo2Po5EkY4vB2INpCRd5vsT4yoDyjak2tYa4qQtQuynQf9i+aXpLv94eR3LywQLPPh64I5IENbEl0fBcMd5GkSUq4Ocwi2+GYZmGVOYzyV0/7PGt4PIKUEsDBBQAAAAIAHe9h13W7dZMRQEAALYCAAANAAAAeGwvc3R5bGVzLnhtbKWSTWvDMAyG7/sVxvfVTWFjjMQ9DAq77NIOdnUTJzHYcrDV0uzXT47TLxjssJOk19IjyXa5PjnLjjpE46HixWLJmYbaNwa6in/uNo8vnEVU0CjrQVd81JGv5UMZcbR622uNjAgQK94jDq9CxLrXTsWFHzTQSeuDU0hh6EQcglZNTEXOitVy+SycMsBl2XrAyGp/AKQhZkGW8ZsdlSWl4EKWoJzO8ZuyZh9MEkXOnEykOmPtBbTiWZDloBB1gA0FbPZ340DrAC2VMVPeH9ldUGOxeropmAz13fvQ0CXerpAlWVrdIhUE0/XJoh9EOkT0jpzGqM6Dsgl5rpgdwtba2m266a/2jn1qGRzcxuF7U3F6srT92aWBZjdjcpD4t7TM/jeWndp7/gU9NbqjX1SWXrLiH+lr2CuC7Q/GooFfBiamuP44+QNQSwMEFAAAAAgAd72HXfzxNlMhAQAAhwIAABgAAAB4bC93b3Jrc2hlZXRzL3NoZWV0MS54bWydks9KAzEQxu8+RcjdZutBpGRT1NoXUB8g7I7dxd1kSUKrb+BFKvgHBGEPonsqeCi0iK+z3T6G00VEYS/by5D5kvnNl0x4/ypNyBiMjbXyabfjUQIq0GGsRj49PxvuHlBinVShTLQCn16DpX2xwyfaXNoIwBEEKOvTyLmsx5gNIkil7egMFO5caJNKh6kZMZsZkGFdlCZsz/P2WSpjRQWvtYF0UnCjJ8SgEVSDzeKwS4nzaaySWMGpM6jHVvC6bc9mMkBPyLVgxkBFNZ1Vn0X19VROF5w5wdnmMAt+YEdbwMq726r4aIAdt4KVs/fVS96AGbTCrOf5ev66enwulzfl4q35midtnVUPOcZm2HAbWHGPz/YfxnCyGP+Mmv3+IfENUEsBAhQAFAAAAAgAd72HXQoIecwLAQAAqAIAABMAAAAAAAAAAAAAAAAAAAAAAFtDb250ZW50X1R5cGVzXS54bWxQSwECFAAUAAAACAB3vYddBlnHgrEAAAAoAQAACwAAAAAAAAAAAAAAAAA8AQAAX3JlbHMvLnJlbHNQSwECFAAUAAAACAB3vYddljjNqdgAAAAoAQAADwAAAAAAAAAAAAAAAAAWAgAAeGwvd29ya2Jvb2sueG1sUEsBAhQAFAAAAAgAd72HXeBClorHAAAAqAEAABoAAAAAAAAAAAAAAAAAGwMAAHhsL19yZWxzL3dvcmtib29rLnhtbC5yZWxzUEsBAhQAFAAAAAgAd72HXdbt1kxFAQAAtgIAAA0AAAAAAAAAAAAAAAAAGgQAAHhsL3N0eWxlcy54bWxQSwECFAAUAAAACAB3vYdd/PE2UyEBAACHAgAAGAAAAAAAAAAAAAAAAACKBQAAeGwvd29ya3NoZWV0cy9zaGVldDEueG1sUEsFBgAAAAAGAAYAgAEAAOEGAAAAAA=='

function now() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

// —— Mock 内部通用辅助：把“写死的展示值”换成按种子/操作推导 ——

// 指南版本列表：最新导入在前（对齐后端 ORDER BY imported_at DESC）
function guideVersionsOf(db) {
  const list = Array.isArray(db.guide.versions) && db.guide.versions.length
    ? db.guide.versions
    : [{ version: db.guide.version, importedAt: db.guide.importedAt, operator: db.guide.operator, scope: db.guide.scope, status: 'ACTIVE' }]
  return list
    .map((v) => ({ ...v, operator: v.operator || v.operatorName || '', operatorName: v.operator || v.operatorName || '' }))
    .sort((a, b) => String(b.importedAt || '').localeCompare(String(a.importedAt || '')))
}

function findGuideVersion(db, version) {
  return guideVersionsOf(db).find((v) => v.version === version) || null
}

// 标注记录按“账号:任务:文书”隔离；同时兼容旧种子里的“任务:文书”键
function annotationKey(session, taskId, documentId) {
  return `${session.accountId}:${taskId}:${documentId}`
}

// 与后端 AllowedActionResolver 保持一致的标注员动作
const ANNOTATOR_ACTIONS = {
  DRAFT: [],
  PUBLISHED: ['阅读指南', '保存草稿', '提交切分'],
  CUTTING_PENDING: ['查看已提交切分'],
  CUTTING_CONFIRMED: ['保存草稿', '提交结构化标注'],
  STRUCTURED_PENDING: ['查看已提交标注'],
  REOPENED: ['继续修改并重新提交'],
  CONFIRMED: ['查看最终版本'],
  WITHDRAWN: []
}
const ARBITER_ACTIONS = {
  DRAFT: [],
  PUBLISHED: ['查看进度'],
  CUTTING_PENDING: ['比对标注', '裁定冲突', '确认统一切分'],
  CUTTING_CONFIRMED: ['查看统一切分'],
  STRUCTURED_PENDING: ['比对标注', '裁定冲突', '图示审查', '确认最终版本'],
  REOPENED: ['查看历史裁定'],
  CONFIRMED: ['查看最终版本'],
  WITHDRAWN: []
}
function actionsFor(identity, status) {
  if (identity === 'ANNOTATOR') return ANNOTATOR_ACTIONS[status] || []
  if (identity === 'ARBITER') return ARBITER_ACTIONS[status] || []
  return []
}
// 与后端 roundOrder/当前轮次推导一致：切分完成后进入结构化轮
function roundTypeOf(status) {
  return ['CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'CONFIRMED'].includes(status)
    ? 'STRUCTURED' : 'CUTTING'
}
function writableStatus(status) {
  return status === 'PUBLISHED' || status === 'CUTTING_CONFIRMED'
}

function taskAnnotationRows(db, taskId) {
  const rows = []
  for (const [key, value] of Object.entries(db.annotations || {})) {
    if (!value) continue
    const parts = key.split(':')
    const shaped = parts.length >= 3
      ? { annotatorId: parts[0], taskId: parts[1], documentId: parts.slice(2).join(':') }
      : { annotatorId: '', taskId: parts[0], documentId: parts.slice(1).join(':') }
    if (shaped.taskId !== taskId) continue
    rows.push({ ...shaped, ...value })
  }
  return rows
}

// 同一份统计同时给 /admin/overview 与 /task/:id/progress 使用，避免两边不一致
function progressOf(db, task) {
  const annotatorIds = task.annotatorIds || []
  const due = annotatorIds.length
  const submittedMap = {}
  for (const row of taskAnnotationRows(db, task.id)) {
    if (row.submitted && row.annotatorId) {
      submittedMap[row.annotatorId] = row.submittedAt || '2026-09-28 14:20'
    }
  }
  let submitted = Object.keys(submittedMap).length
  const seededSubmitted = task.status === 'CONFIRMED' || task.status === 'STRUCTURED_PENDING'
  // 种子任务没有标注记录时，用状态兜底；一旦有真实提交就以提交记录为准
  if (submitted === 0 && seededSubmitted) submitted = due
  const conflictCount = task.status === 'STRUCTURED_PENDING'
    ? (db.adjudication.diffs || []).filter((d) => !d.resolved).length
    : 0
  return {
    due,
    submitted,
    unsubmitted: Math.max(0, due - submitted),
    conflictCount,
    confirmedCount: task.status === 'CONFIRMED' ? 1 : 0,
    submittedMap,
    fallbackSubmitted: submitted > 0 && Object.keys(submittedMap).length === 0
  }
}

function classOf(db, classId) {
  return (db.classes || []).find((c) => c.id === classId) || null
}

function deadlineInfo(deadline) {
  if (!deadline) return { remainingSeconds: 0, overdue: false }
  const ts = new Date(String(deadline).replace(' ', 'T')).getTime()
  if (Number.isNaN(ts)) return { remainingSeconds: 0, overdue: false }
  const remainingSeconds = Math.max(0, Math.floor((ts - Date.now()) / 1000))
  return { remainingSeconds, overdue: remainingSeconds <= 0 }
}

function exerciseCompletionOf(db, studentId, exerciseId) {
  const answered = (db.answers || []).some((a) => a.studentId === studentId && a.exerciseId === exerciseId)
  return answered ? '已提交' : '未开始'
}

function expertQuestionView(q) {
  const content = q.content || [q.conflictLabel, q.guideClause, q.annotatorResults].filter(Boolean).join('；')
  const replyContent = q.replyContent
    || [q.conclusion, q.reason].filter((v) => v != null && String(v).trim() !== '').join('；')
    || ''
  return {
    ...q,
    id: q.id,
    questionId: q.id,
    content,
    replyContent,
    askedAt: q.askedAt || q.submittedAt || '',
    repliedAt: q.repliedAt || null
  }
}

function finalVersionOf(db, taskId, documentId, versionType) {
  const list = Array.isArray(db.finalVersions) ? db.finalVersions : []
  let match = list.find((v) =>
    v.taskId === taskId &&
    v.documentId === documentId &&
    (!versionType || (v.versionType || 'FINAL') === versionType)
  )
  const legacy = db.finalVersion
  if (!match && legacy && legacy.taskId === taskId && legacy.documentId === documentId &&
    (!versionType || (legacy.versionType || 'FINAL') === versionType)) {
    match = legacy
  }
  return match || null
}

// —— 任务流程 / 任务级最终确认就绪度（对齐后端 final-readiness 契约）——
function workflowOf(task) {
  return normalizeWorkflow(task && task.workflow)
}

// 以任务下的文书为准；老任务只有 documentId 时回退到该文书
function taskDocumentsOf(db, task) {
  let docs = (db.documents || []).filter((d) => d.taskId === task.id)
  if (!docs.length && task.documentId) {
    const hit = (db.documents || []).find((d) => d.id === task.documentId)
    docs = hit ? [hit] : [{ id: task.documentId, title: task.documentId }]
  }
  return docs
}

function readinessDocOf(db, task, doc, wf) {
  const confirmed = task.status === 'CONFIRMED'
  const cuttingRequired = !!wf.cuttingRequired
  const arbitrationRequired = !!wf.arbitrationRequired
  const diagramReviewRequired = !!wf.diagramReviewRequired

  const cuts = Array.isArray(db.unifiedCuts) ? db.unifiedCuts : []
  const hasUnifiedCut = cuts.some((c) => c.taskId === task.id && c.documentId === doc.id)
  const cuttingAdvanced = ['CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'CONFIRMED'].includes(task.status)
  const unifiedCutReady = !cuttingRequired || confirmed || hasUnifiedCut || cuttingAdvanced

  const diffs = (db.adjudication && db.adjudication.diffs) || []
  const decidedCount = arbitrationRequired ? diffs.filter((d) => d.resolved).length : 0
  const undecidedCount = arbitrationRequired ? diffs.filter((d) => !d.resolved).length : 0
  const arbitrationReady = !arbitrationRequired || confirmed || undecidedCount === 0

  const review = ((db.diagramReviews || {})[task.id + ':' + doc.id]) || null
  const diagramReviewPassed = !diagramReviewRequired || confirmed || !!(review && review.passed)

  const finalVersionReady = confirmed || !!finalVersionOf(db, task.id, doc.id, 'FINAL')

  const blockers = []
  if (cuttingRequired && !unifiedCutReady) blockers.push('统一切分尚未确认')
  if (wf.structuredRequired && !['STRUCTURED_PENDING', 'CONFIRMED'].includes(task.status)) {
    blockers.push('结构化标注尚未完成')
  }
  if (arbitrationRequired && !arbitrationReady) blockers.push('存在未裁定冲突')
  if (diagramReviewRequired && !diagramReviewPassed) blockers.push('图示审查尚未通过')

  return {
    documentId: doc.id,
    documentTitle: doc.title || doc.id,
    cuttingRequired,
    unifiedCutReady,
    arbitrationRequired,
    decidedCount,
    undecidedCount,
    arbitrationReady,
    diagramReviewRequired,
    diagramReviewPassed,
    finalVersionReady,
    blockers
  }
}

function readinessOf(db, task) {
  const wf = workflowOf(task)
  const documents = taskDocumentsOf(db, task).map((doc) => readinessDocOf(db, task, doc, wf))
  return {
    taskId: task.id,
    taskName: task.name,
    status: task.status,
    workflow: wf,
    documents,
    ready: documents.length > 0 && documents.every((doc) => doc.blockers.length === 0)
  }
}

function canHandleFinalTask(session, task) {
  if (!task) return false
  return task.arbiterId === session.accountId || task.managerId === session.accountId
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
  const body = ctx.body || {}
  const trim = (value) => (typeof value === 'string' ? value.trim() : '')
  const name = trim(body.name)
  const unit = trim(body.unit)
  const account = trim(body.account)
  const studentNo = trim(body.studentNo)
  const teacherNo = trim(body.teacherNo)
  const note = trim(body.note)
  const { system, identity } = body
  if (!name) return fail('请填写姓名')
  if (name.length > 50) return fail('姓名不能超过 50 个字符')
  if (!unit) return fail('请填写单位')
  if (unit.length > 100) return fail('单位不能超过 100 个字符')
  if (note.length > 500) return fail('说明不能超过 500 个字符')
  if (!system) return fail('请选择申请系统')
  if (!identity) return fail('请选择申请身份')
  if (IDENTITY_SYSTEM[identity] !== system) return fail('所选身份不属于申请的系统')
  if (account && !/^[A-Za-z0-9_.-]{3,64}$/.test(account)) {
    return fail('登录账号格式不正确，需为 3-64 位字母、数字、下划线、点或短横线')
  }
  if (studentNo && !/^[A-Za-z0-9_-]{1,64}$/.test(studentNo)) return fail('学号格式不正确')
  if (teacherNo && !/^[A-Za-z0-9_-]{1,64}$/.test(teacherNo)) return fail('工号格式不正确')
  if (!account) {
    if (identity === 'STUDENT' && !studentNo) return fail('请填写学号或登录账号')
    if (identity === 'TEACHER' && !teacherNo) return fail('请填写工号或登录账号')
    if (identity !== 'STUDENT' && identity !== 'TEACHER') return fail('请填写登录账号')
  }
  const login = account || studentNo || teacherNo || ('u_' + Math.random().toString(36).slice(2, 10))
  if (ctx.db.accounts.some((a) => a.account === login)) return fail('账号已经存在')
  const pendingLogin = (ctx.db.applications || [])
    .filter((a) => a.status === 'PENDING')
    .map((a) => a.account)
  if ([account, studentNo, teacherNo, login].some((value) => value && pendingLogin.includes(value))) {
    return fail('已有待审批申请，请勿重复提交')
  }
  const id = 'a' + Date.now()
  ctx.db.applications.push({
    id,
    account: login,
    name,
    unit,
    system,
    identity,
    studentNo,
    teacherNo,
    note,
    submittedAt: now(),
    status: 'PENDING'
  })
  return ok({ applicationId: id })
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
  const params = ctx.params || {}
  const keyword = String(params.keyword || '').trim()
  const pageNum = Number(params.page) || 1
  const sizeNum = Number(params.size) || 20
  let list = ctx.db.tasks.filter((t) => {
    if (s.identity === 'TASK_MANAGER') return t.managerId === s.accountId
    if (s.identity === 'ANNOTATOR') return t.annotatorIds.includes(s.accountId) && t.status !== 'DRAFT'
    if (s.identity === 'ARBITER') return t.arbiterId === s.accountId
    return false
  })
  if (keyword) {
    list = list.filter((t) => String(t.name || '').includes(keyword) || String(t.description || '').includes(keyword))
  }
  const total = list.length
  const start = (pageNum - 1) * sizeNum
  const records = list.slice(start, start + sizeNum)
  return ok({
    tasks: records.map((t) => ({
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
      documentId: t.documentId,
      workflow: t.workflow
    })),
    total,
    page: pageNum,
    size: sizeNum
  })
}

// —— 文书 ——
function documentDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const doc = ctx.db.documents.find((d) => d.id === path.id)
  if (!doc) return fail('文书不存在')
  const reasonText = doc.reasonText != null
    ? doc.reasonText
    : (path.id === 'D1' ? ctx.db.D1.reasonText : ctx.db.docSegmentsOf(path.id).map((p) => p[0]).join(''))
  const caseInfo = doc.caseInfo || (path.id === 'D1' ? ctx.db.D1.caseInfo : null)
  return ok({ ...doc, reasonText, caseInfo })
}

function documentSaveCaseInfo(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const doc = ctx.db.documents.find((d) => d.id === path.id)
  if (!doc) return fail('文书不存在')
  const payload = (ctx.body && ctx.body.caseInfo) ? ctx.body.caseInfo : (ctx.body || {})
  const merged = { ...(doc.caseInfo || (path.id === 'D1' ? ctx.db.D1.caseInfo : {})), ...payload }
  doc.caseInfo = merged
  if (path.id === 'D1' && ctx.db.D1) {
    ctx.db.D1.caseInfo = merged
  }
  if (merged.caseNo) doc.caseNo = merged.caseNo
  return ok(null)
}

// —— 标注 ——
function loadAnnotation(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = ctx.params || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (task && task.status === 'DRAFT') return fail('任务尚未发布')
  const ownKey = annotationKey(r.session, taskId, documentId)
  const legacyKey = taskId + ':' + documentId
  let saved = ctx.db.annotations[ownKey] || ctx.db.annotations[legacyKey]
  // 仲裁员/任务管理者没有自己的草稿时，回退到该文书最近一次已提交结果
  if (!saved && r.session.identity !== 'ANNOTATOR') {
    saved = taskAnnotationRows(ctx.db, taskId).find((row) => row.documentId === documentId && row.submitted)
  }
  let data
  if (saved) data = saved
  else if (documentId === 'D1') {
    data = { pieces: ctx.db.D1.pieces, segments: ctx.db.D1.segments, relations: ctx.db.D1.relations, diagram: ctx.db.D1.diagram }
  } else {
    data = ctx.db.buildAnnotation(ctx.db.docSegmentsOf(documentId))
  }
  // 仲裁员查看他人标注时，若没有图示则补充一份可审查的示例图示；标注员工作台保持原始空数据。
  if (r.session.identity !== 'ANNOTATOR' && (!data.diagram || data.diagram.length === 0)) {
    data = ctx.db.derivedAnnotation(data, documentId)
  }
  const content = JSON.parse(JSON.stringify(data))
  return ok(
    { content, submitted: !!(data && data.submitted), round: roundTypeOf(task?.status) },
    actionsFor(r.session.identity, task?.status)
  )
}

function saveDraft(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, pieces, segments, relations, diagram } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'DRAFT') return fail('任务尚未发布')
  if (!writableStatus(task.status)) return fail('当前任务状态不能保存草稿')
  const key = annotationKey(r.session, taskId, documentId)
  const prev = ctx.db.annotations[key] || ctx.db.annotations[taskId + ':' + documentId] || {}
  if (prev.submitted) return fail('本轮已经提交')
  ctx.db.annotations[key] = {
    ...prev, pieces, segments, relations, diagram,
    annotatorId: r.session.accountId, updatedAt: now()
  }
  return ok({ savedAt: now() })
}

function submit(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, pieces, segments, relations, diagram, round } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'DRAFT') return fail('任务尚未发布')
  if (!writableStatus(task.status)) return fail('当前任务状态不能提交')
  if (!Array.isArray(segments) || segments.length === 0) return fail('未完成项：尚未切分')
  const key = annotationKey(r.session, taskId, documentId)
  const prev = ctx.db.annotations[key] || {}
  const submittedAt = now()
  const roundType = round === 'STRUCTURED' ? 'STRUCTURED' : 'CUTTING'
  ctx.db.annotations[key] = {
    ...prev, pieces, segments, relations, diagram,
    annotatorId: r.session.accountId,
    submitted: true, submittedAt, round: roundType, submissionId: 'sub' + Date.now()
  }
  return ok(
    { submissionId: ctx.db.annotations[key].submissionId, submittedAt, round: roundType },
    roundType === 'CUTTING' ? ['查看已提交切分'] : ['查看已提交标注']
  )
}

// —— 标注指南确认（ANNO-01 / ANNO-02）——
function taskGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const taskId = (ctx.params || {}).taskId
  if (!taskId) return fail('任务不存在')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  const version = task.guide || ctx.db.guide.version
  const guide = findGuideVersion(ctx.db, version)
  const record = (ctx.db.guideReadings || {})[r.session.accountId + ':' + taskId]
  return ok({
    version,
    scope: guide ? guide.scope : '全部任务',
    confirmed: !!(record && record.confirmed),
    ...(ctx.db.guide.parsed || {})
  })
}

function confirmGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, confirmed } = ctx.body || {}
  if (!taskId) return fail('任务不存在')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!(task.annotatorIds || []).includes(r.session.accountId)) {
    return fail('只有本任务标注员可以标注')
  }
  const version = task.guide || ctx.db.guide.version
  ctx.db.guideReadings = ctx.db.guideReadings || {}
  ctx.db.guideReadings[r.session.accountId + ':' + taskId] = {
    accountId: r.session.accountId,
    taskId,
    version,
    readAt: now(),
    confirmedAt: confirmed ? now() : null,
    confirmed: !!confirmed
  }
  return ok(null, ['进入标注工作台'])
}

// —— 裁定 ——
function compare(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, annotatorA, annotatorB } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!annotatorA || !annotatorB) return fail('请选择两个标注员')
  if (annotatorA === annotatorB) return fail('请选择两个不同的标注员')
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
  const { taskId, conflictId, method, result, reason, valueB } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态，不能继续裁定冲突')
  if (!conflictId) return fail('缺少冲突编号')
  if (!String(reason || '').trim()) return fail('请填写裁定理由')
  const diff = (ctx.db.adjudication.diffs || []).find((d) => d.id === conflictId)
  if (!diff) return fail('冲突不存在')
  if (diff.resolved) return fail('该冲突已经裁定')
  diff.resolved = true
  diff.method = method || ''
  diff.result = result || ''
  diff.reason = reason || ''
  diff.decidedAt = now()
  // 区间多人裁定把选中人和各标注员取值放在 valueB（JSON），回填被采用的人。
  try {
    const parsed = JSON.parse(valueB || '{}')
    if (parsed && typeof parsed === 'object' && Array.isArray(parsed.values)) {
      diff.selectedAnnotatorId = parsed.selectedAnnotatorId || ''
    } else if (parsed && typeof parsed === 'object') {
      diff.selectedAnnotatorId = Object.keys(parsed).find((key) => parsed[key] === result) || ''
    } else {
      diff.selectedAnnotatorId = ''
    }
  } catch (e) {
    diff.selectedAnnotatorId = ''
  }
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
  const params = ctx.params || {}
  const keyword = String(params.keyword || '').trim()
  let docs = ctx.db.documents.map((d) => ({ ...d }))
  // 教师只看到教学系统文书，避免与标注系统文书混用
  if (r.session.identity === 'TEACHER') {
    docs = docs.filter((d) => (d.system || 'ANNOTATION') === 'TEACHING')
  }
  if (keyword) {
    docs = docs.filter((d) => String(d.title || '').includes(keyword) || String(d.caseNo || '').includes(keyword))
  }
  return ok(page(docs, Number(params.page) || 1, Number(params.size) || 20))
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
  return ok({ versions: guideVersionsOf(ctx.db) })
}

function uploadDocument(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { title, type, caseNo } = ctx.body || {}
  const id = 'D' + (ctx.db.documents.length + 1)
  const doc = {
    id, taskId: '', title: title || '未命名文书', caseNo: caseNo || '', type: type || '原始判决书',
    system: r.session.system || 'ANNOTATION'
  }
  ctx.db.documents.push(doc)
  return ok({ documentId: id, title: doc.title, caseNo: doc.caseNo, type: doc.type, reasonText: '', caseInfo: null, duplicated: false })
}

function createTask(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { name, description, deadline, guideVersion, documentId, annotatorIds, arbiterId, draft, workflow } = ctx.body || {}
  const wf = normalizeWorkflow(workflow)
  const min = minAnnotators(wf)
  if (!annotatorIds || annotatorIds.length < min) return fail(`至少需要${min}名标注员`)
  if (!arbiterId) return fail('请选择一名仲裁员')
  if (!deadline) return fail('缺少：截止时间')
  const deadlineTs = new Date(String(deadline).replace(' ', 'T')).getTime()
  if (!Number.isNaN(deadlineTs) && deadlineTs <= Date.now()) return fail('截止时间不能早于当前时间')
  const id = 'T' + (ctx.db.tasks.length + 1)
  ctx.db.tasks.push({
    id, name: name || '未命名任务', description: description || '', guide: guideVersion || 'v1.2', documentId,
    annotators: annotatorIds.map((x) => nameOf(ctx.db, x)),
    annotatorIds, arbiter: nameOf(ctx.db, arbiterId), arbiterId,
    managerId: r.session.accountId, due: deadline,
    status: draft ? 'DRAFT' : 'PUBLISHED', teaching: false,
    workflow: wf,
    publishedAt: draft ? '' : now()
  })
  return ok({ taskId: id })
}

function publishTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  t.status = 'PUBLISHED'
  if (!t.publishedAt) t.publishedAt = now()
  return ok(null)
}

function withdrawTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  const { reason } = ctx.body || {}
  t.status = 'WITHDRAWN'
  t.withdrawReason = reason || ''
  return ok(null, ['查看撤回原因'])
}

function taskProgress(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  const identity = r.session.identity
  if (!['TASK_MANAGER', 'ANNOTATOR', 'ARBITER', 'ADMIN'].includes(identity)) {
    return fail('当前身份不能查看任务进度')
  }
  if (identity === 'TASK_MANAGER' && t.managerId !== r.session.accountId) {
    return fail('无权查看该任务')
  }
  if (identity === 'ANNOTATOR' && !(t.annotatorIds || []).includes(r.session.accountId)) {
    return fail('无权查看该任务')
  }
  if (identity === 'ARBITER' && t.arbiterId !== r.session.accountId) {
    return fail('无权查看该任务')
  }
  const p = progressOf(ctx.db, t)
  return ok({
    due: p.due,
    submitted: p.submitted,
    unsubmitted: p.unsubmitted,
    conflictCount: p.conflictCount,
    confirmedCount: p.confirmedCount,
    annotators: (t.annotators || []).map((n, i) => {
      const id = (t.annotatorIds || [])[i]
      const realSubmittedAt = p.submittedMap[id]
      const submitted = !!realSubmittedAt || p.fallbackSubmitted
      return {
        id, name: n,
        submittedAt: realSubmittedAt || (p.fallbackSubmitted ? '2026-09-28 14:20' : ''),
        status: submitted ? '已提交' : '未提交'
      }
    })
  })
}

function taskDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  return ok({
    id: t.id,
    name: t.name,
    description: t.description || '',
    deadline: t.due || '',
    guideVersion: t.guide || '',
    documentId: t.documentId || '',
    annotatorIds: (t.annotatorIds || []).slice(),
    annotators: (t.annotators || []).slice(),
    arbiter: t.arbiter || '',
    status: t.status,
    workflow: normalizeWorkflow(t.workflow),
    publisher: nameOf(ctx.db, t.managerId),
    publishedAt: t.publishedAt || '',
    withdrawReason: t.withdrawReason || ''
  })
}

function updateTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  if (t.managerId !== r.session.accountId) return fail('只有任务发布者可以修改任务')
  if (t.status === 'CONFIRMED') return fail('任务已确认，不能修改')
  if (t.status === 'WITHDRAWN') return fail('任务已撤回')
  const { name, description, deadline, annotatorIds, arbiterId } = ctx.body || {}
  if (name !== undefined) {
    if (!String(name).trim()) return fail('任务名称不能为空')
    t.name = String(name).trim()
  }
  if (description !== undefined) t.description = description
  if (deadline !== undefined) {
    if (!String(deadline).trim()) return fail('缺少：截止时间')
    const deadlineTs = new Date(String(deadline).replace(' ', 'T')).getTime()
    if (!Number.isNaN(deadlineTs) && deadlineTs <= Date.now()) return fail('截止时间不能早于当前时间')
    t.due = deadline
  }
  if (Array.isArray(annotatorIds)) {
    t.annotatorIds = annotatorIds
    t.annotators = annotatorIds.map((id) => nameOf(ctx.db, id))
  }
  if (arbiterId !== undefined) {
    t.arbiterId = arbiterId
    t.arbiter = nameOf(ctx.db, arbiterId)
  }
  return ok(null)
}

function reopenTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  if (t.managerId !== r.session.accountId) return fail('只有任务发布者可以重开任务')
  if (t.status === 'CONFIRMED') return fail('任务已确认，不能重开')
  if (!['CUTTING_PENDING', 'CUTTING_CONFIRMED', 'STRUCTURED_PENDING'].includes(t.status)) {
    return fail('当前状态不能重开')
  }
  const { round, reason } = ctx.body || {}
  t.status = 'REOPENED'
  t.reopenRound = round || (t.reopenRound || 1) + 1
  t.reopenReason = reason || ''
  t.reopenedAt = now()
  return ok(null)
}

function exportTasks(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const tasks = ctx.db.tasks.filter((t) => t.status === 'CONFIRMED' && t.managerId === r.session.accountId)
  return ok({ tasks: tasks.map((t) => ({ id: t.id, name: t.name, confirmedAt: '2026-09-15 10:00', annotatorCount: (t.annotators || []).length, guideVersion: t.guide })) })
}

const DIAGRAM_MIME = { PNG: 'image/png', JPG: 'image/jpeg', SVG: 'image/svg+xml' }
const DIAGRAM_EXT = { PNG: 'png', JPG: 'jpg', SVG: 'svg' }

// Mock 模式下用浏览器 canvas 把 SVG 图示转成 PNG/JPG，保证导出格式与勾选一致。
// 转换失败（如运行环境没有 DOM）时回退为 SVG，并在 manifest 中标注实际格式。
function svgToRasterBytes(svg, mime) {
  return new Promise((resolve) => {
    if (typeof document === 'undefined' || typeof Image === 'undefined') {
      resolve(null)
      return
    }
    const img = new Image()
    img.onload = () => {
      try {
        const canvas = document.createElement('canvas')
        canvas.width = img.width || 480
        canvas.height = img.height || 160
        const c2d = canvas.getContext('2d')
        c2d.fillStyle = '#ffffff'
        c2d.fillRect(0, 0, canvas.width, canvas.height)
        c2d.drawImage(img, 0, 0)
        canvas.toBlob(async (blob) => {
          try {
            resolve(blob ? new Uint8Array(await blob.arrayBuffer()) : null)
          } catch (e) {
            resolve(null)
          }
        }, mime, 0.92)
      } catch (e) {
        resolve(null)
      }
    }
    img.onerror = () => resolve(null)
    img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg)
  })
}

async function exportCreate(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, content = '标注数据', dataFormat = 'Excel', diagramFormat = 'PNG', fileName } = ctx.body || {}
  const task = (ctx.db.tasks || []).find((t) => t.id === taskId) || (ctx.db.tasks || [])[0] || { id: taskId || 'T3', name: '标注导出任务', guide: 'v1.2' }
  // 按任务关联的文书取标注数据，而不是固定用 D1。
  const documentId = task.documentId
    || ((ctx.db.documents || []).find((d) => d.taskId === task.id) || {}).id
    || 'D1'
  const segPairs = ctx.db.docSegmentsOf ? ctx.db.docSegmentsOf(documentId) : []
  const sample = segPairs.length && ctx.db.buildAnnotation
    ? { ...ctx.db.buildAnnotation(segPairs), caseInfo: documentId === 'D1' ? (ctx.db.D1 || {}).caseInfo || {} : {} }
    : (ctx.db.D1 || { segments: [], relations: [], caseInfo: {} })
  const finalName = (fileName || (task.id + '_标注导出.zip')).replace(/(\.zip)+$/i, '') + '.zip'

  const files = [
    {
      name: 'manifest.json',
      content: JSON.stringify({
        taskId: task.id,
        taskName: task.name,
        documentId,
        guideVersion: task.guide || 'v1.2',
        content,
        dataFormat,
        diagramFormat,
        exportedAt: new Date().toISOString().slice(0, 19).replace('T', ' ')
      }, null, 2)
    }
  ]

  const includeData = content !== '论证图示'
  const includeDiagram = content !== '标注数据'

  if (includeData && (dataFormat === 'JSON' || dataFormat === '两者' || dataFormat === 'Both')) {
    files.push({
      name: 'annotation.json',
      content: JSON.stringify({
        taskId: task.id,
        taskName: task.name,
        documentId,
        caseInfo: sample.caseInfo || {},
        segments: sample.segments || [],
        relations: sample.relations || []
      }, null, 2)
    })
  }

  if (includeData && (dataFormat === 'Excel' || dataFormat === '两者' || dataFormat === 'Both')) {
    const rows = ['序号,类型,内容']
    for (const s of (sample.segments || [])) {
      const text = String(s.text || '').replace(/"/g, '""')
      rows.push(`${s.id || ''},${s.type || ''},"${text}"`)
    }
    files.push({ name: 'annotation.csv', content: '\uFEFF' + rows.join('\r\n') })
  }

  if (includeDiagram) {
    const segments = sample.segments || []
    const labelA = segments[0] ? `${segments[0].id || 'P1'}${segments[0].type ? ' (' + segments[0].type + ')' : ''}` : 'P1'
    const labelB = segments[1] ? `${segments[1].id || 'P2'}${segments[1].type ? ' (' + segments[1].type + ')' : ''}` : 'P2'
    const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="480" height="160"><rect width="100%" height="100%" fill="#f8fafc"/><text x="24" y="48" font-size="16" fill="#1b365d">法律论证结构图示（' + task.id + '）</text><rect x="24" y="72" width="140" height="44" rx="6" fill="#e6f0fa" stroke="#1b365d"/><text x="48" y="99" font-size="13" fill="#1b365d">' + labelA + '</text><line x1="164" y1="94" x2="256" y2="94" stroke="#1b365d" stroke-width="2"/><rect x="256" y="72" width="160" height="44" rx="6" fill="#eef7ed" stroke="#2e7d32"/><text x="280" y="99" font-size="13" fill="#2e7d32">' + labelB + '</text></svg>'
    const wantFormat = DIAGRAM_EXT[diagramFormat] ? diagramFormat : 'SVG'
    let diagramContent = svg
    let actualFormat = 'SVG'
    if (wantFormat !== 'SVG') {
      const raster = await svgToRasterBytes(svg, DIAGRAM_MIME[wantFormat])
      if (raster) {
        diagramContent = raster
        actualFormat = wantFormat
      }
    }
    files.push({ name: 'diagram.' + DIAGRAM_EXT[actualFormat], content: diagramContent })
    if (actualFormat !== wantFormat) {
      // 回退时同步修正 manifest，避免声明的格式与实际文件不一致。
      const manifest = JSON.parse(files[0].content)
      manifest.diagramFormat = actualFormat
      manifest.diagramFormatFallback = wantFormat
      files[0].content = JSON.stringify(manifest, null, 2)
    }
  }

  const blob = buildZipBlob(files)
  const downloadUrl = typeof URL !== 'undefined' && URL.createObjectURL ? URL.createObjectURL(blob) : ''
  return ok({ exportId: 'e' + Date.now(), fileName: finalName, downloadUrl })
}

function exportImport(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { fileId } = ctx.body || {}
  if (!fileId) return fail('请先上传导出文件')
  ctx.db.importedFiles = ctx.db.importedFiles || []
  if (ctx.db.importedFiles.includes(fileId)) return fail('该导出文件已导入过，请勿重复导入')
  const source = ctx.db.tasks.find((t) => t.status === 'CONFIRMED')
  const id = 'T' + (ctx.db.tasks.length + 1)
  ctx.db.tasks.push({
    id,
    name: source ? source.name + '（导入副本）' : '导入任务草稿',
    guide: source ? source.guide : ctx.db.guide.version,
    documentId: source ? source.documentId : '',
    annotators: source ? [...source.annotators] : [],
    annotatorIds: source ? [...source.annotatorIds] : [],
    arbiter: source ? source.arbiter : '',
    arbiterId: source ? source.arbiterId : '',
    managerId: r.session.accountId,
    due: source ? source.due : '',
    status: 'DRAFT',
    teaching: false,
    publishedAt: ''
  })
  ctx.db.importedFiles.push(fileId)
  const documentTitle = source
    ? (ctx.db.documents.find((d) => d.id === source.documentId)?.title || source.documentId)
    : ''
  return ok({
    taskId: id,
    preview: {
      taskName: source ? source.name : '导入任务草稿',
      guideVersion: source ? source.guide : ctx.db.guide.version,
      currentGuideVersion: ctx.db.guide.version,
      guideVersionMatch: true,
      documentTitle,
      documentCount: 1,
      submissionCount: 0,
      warnings: [],
      errors: []
    }
  })
}

// —— 文件 / 通知 / 指南解析 / 教师录分 ——
function fileUpload(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const file = ctx.body && ctx.body.file
  const type = (ctx.body && ctx.body.type) || 'OTHER'
  const name = (file && file.name) || (type === 'DOCUMENT' ? '上传文件.docx' : '上传文件.pdf')
  const ext = extensionOf(name)
  if (type === 'DOCUMENT' && (!ext || !DOCUMENT_EXTENSIONS.includes(ext))) {
    return fail(DOCUMENT_UNSUPPORTED)
  }
  if (type === 'MATERIAL' && (!ext || !MATERIAL_EXTENSIONS.includes(ext))) {
    return fail(MATERIAL_UNSUPPORTED)
  }
  return ok({ fileId: 'f' + Date.now(), fileName: name, format: ext || 'docx' })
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
  return ok({ content: { nonProps: p.nonProps, props: p.props, relations: p.relations, diagramRules: p.diagramRules || [] } })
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
  const conflicts = diffs.map((d) => ({
    conflictId: d.id,
    differenceType: d.kind,
    differenceObject: d.target,
    valueA: d.a,
    valueB: d.b,
    note: d.desc,
    method: d.method || '',
    result: d.result || '',
    reason: d.reason || '',
    decided: !!d.resolved
  }))
  return ok({ conflicts, decidedCount: conflicts.filter((c) => c.decided).length, undecidedCount: conflicts.filter((c) => !c.decided).length })
}

// 按原文区间对齐所有标注员，供 CompareView / DecideView 的多人表使用。
function intervalConflicts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId } = ctx.params || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  const ids = task.annotatorIds || []
  const names = task.annotators || []
  const annotators = ids.map((id, i) => ({ id, name: names[i] || nameOf(ctx.db, id) }))
  const doc = ctx.db[task.documentId]
  const documentText = (doc && (doc.reasonText || doc.text)) || ''
  const diffs = ctx.db.adjudication.diffs || []
  const conflicts = diffs.map((d, i) => {
    const start = 5 + i * 16
    const end = start + 10
    const values = annotators.map((a, idx) => {
      const value = idx === 0 ? d.a : d.b
      return {
        annotatorId: a.id,
        annotatorName: a.name,
        type: value,
        value,
        detail: d.desc,
        covered: true,
        elementStart: start,
        elementEnd: end
      }
    })
    return {
      conflictId: d.id,
      start,
      end,
      text: d.desc,
      differenceType: '区间标注',
      values,
      decided: !!d.resolved,
      selectedAnnotatorId: d.selectedAnnotatorId || '',
      selectedValue: d.result || '',
      method: d.method || '',
      reason: d.reason || ''
    }
  })
  const consistent = conflicts.filter((c) => new Set(c.values.map((v) => v.type)).size <= 1).length
  const agreement = conflicts.length ? Math.round((consistent / conflicts.length) * 1000) / 10 : 100
  return ok({
    annotators,
    agreement,
    difference: Math.round((100 - agreement) * 10) / 10,
    documentText,
    conflicts
  })
}

function expertQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const status = (ctx.params || {}).status
  let qs = (ctx.db.expertQuestions || []).filter((q) => q.expertId === r.session.accountId)
  if (status) qs = qs.filter((q) => q.status === status)
  const records = qs.map(expertQuestionView)
  return ok({
    records,
    total: records.length,
    page: Number((ctx.params || {}).page) || 1,
    size: Number((ctx.params || {}).size) || 20
  })
}

function expertQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, conflictId, guideClause, conflictLabel, annotatorResults, expertId, note } = ctx.body || {}
  if (!expertId) return fail('请选择领域专家')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态，不能提交领域专家')
  if (!conflictId) return fail('缺少冲突编号')
  if (!String(guideClause || '').trim() && !String(conflictLabel || '').trim()) {
    return fail('请填写指南条款或冲突标签后再提交领域专家')
  }
  const id = 'q' + ((ctx.db.expertQuestions || []).length + 1) + Date.now().toString().slice(-4)
  ctx.db.expertQuestions = ctx.db.expertQuestions || []
  ctx.db.expertQuestions.push({
    id,
    taskId,
    documentId: documentId || task.documentId || '',
    conflictId: conflictId || '',
    expertId,
    guideClause: guideClause || '',
    conflictLabel: conflictLabel || '',
    annotatorResults: annotatorResults || '',
    note: note || '',
    content: [conflictLabel, guideClause, annotatorResults].filter(Boolean).join('；'),
    status: 'PENDING',
    submittedAt: now(),
    askedAt: now(),
    repliedAt: null
  })
  return ok({ questionId: id }, ['查看待回复问题'])
}

function expertReply(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { questionId, id, conclusion, reason, needMore, unanswerable } = ctx.body || {}
  const qid = questionId || id
  const q = (ctx.db.expertQuestions || []).find((x) => x.id === qid || x.questionId === qid)
  if (!q) return fail('问题不存在')
  if (q.expertId !== r.session.accountId) return fail('只有被指定的专家可以回复')
  if (q.status !== 'PENDING') return fail('该问题已回复，请勿重复提交')
  if (!String(conclusion || '').trim() && !String(reason || '').trim()) return fail('请填写回复内容')
  q.status = unanswerable ? 'UNANSWERABLE' : needMore ? 'NEED_MORE' : 'REPLIED'
  q.conclusion = String(conclusion || '').trim()
  q.reason = String(reason || '').trim()
  q.replyContent = [q.conclusion, q.reason].filter(Boolean).join('；')
  q.repliedAt = now()
  return ok(null, ['查看待回复问题'])
}

function diagramReview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, diagramId, passed } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态，不能继续审查图示')
  if (!diagramId) return fail('图示不存在，无法审查')
  // 记录审查结果，供最终确认就绪度判断
  ctx.db.diagramReviews = ctx.db.diagramReviews || {}
  ctx.db.diagramReviews[taskId + ':' + (documentId || task.documentId || '')] = {
    passed: !!passed,
    diagramId,
    reviewedAt: now()
  }
  return ok(null)
}

// —— 任务级最终确认 ——
function finalReadiness(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const taskId = (ctx.params || {}).taskId || (ctx.query || {}).taskId
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!['ARBITER', 'TASK_MANAGER'].includes(r.session.identity)) return fail('当前身份不能确认最终版本')
  if (!canHandleFinalTask(r.session, task)) return fail('无权确认该任务')
  return ok(readinessOf(ctx.db, task))
}

function unifiedCut(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, sourceAnnotatorId } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!canHandleFinalTask(r.session, task)) return fail('无权确认该任务')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态')
  const wf = workflowOf(task)
  if (!wf.cuttingRequired) return fail('当前流程无需统一切分')
  if (!documentId) return fail('缺少文书编号')
  const doc = taskDocumentsOf(ctx.db, task).find((d) => d.id === documentId)
  if (!doc) return fail('文书不存在')
  ctx.db.unifiedCuts = ctx.db.unifiedCuts || []
  const source = sourceAnnotatorId || (task.annotatorIds || [])[0] || ''
  if (!ctx.db.unifiedCuts.some((c) => c.taskId === task.id && c.documentId === documentId)) {
    ctx.db.unifiedCuts.push({ taskId: task.id, documentId, sourceAnnotatorId: source, createdAt: now() })
  }
  return ok({ taskId: task.id, documentId, sourceAnnotatorId: source, unifiedAt: now() })
}

function finalConfirmTask(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!canHandleFinalTask(r.session, task)) return fail('无权确认该任务')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态')
  const readiness = readinessOf(ctx.db, task)
  if (!readiness.ready) {
    const blocked = readiness.documents.find((doc) => doc.blockers.length)
    return fail('任务尚未满足最终确认条件' + (blocked ? '：' + blocked.blockers.join('、') : ''))
  }
  const list = ctx.db.finalVersions || (ctx.db.finalVersions = [])
  const confirmedAt = now()
  readiness.documents.forEach((doc) => {
    let fv = list.find((v) =>
      v.taskId === task.id && v.documentId === doc.documentId && (v.versionType || 'FINAL') === 'FINAL'
    )
    if (!fv) {
      fv = { taskId: task.id, documentId: doc.documentId, versionType: 'FINAL' }
      list.push(fv)
    }
    fv.guideVersion = task.guide || ctx.db.guide.version
    fv.confirmedBy = r.session.name
    fv.confirmedAt = confirmedAt
    fv.status = 'CONFIRMED'
  })
  task.status = 'CONFIRMED'
  return ok(null)
}

function finalView(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, versionType } = ctx.params || {}
  if (!taskId || !documentId) return fail('任务或文书不能为空')
  const fv = finalVersionOf(ctx.db, taskId, documentId, versionType)
  return ok(fv ? {
    guideVersion: fv.guideVersion,
    confirmedBy: fv.confirmedBy,
    confirmedAt: fv.confirmedAt,
    status: fv.status,
    versionType: fv.versionType || 'FINAL'
  } : null)
}

function finalConfirm(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = ctx.body || {}
  if (!taskId || !documentId) return fail('任务或文书不能为空')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态')
  const confirmedAt = now()
  const list = ctx.db.finalVersions || (ctx.db.finalVersions = [])
  let fv = list.find((v) => v.taskId === taskId && v.documentId === documentId && (v.versionType || 'FINAL') === 'FINAL')
  if (!fv) {
    fv = { taskId, documentId, versionType: 'FINAL', status: 'CONFIRMED' }
    list.push(fv)
  }
  fv.guideVersion = task.guide || ctx.db.guide.version
  fv.confirmedBy = r.session.name
  fv.confirmedAt = confirmedAt
  fv.status = 'CONFIRMED'
  task.status = 'CONFIRMED'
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
  const status = ctx.params.status || 'PENDING'
  const rows = ctx.db.applications.filter((a) => status === 'ALL' || a.status === status)
  return ok(page(rows, Number(ctx.params.page) || 1))
}
function pushNotification(ctx, receiverId, content, type) {
  if (!receiverId) return
  if (!Array.isArray(ctx.db.notifications)) ctx.db.notifications = []
  ctx.db.notifications.unshift({
    id: 'n' + Date.now() + Math.random().toString(36).slice(2, 6),
    receiverId,
    content,
    type,
    time: now(),
    read: false
  })
}
function applicationStatusLabel(status) {
  return { PENDING: '待审批', APPROVED: '已通过', RETURNED: '已退回补充', REJECTED: '已拒绝' }[status] || status
}
function adminReview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { applicationId, action, note } = ctx.body || {}
  const app = ctx.db.applications.find((x) => x.id === applicationId)
  if (!app) return fail('账号申请不存在')
  if (app.status !== 'PENDING') return fail('这条申请已经审批')
  if (!['APPROVE', 'RETURN', 'REJECT'].includes(action)) return fail('审批动作不合法')
  const reviewNote = typeof note === 'string' ? note.trim() : ''
  let receiverId = null
  if (action === 'APPROVE') {
    const roles = Array.isArray(ctx.body.roles) && ctx.body.roles.length ? ctx.body.roles : [app.identity]
    const roleError = roleCombinationError(roles)
    if (roleError) return fail(roleError)
    if (app.system && roles.some((role) => IDENTITY_SYSTEM[role] !== app.system)) {
      return fail('所选身份不属于申请的系统')
    }
    const login = (app.account || '').trim()
    if (!login) return fail('申请缺少登录账号，无法批准')
    if (ctx.db.accounts.some((a) => a.account === login)) return fail('账号已经存在，无法批准该申请')
    const id = 'u' + Date.now()
    ctx.db.accounts.push({ id, account: login, password: '123456', name: app.name, unit: app.unit, status: 'ENABLED', roles })
    receiverId = id
    app.status = 'APPROVED'
  } else {
    const existing = ctx.db.accounts.find((a) => a.account === app.account)
    receiverId = existing ? existing.id : null
    app.status = action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  }
  app.note = reviewNote
  pushNotification(ctx, receiverId,
    '您的账号申请处理结果：' + applicationStatusLabel(app.status) + (reviewNote ? '，说明：' + reviewNote : ''),
    'APPROVAL_RESULT')
  return ok(null)
}
function adminAccounts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const keyword = String(ctx.params.keyword || '').trim().toLowerCase()
  const status = String(ctx.params.status || '').trim()
  const rows = ctx.db.accounts
    .filter((a) => !status || a.status === status)
    .filter((a) => !keyword
      || String(a.account || '').toLowerCase().includes(keyword)
      || String(a.name || '').toLowerCase().includes(keyword))
    .map((a) => ({ id: a.id, account: a.account, name: a.name, unit: a.unit, status: a.status, roles: a.roles }))
  return ok(page(rows, Number(ctx.params.page) || 1, Number(ctx.params.size) || 10))
}
function adminUpdateRoles(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { accountId, roles, status } = ctx.body || {}
  if (Array.isArray(roles)) {
    if (!roles.length) return fail('账号至少要有一个角色')
    const roleError = roleCombinationError(roles)
    if (roleError) return fail(roleError)
  }
  const acc = ctx.db.accounts.find((x) => x.id === accountId)
  if (!acc) return fail('账号不存在')
  if (roles) acc.roles = roles
  if (status) acc.status = status
  return ok(null)
}
function adminGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const versions = guideVersionsOf(ctx.db)
  return ok({ versions, list: versions, latest: versions[0] ? versions[0].version : null })
}
function adminGuideDetail(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  return ok({
    ...found,
    fileId: null,
    fileName: null,
    ...(ctx.db.guide.parsed || {})
  })
}
function adminImportGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { version, scope, content } = ctx.body || {}
  if (!version) return fail('版本号不能为空')
  if (!scope) return fail('适用范围不能为空')
  if (guideVersionsOf(ctx.db).some((v) => v.version === version)) return fail('版本号已存在')

  const importedAt = now()
  const operator = r.session.name
  ctx.db.guide.versions = Array.isArray(ctx.db.guide.versions) ? ctx.db.guide.versions : []
  ctx.db.guide.versions.unshift({ version, importedAt, operator, scope, status: 'ACTIVE' })
  ctx.db.guide.history = Array.isArray(ctx.db.guide.history) ? ctx.db.guide.history : []
  ctx.db.guide.history.unshift({
    version,
    date: importedAt.slice(0, 10),
    operator,
    note: '导入指南'
  })
  ctx.db.guide.version = version
  ctx.db.guide.importedAt = importedAt
  ctx.db.guide.operator = operator
  ctx.db.guide.scope = scope
  if (content) {
    ctx.db.guide.parsed = {
      nonProps: content.nonProps || [],
      props: content.props || [],
      relations: content.relations || [],
      diagramRules: content.diagramRules || []
    }
  }
  return ok({ version }, ['查看指南版本列表'])
}
function adminOverview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const tasks = ctx.db.tasks.map((t) => {
    const p = progressOf(ctx.db, t)
    const publisher = nameOf(ctx.db, t.managerId)
    return {
      id: t.id,
      taskId: t.id,
      name: t.name,
      publisher,
      publisherName: publisher,
      publishedAt: t.publishedAt || '2026-09-01',
      deadline: t.due,
      due: p.due,
      submitted: p.submitted,
      unsubmitted: p.unsubmitted,
      conflictCount: p.conflictCount,
      confirmedCount: p.confirmedCount,
      averageScore: null
    }
  })
  const conflictCount = tasks.reduce((sum, t) => sum + t.conflictCount, 0)
  return ok({
    taskCount: tasks.length,
    totalTasks: tasks.length,
    conflictCount,
    totalConflicts: conflictCount,
    tasks
  })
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
  const { id, category, description, difficulty } = ctx.body || {}
  const name = String((ctx.body || {}).name == null ? '' : (ctx.body || {}).name).trim()
  if (!name) return fail('知识点名称不能为空')
  if (ctx.db.knowledgePoints.some((k) => (k.name || '').trim() === name && k.id !== id)) return fail('知识点名称已经存在')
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
  const filled = (options || []).map((option) => String(option == null ? '' : option).trim()).filter(Boolean)
  if (['单选', '多选'].includes(type) && filled.length < 2) return fail('单选、多选题至少需要两个选项')
  if (['单选', '多选', '判断'].includes(type) && !String(answer == null ? '' : answer).trim()) return fail('请填写正确答案')
  const q = { id: id || ('q' + (ctx.db.questions.length + 1)), classId: 'c1', teacherId: r.session.accountId, type, stem, difficulty, points: pointIds, options: filled, answer, version: 1, status: '已发布' }
  if (id) { const old = ctx.db.questions.find((x) => x.id === id); if (old) Object.assign(old, q) } else ctx.db.questions.push(q)
  return ok({ id: q.id, version: 1 })
}
function teacherExercises(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { page: rawPage, size: rawSize } = ctx.params || {}
  const list = ctx.db.exercises.filter((e) => e.teacherId === r.session.accountId)
  return ok(page(list, Math.max(1, Number(rawPage) || 1), Math.max(1, Number(rawSize) || 20)))
}
function teacherSaveExercise(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, name, description, deadline, allowRedo, guideVersion, classId, questionIds, publish } = ctx.body || {}
  const published = publish !== false
  const current = id ? ctx.db.exercises.find((x) => x.id === id) : null
  const e = { id: id || ('e' + (ctx.db.exercises.length + 1)), teacherId: r.session.accountId, name, description, deadline, allowRedo, guideVersion, classId, questionIds, status: published ? '已发布' : '草稿', publishedAt: published ? '2026-09-21 09:00' : null, answersPublished: current ? !!current.answersPublished : false }
  if (id) { const old = ctx.db.exercises.find((x) => x.id === id); if (old) Object.assign(old, e) } else ctx.db.exercises.push(e)
  return ok({ id: e.id })
}
function teacherPublishAnswers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { exerciseId, published } = ctx.body || {}
  const exercise = ctx.db.exercises.find((x) => x.id === exerciseId)
  if (!exercise) return fail('练习任务不存在')
  exercise.answersPublished = !!published
  return ok(null)
}
function teacherClasses(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(ctx.db.classes || [{ classId: 'c1', classCode: 'LAW-2501', name: '法学2501班', teacherId: r.session.accountId, term: '2026-2027-1' }])
}
function teacherClassLearning(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const students = [{ id: 'u5', name: '张三', practiceCount: 1, bestScore: 90, recentScore: 87.5, completion: '已批改', weakPoints: ['支持关系'], materialsCompleted: 1, materialsTotal: 1, exercisesCompleted: 1, exercisesTotal: 1 }]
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
  const { answerId, score, feedback } = ctx.body || {}
  const a = ctx.db.answers.find((x) => x.id === answerId || x.answerId === answerId)
  if (!a) return fail('作答记录不存在')
  if ((score === null || score === undefined || score === '') && !(Number(a.score) > 0)) {
    return fail('请先录入得分')
  }
  if (score !== null && score !== undefined && score !== '') {
    const numericScore = Number(score)
    if (!Number.isFinite(numericScore) || numericScore < 0 || numericScore > 100) {
      return fail('得分应在0-100之间')
    }
    a.score = numericScore
  }
  const content = String(feedback || '').trim()
  if (!content) return fail('请填写反馈内容')
  const existing = a.teacherFeedback
  // 与后端保持一致：相同内容且得分未变化的重复提交不再重复写入/通知。
  if (existing && existing.text === content && Number(a.score) === Number(existing.score)) {
    return ok(null)
  }
  const time = now()
  a.teacherFeedback = { teacher: r.session.name, time, content, text: content, score: Number(a.score) }
  a.status = '已批改'
  ctx.db.notifications = ctx.db.notifications || []
  ctx.db.notifications.push({
    id: 'n' + (ctx.db.notifications.length + 1),
    receiverId: a.studentId,
    content: `教师反馈：${content}，得分：${Number(a.score)}`,
    type: 'TEACHER_FEEDBACK',
    time,
    read: false
  })
  return ok(null)
}

function teacherAnswers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { classId, exerciseId, studentId, page: rawPage, size: rawSize } = ctx.params || {}
  const rows = ctx.db.answers
    .filter((a) => !exerciseId || a.exerciseId === exerciseId)
    .filter((a) => !studentId || a.studentId === studentId)
    .filter((a) => {
      if (!classId) return true
      const exercise = ctx.db.exercises.find((x) => x.id === a.exerciseId)
      return !!exercise && exercise.classId === classId
    })
    .map((a) => {
      const student = ctx.db.accounts.find((x) => x.id === a.studentId)
      const exercise = ctx.db.exercises.find((x) => x.id === a.exerciseId)
      return {
        id: a.id,
        answerId: a.answerId || a.id,
        studentId: a.studentId,
        student: student ? student.name : a.studentId,
        exerciseId: a.exerciseId,
        exercise: exercise ? exercise.name : a.exerciseId,
        task: exercise ? exercise.name : a.exerciseId,
        submittedAt: a.submittedAt,
        score: a.score,
        status: a.status
      }
    })
    .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))
  return ok(page(rows, Math.max(1, Number(rawPage) || 1), Math.max(1, Number(rawSize) || 20)))
}

// —— 学生 ——
function studentMaterials(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const studentId = r.session.accountId
  const readings = ctx.db.materialReadings || {}
  const materials = ctx.db.materials
    .filter((m) => m.status === '已发布')
    .map((m) => {
      const cls = classOf(ctx.db, m.classId)
      const reading = readings[studentId + ':' + m.id]
      return {
        id: m.id,
        title: m.title,
        type: m.type,
        content: m.content || '',
        guideVersion: m.guideVersion,
        points: m.points || [],
        fileId: m.fileId || '',
        classId: m.classId,
        className: cls ? cls.name : '',
        status: m.status,
        publishedAt: m.publishedAt,
        studied: !!(reading && reading.studied),
        completionStatus: reading && reading.studied ? '已完成' : '未开始',
        durationSeconds: (reading && reading.durationSeconds) || 0,
        readAt: (reading && reading.readAt) || null
      }
    })
  return ok({ materials })
}
function studentConfirmMaterialRead(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const body = ctx.body || {}
  if (!body.materialId) return fail('学习材料不能为空')
  const material = ctx.db.materials.find((m) => m.id === body.materialId)
  if (!material) return fail('学习材料不存在')
  if (material.classId && material.classId !== 'c1') return fail('只能学习本班发布的学习材料')
  if (material.status !== '已发布') return fail('学习材料尚未发布')
  ctx.db.materialReadings = ctx.db.materialReadings || {}
  const key = r.session.accountId + ':' + material.id
  const prev = ctx.db.materialReadings[key]
  const readAt = now()
  ctx.db.materialReadings[key] = {
    studied: true,
    readAt,
    firstReadAt: (prev && prev.firstReadAt) || readAt,
    durationSeconds: ((prev && prev.durationSeconds) || 0) + Math.max(0, Number(body.durationSeconds) || 0)
  }
  return ok(null)
}
function studentExercises(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const studentId = r.session.accountId
  const exercises = ctx.db.exercises
    .filter((e) => e.status === '已发布')
    .map((e) => {
      const timing = deadlineInfo(e.deadline)
      return {
        id: e.id,
        name: e.name,
        deadline: e.deadline,
        allowRedo: !!e.allowRedo,
        status: e.status,
        completionStatus: exerciseCompletionOf(ctx.db, studentId, e.id),
        remainingSeconds: timing.remainingSeconds,
        overdue: timing.overdue,
        createdAt: e.publishedAt || '',
        description: e.description || '',
        guideVersion: e.guideVersion || ''
      }
    })
  return ok({ exercises })
}
function studentExerciseDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const e = ctx.db.exercises.find((x) => x.id === path.id)
  if (!e) return fail('练习任务不存在')
  const questions = (e.questionIds || []).map((qid) => ctx.db.questions.find((q) => q.id === qid)).filter(Boolean)
    .map((q) => ({
      questionId: q.questionId || q.id,
      type: q.type,
      stem: q.stem,
      documentId: q.documentId || null,
      difficulty: q.difficulty,
      pointIds: q.pointIds || [],
      options: q.options || [],
      standardAnswer: e.answersPublished ? (q.answer || q.standardJson || null) : null
    }))
  return ok({
    id: e.id,
    name: e.name,
    deadline: e.deadline,
    allowRedo: !!e.allowRedo,
    status: e.status,
    questions,
    description: e.description || '',
    guideVersion: e.guideVersion || ''
  })
}
function studentAnswerSubmit(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const body = ctx.body || {}
  const exercise = (ctx.db.exercises || []).find((e) => e.id === body.exerciseId)
  const submittedAnswers = Array.isArray(body.answers) ? body.answers : []
  const items = submittedAnswers.map((ans) => {
    const q = (ctx.db.questions || []).find((x) => x.id === ans.questionId || x.questionId === ans.questionId)
    return {
      questionId: ans.questionId,
      type: (q && q.type) || '单选',
      stem: (q && q.stem) || ans.questionId,
      answer: ans.content,
      score: 90,
      differences: [],
      questionVersion: (q && q.version) || 1
    }
  })
  const id = 'a' + (ctx.db.answers.length + 1)
  ctx.db.answers.push({
    id,
    studentId: r.session.accountId,
    exerciseId: body.exerciseId || (exercise && exercise.id) || 'e1',
    score: 90,
    status: '待教师批改',
    submittedAt: now(),
    items,
    differences: [],
    systemFeedback: '自动比对完成',
    teacherFeedback: null
  })
  return ok({ answerId: id, score: 90, status: '待教师批改', differences: [], systemFeedback: '自动比对完成' })
}
function studentAnswerDraft(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  ctx.db.studentDrafts = ctx.db.studentDrafts || {}
  ctx.db.studentDrafts[r.session.accountId + ':' + (ctx.body || {}).exerciseId] = (ctx.body || {}).answers || []
  return ok({ savedAt: now() })
}
function studentAnswerDraftGet(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  ctx.db.studentDrafts = ctx.db.studentDrafts || {}
  const key = r.session.accountId + ':' + ((ctx.query || {}).exerciseId || '')
  const answers = ctx.db.studentDrafts[key] || []
  return ok({ answers, savedAt: answers.length ? now() : null })
}
function studentAnswers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ answers: ctx.db.answers.filter((a) => a.studentId === r.session.accountId) })
}
function normalizeDiffItem(d) {
  return {
    type: d.type || d.dimension || d.kind || '差异',
    object: d.object || d.target || '',
    valueA: d.valueA ?? d.standard ?? d.a ?? '',
    valueB: d.valueB ?? d.student ?? d.b ?? '',
    note: d.note || d.desc || ''
  }
}
function studentAnswerDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const a = ctx.db.answers.find((x) => x.id === path.id || x.answerId === path.id)
  if (!a) return fail('作答记录不存在')
  const normalizedDiffs = (a.differences || []).map(normalizeDiffItem)
  let rawItems = a.items || []
  if (!rawItems.length) {
    const ex = (ctx.db.exercises || []).find((e) => e.id === a.exerciseId)
    const qids = (ex && ex.questionIds) || []
    rawItems = qids.map((qid) => {
      const q = (ctx.db.questions || []).find((x) => x.id === qid)
      return {
        questionId: qid,
        type: (q && q.type) || '单选',
        stem: (q && q.stem) || qid,
        answer: (q && q.options && q.options[1]) || '已作答',
        score: a.score,
        differences: normalizedDiffs,
        questionVersion: (q && q.version) || 1
      }
    })
  }
  const items = rawItems.map((item) => ({
    questionId: item.questionId,
    type: item.type || '单选',
    stem: item.stem || '',
    answer: item.answer,
    score: item.score,
    differences: (item.differences || []).map(normalizeDiffItem),
    questionVersion: item.questionVersion || 0,
    standardAnswer: null
  }))
  const tf = a.teacherFeedback
    ? { ...a.teacherFeedback, content: a.teacherFeedback.content || a.teacherFeedback.text || '' }
    : null
  return ok({
    answer: a,
    items,
    differences: normalizedDiffs,
    systemFeedback: a.systemFeedback,
    teacherFeedback: tf,
    timing: a.timing || null
  })
}
function studentLearning(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const studentId = r.session.accountId
  const query = ctx.query || {}
  const answers = ctx.db.answers.filter((a) => a.studentId === r.session.accountId)
  const readings = ctx.db.materialReadings || {}
  const inRange = (value) => {
    if (!query.from && !query.to) return true
    if (!value) return false
    if (query.from && String(value) < String(query.from)) return false
    if (query.to && String(value) > String(query.to)) return false
    return true
  }
  const materials = ctx.db.materials
    .filter((m) => m.status === '已发布')
    .map((m) => {
      const reading = readings[studentId + ':' + m.id]
      if (!reading) return null
      return {
        id: m.id,
        title: m.title,
        type: m.type,
        firstReadAt: reading.firstReadAt || reading.readAt,
        readAt: reading.readAt,
        durationSeconds: reading.durationSeconds || 0,
        completionStatus: '已学习'
      }
    })
    .filter((m) => m && inRange(m.readAt))
  return ok({
    materials,
    answers,
    stats: [{ practiceCount: answers.length, bestScore: 90, latestScore: 87.5, completionStatus: '已提交' }],
    points: [{ pointId: 'kp1', pointName: '支持关系', practiceCount: answers.length, bestScore: 90, latestScore: 87.5, completionStatus: '已提交' }]
  })
}

// —— 教学管理 ——
function teachingAdminImport(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  ctx.db.classes = ctx.db.classes || []
  ctx.db.classMembers = ctx.db.classMembers || []
  const cls = ctx.db.classes[0] || { id: 'c1', code: 'LAW-2501', name: '法学2501班', term: '2026-2027-1', teacherId: 'u2', studentCount: 0 }
  if (!ctx.db.classes.length) ctx.db.classes.push(cls)
  const rows = [
    { studentNo: '2026001', name: '张三' },
    { studentNo: '2026002', name: '李四' }
  ]
  for (const row of rows) {
    // 只按学号匹配账号，禁止按姓名匹配，避免同名同姓被错误合并。
    let acc = ctx.db.accounts.find((a) => a.account === row.studentNo)
    if (!acc) {
      acc = {
        id: 'u_imp_' + row.studentNo,
        account: row.studentNo,
        password: '123456',
        name: row.name,
        unit: '法学院',
        status: 'ENABLED',
        roles: ['STUDENT']
      }
      ctx.db.accounts.push(acc)
    }
    const member = ctx.db.classMembers.find((m) => m.classId === cls.id && m.studentNo === row.studentNo)
    if (member) {
      member.studentId = acc.id
      member.status = '在班'
    } else {
      ctx.db.classMembers.push({ classId: cls.id, studentId: acc.id, studentNo: row.studentNo, joinedAt: now(), status: '在班' })
    }
  }
  cls.studentCount = ctx.db.classMembers.filter((m) => m.classId === cls.id).length
  return ok({ importId: 'im' + Date.now(), classCount: 1, studentCount: rows.length, duplicateStudentNos: [], missingRows: [], unmatchedTeachers: [] })
}
function teachingAdminPreview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const cls = (ctx.db.classes && ctx.db.classes[0]) || { code: '测试2601', name: '测试2601班', term: '2026-2027-1' }
  const rows = [
    { row: 2, classNo: cls.code, className: cls.name, term: cls.term, teacherNo: 'T001', studentNo: '2026001', name: '张三', valid: true, reason: '' },
    { row: 3, classNo: cls.code, className: cls.name, term: cls.term, teacherNo: 'T001', studentNo: '2026002', name: '李四', valid: true, reason: '' }
  ]
  return ok({
    classCount: 1,
    studentCount: rows.length,
    failedRowCount: 0,
    duplicateStudentNos: [],
    missingRows: [],
    unmatchedTeachers: [],
    unmatchedTeacherRows: [],
    rows
  })
}
function teachingAdminTemplate(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ fileName: '班级学生导入模板.xlsx', contentBase64: TEACHING_IMPORT_TEMPLATE_BASE64 })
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
  const members = ctx.db.classMembers || []
  const classes = ctx.db.classes || []
  const list = ctx.db.accounts
    .filter((a) => a.roles.some((role) => role === 'TEACHER' || role === 'STUDENT'))
    .map((a) => {
      const m = members.find((cm) => cm.studentId === a.id)
      const cls = m ? classes.find((c) => c.id === m.classId) : classes.find((c) => c.teacherId === a.id)
      return { id: a.id, account: a.account, name: a.name, identity: a.roles[0], status: a.status, className: cls ? cls.name : '法学2501班' }
    })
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
  const { applicationId, action, identity, note } = ctx.body || {}
  const app = ctx.db.applications.find((x) => x.id === applicationId)
  if (!app) return fail('账号申请不存在')
  if (app.status !== 'PENDING') return fail('这条申请已经审批')
  if (!['APPROVE', 'RETURN', 'REJECT'].includes(action)) return fail('审批动作不合法')
  const reviewNote = typeof note === 'string' ? note.trim() : ''
  let receiverId = null
  if (action === 'APPROVE') {
    const targetIdentity = identity || app.identity
    if (!['TEACHER', 'STUDENT'].includes(targetIdentity)) return fail('教学账号身份只能是教师或学生')
    const login = (app.account || '').trim()
    if (!login) return fail('申请缺少登录账号，无法批准')
    if (ctx.db.accounts.some((a) => a.account === login)) return fail('账号已经存在，无法批准该申请')
    const id = 'u' + Date.now()
    ctx.db.accounts.push({
      id, account: login, password: '123456', name: app.name, unit: app.unit,
      status: 'ENABLED', roles: [targetIdentity]
    })
    receiverId = id
    app.status = 'APPROVED'
  } else {
    const existing = ctx.db.accounts.find((a) => a.account === app.account)
    receiverId = existing ? existing.id : null
    app.status = action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  }
  app.note = reviewNote
  pushNotification(ctx, receiverId,
    '您的教学系统账号申请处理结果：' + applicationStatusLabel(app.status) + (reviewNote ? '，说明：' + reviewNote : ''),
    'APPROVAL_RESULT')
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
  ['get', '/task/:id', taskDetail],
  ['post', '/task/create', createTask],
  ['post', '/task/:id/publish', publishTask],
  ['post', '/task/:id/update', updateTask],
  ['post', '/task/:id/withdraw', withdrawTask],
  ['post', '/task/:id/reopen', reopenTask],
  ['get', '/document/list', documentList],
  ['post', '/document/upload', uploadDocument],
  ['get', '/document/:id', documentDetail],
  ['post', '/document/:id/case-info', documentSaveCaseInfo],
  ['get', '/annotation/guide', taskGuide],
  ['post', '/annotation/confirm-guide', confirmGuide],
  ['get', '/annotation/load', loadAnnotation],
  ['post', '/annotation/draft', saveDraft],
  ['post', '/annotation/submit', submit],
  ['post', '/adjudication/compare', compare],
  ['post', '/adjudication/decide', decide],
  ['get', '/adjudication/conflicts', conflicts],
  ['get', '/adjudication/interval-conflicts', intervalConflicts],
  ['post', '/adjudication/expert-question', expertQuestion],
  ['get', '/adjudication/expert-questions', expertQuestions],
  ['post', '/adjudication/expert-reply', expertReply],
  ['post', '/adjudication/diagram-review', diagramReview],
  ['get', '/adjudication/final-readiness', finalReadiness],
  ['post', '/adjudication/unified-cut', unifiedCut],
  ['post', '/adjudication/final-confirm-task', finalConfirmTask],
  ['get', '/adjudication/final', finalView],
  ['post', '/adjudication/final-confirm', finalConfirm],
  ['get', '/export/tasks', exportTasks],
  ['post', '/export/create', exportCreate],
  ['post', '/export/import', exportImport],
  ['post', '/file/upload', fileUpload],
  ['get', '/notification', notificationList],
  ['post', '/notification/read', notificationRead],
  ['post', '/admin/guide/parse', guideParse],
  ['post', '/teacher/score', teacherScore],
  ['get', '/admin/applications', adminApplications],
  ['post', '/admin/applications/review', adminReview],
  ['get', '/admin/accounts', adminAccounts],
  ['post', '/admin/accounts/roles', adminUpdateRoles],
  ['get', '/admin/guide/:version', adminGuideDetail],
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
  ['post', '/teacher/exercises/answers', teacherPublishAnswers],
  ['get', '/teacher/classes', teacherClasses],
  ['get', '/teacher/class-learning', teacherClassLearning],
  ['post', '/teacher/threshold', teacherThreshold],
  ['get', '/teacher/targeted', teacherTargeted],
  ['post', '/teacher/feedback', teacherFeedback],
  ['get', '/teacher/answers', teacherAnswers],
  ['get', '/teacher/answer/:id', studentAnswerDetail],
  ['get', '/student/materials', studentMaterials],
  ['post', '/student/material/read', studentConfirmMaterialRead],
  ['get', '/student/exercises', studentExercises],
  ['get', '/student/exercise/:id', studentExerciseDetail],
  ['get', '/student/answer/draft', studentAnswerDraftGet],
  ['post', '/student/answer/draft', studentAnswerDraft],
  ['post', '/student/answer/submit', studentAnswerSubmit],
  ['get', '/student/answers', studentAnswers],
  ['get', '/student/answer/:id', studentAnswerDetail],
  ['get', '/student/learning', studentLearning],
  ['post', '/teaching-admin/import', teachingAdminImport],
  ['post', '/teaching-admin/import/preview', teachingAdminPreview],
  ['get', '/teaching-admin/import/template', teachingAdminTemplate],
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
  '/admin/guide': ['ADMIN'], '/admin/guide/:version': ['ADMIN'], '/admin/overview': ['ADMIN'],
  // 教师
  '/teacher/points': ['TEACHER'], '/teacher/points/delete': ['TEACHER'], '/teacher/materials': ['TEACHER'],
  '/teacher/materials/status': ['TEACHER'], '/teacher/questions': ['TEACHER'], '/teacher/exercises': ['TEACHER'],
  '/teacher/exercises/answers': ['TEACHER'],
  '/teacher/class-learning': ['TEACHER'], '/teacher/threshold': ['TEACHER'], '/teacher/targeted': ['TEACHER'],
  '/teacher/score': ['TEACHER'], '/teacher/feedback': ['TEACHER'],
  // 学生
  '/student/materials': ['STUDENT'], '/student/exercises': ['STUDENT'], '/student/exercise/:id': ['STUDENT'],
  '/student/answer/draft': ['STUDENT'], '/student/answer/submit': ['STUDENT'], '/student/answers': ['STUDENT'],
  '/student/answer/:id': ['STUDENT'], '/student/learning': ['STUDENT'],
  // 教学管理
  '/teaching-admin/import': ['TEACHING_ADMIN'], '/teaching-admin/import/:id/result': ['TEACHING_ADMIN'],
  '/teaching-admin/import/preview': ['TEACHING_ADMIN'], '/teaching-admin/import/template': ['TEACHING_ADMIN'],
  '/teaching-admin/classes': ['TEACHING_ADMIN'], '/teaching-admin/accounts': ['TEACHING_ADMIN'],
  '/teaching-admin/applications': ['TEACHING_ADMIN'], '/teaching-admin/applications/review': ['TEACHING_ADMIN'],
  // 任务
  '/task/create': ['TASK_MANAGER'], '/task/:id/publish': ['TASK_MANAGER'], '/task/:id/update': ['TASK_MANAGER'],
  '/task/:id/withdraw': ['TASK_MANAGER'], '/task/:id/reopen': ['TASK_MANAGER'],
  '/task/my': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER'], '/task/:id/progress': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER', 'ADMIN'],
  '/task/:id': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER', 'ADMIN'],
  // 文书
  '/document/list': ['TASK_MANAGER', 'TEACHER'], '/document/upload': ['TASK_MANAGER', 'TEACHER'],
  '/document/:id': ['TASK_MANAGER', 'TEACHER', 'ANNOTATOR', 'ARBITER'],
  '/document/:id/case-info': ['TASK_MANAGER', 'TEACHER', 'ADMIN'],
  // 标注
  '/annotation/guide': ['ANNOTATOR', 'TASK_MANAGER', 'ARBITER'], '/annotation/confirm-guide': ['ANNOTATOR'],
  '/annotation/load': ['ANNOTATOR', 'ARBITER'], '/annotation/draft': ['ANNOTATOR'], '/annotation/submit': ['ANNOTATOR'],
  // 裁定
  '/adjudication/compare': ['ARBITER'], '/adjudication/conflicts': ['ARBITER'], '/adjudication/interval-conflicts': ['ARBITER'], '/adjudication/decide': ['ARBITER'],
  '/adjudication/expert-question': ['ARBITER'], '/adjudication/expert-questions': ['EXPERT'], '/adjudication/expert-reply': ['EXPERT'],
  '/adjudication/diagram-review': ['ARBITER'], '/adjudication/final': ['ARBITER', 'TASK_MANAGER', 'ANNOTATOR'], '/adjudication/final-confirm': ['ARBITER'],
  '/adjudication/final-readiness': ['ARBITER', 'TASK_MANAGER'], '/adjudication/unified-cut': ['ARBITER', 'TASK_MANAGER'],
  '/adjudication/final-confirm-task': ['ARBITER', 'TASK_MANAGER'],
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
