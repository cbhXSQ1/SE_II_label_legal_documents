// 裁定页关系冲突展示辅助：解析关系式并生成类型名称，避免把多个命题原文拼成一整段。

export const RELATION_TYPE_LABELS = {
  S: '支持关系',
  J: '组合关系',
  M: '匹配关系',
  A: '反对关系',
  I: '同一关系'
}

export function parseRelationFormula(input) {
  const raw = typeof input === 'string'
    ? input
    : String(input?.value ?? input?.formal ?? '').trim()
  const formal = String(raw ?? '').trim()
  const matched = formal.match(/^([A-Za-z][A-Za-z0-9_-]*)\s*\((.*)\)$/)
  if (!matched) return { formal, code: '', members: [] }
  return {
    formal,
    code: matched[1].toUpperCase(),
    members: matched[2]
      .split(',')
      .map((part) => part.trim())
      .filter(Boolean)
  }
}

export function isRelationValue(item) {
  if (!item || typeof item !== 'object') return false
  const type = String(item.type ?? '').trim()
  if (type === '关系') return true
  const parsed = parseRelationFormula(item)
  return parsed.members.length > 0
}

export function isRelationConflict(row) {
  if (!row || typeof row !== 'object') return false
  if (String(row.differenceType ?? '').includes('关系')) return true
  const values = Array.isArray(row.values) ? row.values : []
  return values.some((item) => isRelationValue(item))
}

export function relationTypeName(code, nameMap = {}) {
  const key = String(code ?? '').trim().toUpperCase()
  if (!key) return '关系'
  const mapped = nameMap && typeof nameMap === 'object'
    ? (nameMap[key] || nameMap[key.toLowerCase()] || '')
    : ''
  return mapped || RELATION_TYPE_LABELS[key] || key
}

export function relationVerb(code, nameMap = {}) {
  const full = relationTypeName(code, nameMap)
  return String(full).replace(/关系$/, '') || String(code || '').toUpperCase() || '关联'
}

function memberSignature(item) {
  const parsed = parseRelationFormula(item)
  return parsed.members
    .map((member) => String(member).trim().toUpperCase())
    .sort()
    .join('|')
}

/**
 * 关系分歧归类与排序：
 * 1. matched   相关要素匹配：各标注员的关系涉及同一组要素，仅关系类型/方向有分歧
 * 2. mismatch  涉及要素不一致：关系所涉及的成员命题不一致
 * 3. misjudged 关系判断失误：有标注员多标或漏标该关系
 */
export function classifyRelationConflict(row) {
  const values = Array.isArray(row?.values) ? row.values : []
  const covered = values.filter((item) => item && item.covered !== false)
  if (values.length > 0 && covered.length < values.length) {
    return {
      key: 'misjudged',
      label: '关系判断失误',
      priority: 2,
      hint: '有标注员多标或漏标此关系'
    }
  }
  if (!covered.length) {
    return {
      key: 'mismatch',
      label: '涉及要素不一致',
      priority: 1,
      hint: '缺少可比对的关系成员'
    }
  }
  const signatures = covered.map((item) => memberSignature(item))
  if (!signatures[0] || signatures.some((signature) => signature !== signatures[0])) {
    return {
      key: 'mismatch',
      label: '涉及要素不一致',
      priority: 1,
      hint: '关系涉及的成员命题不一致'
    }
  }
  return {
    key: 'matched',
    label: '相关要素匹配',
    priority: 0,
    hint: '关系类型或方向存在分歧'
  }
}

export function sortRelationConflicts(rows) {
  return (Array.isArray(rows) ? rows : [])
    .map((row, index) => ({ row, index, info: classifyRelationConflict(row) }))
    .sort((left, right) => (left.info.priority - right.info.priority) || (left.index - right.index))
    .map((entry) => entry.row)
}
