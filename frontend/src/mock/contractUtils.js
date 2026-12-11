// Mock 与真实后端共享的契约口径：分页上限、掩码、教学状态、差异结构等。
// 这里只放纯函数，方便 handlers 复用，也方便契约单测直接断言。

export const MAX_PAGE_SIZE = 100
export const DEFAULT_PAGE_SIZE = 20

/** 与 PageResult.normalizePage 一致：非法值回退第一页。 */
export function normalizePage(value) {
  const numeric = Number(value)
  if (!Number.isFinite(numeric) || numeric < 1) return 1
  return Math.floor(numeric)
}

/** 与 PageResult.normalizeSize 一致：单页最多 100 条。 */
export function normalizeSize(value) {
  const numeric = Number(value)
  if (!Number.isFinite(numeric) || numeric < 1) return DEFAULT_PAGE_SIZE
  return Math.min(Math.floor(numeric), MAX_PAGE_SIZE)
}

export function pageResult(list, page, size) {
  const safePage = normalizePage(page)
  const safeSize = normalizeSize(size)
  const records = Array.isArray(list) ? list : []
  const start = (safePage - 1) * safeSize
  return {
    records: records.slice(start, start + safeSize),
    total: records.length,
    page: safePage,
    size: safeSize
  }
}

// —— 申请查询脱敏（对齐 ApplicationStatusView.maskName / maskAccount）——

export function maskName(name) {
  const value = name == null ? '' : String(name).trim()
  if (!value) return value
  if (value.length <= 1) return value
  return value[0] + '*'.repeat(Math.min(value.length - 1, 3))
}

export function maskAccount(account) {
  const value = account == null ? '' : String(account).trim()
  if (!value) return value
  if (value.length <= 2) return value[0] + '***'
  if (value.length <= 4) return value[0] + '***' + value[value.length - 1]
  return value.slice(0, 2) + '***' + value.slice(-2)
}

/** 与后端 AccountPasswords.temporaryPassword 一致：12 位一次性随机串。 */
export function temporaryPassword() {
  const alphabet = '0123456789abcdef'
  let result = ''
  for (let i = 0; i < 12; i += 1) {
    result += alphabet[Math.floor(Math.random() * alphabet.length)]
  }
  return result
}

// —— 教学状态口径（对齐 TeachingStatus）——

export const EXERCISE_STATUS = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  CLOSED: '已截止',
  WITHDRAWN: '已撤回'
}

export const ANSWER_STATUS = {
  IN_PROGRESS: '草稿',
  SUBMITTED: '已提交',
  PENDING_REVIEW: '待教师批改',
  GRADED: '已批改'
}

export const COMPLETION_STATUS = {
  NOT_STARTED: '未开始',
  IN_PROGRESS: '学习中',
  SUBMITTED: '已提交',
  PENDING_REVIEW: '待批改',
  GRADED: '已批改',
  CLOSED: '已截止未提交'
}

export const MATERIAL_STATUS = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  OFFLINE: '已下架'
}

export function isDeadlineClosed(deadline, now = Date.now()) {
  if (!deadline) return false
  const ts = new Date(String(deadline).replace(' ', 'T')).getTime()
  if (Number.isNaN(ts)) return false
  return ts <= now
}

export function exerciseStatusOf(rawStatus, deadline, now = Date.now()) {
  const raw = String(rawStatus == null ? '' : rawStatus).trim()
  const upper = raw.toUpperCase()
  if (/撤回|下架/.test(raw) || upper === 'WITHDRAWN' || upper === 'OFFLINE') {
    return { code: 'WITHDRAWN', label: EXERCISE_STATUS.WITHDRAWN }
  }
  if (upper === 'DRAFT' || /草稿/.test(raw)) {
    return { code: 'DRAFT', label: EXERCISE_STATUS.DRAFT }
  }
  const published = upper === 'PUBLISHED' || /已发布/.test(raw)
  if (!published) {
    return { code: upper || 'DRAFT', label: raw || EXERCISE_STATUS.DRAFT }
  }
  if (isDeadlineClosed(deadline, now)) {
    return { code: 'CLOSED', label: EXERCISE_STATUS.CLOSED }
  }
  return { code: 'PUBLISHED', label: EXERCISE_STATUS.PUBLISHED }
}

export function materialStatusOf(rawStatus) {
  const raw = String(rawStatus == null ? '' : rawStatus).trim()
  const upper = raw.toUpperCase()
  if (/下架|撤回/.test(raw) || upper === 'OFFLINE' || upper === 'WITHDRAWN') {
    return { code: 'OFFLINE', label: MATERIAL_STATUS.OFFLINE }
  }
  if (upper === 'DRAFT' || /草稿/.test(raw)) {
    return { code: 'DRAFT', label: MATERIAL_STATUS.DRAFT }
  }
  if (upper === 'PUBLISHED' || /已发布/.test(raw)) {
    return { code: 'PUBLISHED', label: MATERIAL_STATUS.PUBLISHED }
  }
  return { code: upper || 'DRAFT', label: raw || MATERIAL_STATUS.DRAFT }
}

