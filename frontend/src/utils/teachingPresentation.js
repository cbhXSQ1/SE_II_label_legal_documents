// 教学模块统一展示口径：练习状态、作答状态、完成状态、剩余时间、用时、分数、差异。
// 页面只消费这里的结果；后端返回 statusCode/statusLabel 时优先使用，
// Mock / 旧后端只有中文 status 时才在本地按同一规则回退。

export const EXERCISE_STATUS = {
  DRAFT: { label: '草稿', tag: 'info' },
  PUBLISHED: { label: '已发布', tag: 'success' },
  CLOSED: { label: '已截止', tag: 'danger' },
  WITHDRAWN: { label: '已撤回', tag: 'warning' }
}

export const ANSWER_STATUS = {
  IN_PROGRESS: { label: '草稿', tag: 'warning' },
  SUBMITTED: { label: '已提交', tag: 'primary' },
  PENDING_REVIEW: { label: '待教师批改', tag: 'warning' },
  GRADED: { label: '已批改', tag: 'success' }
}

export const COMPLETION_STATUS = {
  NOT_STARTED: { label: '未开始', tag: 'info' },
  IN_PROGRESS: { label: '学习中', tag: 'warning' },
  SUBMITTED: { label: '已提交', tag: 'primary' },
  PENDING_REVIEW: { label: '待批改', tag: 'warning' },
  GRADED: { label: '已批改', tag: 'success' },
  CLOSED: { label: '已截止未提交', tag: 'danger' }
}

export const MATERIAL_STATUS = {
  DRAFT: { label: '草稿', tag: 'info' },
  PUBLISHED: { label: '已发布', tag: 'success' },
  OFFLINE: { label: '已下架', tag: 'warning' }
}

function parseTime(value) {
  if (value == null || value === '') return null
  if (typeof value === 'number') return Number.isFinite(value) ? value : null
  const text = String(value).trim()
  if (!text) return null
  const parsed = new Date(text.replace(' ', 'T'))
  if (!Number.isNaN(parsed.getTime())) return parsed.getTime()
  const fallback = new Date(text)
  return Number.isNaN(fallback.getTime()) ? null : fallback.getTime()
}

function statusOf(table, code, fallbackLabel) {
  const normalized = String(code || '').toUpperCase()
  const known = table[normalized]
  // 后端可能把枚举代码同时塞进 label（如 GRADED），不能让它覆盖中文展示名。
  const fallback = String(fallbackLabel || '').trim()
  const human = fallback && fallback.toUpperCase() !== normalized ? fallback : ''
  return {
    code: normalized || null,
    label: human || known?.label || fallback || '—',
    tag: known?.tag || 'info'
  }
}

/** 练习有效状态：截止后统一为 CLOSED/已截止，不再显示“已发布”。 */
export function exerciseStatus(row, now = Date.now()) {
  if (!row) return statusOf(EXERCISE_STATUS, 'DRAFT')
  const explicit = String(row.statusCode || '').toUpperCase()
  if (EXERCISE_STATUS[explicit]) {
    return statusOf(EXERCISE_STATUS, explicit, row.statusLabel)
  }
  const raw = String(row.status || '')
  if (/撤回|下架/.test(raw) || /WITHDRAWN|OFFLINE/i.test(raw)) {
    return statusOf(EXERCISE_STATUS, 'WITHDRAWN')
  }
  if (/DRAFT|草稿/i.test(raw)) {
    return statusOf(EXERCISE_STATUS, 'DRAFT')
  }
  if (/PUBLISHED|已发布/i.test(raw)) {
    const deadline = parseTime(row.deadline)
    if (row.overdue === true || (deadline != null && now >= deadline)) {
      return statusOf(EXERCISE_STATUS, 'CLOSED')
    }
    return statusOf(EXERCISE_STATUS, 'PUBLISHED')
  }
  return {
    code: explicit || null,
    label: row.statusLabel || raw || '草稿',
    tag: 'info'
  }
}

