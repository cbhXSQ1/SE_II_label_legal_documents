import { DEFAULT_NON_PROP_TYPES } from './guide'

const DEFAULT_NON_PROP_SET = new Set(DEFAULT_NON_PROP_TYPES.map((item) => item.code))

/**
 * 解析文本或数组形式的切分点下标，去重升序并过滤越界值。
 */
export function parseCutIndexes(raw, maxLength) {
  const limit = Number(maxLength) || 0
  if (limit <= 1) return []
  const list = Array.isArray(raw)
    ? raw
    : String(raw || '').split(/[\r\n,，;；、\s]+/)
  const unique = new Set()
  for (const item of list) {
    const trimmed = String(item == null ? '' : item).trim()
    if (!trimmed || !/^\d+$/.test(trimmed)) continue
    const num = Number(trimmed)
    if (Number.isInteger(num) && num > 0 && num < limit) {
      unique.add(num)
    }
  }
  return Array.from(unique).sort((a, b) => a - b)
}

/**
 * 按句号、分号自动计算推荐切分点下标（紧跟闭合引号/括号时一并归入当前句）。
 */
export function autoPunctuationCuts(sourceText) {
  const text = String(sourceText || '')
  if (text.length <= 1) return []
  const cuts = new Set()
  const closingChars = new Set(['”', '’', '」', '』', '）', ')'])
  for (let i = 0; i < text.length - 1; i++) {
    const ch = text[i]
    if (ch !== '。' && ch !== '；') continue
    let pos = i + 1
    while (pos < text.length - 1 && closingChars.has(text[pos])) {
      pos++
    }
    while (pos < text.length - 1 && /\s/.test(text[pos])) {
      pos++
    }
    if (pos > 0 && pos < text.length) {
      cuts.add(pos)
    }
  }
  return Array.from(cuts).sort((a, b) => a - b)
}

/**
 * 解析要素标注文本行，支持 "P1:SF"、"P1：SF" 和非命题 "JG@seg5" 格式。
 */
export function parseElementTokens(raw) {
  const lines = Array.isArray(raw)
    ? raw
    : String(raw || '').split(/[\r\n,，;；]+/)
  const propMap = new Map()
  const segMap = new Map()
  const unrecognized = []

  for (const item of lines) {
    const token = String(item == null ? '' : item).trim()
    if (!token) continue
    const segMatch = token.match(/^([A-Za-z0-9-]+)@seg(\d+)$/i)
    if (segMatch) {
      segMap.set(Number(segMatch[2]), segMatch[1])
      continue
    }
    const propMatch = token.match(/^(P\d+)\s*[:：]\s*([A-Za-z0-9-]+)$/i)
    if (propMatch) {
      propMap.set(propMatch[1].toUpperCase(), propMatch[2])
      continue
    }
    unrecognized.push(token)
  }
  return { propMap, segMap, unrecognized }
}

/**
 * 根据原文和切分点构造分段列表，并可按已有要素类型映射或已解析 token 还原标签与命题编号。
 * @param {string} sourceText
 * @param {number[]} cutIndexes
 * @param {Record<string, string>} rangeTypeMap key 为 `${start}-${end}`
 * @param {Set<string>} [nonPropCodes]
 */
export function buildCutSegments(sourceText, cutIndexes, rangeTypeMap = {}, nonPropCodes = DEFAULT_NON_PROP_SET) {
  const text = String(sourceText || '')
  if (!text) return []
  const cuts = parseCutIndexes(cutIndexes, text.length)
  const bounds = [0, ...cuts, text.length]
  const segments = []
  let propCounter = 0

  for (let i = 0; i < bounds.length - 1; i++) {
    const start = bounds[i]
    const end = bounds[i + 1]
    const key = `${start}-${end}`
    const elementType = String(rangeTypeMap[key] || '').trim()
    const isProp = !nonPropCodes.has(elementType)
    if (isProp) propCounter++
    const propLabel = isProp ? `P${propCounter}` : elementType
    segments.push({
      index: i + 1,
      start,
      end,
      key,
      text: text.slice(start, end),
      elementType,
      isProp,
      propLabel
    })
  }
  return segments
}

/**
 * 从已有要素文本还原出 rangeTypeMap（按 "${start}-${end}" 存储各段所选要素代码）。
 */
