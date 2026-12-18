// 分析中心公共数据整理：接口字段容错、百分比/趋势/图表数据转换与展示口径。
// 页面与图表组件只消费这里的标准化结果，避免可选字段缺失导致渲染报错。

export const TREND_META = {
  up: { key: 'up', label: '上升', symbol: '↑', tone: 'success', color: 'var(--success)' },
  stable: { key: 'stable', label: '稳定', symbol: '→', tone: 'info', color: 'var(--faint)' },
  down: { key: 'down', label: '下降', symbol: '↓', tone: 'danger', color: 'var(--danger)' },
  insufficient: { key: 'insufficient', label: '数据不足', symbol: '·', tone: 'info', color: 'var(--faint)' }
}

export const CHART_PALETTE = ['#8a5a3b', '#3f6b4f', '#9a6b2f', '#5b6b7d', '#7c5b74', '#9c3f3a', '#a88a5c', '#6b665e']
export const ERROR_COLORS = ['#9c3f3a', '#9a6b2f', '#8a5a3b', '#5b6b7d', '#3f6b4f', '#7c5b74']
export const RELATION_COLORS = ['#3f6b4f', '#9c3f3a', '#8a5a3b', '#5b6b7d', '#9a6b2f', '#7c5b74']
export const CONFLICT_COLORS = ['#9c3f3a', '#9a6b2f', '#8a5a3b', '#5b6b7d', '#7c5b74', '#3f6b4f']
export const DECISION_METHOD_COLORS = ['#8a5a3b', '#3f6b4f', '#9a6b2f', '#5b6b7d', '#7c5b74', '#6b665e']
export const DECISION_OUTCOME_COLORS = ['#3f6b4f', '#8a5a3b', '#9c3f3a', '#9a6b2f', '#5b6b7d', '#7c5b74']

// 分析中心允许进入的角色（路由守卫 / 导航 / 页面兜底共用同一口径）
export const ANALYTICS_IDENTITIES = ['TEACHER', 'ARBITER', 'TASK_MANAGER', 'ADMIN', 'ANNOTATOR']

const QUESTION_TYPE_LABELS = {
  单选: '单选题',
  多选: '多选题',
  判断: '判断题',
  切割: '切割题',
  要素标注: '要素标注题',
  关系标注: '关系标注题',
  综合标注: '综合标注题'
}

const AI_ACTION_LABELS = {
  CUT: '切分建议',
  CUT_SUGGEST: '切分建议',
  SEGMENT: '切分建议',
  CUTTING_ANNOTATE: '切分 AI 标注',
  ELEMENT: '要素类型建议',
  ELEMENT_SUGGEST: '要素类型建议',
  TAG: '要素类型建议',
  TAG_SUGGEST: '要素类型建议',
  ELEMENT_ANNOTATE: '要素 AI 标注',
  STRUCTURED_ANNOTATE: '要素 AI 标注',
  RELATION: '关系标注建议',
  RELATION_SUGGEST: '关系标注建议',
  RELATION_ANNOTATE: '关系 AI 标注',
  DIAGRAM: '图示布局建议',
  DIAGRAM_SUGGEST: '图示布局建议',
  DIAGRAM_LAYOUT: '图示布局建议',
  DIAGRAM_GENERATE: '图示生成建议',
  CONFLICT: '冲突说明参考',
  CONFLICT_EXPLAIN: '冲突说明参考',
  EXPLAIN: '冲突说明参考',
  REVIEW: 'AI 检查意见',
  FEEDBACK: 'AI 检查意见',
  SUMMARY: 'AI 摘要建议'
}

const RELATION_TYPE_LABELS = { S: '支持关系', A: '反对关系', J: '组合关系', M: '匹配关系', I: '同一关系' }

const AGREEMENT_STAGE_LABELS = {
  CUT: '要素标注',
  CUTTING: '要素标注',
  ELEMENT: '要素标注',
  RELATION: '关系标注',
  STRUCTURED: '关系标注',
  STRUCTURE: '关系标注',
  DIAGRAM: '图示构建',
  GRAPH: '图示构建'
}

const MASTERY_LEVELS = {
  low: { key: 'low', label: '薄弱', color: 'var(--danger)' },
  fair: { key: 'fair', label: '一般', color: 'var(--warning)' },
  good: { key: 'good', label: '良好', color: '#5b8a6b' },
  high: { key: 'high', label: '优秀', color: 'var(--success)' },
  none: { key: 'none', label: '暂无数据', color: 'var(--faint)' }
}

const RISK_META = {
  HIGH: { label: '高风险', tag: 'danger' },
  MEDIUM: { label: '中风险', tag: 'warning' },
  LOW: { label: '低风险', tag: 'info' }
}

const HINT_META = {
  success: { label: '表现良好', tag: 'success' },
  warning: { label: '需关注', tag: 'warning' },
  info: { label: '建议', tag: 'info' }
}

const DIFFICULTY_TAGS = {
  难: 'danger',
  较难: 'danger',
  中: 'warning',
  中等: 'warning',
  易: 'success',
  简单: 'success'
}

// —— 基础工具 ——

export function isObject(value) {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

export function safeArray(value) {
  return Array.isArray(value) ? value : []
}

export function toNumber(value, fallback = 0) {
  if (value === null || value === undefined || value === '') return fallback
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric : fallback
}

export function finiteOrNull(value) {
  if (value === null || value === undefined || value === '') return null
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric : null
}

export function clamp(value, min, max) {
  return Math.min(max, Math.max(min, value))
}

/** 百分比展示：无值显示“—”，整数不补小数位。 */
export function formatPercent(value, digits = 1) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return '—'
  const rounded = digits > 0 ? Number(numeric.toFixed(digits)) : Math.round(numeric)
  return `${rounded}%`
}

/** 分数/指标展示：无值显示“—”，默认保留至多 1 位小数。 */
export function formatScore(value, digits = 1) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return '—'
  const rounded = digits > 0 ? Number(numeric.toFixed(digits)) : Math.round(numeric)
  return String(rounded)
}

export function formatCount(value) {
  return String(Math.max(0, Math.round(toNumber(value))))
}

/** 整数千分位展示（用于 Token、裁定数等大数字）。 */
export function formatInteger(value) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return '0'
  return String(Math.round(numeric)).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}

