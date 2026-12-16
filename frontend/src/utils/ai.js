import { ElMessage } from 'element-plus'

// AI 动作编码 -> 中文名称（后端 action 字段保持内部编码，前端展示统一走这里）
export const AI_ACTION_LABELS = Object.freeze({
  CUTTING_ANNOTATE: '切分 AI 标注',
  ELEMENT_ANNOTATE: '要素 AI 标注',
  STRUCTURED_ANNOTATE: '结构化 AI 标注',
  RELATION_ANNOTATE: '关系 AI 标注',
  ARBITRATION_REASON: 'AI 裁定理由',
  EXPERT_REPORT: '专家问题报告',
  STUDENT_CUT_REVIEW: 'AI 切分点评'
})

// 等待模型返回时的中文说明，同时作为本地 pending 用户气泡的指令摘要
export const AI_ACTION_PENDING_TEXT = Object.freeze({
  CUTTING_ANNOTATE: '正在根据当前原文与任务指南生成切分方案…',
  ELEMENT_ANNOTATE: '正在根据当前原文与统一切分生成要素标注…',
  STRUCTURED_ANNOTATE: '正在根据当前原文与统一切分生成要素标注…',
  RELATION_ANNOTATE: '正在根据已填要素与命题生成关系标注…',
  ARBITRATION_REASON: '正在根据当前裁定冲突生成裁定理由…',
  EXPERT_REPORT: '正在根据当前冲突生成专家问题报告…',
  STUDENT_CUT_REVIEW: '正在根据当前作答与指南生成 AI 点评…'
})

export const AI_TOOL_LABELS = Object.freeze({
  set_ai_cutting_column: 'AI 切分结果',
  set_ai_element_column: 'AI 要素标注',
  set_ai_relation_column: 'AI 关系标注',
  fill_decision_draft: '裁定理由草稿',
  fill_expert_question: '专家问题草稿'
})

// 字段上限：与后端 DecideCommand / ExpertQuestionCommand / 标注提交校验保持一致
export const AI_FIELD_LIMITS = Object.freeze({
  reason: 300,
  expertReason: 300,
  guideClause: 500,
  conflictLabel: 200,
  annotatorResults: 2000,
  note: 2000,
  cutReason: 500,
  elementReason: 500
})

export function actionLabel(code, fallback = 'AI 助手') {
  const key = String(code || '').trim().toUpperCase()
  if (!key) return ''
  if (AI_ACTION_LABELS[key]) return AI_ACTION_LABELS[key]
  // 未知的旧版/内部大写编码不直接暴露给用户
  if (/^[A-Z][A-Z0-9_]*$/.test(key)) return fallback
  return String(code).trim()
}

export function actionPendingText(code, fallback = '正在结合当前页面上下文思考…') {
  const key = String(code || '').trim().toUpperCase()
  return AI_ACTION_PENDING_TEXT[key] || fallback
}

export function toolLabel(name, fallback = 'AI 工具') {
  const key = String(name || '').trim()
  if (!key) return ''
  if (AI_TOOL_LABELS[key]) return AI_TOOL_LABELS[key]
  if (/^[a-z][a-z0-9_]*$/i.test(key) && key.includes('_')) return fallback
  return key
}

// 纯截断函数：返回是否发生截断以及原始长度，方便单测与批量提示
export function clampText(value, maxLength) {
  const text = value == null ? '' : String(value)
  const limit = Number(maxLength)
  if (!Number.isFinite(limit) || limit <= 0 || text.length <= limit) {
    return { text, truncated: false, originalLength: text.length, maxLength: limit }
  }
  return { text: text.slice(0, limit), truncated: true, originalLength: text.length, maxLength: limit }
}

// 受控取值：超过上限时截断到 maxLength，并把字段名收集到 truncatedLabels 中
export function takeBoundedText(value, maxLength, label = '', truncatedLabels = null) {
  const result = clampText(value, maxLength)
  if (result.truncated && Array.isArray(truncatedLabels)) {
    truncatedLabels.push(`${label || '字段'}（上限 ${maxLength} 字，原 ${result.originalLength} 字）`)
  }
  return result.text
}