export function hydrateRangeTypesFromText(sourceText, cutIndexes, elementRaw, nonPropCodes = DEFAULT_NON_PROP_SET) {
  const text = String(sourceText || '')
  if (!text) return {}
  const { propMap, segMap } = parseElementTokens(elementRaw)
  const cuts = parseCutIndexes(cutIndexes, text.length)
  const bounds = [0, ...cuts, text.length]
  const nextMap = {}
  let propCounter = 0

  for (let i = 0; i < bounds.length - 1; i++) {
    const segIdx = i + 1
    const key = `${bounds[i]}-${bounds[i + 1]}`
    const segType = segMap.get(segIdx)
    if (segType) {
      nextMap[key] = segType
      if (!nonPropCodes.has(segType)) propCounter++
      continue
    }
    propCounter++
    const propKey = `P${propCounter}`
    const mapped = propMap.get(propKey)
    if (mapped) {
      nextMap[key] = mapped
    }
  }
  return nextMap
}

/**
 * 将分段要素列表格式化为与后端 DefaultTeachingRule 兼容的文本行。
 */
export function formatElementLines(segments) {
  return (segments || [])
    .filter((seg) => Boolean(seg.elementType))
    .map((seg) => (seg.isProp ? `${seg.propLabel}:${seg.elementType}` : `${seg.elementType}@seg${seg.index}`))
    .join('\n')
}

/**
 * 解析关系文本，兼容多行、中英文逗号/分号（不拆括号内部逗号）。
 */
export function parseRelationTokens(raw) {
  const text = Array.isArray(raw) ? raw.join('\n') : String(raw || '')
  const tokens = []
  let current = ''
  let depth = 0
  for (let i = 0; i < text.length; i++) {
    const ch = text[i]
    if (ch === '(' || ch === '[' || ch === '{') depth++
    else if (ch === ')' || ch === ']' || ch === '}') depth = Math.max(0, depth - 1)
    if (depth === 0 && (ch === '\n' || ch === '\r' || ch === ';' || ch === '；' || ch === ',' || ch === '，')) {
      const trimmed = current.trim()
      if (trimmed) tokens.push(trimmed)
      current = ''
      continue
    }
    current += ch
  }
  const tail = current.trim()
  if (tail) tokens.push(tail)
  return Array.from(new Set(tokens))
}

/**
 * 将单条关系表达式（如 "S(P1,P2)" 或 "J(P1,P2,P3)"）解析为 RelationExpression 兼容对象。
 */
export function parseRelationObject(expr, index = 0) {
  const formal = String(expr || '').trim()
  const id = `R${index + 1}`
  const match = formal.match(/^([A-Za-z0-9_-]+)\s*\((.*)\)$/)
  if (!match) {
    return { id, relationNo: id, type: '', members: [], formal }
  }
  const type = match[1].trim().toUpperCase()
  const inner = match[2]
  const members = []
  let depth = 0
  let current = ''
  for (let i = 0; i < inner.length; i++) {
    const ch = inner[i]
    if (ch === '(' || ch === '（') depth++
    else if (ch === ')' || ch === '）') depth = Math.max(0, depth - 1)
    if (depth === 0 && (ch === ',' || ch === '，' || ch === '、')) {
      if (current.trim()) members.push(current.trim().toUpperCase())
      current = ''
    } else {
      current += ch
    }
  }
  if (current.trim()) members.push(current.trim().toUpperCase())
  return { id, relationNo: id, type, members, formal }
}

/**
 * 将关系文本解析为 RelationExpression 组件所需的对象数组。
 */
export function buildRelationObjects(raw) {
  return parseRelationTokens(raw).map((expr, idx) => parseRelationObject(expr, idx))
}

function propOrderNumber(id) {
  const match = String(id || '').match(/\d+/)
  return match ? Number(match[0]) : 9999
}

/**
 * 根据切分段落和关系列表生成 ArgumentDiagram 组件可直接渲染的自动布局图示。
 */
