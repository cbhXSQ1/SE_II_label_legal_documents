// 把规则层比较用的规范化 token 转成裁定员能直接读懂的中文。
// 例：{ID=P2,TEXT=乙,TYPE=GF} -> P2：乙（GF 个别事实判断）
//     {FROM=P1,TO=P2,TYPE=S}     -> P1 → P2（S 支持关系）

import { guideRelationName, guideTypeName } from './guide'

const KEY_VALUE = /(?:^|,)([A-Za-z_][A-Za-z0-9_]*)=/g

function parseFlatMap(value) {
  const text = String(value || '').trim()
  if (!text.startsWith('{') || !text.endsWith('}')) return null
  const inner = text.slice(1, -1)
  const matches = [...inner.matchAll(KEY_VALUE)]
  if (!matches.length) return null
  const map = {}
  matches.forEach((match, index) => {
    const start = match.index + match[0].length
    const end = index + 1 < matches.length ? matches[index + 1].index : inner.length
    map[match[1].toUpperCase()] = inner.slice(start, end).trim()
  })
  return map
}

function typeLabel(code) {
  if (!code) return ''
  const name = guideTypeName(null, code)
  return name && name !== code ? `${code} ${name}` : code
}

export function formatDiffValue(value) {
  const raw = value == null ? '' : String(value).trim()
  if (!raw) return '—'
  const map = parseFlatMap(raw)
  if (!map) return raw

  const type = map.TYPE || map.RELATION_TYPE || map.LABEL_TYPE
  const from = map.FROM || map.SOURCE
  const to = map.TO || map.TARGET
  const id = map.ID || map.ELEMENT_ID || map.NODE_ID
  const text = map.TEXT || map.CONTENT || map.NAME || map.LABEL

  if (from && to) {
    const relation = type ? guideRelationName(null, type) : ''
    return `${from} → ${to}${relation ? `（${type} ${relation}）` : ''}`
  }
  if (id) {
    const label = type ? `（${typeLabel(type)}）` : ''
    return `${id}${text ? `：${text}` : ''}${label}`
  }
  if (text) return type ? `${text}（${typeLabel(type)}）` : text
  return raw
}