/** 学习时长可读文案：秒 → 秒/分钟/小时；无值显示“—”。 */
export function formatLearningDuration(seconds) {
  const numeric = finiteOrNull(seconds)
  if (numeric === null) return '—'
  const total = Math.max(0, Math.round(numeric))
  if (total < 60) return `${total} 秒`
  const hours = Math.floor(total / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const rest = total % 60
  if (hours > 0) return minutes > 0 ? `${hours} 小时 ${minutes} 分钟` : `${hours} 小时`
  return rest > 0 ? `${minutes} 分 ${rest} 秒` : `${minutes} 分钟`
}

/** 学习投入文案（分钟/小时，用于散点图与摘要）。 */
export function formatStudyMinutes(seconds) {
  const numeric = finiteOrNull(seconds)
  if (numeric === null) return '—'
  const total = Math.max(0, numeric)
  const minutes = Math.round(total / 60)
  if (minutes < 60) return `${minutes} 分钟`
  return `${Number((total / 3600).toFixed(1))} 小时`
}

export function formatDelta(value) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return ''
  const rounded = Number(numeric.toFixed(1))
  return rounded > 0 ? `+${rounded}` : String(rounded)
}

/**
 * 百分比口径：后端可能给 0–100 百分数，也可能给 0–1 比例；统一为 0–100。
 */
export function normalizePercent(value) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return null
  const percent = numeric > 0 && numeric <= 1 ? numeric * 100 : numeric
  return clamp(Number(percent.toFixed(1)), 0, 100)
}

/**
 * 一致度口径：后端可能给 0–100 百分数，也可能给 0–1 比例；统一为 0–100。
 */
export function normalizeAgreement(value) {
  return normalizePercent(value)
}

/** 图密度：0–1 比例或 0–100 百分数统一转成百分数。 */
export function normalizeDensityPercent(value) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return null
  const percent = numeric >= 0 && numeric <= 1 ? numeric * 100 : numeric
  return clamp(Number(percent.toFixed(1)), 0, 100)
}

export function formatDensity(value) {
  const percent = normalizeDensityPercent(value)
  return percent === null ? '—' : formatPercent(percent)
}

export function trendInfo(trend) {
  const key = String(trend ?? '').trim().toLowerCase()
  return TREND_META[key] || TREND_META.insufficient
}

export function questionTypeLabel(type) {
  const key = String(type ?? '').trim()
  return QUESTION_TYPE_LABELS[key] || (key ? `${key}题` : '')
}

export function aiActionLabel(action) {
  const key = String(action ?? '').trim().toUpperCase()
  return AI_ACTION_LABELS[key] || ''
}

export function relationTypeLabel(type) {
  return RELATION_TYPE_LABELS[String(type ?? '').trim().toUpperCase()] || ''
}

export function agreementStageLabel(stage) {
  return AGREEMENT_STAGE_LABELS[String(stage ?? '').trim().toUpperCase()] || ''
}

export function normalizeHintLevel(level) {
  const key = String(level ?? '').trim().toLowerCase()
  return ['info', 'warning', 'success'].includes(key) ? key : 'info'
}

export function hintMeta(level) {
  return HINT_META[normalizeHintLevel(level)]
}

export function riskInfo(level) {
  const key = String(level ?? '').trim().toUpperCase()
  return RISK_META[key] || { label: key || '未知风险', tag: 'info' }
}

export function difficultyTag(difficulty) {
  return DIFFICULTY_TAGS[String(difficulty ?? '').trim()] || 'info'
}

export function completionText(value) {
  if (value === null || value === undefined || value === '') return '—'
  const numeric = typeof value === 'number' ? value : (typeof value === 'string' && /^-?\d+(\.\d+)?$/.test(value.trim()) ? Number(value) : NaN)
  if (Number.isFinite(numeric)) return formatPercent(normalizePercent(numeric))
  return String(value)
}

/**
 * 角色 → 分析中心视图模式。
 * TEACHER 学情分析；ARBITER / TASK_MANAGER / ADMIN 标注质量分析；ANNOTATOR 个人反馈；其余无权限。
 */
export function analyticsRoleMode(identity) {
  const key = String(identity ?? '').toUpperCase()
  if (key === 'TEACHER') return 'teacher'
  if (['ARBITER', 'TASK_MANAGER', 'ADMIN'].includes(key)) return 'annotation'
  if (key === 'ANNOTATOR') return 'annotator'
  return 'none'
}

// —— 掌握度与热力图配色 ——

export function masteryLevel(mastery, threshold = 60) {
  const numeric = finiteOrNull(mastery)
  if (numeric === null) return 'none'
  const line = toNumber(threshold, 60)
  if (numeric < line) return 'low'
  if (numeric < 80) return 'fair'
  if (numeric < 90) return 'good'
  return 'high'
}

export function masteryColor(level) {
  return (MASTERY_LEVELS[level] || MASTERY_LEVELS.none).color
}

export function heatColor(mastery, threshold = 60) {
  const numeric = finiteOrNull(mastery)
  if (numeric === null) return '#f4f1ea'
  const line = toNumber(threshold, 60)
  if (numeric < line) return numeric < line * 0.72 ? '#e6bdb7' : '#f0d3cf'
  if (numeric < 80) return '#f2e4cb'
  if (numeric < 90) return '#d9e6da'
  return '#b9d2c0'
}

export function heatTextColor(mastery) {
  return finiteOrNull(mastery) === null ? '#a29c92' : '#2b2925'
}

export function buildMasteryLegend(threshold = 60) {
  const line = toNumber(threshold, 60)
  return [
    { label: `薄弱（低于 ${line}%）`, color: masteryColor('low') },
    { label: `一般（${line}%–79%）`, color: masteryColor('fair') },
    { label: '良好（80%–89%）', color: masteryColor('good') },
    { label: '优秀（≥90%）', color: masteryColor('high') }
  ]
}

export function heatLegend(threshold = 60) {
  const line = toNumber(threshold, 60)
  return [
    { label: `薄弱（<${line}%）`, color: heatColor(Math.max(0, line - 15), line) },
    { label: `一般（${line}%–79%）`, color: heatColor(Math.min(79, Math.max(line, 70)), line) },
    { label: '良好（80%–89%）', color: heatColor(85, line) },
    { label: '优秀（≥90%）', color: heatColor(95, line) }
  ]
}

// —— 教师学情分析：标准化 ——