export function buildAutoDiagram(relationRaw, segments = []) {
  const rels = Array.isArray(relationRaw) ? relationRaw : buildRelationObjects(relationRaw)
  const diagramSegments = (segments || []).map((seg) => ({
    id: seg.propLabel || seg.id || `S${seg.index}`,
    text: seg.text || '',
    type: seg.elementType || seg.type || '',
    proposition: seg.isProp !== false
  }))

  const propSet = new Set()
  const validRelIds = new Set(rels.map((r) => r.id))
  const expand = (id, visited = new Set()) => {
    if (visited.has(id)) return []
    if (/^P\d+$/i.test(id)) {
      const upper = id.toUpperCase()
      propSet.add(upper)
      return [upper]
    }
    if (!validRelIds.has(id)) return []
    const nextVisited = new Set(visited)
    nextVisited.add(id)
    const rel = rels.find((x) => x.id === id)
    return rel ? rel.members.flatMap((m) => expand(m, nextVisited)) : []
  }
  rels.forEach((r) => r.members.forEach((m) => expand(m)))

  // 若暂无关系，至少将当前所有命题节点排入预览画布
  if (!propSet.size) {
    diagramSegments.filter((s) => s.proposition).forEach((s) => propSet.add(s.id))
  }
  const propIds = Array.from(propSet).sort((a, b) => propOrderNumber(a) - propOrderNumber(b))
  if (!propIds.length) return []

  const typeOf = Object.fromEntries(diagramSegments.map((s) => [s.id, s.type]))
  const COLS = 3
  const rowCounts = {}
  propIds.forEach((_, idx) => {
    const row = Math.floor(idx / COLS)
    rowCounts[row] = (rowCounts[row] || 0) + 1
  })
  const nodes = propIds.map((pid, idx) => {
    const row = Math.floor(idx / COLS)
    const col = idx % COLS
    const offset = (COLS - (rowCounts[row] || 1)) * 150
    return {
      id: pid,
      type: typeOf[pid] || '',
      x: 220 + offset + col * 300,
      y: 180 + row * 250
    }
  })

  const posMap = Object.fromEntries(nodes.map((n) => [n.id, n]))
  const relNodes = []
  const edges = []
  rels.forEach((rel, idx) => {
    const targets = rel.members.map((m) => expand(m)[0]).filter((m) => m && posMap[m])
    if (!targets.length) return
    const cx = targets.reduce((sum, id) => sum + posMap[id].x, 0) / targets.length
    const cy = targets.reduce((sum, id) => sum + posMap[id].y, 0) / targets.length
    const rid = rel.id || `R${idx + 1}`
    const kind = rel.type === 'S' ? 'support' : rel.type === 'A' ? 'attack' : 'plus'
    relNodes.push({
      id: rid,
      kind,
      type: rel.type,
      x: Math.round(cx),
      y: Math.round(cy) - 96
    })
    if (['S', 'A', 'M'].includes(rel.type) && targets.length >= 2) {
      edges.push({ from: targets[0], to: rid, type: rel.type, arrow: false })
      edges.push({ from: rid, to: targets[1], type: rel.type, arrow: true })
    } else {
      targets.forEach((m) => edges.push({ from: m, to: rid, type: rel.type, arrow: false }))
    }
  })

  return [{
    id: 'teaching-auto',
    title: '论证图示预览',
    layoutVersion: 2,
    nodes,
    relNodes,
    edges
  }]
}

/**
 * 判断关系是否属于多命题无序组合类（如 J 组合、I 同一）。
 */
export function isMultiRelationCode(code, relationOptions = []) {
  const upper = String(code || '').trim().toUpperCase()
  if (upper === 'J' || upper === 'I') return true
  const matched = relationOptions.find((item) => String(item.code || '').toUpperCase() === upper)
  if (!matched) return false
  return matched.arrow === false
}

function isAnnotationTypeLabel(questionType) {
  return /切割|要素|关系|综合|标注/.test(String(questionType || ''))
}

function parenBalanceDelta(text) {
  let delta = 0
  for (const ch of String(text || '')) {
    if (ch === '(' || ch === '（') delta++
    else if (ch === ')' || ch === '）') delta--
  }
  return delta
}

function sectionToString(val, isRelationSection = false) {
  if (val == null) return ''
  if (Array.isArray(val)) {
    const parts = val.map((item) => (typeof item === 'object' ? JSON.stringify(item) : String(item ?? '').trim())).filter(Boolean)
    if (!isRelationSection) return parts.join('\n')
    // 兼容历史上因按逗号拆分导致的残片数组，例如 ["S(P1", "P2)"] -> "S(P1,P2)"
    const merged = []
    let buffer = ''
    let depth = 0
    for (const part of parts) {
      buffer = buffer ? `${buffer},${part}` : part
      depth += parenBalanceDelta(part)
      if (depth <= 0) {
        merged.push(buffer)
        buffer = ''
        depth = 0
      }
    }
    if (buffer) merged.push(buffer)
    return merged.join('\n')
  }
  if (typeof val === 'object') return JSON.stringify(val)
  return String(val)
}