/** 材料状态：草稿/已发布/已下架（下架不会被显示成“已撤回”）。 */
export function materialStatus(row) {
  if (!row) return statusOf(MATERIAL_STATUS, 'DRAFT')
  const explicit = String(row.statusCode || '').toUpperCase()
  if (MATERIAL_STATUS[explicit]) {
    return statusOf(MATERIAL_STATUS, explicit, row.statusLabel)
  }
  const raw = String(row.status || '')
  if (/下架|撤回|OFFLINE|WITHDRAWN/i.test(raw)) return statusOf(MATERIAL_STATUS, 'OFFLINE')
  if (/DRAFT|草稿/i.test(raw)) return statusOf(MATERIAL_STATUS, 'DRAFT')
  if (/PUBLISHED|已发布/i.test(raw)) return statusOf(MATERIAL_STATUS, 'PUBLISHED')
  return { code: null, label: row.statusLabel || raw || '草稿', tag: 'info' }
}

/** 作答状态：IN_PROGRESS/SUBMITTED/PENDING_REVIEW/GRADED 统一 code + label。 */
export function answerStatus(row) {
  if (!row) return statusOf(ANSWER_STATUS, 'IN_PROGRESS')
  const explicit = String(row.statusCode || '').toUpperCase()
  if (ANSWER_STATUS[explicit]) {
    return statusOf(ANSWER_STATUS, explicit, row.statusLabel)
  }
  const raw = String(row.status || '')
  if (/待.*批改|PENDING_REVIEW/i.test(raw)) return statusOf(ANSWER_STATUS, 'PENDING_REVIEW')
  if (/已批改|GRADED|REVIEWED/i.test(raw)) return statusOf(ANSWER_STATUS, 'GRADED')
  if (/已提交|SUBMITTED|LOCKED/i.test(raw)) return statusOf(ANSWER_STATUS, 'SUBMITTED')
  if (/草稿|DRAFT|学习中|进行中|IN_PROGRESS/i.test(raw)) return statusOf(ANSWER_STATUS, 'IN_PROGRESS')
  if (!raw) return statusOf(ANSWER_STATUS, 'IN_PROGRESS')
  return { code: null, label: raw, tag: 'info' }
}

/** 学生练习完成状态（学习中/已提交/待批改/已批改/已截止未提交）。 */export function completionStatus(row) {
  if (!row) return statusOf(COMPLETION_STATUS, 'NOT_STARTED')
  const explicit = String(row.completionCode || '').toUpperCase()
  if (COMPLETION_STATUS[explicit]) {
    return statusOf(COMPLETION_STATUS, explicit, row.completionLabel)
  }
  const label = row.completionLabel || row.completionStatus || row.completion || ''
  const upperLabel = String(label).toUpperCase()
  if (/已截止|CLOSED|OVERDUE/.test(label) || upperLabel.includes('CLOSED')) {
    return statusOf(COMPLETION_STATUS, 'CLOSED', label)
  }
  if (/已批改/.test(label) || upperLabel === 'GRADED') return statusOf(COMPLETION_STATUS, 'GRADED', label)
  if (/待批改/.test(label) || upperLabel.includes('PENDING_REVIEW')) {
    return statusOf(COMPLETION_STATUS, 'PENDING_REVIEW', label)
  }
  if (/已提交|已完成/.test(label) || upperLabel === 'SUBMITTED') {
    return statusOf(COMPLETION_STATUS, 'SUBMITTED', label)
  }
  if (/学习中|进行中|草稿/.test(label) || upperLabel === 'IN_PROGRESS') {
    return statusOf(COMPLETION_STATUS, 'IN_PROGRESS', label)
  }
  if (/未开始|未学/.test(label) || upperLabel === 'NOT_STARTED') {
    return statusOf(COMPLETION_STATUS, 'NOT_STARTED', label)
  }
  if (label) return { code: null, label, tag: 'info' }
  return statusOf(COMPLETION_STATUS, 'NOT_STARTED')
}