export function normalizeHeatmap(raw) {
  const src = isObject(raw) ? raw : {}
  const studentsRaw = safeArray(src.students)
  let points = safeArray(src.points)
    .map((point, index) => {
      const rawPoint = isObject(point) ? point : {}
      return {
        pointId: String(rawPoint.pointId ?? rawPoint.id ?? `point-${index + 1}`),
        pointName: String(rawPoint.pointName ?? rawPoint.name ?? `知识点 ${index + 1}`)
      }
    })
    .filter((point) => point.pointId)
  if (!points.length) {
    const seen = new Map()
    for (const student of studentsRaw) {
      for (const mastery of safeArray(isObject(student) ? student.masteries : [])) {
        const rawMastery = isObject(mastery) ? mastery : {}
        const id = String(rawMastery.pointId ?? rawMastery.id ?? '')
        if (id && !seen.has(id)) seen.set(id, String(rawMastery.pointName ?? rawMastery.name ?? id))
      }
    }
    points = [...seen.entries()].map(([pointId, pointName]) => ({ pointId, pointName }))
  }
  const students = studentsRaw.map((student, index) => {
    const rawStudent = isObject(student) ? student : {}
    const byId = new Map()
    for (const mastery of safeArray(rawStudent.masteries)) {
      const rawMastery = isObject(mastery) ? mastery : {}
      const id = String(rawMastery.pointId ?? rawMastery.id ?? '')
      if (id) byId.set(id, rawMastery)
    }
    return {
      studentId: String(rawStudent.studentId ?? rawStudent.id ?? `student-${index + 1}`),
      name: String(rawStudent.name ?? rawStudent.studentName ?? `学生 ${index + 1}`),
      masteries: points.map((point) => {
        const matched = byId.get(point.pointId)
        return {
          pointId: point.pointId,
          mastery: matched ? normalizePercent(matched.mastery ?? matched.value) : null,
          attemptCount: matched ? toNumber(matched.attemptCount) : 0
        }
      })
    }
  })
  return { points, students }
}

function normalizeQuestionType(item, index) {
  const raw = isObject(item) ? item : {}
  const type = String(raw.type ?? '')
  return {
    type,
    label: String(raw.label ?? '') || questionTypeLabel(type) || `题型 ${index + 1}`,
    answerCount: toNumber(raw.answerCount),
    averageScore: finiteOrNull(raw.averageScore),
    scoreRate: normalizePercent(raw.scoreRate)
  }
}

function normalizeKnowledgePoint(item, index) {
  const raw = isObject(item) ? item : {}
  const pointId = String(raw.pointId ?? raw.id ?? '')
  return {
    pointId,
    pointName: String(raw.pointName ?? raw.name ?? '') || `知识点 ${index + 1}`,
    classMastery: normalizePercent(raw.classMastery ?? raw.mastery),
    attemptCount: toNumber(raw.attemptCount),
    weakStudentCount: toNumber(raw.weakStudentCount),
    trend: trendInfo(raw.trend).key,
    trendDelta: finiteOrNull(raw.trendDelta)
  }
}

function normalizeTrend(item, index) {
  const raw = isObject(item) ? item : {}
  const pointId = String(raw.pointId ?? raw.id ?? '')
  const series = safeArray(raw.series).map((point, pointIndex) => {
    const rawPoint = isObject(point) ? point : {}
    return {
      label: String(rawPoint.label ?? rawPoint.name ?? '') || `第 ${pointIndex + 1} 次`,
      mastery: finiteOrNull(rawPoint.mastery ?? rawPoint.value)
    }
  })
  return {
    pointId,
    pointName: String(raw.pointName ?? raw.name ?? '') || `知识点 ${index + 1}`,
    series
  }
}

function normalizeStudentRow(item, index) {
  const raw = isObject(item) ? item : {}
  const weakPointIds = safeArray(raw.weakPointIds).map((id) => String(id)).filter(Boolean)
  let weakPointNames = safeArray(raw.weakPointNames).map((name) => String(name)).filter(Boolean)
  if (!weakPointNames.length && Array.isArray(raw.weakPoints)) {
    weakPointNames = raw.weakPoints
      .map((point) => (typeof point === 'string' ? point : String(point?.pointName ?? point?.name ?? point?.pointId ?? '')))
      .filter(Boolean)
  }
  const answerDurationSeconds = toNumber(raw.answerDurationSeconds)
  const materialDurationSeconds = toNumber(raw.materialDurationSeconds)
  const totalLearningSeconds = raw.totalLearningSeconds !== undefined && raw.totalLearningSeconds !== null && raw.totalLearningSeconds !== ''
    ? toNumber(raw.totalLearningSeconds)
    : answerDurationSeconds + materialDurationSeconds
  return {
    studentId: String(raw.studentId ?? raw.id ?? ''),
    name: String(raw.name ?? raw.studentName ?? '') || `学生 ${index + 1}`,
    averageScore: finiteOrNull(raw.averageScore),
    completion: raw.completion ?? raw.completionRate ?? raw.completionStatus ?? null,
    weakPointIds,
    weakPointNames,
    answerDurationSeconds,
    materialDurationSeconds,
    totalLearningSeconds,
    materialsCompleted: toNumber(raw.materialsCompleted),
    materialsTotal: toNumber(raw.materialsTotal)
  }
}

function normalizeRecommendation(item, index) {
  const raw = isObject(item) ? item : {}
  const pointIds = safeArray(raw.pointIds ?? raw.points)
    .map((point) => (isObject(point) ? String(point.pointId ?? point.id ?? '') : String(point ?? '')))
    .filter(Boolean)
  let pointNames = safeArray(raw.pointNames).map((name) => String(name)).filter(Boolean)
  if (!pointNames.length && Array.isArray(raw.points)) {
    pointNames = raw.points
      .map((point) => (isObject(point) ? String(point.pointName ?? point.name ?? point.pointId ?? '') : ''))
      .filter(Boolean)
  }
  return {
    questionId: String(raw.questionId ?? raw.id ?? '') || `rec-${index + 1}`,
    stem: String(raw.stem ?? raw.title ?? ''),
    type: String(raw.type ?? ''),
    difficulty: String(raw.difficulty ?? ''),
    pointIds,
    pointNames,
    reason: String(raw.reason ?? ''),
    reasonCodes: safeArray(raw.reasonCodes).map((code) => String(code)).filter(Boolean),
    mastery: normalizePercent(raw.mastery)
  }
}

function normalizeErrorDistribution(item, index) {
  const raw = isObject(item) ? item : {}
  return {
    label: String(raw.label ?? raw.type ?? '') || `错误类型 ${index + 1}`,
    count: toNumber(raw.count)
  }
}

export function createEmptyTeachingAnalytics() {
  return {
    classId: '',
    className: '',
    threshold: 60,
    selectedStudentId: '',
    overview: {
      studentCount: 0,
      exerciseCount: 0,
      submittedCount: 0,
      completionRate: null,
      averageScore: null,
      weakPointCount: 0,
      weakStudentCount: 0
    },
    byQuestionType: [],
    byKnowledgePoint: [],
    heatmap: { points: [], students: [] },
    trends: [],
    students: [],
    recommendations: [],
    errorDistribution: []
  }
}