function extractAnnotationFields(obj) {
  if (!obj || typeof obj !== 'object' || Array.isArray(obj)) return null
  if ('cut' in obj || 'element' in obj || 'relation' in obj || 'diagram' in obj) {
    return {
      cut: sectionToString(obj.cut, false),
      element: sectionToString(obj.element, false),
      relation: sectionToString(obj.relation, true),
      diagram: sectionToString(obj.diagram, true)
    }
  }
  const nested = obj.standard || obj.answer || obj.content
  if (nested && typeof nested === 'object' && !Array.isArray(nested)) {
    return extractAnnotationFields(nested)
  }
  return null
}

/**
 * 解析作答或标准答案的标注载荷，兼容 JSON 字符串、对象与纯文本。
 */
export function parseAnnotationPayload(raw, questionType = '') {
  const typeIsAnnotation = isAnnotationTypeLabel(questionType)
  if (raw == null || raw === '') {
    return { isAnnotation: typeIsAnnotation, cut: '', element: '', relation: '', diagram: '', rawText: '' }
  }
  if (typeof raw === 'object') {
    const fields = extractAnnotationFields(raw)
    if (fields) {
      return { isAnnotation: true, ...fields, rawText: JSON.stringify(raw) }
    }
    const rawText = JSON.stringify(raw)
    return { isAnnotation: typeIsAnnotation, cut: typeIsAnnotation ? sectionToString(raw) : '', element: '', relation: '', diagram: '', rawText }
  }
  const text = String(raw).trim()
  if (!text) {
    return { isAnnotation: typeIsAnnotation, cut: '', element: '', relation: '', diagram: '', rawText: '' }
  }
  if (text.startsWith('{') || text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text)
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        const fields = extractAnnotationFields(parsed)
        if (fields) {
          return { isAnnotation: true, ...fields, rawText: text }
        }
      }
      if (Array.isArray(parsed) && String(questionType || '').includes('切割')) {
        return { isAnnotation: true, cut: parsed.join('\n'), element: '', relation: '', diagram: '', rawText: text }
      }
    } catch (e) { /* 回退到纯文本处理 */ }
  }
  return {
    isAnnotation: typeIsAnnotation,
    cut: String(questionType || '').includes('切割') ? text : '',
    element: String(questionType || '').includes('要素') ? text : '',
    relation: String(questionType || '').includes('关系') ? text : '',
    diagram: '',
    rawText: text
  }
}

/**
 * 判断某道作答明细是否应以标注对照视图展示。
 */
export function isAnnotationQuestionType(questionType, studentAnswer, standardAnswer) {
  if (isAnnotationTypeLabel(questionType)) return true
  return parseAnnotationPayload(studentAnswer, questionType).isAnnotation
    || parseAnnotationPayload(standardAnswer, questionType).isAnnotation
}

/**
 * 将关系表达式规范化为统一格式（如 "S(P1、P2)" -> "S(P1,P2)"）用于语义比对。
 */
export function normalizeRelationCanonical(expr) {
  const parsed = parseRelationObject(expr)
  if (parsed.type && parsed.members.length) {
    return `${parsed.type}(${parsed.members.join(',')})`
  }
  return String(expr || '').trim().replace(/\s+/g, '').replace(/[，、]/g, ',').toUpperCase()
}

function parseRawCutNumbers(raw) {
  const list = Array.isArray(raw) ? raw : String(raw || '').split(/[\r\n,，;；、\s]+/)
  const unique = new Set()
  for (const item of list) {
    const trimmed = String(item == null ? '' : item).trim()
    if (!trimmed || !/^\d+$/.test(trimmed)) continue
    const num = Number(trimmed)
    if (Number.isInteger(num) && num > 0) unique.add(num)
  }
  return Array.from(unique).sort((a, b) => a - b)
}

