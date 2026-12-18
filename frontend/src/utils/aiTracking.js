// 标注工作台 AI 建议埋点辅助：构造批次条目内容、按 clientKey 映射批次响应。
// 仅覆盖切分 / 要素 / 关系三类 AI 建议；图示由人工关系自动排版生成，不纳入埋点。

function toFiniteNumber(value) {
  if (value === null || value === undefined || value === '') return null
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric : null
}

export function normalizeRelationType(relation) {
  const raw = relation?.type || String(relation?.formal || '').match(/^\s*([A-Za-z]+)/)?.[1] || ''
  return String(raw).trim().toUpperCase()
}

export function normalizeRelationMembers(relation) {
  if (Array.isArray(relation?.members)) {
    const list = relation.members.map((item) => String(item || '').trim()).filter(Boolean)
    if (list.length) return list
  }
  const match = String(relation?.formal || '').match(/\(([^)]*)\)/)
  if (!match) return []
  return match[1].split(/[,，、\s]+/).map((item) => item.trim()).filter(Boolean)
}

// 切分 content：使用 normalizeAiCuts 规范化后的卡片字段
export function buildCutSuggestionContent(card) {
  const raw = card && typeof card === 'object' ? card : {}
  return {
    start: toFiniteNumber(raw.start) ?? 0,
    end: toFiniteNumber(raw.end) ?? 0,
    text: String(raw.text ?? ''),
    cutReason: String(raw.cutReason ?? '')
  }
}

// 要素 content：锚点优先取当前人工分段区间，取不到则省略；type/subtype 保留 AI 元素原字段
export function buildElementSuggestionContent(element, segment = null) {
  const raw = element && typeof element === 'object' ? element : {}
  const content = {
    segmentId: String(raw.segmentId ?? ''),
    type: raw.type ?? '',
    subtype: raw.subtype ?? '',
    reason: String(raw.reason ?? '')
  }
  const anchorStart = toFiniteNumber(segment?.start)
  const anchorEnd = toFiniteNumber(segment?.end)
  if (anchorStart !== null) content.anchorStart = anchorStart
  if (anchorEnd !== null) content.anchorEnd = anchorEnd
  return content
}

// 关系 content：{ type, members, reason? }
export function buildRelationSuggestionContent(relation) {
  const raw = relation && typeof relation === 'object' ? relation : {}
  const content = {
    type: normalizeRelationType(raw),
    members: normalizeRelationMembers(raw)
  }
  if (raw.reason !== undefined && raw.reason !== null && String(raw.reason).trim() !== '') {
    content.reason = String(raw.reason)
  }
  return content
}

export function buildSuggestionContent(action, item, context = {}) {
  const key = String(action || '').trim().toUpperCase()
  if (key === 'CUTTING_ANNOTATE') return buildCutSuggestionContent(item)
  if (key === 'ELEMENT_ANNOTATE' || key === 'STRUCTURED_ANNOTATE') {
    return buildElementSuggestionContent(item, context?.segment || null)
  }
  if (key === 'RELATION_ANNOTATE') return buildRelationSuggestionContent(item)
  return { ...(item && typeof item === 'object' ? item : {}) }
}

// 后端对同批重复 coreKey 会去重，因此必须按 clientKey 回填 suggestionId，而不是按数组下标。
export function mapSuggestionsByClientKey(suggestions) {
  const map = new Map()
  for (const suggestion of Array.isArray(suggestions) ? suggestions : []) {
    if (!suggestion || typeof suggestion !== 'object') continue
    const clientKey = suggestion.clientKey
    if (clientKey === undefined || clientKey === null || clientKey === '') continue
    if (!map.has(String(clientKey))) map.set(String(clientKey), suggestion)
  }
  return map
}