export function normalizeTeachingAnalytics(raw) {
  if (!isObject(raw)) return createEmptyTeachingAnalytics()
  const overviewRaw = isObject(raw.overview) ? raw.overview : {}
  const byKnowledgePoint = safeArray(raw.byKnowledgePoint).map(normalizeKnowledgePoint)
  const pointNameMap = new Map(byKnowledgePoint.map((point) => [point.pointId, point.pointName]))
  const heatmapRaw = normalizeHeatmap(raw.heatmap)
  for (const point of heatmapRaw.points) {
    if (!pointNameMap.has(point.pointId)) pointNameMap.set(point.pointId, point.pointName)
  }
  const students = safeArray(raw.students)
    .map(normalizeStudentRow)
    .map((student) => ({
      ...student,
      weakPointNames: student.weakPointNames.length
        ? student.weakPointNames
        : student.weakPointIds.map((id) => pointNameMap.get(id) || id)
    }))
  const trends = safeArray(raw.trends)
    .map(normalizeTrend)
    .filter((trend) => trend.series.length > 0)
  for (const trend of trends) {
    if (trend.pointName && trend.pointId && !pointNameMap.has(trend.pointId)) pointNameMap.set(trend.pointId, trend.pointName)
  }
  return {
    classId: String(raw.classId ?? ''),
    className: String(raw.className ?? ''),
    threshold: toNumber(raw.threshold, 60),
    selectedStudentId: String(raw.selectedStudentId ?? ''),
    overview: {
      studentCount: toNumber(overviewRaw.studentCount),
      exerciseCount: toNumber(overviewRaw.exerciseCount),
      submittedCount: toNumber(overviewRaw.submittedCount),
      completionRate: normalizePercent(overviewRaw.completionRate),
      averageScore: finiteOrNull(overviewRaw.averageScore),
      weakPointCount: toNumber(overviewRaw.weakPointCount),
      weakStudentCount: toNumber(overviewRaw.weakStudentCount)
    },
    byQuestionType: safeArray(raw.byQuestionType).map(normalizeQuestionType),
    byKnowledgePoint,
    heatmap: heatmapRaw,
    trends,
    students,
    recommendations: safeArray(raw.recommendations).map(normalizeRecommendation),
    errorDistribution: safeArray(raw.errorDistribution).map(normalizeErrorDistribution)
  }
}

// —— 教师学情分析：图表数据整理 ——

export function buildQuestionTypeBars(byQuestionType) {
  return safeArray(byQuestionType).map((item, index) => {
    const data = normalizeQuestionType(item, index)
    const extras = []
    if (data.averageScore !== null) extras.push(`平均分 ${formatScore(data.averageScore)}`)
    extras.push(`作答 ${formatCount(data.answerCount)} 次`)
    return {
      key: data.type || data.label || index,
      label: data.label,
      value: data.scoreRate === null ? 0 : clamp(data.scoreRate, 0, 100),
      display: formatPercent(data.scoreRate),
      extra: extras.join(' · '),
      raw: data
    }
  })
}

export function buildKnowledgeBars(byKnowledgePoint, threshold = 60) {
  const line = toNumber(threshold, 60)
  const normalized = safeArray(byKnowledgePoint).map(normalizeKnowledgePoint)
  const sorted = [...normalized].sort((left, right) => {
    const a = left.classMastery === null ? Infinity : left.classMastery
    const b = right.classMastery === null ? Infinity : right.classMastery
    return a - b
  })
  return sorted.map((point, index) => {
    const level = masteryLevel(point.classMastery, line)
    const trend = trendInfo(point.trend)
    const extras = [`作答 ${formatCount(point.attemptCount)} 次`]
    if (point.weakStudentCount > 0) extras.push(`薄弱学生 ${formatCount(point.weakStudentCount)} 人`)
    const delta = trend.key === 'insufficient' || point.trendDelta === null ? '' : ` ${formatDelta(point.trendDelta)}`
    extras.push(`趋势：${trend.label}${trend.symbol === '·' ? '' : trend.symbol}${delta}`)
    return {
      key: point.pointId || point.pointName || index,
      label: point.pointName,
      value: point.classMastery === null ? 0 : clamp(point.classMastery, 0, 100),
      display: formatPercent(point.classMastery),
      extra: extras.join(' · '),
      color: masteryColor(level),
      tone: level,
      trend: trend.key,
      trendLabel: trend.label,
      raw: point
    }
  })
}

export function buildTrendChips(byKnowledgePoint, threshold = 60) {
  const line = toNumber(threshold, 60)
  return safeArray(byKnowledgePoint).map((item, index) => {
    const point = normalizeKnowledgePoint(item, index)
    const trend = trendInfo(point.trend)
    return {
      key: point.pointId || point.pointName || index,
      pointId: point.pointId,
      pointName: point.pointName,
      trend: trend.key,
      trendLabel: trend.label,
      trendTone: trend.tone,
      trendColor: trend.color,
      deltaText: trend.key === 'insufficient' || point.trendDelta === null ? '' : formatDelta(point.trendDelta),
      mastery: point.classMastery,
      masteryLabel: formatPercent(point.classMastery),
      weak: point.classMastery !== null && point.classMastery < line
    }
  })
}

export function buildTrendSeries(trends, pointId = '') {
  const normalized = safeArray(trends).map(normalizeTrend).filter((trend) =>
    trend.series.some((point) => point.mastery !== null))
  const picked = pointId
    ? normalized.filter((trend) => String(trend.pointId) === String(pointId))
    : normalized.slice(0, 6)
  return picked.map((trend, index) => ({
    name: trend.pointName || trend.pointId || `知识点 ${index + 1}`,
    color: CHART_PALETTE[index % CHART_PALETTE.length],
    points: trend.series.map((point) => ({ label: point.label, value: point.mastery }))
  }))
}

