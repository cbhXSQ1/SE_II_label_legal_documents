import { saveSession, clearSession } from '@/utils/session'
import { IDENTITY_SYSTEM, IDENTITIES, SYSTEMS } from '@/utils/dict'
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
import {
  buildTeachingAnalytics,
  buildAnnotationAnalytics,
  buildAnnotatorAnalytics
} from './analytics'
import { readZipEntries, textEntry } from './zipReader'
import { readXlsxRows } from './xlsxReader'
import {
  answerStatusOf,
  completionStatusOf,
  differenceViews,
  exerciseStatusOf,
  fileInfoOf,
  isDeadlineClosed,
  isDraftAnswer,
  maskAccount,
  maskName,
  materialStatusOf,
  memberStatusLabel,
  normalizePage,
  normalizeSize,
  pageResult,
  questionStatusLabel,
  scoreOrNull,
  temporaryPassword
} from './contractUtils'

const ok = (data, allowedActions = []) => ({ success: true, message: '成功', data, allowedActions })
const okWith = (message, data, allowedActions = []) => ({ success: true, message, data, allowedActions })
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


// 标注记录按“账号:任务:文书”隔离；同时兼容旧种子里的“任务:文书”键
function annotationKey(session, taskId, documentId) {
  return `${session.accountId}:${taskId}:${documentId}`
}