export function notifyTruncated(labels) {
  if (!Array.isArray(labels) || !labels.length) return
  ElMessage.warning(`AI 生成内容超出字段上限，已自动截断：${labels.join('、')}`)
}

// AI 工具填入字段长度校验：不静默截断，返回结构化错误结果给模型，让模型精简后重试。
// 长度口径与后端 FieldLimits.exceeds 一致：trim 后的字符数。
export function checkFieldLimit(value, maxLength) {
  const text = value == null ? '' : String(value).trim()
  const limit = Number(maxLength)
  const actualLength = text.length
  const exceeded = Number.isFinite(limit) && limit > 0 && actualLength > limit
  return {
    actualLength,
    maxLength: Number.isFinite(limit) && limit > 0 ? limit : 0,
    exceeded,
    remaining: exceeded ? 0 : Math.max(0, (Number.isFinite(limit) && limit > 0 ? limit : actualLength) - actualLength)
  }
}

export function collectFieldLimitErrors(fields) {
  const violations = []
  for (const item of fields || []) {
    const result = checkFieldLimit(item?.value, item?.maxLength)
    if (!result.exceeded) continue
    violations.push({
      field: String(item?.field || ''),
      label: String(item?.label || item?.field || '字段'),
      actualLength: result.actualLength,
      maxLength: result.maxLength
    })
  }
  if (!violations.length) return { ok: true, violations: [], summary: '', error: '' }
  const summary = violations
    .map((item) => `${item.label} ${item.actualLength}/${item.maxLength} 字`)
    .join('、')
  const detail = violations
    .map((item) => `${item.label}${item.field ? `[${item.field}]` : ''} ${item.actualLength}/${item.maxLength} 字`)
    .join('；')
  return {
    ok: false,
    violations,
    summary,
    error: `字段超出字数上限：${detail}。内容未写入，请精简到上限内后重新调用工具。`
  }
}

// 单字段便利函数：截断并立即 ElMessage 提示
export function boundedFieldText(value, maxLength, label) {
  const labels = []
  const text = takeBoundedText(value, maxLength, label, labels)
  notifyTruncated(labels)
  return text
}

// 页面上下文对象尽量精简：去掉空值，避免把 undefined / 空字符串塞进提示词
export function compactContext(source) {
  const result = {}
  if (!source || typeof source !== 'object' || Array.isArray(source)) return result
  for (const [key, value] of Object.entries(source)) {
    if (value === undefined || value === null || value === '') continue
    result[key] = value
  }
  return result
}

export function conversationDisplayTitle(item, fallback = '未命名对话') {
  if (!item) return fallback
  const raw = String(item.title || item.name || '').trim()
  const id = String(item.conversationId || '')
  if (!raw || raw === id || /^aiconv_/i.test(raw)) return fallback
  return raw
}

// 把 axios/网络/业务错误收敛成中文可读提示，避免把 "Network Error" / "Request failed..." 直接展示给用户
export function readableErrorMessage(error, fallback = '操作失败，请重试') {
  const responseMessage = error?.response?.data?.message
  for (const candidate of [responseMessage, error?.message]) {
    if (typeof candidate === 'string' && /[\u4e00-\u9fa5]/.test(candidate)) return candidate
  }
  const raw = String(responseMessage || error?.message || '')
  if (error?.code === 'ECONNABORTED' || /timeout/i.test(raw)) return '请求超时，请重试'
  if (!error?.response && /network|failed to fetch|fetch failed/i.test(raw)) {
    return '网络连接失败，请检查网络后重试'
  }
  if (error?.response?.status === 404) return '接口不存在或后端版本过旧，请稍后重试'
  if (error?.response?.status >= 500) return '服务暂时不可用，请稍后重试'
  return fallback
}