/** 学习投入与效果散点：仅保留有学习时长且已有平均分的学生。 */
export function buildStudyEffectPoints(students, threshold = 60) {
  const list = safeArray(students).map((item, index) => {
    const raw = isObject(item) ? item : {}
    const secondsRaw = raw.totalLearningSeconds !== undefined && raw.totalLearningSeconds !== null && raw.totalLearningSeconds !== ''
      ? toNumber(raw.totalLearningSeconds)
      : toNumber(raw.answerDurationSeconds) + toNumber(raw.materialDurationSeconds)
    const seconds = Math.max(0, secondsRaw)
    const score = finiteOrNull(raw.averageScore)
    const level = masteryLevel(score, threshold)
    return {
      studentId: String(raw.studentId ?? raw.id ?? index),
      name: String(raw.name ?? raw.studentName ?? '') || `学生 ${index + 1}`,
      seconds,
      minutes: Number((seconds / 60).toFixed(1)),
      score,
      completion: raw.completion ?? null,
      materialsCompleted: toNumber(raw.materialsCompleted),
      materialsTotal: toNumber(raw.materialsTotal),
      level,
      color: level === 'none'
        ? 'var(--faint)'
        : (level === 'low' || level === 'fair' ? masteryColor(level) : masteryColor('high'))
    }
  }).filter((item) => item.seconds > 0 && item.score !== null)
  list.sort((left, right) => left.minutes - right.minutes
    || (left.studentId < right.studentId ? -1 : left.studentId > right.studentId ? 1 : 0))
  const validScores = list.map((item) => item.score)
  const validMinutes = list.map((item) => item.minutes)
  return {
    points: list,
    maxMinutes: validMinutes.length ? Math.max(...validMinutes) : 0,
    averageScore: validScores.length
      ? Number((validScores.reduce((sum, value) => sum + value, 0) / validScores.length).toFixed(1))
      : null,
    averageMinutes: validMinutes.length
      ? Number((validMinutes.reduce((sum, value) => sum + value, 0) / validMinutes.length).toFixed(1))
      : null
  }
}

// —— 标注质量分析：标准化与图表整理 ——

export function createEmptyAiAdoption() {
  return {
    available: false,
    source: 'NONE',
    generatedBatches: 0,
    generatedCount: 0,
    draftCount: 0,
    activeCount: 0,
    appliedCount: 0,
    adoptedCount: 0,
    modifiedCount: 0,
    discardedCount: 0,
    coincidentalMatchCount: 0,
    strictAdoptionRate: null,
    modifiedAdoptionRate: null,
    utilizationRate: null,
    discardRate: null,
    modificationRatio: null,
    byAction: [],
    note: ''
  }
}

function normalizeAdoptionAction(item, index, available) {
  const raw = isObject(item) ? item : {}
  const code = String(raw.action ?? '')
  const activeCount = available ? toNumber(raw.activeCount) : 0
  const adoptedCount = available ? toNumber(raw.adoptedCount) : 0
  const modifiedCount = available ? toNumber(raw.modifiedCount) : 0
  const discardedCount = available ? toNumber(raw.discardedCount) : 0
  const appliedCount = available
    ? (raw.appliedCount !== undefined && raw.appliedCount !== null ? toNumber(raw.appliedCount) : adoptedCount + modifiedCount)
    : 0
  const rate = (value) => (available && activeCount > 0 ? normalizeAgreement(value) : null)
  return {
    action: code,
    label: String(raw.label ?? '') || aiActionLabel(code) || `AI 环节 ${index + 1}`,
    generatedCount: available ? toNumber(raw.generatedCount) : 0,
    activeCount,
    appliedCount,
    adoptedCount,
    modifiedCount,
    discardedCount,
    strictAdoptionRate: rate(raw.strictAdoptionRate),
    modifiedAdoptionRate: rate(raw.modifiedAdoptionRate),
    utilizationRate: rate(raw.utilizationRate),
    discardRate: rate(raw.discardRate)
  }
}

/**
 * AI 建议采纳口径（v1.2）：available=false 或 activeCount=0 时所有比率为 null，不伪造 0%。
 */
export function normalizeAiAdoption(raw) {
  const src = isObject(raw) ? raw : null
  if (!src) return createEmptyAiAdoption()
  const hasShape = ['available', 'source', 'generatedCount', 'activeCount', 'adoptedCount', 'byAction']
    .some((key) => src[key] !== undefined && src[key] !== null)
  const available = src.available === undefined ? hasShape : !!src.available
  if (!available) {
    return {
      ...createEmptyAiAdoption(),
      source: String(src.source ?? '').trim().toUpperCase() || 'NONE',
      note: String(src.note ?? '')
    }
  }
  const activeCount = toNumber(src.activeCount)
  const adoptedCount = toNumber(src.adoptedCount)
  const modifiedCount = toNumber(src.modifiedCount)
  const discardedCount = toNumber(src.discardedCount)
  const appliedCount = src.appliedCount !== undefined && src.appliedCount !== null
    ? toNumber(src.appliedCount)
    : adoptedCount + modifiedCount
  const rate = (value) => (activeCount > 0 ? normalizeAgreement(value) : null)
  const modificationRatio = adoptedCount + modifiedCount > 0
    ? normalizeAgreement(src.modificationRatio)
    : null
  return {
    available: true,
    source: String(src.source ?? '').trim().toUpperCase() || 'EVENT',
    generatedBatches: toNumber(src.generatedBatches),
    generatedCount: toNumber(src.generatedCount),
    draftCount: toNumber(src.draftCount),
    activeCount,
    appliedCount,
    adoptedCount,
    modifiedCount,
    discardedCount,
    coincidentalMatchCount: toNumber(src.coincidentalMatchCount),
    strictAdoptionRate: rate(src.strictAdoptionRate),
    modifiedAdoptionRate: rate(src.modifiedAdoptionRate),
    utilizationRate: rate(src.utilizationRate),
    discardRate: rate(src.discardRate),
    modificationRatio,
    byAction: safeArray(src.byAction).map((item, index) => normalizeAdoptionAction(item, index, true)),
    note: String(src.note ?? '')
  }
}

export function normalizeAiUsage(raw) {
  const src = isObject(raw) ? raw : null
  const byAction = safeArray(src?.byAction).map((item, index) => {
    const action = isObject(item) ? item : {}
    const code = String(action.action ?? '')
    return {
      action: code,
      label: String(action.label ?? '') || aiActionLabel(code) || `AI 操作 ${index + 1}`,
      count: toNumber(action.count),
      annotatorCount: toNumber(action.annotatorCount)
    }
  })
  const byAnnotator = safeArray(src?.byAnnotator).map((item, index) => {
    const annotator = isObject(item) ? item : {}
    return {
      annotatorId: String(annotator.annotatorId ?? annotator.id ?? ''),
      name: String(annotator.name ?? annotator.annotatorName ?? '') || `标注员 ${index + 1}`,
      count: toNumber(annotator.count)
    }
  })
  const byModel = safeArray(src?.byModel).map((item, index) => {
    const model = isObject(item) ? item : {}
    const promptTokens = toNumber(model.promptTokens)
    const completionTokens = toNumber(model.completionTokens)
    const hasTotal = model.totalTokens !== undefined && model.totalTokens !== null && model.totalTokens !== ''
    return {
      model: String(model.model ?? model.name ?? '') || `模型 ${index + 1}`,
      providerId: String(model.providerId ?? ''),
      count: toNumber(model.count),
      promptTokens,
      completionTokens,
      totalTokens: hasTotal ? toNumber(model.totalTokens) : promptTokens + completionTokens
    }
  })
  const fallbackTotal = byAction.reduce((sum, item) => sum + item.count, 0)
  const totalActions = src && src.totalActions !== undefined && src.totalActions !== null
    ? toNumber(src.totalActions, fallbackTotal)
    : fallbackTotal
  const available = src
    ? (src.available === undefined ? byAction.length > 0 : !!src.available)
    : false
  return {
    available,
    totalActions,
    byAction,
    byAnnotator,
    workspaceDraftCount: src ? toNumber(src.workspaceDraftCount) : 0,
    byModel,
    adoption: normalizeAiAdoption(src?.adoption),
    note: String(src?.note ?? '')
  }
}