function buildSideAnnotationModel(payload, sourceText, nonPropCodes) {
  const hasSource = String(sourceText || '').length > 0
  const rawCuts = parseRawCutNumbers(payload.cut)
  const cutIndexes = hasSource ? parseCutIndexes(rawCuts, sourceText.length) : rawCuts
  const outOfRangeCuts = hasSource ? rawCuts.filter((n) => n >= sourceText.length) : []
  const rangeMap = hasSource ? hydrateRangeTypesFromText(sourceText, cutIndexes, payload.element, nonPropCodes) : {}
  const segments = hasSource ? buildCutSegments(sourceText, cutIndexes, rangeMap, nonPropCodes) : []
  const segmentById = new Map()
  for (const seg of segments) {
    if (seg.propLabel) segmentById.set(String(seg.propLabel).toUpperCase(), seg)
    segmentById.set(`SEG${seg.index}`, seg)
  }
  const { propMap, segMap } = parseElementTokens(payload.element)
  const rawElementTokens = [
    ...Array.from(propMap.entries()).map(([k, v]) => ({ key: k, type: v })),
    ...Array.from(segMap.entries()).map(([idx, v]) => ({ key: `@seg${idx}`, type: v }))
  ]
  const relations = buildRelationObjects(payload.relation).map((rel) => {
    const memberSnippets = rel.members.map((m) => {
      const seg = segmentById.get(String(m || '').toUpperCase())
      return { id: m, text: seg ? seg.text : '', elementType: seg ? seg.elementType : '' }
    })
    return { ...rel, canonical: normalizeRelationCanonical(rel.formal), memberSnippets }
  })

  let customDiagrams = null
  const diagramRaw = String(payload.diagram || '').trim()
  if (diagramRaw.startsWith('[') || diagramRaw.startsWith('{')) {
    try {
      const parsed = JSON.parse(diagramRaw)
      if (Array.isArray(parsed) && parsed.some((d) => d && Array.isArray(d.nodes))) customDiagrams = parsed
      else if (parsed && Array.isArray(parsed.nodes)) customDiagrams = [parsed]
    } catch (e) { /* 按文本关系表达式处理 */ }
  }
  const diagramExprs = customDiagrams
    ? []
    : parseRelationTokens(diagramRaw).map((expr) => ({ formal: expr, canonical: normalizeRelationCanonical(expr) }))
  const diagrams = customDiagrams || buildAutoDiagram(diagramRaw || payload.relation, segments)

  return {
    payload,
    cutIndexes,
    outOfRangeCuts,
    segments,
    rawElementTokens,
    relations,
    diagramExprs,
    diagrams
  }
}

/**
 * 对比学生作答与标准答案，生成按 切分/要素/关系/图示 分维度的可视化差异模型。
 */