export function answerStatusOf(rawStatus) {
  const raw = String(rawStatus == null ? '' : rawStatus).trim()
  const upper = raw.toUpperCase()
  if (/待.*批改/.test(raw) || upper === 'PENDING_REVIEW') {
    return { code: 'PENDING_REVIEW', label: ANSWER_STATUS.PENDING_REVIEW }
  }
  if (/已批改/.test(raw) || upper === 'GRADED' || /REVIEWED/.test(upper)) {
    return { code: 'GRADED', label: ANSWER_STATUS.GRADED }
  }
  if (/已提交/.test(raw) || upper === 'SUBMITTED' || upper === 'LOCKED') {
    return { code: 'SUBMITTED', label: ANSWER_STATUS.SUBMITTED }
  }
  if (!raw || /草稿/.test(raw) || /学习中|进行中/.test(raw)
    || upper === 'DRAFT' || upper === 'IN_PROGRESS') {
    return { code: 'IN_PROGRESS', label: ANSWER_STATUS.IN_PROGRESS }
  }
  return { code: 'SUBMITTED', label: raw }
}

export function isDraftAnswer(rawStatus) {
  return answerStatusOf(rawStatus).code === 'IN_PROGRESS'
}

/**
 * 学生视角完成状态：已批改 > 待批改 > 已提交 > 截止未提交 > 学习中 > 未开始。
 * answers 只需提供 status 字段。
 */
export function completionStatusOf(answers, hasDraft, deadline, now = Date.now()) {
  let graded = false
  let pending = false
  let submitted = false
  for (const answer of Array.isArray(answers) ? answers : []) {
    const code = answerStatusOf(answer && answer.status).code
    if (code === 'GRADED') graded = true
    else if (code === 'PENDING_REVIEW') pending = true
    else if (code === 'SUBMITTED') submitted = true
  }
  if (graded) return { code: 'GRADED', label: COMPLETION_STATUS.GRADED }
  if (pending) return { code: 'PENDING_REVIEW', label: COMPLETION_STATUS.PENDING_REVIEW }
  if (submitted) return { code: 'SUBMITTED', label: COMPLETION_STATUS.SUBMITTED }
  if (isDeadlineClosed(deadline, now)) return { code: 'CLOSED', label: COMPLETION_STATUS.CLOSED }
  if (hasDraft) return { code: 'IN_PROGRESS', label: COMPLETION_STATUS.IN_PROGRESS }
  return { code: 'NOT_STARTED', label: COMPLETION_STATUS.NOT_STARTED }
}

/** 与 TeachingStatus.scoreOrNull 一致：只有已提交/已批改才展示分数。 */
export function scoreOrNull(score, rawStatus) {
  const code = answerStatusOf(rawStatus).code
  if (code !== 'GRADED' && code !== 'SUBMITTED') return null
  const numeric = Number(score)
  return Number.isFinite(numeric) ? numeric : null
}

export const QUESTION_STATUS_LABELS = {
  PENDING: '待回复',
  REPLIED: '已回复',
  NEED_MORE: '需要补充信息',
  UNANSWERABLE: '无法判断'
}

export function questionStatusLabel(status) {
  return QUESTION_STATUS_LABELS[String(status || '').toUpperCase()] || status || null
}

export function memberStatusLabel(status) {
  const raw = String(status == null ? '' : status).trim()
  if (!raw) return '未知'
  const upper = raw.toUpperCase()
  if (['ACTIVE', 'ENABLED', '在班'].includes(upper) || raw === '在班') return '在班'
  if (['LEFT', 'REMOVED', 'QUIT', '退班'].includes(upper) || raw === '退班') return '已退班'
  if (['DISABLED', '停用'].includes(upper) || raw === '停用') return '停用'
  return raw
}

/** 结构化差异行：标准值/学生值分列，保留区间偏移。 */
export function differenceView(item) {
  if (!item) return null
  return {
    type: item.type || item.dimension || item.kind || '差异',
    object: item.object || item.target || '',
    standardValue: item.standardValue ?? item.valueA ?? item.standard ?? item.a ?? '',
    studentValue: item.studentValue ?? item.valueB ?? item.student ?? item.b ?? '',
    note: item.note || item.desc || '',
    startOffset: item.startOffset ?? null,
    endOffset: item.endOffset ?? null
  }
}

export function differenceViews(list) {
  return (Array.isArray(list) ? list : []).map(differenceView).filter(Boolean)
}

/** 从已上传文件记录推导 MaterialView 的 fileName/fileFormat。 */
export function fileInfoOf(db, fileId) {
  if (!fileId) return { fileName: null, fileFormat: null }
  const stored = ((db && db.uploadedFiles) || {})[fileId]
  if (!stored || !stored.name) return { fileName: null, fileFormat: null }
  const name = String(stored.name)
  const index = name.lastIndexOf('.')
  return {
    fileName: name,
    fileFormat: index >= 0 ? name.slice(index + 1).toLowerCase() : null
  }
}
