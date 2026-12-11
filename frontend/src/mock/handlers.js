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
import { readZipEntries, textEntry } from './zipReader'
import { readXlsxRows } from './xlsxReader'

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

function cloneGuideContent(content) {
  return JSON.parse(JSON.stringify(content || {}))
}

// 指南解析内容按版本隔离：优先读版本自己的解析结果，老数据回退到当前版本。
function guideParsedOf(db, version) {
  const guide = (db && db.guide) || {}
  const byVersion = guide.parsedByVersion || {}
  if (version && byVersion[version]) return cloneGuideContent(byVersion[version])
  if (!version || version === guide.version) return cloneGuideContent(guide.parsed || {})
  const fallback = guide.versions && guide.versions[0]
    ? byVersion[guide.versions[0].version]
    : null
  return cloneGuideContent(fallback || guide.parsed || {})
}

function currentGuideVersion(db) {
  const versions = guideVersionsOf(db)
  const active = versions.find((v) => String(v.status || 'ACTIVE').toUpperCase() === 'ACTIVE')
  return (active && active.version) || (versions[0] && versions[0].version) || (db.guide && db.guide.version) || ''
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
  return status === 'PUBLISHED' || status === 'CUTTING_CONFIRMED' || status === 'REOPENED'
}

// 截止时间口径对齐后端 TaskRule.canSubmit：到达截止时刻后即不可再保存/提交。
function taskOverdue(task) {
  if (!task || !task.due) return false
  const ts = new Date(String(task.due).replace(' ', 'T')).getTime()
  if (Number.isNaN(ts)) return false
  return Date.now() > ts
}

function submitStatusOf(task, roundType) {
  if (!task) return null
  if (task.status === 'REOPENED') {
    return roundType === 'STRUCTURED' ? 'STRUCTURED_PENDING' : 'CUTTING_PENDING'
  }
  if (task.status === 'PUBLISHED' && roundType === 'CUTTING') return 'CUTTING_PENDING'
  if (task.status === 'CUTTING_CONFIRMED' && roundType === 'STRUCTURED') return 'STRUCTURED_PENDING'
  return null
}

function isTaskAnnotator(task, accountId) {
  return !!task && Array.isArray(task.annotatorIds) && task.annotatorIds.includes(accountId)
}

function isTaskArbiter(task, accountId) {
  return !!task && !!task.arbiterId && task.arbiterId === accountId
}

function effectiveDecision(decision) {
  if (!decision || !decision.resolved) return false
  const result = String(decision.result || '').trim()
  if (!result) return false
  const method = String(decision.method || '')
  // “提交专家”只是挂起冲突，专家未回复前不能算已裁定。
  return !method.includes('专家') && !result.includes('专家')
}

function docTextOf(db, documentId) {
  const doc = (db.documents || []).find((d) => d.id === documentId)
  if (doc && typeof doc.reasonText === 'string' && doc.reasonText) return doc.reasonText
  if (doc && typeof doc.content === 'string' && doc.content) return doc.content
  if (documentId === 'D1' && db.D1 && db.D1.reasonText) return db.D1.reasonText
  return (db.docSegmentsOf ? db.docSegmentsOf(documentId) : []).map((pair) => pair[0]).join('')
}

function typedSegmentsOf(db, documentId) {
  if (documentId === 'D1' && db.D1 && Array.isArray(db.D1.segments) && db.D1.segments.length) {
    return db.D1.segments.map((s) => ({ id: s.id, text: s.text, type: s.type || '' }))
  }
  if (db.buildAnnotation && db.docSegmentsOf) {
    return (db.buildAnnotation(db.docSegmentsOf(documentId)).segments || [])
      .map((s) => ({ id: s.id, text: s.text, type: s.type || '' }))
  }
  return []
}

const CONFLICT_ALT_TYPE = {
  SF: 'SM', GF: 'GM-L', SM: 'SF', 'SM-C': 'SM', 'GM-L': 'GM-I', 'GM-I': 'GM-U', 'GM-U': 'GM-L',
  'GM-M': 'GM-L', 'GM-O': 'GM-U'
}

function latestSubmissionsByAnnotator(db, taskId, documentId, roundType) {
  const latest = {}
  for (const row of taskAnnotationRows(db, taskId)) {
    if (!row.submitted || row.documentId !== documentId) continue
    if (roundType && row.round && row.round !== roundType) continue
    const prev = latest[row.annotatorId]
    if (!prev || String(row.submittedAt || '').localeCompare(String(prev.submittedAt || '')) >= 0) {
      latest[row.annotatorId] = row
    }
  }
  return latest
}

function buildConflictSet(db, task, documentId, roundType) {
  const latest = latestSubmissionsByAnnotator(db, task.id, documentId, roundType)
  const annotatorIds = (task.annotatorIds || []).filter((id) => latest[id])
  const conflicts = []
  if (annotatorIds.length >= 2) {
    const a = typedSegmentsOfRow(latest[annotatorIds[0]])
    const b = typedSegmentsOfRow(latest[annotatorIds[1]])
    const size = Math.min(a.length, b.length)
    for (let index = 0; index < size; index += 1) {
      const left = a[index]
      const right = b[index]
      if (!left || !right) continue
      if ((left.type || '') !== (right.type || '')) {
        conflicts.push({
          id: 'd' + (conflicts.length + 1),
          kind: '标签选择',
          target: left.id || 'P' + (index + 1),
          desc: (left.id || 'P' + (index + 1)) + ' 的要素类型不一致',
          a: left.type || '未标注',
          b: right.type || '未标注',
          resolved: false
        })
      } else if ((left.text || '') !== (right.text || '')) {
        conflicts.push({
          id: 'd' + (conflicts.length + 1),
          kind: '标注边界',
          target: (left.id || 'P' + (index + 1)) + '-' + (right.id || 'P' + (index + 1)),
          desc: '切割范围不一致',
          a: left.text || '未标注',
          b: right.text || '未标注',
          resolved: false
        })
      }
    }
  }
  if (!conflicts.length && roundType === 'CUTTING') {
    // 切分轮在没有足够真实提交时，用文书自身的段落生成“每篇文书各不相同”的演示冲突，
    // 避免所有文书共用同一组冲突。结构化轮以真实提交为准，不凭空造冲突。
    const segments = typedSegmentsOf(db, documentId).filter((s) => s.type)
    for (const segment of segments) {
      const type = segment.type
      const alternative = CONFLICT_ALT_TYPE[type]
      if (!alternative) continue
      conflicts.push({
        id: 'd' + (conflicts.length + 1),
        kind: '标签选择',
        target: segment.id,
        desc: (segment.id || '段落') + ' 的要素类型不一致',
        a: type,
        b: alternative,
        resolved: false
      })
      if (conflicts.length >= 3) break
    }
  }
  return conflicts
}

function typedSegmentsOfRow(row) {
  const segments = Array.isArray(row && row.segments) ? row.segments : []
  return segments.map((s, index) => ({
    id: s.id || 'P' + (index + 1),
    text: s.text || '',
    type: s.type || ''
  }))
}

function conflictSetOf(db, task, documentId, roundType) {
  if (!task || !documentId) return []
  const key = task.id + ':' + documentId + ':' + roundType
  db.conflictSets = db.conflictSets || {}
  // 早期演示数据：T1/D1 切分轮直接复用种子里的三条差异，保持演示内容完整。
  if (key === 'T1:D1:CUTTING' && db.adjudication && Array.isArray(db.adjudication.diffs)) {
    return db.adjudication.diffs
  }
  if (!db.conflictSets[key]) {
    db.conflictSets[key] = buildConflictSet(db, task, documentId, roundType)
  }
  return db.conflictSets[key]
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
  // 冲突按任务下的每篇文书、当前轮次分别统计，避免复用同一组全局冲突。
  const roundType = roundTypeOf(task.status)
  let conflictCount = 0
  if (['CUTTING_PENDING', 'STRUCTURED_PENDING'].includes(task.status)) {
    for (const doc of taskDocumentsOf(db, task)) {
      conflictCount += conflictSetOf(db, task, doc.id, roundType).filter((d) => !effectiveDecision(d)).length
    }
  }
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
  if (answered) {
    const latest = (db.answers || [])
      .filter((a) => a.studentId === studentId && a.exerciseId === exerciseId)
      .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))[0]
    return latest && latest.status === '待教师批改' ? '已提交' : '已完成'
  }
  const drafts = (db.studentDrafts || {})[studentId + ':' + exerciseId]
  if (Array.isArray(drafts) && drafts.some((item) => String((item && item.content) || '').trim())) {
    return '学习中'
  }
  return '未开始'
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

function latestDiagramReview(db, taskId, documentId) {
  const key = taskId + ':' + documentId
  const value = (db.diagramReviews || {})[key]
  if (Array.isArray(value)) return value.length ? value[value.length - 1] : null
  return value || null
}

function unifiedCutOf(db, taskId, documentId) {
  return (Array.isArray(db.unifiedCuts) ? db.unifiedCuts : [])
    .find((c) => c.taskId === taskId && c.documentId === documentId) || null
}

function arbitrationStateOf(db, task, doc, roundType) {
  const conflicts = conflictSetOf(db, task, doc.id, roundType)
  const decided = conflicts.filter(effectiveDecision).length
  return {
    conflicts,
    decidedCount: decided,
    undecidedCount: Math.max(0, conflicts.length - decided)
  }
}

function readinessDocOf(db, task, doc, wf) {
  const confirmed = task.status === 'CONFIRMED'
  const cuttingRequired = !!wf.cuttingRequired
  const arbitrationRequired = !!wf.arbitrationRequired
  const diagramReviewRequired = !!wf.diagramReviewRequired
  const roundType = roundTypeOf(task.status)

  const hasUnifiedCut = !!unifiedCutOf(db, task.id, doc.id)
  const unifiedCutReady = !cuttingRequired || confirmed || hasUnifiedCut

  const arbitration = arbitrationRequired
    ? arbitrationStateOf(db, task, doc, roundType)
    : { decidedCount: 0, undecidedCount: 0 }
  const arbitrationReady = !arbitrationRequired || confirmed || arbitration.undecidedCount === 0

  const review = latestDiagramReview(db, task.id, doc.id)
  const diagramReviewPassed = !diagramReviewRequired || confirmed || !!(review && review.passed)

  const finalVersionReady = confirmed || !!finalVersionOf(db, task.id, doc.id, 'FINAL')

  const blockers = []
  if (!confirmed) {
    if (cuttingRequired && !unifiedCutReady) blockers.push('统一切分尚未确认')
    if (wf.structuredRequired && !['STRUCTURED_PENDING', 'CONFIRMED'].includes(task.status)) {
      blockers.push('结构化标注尚未完成')
    }
    if (arbitrationRequired && !arbitrationReady) blockers.push('存在未裁定冲突')
    if (diagramReviewRequired && !diagramReviewPassed) blockers.push('图示尚未审查')
  }
  if (!finalVersionReady) blockers.push('最终版本尚未生成')

  return {
    documentId: doc.id,
    documentTitle: doc.title || doc.id,
    cuttingRequired,
    unifiedCutReady: confirmed ? true : unifiedCutReady,
    arbitrationRequired,
    decidedCount: arbitration.decidedCount || 0,
    undecidedCount: arbitration.undecidedCount || 0,
    arbitrationReady: confirmed ? true : arbitrationReady,
    diagramReviewRequired,
    diagramReviewPassed: confirmed ? true : diagramReviewPassed,
    finalVersionReady,
    blockers
  }
}

// 任务级确认只看前置条件；最终版本由确认动作统一生成，不参与 ready 判断。
function prerequisiteBlockers(doc) {
  return (doc.blockers || []).filter((blocker) => blocker !== '最终版本尚未生成')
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
    ready: documents.length > 0 && documents.every((doc) => prerequisiteBlockers(doc).length === 0)
  }
}