export function compareAnnotationAnswers({
  sourceText = '',
  studentAnswer = '',
  standardAnswer = '',
  questionType = '',
  nonPropCodes = DEFAULT_NON_PROP_SET
} = {}) {
  const src = String(sourceText || '')
  const hasSource = src.length > 0
  const studentPayload = parseAnnotationPayload(studentAnswer, questionType)
  const hasStandard = standardAnswer != null && String(standardAnswer).trim() !== ''
  const standardPayload = hasStandard ? parseAnnotationPayload(standardAnswer, questionType) : null

  const student = buildSideAnnotationModel(studentPayload, src, nonPropCodes)
  const standard = standardPayload ? buildSideAnnotationModel(standardPayload, src, nonPropCodes) : null

  const typeStr = String(questionType || '')
  const dimensions = {
    cut: true,
    element: /要素|关系|综合/.test(typeStr) || Boolean(studentPayload.element || standardPayload?.element),
    relation: /关系|综合/.test(typeStr) || Boolean(studentPayload.relation || standardPayload?.relation),
    diagram: /综合|图示/.test(typeStr) || Boolean(studentPayload.diagram || standardPayload?.diagram)
  }

  if (!hasStandard || !standard) {
    student.segments.forEach((s) => { s.cutStatus = 'pending'; s.elementStatus = 'pending' })
    student.relations.forEach((r) => { r.status = 'pending' })
    student.diagramExprs.forEach((d) => { d.status = 'pending' })
    return {
      hasStandard: false,
      hasSource,
      dimensions,
      student,
      standard: null,
      summary: {
        cut: { status: 'pending', matchedCuts: [], studentOnlyCuts: [], standardOnlyCuts: [] },
        element: { status: 'pending', matchedCount: 0, mismatchCount: 0 },
        relation: { status: 'pending', matchedCount: 0, studentOnlyCount: 0, standardOnlyCount: 0 },
        diagram: { status: 'pending', matchedCount: 0, studentOnlyCount: 0, standardOnlyCount: 0 },
        hasAnyDiff: false
      }
    }
  }

  // 1. 切分对照（包含越界下标也一并纳入切分点集合对比，避免漏报差异）
  const stuCutAll = Array.from(new Set([...student.cutIndexes, ...student.outOfRangeCuts])).sort((a, b) => a - b)
  const stdCutAll = Array.from(new Set([...standard.cutIndexes, ...standard.outOfRangeCuts])).sort((a, b) => a - b)
  const stuCutSet = new Set(stuCutAll)
  const stdCutSet = new Set(stdCutAll)
  const matchedCuts = stuCutAll.filter((n) => stdCutSet.has(n))
  const studentOnlyCuts = stuCutAll.filter((n) => !stdCutSet.has(n))
  const standardOnlyCuts = stdCutAll.filter((n) => !stuCutSet.has(n))
  const cutStatus = studentOnlyCuts.length === 0 && standardOnlyCuts.length === 0 ? 'match' : 'diff'

  // 2. 片段与要素对齐状态
  const stdSegByKey = new Map(standard.segments.map((s) => [s.key, s]))
  const stuSegByKey = new Map(student.segments.map((s) => [s.key, s]))

  let elMatched = 0
  let elMismatch = 0
  let stuBoundaryDiff = 0
  let stdBoundaryDiff = 0

  student.segments.forEach((seg) => {
    const peer = stdSegByKey.get(seg.key)
    seg.cutStatus = peer ? 'match' : 'diff'
    if (!peer) {
      seg.elementStatus = 'boundary_diff'
      seg.counterpartType = ''
      stuBoundaryDiff++
    } else if ((seg.elementType || '') === (peer.elementType || '')) {
      seg.elementStatus = 'match'
      seg.counterpartType = peer.elementType || ''
      elMatched++
    } else {
      seg.elementStatus = 'mismatch'
      seg.counterpartType = peer.elementType || ''
      elMismatch++
    }
  })

  standard.segments.forEach((seg) => {
    const peer = stuSegByKey.get(seg.key)
    seg.cutStatus = peer ? 'match' : 'diff'
    if (!peer) {
      seg.elementStatus = 'boundary_diff'
      seg.counterpartType = ''
      stdBoundaryDiff++
    } else if ((seg.elementType || '') === (peer.elementType || '')) {
      seg.elementStatus = 'match'
      seg.counterpartType = peer.elementType || ''
    } else {
      seg.elementStatus = 'mismatch'
      seg.counterpartType = peer.elementType || ''
    }
  })

  let elementStatus = 'match'
  if (hasSource) {
    elementStatus = (elMismatch === 0 && stuBoundaryDiff === 0 && stdBoundaryDiff === 0) ? 'match' : 'diff'
  } else {
    const stuElNorm = student.rawElementTokens.map((t) => `${t.key}:${t.type}`).sort().join('|')
    const stdElNorm = standard.rawElementTokens.map((t) => `${t.key}:${t.type}`).sort().join('|')
    elementStatus = stuElNorm === stdElNorm ? 'match' : 'diff'
  }

  // 3. 关系对照
  const stdRelSet = new Set(standard.relations.map((r) => r.canonical))
  const stuRelSet = new Set(student.relations.map((r) => r.canonical))
  let relMatched = 0
  let relExtra = 0
  let relMissing = 0
  student.relations.forEach((r) => {
    if (stdRelSet.has(r.canonical)) { r.status = 'match'; relMatched++ }
    else { r.status = 'extra'; relExtra++ }
  })
  standard.relations.forEach((r) => {
    if (stuRelSet.has(r.canonical)) r.status = 'match'
    else { r.status = 'missing'; relMissing++ }
  })
  const relationStatus = relExtra === 0 && relMissing === 0 ? 'match' : 'diff'

  // 4. 图示对照
  const stdDiaSet = new Set(standard.diagramExprs.map((d) => d.canonical))
  const stuDiaSet = new Set(student.diagramExprs.map((d) => d.canonical))
  let diaMatched = 0
  let diaExtra = 0
  let diaMissing = 0
  student.diagramExprs.forEach((d) => {
    if (stdDiaSet.has(d.canonical)) { d.status = 'match'; diaMatched++ }
    else { d.status = 'extra'; diaExtra++ }
  })
  standard.diagramExprs.forEach((d) => {
    if (stuDiaSet.has(d.canonical)) d.status = 'match'
    else { d.status = 'missing'; diaMissing++ }
  })
  const diagramRawEqual = String(studentPayload.diagram || '').trim() === String(standardPayload.diagram || '').trim()
  const diagramStatus = (student.diagramExprs.length || standard.diagramExprs.length)
    ? (diaExtra === 0 && diaMissing === 0 ? 'match' : 'diff')
    : (diagramRawEqual ? 'match' : 'diff')

  const hasAnyDiff = (dimensions.cut && cutStatus === 'diff')
    || (dimensions.element && elementStatus === 'diff')
    || (dimensions.relation && relationStatus === 'diff')
    || (dimensions.diagram && diagramStatus === 'diff')

  return {
    hasStandard: true,
    hasSource,
    dimensions,
    student,
    standard,
    summary: {
      cut: { status: cutStatus, matchedCuts, studentOnlyCuts, standardOnlyCuts },
      element: { status: elementStatus, matchedCount: elMatched, mismatchCount: elMismatch, stuBoundaryDiff, stdBoundaryDiff },
      relation: { status: relationStatus, matchedCount: relMatched, studentOnlyCount: relExtra, standardOnlyCount: relMissing },
      diagram: { status: diagramStatus, matchedCount: diaMatched, studentOnlyCount: diaExtra, standardOnlyCount: diaMissing },
      hasAnyDiff
    }
  }
}