// 与后端 AllowedActionResolver 保持一致的标注员动作
const ANNOTATOR_ACTIONS = {
  DRAFT: [],
  PUBLISHED: ['阅读指南', '保存草稿', '提交切分'],
  CUTTING_PENDING: ['查看已提交切分'],
  CUTTING_CONFIRMED: ['保存草稿', '提交标注和图示'],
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
// 与后端 AllowedActionResolver 的任务管理者动作保持一致。
const MANAGER_ACTIONS = {
  DRAFT: ['发布任务', '修改任务', '撤回任务'],
  PUBLISHED: ['修改任务', '查看进度', '撤回任务'],
  CUTTING_PENDING: ['查看进度', '重开本轮'],
  CUTTING_CONFIRMED: ['查看进度', '重开本轮'],
  STRUCTURED_PENDING: ['查看进度', '重开本轮'],
  REOPENED: ['查看进度'],
  CONFIRMED: ['查看最终版本', '导出数据'],
  WITHDRAWN: ['重新发布', '修改任务', '删除任务', '查看撤回原因']
}
function actionsFor(identity, status) {
  if (identity === 'ANNOTATOR') return ANNOTATOR_ACTIONS[status] || []
  if (identity === 'ARBITER') return ARBITER_ACTIONS[status] || []
  if (identity === 'TASK_MANAGER') return MANAGER_ACTIONS[status] || []
  if (identity === 'ADMIN' && status === 'CONFIRMED') return ['查看最终版本']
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

// 统计单位是“文书 × 标注员”：多文书任务不会把同一标注员重复计成多人。
function submissionStatsOf(db, task) {
  const annotatorIds = [...new Set((task.annotatorIds || []).filter(Boolean))]
  const documents = taskDocumentsOf(db, task)
  const roundType = roundTypeForTask(db, task)
  const latestByDoc = documents.map((doc) => ({
    doc,
    latest: latestSubmissionsByAnnotator(db, task.id, doc.id, roundType)
  }))
  const seededFallback = ['CONFIRMED', 'STRUCTURED_PENDING'].includes(task.status)
  const submittedMap = {}
  let submissionCount = 0
  let confirmedDocumentCount = 0
  for (const entry of latestByDoc) {
    for (const annotatorId of annotatorIds) {
      const submission = entry.latest[annotatorId]
      if (!submission) continue
      submissionCount += 1
      const at = submission.submittedAt || ''
      if (!submittedMap[annotatorId] || String(at).localeCompare(String(submittedMap[annotatorId])) > 0) {
        submittedMap[annotatorId] = at
      }
    }
    if (annotatorIds.length && annotatorIds.every((id) => entry.latest[id])) {
      confirmedDocumentCount += 1
    }
  }
  let fallbackSubmitted = false
  if (submissionCount === 0 && seededFallback && annotatorIds.length) {
    // 种子任务没有标注记录时，用状态兜底；一旦有真实提交就以提交记录为准。
    fallbackSubmitted = true
    submissionCount = documents.length * annotatorIds.length
    confirmedDocumentCount = documents.length
    for (const annotatorId of annotatorIds) submittedMap[annotatorId] = '2026-09-28 14:20'
  }
  return {
    annotatorIds,
    documents,
    roundType,
    due: documents.length * annotatorIds.length,
    submissionCount,
    confirmedDocumentCount,
    submittedMap,
    fallbackSubmitted
  }
}

function conflictStatsOf(db, task, roundType) {
  if (!['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED'].includes(task.status)) {
    return { adjudicated: 0, pending: 0 }
  }
  let adjudicated = 0
  let pending = 0
  for (const doc of taskDocumentsOf(db, task)) {
    const conflicts = conflictSetOf(db, task, doc.id, roundType)
    const decided = conflicts.filter(effectiveDecision).length
    adjudicated += decided
    pending += Math.max(0, conflicts.length - decided)
  }
  return { adjudicated, pending }
}

// 同一份统计同时给 /admin/overview 与 /task/:id/progress 使用，避免两边不一致。
function progressOf(db, task) {
  const stats = submissionStatsOf(db, task)
  const conflicts = conflictStatsOf(db, task, stats.roundType)
  const round = currentRoundOf(db, task)
  return {
    due: stats.due,
    submitted: stats.submissionCount,
    unsubmitted: Math.max(0, stats.due - stats.submissionCount),
    // conflictCount 与后端历史语义一致：已裁定冲突数（不是待裁定数）。
    conflictCount: conflicts.adjudicated,
    pendingConflicts: conflicts.pending,
    adjudicatedConflicts: conflicts.adjudicated,
    annotatorCount: stats.annotatorIds.length,
    documentCount: stats.documents.length,
    submissionCount: stats.submissionCount,
    confirmedDocumentCount: stats.confirmedDocumentCount,
    confirmedCount: task.status === 'CONFIRMED' ? stats.documents.length : 0,
    currentRoundType: round.type,
    currentRoundSequence: round.sequence,
    currentRoundId: round.roundId,
    submittedMap: stats.submittedMap,
    fallbackSubmitted: stats.fallbackSubmitted,
    annotatorIds: stats.annotatorIds,
    documents: stats.documents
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

function parseIntervalRange(conflictId) {
  const match = String(conflictId || '').match(/^[ir]-(\d+)-(\d+)/)
  if (!match) return null
  const start = Number(match[1])
  const end = Number(match[2])
  return end > start ? [start, end] : null
}

function expertQuestionRange(db, q) {
  if (q.conflictStart != null && q.conflictEnd != null) {
    return [Number(q.conflictStart), Number(q.conflictEnd)]
  }
  const parsed = parseIntervalRange(q.conflictId)
  if (parsed) return parsed
  const text = docTextOf(db, q.documentId)
  const needle = q.conflictText || ''
  if (text && needle) {
    const index = text.indexOf(needle)
    if (index >= 0) return [index, index + needle.length]
  }
  if (text) return [0, Math.min(20, text.length)]
  return [null, null]
}

// 专家问题读模型：把任务名、文书标题、原文区间、状态文案一并补全，
// 与后端 ExpertQuestionReadModel.toView 的字段保持一致。
function expertQuestionView(q, db) {
  const content = q.content || [q.conflictLabel, q.guideClause, q.annotatorResults].filter(Boolean).join('；')
  const replyContent = q.replyContent
    || [q.conclusion, q.reason].filter((v) => v != null && String(v).trim() !== '').join('；')
    || ''
  const task = ((db && db.tasks) || []).find((item) => item.id === q.taskId)
  const doc = ((db && db.documents) || []).find((item) => item.id === q.documentId)
  const [start, end] = expertQuestionRange(db || {}, q)
  const conflictText = q.conflictText
    || (start != null && end != null ? String(docTextOf(db || {}, q.documentId) || '').slice(start, end) : null)
  const replied = q.status !== 'PENDING'
  const conflictLabel = q.conflictLabel
    || ((db && db.adjudication && (db.adjudication.diffs || []).find((item) => item.id === q.conflictId) || {}).kind)
    || q.conflictId
    || null
  return {
    ...q,
    id: q.id,
    questionId: q.id,
    content,
    conflictLabel,
    replyContent,
    replyId: replied ? (q.replyId || null) : null,
    askedAt: q.askedAt || q.submittedAt || '',
    repliedAt: q.repliedAt || null,
    statusLabel: questionStatusLabel(q.status),
    taskName: q.taskNameSnapshot || (task ? task.name : q.taskId),
    documentTitle: q.documentTitleSnapshot || (doc ? doc.title : q.documentId),
    start,
    end,
    conflictText: conflictText || null,
    guideClause: q.guideClause || '',
    annotatorResults: q.annotatorResults || ''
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

// 以任务下的文书为准；多文书任务按 documentIds 回填，老任务只有 documentId 时回退到该文书。
function taskDocumentsOf(db, task) {
  let docs = (db.documents || []).filter((d) => d.taskId === task.id)
  if (!docs.length) {
    const ids = Array.isArray(task.documentIds) && task.documentIds.length
      ? task.documentIds
      : (task.documentId ? [task.documentId] : [])
    docs = ids.filter(Boolean).map((id) =>
      (db.documents || []).find((d) => d.id === id) || { id, title: id, caseNo: '' })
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
  const roundType = roundTypeForTask(db, task)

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
      blockers.push('标注尚未完成')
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

// 登录页匿名查询：只返回判断进度所需字段，账号/姓名掩码，不含单位、说明、密码。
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
  if (!app) return fail('未找到匹配的申请记录，请检查申请编号或登录账号')
  return ok({
    applicationId: app.id,
    account: maskAccount(app.account),
    name: maskName(app.name),
    system: app.system,
    systemName: SYSTEMS[app.system] || app.system,
    identity: app.identity,
    identityName: IDENTITIES[app.identity] || app.identity,
    status: app.status,
    submittedAt: app.submittedAt,
    loginUrl: '/login'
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
function mySubmissionOf(db, task, accountId) {
  const stats = submissionStatsOf(db, task)
  if (!stats.documents.length || !stats.annotatorIds.length) {
    return { status: '无轮次', at: null }
  }
  const allSubmitted = stats.documents.every((doc) =>
    !!latestSubmissionsByAnnotator(db, task.id, doc.id, stats.roundType)[accountId])
  let latest = null
  for (const doc of stats.documents) {
    const submission = latestSubmissionsByAnnotator(db, task.id, doc.id, stats.roundType)[accountId]
    if (submission && submission.submittedAt
      && (!latest || String(submission.submittedAt).localeCompare(String(latest)) > 0)) {
      latest = submission.submittedAt
    }
  }
  return { status: allSubmitted ? '已提交' : '未提交', at: latest }
}

function myTasks(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const s = r.session
  const params = ctx.params || {}
  const keyword = String(params.keyword || '').trim()
  const pageNum = normalizePage(params.page)
  const sizeNum = normalizeSize(params.size)
  let list = ctx.db.tasks.filter((t) => {
    if (s.identity === 'TASK_MANAGER') return t.managerId === s.accountId
    if (s.identity === 'ANNOTATOR') return t.annotatorIds.includes(s.accountId) && t.status !== 'DRAFT'
    if (s.identity === 'ARBITER') return t.arbiterId === s.accountId
    return false
  })
  // 与后端一致：未显式传 system 时按当前会话系统过滤，教学/标注任务不互相混入。
  const system = String(params.system || s.system || '').toUpperCase()
  if (system) {
    list = list.filter((t) => (t.system || (t.teaching ? 'TEACHING' : 'ANNOTATION')) === system)
  }
  if (keyword) {
    list = list.filter((t) => String(t.name || '').includes(keyword) || String(t.description || '').includes(keyword))
  }
  const total = list.length
  const start = (pageNum - 1) * sizeNum
  const records = list.slice(start, start + sizeNum)
  return ok({
    tasks: records.map((t) => {
      const docs = taskDocumentsOf(ctx.db, t)
      const round = currentRoundOf(ctx.db, t)
      const mine = s.identity === 'ANNOTATOR' ? mySubmissionOf(ctx.db, t, s.accountId) : { status: null, at: null }
      return {
        id: t.id,
        name: t.name,
        guide: t.guide,
        due: t.due,
        deadline: t.due,
        status: t.status,
        teaching: !!t.teaching,
        annotators: t.annotators,
        annotatorIds: t.annotatorIds,
        arbiter: t.arbiter,
        arbiterId: t.arbiterId,
        documentId: docs[0] ? docs[0].id : (t.documentId || ''),
        documents: docs.map((item) => ({
          id: item.id,
          title: item.title || item.id,
          caseNo: item.caseNo || ''
        })),
        workflow: normalizeWorkflow(t.workflow),
        currentRoundType: round.type,
        currentRoundSequence: round.sequence,
        currentRoundId: round.roundId,
        mySubmissionStatus: mine.status,
        mySubmissionAt: mine.at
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
  if (!task) return 'CUTTING'
  if (task.status === 'REOPENED') {
    if (task.reopenRoundType) return task.reopenRoundType
    const rows = taskAnnotationRows(db, task.id)
    if (rows.some((row) => row.submitted && row.round === 'STRUCTURED')) return 'STRUCTURED'
    return 'CUTTING'
  }
  if (task.status === 'DRAFT' || task.status === 'WITHDRAWN') {
    return workflowOf(task).cuttingRequired ? 'CUTTING' : 'STRUCTURED'
  }
  return roundTypeOf(task.status)
}

// Mock 不建 task_round 表，但按“每种轮次各自从 1 递增”的规则维护序号，
// 与后端 RoundPolicy.nextSequence 一致；重新发布/重开只推进对应轮次。
function roundSequencesOf(task) {
  if (!task.roundSequences || typeof task.roundSequences !== 'object') {
    task.roundSequences = {}
  }
  return task.roundSequences
}

function roundSequenceOf(task, type) {
  const value = Number(roundSequencesOf(task)[type])
  return Number.isFinite(value) && value > 0 ? value : 1
}

function bumpRoundSequence(task, type) {
  const sequences = roundSequencesOf(task)
  sequences[type] = roundSequenceOf(task, type) + 1
  return sequences[type]
}

function currentRoundOf(db, task) {
  const type = roundTypeForTask(db, task)
  const sequence = roundSequenceOf(task, type)
  return {
    type,
    sequence,
    roundId: `${task.id}-${type}-${sequence}`
  }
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
  const identity = r.session.identity
  const annotator = isTaskAnnotator(task, accountId)
  const manager = identity === 'TASK_MANAGER'
    && (!task.managerId || task.managerId === accountId || task.publisherId === accountId)
  const admin = identity === 'ADMIN'
  if (identity === 'ARBITER') {
    if (!isTaskArbiter(task, accountId)) return fail('只有本任务仲裁员可以查看标注')
  } else if (!annotator && !manager && !admin) {
    return fail(identity === 'ANNOTATOR' ? '只有本任务标注员可以标注' : '无权查看该任务的标注数据')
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
  const diagrams = Array.isArray(content.diagram) ? content.diagram : []
  return ok(
    {
      content,
      submitted: !!(data && data.submitted),
      round: roundType,
      diagramId: diagrams[0] ? (diagrams[0].id || null) : null,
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
  const diagrams = Array.isArray(diagram) ? diagram : []
  return ok(
    {
      submissionId: ctx.db.annotations[key].submissionId,
      submittedAt,
      round: roundType,
      cutVersionId: null,
      elementVersionId: null,
      relationVersionId: null,
      diagramId: diagrams[0] ? (diagrams[0].id || null) : null
    },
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
  const version = task.guide || ''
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
  const version = task.guide || ''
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
  const roundType = String(body.round || params.round || query.round || roundTypeForTask(ctx.db, task)).toUpperCase()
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
  const items = conflicts.map((d, index) => ({
    id: 'd' + (index + 1),
    type: d.kind,
    object: d.target,
    valueA: d.a,
    valueB: d.b,
    note: d.desc,
    detailA: d.detailA || '',
    detailB: d.detailB || ''
  }))
  const differing = conflicts.filter((d) => String(d.a) !== String(d.b)).length
  const agreement = conflicts.length ? Math.round(((conflicts.length - differing) / conflicts.length) * 1000) / 10 : 100
  const segments = typedSegmentsOf(ctx.db, context.documentId)
  return ok({
    agreement,
    difference: Math.round((100 - agreement) * 10) / 10,
    // 兼容旧页面字段
    versionA: nameOf(ctx.db, annotatorA),
    versionB: nameOf(ctx.db, annotatorB),
    // 真实 CompareResult 字段
    submissionIdA: annotatorA,
    submissionIdB: annotatorB,
    annotatorA: nameOf(ctx.db, annotatorA),
    annotatorB: nameOf(ctx.db, annotatorB),
    items,
    aboveEighty: agreement >= 80,
    documentText: docTextOf(ctx.db, context.documentId),
    segmentsA: segments,
    segmentsB: segments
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
  const segments = typedSegmentsOf(ctx.db, context.documentId)
  return ok({
    conflicts: conflictsView,
    decidedCount: conflictsView.filter((c) => c.decided).length,
    undecidedCount: conflictsView.filter((c) => !c.decided).length,
    nameA: (context.task.annotators || [])[0] || nameOf(ctx.db, (context.task.annotatorIds || [])[0]),
    nameB: (context.task.annotators || [])[1] || nameOf(ctx.db, (context.task.annotatorIds || [])[1]),
    documentText: docTextOf(ctx.db, context.documentId),
    segmentsA: segments,
    segmentsB: segments,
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
  // 把本轮专家问题按冲突聚合：PENDING -> WAITING_EXPERT，已回复 -> REPLIED，否则 NONE。
  const questionsByConflict = {}
  for (const question of (ctx.db.expertQuestions || [])) {
    if (question.taskId !== task.id) continue
    if (question.documentId && question.documentId !== documentId) continue
    const existing = questionsByConflict[question.conflictId]
    if (!existing || String(question.askedAt || '').localeCompare(String(existing.askedAt || '')) >= 0) {
      questionsByConflict[question.conflictId] = question
    }
  }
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
      reason: d.reason || '',
      expertStatus: questionsByConflict[d.id]
        ? (questionsByConflict[d.id].status === 'PENDING' ? 'WAITING_EXPERT' : 'REPLIED')
        : 'NONE',
      expertQuestionId: questionsByConflict[d.id] ? questionsByConflict[d.id].id : null
    }
  })
  const differing = conflicts.filter((c) => new Set(c.values.map((v) => v.type)).size > 1).length
  const total = Math.max(segments.length, conflicts.length)
  const agreement = total ? Math.round((Math.max(0, total - differing) / total) * 1000) / 10 : 100
  const difference = Math.round((100 - agreement) * 10) / 10
  const pairAgreements = []
  for (let i = 0; i < annotators.length; i += 1) {
    for (let j = i + 1; j < annotators.length; j += 1) {
      pairAgreements.push({
        annotatorAId: annotators[i].id,
        annotatorAName: annotators[i].name,
        annotatorBId: annotators[j].id,
        annotatorBName: annotators[j].name,
        agreement,
        difference
      })
    }
  }
  const maxAgreement = pairAgreements.length ? Math.max(...pairAgreements.map((p) => p.agreement)) : agreement
  const averageAgreement = pairAgreements.length
    ? Math.round((pairAgreements.reduce((sum, p) => sum + p.agreement, 0) / pairAgreements.length) * 10) / 10
    : agreement
  return ok({
    annotators,
    agreement,
    difference,
    pairAgreements,
    maxAgreement,
    averageAgreement,
    allPairsAboveEighty: pairAgreements.length ? pairAgreements.every((p) => p.agreement > 80) : agreement > 80,
    documentText,
    documentId,
    round,
    conflicts,
    warnings: []
  })
}

function mockDiagramOf(db, documentId, savedRow) {
  let source = savedRow
  if (!source) {
    if (documentId === 'D1' && db.D1) {
      source = {
        pieces: db.D1.pieces,
        segments: db.D1.segments,
        relations: db.D1.relations,
        diagram: db.D1.diagram
      }
    } else {
      source = db.buildAnnotation(db.docSegmentsOf(documentId))
    }
  }
  if (!source.diagram || !source.diagram.length) {
    source = db.derivedAnnotation(source, documentId)
  }
  return JSON.parse(JSON.stringify(source))
}

function submissionDiagrams(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = { ...(ctx.query || {}), ...(ctx.params || {}) }
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  const docId = documentId || task.documentId || ''
  const ids = task.annotatorIds || []
  const records = ids.map((annotatorId, index) => {
    const saved = taskAnnotationRows(ctx.db, taskId)
      .find((row) => row.documentId === docId && row.annotatorId === annotatorId && row.submitted)
    const data = mockDiagramOf(ctx.db, docId, saved)
    const diagram = Array.isArray(data.diagram) ? data.diagram : []
    const diagramId = (diagram[0] && diagram[0].id) || `dg-${docId}-${index + 1}`
    return {
      annotatorId,
      annotatorName: (task.annotators && task.annotators[index]) || nameOf(ctx.db, annotatorId),
      diagramId,
      diagramJson: JSON.stringify(diagram)
    }
  })
  return ok(records)
}

function resolvedDiagram(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, round } = { ...(ctx.query || {}), ...(ctx.params || {}) }
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  const docId = documentId || task.documentId || ''
  const roundType = String(round || roundTypeForTask(ctx.db, task)).toUpperCase()
  const key = `${taskId}:${docId}:${roundType}`
  const savedDiagram = (ctx.db.arbiterDiagrams || {})[key]
  const baseRow = taskAnnotationRows(ctx.db, taskId)
    .find((row) => row.documentId === docId && row.submitted)
  const data = mockDiagramOf(ctx.db, docId, baseRow)
  const segments = Array.isArray(data.segments) ? data.segments : []
  const relations = Array.isArray(data.relations) ? data.relations : []
  const diagram = Array.isArray(savedDiagram) && savedDiagram.length
    ? JSON.parse(JSON.stringify(savedDiagram))
    : (Array.isArray(data.diagram) ? data.diagram : [])
  const diffs = conflictSetOf(ctx.db, task, docId, roundType)
  const decidedConflicts = diffs.filter((d) => !!d.resolved).length
  const pendingConflicts = Math.max(0, diffs.length - decidedConflicts)
  const baseAnnotatorId = (task.annotatorIds && task.annotatorIds[0]) || ''
  return ok({
    roundId: `${taskId}-${docId}-${roundType}`,
    baseAnnotatorId,
    relationAnnotatorId: baseAnnotatorId,
    elementCount: segments.length,
    relationCount: relations.length,
    decidedConflicts,
    pendingConflicts,
    diagram,
    segments
  })
}

function saveArbiterDiagram(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId, round, diagram } = ctx.body || {}
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态')
  const docId = documentId || task.documentId || ''
  if (!taskDocumentsOf(ctx.db, task).some((doc) => doc.id === docId)) return fail('该文书不属于当前任务')
  if (!Array.isArray(diagram) || !diagram.length) return fail('裁定图示不能为空')
  const roundType = String(round || roundTypeForTask(ctx.db, task)).toUpperCase()
  ctx.db.arbiterDiagrams = ctx.db.arbiterDiagrams || {}
  const key = `${taskId}:${docId}:${roundType}`
  ctx.db.arbiterDiagrams[key] = JSON.parse(JSON.stringify(diagram))
  return ok(`arb-dg-${docId}-${roundType}`)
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

// 人员可选范围与后端 PublicQueryAppService.queryableIdentities 一致：
// 管理员可查业务人员；教学管理员仅教师/学生；任务管理者仅标注员/仲裁员/专家；
// 仲裁员仅领域专家；学生、教师等其他身份不能查询人员列表。
const PEOPLE = ['ANNOTATOR', 'ARBITER', 'EXPERT', 'TEACHER', 'STUDENT']
const QUERYABLE_IDENTITIES = {
  ADMIN: PEOPLE,
  TEACHING_ADMIN: ['TEACHER', 'STUDENT'],
  TASK_MANAGER: ['ANNOTATOR', 'ARBITER', 'EXPERT'],
  ARBITER: ['EXPERT']
}

function userList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const identity = ctx.params.identity || ''
  const allowed = QUERYABLE_IDENTITIES[r.session.identity]
  if (!allowed || !allowed.length) return fail('当前身份不能查询人员列表')
  if (identity && !allowed.includes(identity)) {
    return fail('当前身份不能查询' + (IDENTITIES[identity] || identity))
  }
  if (!identity && allowed !== PEOPLE) {
    return fail('请选择要查询的人员类型')
  }
  const rows = []
  for (const account of ctx.db.accounts) {
    if (account.status !== 'ENABLED') continue
    if (identity) {
      if (account.roles.includes(identity)) {
        rows.push({ id: account.id, name: account.name, identity })
      }
      continue
    }
    // 管理员不指定身份时，只返回业务人员，过滤管理员/教学管理员/任务管理者账号。
    const role = account.roles.find((item) => PEOPLE.includes(item))
    if (role) rows.push({ id: account.id, name: account.name, identity: role })
  }
  const paged = pageResult(rows, ctx.params.page, ctx.params.size)
  return ok({ users: paged.records, total: paged.total, page: paged.page, size: paged.size })
}

function guideList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok({ versions: guideVersionsOf(ctx.db) })
}

function guideVersionContent(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (path || {}).version || (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  return ok({ ...found, ...guideParsedOf(ctx.db, version) })
}

function mockGuideEscape(value) {
  return String(value == null ? '' : value)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;')
}
function guideDocument(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (path || {}).version || (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  const parsed = guideParsedOf(ctx.db, version) || {}
  const nonProps = Array.isArray(parsed.nonProps) ? parsed.nonProps : []
  const props = Array.isArray(parsed.props) ? parsed.props : []
  const relations = Array.isArray(parsed.relations) ? parsed.relations : []
  const rows = (items) => items.map((x) =>
    `<tr><td>${mockGuideEscape(x.code)}</td><td>${mockGuideEscape(x.name)}</td><td>${mockGuideEscape(x.description)}</td></tr>`).join('')
  const html = `<h1>标注指南（${mockGuideEscape(version)}）</h1>`
    + `<p>适用范围：${mockGuideEscape(found.scope || '全部任务')}</p>`
    + `<h2>非命题要素</h2><table><tbody><tr><th>代码</th><th>名称</th><th>说明</th></tr>${rows(nonProps)}</tbody></table>`
    + `<h2>命题要素</h2><table><tbody><tr><th>代码</th><th>名称</th><th>说明</th></tr>${rows(props)}</tbody></table>`
    + `<h2>关系</h2><table><tbody><tr><th>代码</th><th>名称</th><th>说明</th></tr>${rows(relations)}</tbody></table>`
  return ok({ version, fileName: `mock-guide-${version}.html`, format: 'html', html, hasFile: false })
}
function guideThumbnail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (path || {}).version || (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  const parsed = guideParsedOf(ctx.db, version) || {}
  const nonProps = Array.isArray(parsed.nonProps) ? parsed.nonProps : []
  return ok({
    version,
    fileName: `mock-guide-${version}.html`,
    format: 'html',
    html: `<h1>标注指南（${mockGuideEscape(version)}）</h1>`
      + `<p>适用范围：${mockGuideEscape(found.scope || '全部任务')}</p>`
      + `<h2>非命题要素</h2><p>${mockGuideEscape(nonProps.slice(0, 4).map((x) => x.name || x.code).join('、'))}</p>`,
    hasFile: false,
    hasHtml: true
  })
}

function faqRowsOf(ctx) {
  if (!Array.isArray(ctx.db.referenceFaqs)) ctx.db.referenceFaqs = []
  return ctx.db.referenceFaqs
}
function faqNow() {
  return new Date().toISOString().slice(0, 19).replace('T', ' ')
}
function referenceFaqList(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const q = ctx.query || {}
  const keyword = String(q.keyword || '').trim().toLowerCase()
  const guideVersion = String(q.guideVersion || '').trim()
  const page = Math.max(1, Number(q.page) || 1)
  const size = Math.min(100, Math.max(1, Number(q.size) || 10))
  const isAdmin = r.session.identity === 'ADMIN'
  let list = faqRowsOf(ctx).filter((item) => isAdmin || item.status === 'PUBLISHED')
  if (guideVersion) list = list.filter((item) => item.guideVersion === guideVersion)
  if (keyword) {
    list = list.filter((item) => [item.title, item.problem, item.resolution, ...(item.tags || [])]
      .some((text) => String(text || '').toLowerCase().includes(keyword)))
  }
  list = [...list].sort((a, b) => String(b.updatedAt || '').localeCompare(String(a.updatedAt || '')))
  return ok({ records: list.slice((page - 1) * size, page * size), total: list.length, page, size })
}
function referenceFaqDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const id = (path || {}).faqId || (ctx.params || {}).faqId
  const found = faqRowsOf(ctx).find((item) => item.faqId === id)
  if (!found || (found.status !== 'PUBLISHED' && r.session.identity !== 'ADMIN')) {
    return fail('文档不存在或未发布')
  }
  return ok(found)
}
function referenceFaqPayload(ctx) {
  const body = ctx.body || {}
  const title = String(body.title || '').trim()
  const problem = String(body.problem || '').trim()
  const resolution = String(body.resolution || '').trim()
  if (!title) return { error: '请填写文档标题' }
  if (!problem) return { error: '请填写遇到的问题或分歧' }
  if (!resolution) return { error: '请填写处理办法或结论' }
  const guideVersion = String(body.guideVersion || '').trim()
  if (guideVersion && !findGuideVersion(ctx.db, guideVersion)) return { error: '关联的指南版本不存在' }
  const status = String(body.status || 'PUBLISHED').trim().toUpperCase()
  if (!['DRAFT', 'PUBLISHED'].includes(status)) return { error: '文档状态只能是草稿或已发布' }
  return {
    value: {
      title,
      guideVersion: guideVersion || null,
      problem,
      resolution,
      tags: Array.isArray(body.tags) ? body.tags.map((x) => String(x).trim()).filter(Boolean) : [],
      status
    }
  }
}
function referenceFaqCreate(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  if (r.session.identity !== 'ADMIN') return fail('仅管理员可维护疑难问题文档')
  const parsed = referenceFaqPayload(ctx)
  if (parsed.error) return fail(parsed.error)
  const time = faqNow()
  const doc = {
    faqId: 'faq-' + Date.now().toString(36) + '-' + (faqRowsOf(ctx).length + 1),
    ...parsed.value,
    authorName: r.session.name,
    updatedByName: r.session.name,
    createdAt: time,
    updatedAt: time
  }
  faqRowsOf(ctx).push(doc)
  return ok(doc)
}
function referenceFaqUpdate(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  if (r.session.identity !== 'ADMIN') return fail('仅管理员可维护疑难问题文档')
  const id = (path || {}).faqId || (ctx.params || {}).faqId
  const found = faqRowsOf(ctx).find((item) => item.faqId === id)
  if (!found) return fail('文档不存在或已被删除')
  const parsed = referenceFaqPayload(ctx)
  if (parsed.error) return fail(parsed.error)
  Object.assign(found, parsed.value, { updatedByName: r.session.name, updatedAt: faqNow() })
  return ok(found)
}
function referenceFaqDelete(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  if (r.session.identity !== 'ADMIN') return fail('仅管理员可维护疑难问题文档')
  const id = (path || {}).faqId || (ctx.params || {}).faqId
  const index = faqRowsOf(ctx).findIndex((item) => item.faqId === id)
  if (index < 0) return fail('文档不存在或已被删除')
  faqRowsOf(ctx).splice(index, 1)
  return ok(null)
}

function uploadDocument(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { fileId, title, type, caseNo, content } = ctx.body || {}
  const id = 'D' + (ctx.db.documents.length + 1)
  const storedText = (fileId && ctx.db.uploadedDocTexts && ctx.db.uploadedDocTexts[fileId]) || ''
  const resolvedText = String(content || storedText || '')
  const doc = {
    id,
    taskId: '',
    title: title || '未命名文书',
    caseNo: caseNo || '',
    type: type || '原始判决书',
    content: resolvedText,
    reasonText: resolvedText,
    system: r.session.system || 'ANNOTATION'
  }
  ctx.db.documents.push(doc)
  return ok({ documentId: id, title: doc.title, caseNo: doc.caseNo, type: doc.type, reasonText: doc.reasonText, caseInfo: null, duplicated: false })
}

function createTask(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const {
    name, description, deadline, guideVersion, documentId, documentIds,
    annotatorIds, arbiterId, draft, workflow
  } = ctx.body || {}
  const wf = normalizeWorkflow(workflow)
  const min = minAnnotators(wf)
  if (!annotatorIds || annotatorIds.length < min) return fail(`至少需要${min}名标注员`)
  if (!arbiterId) return fail('请选择一名仲裁员')
  if (!deadline) return fail('缺少：截止时间')
  const documentList = [...new Set(
    (Array.isArray(documentIds) && documentIds.length ? documentIds : (documentId ? [documentId] : []))
      .filter(Boolean)
  )]
  if (!documentList.length) return fail('缺少：文书')
  if (documentList.length > 1) return fail('每个标注任务只能选择 1 份文书')
  const deadlineTs = new Date(String(deadline).replace(' ', 'T')).getTime()
  if (!Number.isNaN(deadlineTs) && deadlineTs <= Date.now()) return fail('截止时间不能早于当前时间')
  const id = 'T' + (ctx.db.tasks.length + 1)
  const wfStatus = draft ? 'DRAFT' : (wf.cuttingRequired ? 'PUBLISHED' : 'CUTTING_CONFIRMED')
  ctx.db.tasks.push({
    id, name: name || '未命名任务', description: description || '', guide: guideVersion || '',
    documentId: documentList[0],
    documentIds: documentList,
    annotators: annotatorIds.map((x) => nameOf(ctx.db, x)),
    annotatorIds, arbiter: nameOf(ctx.db, arbiterId), arbiterId,
    managerId: r.session.accountId, due: deadline,
    status: wfStatus, teaching: r.session.system === 'TEACHING',
    system: r.session.system || 'ANNOTATION',
    workflow: wf,
    roundSequences: wf.cuttingRequired ? { CUTTING: 1 } : { STRUCTURED: 1 },
    publishedAt: draft ? '' : now()
  })
  // 与后端一致：任务创建后文书归属该任务，多文书各自开启轮次。
  for (const docId of documentList) {
    const doc = (ctx.db.documents || []).find((item) => item.id === docId)
    if (doc) doc.taskId = id
  }
  return ok({ taskId: id }, actionsFor('TASK_MANAGER', wfStatus))
}

function publishTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  if (t.managerId !== r.session.accountId) return fail('只有任务发布者可以发布任务')
  if (t.status === 'CONFIRMED') return fail('任务已确认，不能发布')
  if (!['DRAFT', 'WITHDRAWN'].includes(t.status)) return fail('当前状态不能发布')
  // 撤回后重新发布会开启新轮：旧提交只读，序号在对应轮次上递增。
  if (t.status === 'WITHDRAWN') {
    bumpRoundSequence(t, roundTypeForTask(ctx.db, t))
  }
  t.status = workflowOf(t).cuttingRequired ? 'PUBLISHED' : 'CUTTING_CONFIRMED'
  if (!t.publishedAt) t.publishedAt = now()
  delete t.reopenRoundType
  return ok(null, actionsFor('TASK_MANAGER', t.status))
}

function withdrawTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  if (t.managerId !== r.session.accountId) return fail('只有任务发布者可以撤回任务')
  if (t.status === 'CONFIRMED') return fail('任务已确认，不能撤回')
  if (t.status !== 'PUBLISHED') return fail('当前状态不能撤回')
  const { reason } = ctx.body || {}
  t.status = 'WITHDRAWN'
  t.withdrawReason = reason || ''
  return ok(null, actionsFor('TASK_MANAGER', 'WITHDRAWN'))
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
  const round = currentRoundOf(ctx.db, t)
  return ok({
    due: p.due,
    submitted: p.submitted,
    unsubmitted: p.unsubmitted,
    conflictCount: p.conflictCount,
    confirmedCount: p.confirmedCount,
    adjudicatedConflicts: p.adjudicatedConflicts,
    pendingConflicts: p.pendingConflicts,
    annotatorCount: p.annotatorCount,
    documentCount: p.documentCount,
    submissionCount: p.submissionCount,
    confirmedDocumentCount: p.confirmedDocumentCount,
    currentRoundType: round.type,
    currentRoundSequence: round.sequence,
    currentRoundId: round.roundId,
    documents: p.documents.map((item) => ({
      id: item.id,
      title: item.title || item.id,
      caseNo: item.caseNo || ''
    })),
    status: t.status,
    annotators: p.annotatorIds.map((id) => {
      const submittedAt = p.submittedMap[id] || ''
      return {
        id,
        name: nameOf(ctx.db, id),
        submittedAt,
        status: submittedAt ? '已提交' : '未提交'
      }
    })
  }, actionsFor(identity, t.status))
}

function taskDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  const identity = r.session.identity
  const accountId = r.session.accountId
  const canView = identity === 'ADMIN'
    || (identity === 'TASK_MANAGER' && t.managerId === accountId)
    || (identity === 'ANNOTATOR' && (t.annotatorIds || []).includes(accountId))
    || (identity === 'ARBITER' && t.arbiterId === accountId)
  if (!canView) return fail('无权查看该任务')
  const docs = taskDocumentsOf(ctx.db, t)
  const round = currentRoundOf(ctx.db, t)
  return ok({
    id: t.id,
    name: t.name,
    description: t.description || '',
    deadline: t.due || '',
    guideVersion: t.guide || '',
    documentId: docs[0] ? docs[0].id : (t.documentId || ''),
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
    currentRoundType: round.type,
    currentRoundSequence: round.sequence,
    currentRoundId: round.roundId,
    publisher: nameOf(ctx.db, t.managerId),
    publishedAt: t.publishedAt || '',
    withdrawReason: t.withdrawReason || ''
  }, actionsFor(r.session.identity, t.status))
}

function updateTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const t = ctx.db.tasks.find((x) => x.id === path.id)
  if (!t) return fail('任务不存在')
  if (t.managerId !== r.session.accountId) return fail('只有任务发布者可以修改任务')
  if (t.status === 'CONFIRMED') return fail('任务已确认，不能修改')
  if (!['DRAFT', 'PUBLISHED', 'WITHDRAWN'].includes(t.status)) {
    return fail('当前状态不能修改')
  }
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
  const type = roundTypeForTask(ctx.db, t)
  t.reopenRoundType = type
  t.reopenRound = bumpRoundSequence(t, type)
  t.reopenReason = reason || ''
  t.reopenedAt = now()
  t.status = 'REOPENED'
  return ok(null, actionsFor('TASK_MANAGER', 'REOPENED'))
}

function deleteTask(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const task = ctx.db.tasks.find((t) => t.id === path.id)
  if (!task) return fail('任务不存在')
  if (task.managerId !== r.session.accountId) return fail('只有任务发布者可以删除任务')
  if (!['DRAFT', 'WITHDRAWN'].includes(task.status)) {
    return fail('只有草稿或已撤回任务可以删除')
  }
  const hasSubmissions = taskAnnotationRows(ctx.db, task.id).some((row) => row.submitted)
  if (task.status === 'WITHDRAWN' && hasSubmissions) {
    return fail('该任务已有提交记录，不能删除；可保留只读历史或重新发布')
  }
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
  const guideVersion = task.guide || ''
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

  const guideVersionAvailable = !!(guideVersion && findGuideVersion(ctx.db, guideVersion))
  const guideVersionMatch = guideVersionAvailable
  if (!guideVersion) warnings.push('缺少指南版本')
  else if (!guideVersionAvailable) {
    warnings.push('本系统尚未导入指南版本 ' + guideVersion + '，请先导入该版本再导入此任务')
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
    guide: guideVersion || '',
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
    guideVersionAvailable,
    preview: {
      taskName,
      taskId,
      guideVersion,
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
    if (type === 'DOCUMENT' && (ext === 'txt' || ext === 'md') && file && typeof file.text === 'function') {
      try {
        const textContent = String(await file.text() || '').replace(/\r\n/g, '\n').replace(/\r/g, '\n').trim()
        if (textContent) {
          ctx.db.uploadedDocTexts = ctx.db.uploadedDocTexts || {}
          ctx.db.uploadedDocTexts[fileId] = textContent
        }
      } catch (e) { /* 读取失败时按无文本占位处理 */ }
    }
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
// 与真实后端一致：未登录返回 401，已登录才进入文件查找。
function fileDownload(ctx, path) {
  const auth = requireSession(ctx)
  if (auth.fail) {
    return {
      __mockRaw: true,
      status: 401,
      headers: { 'content-type': 'application/json;charset=utf-8' },
      body: new Blob([JSON.stringify({ success: false, message: auth.message, data: null })],
        { type: 'application/json;charset=utf-8' })
    }
  }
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
  const paged = pageResult(
    notis.map((item) => ({
      ...item,
      notificationId: item.notificationId || item.id,
      sentAt: item.sentAt || item.time || null
    })),
    params.page,
    params.size
  )
  return ok(paged)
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
  const body = ctx.body || {}
  const fileId = body.fileId || (ctx.params || {}).fileId || ''
  const stored = fileId ? (ctx.db.uploadedFiles || {})[fileId] : null
  const version = body.version || ''
  const parsed = guideParsedOf(ctx.db, version)
  const nonProps = Array.isArray(parsed.nonProps) ? parsed.nonProps : []
  const props = Array.isArray(parsed.props) ? parsed.props : []
  const relations = Array.isArray(parsed.relations) ? parsed.relations : []
  const diagramRules = parsed.diagramRules || { nodes: {}, edges: {}, legend: [] }
  const parsedCount = nonProps.length + props.length + relations.length
  const errors = parsedCount > 0 ? [] : ['没有解析到任何可保存的指南标签，请检查文件格式或手工补全']
  const warnings = []
  const content = { nonProps, props, relations, diagramRules }
  return ok({
    version,
    fileId: fileId || null,
    fileName: stored ? stored.name : (fileId ? '指南文件' : `指南 ${version}`),
    format: stored ? extensionOf(stored.name || '') || 'docx' : 'docx',
    nonProps,
    props,
    relations,
    diagramRules,
    content,
    parsedCount,
    warnings,
    errors,
    canSave: parsedCount > 0 && errors.length === 0
  })
}

function teacherScore(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(null)
}

// —— 裁定：专家 / 图示审查 / 最终版本 ——

// 专家收件箱：默认只看 PENDING；status=ALL/全部 才返回全部；支持 page/size。
function expertQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const params = ctx.params || {}
  const rawStatus = params.status == null ? '' : String(params.status).trim()
  let status = 'PENDING'
  if (rawStatus) {
    if (rawStatus.toUpperCase() === 'ALL' || rawStatus === '全部') {
      status = ''
    } else {
      status = rawStatus.toUpperCase()
      if (!['PENDING', 'REPLIED', 'NEED_MORE', 'UNANSWERABLE'].includes(status)) {
        return fail('问题状态不正确')
      }
    }
  }
  let qs = (ctx.db.expertQuestions || []).filter((q) => q.expertId === r.session.accountId)
  if (status) qs = qs.filter((q) => q.status === status)
  qs.sort((a, b) => String(b.askedAt || b.submittedAt || '').localeCompare(String(a.askedAt || a.submittedAt || '')))
  const paged = pageResult(qs, params.page, params.size)
  return ok({
    records: paged.records.map((q) => expertQuestionView(q, ctx.db)),
    total: paged.total,
    page: paged.page,
    size: paged.size
  })
}

// 仲裁员按任务查看本任务全部专家问题与回复（对齐后端 taskExpertQuestions，返回数组）。
function taskExpertQuestions(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const params = ctx.params || {}
  const taskId = params.taskId || (ctx.query || {}).taskId
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  const status = params.status ? String(params.status).toUpperCase() : ''
  let qs = (ctx.db.expertQuestions || []).filter((q) => q.taskId === taskId)
  if (status) qs = qs.filter((q) => q.status === status)
  qs.sort((a, b) => String(b.askedAt || b.submittedAt || '').localeCompare(String(a.askedAt || a.submittedAt || '')))
  return ok(qs.map((q) => expertQuestionView(q, ctx.db)))
}

function expertQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const {
    taskId, documentId, conflictId, guideClause, conflictLabel, annotatorResults,
    expertId, note, round, conflictStart, conflictEnd, conflictText
  } = ctx.body || {}
  if (!expertId) return fail('请选择领域专家')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  if (!isTaskArbiter(task, r.session.accountId)) return fail('只有本任务仲裁员可以裁定')
  if (task.status === 'CONFIRMED') return fail('任务已确认，当前为只读状态，不能提交领域专家')
  if (!conflictId) return fail('缺少冲突编号')
  if (!String(guideClause || '').trim() && !String(conflictLabel || '').trim()) {
    return fail('请填写指南条款或冲突标签后再提交领域专家')
  }
  const docId = documentId || (taskDocumentsOf(ctx.db, task)[0] || {}).id || task.documentId || ''
  if (!taskDocumentsOf(ctx.db, task).some((doc) => doc.id === docId)) {
    return fail('该文书不属于当前任务')
  }
  ctx.db.expertQuestions = ctx.db.expertQuestions || []
  const roundId = round ? `${task.id}-${String(round).toUpperCase()}` : currentRoundOf(ctx.db, task).roundId
  // 幂等：同一轮次、同一冲突已有 PENDING 时复用原问题，重复点击不新增行。
  const pending = ctx.db.expertQuestions.find((q) =>
    q.taskId === task.id && q.conflictId === conflictId && q.status === 'PENDING'
    && (!q.roundId || q.roundId === roundId))
  if (pending) {
    return okWith('该冲突已有待回复的专家问题', { questionId: pending.id }, ['查看待回复问题'])
  }
  const id = 'q' + ((ctx.db.expertQuestions || []).length + 1) + Date.now().toString().slice(-4)
  const doc = (ctx.db.documents || []).find((item) => item.id === docId)
  ctx.db.expertQuestions.push({
    id,
    taskId,
    documentId: docId,
    conflictId: conflictId || '',
    roundId,
    expertId,
    guideClause: guideClause || '',
    conflictLabel: conflictLabel || '',
    annotatorResults: annotatorResults || '',
    note: note || '',
    content: [conflictLabel, guideClause, annotatorResults].filter(Boolean).join('；'),
    conflictStart: conflictStart == null ? null : Number(conflictStart),
    conflictEnd: conflictEnd == null ? null : Number(conflictEnd),
    conflictText: conflictText || '',
    taskNameSnapshot: task.name || '',
    documentTitleSnapshot: doc ? doc.title : docId,
    status: 'PENDING',
    submittedAt: now(),
    askedAt: now(),
    repliedAt: null,
    replyId: null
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
  q.replyId = 'r' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6)
  // 回复后通知提问任务的仲裁员；通知文案带任务、文书与原文区间，页面上可直接定位。
  const task = (ctx.db.tasks || []).find((item) => item.id === q.taskId)
  const doc = (ctx.db.documents || []).find((item) => item.id === q.documentId)
  const [start, end] = expertQuestionRange(ctx.db, q)
  const rangeText = start != null && end != null ? `区间 [${start}, ${end}) ` : ''
  const content = `领域专家已回复任务《${task ? task.name : q.taskId}》文书《${doc ? doc.title : q.documentId}》`
    + `${rangeText}的冲突 ${q.conflictId}（问题 ${q.id}，回复 ${q.replyId}）：${q.replyContent}`
  if (task && task.arbiterId) pushNotification(ctx, task.arbiterId, content, 'EXPERT_REPLY')
  return ok(q.replyId, ['查看待回复问题'])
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

function diagramReviews(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = { ...(ctx.query || {}), ...(ctx.params || {}) }
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  const accountId = r.session.accountId
  const identity = r.session.identity
  const allowed = (identity === 'ARBITER' && isTaskArbiter(task, accountId))
    || (identity === 'ANNOTATOR' && isTaskAnnotator(task, accountId))
    || (identity === 'TASK_MANAGER' && (!task.managerId || task.managerId === accountId || task.publisherId === accountId))
    || identity === 'ADMIN'
  if (!allowed) return fail('无权查看该任务的图示审查')
  const docId = documentId || task.documentId || ''
  const key = taskId + ':' + docId
  const raw = (ctx.db.diagramReviews || {})[key]
  const records = Array.isArray(raw) ? raw : (raw ? [raw] : [])
  return ok({ records })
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
    return fail('请先完成标注并处理标注冲突')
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
    fv.guideVersion = task.guide || ''
    fv.confirmedBy = r.session.name
    fv.confirmedAt = confirmedAt
    fv.status = 'CONFIRMED'
  })
  task.status = 'CONFIRMED'
  return ok(null)
}

function finalResult(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { taskId, documentId } = { ...(ctx.query || {}), ...(ctx.params || {}) }
  if (!taskId || !documentId) return fail('任务或文书不能为空')
  const task = ctx.db.tasks.find((t) => t.id === taskId)
  if (!task) return fail('任务不存在')
  const identity = r.session.identity
  const accountId = r.session.accountId
  const involved = (identity === 'ARBITER' && isTaskArbiter(task, accountId))
    || (identity === 'ANNOTATOR' && isTaskAnnotator(task, accountId))
    || (identity === 'TASK_MANAGER' && task.managerId === accountId)
    || identity === 'ADMIN'
  if (!involved) return fail('当前数据不能查看最终结果')
  const doc = taskDocumentsOf(ctx.db, task).find((d) => d.id === documentId)
  if (!doc) return fail('文书不属于当前任务')

  const baseRow = taskAnnotationRows(ctx.db, taskId)
    .find((row) => row.documentId === documentId && row.submitted)
  const data = mockDiagramOf(ctx.db, documentId, baseRow)
  const roundType = roundTypeForTask(ctx.db, task)
  const savedDiagram = (ctx.db.arbiterDiagrams || {})[`${taskId}:${documentId}:${roundType}`]
  const rawSegments = Array.isArray(data.segments) ? data.segments : []
  const relations = Array.isArray(data.relations) ? data.relations : []
  const diagram = Array.isArray(savedDiagram) && savedDiagram.length
    ? JSON.parse(JSON.stringify(savedDiagram))
    : (Array.isArray(data.diagram) ? data.diagram : [])

  const fullText = docTextOf(ctx.db, documentId) || rawSegments.map((s) => s.text || '').join('')
  let cursor = 0
  const segments = rawSegments.map((s, idx) => {
    const text = String(s.text || '')
    let start = Number.isFinite(Number(s.start)) ? Number(s.start) : fullText.indexOf(text, cursor)
    if (start < 0) start = cursor
    const end = Number.isFinite(Number(s.end)) ? Number(s.end) : (start + text.length)
    cursor = Math.max(cursor, end)
    const type = String(s.type || '')
    const nonPropCodes = ['IS', 'AS', 'SS', 'JG', 'JD', 'Non-O']
    return {
      id: s.id || `P${idx + 1}`,
      elementId: s.elementId || `e${idx + 1}`,
      text,
      type,
      subtype: s.subtype || null,
      proposition: type ? !nonPropCodes.includes(type) : true,
      difficultQuestion: s.difficultQuestion || null,
      start,
      end,
      reason: s.reason || null
    }
  })

  const firstDg = diagram[0] || {}
  const fv = finalVersionOf(ctx.db, taskId, documentId, 'FINAL')
  return ok({
    taskId: task.id,
    taskName: task.name,
    status: (fv && fv.status) || task.status,
    guideVersion: (fv && fv.guideVersion) || task.guide || 'v1.2',
    documentId,
    documentTitle: doc.title || documentId,
    caseNo: doc.caseNo || '',
    documentText: fullText,
    confirmedBy: (fv && fv.confirmedBy) || null,
    confirmedAt: (fv && fv.confirmedAt) || null,
    finalVersionReady: !!fv,
    elementCount: segments.length,
    relationCount: relations.length,
    diagramNodeCount: Array.isArray(firstDg.nodes) ? firstDg.nodes.length : 0,
    diagramRelationCount: Array.isArray(firstDg.relNodes) ? firstDg.relNodes.length : 0,
    segments,
    relations,
    diagram
  })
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
  fv.guideVersion = task.guide || ''
  fv.confirmedBy = r.session.name
  fv.confirmedAt = confirmedAt
  fv.status = 'CONFIRMED'
  task.status = 'CONFIRMED'
  return ok(null)
}

// —— 通用分页（单页上限 100，与 PageResult.normalizeSize 一致）——
function page(list, pageNum = 1, size = 20) {
  return pageResult(list, pageNum, size)
}

// —— 管理后台 ——
function adminApplications(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const status = ctx.params.status || 'PENDING'
  const rows = ctx.db.applications
    .filter((a) => status === 'ALL' || a.status === status)
    .map((a) => ({
      id: a.id,
      applicationId: a.id,
      account: a.account,
      name: a.name,
      unit: a.unit,
      system: a.system,
      systemName: SYSTEMS[a.system] || a.system,
      identity: a.identity,
      identityName: IDENTITIES[a.identity] || a.identity,
      studentNo: a.studentNo || '',
      teacherNo: a.teacherNo || '',
      note: a.note || '',
      reason: a.note || '',
      submittedAt: a.submittedAt,
      appliedAt: a.submittedAt,
      status: a.status,
      loginUrl: '/login'
    }))
  return ok(page(rows, ctx.params.page, ctx.params.size))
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
  if (action === 'RETURN' && !reviewNote) return fail('请填写退回补充原因')
  let receiverId = null
  let provisioned = null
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
    // 临时密码只在审批响应返回一次，账号列表/查询均不包含密码。
    const password = temporaryPassword()
    ctx.db.accounts.push({ id, account: login, password, name: app.name, unit: app.unit, status: 'ENABLED', roles })
    receiverId = id
    app.status = 'APPROVED'
    provisioned = { accountId: id, account: login, temporaryPassword: password, mustChangePassword: true }
  } else {
    const existing = ctx.db.accounts.find((a) => a.account === app.account)
    receiverId = existing ? existing.id : null
    app.status = action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  }
  app.note = reviewNote
  pushNotification(ctx, receiverId,
    '您的账号申请处理结果：' + applicationStatusLabel(app.status) + (reviewNote ? '，说明：' + reviewNote : ''),
    'APPROVAL_RESULT')
  return ok(provisioned, ['查看申请列表'])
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
    .map((a) => ({
      id: a.id,
      accountId: a.id,
      account: a.account,
      name: a.name,
      unit: a.unit,
      status: a.status,
      roles: a.roles
    }))
  // 管理员账号列表不包含密码；默认每页 10 条，仍受单页 100 条上限约束。
  return ok(page(rows, ctx.params.page, ctx.params.size || 10))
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
function guideReferenceCount(db, version) {
  const match = (value) => value === version
  return (db.tasks || []).filter((row) => match(row.guide || row.guideVersion)).length
    + (db.materials || []).filter((row) => match(row.guideVersion)).length
    + (db.exercises || []).filter((row) => match(row.guideVersion)).length
    + (db.questions || []).filter((row) => match(row.guideVersion)).length
}
function adminGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const versions = guideVersionsOf(ctx.db).map((version) => {
    const parsed = guideParsedOf(ctx.db, version.version)
    return {
      ...version,
      nonPropCount: (parsed.nonProps || []).length,
      propCount: (parsed.props || []).length,
      relationCount: (parsed.relations || []).length,
      referenceCount: guideReferenceCount(ctx.db, version.version)
    }
  })
  return ok({ versions, list: versions })
}
function adminGuideDetail(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (path || {}).version || (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  return ok({
    ...found,
    fileId: found.fileId || null,
    fileName: found.fileName || null,
    ...guideParsedOf(ctx.db, version)
  })
}
function adminDeleteGuide(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const version = (path || {}).version || (ctx.params || {}).version
  const found = findGuideVersion(ctx.db, version)
  if (!found) return fail('指南版本不存在')
  const references = guideReferenceCount(ctx.db, version)
  if (references > 0) return fail('该指南版本已被 ' + references + ' 个任务/材料/练习/题目引用，不能删除')
  ctx.db.guide.versions = (ctx.db.guide.versions || []).filter((item) => item.version !== version)
  if (ctx.db.guide.parsedByVersion) delete ctx.db.guide.parsedByVersion[version]
  if (ctx.db.guide.version === version) {
    const next = ctx.db.guide.versions[0]
    ctx.db.guide.version = next ? next.version : ''
  }
  return ok(null, ['查看指南版本列表'])
}
function guideContentErrors(content) {
  const errors = []
  if (!content) return ['请上传指南文件或提供解析后的标签内容']
  const nonProps = Array.isArray(content.nonProps) ? content.nonProps : []
  const props = Array.isArray(content.props) ? content.props : []
  const relations = Array.isArray(content.relations) ? content.relations : []
  if (!nonProps.length && !props.length && !relations.length) {
    return ['没有可保存的指南标签，请先解析文件或手工填写']
  }
  if (!nonProps.length) errors.push('指南缺少非命题要素')
  if (!props.length) errors.push('指南缺少命题要素')
  if (!relations.length) errors.push('指南缺少关系类型')
  const codes = [...nonProps, ...props].map((item) => item && item.code).filter(Boolean)
  if (new Set(codes).size !== codes.length) errors.push('指南标签代码不能重复')
  return errors
}
function adminImportGuide(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { version, scope, content } = ctx.body || {}
  if (!version) return fail('版本号不能为空')
  if (!scope) return fail('适用范围不能为空')
  if (guideVersionsOf(ctx.db).some((v) => v.version === version)) return fail('版本号已存在')
  const contentErrors = guideContentErrors(content)
  if (contentErrors.length) return fail(contentErrors.join('；'))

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
  return ok({ version, warnings: [] }, ['查看指南版本列表'])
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
      pendingConflicts: p.pendingConflicts,
      avgScore: null,
      averageScore: null
    }
  })
  const conflictCount = tasks.reduce((sum, t) => sum + t.conflictCount, 0)
  const pendingConflictCount = tasks.reduce((sum, t) => sum + (t.pendingConflicts || 0), 0)
  return ok({
    taskCount: tasks.length,
    totalTasks: tasks.length,
    conflictCount,
    totalConflicts: conflictCount,
    pendingConflictCount,
    tasks: pageResult(tasks, ctx.params.page, ctx.params.size).records
  })
}

// —— 教师 ——
function pointView(point) {
  return { ...point, pointId: point.id, id: point.id }
}

function materialView(material, db) {
  const pointIds = (material.pointIds || material.points || []).slice()
  const status = materialStatusOf(material.status)
  const info = fileInfoOf(db, material.fileId)
  return {
    ...material,
    id: material.id,
    materialId: material.materialId || material.id,
    pointIds,
    points: pointIds,
    content: material.content || '',
    fileId: material.fileId || '',
    fileName: material.fileName || info.fileName || null,
    fileFormat: material.fileFormat || info.fileFormat || null,
    status: material.status,
    statusCode: status.code,
    statusLabel: status.label,
    publishedAt: material.publishedAt || null,
    createdAt: material.createdAt || material.publishedAt || null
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
  const status = exerciseStatusOf(exercise.status, exercise.deadline)
  return {
    ...exercise,
    id: exercise.id,
    exerciseId: exercise.exerciseId || exercise.id,
    allowRedo: !!exercise.allowRedo,
    statusCode: status.code,
    statusLabel: status.label,
    answersPublished: !!exercise.answersPublished,
    mode: exercise.mode || 'HOMEWORK',
    aiReviewEnabled: exercise.aiReviewEnabled !== false,
    aiReviewTiming: exercise.aiReviewTiming || 'AFTER_SUBMIT',
    publishedAt: exercise.publishedAt || null,
    createdAt: exercise.createdAt || exercise.publishedAt || null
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

function questionUsageInfo(db, questionId) {
  const used = (db.exercises || []).filter((exercise) =>
    Array.isArray(exercise.questionIds) && exercise.questionIds.includes(questionId))
  const exerciseIds = used.map((item) => item.id)
  const exerciseNames = used.map((item) => item.name)
  const message = used.length
    ? `该题目已被 ${used.length} 个练习任务使用${exerciseNames.length ? '（' + exerciseNames.join('、') + '）' : ''}`
    : '该题目暂未被任何练习任务使用'
  return { questionId, usageCount: used.length, exerciseIds, exerciseNames, message }
}

function teacherQuestionUsage(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const questionId = (ctx.params || {}).questionId || (ctx.query || {}).questionId
  if (!questionId) return fail('题目标识不能为空')
  const question = ctx.db.questions.find((q) => q.id === questionId || q.questionId === questionId)
  if (!question) return fail('题目不存在')
  return ok(questionUsageInfo(ctx.db, question.questionId || question.id))
}

function teacherDeleteQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id } = ctx.body || {}
  if (!id) return fail('题目不存在')
  const question = ctx.db.questions.find((q) => q.id === id || q.questionId === id)
  if (!question) return fail('题目不存在')
  if (question.teacherId !== r.session.accountId) return fail('无权删除该题目')
  const usage = questionUsageInfo(ctx.db, question.questionId || question.id)
  question.status = 'DELETED'
  question.deletedAt = now()
  return ok(usage, ['查看题目列表'])
}
function teacherSaveQuestion(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, type, stem, documentId, guideVersion, difficulty, pointIds, options, answer, standard, classId } = ctx.body || {}
  const filled = (options || []).map((option) => String(option == null ? '' : option).trim()).filter(Boolean)
  if (['单选', '多选'].includes(type) && filled.length < 2) return fail('单选、多选题至少需要两个选项')
  if (['单选', '多选', '判断'].includes(type) && !String(answer == null ? '' : answer).trim()) return fail('请填写正确答案')
  const old = id ? ctx.db.questions.find((x) => x.id === id) : null
  const questionId = id || ('q' + (ctx.db.questions.length + 1))
  const resolvedPointIds = Array.isArray(pointIds) ? pointIds : []
  const resolvedStandard = standard && typeof standard === 'object' ? standard : (old && old.standard ? old.standard : undefined)
  const resolvedStandardJson = resolvedStandard && Object.keys(resolvedStandard).length
    ? JSON.stringify(resolvedStandard)
    : (old ? old.standardJson : undefined)
  const resolvedDocumentId = documentId !== undefined ? (documentId || null) : (old ? old.documentId : null)
  const q = {
    ...(old || {}),
    id: questionId,
    questionId,
    classId: classId || (old && old.classId) || (teacherClassesOf(ctx.db, r.session.accountId)[0] || {}).id || 'c1',
    teacherId: r.session.accountId,
    type,
    stem,
    documentId: resolvedDocumentId,
    guideVersion: guideVersion || (old && old.guideVersion) || '',
    difficulty,
    pointIds: resolvedPointIds,
    points: resolvedPointIds,
    options: filled,
    answer,
    standard: resolvedStandard,
    standardJson: resolvedStandardJson,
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
function normalizeMockMode(value) {
  const mode = String(value == null ? 'HOMEWORK' : value).trim().toUpperCase()
  return ['EXAM', 'HOMEWORK', 'FREE_PRACTICE'].includes(mode) ? mode : 'HOMEWORK'
}
function normalizeMockReviewTiming(value, mode) {
  const fallback = mode === 'FREE_PRACTICE' ? 'ALWAYS' : (mode === 'EXAM' ? 'AFTER_PUBLISH' : 'AFTER_SUBMIT')
  const timing = String(value == null ? fallback : value).trim().toUpperCase()
  return ['ALWAYS', 'AFTER_SUBMIT', 'AFTER_PUBLISH'].includes(timing) ? timing : fallback
}
function teacherSaveExercise(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { id, name, description, deadline, allowRedo, guideVersion, classId, questionIds, publish, mode, aiReviewEnabled, aiReviewTiming } = ctx.body || {}
  const published = publish !== false
  const current = id ? ctx.db.exercises.find((x) => x.id === id) : null
  const exerciseId = id || ('e' + (ctx.db.exercises.length + 1))
  const resolvedMode = normalizeMockMode(mode !== undefined ? mode : (current ? current.mode : 'HOMEWORK'))
  const resolvedAiEnabled = aiReviewEnabled !== undefined
    ? !!aiReviewEnabled
    : (current && current.aiReviewEnabled !== undefined ? !!current.aiReviewEnabled : resolvedMode !== 'EXAM')
  const resolvedAiTiming = normalizeMockReviewTiming(
    aiReviewTiming !== undefined ? aiReviewTiming : (current ? current.aiReviewTiming : undefined),
    resolvedMode
  )
  const e = {
    ...(current || {}),
    id: exerciseId,
    exerciseId,
    teacherId: r.session.accountId,
    name, description, deadline,
    allowRedo: allowRedo === undefined ? (current ? !!current.allowRedo : true) : !!allowRedo,
    guideVersion, classId,
    questionIds: Array.isArray(questionIds) ? questionIds : ((current && current.questionIds) || []),
    mode: resolvedMode,
    aiReviewEnabled: resolvedAiEnabled,
    aiReviewTiming: resolvedAiTiming,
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
  return ok(null, ['查看练习列表'])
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
      const allAnswers = (ctx.db.answers || [])
        .filter((a) => a.studentId === studentId && exerciseIds.includes(a.exerciseId || ''))
        .sort((a, b) => String(a.submittedAt || '').localeCompare(String(b.submittedAt || '')))
      // 班级学习统计只看已提交（含已批改）的作答，草稿不计入。
      const answers = allAnswers.filter((a) => !isDraftAnswer(a.status))
      const numericScores = answers
        .map((a) => scoreOrNull(a.score, a.status))
        .filter((value) => value != null)
      const exercisesCompleted = new Set(answers.map((a) => a.exerciseId)).size
      let materialCompleted = 0
      let materialSeconds = 0
      for (const material of materials) {
        const reading = readings[studentId + ':' + material.id]
        if (!reading) continue
        materialCompleted += 1
        materialSeconds += Math.max(0, Number(reading.durationSeconds) || 0)
      }
      let answerSeconds = 0
      for (const answer of answers) {
        answerSeconds += Math.max(0, Number(answer.timing && answer.timing.durationSeconds) || 0)
      }
      // 薄弱知识点按“知识点最好成绩 < 阈值”统计，返回名称与 pointId，便于页面筛选。
      const bestByPoint = new Map()
      answers.forEach((answer) => {
        (answer.items || []).forEach((item) => {
          const score = scoreOrNull(item.score, answer.status)
          if (score == null) return
          const q = (ctx.db.questions || []).find((x) => x.id === item.questionId || x.questionId === item.questionId)
          for (const id of ((q && (q.pointIds || q.points)) || [])) {
            if (pointId && pointId !== id) continue
            const current = bestByPoint.get(id)
            if (current == null || score > current) bestByPoint.set(id, score)
          }
        })
      })
      const weakPointDetails = [...bestByPoint.entries()]
        .filter(([, best]) => best < threshold)
        .map(([id, best]) => ({ pointId: id, pointName: pointName(id), bestScore: best }))
        .sort((left, right) => left.bestScore - right.bestScore)
      const pending = answers.some((answer) => answerStatusOf(answer.status).code === 'PENDING_REVIEW')
      const completion = !answers.length ? '未开始'
        : (pending ? '待批改' : (answers.some((answer) => answerStatusOf(answer.status).code === 'GRADED') ? '已批改' : '已提交'))
      const averageScore = numericScores.length
        ? Math.round((numericScores.reduce((sum, value) => sum + value, 0) / numericScores.length) * 10) / 10
        : null
      return {
        id: studentId,
        studentId,
        name: account.name,
        practiceCount: answers.length,
        bestScore: numericScores.length ? Math.max(...numericScores) : null,
        recentScore: numericScores.length ? numericScores[numericScores.length - 1] : null,
        completion,
        weakPoints: weakPointDetails.map((item) => item.pointName),
        weakPointDetails,
        materialsCompleted: materialCompleted,
        materialsTotal: materials.length,
        exercisesCompleted,
        exercisesTotal: exercises.length,
        submittedCount: answers.length,
        averageScore,
        answerDurationSeconds: answerSeconds,
        materialDurationSeconds: materialSeconds,
        totalLearningSeconds: answerSeconds + materialSeconds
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
  const params = ctx.params || {}
  const classId = params.classId || (teacherClassesOf(ctx.db, r.session.accountId)[0] || {}).classId || ''
  const threshold = Number((ctx.db.teacherThresholds || {})[classId] || 60)
  const pointName = (id) => {
    const point = (ctx.db.knowledgePoints || []).find((k) => k.id === id)
    return point ? point.name : id
  }
  const classExerciseIds = (ctx.db.exercises || [])
    .filter((exercise) => !classId || exercise.classId === classId)
    .map((exercise) => exercise.id)
  const answers = (ctx.db.answers || []).filter((answer) => classExerciseIds.includes(answer.exerciseId))
  const bestByPoint = new Map()
  for (const answer of answers) {
    for (const item of (answer.items || [])) {
      const score = scoreOrNull(item.score, answer.status)
      if (score == null) continue
      const question = (ctx.db.questions || []).find((q) => q.id === item.questionId || q.questionId === item.questionId)
      for (const id of ((question && (question.pointIds || question.points)) || [])) {
        const current = bestByPoint.get(id)
        if (current == null || score > current) bestByPoint.set(id, score)
      }
    }
  }
  const points = [...bestByPoint.entries()]
    .filter(([, best]) => best < threshold)
    .map(([pointId, bestScore]) => ({ pointId, pointName: pointName(pointId), bestScore }))
    .sort((left, right) => left.bestScore - right.bestScore)
  const questionIds = points.map((point) => point.pointId)
  const questions = (ctx.db.questions || [])
    .filter((question) => question.status !== 'DELETED')
    .filter((question) => !classId || question.classId === classId)
    .filter((question) => !questionIds.length
      || (question.pointIds || question.points || []).some((id) => questionIds.includes(id)))
  return ok({
    points,
    questions,
    threshold,
    basis: `本班各知识点最好成绩低于 ${threshold} 分即视为薄弱，按最好成绩从低到高排列，优先针对薄弱知识点出题`
  })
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
      const status = answerStatusOf(a.status)
      return {
        id: a.id,
        answerId: a.answerId || a.id,
        studentId: a.studentId,
        student: student ? student.name : a.studentId,
        exerciseId: a.exerciseId,
        exercise: exercise ? exercise.name : a.exerciseId,
        task: exercise ? exercise.name : a.exerciseId,
        submittedAt: a.submittedAt,
        score: scoreOrNull(a.score, a.status),
        status: a.status,
        statusCode: status.code,
        statusLabel: status.label,
        answerDurationSeconds: Math.max(0, Number(a.timing && a.timing.durationSeconds) || 0)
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
      const info = fileInfoOf(ctx.db, m.fileId)
      const durationSeconds = Math.max(0, Number(reading && reading.durationSeconds) || 0)
      return {
        id: m.id,
        materialId: m.materialId || m.id,
        title: m.title,
        type: m.type,
        content: m.content || '',
        guideVersion: m.guideVersion,
        // 与 MaterialView 一致：points 为知识点标识列表，pointNames 返回对应知识点名称。
        points: pointIds,
        pointNames: pointIds.map((id) => ((ctx.db.knowledgePoints || []).find((kp) => kp.id === id)?.name) || id),
        pointIds,
        fileId: m.fileId || '',
        fileName: m.fileName || info.fileName || null,
        fileFormat: m.fileFormat || info.fileFormat || null,
        classId: m.classId,
        className: cls ? cls.name : '',
        status: m.status,
        publishedAt: m.publishedAt,
        studied: !!(reading && reading.studied),
        completionStatus: reading && reading.studied ? '已学习' : '未学习',
        materialDurationSeconds: durationSeconds,
        durationSeconds,
        readAt: (reading && reading.readAt) || null,
        firstReadAt: (reading && (reading.firstReadAt || reading.readAt)) || null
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
function documentViewOf(db, documentId) {
  if (!documentId) return { documentId: null, documentTitle: null, documentText: null, documentReasonText: null }
  const doc = (db.documents || []).find((item) => item.id === documentId)
  const text = doc && (doc.content || doc.reasonText || docTextOf(db, documentId)) || docTextOf(db, documentId)
  const reasonText = doc && doc.reasonText != null
    ? doc.reasonText
    : (documentId === 'D1' && db.D1 && db.D1.reasonText ? db.D1.reasonText : null)
  return {
    documentId,
    documentTitle: doc ? (doc.title || documentId) : documentId,
    documentText: text || null,
    documentReasonText: reasonText || null
  }
}

function studentExerciseState(db, studentId, exercise) {
  const attempts = (db.answers || []).filter((a) => a.studentId === studentId && a.exerciseId === exercise.id)
  const submittedAttempts = attempts.filter((a) => !isDraftAnswer(a.status))
  const drafts = (db.studentDrafts || {})[studentId + ':' + exercise.id]
  const hasDraft = Array.isArray(drafts) && drafts.some((item) => String((item && item.content) || '').trim())
  return {
    attempts,
    attemptCount: submittedAttempts.length,
    hasSubmitted: submittedAttempts.length > 0,
    hasDraft,
    completion: completionStatusOf(attempts, hasDraft, exercise.deadline)
  }
}

function studentExercises(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const studentId = r.session.accountId
  const classIds = studentClassIds(ctx.db, studentId)
  const exercises = ctx.db.exercises
    .filter((e) => {
      const status = exerciseStatusOf(e.status, e.deadline)
      return status.code === 'PUBLISHED' || status.code === 'CLOSED'
    })
    .filter((e) => !e.classId || classIds.includes(e.classId))
    .map((e) => {
      const timing = deadlineInfo(e.deadline)
      const status = exerciseStatusOf(e.status, e.deadline)
      const state = studentExerciseState(ctx.db, studentId, e)
      return {
        id: e.id,
        exerciseId: e.exerciseId || e.id,
        name: e.name,
        deadline: e.deadline,
        allowRedo: !!e.allowRedo,
        status: e.status,
        statusCode: status.code,
        statusLabel: status.label,
        completionStatus: state.completion.label,
        completionCode: state.completion.code,
        completionLabel: state.completion.label,
        attemptCount: state.attemptCount,
        remainingSeconds: timing.remainingSeconds,
        overdue: timing.overdue,
        createdAt: e.publishedAt || '',
        description: e.description || '',
        guideVersion: e.guideVersion || '',
        mode: e.mode || 'HOMEWORK',
        aiReviewEnabled: e.aiReviewEnabled !== false,
        aiReviewTiming: e.aiReviewTiming || 'AFTER_SUBMIT'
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
  const status = exerciseStatusOf(e.status, e.deadline)
  // 与后端一致：到截止时间后，即使未单独“发布答案”，也展示标准答案。
  const showStandard = !!e.answersPublished || isDeadlineClosed(e.deadline)
  const questions = (e.questionIds || [])
    .map((qid) => ctx.db.questions.find((q) => (q.id === qid || q.questionId === qid) && q.status !== 'DELETED'))
    .filter(Boolean)
    .map((q) => ({
      questionId: q.questionId || q.id,
      type: q.type,
      stem: q.stem,
      ...documentViewOf(ctx.db, q.documentId),
      difficulty: q.difficulty,
      pointIds: q.pointIds || q.points || [],
      options: q.options || [],
      standardAnswer: showStandard ? (q.answer || q.standardJson || null) : null
    }))
  const state = studentExerciseState(ctx.db, r.session.accountId, e)
  return ok({
    id: e.id,
    exerciseId: e.exerciseId || e.id,
    name: e.name,
    deadline: e.deadline,
    allowRedo: !!e.allowRedo,
    status: e.status,
    statusCode: status.code,
    statusLabel: status.label,
    overdue: timing.overdue,
    remainingSeconds: timing.remainingSeconds,
    submitted: state.hasSubmitted,
    attemptCount: state.attemptCount,
    questions,
    description: e.description || '',
    guideVersion: e.guideVersion || '',
    answersPublished: !!e.answersPublished,
    mode: e.mode || 'HOMEWORK',
    aiReviewEnabled: e.aiReviewEnabled !== false,
    aiReviewTiming: e.aiReviewTiming || 'AFTER_SUBMIT'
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
  const showStandard = !!exercise.answersPublished || isDeadlineClosed(exercise.deadline)
  const items = submittedAnswers.map((ans) => {
    const q = (ctx.db.questions || []).find((x) => x.id === ans.questionId || x.questionId === ans.questionId)
    const graded = gradeItem(q, ans.content)
    return {
      questionId: (q && (q.questionId || q.id)) || ans.questionId,
      type: (q && q.type) || '单选',
      stem: (q && q.stem) || ans.questionId,
      answer: ans.content,
      score: graded.score,
      differences: differenceViews(graded.differences),
      standardAnswer: showStandard ? ((q && (q.answer || q.standardJson)) || null) : null,
      questionVersion: (q && q.version) || 1,
      ...documentViewOf(ctx.db, q && q.documentId)
    }
  })
  const pending = items.some((item) => item.score == null)
  const differences = items.flatMap((item) => item.differences || [])
  // 后端在自动比对无法完成时整体转为“待教师批改”，分数为 null。
  const gradable = items.filter((item) => item.score != null)
  const score = pending || !gradable.length
    ? null
    : Math.round((gradable.reduce((sum, item) => sum + Number(item.score), 0) / gradable.length) * 10) / 10
  const systemFeedback = pending
    ? '自动比对失败，待教师批改'
    : (differences.length ? `自动比对发现 ${differences.length} 项差异` : '自动比对未发现差异')
  const status = pending ? 'PENDING_REVIEW' : 'SUBMITTED'
  const statusInfo = answerStatusOf(status)
  const durationSeconds = Math.max(0, Number(body.durationSeconds) || 0)
  const id = 'a' + ((ctx.db.answers || []).length + 1)
  const answer = {
    id,
    answerId: id,
    studentId: r.session.accountId,
    exerciseId: exercise.id,
    score,
    status,
    submittedAt,
    items,
    differences,
    systemFeedback,
    teacherFeedback: null,
    timing: {
      startedAt: body.startedAt || null,
      submittedAt,
      durationSeconds,
      deadline: exercise.deadline || '',
      overdue: false
    }
  }
  ctx.db.answers.push(answer)
  // 提交后清除草稿，列表状态立即变为“已提交”。
  if (ctx.db.studentDrafts) delete ctx.db.studentDrafts[r.session.accountId + ':' + exercise.id]
  return ok({
    answerId: id,
    score,
    status,
    statusCode: statusInfo.code,
    statusLabel: statusInfo.label,
    differences,
    systemFeedback,
    items,
    answerDurationSeconds: durationSeconds,
    timing: answer.timing
  })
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
    .map((a) => {
      const status = answerStatusOf(a.status)
      return {
        answerId: a.answerId || a.id,
        exerciseId: a.exerciseId,
        submittedAt: a.submittedAt,
        score: scoreOrNull(a.score, a.status),
        status: a.status,
        statusCode: status.code,
        statusLabel: status.label,
        answerDurationSeconds: Math.max(0, Number(a.timing && a.timing.durationSeconds) || 0)
      }
    })
  return ok({ answers })
}
function normalizeDiffItem(d) {
  return differenceViews([d])[0] || null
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
  const status = answerStatusOf(a.status)
  const scored = status.code === 'GRADED' || status.code === 'SUBMITTED'
  const normalizedDiffs = differenceViews(a.differences)
  const ex = (ctx.db.exercises || []).find((e) => e.id === a.exerciseId)
  const showStandard = !!ex && (!!ex.answersPublished || isDeadlineClosed(ex.deadline))
  let rawItems = a.items || []
  if (!rawItems.length) {
    const qids = (ex && ex.questionIds) || []
    rawItems = qids.map((qid) => {
      const q = (ctx.db.questions || []).find((x) => x.id === qid || x.questionId === qid)
      return {
        questionId: qid,
        type: (q && q.type) || '单选',
        stem: (q && q.stem) || qid,
        answer: '',
        score: null,
        differences: normalizedDiffs,
        questionVersion: (q && q.version) || 1,
        question: q
      }
    })
  }
  const items = rawItems.map((item) => {
    const q = item.question
      || (ctx.db.questions || []).find((x) => x.id === item.questionId || x.questionId === item.questionId)
    return {
      questionId: item.questionId,
      type: item.type || (q && q.type) || '单选',
      stem: item.stem || (q && q.stem) || '',
      answer: item.answer,
      score: scored ? item.score : null,
      differences: differenceViews(item.differences),
      questionVersion: item.questionVersion || 0,
      standardAnswer: showStandard ? ((q && (q.answer || q.standardJson)) || null) : null,
      ...documentViewOf(ctx.db, item.documentId || (q && q.documentId))
    }
  })
  const tf = a.teacherFeedback
    ? { ...a.teacherFeedback, content: a.teacherFeedback.content || a.teacherFeedback.text || '' }
    : null
  const systemFeedback = a.systemFeedback
    || (status.code === 'PENDING_REVIEW'
      ? '自动比对失败，待教师批改'
      : (normalizedDiffs.length ? `自动比对发现 ${normalizedDiffs.length} 项差异` : '自动比对未发现差异'))
  return ok({
    answer: a,
    statusCode: status.code,
    statusLabel: status.label,
    items,
    differences: normalizedDiffs,
    systemFeedback,
    teacherFeedback: tf,
    timing: a.timing || null,
    answerDurationSeconds: Math.max(0, Number(a.timing && a.timing.durationSeconds) || 0)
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
      const pointIds = (m.pointIds || m.points || []).slice()
      const info = fileInfoOf(ctx.db, m.fileId)
      const durationSeconds = Math.max(0, Number(reading.durationSeconds) || 0)
      return {
        id: m.id,
        materialId: m.materialId || m.id,
        title: m.title,
        type: m.type,
        content: m.content || '',
        guideVersion: m.guideVersion,
        points: pointIds,
        pointIds,
        fileId: m.fileId || '',
        fileName: m.fileName || info.fileName || null,
        fileFormat: m.fileFormat || info.fileFormat || null,
        classId: m.classId,
        className: (classOf(ctx.db, m.classId) || {}).name || '',
        status: m.status,
        publishedAt: m.publishedAt || null,
        studied: true,
        completionStatus: '已学习',
        materialDurationSeconds: durationSeconds,
        durationSeconds,
        firstReadAt: reading.firstReadAt || reading.readAt,
        readAt: reading.readAt
      }
    })
    .filter(Boolean)
  const rawAnswers = (ctx.db.answers || [])
    .filter((a) => a.studentId === studentId)
    .filter((a) => !query.exerciseId || a.exerciseId === query.exerciseId)
    .filter((a) => inRange(a.submittedAt))
    .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))
  const answers = rawAnswers.map((a) => {
    const status = answerStatusOf(a.status)
    return {
      answerId: a.answerId || a.id,
      exerciseId: a.exerciseId,
      submittedAt: a.submittedAt,
      score: scoreOrNull(a.score, a.status),
      status: a.status,
      statusCode: status.code,
      statusLabel: status.label,
      answerDurationSeconds: Math.max(0, Number(a.timing && a.timing.durationSeconds) || 0)
    }
  })
  const numericScores = answers
    .map((answer) => answer.score)
    .filter((value) => value != null)
  const lastAnswerStatus = rawAnswers.length ? answerStatusOf(rawAnswers[0].status) : null
  // 无作答时不返回 0 分占位，避免页面把“没有记录”当成“0 分”。
  const stats = rawAnswers.length
    ? [{
        practiceCount: rawAnswers.length,
        bestScore: numericScores.length ? Math.max(...numericScores) : null,
        latestScore: numericScores.length ? numericScores[0] : null,
        completionStatus: lastAnswerStatus ? lastAnswerStatus.label : '已提交'
      }]
    : []
  // 按真实作答统计每个知识点的练习次数与成绩。
  const pointStats = {}
  for (const answer of rawAnswers) {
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
        const itemScore = item ? scoreOrNull(item.score, answer.status) : null
        if (itemScore != null) {
          entry.bestScore = entry.bestScore == null ? itemScore : Math.max(entry.bestScore, itemScore)
          entry.latestScore = itemScore
        }
        entry.completionStatus = answerStatusOf(answer.status).label
        pointStats[id] = entry
      }
    }
  }
  const points = Object.values(pointStats)
    .sort((left, right) => {
      if (left.bestScore == null && right.bestScore == null) return 0
      if (left.bestScore == null) return 1
      if (right.bestScore == null) return -1
      return left.bestScore - right.bestScore
    })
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
      const status = m.status || 'ACTIVE'
      return {
        accountId: m.studentId,
        account: account.account || m.studentNo || m.studentId,
        studentNo: m.studentNo || account.account || '',
        name: account.name || m.studentNo || m.studentId,
        status,
        statusLabel: memberStatusLabel(status),
        joinedAt: m.joinedAt || ''
      }
    })
  return ok({ members, studentCount: members.length }, ['查看班级账号'])
}

function teachingAdminResetPassword(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { accountId } = ctx.body || {}
  if (!accountId) return fail('账号标识不能为空')
  const account = (ctx.db.accounts || []).find((a) => a.id === accountId || a.account === accountId)
  if (!account) return fail('账号不存在')
  if (!account.roles.includes('STUDENT')) return fail('只能重置学生账号密码')
  const password = temporaryPassword()
  account.password = password
  account.passwordResetAt = now()
  return ok({
    accountId: account.id,
    account: account.account,
    temporaryPassword: password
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
  const rows = ctx.db.applications
    .filter((a) => a.system === 'TEACHING' && a.status === 'PENDING')
    .map((a) => ({
      id: a.id,
      applicationId: a.id,
      account: a.account,
      name: a.name,
      unit: a.unit,
      system: a.system,
      systemName: SYSTEMS[a.system] || a.system,
      identity: a.identity,
      identityName: IDENTITIES[a.identity] || a.identity,
      status: a.status,
      reason: a.note || '',
      note: a.note || '',
      loginUrl: '/login',
      submittedAt: a.submittedAt,
      appliedAt: a.submittedAt
    }))
  return ok(page(rows, ctx.params.page, ctx.params.size))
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
  if (action === 'RETURN' && !reviewNote) return fail('请填写退回补充原因')
  let receiverId = null
  let provisioned = null
  if (action === 'APPROVE') {
    const targetIdentity = identity || app.identity
    if (!['TEACHER', 'STUDENT'].includes(targetIdentity)) return fail('教学账号身份只能是教师或学生')
    const login = (app.account || '').trim()
    if (!login) return fail('申请缺少登录账号，无法批准')
    if (ctx.db.accounts.some((a) => a.account === login)) return fail('账号已经存在，无法批准该申请')
    const id = 'u' + Date.now()
    const password = temporaryPassword()
    ctx.db.accounts.push({
      id, account: login, password, name: app.name, unit: app.unit,
      status: 'ENABLED', roles: [targetIdentity]
    })
    receiverId = id
    app.status = 'APPROVED'
    provisioned = { accountId: id, account: login, temporaryPassword: password, mustChangePassword: true }
  } else {
    const existing = ctx.db.accounts.find((a) => a.account === app.account)
    receiverId = existing ? existing.id : null
    app.status = action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  }
  app.note = reviewNote
  pushNotification(ctx, receiverId,
    '您的教学系统账号申请处理结果：' + applicationStatusLabel(app.status) + (reviewNote ? '，说明：' + reviewNote : ''),
    'APPROVAL_RESULT')
  return ok(provisioned, ['查看教学账号'])
}

// —— 路由表 ——
// —— 个人中心 ——
function profileGet(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const acc = r.account
  return ok({
    account: acc.account,
    name: acc.name,
    unit: acc.unit,
    roles: acc.roles.map((code) => ({ code, name: IDENTITIES[code] || code })),
    systemName: r.session.systemName || '',
    identityName: r.session.identityName || ''
  })
}
function profileUpdate(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { name, unit } = ctx.body || {}
  const acc = r.account
  if (name) acc.name = name
  if (unit !== undefined) acc.unit = unit
  if (r.session) r.session.name = acc.name
  return ok({
    account: acc.account,
    name: acc.name,
    unit: acc.unit,
    roles: acc.roles.map((code) => ({ code, name: IDENTITIES[code] || code })),
    systemName: r.session.systemName || '',
    identityName: r.session.identityName || ''
  })
}
function profilePassword(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const { oldPassword, newPassword } = ctx.body || {}
  const acc = r.account
  if (acc.password !== oldPassword) return fail('原密码不正确')
  if (!newPassword || String(newPassword).length < 8) return fail('新密码至少 8 位')
  acc.password = String(newPassword)
  return ok(null)
}

// —— 单位（单元）管理 ——
function authUnits(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const list = (ctx.db.units || []).filter((u) => u.status === 'ACTIVE').map((u) => ({ unitId: u.unitId, name: u.name, code: u.code }))
  return ok(list)
}
function adminUnits(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.units || [], Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}
function adminUnitStatus(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const u = (ctx.db.units || []).find((x) => x.unitId === path.unitId)
  if (!u) return fail('单位不存在')
  const { status } = ctx.body || {}
  if (status) u.status = status
  return ok(null)
}
function adminUnitTransfer(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const u = (ctx.db.units || []).find((x) => x.unitId === path.unitId)
  if (!u) return fail('单位不存在')
  const { accountLogin } = ctx.body || {}
  const acc = ctx.db.accounts.find((a) => a.account === accountLogin)
  if (!acc) return fail('账号不存在')
  u.adminAccountId = acc.id
  u.adminName = acc.name
  u.adminLogin = acc.account
  return ok(null)
}
function adminNewUnitApplications(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.newUnitApplications || [], Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}
function adminReviewNewUnit(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const app = (ctx.db.newUnitApplications || []).find((x) => x.applicationId === path.applicationId)
  if (!app) return fail('申请不存在')
  const { action, unitName } = ctx.body || {}
  app.status = action === 'APPROVE' ? 'APPROVED' : action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  app.approvals = app.approvals || []
  app.approvals.push({ action, operator: r.session.name, time: '2026-09-26 10:00:00', note: unitName ? '单位名：' + unitName : '' })
  if (action === 'APPROVE' && unitName) {
    const unitId = 'unit' + ((ctx.db.units || []).length + 1)
    ctx.db.units.push({ unitId, name: unitName, nameNorm: unitName, code: '', status: 'ACTIVE', adminAccountId: '', adminName: '', adminLogin: '', memberCount: 0, createdAt: '2026-09-26 10:00:00' })
  }
  return ok(null)
}
function unitAdminApplications(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(page(ctx.db.unitApplications || [], Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}
function unitAdminReview(ctx, path) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const app = (ctx.db.unitApplications || []).find((x) => x.applicationId === path.applicationId)
  if (!app) return fail('申请不存在')
  const { action } = ctx.body || {}
  app.status = action === 'APPROVE' ? 'APPROVED' : action === 'REJECT' ? 'REJECTED' : 'RETURNED'
  app.approvals = app.approvals || []
  app.approvals.push({ action, operator: r.session.name, time: '2026-09-26 10:00:00', note: '' })
  return ok(null)
}
function unitAdminMembers(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const unit = (ctx.db.units || []).find((u) => u.adminAccountId === r.session.accountId)
  const unitName = unit ? unit.name : ''
  const members = ctx.db.accounts
    .filter((a) => !unitName || a.unit === unitName)
    .map((a) => ({ id: a.id, name: a.name, account: a.account, roles: a.roles, orgRole: a.roles.includes('UNIT_ADMIN') ? 'UNIT_ADMIN' : '', status: a.status }))
  return ok(page(members, Number(ctx.params.page) || 1, Number(ctx.params.size) || 20))
}

// —— 分析中心 ——
function analyticsTeaching(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(buildTeachingAnalytics(ctx.db, ctx.params || {}, r.session))
}
function analyticsAnnotation(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const taskId = String((ctx.params || {}).taskId || '')
  if (taskId && !(ctx.db.tasks || []).some((task) => task && task.id === taskId)) {
    return fail('任务不存在')
  }
  return ok(buildAnnotationAnalytics(ctx.db, { taskId }, r.session))
}
function analyticsAnnotationMe(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  return ok(buildAnnotatorAnalytics(ctx.db, r.session))
}

// —— 标注工作台 AI 建议埋点（批次登记 + 应用事件） ——
function aiSuggestionCoreKey(action, content) {
  const data = content && typeof content === 'object' ? content : {}
  if (action === 'CUTTING_ANNOTATE') {
    return `CUT|${Number(data.start) || 0}:${Number(data.end) || 0}`
  }
  if (action === 'ELEMENT_ANNOTATE' || action === 'STRUCTURED_ANNOTATE') {
    const hasAnchor = data.anchorStart !== undefined && data.anchorStart !== null && data.anchorStart !== ''
    const anchor = hasAnchor ? `${data.anchorStart}:${data.anchorEnd ?? ''}` : `seg:${data.segmentId || ''}`
    return `ELEMENT|${anchor}|${String(data.subtype || data.type || '').trim().toUpperCase()}`
  }
  if (action === 'RELATION_ANNOTATE') {
    const members = Array.isArray(data.members)
      ? data.members.map((item) => String(item || '').trim()).filter(Boolean)
      : []
    return `REL|${String(data.type || '').trim().toUpperCase()}|${members.join(',')}`
  }
  return `GEN|${JSON.stringify(data)}`
}

let aiMockBatchSeq = 0
function aiAnnotationBatch(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const body = ctx.body || {}
  const taskId = String(body.taskId || '').trim()
  const documentId = String(body.documentId || '').trim()
  const roundType = String(body.roundType || '').trim().toUpperCase()
  const action = String(body.action || '').trim().toUpperCase()
  const items = Array.isArray(body.items) ? body.items : []
  if (!taskId || !documentId) return fail('缺少任务或文书参数')
  if (!['CUTTING', 'STRUCTURED'].includes(roundType)) return fail('标注轮次不合法')
  if (!['CUTTING_ANNOTATE', 'ELEMENT_ANNOTATE', 'STRUCTURED_ANNOTATE', 'RELATION_ANNOTATE'].includes(action)) {
    return fail('AI 标注动作不合法')
  }
  if (!items.length) return fail('建议条目不能为空')
  for (const item of items) {
    if (!item || !String(item.clientKey || '').trim()) return fail('建议条目缺少 clientKey')
    if (!item.content || typeof item.content !== 'object' || Array.isArray(item.content)) return fail('建议条目缺少 content')
  }
  aiMockBatchSeq += 1
  const batchId = `ai-batch-${Date.now().toString(36)}-${aiMockBatchSeq}-${Math.random().toString(36).slice(2, 6)}`
  const seenCoreKeys = new Set()
  const suggestions = []
  items.forEach((item) => {
    const coreKey = aiSuggestionCoreKey(action, item.content)
    // 同批重复 coreKey 去重：只保留第一条，前端需按 clientKey 回填
    if (seenCoreKeys.has(coreKey)) return
    seenCoreKeys.add(coreKey)
    const ordinal = suggestions.length
    suggestions.push({
      suggestionId: `ai-sug-${batchId}-${ordinal + 1}`,
      clientKey: String(item.clientKey),
      coreKey,
      ordinal
    })
  })
  ctx.db.aiBatches = ctx.db.aiBatches || {}
  ctx.db.aiBatches[batchId] = {
    batchId,
    action,
    taskId,
    documentId,
    roundType,
    suggestionIds: suggestions.map((item) => item.suggestionId),
    createdAt: now()
  }
  return ok({ batchId, action, suggestions })
}

function aiAnnotationEvent(ctx) {
  const r = requireSession(ctx)
  if (r.fail) return fail(r.message)
  const body = ctx.body || {}
  const batchId = String(body.batchId || '').trim()
  const suggestionId = String(body.suggestionId || '').trim()
  const eventType = String(body.eventType || '').trim().toUpperCase()
  if (!batchId || !suggestionId) return fail('缺少批次或建议标识')
  if (!['APPLIED', 'MODIFIED', 'REJECTED'].includes(eventType)) return fail('事件类型不合法')
  const metadata = body.metadata && typeof body.metadata === 'object' && !Array.isArray(body.metadata)
    ? body.metadata
    : {}
  ctx.db.aiAnnotationEvents = ctx.db.aiAnnotationEvents || {}
  const dedupeKey = `${batchId}:${suggestionId}:${eventType}`
  if (ctx.db.aiAnnotationEvents[dedupeKey]) {
    return ok({ eventId: ctx.db.aiAnnotationEvents[dedupeKey].eventId, duplicate: true })
  }
  const eventId = `ai-event-${Date.now().toString(36)}-${Object.keys(ctx.db.aiAnnotationEvents).length + 1}`
  ctx.db.aiAnnotationEvents[dedupeKey] = {
    eventId,
    batchId,
    suggestionId,
    eventType,
    metadata,
    accountId: r.session.accountId,
    createdAt: now()
  }
  return ok({ eventId, duplicate: false })
}

const routes = [
  ['post', '/auth/login', login],
  ['post', '/auth/select', select],
  ['post', '/auth/logout', logout],
  ['post', '/auth/apply', apply],
  ['get', '/auth/options', options],
  ['get', '/auth/application', applicationStatusLookup],
  ['get', '/user/list', userList],
  ['get', '/guide/list', guideList],
  ['get', '/guide/:version/document', guideDocument],
  ['get', '/guide/:version/thumbnail', guideThumbnail],
  ['get', '/guide/:version', guideVersionContent],
  ['get', '/reference/faqs', referenceFaqList],
  ['get', '/reference/faqs/:faqId', referenceFaqDetail],
  ['post', '/reference/admin/faqs', referenceFaqCreate],
  ['put', '/reference/admin/faqs/:faqId', referenceFaqUpdate],
  ['delete', '/reference/admin/faqs/:faqId', referenceFaqDelete],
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
  ['post', '/adjudication/decide', decide],
  ['get', '/adjudication/interval-conflicts', intervalConflicts],
  ['get', '/adjudication/submission-diagrams', submissionDiagrams],
  ['get', '/adjudication/resolved-diagram', resolvedDiagram],
  ['post', '/adjudication/arbiter-diagram', saveArbiterDiagram],
  ['post', '/adjudication/expert-question', expertQuestion],
  ['get', '/adjudication/expert-questions', expertQuestions],
  ['get', '/adjudication/task-expert-questions', taskExpertQuestions],
  ['post', '/adjudication/expert-reply', expertReply],
  ['post', '/adjudication/diagram-review', diagramReview],
  ['get', '/adjudication/diagram-reviews', diagramReviews],
  ['get', '/adjudication/final-readiness', finalReadiness],
  ['get', '/adjudication/final-result', finalResult],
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
  ['delete', '/admin/guide/:version', adminDeleteGuide],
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
  ['get', '/teacher/questions/usage', teacherQuestionUsage],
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
  ['post', '/teaching-admin/applications/review', teachingAdminReview],
  ['get', '/profile', profileGet],
  ['put', '/profile', profileUpdate],
  ['post', '/profile/password', profilePassword],
  ['get', '/auth/units', authUnits],
  ['get', '/admin/units', adminUnits],
  ['post', '/admin/units/:unitId/status', adminUnitStatus],
  ['post', '/admin/units/:unitId/admin', adminUnitTransfer],
  ['get', '/admin/unit-applications', adminNewUnitApplications],
  ['post', '/admin/unit-applications/:applicationId/review', adminReviewNewUnit],
  ['get', '/unit-admin/applications', unitAdminApplications],
  ['post', '/unit-admin/applications/:applicationId/review', unitAdminReview],
  ['get', '/unit-admin/members', unitAdminMembers],
  ['get', '/analytics/teaching', analyticsTeaching],
  ['get', '/analytics/annotation/me', analyticsAnnotationMe],
  ['get', '/analytics/annotation', analyticsAnnotation],
  ['post', '/ai/annotation-batches', aiAnnotationBatch],
  ['post', '/ai/annotation-events', aiAnnotationEvent]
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
  '/teacher/questions/delete': ['TEACHER'], '/teacher/questions/usage': ['TEACHER'],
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
  // 公共资料
  '/reference/admin/faqs': ['ADMIN'], '/reference/admin/faqs/:faqId': ['ADMIN'],
  // 标注
  '/annotation/guide': ['ANNOTATOR', 'TASK_MANAGER', 'ARBITER', 'ADMIN', 'EXPERT'], '/annotation/confirm-guide': ['ANNOTATOR'],
  '/annotation/load': ['ANNOTATOR', 'ARBITER', 'TASK_MANAGER', 'ADMIN'], '/annotation/draft': ['ANNOTATOR'], '/annotation/submit': ['ANNOTATOR'],
  // 裁定
  '/adjudication/interval-conflicts': ['ARBITER'], '/adjudication/decide': ['ARBITER'],
  '/adjudication/submission-diagrams': ['ARBITER'], '/adjudication/resolved-diagram': ['ARBITER'], '/adjudication/arbiter-diagram': ['ARBITER'],
  '/adjudication/expert-question': ['ARBITER'], '/adjudication/expert-questions': ['EXPERT'], '/adjudication/expert-reply': ['EXPERT'],
  '/adjudication/task-expert-questions': ['ARBITER'],
  '/adjudication/diagram-review': ['ARBITER'], '/adjudication/diagram-reviews': ['ARBITER', 'TASK_MANAGER', 'ANNOTATOR', 'ADMIN'],
  '/adjudication/final': ['ARBITER', 'TASK_MANAGER', 'ANNOTATOR', 'ADMIN'], '/adjudication/final-result': ['ARBITER', 'TASK_MANAGER', 'ANNOTATOR', 'ADMIN'], '/adjudication/final-confirm': ['ARBITER'],
  '/adjudication/final-readiness': ['ARBITER', 'TASK_MANAGER'], '/adjudication/unified-cut': ['ARBITER', 'TASK_MANAGER'],
  '/adjudication/final-confirm-task': ['ARBITER', 'TASK_MANAGER'],
  // 导出
  '/export/tasks': ['TASK_MANAGER'], '/export/create': ['TASK_MANAGER'], '/export/import': ['TASK_MANAGER'],
  // 单位管理
  '/admin/units': ['ADMIN'], '/admin/units/:unitId/status': ['ADMIN'], '/admin/units/:unitId/admin': ['ADMIN'],
  '/admin/unit-applications': ['ADMIN'], '/admin/unit-applications/:applicationId/review': ['ADMIN'],
  '/unit-admin/applications': ['UNIT_ADMIN'], '/unit-admin/applications/:applicationId/review': ['UNIT_ADMIN'],
  '/unit-admin/members': ['UNIT_ADMIN'],
  // 分析中心
  '/analytics/teaching': ['TEACHER'],
  '/analytics/annotation': ['ARBITER', 'TASK_MANAGER', 'ADMIN'],
  '/analytics/annotation/me': ['ANNOTATOR'],
  // 标注工作台 AI 建议埋点
  '/ai/annotation-batches': ['ANNOTATOR'],
  '/ai/annotation-events': ['ANNOTATOR']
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