export function normalizeAgreementInfo(raw) {
  const src = isObject(raw) ? raw : {}
  const byStage = safeArray(src.byStage).map((item, index) => {
    const stage = isObject(item) ? item : {}
    return {
      stage: String(stage.stage ?? ''),
      label: String(stage.label ?? '') || agreementStageLabel(stage.stage) || `阶段 ${index + 1}`,
      agreement: normalizeAgreement(stage.agreement),
      conflictCount: toNumber(stage.conflictCount)
    }
  })
  let averageAgreement = normalizeAgreement(src.averageAgreement)
  if (averageAgreement === null) {
    const valid = byStage.map((stage) => stage.agreement).filter((value) => value !== null)
    averageAgreement = valid.length
      ? Number((valid.reduce((sum, value) => sum + value, 0) / valid.length).toFixed(1))
      : null
  }
  return { averageAgreement, byStage }
}

function normalizeTypeItem(item, index, labels, fallbackPrefix) {
  const raw = isObject(item) ? item : {}
  const type = String(raw.type ?? raw.code ?? '')
  const label = String(raw.label ?? raw.name ?? '')
    || (labels && labels[type])
    || (type || `${fallbackPrefix} ${index + 1}`)
  return { type, label, count: toNumber(raw.count) }
}

function normalizeReviewPriority(item, index) {
  const raw = isObject(item) ? item : {}
  const risk = String(raw.riskLevel ?? '').trim().toUpperCase()
  return {
    taskId: String(raw.taskId ?? ''),
    taskName: String(raw.taskName ?? raw.name ?? ''),
    documentId: String(raw.documentId ?? ''),
    documentTitle: String(raw.documentTitle ?? raw.title ?? ''),
    riskLevel: ['HIGH', 'MEDIUM', 'LOW'].includes(risk) ? risk : 'LOW',
    pendingConflicts: toNumber(raw.pendingConflicts),
    averageAgreement: normalizeAgreement(raw.averageAgreement),
    reasons: safeArray(raw.reasons).map((reason) => String(reason)).filter(Boolean)
  }
}

function normalizeAnnotatorProfile(item, index) {
  const raw = isObject(item) ? item : {}
  return {
    annotatorId: String(raw.annotatorId ?? raw.id ?? ''),
    name: String(raw.name ?? raw.annotatorName ?? '') || `标注员 ${index + 1}`,
    submissionCount: toNumber(raw.submissionCount),
    aiActionCount: toNumber(raw.aiActionCount),
    relationCount: toNumber(raw.relationCount),
    averageAgreement: normalizeAgreement(raw.averageAgreement)
  }
}

function normalizeDistributionList(list) {
  return safeArray(list).map((item, index) => {
    const raw = isObject(item) ? item : {}
    return {
      label: String(raw.label ?? raw.name ?? raw.type ?? '') || `类型 ${index + 1}`,
      count: toNumber(raw.count)
    }
  })
}

export function normalizeDecisionStats(raw) {
  const src = isObject(raw) ? raw : {}
  return {
    decidedCount: toNumber(src.decidedCount),
    methodDistribution: normalizeDistributionList(src.methodDistribution),
    outcomeDistribution: normalizeDistributionList(src.outcomeDistribution)
  }
}

export function normalizeQualityMetrics(raw) {
  const src = isObject(raw) ? raw : {}
  return {
    diagramReviewCount: toNumber(src.diagramReviewCount),
    diagramReturnedCount: toNumber(src.diagramReturnedCount),
    expertQuestionCount: toNumber(src.expertQuestionCount),
    pendingExpertQuestionCount: toNumber(src.pendingExpertQuestionCount),
    finalVersionCount: toNumber(src.finalVersionCount),
    diagramCount: toNumber(src.diagramCount)
  }
}

export function createEmptyAnnotationAnalytics() {
  return {
    generatedAt: '',
    overview: {
      taskCount: 0,
      documentCount: 0,
      annotatorCount: 0,
      submissionCount: 0,
      aiActionCount: 0,
      conflictCount: 0,
      resolvedConflictCount: 0,
      reviewPriorityCount: 0
    },
    aiUsage: normalizeAiUsage(null),
    agreement: { averageAgreement: null, byStage: [] },
    conflictTypes: [],
    relationTypes: [],
    graphMetrics: {
      submissionCount: 0,
      avgNodes: null,
      avgRelations: null,
      avgEdges: null,
      isolatedNodes: 0,
      maxChainDepth: 0,
      density: null,
      supportRatio: null,
      attackRatio: null,
      combinationRatio: null,
      otherRatio: null
    },
    reviewPriorities: [],
    annotators: [],
    decisionStats: normalizeDecisionStats(null),
    qualityMetrics: normalizeQualityMetrics(null)
  }
}