// 仲裁/最终确认相关接口一律校验任务仲裁员（与后端 arbiterTask 一致）。
function canHandleFinalTask(session, task) {
  return isTaskArbiter(task, session.accountId)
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

function applicationStatusLookup(ctx) {
  const id = String((ctx.query && ctx.query.applicationId) || '').trim()
  const account = String((ctx.query && ctx.query.account) || '').trim()
  let app = null
  if (id) {
    app = (ctx.db.applications || []).find((item) => item.id === id)
  } else if (account) {
    const matches = (ctx.db.applications || []).filter((item) => item.account === account)
    app = matches.length ? matches[matches.length - 1] : null
  }
  if (!app) return fail('申请记录不存在，请检查申请编号或登录账号')
  return ok({
    id: app.id,
    applicationId: app.id,
    name: app.name,
    unit: app.unit,
    system: app.system,
    identity: app.identity,
    status: app.status,
    reason: app.note || '',
    submittedAt: app.submittedAt,
    appliedAt: app.submittedAt
  })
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
    tasks: records.map((t) => {
      const docs = taskDocumentsOf(ctx.db, t)
      const doc = docs[0] || { id: t.documentId }
      const annotation = doc && t.id
        ? (ctx.db.annotations || {})[`${s.accountId}:${t.id}:${doc.id}`]
        : null
      const mySubmissionStatus = s.identity !== 'ANNOTATOR'
        ? null
        : annotation && annotation.submitted
          ? 'SUBMITTED'
          : (['PUBLISHED', 'CUTTING_CONFIRMED', 'REOPENED'].includes(t.status)
            ? 'NOT_SUBMITTED' : 'NO_ROUND')
      return {
        id: t.id,
        name: t.name,
        guide: t.guide,
        due: t.due,
        deadline: t.due,
        status: t.status,
        teaching: t.teaching,
        annotators: t.annotators,
        annotatorIds: t.annotatorIds,
        arbiter: t.arbiter,
        arbiterId: t.arbiterId,
        documentId: t.documentId,
        documents: docs.map((item) => ({
          id: item.id,
          title: item.title || item.id,
          caseNo: item.caseNo || ''
        })),
        mySubmissionStatus,
        mySubmissionAt: annotation && annotation.submittedAt ? annotation.submittedAt : '',
        workflow: t.workflow
      }
    }),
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
function roundTypeForTask(db, task) {
  if (task && task.status === 'REOPENED') {
    const rows = taskAnnotationRows(db, task.id)
    if (rows.some((row) => row.submitted && row.round === 'STRUCTURED')) return 'STRUCTURED'
    return 'CUTTING'
  }
  return roundTypeOf(task && task.status)
}

function allSubmittedForRound(db, task, roundType) {
  const annotatorIds = (task.annotatorIds || []).filter(Boolean)
  if (!annotatorIds.length) return false
  const documents = taskDocumentsOf(db, task)
  if (!documents.length) return false
  for (const doc of documents) {
    const latest = latestSubmissionsByAnnotator(db, task.id, doc.id, roundType)
    for (const annotatorId of annotatorIds) {
      if (!latest[annotatorId]) return false
    }
  }
  return true
}

function loadAnnotation(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = ctx.params || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'DRAFT') return fail('任务尚未发布')
  const accountId = r.session.accountId
  const annotator = isTaskAnnotator(task, accountId)
  if (r.session.identity === 'ARBITER') {
    if (!isTaskArbiter(task, accountId)) return fail('只有本任务仲裁员可以查看标注')
  } else if (!annotator) {
    return fail('只有本任务标注员可以标注')
  }
  const ownKey = annotationKey(r.session, taskId, documentId)
  const legacyKey = taskId + ':' + documentId
  let saved = ctx.db.annotations[ownKey] || ctx.db.annotations[legacyKey]
  // 仲裁员/任务管理者没有自己的草稿时，回退到该文书最近一次已提交结果
  if (!saved && !annotator) {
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
  if (!annotator && (!data.diagram || data.diagram.length === 0)) {
    data = ctx.db.derivedAnnotation(data, documentId)
  }
  const content = JSON.parse(JSON.stringify(data))
  const roundType = roundTypeForTask(ctx.db, task)
  const overdue = taskOverdue(task)
  const submittable = annotator && !overdue && !!submitStatusOf(task, roundType)
  return ok(
    {
      content,
      submitted: !!(data && data.submitted),
      round: roundType,
      deadline: task.due || '',
      overdue,
      submittable
    },
    actionsFor(r.session.identity, task.status)
  )
}

function saveDraft(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, pieces, segments, relations, diagram } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'DRAFT') return fail('任务尚未发布')
  if (!isTaskAnnotator(task, r.session.accountId)) return fail('只有本任务标注员可以标注')
  if (!writableStatus(task.status)) return fail('当前任务状态不能保存草稿')
  if (taskOverdue(task)) return fail('已过截止时间，不能保存草稿')
  const roundType = roundTypeForTask(ctx.db, task)
  if (!submitStatusOf(task, roundType)) return fail('当前任务状态不能保存草稿')
  const key = annotationKey(r.session, taskId, documentId)
  const prev = ctx.db.annotations[key] || ctx.db.annotations[taskId + ':' + documentId] || {}
  if (prev.submitted && (prev.round || roundType) === roundType) return fail('本轮已经提交')
  ctx.db.annotations[key] = {
    ...prev, pieces, segments, relations, diagram,
    annotatorId: r.session.accountId, updatedAt: now(), round: roundType
  }
  return ok({ savedAt: now() })
}

function submit(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, pieces, segments, relations, diagram } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.status === 'DRAFT') return fail('任务尚未发布')
  if (!isTaskAnnotator(task, r.session.accountId)) return fail('只有本任务标注员可以标注')
  const roundType = roundTypeForTask(ctx.db, task)
  const nextStatus = submitStatusOf(task, roundType)
  if (!nextStatus) return fail('当前任务状态不能提交')
  if (taskOverdue(task)) return fail('已过截止时间，不能提交')
  if (!Array.isArray(segments) || segments.length === 0) return fail('未完成项：尚未切分')
  const key = annotationKey(r.session, taskId, documentId)
  const prev = ctx.db.annotations[key] || {}
  if (prev.submitted && (prev.round || roundType) === roundType) return fail('本轮已经提交')
  const submittedAt = now()
  ctx.db.annotations[key] = {
    ...prev, pieces, segments, relations, diagram,
    annotatorId: r.session.accountId,
    submitted: true, submittedAt, round: roundType, submissionId: 'sub' + Date.now()
  }
  // 所有标注员、所有文书都提交后才推进任务状态（与后端 advanceIfAllSubmitted 一致）。
  if (allSubmittedForRound(ctx.db, task, roundType)) {
    task.status = nextStatus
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
  const identity = r.session.identity
  const accountId = r.session.accountId
  if (identity === 'ANNOTATOR' && !isTaskAnnotator(task, accountId)) {
    return fail('只有本任务标注员可以标注')
  }
  if (identity === 'ARBITER' && !isTaskArbiter(task, accountId)) {
    return fail('只有本任务仲裁员可以查看标注')
  }
  if (identity === 'TASK_MANAGER' && task.managerId !== accountId) {
    return fail('无权查看该任务')
  }
  const version = task.guide || currentGuideVersion(ctx.db)
  const guide = findGuideVersion(ctx.db, version)
  const record = (ctx.db.guideReadings || {})[accountId + ':' + version]
  return ok({
    version,
    scope: guide ? guide.scope : '全部任务',
    confirmed: !!(record && record.confirmed),
    ...guideParsedOf(ctx.db, version)
  })
}

function confirmGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, confirmed } = ctx.body || {}
  if (!taskId) return fail('任务不存在')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskAnnotator(task, r.session.accountId)) {
    return fail('只有本任务标注员可以标注')
  }
  if (taskOverdue(task)) return fail('已过截止时间，不能确认指南')
  const version = task.guide || currentGuideVersion(ctx.db)
  ctx.db.guideReadings = ctx.db.guideReadings || {}
  ctx.db.guideReadings[r.session.accountId + ':' + version] = {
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
function resolveConflictContext(ctx) {
  const params = ctx.params || {}
  const body = ctx.body || {}
  const query = ctx.query || {}
  const taskId = body.taskId || params.taskId || query.taskId
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return { error: '任务不存在' }
  const documentId = body.documentId || params.documentId || query.documentId || task.documentId
  const roundType = String(body.round || params.round || query.round || roundTypeOf(task.status)).toUpperCase()
  const round = roundType === 'STRUCTURED' ? 'STRUCTURED' : 'CUTTING'
  if (!documentId) return { error: '缺少文书编号' }
  const doc = taskDocumentsOf(ctx.db, task).find((d) => d.id === documentId)
  if (!doc) return { error: '文书不存在' }
  return { task, documentId, round, doc }
}

function compare(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { annotatorA, annotatorB } = ctx.body || {}
  const context = resolveConflictContext(ctx)
  if (context.error) return fail(context.error)
  if (!isTaskArbiter(context.task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (!annotatorA || !annotatorB) return fail('请选择两个标注员')
  if (annotatorA === annotatorB) return fail('请选择两个不同的标注员')
  const conflicts = conflictSetOf(ctx.db, context.task, context.documentId, context.round)
  const items = conflicts.map((d) => ({ type: d.kind, object: d.target, valueA: d.a, valueB: d.b, note: d.desc }))
  const differing = conflicts.filter((d) => String(d.a) !== String(d.b)).length
  const agreement = conflicts.length ? Math.round(((conflicts.length - differing) / conflicts.length) * 1000) / 10 : 100
  return ok({
    agreement,
    difference: Math.round((100 - agreement) * 10) / 10,
    versionA: nameOf(ctx.db, annotatorA),
    versionB: nameOf(ctx.db, annotatorB),
    items
  }, ['进入裁定冲突', '切换标注员对'])
}

function decide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { conflictId, method, result, reason, valueB } = ctx.body || {}
  const context = resolveConflictContext(ctx)
  if (context.error) return fail(context.error)
  const task = context.task
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态，不能继续裁定冲突')
  if (!conflictId) return fail('缺少冲突编号')
  if (!String(reason || '').trim()) return fail('请填写裁定理由')
  const diff = conflictSetOf(ctx.db, task, context.documentId, context.round).find((d) => d.id === conflictId)
  if (!diff) return fail('冲突不存在')
  if (diff.resolved) return fail('该冲突已经裁定')
  diff.resolved = true
  diff.method = method || ''
  diff.result = result || diff.a || ''
  diff.reason = reason || ''
  diff.decidedAt = now()
  // 区间多人裁定把选中人和各标注员取值放在 valueB（JSON），回填被采用的人。
  try {
    const parsed = JSON.parse(valueB || '{}')
    if (parsed && typeof parsed === 'object' && Array.isArray(parsed.values)) {
      diff.selectedAnnotatorId = parsed.selectedAnnotatorId || ''
    } else if (parsed && typeof parsed === 'object') {
      diff.selectedAnnotatorId = Object.keys(parsed).find((key) => parsed[key] === diff.result) || ''
    } else {
      diff.selectedAnnotatorId = ''
    }
  } catch (e) {
    diff.selectedAnnotatorId = ''
  }
  advanceAfterCuttingDecision(ctx.db, task)
  return ok(null, ['继续裁定', '查看未裁定项'])
}

// 切分轮：所有文书都已生成统一切分，且需仲裁时所有冲突都已有效裁定，才进入 CUTTING_CONFIRMED。
function advanceAfterCuttingDecision(db, task) {
  if (!task || task.status !== 'CUTTING_PENDING') return
  const wf = workflowOf(task)
  for (const doc of taskDocumentsOf(db, task)) {
    if (wf.cuttingRequired && !unifiedCutOf(db, task.id, doc.id)) return
    if (!wf.arbitrationRequired) continue
    const conflicts = conflictSetOf(db, task, doc.id, 'CUTTING')
    if (!conflicts.every(effectiveDecision)) return
  }
  task.status = 'CUTTING_CONFIRMED'
}

function conflicts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const context = resolveConflictContext(ctx)
  if (context.error) return fail(context.error)
  if (!isTaskArbiter(context.task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  const diffs = conflictSetOf(ctx.db, context.task, context.documentId, context.round)
  const conflictsView = diffs.map((d) => ({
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
  return ok({
    conflicts: conflictsView,
    decidedCount: conflictsView.filter((c) => c.decided).length,
    undecidedCount: conflictsView.filter((c) => !c.decided).length,
    documentText: docTextOf(ctx.db, context.documentId),
    documentId: context.documentId,
    round: context.round
  })
}

// 按原文区间对齐所有标注员，供 CompareView / DecideView 的多人表使用。
function intervalConflicts(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const context = resolveConflictContext(ctx)
  if (context.error) return fail(context.error)
  const { task, documentId, round } = context
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  const ids = task.annotatorIds || []
  const names = task.annotators || []
  const annotators = ids.map((id, i) => ({ id, name: names[i] || nameOf(ctx.db, id) }))
  const documentText = docTextOf(ctx.db, documentId)
  const segments = typedSegmentsOf(ctx.db, documentId)
  const diffs = conflictSetOf(ctx.db, task, documentId, round)
  const conflicts = diffs.map((d, i) => {
    const targetSegment = segments.find((s) => s.id === d.target) || segments[i] || null
    let start = targetSegment ? documentText.indexOf(targetSegment.text) : -1
    if (start < 0) start = Math.min(documentText.length, 5 + i * 16)
    const end = Math.max(start + 1, start + (targetSegment ? targetSegment.text.length : 10))
    const values = annotators.map((a, idx) => {
      const value = idx === 0 ? d.a : (idx === 1 ? d.b : (d.result || d.a))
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
      end: Math.min(end, documentText.length || end),
      text: targetSegment ? targetSegment.text : d.desc,
      differenceType: d.kind || '区间标注',
      values,
      decided: !!d.resolved,
      selectedAnnotatorId: d.selectedAnnotatorId || '',
      selectedValue: d.result || '',
      method: d.method || '',
      reason: d.reason || ''
    }
  })
  const differing = conflicts.filter((c) => new Set(c.values.map((v) => v.type)).size > 1).length
  const total = Math.max(segments.length, conflicts.length)
  const agreement = total ? Math.round((Math.max(0, total - differing) / total) * 1000) / 10 : 100
  return ok({
    annotators,
    agreement,
    difference: Math.round((100 - agreement) * 10) / 10,
    documentText,
    documentId,
    round,
    conflicts
  })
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
  const archived = ctx.db.archivedDocuments || []
  docs = docs.filter((d) => !archived.includes(d.id))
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

function guideCurrent(ctx) {
  const versions = guideVersionsOf(ctx.db)
  const current = versions.find((item) => item.status === 'ACTIVE') || versions[0] || null
  if (!current) return ok(null)
  return ok({
    version: current.version,
    name: '指南 ' + current.version,
    importedAt: current.importedAt,
    scope: current.scope,
    status: current.status,
    current: true
  })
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
  const wfStatus = draft ? 'DRAFT' : (wf.cuttingRequired ? 'PUBLISHED' : 'CUTTING_CONFIRMED')
  ctx.db.tasks.push({
    id, name: name || '未命名任务', description: description || '', guide: guideVersion || currentGuideVersion(ctx.db), documentId,
    documentIds: documentId ? [documentId] : [],
    annotators: annotatorIds.map((x) => nameOf(ctx.db, x)),
    annotatorIds, arbiter: nameOf(ctx.db, arbiterId), arbiterId,
    managerId: r.session.accountId, due: deadline,
    status: wfStatus, teaching: false,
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
  if (t.managerId !== r.session.accountId) return fail('只有任务发布者可以发布任务')
  if (!['DRAFT', 'WITHDRAWN'].includes(t.status)) return fail('当前状态不能发布')
  t.status = workflowOf(t).cuttingRequired ? 'PUBLISHED' : 'CUTTING_CONFIRMED'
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
  const docs = taskDocumentsOf(ctx.db, t)
  return ok({
    id: t.id,
    name: t.name,
    description: t.description || '',
    deadline: t.due || '',
    guideVersion: t.guide || '',
    documentId: t.documentId || '',
    documentIds: docs.map((item) => item.id),
    documents: docs.map((item) => ({
      id: item.id,
      title: item.title || item.id,
      caseNo: item.caseNo || ''
    })),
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

function deleteTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const task = ctx.db.tasks.find((t) => t.id === path.id)
  if (!task) return fail('任务不存在')
  if (task.managerId !== r.session.accountId) return fail('只有任务发布者可以删除任务')
  if (task.status !== 'DRAFT') return fail('只有草稿任务可以删除')
  ctx.db.tasks = ctx.db.tasks.filter((t) => t.id !== task.id)
  // 清理与任务关联的运行时数据，避免删除后残留记录影响其他任务。
  for (const key of Object.keys(ctx.db.annotations || {})) {
    const parts = key.split(':')
    if (parts.length >= 3 && parts[1] === task.id) delete ctx.db.annotations[key]
  }
  for (const key of Object.keys(ctx.db.conflictSets || {})) {
    if (key.startsWith(task.id + ':')) delete ctx.db.conflictSets[key]
  }
  if (Array.isArray(ctx.db.unifiedCuts)) {
    ctx.db.unifiedCuts = ctx.db.unifiedCuts.filter((c) => c.taskId !== task.id)
  }
  if (Array.isArray(ctx.db.finalVersions)) {
    ctx.db.finalVersions = ctx.db.finalVersions.filter((v) => v.taskId !== task.id)
  }
  ctx.db.expertQuestions = (ctx.db.expertQuestions || []).filter((q) => q.taskId !== task.id)
  return ok(null)
}

function deleteDocument(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const doc = (ctx.db.documents || []).find((d) => d.id === path.id)
  if (!doc) return fail('文书不存在')
  const referenced = (ctx.db.tasks || []).some((task) =>
    task.documentId === doc.id
    || (Array.isArray(task.documentIds) && task.documentIds.includes(doc.id)))
  if (referenced || doc.taskId) {
    ctx.db.archivedDocuments = ctx.db.archivedDocuments || []
    if (!ctx.db.archivedDocuments.includes(doc.id)) {
      ctx.db.archivedDocuments.push(doc.id)
    }
    return ok(null)
  }
  ctx.db.documents = (ctx.db.documents || []).filter((d) => d.id !== doc.id)
  return ok(null)
}

function exportTasks(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const tasks = ctx.db.tasks
    .filter((t) => t.status === 'CONFIRMED' && t.managerId === r.session.accountId)
    .filter((t) => !!finalVersionOf(ctx.db, t.id, taskDocumentsOf(ctx.db, t)[0] && taskDocumentsOf(ctx.db, t)[0].id, 'FINAL'))
  return ok({
    tasks: tasks.map((t) => {
      const docs = taskDocumentsOf(ctx.db, t)
      const fv = docs.length ? finalVersionOf(ctx.db, t.id, docs[0].id, 'FINAL') : null
      return {
        id: t.id,
        name: t.name,
        confirmedAt: (fv && fv.confirmedAt) || '',
        annotatorCount: (t.annotators || []).length,
        guideVersion: t.guide
      }
    })
  })
}

async function sha256Hex(text) {
  if (typeof crypto !== 'undefined' && crypto.subtle) {
    const data = new TextEncoder().encode(String(text))
    const digest = await crypto.subtle.digest('SHA-256', data)
    return Array.from(new Uint8Array(digest)).map((b) => b.toString(16).padStart(2, '0')).join('')
  }
  // 极端环境下没有 WebCrypto 时退化为稳定哈希，保证同一文件仍能去重。
  let hash = 0
  const source = String(text)
  for (let i = 0; i < source.length; i += 1) {
    hash = ((hash << 5) - hash + source.charCodeAt(i)) | 0
  }
  return 'fallback-' + (hash >>> 0).toString(16)
}

function fingerprintCore(manifest) {
  return [
    manifest.taskId || '',
    manifest.taskName || '',
    manifest.guideVersion || '',
    manifest.documentId || '',
    manifest.exportedAt || ''
  ].join('\u0001')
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
  const task = (ctx.db.tasks || []).find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (task.managerId !== r.session.accountId) return fail('只能导出自己创建的任务')
  if (task.status !== 'CONFIRMED') return fail('请先确认最终版本')
  const docs = taskDocumentsOf(ctx.db, task)
  if (!docs.length) return fail('任务没有关联文书')
  const documentId = docs[0].id
  if (!finalVersionOf(ctx.db, task.id, documentId, 'FINAL')) return fail('最终版本不存在')

  // 优先导出真实提交，没有提交时回退到该文书的标准标注数据。
  const submissions = Object.values(latestSubmissionsByAnnotator(ctx.db, task.id, documentId, null))
  const saved = submissions.find((row) => row.segments && row.segments.length)
  let sample
  if (saved) {
    sample = { pieces: saved.pieces || [], segments: saved.segments, relations: saved.relations || [], diagram: saved.diagram || [] }
  } else {
    const segPairs = ctx.db.docSegmentsOf ? ctx.db.docSegmentsOf(documentId) : []
    sample = segPairs.length && ctx.db.buildAnnotation
      ? ctx.db.buildAnnotation(segPairs)
      : { pieces: [], segments: [], relations: [], diagram: [] }
  }
  const finalName = (fileName || (task.id + '_标注导出.zip')).replace(/(\.zip)+$/i, '') + '.zip'
  const exportedAt = now()
  const guideVersion = task.guide || currentGuideVersion(ctx.db)
  const annotators = (task.annotatorIds || []).map((id, index) => ({
    id,
    name: (task.annotators || [])[index] || nameOf(ctx.db, id)
  }))
  const manifest = {
    formatVersion: '1.1',
    format: 'legal-export-zip',
    taskId: task.id,
    taskName: task.name,
    guideVersion,
    documentId,
    documentTitle: docs[0].title || documentId,
    exportedAt,
    selection: content,
    dataFormat,
    diagramFormat,
    documentCount: docs.length,
    submissionCount: Math.max(1, submissions.length || (task.annotatorIds || []).length),
    documents: docs.map((doc) => ({ documentId: doc.id, title: doc.title || doc.id })),
    documentIds: docs.map((doc) => doc.id),
    annotators,
    arbiter: { id: task.arbiterId || '', name: task.arbiter || '' },
    workflow: workflowOf(task)
  }
  manifest.fingerprint = await sha256Hex(fingerprintCore(manifest))

  const includeData = content !== '论证图示'
  const includeDiagram = content !== '标注数据'
  const includesJson = dataFormat === 'JSON' || dataFormat === '两者' || dataFormat === 'Both'
  const includesExcel = dataFormat === 'Excel' || dataFormat === '两者' || dataFormat === 'Both'
  const files = []

  if (includeData && includesJson) {
    const finalVersion = finalVersionOf(ctx.db, task.id, documentId, 'FINAL')
    files.push({
      name: 'annotations.json',
      content: JSON.stringify({
        formatVersion: '1.1',
        taskId: task.id,
        taskName: task.name,
        guideVersion,
        documentId,
        documentTitle: docs[0].title || documentId,
        exportedAt,
        fingerprint: manifest.fingerprint,
        documentIds: docs.map((doc) => doc.id),
        annotators,
        arbiter: manifest.arbiter,
        finalVersion: finalVersion || {},
        submissions: submissions.map((row) => ({
          submissionId: row.submissionId || '',
          annotatorId: row.annotatorId || '',
          annotatorName: nameOf(ctx.db, row.annotatorId),
          taskId: task.id,
          documentId,
          round: row.round || '',
          submittedAt: row.submittedAt || '',
          status: 'SUBMITTED',
          content: JSON.stringify({ pieces: row.pieces || [], segments: row.segments || [], relations: row.relations || [], diagram: row.diagram || [] })
        })),
        positions: {
          elements: (sample.segments || []).map((s, index) => ({
            elementId: s.id || 'P' + (index + 1),
            typeCode: s.type || '',
            content: s.text || ''
          }))
        },
        tags: { items: (sample.segments || []).map((s) => ({ elementId: s.id, typeCode: s.type || '', content: s.text || '' })) },
        relations: { items: sample.relations || [] },
        diagram: sample.diagram || []
      }, null, 2)
    })
  }

  if (includeData && includesExcel) {
    const rows = [['类型', '对象', '值']]
    const push = (type, object, value) => rows.push([type, object == null ? '' : String(object), value == null ? '' : String(value)])
    push('任务名称', '任务', task.name)
    push('任务标识', '任务', task.id)
    push('指南版本', '指南', guideVersion)
    for (const doc of docs) push('文书', doc.title || doc.id, doc.id)
    for (const annotator of annotators) push('标注员', annotator.name, annotator.id)
    if (task.arbiterId) push('裁定员', task.arbiter || task.arbiterId, task.arbiterId)
    for (const row of submissions) {
      push('提交', nameOf(ctx.db, row.annotatorId) || row.annotatorId, row.submissionId || ('sub-' + row.annotatorId))
    }
    if (!submissions.length) {
      for (const annotator of annotators) push('提交', annotator.name, 'sub-export-' + annotator.id)
    }
    for (const segment of (sample.segments || [])) push('标签', segment.type || '', segment.id || '')
    const tsv = rows.map((cells) => cells.map((cell) => String(cell).replace(/\t|\r?\n/g, ' ')).join('\t')).join('\n')
    files.push({ name: 'annotations.tsv', content: tsv })
  }

  files.push({
    name: 'guide.json',
    content: JSON.stringify({ version: guideVersion, ...guideParsedOf(ctx.db, guideVersion) }, null, 2)
  })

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
    files.push({ name: 'diagrams/diagram-export.' + DIAGRAM_EXT[actualFormat], content: diagramContent })
    if (actualFormat !== wantFormat) {
      manifest.diagramFormat = actualFormat
      manifest.diagramFormatFallback = wantFormat
    }
  }

  manifest.files = ['manifest.json', ...files.map((file) => file.name)]
  files.unshift({ name: 'manifest.json', content: JSON.stringify(manifest, null, 2) })

  const blob = buildZipBlob(files)
  const downloadUrl = typeof URL !== 'undefined' && URL.createObjectURL ? URL.createObjectURL(blob) : ''
  return ok({ exportId: 'e' + Date.now(), fileName: finalName, downloadUrl })
}

function parseExportTsv(text) {
  const result = { taskName: '', guideVersion: '', documentIds: [], submissionCount: 0 }
  if (!text) return result
  const lines = String(text).replace(/^\uFEFF/, '').split(/\r?\n/).filter((line) => line.trim())
  if (!lines.length) return result
  const delimiter = lines[0].includes('\t') ? '\t' : ','
  const cellsOf = (line) => line.split(delimiter).map((cell) => cell.trim())
  const header = cellsOf(lines[0])
  const headerIndex = (names) => header.findIndex((cell) => names.some((name) => cell.toLowerCase() === name.toLowerCase()))
  const typeIndex = headerIndex(['类型', 'type'])
  const objectIndex = headerIndex(['对象', 'object', '项目'])
  const valueIndex = headerIndex(['值', 'value', '内容'])
  const start = typeIndex >= 0 ? 1 : 0
  for (let i = start; i < lines.length; i += 1) {
    const cells = cellsOf(lines[i])
    const type = typeIndex >= 0 ? (cells[typeIndex] || '') : (cells[0] || '')
    const object = objectIndex >= 0 ? (cells[objectIndex] || '') : (cells[1] || '')
    const value = valueIndex >= 0 ? (cells[valueIndex] || '') : (cells[2] || '')
    if (/任务名称|taskname/i.test(type)) result.taskName = result.taskName || value || object
    else if (/指南版本|guideversion|guide/i.test(type)) result.guideVersion = result.guideVersion || value || object
    else if (/^文书$|document/i.test(type)) {
      const id = value || object
      if (id && !result.documentIds.includes(id)) result.documentIds.push(id)
    } else if (/^提交$|submission/i.test(type)) result.submissionCount += 1
  }
  return result
}

function formatDateTime(date) {
  const p = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())} ${p(date.getHours())}:${p(date.getMinutes())}:${p(date.getSeconds())}`
}

async function exportImport(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { fileId } = ctx.body || {}
  if (!fileId) return fail('请先上传导出文件')
  ctx.db.importedFiles = ctx.db.importedFiles || []
  if (ctx.db.importedFiles.includes(fileId)) return fail('该导出文件已导入过，请勿重复导入')
  const stored = (ctx.db.uploadedFiles || {})[fileId]
  if (!stored || !stored.bytes) return fail('文件不存在，请重新上传')
  const lowerName = String(stored.name || '').toLowerCase()
  if (!lowerName.endsWith('.zip')) return fail('仅支持 ZIP 导出包')

  let entries
  try {
    entries = await readZipEntries(stored.bytes)
  } catch (e) {
    return fail('仅支持 ZIP 导出包')
  }
  const manifestText = textEntry(entries, 'manifest.json')
  if (!manifestText) return fail('导出包缺少 manifest.json')
  let manifest
  try {
    manifest = JSON.parse(manifestText)
  } catch (e) {
    return fail('manifest.json 格式错误')
  }
  if (!manifest || typeof manifest !== 'object') return fail('manifest.json 格式错误')

  const annotationsText = textEntry(entries, 'annotations.json')
  let annotations = null
  if (annotationsText) {
    try {
      const parsed = JSON.parse(annotationsText)
      if (parsed && typeof parsed === 'object') annotations = parsed
    } catch (e) {
      annotations = null
    }
  }
  const tsv = parseExportTsv(textEntry(entries, 'annotations.tsv'))
  const warnings = []
  if (!annotations && !tsv.submissionCount && !tsv.documentIds.length) {
    warnings.push('导出包缺少可解析的标注数据文件（annotations.json / annotations.tsv）')
  }

  const taskId = String(manifest.taskId || (annotations && annotations.taskId) || '').trim()
  const taskName = String(
    manifest.taskName || manifest.name
    || (annotations && (annotations.taskName || annotations.name))
    || tsv.taskName || taskId || '导入任务'
  ).trim()
  const guideVersion = String(
    manifest.guideVersion || manifest.guide
    || (annotations && (annotations.guideVersion || (annotations.finalVersion && annotations.finalVersion.guideVersion)))
    || tsv.guideVersion || ''
  ).trim()
  const documentIds = []
  const addDocumentId = (id) => {
    const value = String(id || '').trim()
    if (value && !documentIds.includes(value)) documentIds.push(value)
  }
  addDocumentId(manifest.documentId)
  ;(manifest.documentIds || []).forEach(addDocumentId)
  ;(manifest.documents || []).forEach((doc) => addDocumentId(doc && (doc.documentId || doc.id)))
  if (annotations) {
    addDocumentId(annotations.documentId)
    ;(annotations.documentIds || []).forEach(addDocumentId)
    ;(annotations.documents || []).forEach((doc) => addDocumentId(doc && (doc.documentId || doc.id)))
    if (annotations.finalVersion) addDocumentId(annotations.finalVersion.documentId)
  }
  tsv.documentIds.forEach(addDocumentId)
  const documentId = documentIds[0] || ''
  const annotatorIds = []
  const annotatorNames = []
  const collectAnnotators = (list) => {
    (list || []).forEach((item) => {
      if (!item) return
      const id = String(typeof item === 'string' ? item : (item.id || item.annotatorId || item.accountId || '')).trim()
      const name = String(typeof item === 'string' ? item : (item.name || item.annotatorName || id)).trim()
      if (!id || annotatorIds.includes(id)) return
      annotatorIds.push(id)
      annotatorNames.push(name || id)
    })
  }
  collectAnnotators(manifest.annotators)
  if (annotations) collectAnnotators(annotations.annotators)
  const arbiterNode = manifest.arbiter && typeof manifest.arbiter === 'object' ? manifest.arbiter : {}
  const arbiterId = String(arbiterNode.id || arbiterNode.arbiterId || manifest.arbiterId || '').trim()
  const arbiterName = String(arbiterNode.name || arbiterNode.arbiterName || manifest.arbiterName || arbiterId).trim()
  const submissionCount = Math.max(
    Number(manifest.submissionCount) || 0,
    annotations && Array.isArray(annotations.submissions) ? annotations.submissions.length : 0,
    tsv.submissionCount
  )
  const documentCount = Math.max(Number(manifest.documentCount) || 0, documentIds.length)

  const currentVersion = currentGuideVersion(ctx.db)
  const guideVersionMatch = !!(guideVersion && currentVersion && guideVersion.toLowerCase() === currentVersion.toLowerCase())
  if (!guideVersion) warnings.push('缺少指南版本')
  else if (currentVersion && !guideVersionMatch) {
    warnings.push('指南版本不一致：导出包为 ' + guideVersion + '，当前为 ' + currentVersion)
  }
  if (!documentCount) warnings.push('缺少文书')
  if (!submissionCount) warnings.push('缺少提交记录')
  const errors = []
  if (!guideVersion) errors.push('缺少指南版本')
  if (!documentCount) errors.push('缺少文书')
  if (!submissionCount) errors.push('缺少提交记录')
  if (errors.length) return fail('导入失败：' + errors.join('；'))

  // 指纹：优先校验 manifest 中的指纹，再按后端相同字段重算，防止文件被篡改或重复导入。
  const manifestFingerprint = String(manifest.fingerprint || (annotations && annotations.fingerprint) || '').trim()
  const computedFingerprint = await sha256Hex(fingerprintCore(manifest))
  if (manifestFingerprint && computedFingerprint !== 'fallback' && !computedFingerprint.startsWith('fallback-')
    && manifestFingerprint !== computedFingerprint) {
    return fail('导出包指纹校验失败，文件可能已被修改')
  }
  const fingerprint = manifestFingerprint || computedFingerprint
  if (!fingerprint) return fail('导入文件缺少去重标识，请使用系统最新导出的 ZIP 包')
  ctx.db.importedFingerprints = ctx.db.importedFingerprints || []
  if (ctx.db.importedFingerprints.includes(fingerprint)) return fail('该导出包已经导入过')

  // 缺失的账号保留标识并给出警告（与后端 resolveAnnotators 一致）。
  const missingAnnotators = annotatorIds.filter((id) => !ctx.db.accounts.some((a) => a.id === id))
  missingAnnotators.forEach((id) => {
    const index = annotatorIds.indexOf(id)
    warnings.push('标注员 ' + (annotatorNames[index] || id) + ' 未找到对应账号，已保留标识')
  })
  if (arbiterId && !ctx.db.accounts.some((a) => a.id === arbiterId)) {
    warnings.push('裁定员 ' + (arbiterName || arbiterId) + ' 未找到对应账号，已保留标识')
  }

  const newTaskId = 'T' + (ctx.db.tasks.length + 1)
  const workflow = normalizeWorkflow(manifest.workflow)
  // 缺失的文书补一条占位记录，保证任务详情与标注入口可用。
  documentIds.forEach((id) => {
    if (!ctx.db.documents.some((doc) => doc.id === id)) {
      const meta = (manifest.documents || []).find((doc) => doc && (doc.documentId || doc.id) === id) || {}
      ctx.db.documents.push({ id, taskId: '', title: meta.title || id, caseNo: '', type: '原始判决书', system: 'ANNOTATION' })
    }
  })
  const sourceTitle = documentId
    ? ((ctx.db.documents.find((doc) => doc.id === documentId) || {}).title || documentId)
    : ''
  const description = [
    '由导出文件再导入',
    taskId || taskName ? '源任务：' + taskName + (taskId ? '（' + taskId + '）' : '') : '',
    guideVersion ? '指南版本：' + guideVersion : '',
    sourceTitle ? '文书：' + sourceTitle : ''
  ].filter(Boolean).join('\n')
  ctx.db.tasks.push({
    id: newTaskId,
    name: taskName,
    description,
    guide: guideVersion || currentVersion,
    documentId,
    documentIds: documentIds.slice(),
    annotators: annotatorNames.slice(),
    annotatorIds: annotatorIds.slice(),
    arbiter: arbiterName,
    arbiterId,
    managerId: r.session.accountId,
    due: formatDateTime(new Date(Date.now() + 7 * 24 * 60 * 60 * 1000)),
    status: 'DRAFT',
    teaching: false,
    workflow,
    publishedAt: ''
  })
  ctx.db.importedFiles.push(fileId)
  ctx.db.importedFingerprints.push(fingerprint)

  const documentTitle = sourceTitle
  return ok({
    taskId: newTaskId,
    preview: {
      taskName,
      taskId,
      guideVersion,
      currentGuideVersion: currentVersion,
      guideVersionMatch,
      documentId,
      documentTitle,
      documentIds: documentIds.slice(),
      documentCount,
      submissionCount,
      annotatorIds: annotatorIds.slice(),
      annotatorNames: annotatorNames.slice(),
      arbiterId,
      arbiterName,
      exportedAt: String(manifest.exportedAt || ''),
      warnings,
      errors: [],
      fingerprint
    }
  }, ['修改任务', '发布任务'])
}

// —— 文件 / 通知 / 指南解析 / 教师录分 ——
async function fileUpload(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const file = ctx.body && ctx.body.file
  const type = String((ctx.body && ctx.body.type) || 'OTHER').toUpperCase()
  const name = (file && file.name) || (type === 'DOCUMENT' ? '上传文件.docx' : '上传文件.pdf')
  const ext = extensionOf(name)
  if (type === 'DOCUMENT' && (!ext || !DOCUMENT_EXTENSIONS.includes(ext))) {
    return fail(DOCUMENT_UNSUPPORTED)
  }
  if (type === 'MATERIAL' && (!ext || !MATERIAL_EXTENSIONS.includes(ext))) {
    return fail(MATERIAL_UNSUPPORTED)
  }
  if (type === 'XLSX' && ext !== 'xlsx') {
    return fail('仅支持 Excel（.xlsx）文件')
  }
  const fileId = 'f' + Date.now()
  const needsBytes = type === 'XLSX' || type === 'EXPORT_IMPORT' || type === 'ZIP'
  if (!needsBytes) {
    return ok({ fileId, fileName: name, format: ext || 'docx' })
  }
  if (!file || typeof file.arrayBuffer !== 'function') {
    return fail('文件内容读取失败，请重新选择文件后上传')
  }
  let bytes
  try {
    bytes = new Uint8Array(await file.arrayBuffer())
  } catch (e) {
    return fail('文件内容读取失败，请重新选择文件后上传')
  }
  if (type === 'EXPORT_IMPORT' || type === 'ZIP') {
    if (ext !== 'zip') return fail('仅支持 ZIP 导出包')
    if (bytes.length < 4 || bytes[0] !== 0x50 || bytes[1] !== 0x4b) {
      return fail('仅支持 ZIP 导出包')
    }
  }
  if (type === 'XLSX' && (bytes.length < 2 || bytes[0] !== 0x50 || bytes[1] !== 0x4b)) {
    return fail('Excel 文件格式不正确，请下载模板后另存为 .xlsx 再上传')
  }
  ctx.db.uploadedFiles = ctx.db.uploadedFiles || {}
  ctx.db.uploadedFiles[fileId] = { name, bytes, type, uploadedAt: now() }
  return ok({ fileId, fileName: name, format: ext || 'bin' })
}

const MIME_BY_EXT = {
  xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  zip: 'application/zip',
  pdf: 'application/pdf',
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  svg: 'image/svg+xml',
  txt: 'text/plain;charset=utf-8',
  md: 'text/markdown;charset=utf-8',
  doc: 'application/msword',
  docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
}

// GET /file/:id：直接返回文件内容，不包装成 AppResult，供下载/预览链接使用。
function fileDownload(ctx, path) {
  const fileId = (path || {}).id
  const stored = (ctx.db.uploadedFiles || {})[fileId]
  if (!stored) {
    return {
      __mockRaw: true,
      status: 200,
      headers: { 'content-type': 'text/plain;charset=utf-8' },
      body: new Blob(['Mock 文件内容占位：' + fileId], { type: 'text/plain;charset=utf-8' })
    }
  }
  const ext = extensionOf(stored.name || '')
  const mime = MIME_BY_EXT[ext] || 'application/octet-stream'
  return {
    __mockRaw: true,
    status: 200,
    headers: {
      'content-type': mime,
      'content-disposition': 'attachment; filename="' + encodeURIComponent(stored.name || fileId) + '"'
    },
    body: new Blob([stored.bytes], { type: mime })
  }
}

function notificationList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const params = ctx.params || {}
  let notis = (ctx.db.notifications || []).filter((n) => n.receiverId === r.session.accountId)
  if (params.read !== undefined && params.read !== null && params.read !== '') {
    const wantRead = params.read === true || params.read === 'true' || params.read === 1 || params.read === '1'
    notis = notis.filter((n) => !!n.read === wantRead)
  }
  const pageNum = Math.max(1, Number(params.page) || 1)
  const sizeNum = Math.max(1, Number(params.size) || 20)
  const start = (pageNum - 1) * sizeNum
  return ok({
    records: notis.slice(start, start + sizeNum),
    total: notis.length,
    page: pageNum,
    size: sizeNum
  })
}

function notificationRead(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { notificationId } = ctx.body || {}
  if (!notificationId) return fail('通知不存在')
  const n = (ctx.db.notifications || []).find((x) => x.id === notificationId)
  if (!n) return fail('通知不存在')
  // 只能标记自己的通知，避免通过猜测 ID 越权操作他人消息。
  if (n.receiverId !== r.session.accountId) return fail('无权操作该通知')
  n.read = true
  return ok(null)
}

function guideParse(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (ctx.body && ctx.body.version) || (ctx.params || {}).version || currentGuideVersion(ctx.db)
  const p = guideParsedOf(ctx.db, version)
  return ok({ version, content: { nonProps: p.nonProps || [], props: p.props || [], relations: p.relations || [], diagramRules: p.diagramRules || [] } })
}

function teacherScore(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null)
}

// —— 裁定：专家 / 图示审查 / 最终版本 ——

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

// 仲裁员按任务查看自己提交的专家问题（对齐后端 taskExpertQuestions，返回数组）。
function taskExpertQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const params = ctx.params || {}
  const taskId = params.taskId || (ctx.query || {}).taskId
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  const status = params.status || ''
  let qs = (ctx.db.expertQuestions || []).filter((q) => q.taskId === taskId)
  if (status) qs = qs.filter((q) => q.status === status)
  const records = qs.map((q) => {
    const view = expertQuestionView(q)
    return {
      id: view.id,
      questionId: view.questionId,
      taskId: view.taskId,
      documentId: view.documentId,
      conflictId: view.conflictId,
      conflictLabel: view.conflictLabel || view.conflictId,
      content: view.content,
      status: view.status,
      replyContent: view.replyContent,
      repliedAt: view.repliedAt,
      expertId: view.expertId,
      askedAt: view.askedAt,
      guideClause: view.guideClause,
      annotatorResults: view.annotatorResults
    }
  })
  return ok(records)
}

function expertQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, conflictId, guideClause, conflictLabel, annotatorResults, expertId, note } = ctx.body || {}
  if (!expertId) return fail('请选择领域专家')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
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
  const { taskId, documentId, diagramId, passed, errors } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态，不能继续审查图示')
  if (!diagramId) return fail('图示不存在，无法审查')
  const docId = documentId || task.documentId || ''
  if (!taskDocumentsOf(ctx.db, task).some((doc) => doc.id === docId)) return fail('该文书不属于当前任务')
  // 审查记录按“任务:文书”保存为数组，最终确认只认最新一条，避免历史通过记录覆盖最新退回。
  ctx.db.diagramReviews = ctx.db.diagramReviews || {}
  const key = taskId + ':' + docId
  const existing = ctx.db.diagramReviews[key]
  const list = Array.isArray(existing) ? existing : (existing ? [existing] : [])
  list.push({
    passed: !!passed,
    result: passed ? '通过' : '不通过',
    diagramId,
    errors: Array.isArray(errors) ? errors : [],
    reviewedBy: r.session.accountId,
    reviewedAt: now()
  })
  ctx.db.diagramReviews[key] = list
  return ok(null)
}

// —— 任务级最终确认 ——
function finalReadiness(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const taskId = (ctx.params || {}).taskId || (ctx.query || {}).taskId
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  return ok(readinessOf(ctx.db, task))
}

function unifiedCut(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, sourceAnnotatorId } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态')
  const wf = workflowOf(task)
  if (!wf.cuttingRequired) return ok({ taskId: task.id, documentId, unified: false, message: '当前任务不需要统一切分' }, ['继续确认最终版本'])
  if (!documentId) return fail('缺少文书编号')
  const doc = taskDocumentsOf(ctx.db, task).find((d) => d.id === documentId)
  if (!doc) return fail('该文书不属于当前任务')
  ctx.db.unifiedCuts = ctx.db.unifiedCuts || []
  const source = sourceAnnotatorId || (task.annotatorIds || [])[0] || ''
  let record = unifiedCutOf(ctx.db, task.id, documentId)
  if (!record) {
    record = { taskId: task.id, documentId, round: roundTypeForTask(ctx.db, task), sourceAnnotatorId: source, createdAt: now() }
    ctx.db.unifiedCuts.push(record)
  }
  // 统一切分生成后，如果冲突已全部裁定（或免仲裁），立即推进到 CUTTING_CONFIRMED。
  advanceAfterCuttingDecision(ctx.db, task)
  return ok({ taskId: task.id, documentId, sourceAnnotatorId: record.sourceAnnotatorId, unifiedAt: record.createdAt })
}

function finalConfirmTask(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认')
  const wf = workflowOf(task)
  if (wf.structuredRequired && task.status !== 'STRUCTURED_PENDING') {
    return fail('请先完成结构化标注并处理结构化冲突')
  }
  const readiness = readinessOf(ctx.db, task)
  if (!readiness.ready) {
    const failures = readiness.documents
      .filter((doc) => prerequisiteBlockers(doc).length)
      .map((doc) => doc.documentTitle + '：' + prerequisiteBlockers(doc).join('、'))
    return fail('存在未完成项：' + (failures.join('；') || '任务尚未满足最终确认条件'))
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
    fv.guideVersion = task.guide || currentGuideVersion(ctx.db)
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
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  const identity = r.session.identity
  const accountId = r.session.accountId
  const involved = (identity === 'ARBITER' && isTaskArbiter(task, accountId))
    || (identity === 'ANNOTATOR' && isTaskAnnotator(task, accountId))
    || (identity === 'TASK_MANAGER' && task.managerId === accountId)
    || identity === 'ADMIN'
  if (!involved) return fail('当前身份不能查看最终版本')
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
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态')
  const wf = workflowOf(task)
  const doc = taskDocumentsOf(ctx.db, task).find((d) => d.id === documentId)
  if (!doc) return fail('文书不存在')
  const readiness = readinessDocOf(ctx.db, task, doc, wf)
  const blockers = prerequisiteBlockers(readiness)
  if (blockers.length) return fail('存在未完成项：' + blockers.join('、'))
  const confirmedAt = now()
  const list = ctx.db.finalVersions || (ctx.db.finalVersions = [])
  let fv = list.find((v) => v.taskId === taskId && v.documentId === documentId && (v.versionType || 'FINAL') === 'FINAL')
  if (!fv) {
    fv = { taskId, documentId, versionType: 'FINAL', status: 'CONFIRMED' }
    list.push(fv)
  }
  fv.guideVersion = task.guide || currentGuideVersion(ctx.db)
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
function adminGuideDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (path || {}).version || (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  return ok({
    ...found,
    fileId: null,
    fileName: null,
    ...guideParsedOf(ctx.db, version)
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
    const parsed = {
      nonProps: content.nonProps || [],
      props: content.props || [],
      relations: content.relations || [],
      diagramRules: content.diagramRules || []
    }
    ctx.db.guide.parsedByVersion = ctx.db.guide.parsedByVersion || {}
    ctx.db.guide.parsedByVersion[version] = parsed
    ctx.db.guide.parsed = cloneGuideContent(parsed)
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
function pointView(point) {
  return { ...point, pointId: point.id, id: point.id }
}

function materialView(material, db) {
  const pointIds = (material.pointIds || material.points || []).slice()
  const points = pointIds.map((id) => {
    const point = (db.knowledgePoints || []).find((k) => k.id === id)
    return point ? point.name : id
  })
  return {
    ...material,
    id: material.id,
    materialId: material.materialId || material.id,
    pointIds,
    points,
    content: material.content || '',
    fileId: material.fileId || ''
  }
}

function questionView(question) {
  const pointIds = (question.pointIds || question.points || []).slice()
  return {
    ...question,
    id: question.id,
    questionId: question.questionId || question.id,
    pointIds,
    points: pointIds
  }
}

function exerciseView(exercise) {
  return {
    ...exercise,
    id: exercise.id,
    exerciseId: exercise.exerciseId || exercise.id,
    allowRedo: !!exercise.allowRedo
  }
}

function teacherClassesOf(db, accountId) {
  return (db.classes || []).filter((c) => !c.teacherId || c.teacherId === accountId)
}

function classView(cls, db) {
  return {
    ...cls,
    id: cls.id,
    classId: cls.classId || cls.id,
    code: cls.code || cls.classCode || '',
    classCode: cls.classCode || cls.code || '',
    studentCount: (db.classMembers || []).filter((m) => m.classId === (cls.classId || cls.id)).length
  }
}

function teacherPoints(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.knowledgePoints.filter((k) => k.teacherId === r.session.accountId).map(pointView)
  return ok(page(list, Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}
function teacherSavePoint(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, category, description, difficulty } = ctx.body || {}
  const name = String((ctx.body || {}).name == null ? '' : (ctx.body || {}).name).trim()
  if (!name) return fail('知识点名称不能为空')
  if (ctx.db.knowledgePoints.some((k) => (k.name || '').trim() === name && k.id !== id)) return fail('知识点名称已经存在')
  if (id) {
    const k = ctx.db.knowledgePoints.find((x) => x.id === id)
    if (k) Object.assign(k, { name, category, description, difficulty })
  } else {
    ctx.db.knowledgePoints.push({ id: 'kp' + (ctx.db.knowledgePoints.length + 1), teacherId: r.session.accountId, name, category, description, difficulty, materialCount: 0, questionCount: 0 })
  }
  const pointId = id || ('kp' + ctx.db.knowledgePoints.length)
  return ok({ id: pointId, pointId })
}
function teacherDeletePoint(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const target = (ctx.body || {}).id || (ctx.body || {}).pointId
  const point = ctx.db.knowledgePoints.find((k) => k.id === target)
  if (!point) return fail('知识点不存在')
  if (point.teacherId !== r.session.accountId) return fail('无权删除该知识点')
  ctx.db.knowledgePoints = ctx.db.knowledgePoints.filter((k) => k.id !== target)
  return ok(null)
}
function teacherMaterials(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.materials
    .filter((m) => m.teacherId === r.session.accountId)
    .map((m) => materialView(m, ctx.db))
  return ok(page(list, Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}
function teacherSaveMaterial(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, title, type, guideVersion, pointIds, points, classId, content, fileId, publish } = ctx.body || {}
  const resolvedPointIds = Array.isArray(pointIds) ? pointIds : (Array.isArray(points) ? points : [])
  const old = id ? ctx.db.materials.find((x) => x.id === id) : null
  if (old && old.teacherId !== r.session.accountId) return fail('无权修改该学习材料')
  const materialId = id || ('m' + (ctx.db.materials.length + 1))
  const published = publish === undefined ? (old ? old.status === '已发布' : false) : !!publish
  const m = {
    ...(old || {}),
    id: materialId,
    materialId,
    teacherId: r.session.accountId,
    title,
    type,
    guideVersion,
    pointIds: resolvedPointIds,
    points: resolvedPointIds,
    classId,
    content: content !== undefined ? content : ((old && old.content) || ''),
    fileId: fileId !== undefined ? fileId : ((old && old.fileId) || ''),
    status: published ? '已发布' : '草稿',
    publishedAt: published ? ((old && old.publishedAt) || now()) : (old ? old.publishedAt : null)
  }
  if (old) Object.assign(old, m)
  else ctx.db.materials.push(m)
  return ok({ id: materialId, materialId })
}
function teacherMaterialStatus(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, status } = ctx.body || {}
  const m = ctx.db.materials.find((x) => x.id === id || x.materialId === id)
  if (!m) return fail('学习材料不存在')
  if (m.teacherId !== r.session.accountId) return fail('无权修改该学习材料')
  m.status = status
  if (status === '已发布' && !m.publishedAt) m.publishedAt = now()
  return ok(null)
}
function teacherQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.questions
    .filter((q) => q.teacherId === r.session.accountId && q.status !== 'DELETED')
    .map(questionView)
  return ok(page(list, Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}

function teacherDeleteQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id } = ctx.body || {}
  if (!id) return fail('题目不存在')
  const question = ctx.db.questions.find((q) => q.id === id || q.questionId === id)
  if (!question) return fail('题目不存在')
  if (question.teacherId !== r.session.accountId) return fail('无权删除该题目')
  question.status = 'DELETED'
  question.deletedAt = now()
  return ok(null)
}
function teacherSaveQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, type, stem, guideVersion, difficulty, pointIds, options, answer, classId } = ctx.body || {}
  const filled = (options || []).map((option) => String(option == null ? '' : option).trim()).filter(Boolean)
  if (['单选', '多选'].includes(type) && filled.length < 2) return fail('单选、多选题至少需要两个选项')
  if (['单选', '多选', '判断'].includes(type) && !String(answer == null ? '' : answer).trim()) return fail('请填写正确答案')
  const old = id ? ctx.db.questions.find((x) => x.id === id) : null
  const questionId = id || ('q' + (ctx.db.questions.length + 1))
  const resolvedPointIds = Array.isArray(pointIds) ? pointIds : []
  const q = {
    ...(old || {}),
    id: questionId,
    questionId,
    classId: classId || (old && old.classId) || (teacherClassesOf(ctx.db, r.session.accountId)[0] || {}).id || 'c1',
    teacherId: r.session.accountId,
    type, stem, difficulty,
    pointIds: resolvedPointIds,
    points: resolvedPointIds,
    options: filled,
    answer,
    version: old ? Number(old.version || 1) + 1 : 1,
    status: '已发布'
  }
  if (old) Object.assign(old, q)
  else ctx.db.questions.push(q)
  return ok({ id: questionId, questionId, version: q.version })
}
function teacherExercises(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { page: rawPage, size: rawSize } = ctx.params || {}
  const list = ctx.db.exercises
    .filter((e) => e.teacherId === r.session.accountId)
    .map(exerciseView)
  return ok(page(list, Math.max(1, Number(rawPage) || 1), Math.max(1, Number(rawSize) || 20)))
}
function teacherSaveExercise(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, name, description, deadline, allowRedo, guideVersion, classId, questionIds, publish } = ctx.body || {}
  const published = publish !== false
  const current = id ? ctx.db.exercises.find((x) => x.id === id) : null
  const exerciseId = id || ('e' + (ctx.db.exercises.length + 1))
  const e = {
    ...(current || {}),
    id: exerciseId,
    exerciseId,
    teacherId: r.session.accountId,
    name, description, deadline,
    allowRedo: allowRedo === undefined ? (current ? !!current.allowRedo : true) : !!allowRedo,
    guideVersion, classId,
    questionIds: Array.isArray(questionIds) ? questionIds : ((current && current.questionIds) || []),
    status: published ? '已发布' : '草稿',
    publishedAt: published ? ((current && current.publishedAt) || now()) : (current ? current.publishedAt : null),
    answersPublished: current ? !!current.answersPublished : false
  }
  if (current) Object.assign(current, e)
  else ctx.db.exercises.push(e)
  return ok({ id: exerciseId, exerciseId })
}
function teacherPublishAnswers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { exerciseId, published } = ctx.body || {}
  const exercise = ctx.db.exercises.find((x) => x.id === exerciseId || x.exerciseId === exerciseId)
  if (!exercise) return fail('练习任务不存在')
  if (exercise.teacherId !== r.session.accountId) return fail('无权操作该练习任务')
  exercise.answersPublished = !!published
  return ok(null)
}

function teacherWithdrawExercise(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { exerciseId, reason } = ctx.body || {}
  const exercise = ctx.db.exercises.find((x) => x.id === exerciseId || x.exerciseId === exerciseId)
  if (!exercise) return fail('练习任务不存在')
  if (exercise.teacherId !== r.session.accountId) return fail('无权操作该练习任务')
  if (exercise.status !== '已发布') return fail('只有已发布的练习可以撤回')
  exercise.status = '已撤回'
  exercise.withdrawReason = String(reason || '').trim()
  exercise.withdrawnAt = now()
  return ok(null, ['重新发布练习'])
}
function teacherClasses(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(teacherClassesOf(ctx.db, r.session.accountId).map((cls) => classView(cls, ctx.db)))
}
function teacherClassLearning(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const params = ctx.params || {}
  const classId = params.classId || ''
  const accountId = r.session.accountId
  const classes = teacherClassesOf(ctx.db, accountId)
  const targetClasses = classes.filter((c) => !classId || (c.classId || c.id) === classId)
  const classIds = targetClasses.map((c) => c.classId || c.id)
  const members = (ctx.db.classMembers || []).filter((m) => classIds.includes(m.classId))
  const studentIds = [...new Set(members.map((m) => m.studentId))]
  const pointId = params.pointId || ''
  const exerciseId = params.exerciseId || ''
  const threshold = Number((ctx.db.teacherThresholds || {})[classId || classIds[0]] || 60)
  const pointName = (id) => {
    const point = (ctx.db.knowledgePoints || []).find((k) => k.id === id)
    return point ? point.name : id
  }
  const exercises = (ctx.db.exercises || []).filter((e) =>
    e.status === '已发布' && classIds.includes(e.classId) && (!exerciseId || e.id === exerciseId))
  const exerciseIds = exercises.map((e) => e.id)
  const exerciseById = Object.fromEntries((ctx.db.exercises || []).map((e) => [e.id, e]))
  const materials = (ctx.db.materials || []).filter((m) =>
    m.status === '已发布' && classIds.includes(m.classId)
    && (!pointId || (m.pointIds || m.points || []).includes(pointId)))
  const readings = ctx.db.materialReadings || {}
  const students = studentIds
    .filter((id) => !params.studentId || id === params.studentId)
    .map((studentId) => {
      const account = (ctx.db.accounts || []).find((a) => a.id === studentId) || { name: studentId }
      const answers = (ctx.db.answers || [])
        .filter((a) => a.studentId === studentId && exerciseIds.includes(a.exerciseId || ''))
        .sort((a, b) => String(a.submittedAt || '').localeCompare(String(b.submittedAt || '')))
      const numericScores = answers.map((a) => Number(a.score)).filter((n) => Number.isFinite(n))
      const exercisesCompleted = new Set(answers.map((a) => a.exerciseId)).size
      const materialsCompleted = materials.filter((m) => readings[studentId + ':' + m.id]).length
      const weak = new Set()
      answers.forEach((answer) => {
        (answer.items || []).forEach((item) => {
          if (Number(item.score) < threshold) {
            const q = (ctx.db.questions || []).find((x) => x.id === item.questionId || x.questionId === item.questionId)
            ;((q && (q.pointIds || q.points)) || []).forEach((id) => weak.add(pointName(id)))
          }
        })
      })
      const pending = answers.some((a) => a.status === '待教师批改')
      return {
        id: studentId,
        studentId,
        name: account.name,
        practiceCount: answers.length,
        bestScore: numericScores.length ? Math.max(...numericScores) : null,
        recentScore: answers.length ? Number(answers[answers.length - 1].score) : null,
        completion: !answers.length ? '未开始' : (pending ? '待批改' : '已完成'),
        weakPoints: [...weak],
        materialsCompleted,
        materialsTotal: materials.length,
        exercisesCompleted,
        exercisesTotal: exercises.length
      }
    })
  return ok({ students, threshold })
}
function teacherThreshold(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { classId, threshold } = ctx.body || {}
  const value = Number(threshold)
  if (!Number.isFinite(value) || value < 0 || value > 100) return fail('薄弱阈值应在0-100之间')
  ctx.db.teacherThresholds = ctx.db.teacherThresholds || {}
  ctx.db.teacherThresholds[classId || ''] = value
  return ok({ classId, threshold: value })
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
  const classIds = teacherClassesOf(ctx.db, r.session.accountId).map((c) => c.classId || c.id)
  const scopedExercises = (ctx.db.exercises || []).filter((e) =>
    e.teacherId === r.session.accountId || classIds.includes(e.classId))
  const scopedIds = scopedExercises.map((e) => e.id)
  const rows = ctx.db.answers
    .filter((a) => scopedIds.includes(a.exerciseId))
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
function studentClassIds(db, studentId) {
  return (db.classMembers || []).filter((m) => m.studentId === studentId).map((m) => m.classId)
}

function studentMaterials(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const studentId = r.session.accountId
  const readings = ctx.db.materialReadings || {}
  const classIds = studentClassIds(ctx.db, studentId)
  const materials = ctx.db.materials
    .filter((m) => m.status === '已发布')
    .filter((m) => !m.classId || classIds.includes(m.classId))
    .map((m) => {
      const cls = classOf(ctx.db, m.classId)
      const reading = readings[studentId + ':' + m.id]
      const pointIds = (m.pointIds || m.points || []).slice()
      return {
        id: m.id,
        materialId: m.materialId || m.id,
        title: m.title,
        type: m.type,
        content: m.content || '',
        guideVersion: m.guideVersion,
        pointIds,
        points: pointIds.map((id) => {
          const point = (ctx.db.knowledgePoints || []).find((k) => k.id === id)
          return point ? point.name : id
        }),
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
  const material = ctx.db.materials.find((m) => m.id === body.materialId || m.materialId === body.materialId)
  if (!material) return fail('学习材料不存在')
  const classIds = studentClassIds(ctx.db, r.session.accountId)
  if (material.classId && !classIds.includes(material.classId)) return fail('只能学习本班发布的学习材料')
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
  const classIds = studentClassIds(ctx.db, studentId)
  const exercises = ctx.db.exercises
    .filter((e) => e.status === '已发布')
    .filter((e) => !e.classId || classIds.includes(e.classId))
    .map((e) => {
      const timing = deadlineInfo(e.deadline)
      const attempts = (ctx.db.answers || []).filter((a) => a.studentId === studentId && a.exerciseId === e.id)
      return {
        id: e.id,
        exerciseId: e.exerciseId || e.id,
        name: e.name,
        deadline: e.deadline,
        allowRedo: !!e.allowRedo,
        status: e.status,
        completionStatus: exerciseCompletionOf(ctx.db, studentId, e.id),
        attemptCount: attempts.length,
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
  const e = ctx.db.exercises.find((x) => x.id === path.id || x.exerciseId === path.id)
  if (!e) return fail('练习任务不存在')
  const timing = deadlineInfo(e.deadline)
  const questions = (e.questionIds || []).map((qid) => ctx.db.questions.find((q) => (q.id === qid || q.questionId === qid) && q.status !== 'DELETED')).filter(Boolean)
    .map((q) => ({
      questionId: q.questionId || q.id,
      type: q.type,
      stem: q.stem,
      documentId: q.documentId || null,
      difficulty: q.difficulty,
      pointIds: q.pointIds || q.points || [],
      options: q.options || [],
      standardAnswer: e.answersPublished ? (q.answer || q.standardJson || null) : null
    }))
  const attempts = (ctx.db.answers || []).filter((a) => a.studentId === r.session.accountId && a.exerciseId === e.id)
  return ok({
    id: e.id,
    exerciseId: e.exerciseId || e.id,
    name: e.name,
    deadline: e.deadline,
    allowRedo: !!e.allowRedo,
    status: e.status,
    overdue: timing.overdue,
    remainingSeconds: timing.remainingSeconds,
    submitted: attempts.length > 0,
    attemptCount: attempts.length,
    questions,
    description: e.description || '',
    guideVersion: e.guideVersion || ''
  })
}

// 统一选择题答案：支持选项序号(0)、选项字母(A)、选项文本与多选分隔字符串。
function normalizeChoices(value, options) {
  const list = Array.isArray(value) ? value : String(value == null ? '' : value).split(/[,，;；\s]+/)
  return list
    .map((item) => String(item == null ? '' : item).trim())
    .filter(Boolean)
    .map((item) => {
      if (/^\d+$/.test(item)) {
        const index = Number(item)
        return index >= 0 && index < options.length ? String(index) : item
      }
      if (item.length === 1) {
        const index = item.toUpperCase().charCodeAt(0) - 65
        if (index >= 0 && index < options.length) return String(index)
      }
      const index = options.findIndex((option) => String(option == null ? '' : option).trim() === item)
      return index >= 0 ? String(index) : item
    })
    .sort()
}
function normalizeJudgement(value) {
  const text = String(value == null ? '' : (Array.isArray(value) ? value[0] : value)).trim().toLowerCase()
  if (['正确', '对', 'true', '1', 'a', '是'].includes(text)) return 'true'
  if (['错误', '错', 'false', '0', 'b', '否'].includes(text)) return 'false'
  return text
}
function gradeItem(question, content) {
  if (!question) return { score: null, differences: [] }
  const type = String(question.type || '')
  const answerText = String(content == null ? '' : content)
  if (type.includes('单选') || type.includes('多选')) {
    const options = question.options || []
    const standard = normalizeChoices(question.answer, options)
    const actual = normalizeChoices(answerText, options)
    const correct = standard.length > 0 && standard.join(',') === actual.join(',')
    return {
      score: correct ? 100 : 0,
      differences: correct ? [] : [{
        type: '答案选择',
        object: question.stem || question.id,
        standard: standard.map((index) => String.fromCharCode(65 + Number(index))).join(','),
        student: actual.map((index) => String.fromCharCode(65 + Number(index))).join(','),
        note: '选项不一致'
      }]
    }
  }
  if (type.includes('判断')) {
    const standard = normalizeJudgement(question.answer)
    const actual = normalizeJudgement(answerText)
    const correct = !!standard && standard === actual
    return {
      score: correct ? 100 : 0,
      differences: correct ? [] : [{
        type: '判断结果',
        object: question.stem || question.id,
        standard,
        student: actual,
        note: '判断结果不一致'
      }]
    }
  }
  // 切割/要素/关系等主观标注题需要教师批改，不做固定打分。
  return { score: null, differences: [] }
}

function studentAnswerSubmit(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const body = ctx.body || {}
  const exercise = (ctx.db.exercises || []).find((e) => e.id === body.exerciseId || e.exerciseId === body.exerciseId)
  if (!exercise) return fail('练习任务不存在')
  if (exercise.status !== '已发布') return fail('练习任务尚未发布')
  const timing = deadlineInfo(exercise.deadline)
  if (timing.overdue) return fail('已过截止时间，不能提交')
  const previous = (ctx.db.answers || []).filter((a) => a.studentId === r.session.accountId && a.exerciseId === exercise.id)
  if (previous.length && !exercise.allowRedo) return fail('该练习不允许重复作答')
  const submittedAnswers = Array.isArray(body.answers) ? body.answers : []
  if (!submittedAnswers.length) return fail('请先作答再提交')
  const submittedAt = now()
  const items = submittedAnswers.map((ans) => {
    const q = (ctx.db.questions || []).find((x) => x.id === ans.questionId || x.questionId === ans.questionId)
    const graded = gradeItem(q, ans.content)
    return {
      questionId: (q && (q.questionId || q.id)) || ans.questionId,
      type: (q && q.type) || '单选',
      stem: (q && q.stem) || ans.questionId,
      answer: ans.content,
      score: graded.score,
      differences: graded.differences.map(normalizeDiffItem),
      questionVersion: (q && q.version) || 1
    }
  })
  const gradable = items.filter((item) => item.score != null)
  const differences = items.flatMap((item) => item.differences || [])
  const score = gradable.length
    ? Math.round((gradable.reduce((sum, item) => sum + Number(item.score), 0) / gradable.length) * 10) / 10
    : null
  const pending = items.some((item) => item.score == null)
  const correctCount = gradable.filter((item) => Number(item.score) >= 100).length
  const systemFeedback = gradable.length
    ? `自动判分：答对 ${correctCount}/${gradable.length} 题` + (pending ? '，主观题待教师批改' : '')
    : '该练习包含主观标注题，已提交待教师批改'
  const id = 'a' + ((ctx.db.answers || []).length + 1)
  const answer = {
    id,
    answerId: id,
    studentId: r.session.accountId,
    exerciseId: exercise.id,
    score,
    status: pending ? '待教师批改' : '已批改',
    submittedAt,
    items,
    differences,
    systemFeedback,
    teacherFeedback: null,
    timing: {
      startedAt: body.startedAt || null,
      submittedAt,
      durationSeconds: Math.max(0, Number(body.durationSeconds) || 0),
      deadline: exercise.deadline || '',
      overdue: false
    }
  }
  ctx.db.answers.push(answer)
  // 提交后清除草稿，列表状态立即变为“已提交”。
  if (ctx.db.studentDrafts) delete ctx.db.studentDrafts[r.session.accountId + ':' + exercise.id]
  return ok({ answerId: id, score, status: answer.status, differences, systemFeedback, timing: answer.timing })
}
function studentAnswerDraft(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const body = ctx.body || {}
  const exercise = (ctx.db.exercises || []).find((e) => e.id === body.exerciseId || e.exerciseId === body.exerciseId)
  if (!exercise) return fail('练习任务不存在')
  const timing = deadlineInfo(exercise.deadline)
  if (timing.overdue) return fail('已过截止时间，不能保存草稿')
  const previous = (ctx.db.answers || []).some((a) => a.studentId === r.session.accountId && a.exerciseId === exercise.id)
  if (previous && !exercise.allowRedo) return fail('该练习不允许重复作答')
  ctx.db.studentDrafts = ctx.db.studentDrafts || {}
  ctx.db.studentDrafts[r.session.accountId + ':' + exercise.id] = body.answers || []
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
  const exerciseId = (ctx.query || {}).exerciseId || ''
  const answers = ctx.db.answers
    .filter((a) => a.studentId === r.session.accountId)
    .filter((a) => !exerciseId || a.exerciseId === exerciseId)
    .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))
  return ok({ answers })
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
  // 学生只能查看自己的作答；教师只能查看自己班级/练习下的作答。
  if (r.session.identity === 'STUDENT' && a.studentId !== r.session.accountId) {
    return fail('无权查看该作答记录')
  }
  if (r.session.identity === 'TEACHER') {
    const exercise = (ctx.db.exercises || []).find((e) => e.id === a.exerciseId)
    const classIds = teacherClassesOf(ctx.db, r.session.accountId).map((c) => c.classId || c.id)
    const allowed = (exercise && (exercise.teacherId === r.session.accountId || classIds.includes(exercise.classId)))
    if (!allowed) return fail('无权查看该作答记录')
  }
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
        answer: '',
        score: null,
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
  const inRange = (value) => {
    if (!query.from && !query.to) return true
    if (!value) return false
    if (query.from && String(value) < String(query.from)) return false
    if (query.to && String(value) > String(query.to)) return false
    return true
  }
  const readings = ctx.db.materialReadings || {}
  const pointName = (id) => {
    const point = (ctx.db.knowledgePoints || []).find((k) => k.id === id)
    return point ? point.name : id
  }
  const materials = ctx.db.materials
    .filter((m) => m.status === '已发布')
    .filter((m) => !query.pointId || (m.pointIds || m.points || []).includes(query.pointId))
    .map((m) => {
      const reading = readings[studentId + ':' + m.id]
      if (!reading) return null
      if (!inRange(reading.readAt)) return null
      return {
        id: m.id,
        materialId: m.materialId || m.id,
        title: m.title,
        type: m.type,
        pointIds: (m.pointIds || m.points || []).slice(),
        firstReadAt: reading.firstReadAt || reading.readAt,
        readAt: reading.readAt,
        durationSeconds: reading.durationSeconds || 0,
        completionStatus: '已学习'
      }
    })
    .filter(Boolean)
  const answers = (ctx.db.answers || [])
    .filter((a) => a.studentId === studentId)
    .filter((a) => !query.exerciseId || a.exerciseId === query.exerciseId)
    .filter((a) => inRange(a.submittedAt))
    .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))
  const numericScores = answers.map((a) => Number(a.score)).filter((n) => Number.isFinite(n))
  const completed = answers.length
    ? (answers.some((a) => a.status === '待教师批改') ? '已提交' : '已完成')
    : '未开始'
  const stats = [{
    practiceCount: answers.length,
    bestScore: numericScores.length ? Math.max(...numericScores) : null,
    latestScore: numericScores.length ? numericScores[0] : null,
    completionStatus: completed
  }]
  // 按真实作答统计每个知识点的练习次数与成绩。
  const pointStats = {}
  for (const answer of answers) {
    const exercise = (ctx.db.exercises || []).find((e) => e.id === answer.exerciseId)
    const sheet = (exercise && exercise.questionIds) || []
    const answerItems = answer.items || []
    for (const qid of sheet) {
      const q = (ctx.db.questions || []).find((x) => x.id === qid || x.questionId === qid)
      if (!q) continue
      const item = answerItems.find((i) => i.questionId === (q.questionId || q.id))
      const ids = (q.pointIds || q.points || [])
      for (const id of ids) {
        if (query.pointId && query.pointId !== id) continue
        const entry = pointStats[id] || {
          pointId: id,
          pointName: pointName(id),
          practiceCount: 0,
          bestScore: null,
          latestScore: null,
          completionStatus: '未开始'
        }
        entry.practiceCount += 1
        if (item && Number.isFinite(Number(item.score))) {
          const score = Number(item.score)
          entry.bestScore = entry.bestScore == null ? score : Math.max(entry.bestScore, score)
          entry.latestScore = score
        }
        entry.completionStatus = '已提交'
        pointStats[id] = entry
      }
    }
  }
  const points = Object.values(pointStats)
  if (query.pointId && !points.length) {
    points.push({ pointId: query.pointId, pointName: pointName(query.pointId), practiceCount: 0, bestScore: null, latestScore: null, completionStatus: '未开始' })
  }
  return ok({ materials, answers, stats, points })
}

// —— 教学管理 ——
const TEACHING_HEADER_ALIASES = {
  '班级编号': 'classNo', '班级代码': 'classNo', '班级号': 'classNo', classno: 'classNo', classcode: 'classNo',
  '班级名称': 'className', '班级名': 'className', classname: 'className',
  '学期': 'term', '学年学期': 'term', '开课学期': 'term', term: 'term',
  '负责教师工号': 'teacherNo', '教师工号': 'teacherNo', '工号': 'teacherNo', '负责教师': 'teacherNo', teacherno: 'teacherNo',
  '学生学号': 'studentNo', '学号': 'studentNo', studentno: 'studentNo',
  '学生姓名': 'name', '姓名': 'name', studentname: 'name'
}
const TEACHING_REQUIRED_COLUMNS = [
  ['classNo', '班级编号'],
  ['className', '班级名称'],
  ['term', '学期'],
  ['teacherNo', '负责教师工号'],
  ['studentNo', '学生学号'],
  ['name', '学生姓名']
]

function normalizeHeaderCell(value) {
  return String(value == null ? '' : value).replace(/\uFEFF/g, '').replace(/\s+/g, '').toLowerCase()
}

function mapTeachingHeader(cells) {
  const columns = {}
  ;(cells || []).forEach((cell, index) => {
    const canonical = TEACHING_HEADER_ALIASES[normalizeHeaderCell(cell)]
    if (canonical && columns[canonical] === undefined) columns[canonical] = index
  })
  return columns
}

function parseTeachingRows(sheetRows) {
  let headerIndex = -1
  let columns = {}
  for (let index = 0; index < sheetRows.length; index += 1) {
    const cells = sheetRows[index].cells || []
    if (!cells.some((cell) => String(cell || '').trim())) continue
    headerIndex = index
    columns = mapTeachingHeader(cells)
    break
  }
  if (headerIndex < 0) {
    throw new Error('Excel 文件没有内容，请下载模板填写后再上传')
  }
  const missing = TEACHING_REQUIRED_COLUMNS
    .filter(([key]) => columns[key] === undefined)
    .map(([, label]) => label)
  if (missing.length) {
    throw new Error('Excel 缺少必要列：' + missing.join('、') + '，请下载最新模板')
  }
  const pick = (cells, key) => {
    const index = columns[key]
    if (index === undefined || index < 0 || index >= cells.length) return ''
    return String(cells[index] == null ? '' : cells[index]).trim()
  }
  const rows = []
  for (let index = headerIndex + 1; index < sheetRows.length; index += 1) {
    const sheetRow = sheetRows[index]
    const cells = sheetRow.cells || []
    if (!cells.some((cell) => String(cell || '').trim())) continue
    rows.push({
      rowNo: sheetRow.rowNumber,
      classNo: pick(cells, 'classNo'),
      className: pick(cells, 'className'),
      term: pick(cells, 'term'),
      teacherNo: pick(cells, 'teacherNo'),
      studentNo: pick(cells, 'studentNo'),
      name: pick(cells, 'name')
    })
  }
  return rows
}

function analyzeTeachingRows(db, rows) {
  const known = new Set()
  const validRows = []
  const missingRows = []
  const duplicateStudentNos = []
  const unmatchedTeachers = []
  const unmatchedTeacherRows = []
  const classCodes = new Set()
  const reasons = {}
  for (const row of rows) {
    const errors = []
    if (!row.className) errors.push('缺少班级名称')
    if (!row.term) errors.push('缺少学期')
    if (!row.classNo) errors.push('缺少班级编号')
    if (!row.studentNo) errors.push('缺少学号')
    if (!row.name) errors.push('缺少姓名')
    if (errors.length) {
      missingRows.push({ row: row.rowNo, reason: errors.join('；') })
      reasons[row.rowNo] = errors.join('；')
      continue
    }
    const studentKey = row.studentNo.toLowerCase()
    if (known.has(studentKey)) {
      if (!duplicateStudentNos.includes(row.studentNo)) duplicateStudentNos.push(row.studentNo)
      missingRows.push({ row: row.rowNo, reason: '学号重复' })
      reasons[row.rowNo] = '学号重复'
      continue
    }
    if (row.teacherNo) {
      const matched = (db.accounts || []).some((a) =>
        a.roles.includes('TEACHER') && (a.account === row.teacherNo || a.id === row.teacherNo))
      if (!matched) {
        if (!unmatchedTeachers.includes(row.teacherNo)) unmatchedTeachers.push(row.teacherNo)
        unmatchedTeacherRows.push({ row: row.rowNo, reason: '教师工号未匹配：' + row.teacherNo })
      }
    }
    known.add(studentKey)
    classCodes.add(row.classNo)
    validRows.push(row)
  }
  return { validRows, missingRows, duplicateStudentNos, unmatchedTeachers, unmatchedTeacherRows, classCodes, reasons }
}

function nextClassId(db) {
  let index = (db.classes || []).length + 1
  while ((db.classes || []).some((c) => c.id === 'c' + index)) index += 1
  return 'c' + index
}

async function readTeachingFile(ctx, fileId) {
  if (!fileId) throw new Error('请先上传名单文件')
  const stored = (ctx.db.uploadedFiles || {})[fileId]
  if (!stored || !stored.bytes) throw new Error('导入文件不存在或内容不可用，请重新上传')
  const sheetRows = await readXlsxRows(stored.bytes)
  return parseTeachingRows(sheetRows)
}

async function teachingAdminImport(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { fileId } = ctx.body || {}
  let rows
  try {
    rows = await readTeachingFile(ctx, fileId)
  } catch (e) {
    return fail(e.message || 'Excel 文件解析失败，请下载模板重新填写')
  }
  if (!rows.length) return fail('导入文件没有数据行，请填写后再上传')
  const analysis = analyzeTeachingRows(ctx.db, rows)
  ctx.db.classes = ctx.db.classes || []
  ctx.db.classMembers = ctx.db.classMembers || []
  const importedClasses = new Set()
  const createdStudents = []
  for (const row of analysis.validRows) {
    const teacher = (ctx.db.accounts || []).find((a) =>
      a.roles.includes('TEACHER') && (a.account === row.teacherNo || a.id === row.teacherNo))
    let cls = ctx.db.classes.find((c) => String(c.code || c.classCode || '').toLowerCase() === row.classNo.toLowerCase())
    if (!cls) {
      cls = { id: nextClassId(ctx.db), classId: '', code: row.classNo, classCode: row.classNo, name: row.className, term: row.term, teacherId: teacher ? teacher.id : '', studentCount: 0 }
      cls.classId = cls.id
      ctx.db.classes.push(cls)
    } else {
      cls.name = row.className
      cls.term = row.term
      if (teacher) cls.teacherId = teacher.id
      cls.classCode = cls.classCode || cls.code
      cls.classId = cls.classId || cls.id
    }
    importedClasses.add(row.classNo)
    // 只按学号匹配账号，禁止按姓名匹配，避免同名同姓被错误合并。
    let account = ctx.db.accounts.find((a) => a.account === row.studentNo)
    if (!account) {
      account = {
        id: 'u_imp_' + row.studentNo,
        account: row.studentNo,
        password: '123456',
        name: row.name,
        unit: '法学院',
        status: 'ENABLED',
        roles: ['STUDENT']
      }
      ctx.db.accounts.push(account)
      createdStudents.push({ studentNo: row.studentNo, name: row.name, initialPassword: '123456' })
    }
    // 已属于其他班级时转班，避免一个学生同时挂在多个班。
    ctx.db.classMembers = ctx.db.classMembers.filter((m) => !(m.studentId === account.id && m.classId !== cls.id))
    const member = ctx.db.classMembers.find((m) => m.classId === cls.id && m.studentId === account.id)
    if (member) {
      member.studentNo = row.studentNo
      member.studentId = account.id
      member.status = '在班'
    } else {
      ctx.db.classMembers.push({ classId: cls.id, studentId: account.id, studentNo: row.studentNo, joinedAt: now(), status: '在班' })
    }
  }
  ctx.db.classes.forEach((c) => {
    c.studentCount = ctx.db.classMembers.filter((m) => m.classId === (c.classId || c.id)).length
  })
  const importId = 'im' + Date.now()
  const result = {
    importId,
    classCount: importedClasses.size,
    studentCount: analysis.validRows.length,
    duplicateStudentNos: analysis.duplicateStudentNos,
    missingRows: analysis.missingRows,
    unmatchedTeachers: analysis.unmatchedTeachers,
    unmatchedTeacherRows: analysis.unmatchedTeacherRows,
    createdStudents
  }
  ctx.db.importRecords = ctx.db.importRecords || {}
  ctx.db.importRecords[importId] = result
  return ok(result, ['查看导入结果'])
}
async function teachingAdminPreview(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { fileId } = ctx.body || {}
  let rows
  try {
    rows = await readTeachingFile(ctx, fileId)
  } catch (e) {
    return fail(e.message || 'Excel 文件解析失败，请下载模板重新填写')
  }
  if (!rows.length) return fail('导入文件没有数据行，请填写后再上传')
  const analysis = analyzeTeachingRows(ctx.db, rows)
  const previewRows = rows.map((row) => ({
    row: row.rowNo,
    classNo: row.classNo,
    className: row.className,
    term: row.term,
    teacherNo: row.teacherNo,
    studentNo: row.studentNo,
    name: row.name,
    valid: !analysis.reasons[row.rowNo] && analysis.validRows.some((item) => item.rowNo === row.rowNo),
    reason: analysis.reasons[row.rowNo] || ''
  }))
  return ok({
    classCount: analysis.classCodes.size,
    studentCount: analysis.validRows.length,
    failedRowCount: analysis.missingRows.length,
    duplicateStudentNos: analysis.duplicateStudentNos,
    missingRows: analysis.missingRows,
    unmatchedTeachers: analysis.unmatchedTeachers,
    unmatchedTeacherRows: analysis.unmatchedTeacherRows,
    rows: previewRows
  }, ['开始导入'])
}
function teachingAdminTemplate(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ fileName: '班级学生导入模板.xlsx', contentBase64: TEACHING_IMPORT_TEMPLATE_BASE64 })
}
function teachingAdminImportResult(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const importId = (path || {}).id || (ctx.params || {}).id
  const record = (ctx.db.importRecords || {})[importId]
  if (!record) return fail('导入记录不存在')
  return ok({
    successClasses: record.classCount,
    successStudents: record.studentCount,
    failedRows: (record.missingRows || []).map((row) => ({ row: row.row, reason: row.reason })),
    downloadUrl: ''
  })
}
function teachingAdminClasses(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = ctx.db.classes.map((c) => ({
    ...classView(c, ctx.db),
    teacher: nameOf(ctx.db, c.teacherId)
  }))
  return ok(page(list, Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}

function teachingAdminClassMembers(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const classId = (path || {}).id || (ctx.params || {}).classId
  const cls = (ctx.db.classes || []).find((c) => (c.classId || c.id) === classId || c.id === classId)
  if (!cls) return fail('班级不存在')
  const id = cls.classId || cls.id
  const members = (ctx.db.classMembers || [])
    .filter((m) => m.classId === id)
    .map((m) => {
      const account = (ctx.db.accounts || []).find((a) => a.id === m.studentId) || {}
      return {
        accountId: m.studentId,
        studentNo: m.studentNo || account.account || '',
        name: account.name || m.studentNo || m.studentId,
        status: m.status || '在班',
        joinedAt: m.joinedAt || ''
      }
    })
  return ok({ members, studentCount: members.length })
}

function teachingAdminResetPassword(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { accountId } = ctx.body || {}
  const account = (ctx.db.accounts || []).find((a) => a.id === accountId || a.account === accountId)
  if (!account) return fail('账号不存在')
  if (!account.roles.some((role) => ['STUDENT', 'TEACHER', 'TEACHING_ADMIN'].includes(role))) {
    return fail('只能重置教学账号密码')
  }
  const temporaryPassword = 'Tp' + Math.random().toString(36).slice(2, 10)
  account.password = temporaryPassword
  account.passwordResetAt = now()
  return ok({
    accountId: account.id,
    account: account.account,
    name: account.name,
    temporaryPassword
  }, ['查看教学账号'])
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
      const cls = m
        ? classes.find((c) => (c.classId || c.id) === m.classId)
        : classes.find((c) => c.teacherId === a.id)
      return {
        id: a.id,
        accountId: a.id,
        account: a.account,
        name: a.name,
        identity: a.roles[0],
        status: a.status,
        className: cls ? cls.name : ''
      }
    })
  return ok(page(list, Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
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
  ['get', '/auth/application', applicationStatusLookup],
  ['get', '/user/list', userList],
  ['get', '/guide/list', guideList],
  ['get', '/guide/current', guideCurrent],
  ['get', '/task/my', myTasks],
  ['get', '/task/:id/progress', taskProgress],
  ['get', '/task/:id', taskDetail],
  ['post', '/task/create', createTask],
  ['post', '/task/:id/publish', publishTask],
  ['post', '/task/:id/update', updateTask],
  ['post', '/task/:id/withdraw', withdrawTask],
  ['post', '/task/:id/reopen', reopenTask],
  ['post', '/task/:id/delete', deleteTask],
  ['get', '/document/list', documentList],
  ['post', '/document/upload', uploadDocument],
  ['get', '/document/:id', documentDetail],
  ['post', '/document/:id/case-info', documentSaveCaseInfo],
  ['post', '/document/:id/delete', deleteDocument],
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
  ['get', '/adjudication/task-expert-questions', taskExpertQuestions],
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
  ['get', '/file/:id', fileDownload],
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
  ['post', '/teacher/questions/delete', teacherDeleteQuestion],
  ['get', '/teacher/exercises', teacherExercises],
  ['post', '/teacher/exercises', teacherSaveExercise],
  ['post', '/teacher/exercises/answers', teacherPublishAnswers],
  ['post', '/teacher/exercises/withdraw', teacherWithdrawExercise],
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
  ['get', '/teaching-admin/classes/:id/members', teachingAdminClassMembers],
  ['get', '/teaching-admin/accounts', teachingAdminAccounts],
  ['post', '/teaching-admin/accounts/reset-password', teachingAdminResetPassword],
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
  '/teacher/exercises/answers': ['TEACHER'], '/teacher/exercises/withdraw': ['TEACHER'],
  '/teacher/questions/delete': ['TEACHER'],
  '/teacher/class-learning': ['TEACHER'], '/teacher/threshold': ['TEACHER'], '/teacher/targeted': ['TEACHER'],
  '/teacher/score': ['TEACHER'], '/teacher/feedback': ['TEACHER'],
  '/teacher/classes': ['TEACHER'], '/teacher/answers': ['TEACHER'], '/teacher/answer/:id': ['TEACHER'],
  // 学生
  '/student/materials': ['STUDENT'], '/student/exercises': ['STUDENT'], '/student/exercise/:id': ['STUDENT'],
  '/student/answer/draft': ['STUDENT'], '/student/answer/submit': ['STUDENT'], '/student/answers': ['STUDENT'],
  '/student/answer/:id': ['STUDENT'], '/student/learning': ['STUDENT'],
  // 教学管理
  '/teaching-admin/import': ['TEACHING_ADMIN'], '/teaching-admin/import/:id/result': ['TEACHING_ADMIN'],
  '/teaching-admin/import/preview': ['TEACHING_ADMIN'], '/teaching-admin/import/template': ['TEACHING_ADMIN'],
  '/teaching-admin/classes': ['TEACHING_ADMIN'], '/teaching-admin/classes/:id/members': ['TEACHING_ADMIN'],
  '/teaching-admin/accounts': ['TEACHING_ADMIN'],
  '/teaching-admin/accounts/reset-password': ['TEACHING_ADMIN'],
  '/teaching-admin/applications': ['TEACHING_ADMIN'], '/teaching-admin/applications/review': ['TEACHING_ADMIN'],
  // 任务
  '/task/create': ['TASK_MANAGER'], '/task/:id/publish': ['TASK_MANAGER'], '/task/:id/update': ['TASK_MANAGER'],
  '/task/:id/withdraw': ['TASK_MANAGER'], '/task/:id/reopen': ['TASK_MANAGER'],
  '/task/:id/delete': ['TASK_MANAGER'],
  '/task/my': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER'], '/task/:id/progress': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER', 'ADMIN'],
  '/task/:id': ['TASK_MANAGER', 'ANNOTATOR', 'ARBITER', 'ADMIN'],
  // 文书
  '/document/list': ['TASK_MANAGER', 'TEACHER'], '/document/upload': ['TASK_MANAGER', 'TEACHER'],
  '/document/:id': ['TASK_MANAGER', 'TEACHER', 'ANNOTATOR', 'ARBITER'],
  '/document/:id/case-info': ['TASK_MANAGER', 'TEACHER', 'ADMIN'],
  '/document/:id/delete': ['TASK_MANAGER', 'TEACHER'],
  // 标注
  '/annotation/guide': ['ANNOTATOR', 'TASK_MANAGER', 'ARBITER'], '/annotation/confirm-guide': ['ANNOTATOR'],
  '/annotation/load': ['ANNOTATOR', 'ARBITER'], '/annotation/draft': ['ANNOTATOR'], '/annotation/submit': ['ANNOTATOR'],
  // 裁定
  '/adjudication/compare': ['ARBITER'], '/adjudication/conflicts': ['ARBITER'], '/adjudication/interval-conflicts': ['ARBITER'], '/adjudication/decide': ['ARBITER'],
  '/adjudication/expert-question': ['ARBITER'], '/adjudication/expert-questions': ['EXPERT'], '/adjudication/expert-reply': ['EXPERT'],
  '/adjudication/task-expert-questions': ['ARBITER'],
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