/**
 * 分数展示：null/空 显示“—”，0 分是真实 0 分。
 */
export function scoreText(value, digits = 1) {
  if (value === undefined || value === null || value === '') return '—'
  const numeric = Number(value)
  if (!Number.isFinite(numeric)) return String(value)
  return String(Number(numeric.toFixed(digits)))
}

/** 用时展示（秒）。与标注域统一：超过一天先显示“天/小时”。 */
export function durationText(seconds) {
  if (seconds === undefined || seconds === null || seconds === '') return '—'
  if (typeof seconds === 'string' && !/^\d+(\.\d+)?$/.test(seconds)) return seconds
  const total = Math.max(0, Math.round(Number(seconds) || 0))
  const days = Math.floor(total / 86400)
  const hours = Math.floor((total % 86400) / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const rest = total % 60
  if (days > 0) return `${days} 天 ${hours} 小时`
  if (hours > 0) return `${hours} 小时 ${minutes} 分`
  return minutes > 0 ? `${minutes} 分 ${rest} 秒` : `${rest} 秒`
}

/** 剩余时间：截止后统一“已截止”。 */
export function remainingText(row, now = Date.now()) {
  if (!row) return '—'
  if (row.overdue === true || exerciseStatus(row, now).code === 'CLOSED') return '已截止'
  const explicit = Number(row.remainingSeconds)
  if (Number.isFinite(explicit)) {
    if (explicit <= 0) return '已截止'
    return '剩余 ' + durationText(explicit)
  }
  const deadline = parseTime(row.deadline)
  if (deadline == null) return '—'
  if (now >= deadline) return '已截止'
  return '剩余 ' + durationText(Math.floor((deadline - now) / 1000))
}

/**
 * 差异行：兼容后端新字段 standardValue/studentValue 与旧字段 valueA/valueB，
 * 页面按 类型/对象/标准/学生/说明 分列渲染，不再整段拼接。
 */
export function differenceOf(item) {
  if (!item) return null
  return {
    type: item.type || '差异',
    object: item.object || item.target || '',
    standard: item.standardValue ?? item.valueA ?? item.standard ?? item.a ?? '',
    student: item.studentValue ?? item.valueB ?? item.student ?? item.b ?? '',
    note: item.note || item.desc || '',
    startOffset: item.startOffset ?? null,
    endOffset: item.endOffset ?? null
  }
}

export function differencesOf(list) {
  return (Array.isArray(list) ? list : []).map(differenceOf).filter(Boolean)
}

/** 作答内容展示：兼容 JSON 分段答案。 */
const SECTION_LABELS = { cut: '切分', element: '要素', relation: '关系', diagram: '图示' }
export function answerText(value) {
  if (value === undefined || value === null || value === '') return '—'
  const text = String(value)
  if (!text.startsWith('{') && !text.startsWith('[')) return text
  try {
    const parsed = JSON.parse(text)
    if (Array.isArray(parsed)) return parsed.join('、')
    if (parsed && typeof parsed === 'object' && Object.keys(parsed).length === 1 && 'answer' in parsed) {
      return String(parsed.answer)
    }
    return Object.entries(parsed)
      .map(([key, item]) => `${SECTION_LABELS[key] || key}：${Array.isArray(item) ? item.join('、') : item}`)
      .join('；')
  } catch (e) {
    return text
  }
}

/** 附件展示：优先文件名，其次格式，最后“附件”。 */
export function attachmentOf(row) {
  if (!row) return { fileId: '', fileName: '', fileFormat: '', label: '' }
  const fileId = row.fileId || ''
  const fileName = row.fileName || ''
  const fileFormat = row.fileFormat || row.format || ''
  return {
    fileId,
    fileName,
    fileFormat,
    label: fileName || (fileFormat ? `附件.${fileFormat}` : (fileId ? '附件' : ''))
  }
}