export function normalizeAnnotationAnalytics(raw) {
  if (!isObject(raw)) return createEmptyAnnotationAnalytics()
  const overviewRaw = isObject(raw.overview) ? raw.overview : {}
  const metricsRaw = isObject(raw.graphMetrics) ? raw.graphMetrics : {}
  return {
    generatedAt: String(raw.generatedAt ?? ''),
    overview: {
      taskCount: toNumber(overviewRaw.taskCount),
      documentCount: toNumber(overviewRaw.documentCount),
      annotatorCount: toNumber(overviewRaw.annotatorCount),
      submissionCount: toNumber(overviewRaw.submissionCount),
      aiActionCount: toNumber(overviewRaw.aiActionCount),
      conflictCount: toNumber(overviewRaw.conflictCount),
      resolvedConflictCount: toNumber(overviewRaw.resolvedConflictCount),
      reviewPriorityCount: toNumber(overviewRaw.reviewPriorityCount)
    },
    aiUsage: normalizeAiUsage(raw.aiUsage),
    agreement: normalizeAgreementInfo(raw.agreement),
    conflictTypes: safeArray(raw.conflictTypes).map((item, index) => normalizeTypeItem(item, index, null, '冲突类型')),
    relationTypes: safeArray(raw.relationTypes).map((item, index) => normalizeTypeItem(item, index, RELATION_TYPE_LABELS, '关系类型')),
    graphMetrics: {
      submissionCount: toNumber(metricsRaw.submissionCount),
      avgNodes: finiteOrNull(metricsRaw.avgNodes),
      avgRelations: finiteOrNull(metricsRaw.avgRelations),
      avgEdges: finiteOrNull(metricsRaw.avgEdges),
      isolatedNodes: toNumber(metricsRaw.isolatedNodes),
      maxChainDepth: toNumber(metricsRaw.maxChainDepth),
      density: finiteOrNull(metricsRaw.density),
      supportRatio: finiteOrNull(metricsRaw.supportRatio),
      attackRatio: finiteOrNull(metricsRaw.attackRatio),
      combinationRatio: finiteOrNull(metricsRaw.combinationRatio),
      otherRatio: finiteOrNull(metricsRaw.otherRatio)
    },
    reviewPriorities: safeArray(raw.reviewPriorities).map(normalizeReviewPriority),
    annotators: safeArray(raw.annotators).map(normalizeAnnotatorProfile),
    decisionStats: normalizeDecisionStats(raw.decisionStats),
    qualityMetrics: normalizeQualityMetrics(raw.qualityMetrics)
  }
}

export function buildActionBars(byAction) {
  return safeArray(byAction).map((item, index) => {
    const raw = isObject(item) ? item : {}
    const action = String(raw.action ?? '')
    const label = String(raw.label ?? '') || aiActionLabel(action) || `AI 操作 ${index + 1}`
    const count = toNumber(raw.count)
    const annotatorCount = toNumber(raw.annotatorCount)
    return {
      key: action || label || index,
      label,
      value: Math.max(0, count),
      display: `${formatCount(count)} 次`,
      extra: annotatorCount > 0 ? `${annotatorCount} 人使用` : '',
      color: CHART_PALETTE[index % CHART_PALETTE.length]
    }
  })
}

export function buildAiActionBars(aiUsage) {
  const usage = normalizeAiUsage(aiUsage)
  return buildActionBars(usage.byAction)
}

export function agreementColor(value) {
  const numeric = finiteOrNull(value)
  if (numeric === null) return 'var(--faint)'
  if (numeric >= 85) return 'var(--success)'
  if (numeric >= 70) return 'var(--warning)'
  return 'var(--danger)'
}

export function buildAgreementBars(agreement) {
  const info = normalizeAgreementInfo(agreement)
  return info.byStage.map((stage, index) => ({
    key: stage.stage || stage.label || index,
    label: stage.label,
    value: stage.agreement === null ? 0 : stage.agreement,
    display: formatPercent(stage.agreement),
    extra: `冲突 ${formatCount(stage.conflictCount)} 处`,
    color: agreementColor(stage.agreement)
  }))
}

export function buildTypeDonutItems(list, palette = CHART_PALETTE) {
  const colors = safeArray(palette).length ? palette : CHART_PALETTE
  return safeArray(list).map((item, index) => {
    const raw = isObject(item) ? item : {}
    const count = Math.max(0, toNumber(raw.count))
    const label = String(raw.label ?? '') || String(raw.type ?? '') || `类型 ${index + 1}`
    return {
      key: raw.type || label || index,
      label,
      value: count,
      display: formatCount(count),
      color: colors[index % colors.length]
    }
  })
}

export function buildRelationItems(relationTypes) {
  return buildTypeDonutItems(relationTypes, RELATION_COLORS)
}

export function buildConflictItems(conflictTypes) {
  return buildTypeDonutItems(conflictTypes, CONFLICT_COLORS)
}

export function buildErrorItems(errorDistribution) {
  return buildTypeDonutItems(errorDistribution, ERROR_COLORS)
}

export function buildAnnotatorTop(byAnnotator, limit = 5) {
  const list = safeArray(byAnnotator).map((item, index) => {
    const raw = isObject(item) ? item : {}
    return {
      annotatorId: String(raw.annotatorId ?? raw.id ?? ''),
      name: String(raw.name ?? raw.annotatorName ?? '') || `标注员 ${index + 1}`,
      count: toNumber(raw.count)
    }
  }).sort((left, right) => right.count - left.count)
  const top = list.slice(0, Math.max(0, limit))
  const max = top.reduce((value, item) => Math.max(value, item.count), 0)
  return top.map((item) => ({ ...item, share: max > 0 ? Math.round((item.count / max) * 100) : 0 }))
}

export function buildStructureRatios(graphMetrics) {
  const metrics = isObject(graphMetrics) ? graphMetrics : {}
  const defs = [
    { key: 'support', label: '支持关系', color: 'var(--success)', value: finiteOrNull(metrics.supportRatio) },
    { key: 'attack', label: '反对关系', color: 'var(--danger)', value: finiteOrNull(metrics.attackRatio) },
    { key: 'combination', label: '组合关系', color: 'var(--accent)', value: finiteOrNull(metrics.combinationRatio) },
    { key: 'other', label: '其他关系', color: 'var(--faint)', value: finiteOrNull(metrics.otherRatio) }
  ]
  if (defs.every((item) => item.value === null)) return []
  return defs.map((item) => ({
    key: item.key,
    label: item.label,
    color: item.color,
    value: item.value === null ? 0 : Math.max(0, item.value)
  }))
}

/** 有效 AI 建议构成（严格采纳 / 修改后采纳 / 未采纳），用于堆叠条。 */
export function buildAdoptionComposition(adoption) {
  const info = normalizeAiAdoption(adoption)
  if (!info.available || info.activeCount <= 0) return []
  const items = [
    { key: 'adopted', label: '严格采纳', value: info.adoptedCount, color: 'var(--success)' },
    { key: 'modified', label: '修改后采纳', value: info.modifiedCount, color: 'var(--warning)' },
    { key: 'discarded', label: '未采纳', value: info.discardedCount, color: 'var(--danger)' }
  ]
  return items.some((item) => item.value > 0) ? items : []
}

