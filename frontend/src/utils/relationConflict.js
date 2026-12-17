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