/**
 * 基于原文区间重叠为复盘工作台生成「切分与要素」合并对照行（切分顺延仍判一致，切分与要素独立判定）。
 */
export function buildSegElementComparisonRows({
  studentSegments = [],
  standardSegments = [],
  hasStandard = false
} = {}) {
  return (studentSegments || []).map((stu) => {
    if (!hasStandard) {
      return {
        idx: stu.index,
        stu,
        overlaps: [],
        cutStatus: 'neutral',
        cutLabel: '已切分',
        elStatus: 'neutral',
        elLabel: '已标注'
      }
    }
    const overlaps = (standardSegments || []).filter((s) => s.end > stu.start && s.start < stu.end)
    let cutStatus = 'err'
    let cutLabel = '边界不同'
    if (overlaps.length === 1) {
      const s0 = overlaps[0]
      if (s0.start === stu.start && s0.end === stu.end) {
        cutStatus = 'ok'
        cutLabel = '✓ 一致'
      } else if (s0.start <= stu.start && stu.end <= s0.end) {
        cutStatus = 'err'
        cutLabel = '切分过细'
      }
    } else if (overlaps.length >= 2) {
      const first = overlaps[0]
      const last = overlaps[overlaps.length - 1]
      if (stu.start <= first.start && stu.end >= last.end) {
        cutStatus = 'miss'
        cutLabel = `切分过粗（${overlaps.length}段合并）`
      } else {
        cutStatus = 'err'
        cutLabel = '边界交错'
      }
    }

    const stuType = String(stu.elementType || '').trim()
    const elMatched = overlaps.length > 0
      && overlaps.every((s) => String(s.elementType || '').trim() === stuType)
    return {
      idx: stu.index,
      stu,
      overlaps,
      cutStatus,
      cutLabel,
      elStatus: elMatched ? 'ok' : 'err',
      elLabel: elMatched ? '✓ 一致' : '✗ 不同'
    }
  })
}

const DEFAULT_REL_NAMES = {
  S: '支持关系',
  A: '反对关系',
  J: '组合关系',
  M: '匹配关系',
  I: '同一关系'
}

function indexSegmentsById(segments = []) {
  const map = new Map()
  for (const seg of segments || []) {
    if (!seg) continue
    if (seg.propLabel) map.set(String(seg.propLabel).toUpperCase(), seg)
    if (seg.index != null) map.set(`SEG${seg.index}`, seg)
  }
  return map
}

function resolveRelationMembers(rel, segById) {
  return (rel?.members || []).map((id) => {
    const seg = segById.get(String(id || '').toUpperCase()) || null
    return {
      id: String(id || '').toUpperCase(),
      seg,
      segIndex: seg ? seg.index : null,
      text: seg ? seg.text : ''
    }
  })
}

function canBipartiteMatch(stuMappedList, stdSegIndexes, pos = 0, used = new Set()) {
  if (pos >= stuMappedList.length) return true
  for (let i = 0; i < stdSegIndexes.length; i++) {
    if (used.has(i)) continue
    const targetIdx = stdSegIndexes[i]
    if (targetIdx != null && stuMappedList[pos].includes(targetIdx)) {
      used.add(i)
      if (canBipartiteMatch(stuMappedList, stdSegIndexes, pos + 1, used)) return true
      used.delete(i)
    }
  }
  return false
}

/**
 * 基于原文区间映射比对学生关系与标准关系：命中同类型同方向（或无序组合）对应段即判为绿色“✓ 一致”。
 */