/** 按环节的 AI 建议采纳情况行：包含计数、比率与分段占比。 */
export function buildAdoptionActionRows(adoption) {
  const info = normalizeAiAdoption(adoption)
  if (!info.available) return []
  return info.byAction.map((row, index) => {
    const parts = [
      { key: 'adopted', label: '严格采纳', value: row.adoptedCount, color: 'var(--success)' },
      { key: 'modified', label: '修改后采纳', value: row.modifiedCount, color: 'var(--warning)' },
      { key: 'discarded', label: '未采纳', value: row.discardedCount, color: 'var(--danger)' }
    ]
    const sum = parts.reduce((total, part) => total + part.value, 0)
    return {
      action: row.action || row.label || index,
      label: row.label,
      generatedCount: row.generatedCount,
      activeCount: row.activeCount,
      appliedCount: row.appliedCount,
      adoptedCount: row.adoptedCount,
      modifiedCount: row.modifiedCount,
      discardedCount: row.discardedCount,
      strictAdoptionRate: row.strictAdoptionRate,
      modifiedAdoptionRate: row.modifiedAdoptionRate,
      utilizationRate: row.utilizationRate,
      discardRate: row.discardRate,
      segments: parts.map((part) => ({
        ...part,
        share: sum > 0 ? (part.value / sum) * 100 : 0
      })),
      metaText: `有效 ${row.activeCount} 条 · 已应用 ${row.appliedCount} 条 · 生成 ${row.generatedCount} 条`,
      title: `${row.label}：严格采纳 ${row.adoptedCount} 条，修改后采纳 ${row.modifiedCount} 条，未采纳 ${row.discardedCount} 条`
    }
  })
}

export function buildDecisionMethodItems(list) {
  return buildTypeDonutItems(list, DECISION_METHOD_COLORS)
}

export function buildDecisionOutcomeItems(list) {
  return buildTypeDonutItems(list, DECISION_OUTCOME_COLORS)
}

const QUALITY_METRIC_KEYS = [
  'diagramReviewCount',
  'diagramReturnedCount',
  'expertQuestionCount',
  'pendingExpertQuestionCount',
  'finalVersionCount',
  'diagramCount'
]

/** 当前标注质量分析数据是否为空（用于整页空态）。 */
export function isAnnotationAnalyticsEmpty(data) {
  const normalized = normalizeAnnotationAnalytics(data)
  const overview = normalized.overview
  const hasOverview = [
    overview.taskCount,
    overview.documentCount,
    overview.annotatorCount,
    overview.submissionCount,
    overview.aiActionCount,
    overview.conflictCount
  ].some((value) => value > 0)
  if (hasOverview) return false
  const hasAdoption = normalized.aiUsage.adoption.generatedBatches > 0
    || normalized.aiUsage.adoption.generatedCount > 0
    || normalized.aiUsage.adoption.activeCount > 0
  const hasDecision = normalized.decisionStats.decidedCount > 0
    || normalized.decisionStats.methodDistribution.length > 0
    || normalized.decisionStats.outcomeDistribution.length > 0
  const hasQuality = QUALITY_METRIC_KEYS.some((key) => normalized.qualityMetrics[key] > 0)
  if (hasAdoption || hasDecision || hasQuality) return false
  return !normalized.reviewPriorities.length
    && !normalized.annotators.length
    && !normalized.relationTypes.length
    && !normalized.conflictTypes.length
    && !normalized.agreement.byStage.length
    && !normalized.aiUsage.byAction.length
    && !normalized.aiUsage.byModel.length
}

// —— 标注员个人反馈：标准化 ——

export function createEmptyAnnotatorAnalytics() {
  return {
    annotatorId: '',
    name: '',
    overview: {
      taskCount: 0,
      documentCount: 0,
      submissionCount: 0,
      aiActionCount: 0,
      relationCount: 0,
      diagramCount: 0
    },
    aiByAction: [],
    aiUsage: normalizeAiUsage(null),
    relationTypes: [],
    feedbackHints: [],
    recentSubmissions: []
  }
}

export function normalizeAnnotatorAnalytics(raw) {
  if (!isObject(raw)) return createEmptyAnnotatorAnalytics()
  const overviewRaw = isObject(raw.overview) ? raw.overview : {}
  const aiUsageRaw = isObject(raw.aiUsage) ? raw.aiUsage : null
  // 兼容旧接口：顶层 aiByAction 缺失时从 aiUsage.byAction 回退
  const topAiByAction = safeArray(raw.aiByAction).length ? raw.aiByAction : safeArray(aiUsageRaw?.byAction)
  return {
    annotatorId: String(raw.annotatorId ?? ''),
    name: String(raw.name ?? ''),
    overview: {
      taskCount: toNumber(overviewRaw.taskCount),
      documentCount: toNumber(overviewRaw.documentCount),
      submissionCount: toNumber(overviewRaw.submissionCount),
      aiActionCount: toNumber(overviewRaw.aiActionCount),
      relationCount: toNumber(overviewRaw.relationCount),
      diagramCount: toNumber(overviewRaw.diagramCount)
    },
    aiByAction: topAiByAction.map((item, index) => {
      const action = isObject(item) ? item : {}
      const code = String(action.action ?? '')
      return {
        action: code,
        label: String(action.label ?? '') || aiActionLabel(code) || `AI 操作 ${index + 1}`,
        count: toNumber(action.count)
      }
    }),
    aiUsage: normalizeAiUsage(aiUsageRaw),
    relationTypes: safeArray(raw.relationTypes).map((item, index) =>
      normalizeTypeItem(item, index, RELATION_TYPE_LABELS, '关系类型')),
    feedbackHints: safeArray(raw.feedbackHints).map((item) => {
      const hint = isObject(item) ? item : {}
      return {
        title: String(hint.title ?? ''),
        description: String(hint.description ?? ''),
        level: normalizeHintLevel(hint.level)
      }
    }).filter((hint) => hint.title || hint.description),
    recentSubmissions: safeArray(raw.recentSubmissions).map((item, index) => {
      const row = isObject(item) ? item : {}
      return {
        taskId: String(row.taskId ?? ''),
        taskName: String(row.taskName ?? ''),
        documentId: String(row.documentId ?? ''),
        documentTitle: String(row.documentTitle ?? ''),
        roundLabel: String(row.roundLabel ?? ''),
        submittedAt: String(row.submittedAt ?? ''),
        relationCount: toNumber(row.relationCount),
        key: `${row.taskId || ''}:${row.documentId || ''}:${index}`
      }
    })
  }
}

export function isAnnotatorAnalyticsEmpty(data) {
  const normalized = normalizeAnnotatorAnalytics(data)
  const overview = normalized.overview
  const hasOverview = [
    overview.taskCount,
    overview.documentCount,
    overview.submissionCount,
    overview.aiActionCount,
    overview.relationCount,
    overview.diagramCount
  ].some((value) => value > 0)
  if (hasOverview) return false
  if (normalized.aiUsage.adoption.available && normalized.aiUsage.adoption.generatedCount > 0) return false
  return !normalized.aiByAction.length
    && !normalized.aiUsage.byAction.length
    && !normalized.aiUsage.byModel.length
    && !normalized.relationTypes.length
    && !normalized.feedbackHints.length
    && !normalized.recentSubmissions.length
}