export function buildMappedRelationRows({
  studentRelations = [],
  standardRelations = [],
  studentSegments = [],
  standardSegments = [],
  hasStandard = false,
  multiRelationCodes = ['J', 'I'],
  relationNames = {}
} = {}) {
  const stuSegMap = indexSegmentsById(studentSegments)
  const stdSegMap = indexSegmentsById(standardSegments)
  const multiSet = new Set((multiRelationCodes || ['J', 'I']).map((c) => String(c || '').toUpperCase()))
  const hasBothSegments = (studentSegments || []).length > 0 && (standardSegments || []).length > 0

  const labelForType = (code) => {
    const upper = String(code || '').trim().toUpperCase()
    const name = relationNames[upper] || relationNames[upper.toLowerCase()] || DEFAULT_REL_NAMES[upper] || ''
    return upper ? (name ? `${upper} · ${name}` : upper) : '关系'
  }

  const overlapsStuToStd = (member) => {
    if (!member?.seg) return []
    return (standardSegments || [])
      .filter((s) => s.end > member.seg.start && s.start < member.seg.end)
      .map((s) => s.index)
  }
  const overlapsStdToStu = (member) => {
    if (!member?.seg) return []
    return (studentSegments || [])
      .filter((s) => s.end > member.seg.start && s.start < member.seg.end)
      .map((s) => s.index)
  }

  const stuEntries = (studentRelations || []).map((rel) => ({
    ...rel,
    resolvedMembers: resolveRelationMembers(rel, stuSegMap)
  }))

  if (!hasStandard) {
    return stuEntries.map((stu) => ({
      typeCode: stu.type,
      typeLabel: labelForType(stu.type),
      stu,
      std: null,
      status: 'neutral',
      label: '已标注',
      stuSegIndexes: Array.from(new Set(stu.resolvedMembers.map((m) => m.segIndex).filter((n) => n != null))),
      stdSegIndexes: []
    }))
  }

  const stdEntries = (standardRelations || []).map((rel) => ({
    ...rel,
    resolvedMembers: resolveRelationMembers(rel, stdSegMap)
  }))

  const matchedStdSet = new Set()
  const rows = []

  const isMatched = (stu, std) => {
    if (String(stu.type || '').toUpperCase() !== String(std.type || '').toUpperCase()) return false
    if (stu.resolvedMembers.length !== std.resolvedMembers.length || !stu.resolvedMembers.length) return false
    if (!hasBothSegments) {
      return stu.canonical === std.canonical
    }
    const stuMappedList = stu.resolvedMembers.map(overlapsStuToStd)
    const stdSegIndexes = std.resolvedMembers.map((m) => m.segIndex)
    if (multiSet.has(String(stu.type || '').toUpperCase())) {
      return canBipartiteMatch(stuMappedList, stdSegIndexes)
    }
    return stdSegIndexes.every((targetIdx, mi) => targetIdx != null && stuMappedList[mi].includes(targetIdx))
  }

  stuEntries.forEach((stu) => {
    const matchIdx = stdEntries.findIndex((std, idx) => !matchedStdSet.has(idx) && isMatched(stu, std))
    if (matchIdx >= 0) {
      matchedStdSet.add(matchIdx)
      const std = stdEntries[matchIdx]
      rows.push({
        typeCode: stu.type,
        typeLabel: labelForType(stu.type),
        stu,
        std,
        status: 'ok',
        label: '✓ 一致',
        stuSegIndexes: Array.from(new Set(stu.resolvedMembers.map((m) => m.segIndex).filter((n) => n != null))),
        stdSegIndexes: Array.from(new Set(std.resolvedMembers.map((m) => m.segIndex).filter((n) => n != null)))
      })
    } else {
      rows.push({
        typeCode: stu.type,
        typeLabel: labelForType(stu.type),
        stu,
        std: null,
        status: 'err',
        label: '多余关系',
        stuSegIndexes: Array.from(new Set(stu.resolvedMembers.map((m) => m.segIndex).filter((n) => n != null))),
        stdSegIndexes: Array.from(new Set(stu.resolvedMembers.flatMap(overlapsStuToStd)))
      })
    }
  })

  stdEntries.forEach((std, idx) => {
    if (matchedStdSet.has(idx)) return
    rows.push({
      typeCode: std.type,
      typeLabel: labelForType(std.type),
      stu: null,
      std,
      status: 'miss',
      label: '作答遗漏',
      stuSegIndexes: Array.from(new Set(std.resolvedMembers.flatMap(overlapsStdToStu))),
      stdSegIndexes: Array.from(new Set(std.resolvedMembers.map((m) => m.segIndex).filter((n) => n != null)))
    })
  })

  return rows
}
