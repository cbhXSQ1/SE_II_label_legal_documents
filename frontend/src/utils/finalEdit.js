// 最终确认阶段的编辑辅助函数：拆分/合并要素并同步重映射关系与图示节点。
// 全部为纯函数，便于单元测试；保持段落文本拼接后与原文严格一致。

export const RELATION_TYPE_OPTIONS = [
  { code: 'S', name: '支持关系' },
  { code: 'A', name: '反对关系' },
  { code: 'J', name: '组合关系' },
  { code: 'M', name: '匹配关系' },
  { code: 'I', name: '同一关系' }
]

/**
 * 判断任务的有效最终确认仲裁员是否为当前账号。
 * 兼容旧数据/Mock：finalReviewerId 与 arbiterId 都缺失时放行。
 */
export function matchesFinalReviewer(task, accountId) {
  if (!task || typeof task !== 'object') return true
  const reviewerId = task.finalReviewerId || task.arbiterId
  if (!reviewerId) return true
  if (accountId === null || accountId === undefined || accountId === '') return false
  return String(reviewerId) === String(accountId)
}

export function effectiveFinalReviewerId(task) {
  if (!task || typeof task !== 'object') return ''
  return String(task.finalReviewerId || task.arbiterId || '')
}

export function formatRelationFormal(type, members) {
  const code = String(type || 'S').trim().toUpperCase() || 'S'
  const list = (Array.isArray(members) ? members : [])
    .map((item) => String(item ?? '').trim())
    .filter(Boolean)
  return `${code}(${list.join(', ')})`
}

export function normalizeSegmentForEdit(segment, index = 0) {
  const raw = segment && typeof segment === 'object' ? segment : {}
  const start = Number(raw.start)
  const end = Number(raw.end)
  const row = {
    id: String(raw.id ?? `P${index + 1}`),
    text: String(raw.text ?? ''),
    type: String(raw.type ?? ''),
    subtype: String(raw.subtype ?? ''),
    proposition: raw.proposition === true || raw.proposition === 'true' || raw.proposition === 1,
    reason: String(raw.reason ?? ''),
    difficultQuestion: String(raw.difficultQuestion ?? '')
  }
  if (Number.isFinite(start) && Number.isFinite(end) && start >= 0 && end >= start) {
    row.start = Math.trunc(start)
    row.end = Math.trunc(end)
  }
  return row
}

export function normalizeSegmentsForEdit(segments) {
  return (Array.isArray(segments) ? segments : []).map((seg, index) => normalizeSegmentForEdit(seg, index))
}

function relationMembersOf(raw) {
  const candidates = [raw?.members, raw?.elementIds, raw?.memberIds]
  for (const value of candidates) {
    if (!Array.isArray(value)) continue
    return value
      .map((item) => String(item && typeof item === 'object' ? (item.id ?? item.nodeId ?? '') : (item ?? '')).trim())
      .filter(Boolean)
  }
  return []
}

export function normalizeRelationForEdit(relation, index = 0) {
  const raw = relation && typeof relation === 'object' ? relation : {}
  const formal = String(raw.formal ?? raw.formalExpression ?? '')
  const parsedType = (formal.match(/^\s*([A-Za-z]+)/) || [])[1] || ''
  const type = String(raw.type || parsedType || 'S').trim().toUpperCase() || 'S'
  const members = []
  for (const member of relationMembersOf(raw)) {
    if (!members.includes(member)) members.push(member)
  }
  return {
    id: String(raw.id ?? raw.relationId ?? raw.relationNo ?? `R${index + 1}`),
    type,
    members,
    formal: formatRelationFormal(type, members)
  }
}

export function normalizeRelationsForEdit(relations) {
  return (Array.isArray(relations) ? relations : []).map((rel, index) => normalizeRelationForEdit(rel, index))
}

export function cloneDiagramForEdit(diagrams, segments = []) {
  const typeMap = Object.fromEntries((segments || []).map((seg) => [String(seg?.id ?? ''), String(seg?.type ?? '')]))
  return (Array.isArray(diagrams) ? diagrams : []).filter(Boolean).map((raw, index) => {
    const dg = raw && typeof raw === 'object' ? raw : {}
    const nodes = (Array.isArray(dg.nodes) ? dg.nodes : [])
      .filter((node) => node && typeof node === 'object')
      .map((node) => {
        const id = String(node.id ?? `P${index + 1}`)
        return {
          ...node,
          id,
          type: String(node.type || typeMap[id] || ''),
          x: Number.isFinite(Number(node.x)) ? Number(node.x) : 0,
          y: Number.isFinite(Number(node.y)) ? Number(node.y) : 0
        }
      })
    const relNodes = (Array.isArray(dg.relNodes) ? dg.relNodes : [])
      .filter((node) => node && typeof node === 'object')
      .map((node, i) => ({
        ...node,
        id: String(node.id ?? `rn${i + 1}`),
        type: String(node.type || ''),
        kind: String(node.kind || ''),
        x: Number.isFinite(Number(node.x)) ? Number(node.x) : 0,
        y: Number.isFinite(Number(node.y)) ? Number(node.y) : 0
      }))
    const edges = (Array.isArray(dg.edges) ? dg.edges : [])
      .filter((edge) => edge && typeof edge === 'object')
      .map((edge) => ({
        ...edge,
        from: String(edge.from ?? ''),
        to: String(edge.to ?? ''),
        type: String(edge.type || ''),
        arrow: !!edge.arrow
      }))
    const hasLayoutVersion = dg.layoutVersion !== null && dg.layoutVersion !== undefined && Number.isFinite(Number(dg.layoutVersion))
    return {
      ...dg,
      id: String(dg.id || dg.diagramId || `dg${index + 1}`),
      title: String(dg.title || dg.name || `论证图示 ${index + 1}`),
      // 旧图示缺少 layoutVersion 时保留旧坐标缩放语义（ArgumentDiagram 对非 2 版本按旧坐标放大）
      layoutVersion: hasLayoutVersion ? Number(dg.layoutVersion) : 1,
      nodes,
      relNodes,
      edges
    }
  })
}

export function createFinalEditState(result) {
  const segments = normalizeSegmentsForEdit(result?.segments)
  const relations = normalizeRelationsForEdit(result?.relations)
  const diagram = cloneDiagramForEdit(result?.diagram, segments)
  return { segments, relations, diagram }
}

function normalizeBaseSegments(segments) {
  return (Array.isArray(segments) ? segments : []).map((seg, index) => ({
    ...(seg && typeof seg === 'object' ? seg : {}),
    id: String(seg?.id ?? `P${index + 1}`),
    text: String(seg?.text ?? '')
  }))
}

function toOffset(value) {
  const num = Number(value)
  return value !== null && value !== undefined && value !== '' && Number.isFinite(num) && num >= 0
    ? Math.trunc(num)
    : null
}

/**
 * 解析原文与段落区间：编辑允许存在未切分原文（gap），此时段落区间不再连续。
 * 优先使用段落上保留的 start/end；旧数据缺少或失效时按顺序在原文中定位文本。
 */
function resolveSourceAndRanges(segments, sourceText = null) {
  const list = normalizeBaseSegments(segments)
  const hasExplicitSource = typeof sourceText === 'string'
  const source = hasExplicitSource ? sourceText : list.map((seg) => seg.text).join('')
  let cursor = 0
  const ranges = list.map((seg, index) => {
    const text = String(seg.text ?? '')
    let start = toOffset(seg.start)
    let end = toOffset(seg.end)
    if (start === null || end === null || end < start || end > source.length || source.slice(start, end) !== text) {
      const found = text ? source.indexOf(text, cursor) : -1
      if (found >= 0) {
        start = found
        end = found + text.length
      } else {
        start = Math.min(cursor, source.length)
        end = Math.min(source.length, start + text.length)
      }
    }
    cursor = Math.max(cursor, end)
    return { seg: { ...seg, start, end }, index, start, end, text }
  })
  return { source, list, ranges }
}

/** 计算原文中未被任何段落覆盖的区间（含前后与中间未切分原文）。 */
export function findUncoveredRanges(segments, sourceText = '') {
  const source = String(sourceText ?? '')
  if (!source) return []
  const { ranges } = resolveSourceAndRanges(segments, source)
  const list = ranges
    .filter((range) => range.end > range.start)
    .sort((a, b) => a.start - b.start)
  const gaps = []
  let cursor = 0
  for (const range of list) {
    const start = Math.max(cursor, range.start)
    const end = Math.min(source.length, range.end)
    if (start >= end) continue
    if (start > cursor) {
      gaps.push({ start: cursor, end: start, text: source.slice(cursor, start) })
    }
    cursor = Math.max(cursor, end)
  }
  if (cursor < source.length) {
    gaps.push({ start: cursor, end: source.length, text: source.slice(cursor) })
  }
  return gaps
}

/** 生成原文渲染片段：已切分段落带 segment，未切分原文为普通 gap。 */
export function buildDocumentParts(segments, sourceText = '') {
  const source = String(sourceText ?? '')
  if (!source) return []
  const { ranges } = resolveSourceAndRanges(segments, source)
  const list = ranges
    .filter((range) => range.end > range.start)
    .sort((a, b) => a.start - b.start)
  const parts = []
  let cursor = 0
  for (const range of list) {
    const start = Math.max(cursor, range.start)
    const end = Math.min(source.length, range.end)
    if (end <= start) continue
    if (start > cursor) {
      parts.push({ key: `gap-${cursor}`, text: source.slice(cursor, start), segment: null })
    }
    parts.push({
      key: `${range.seg.id}-${start}`,
      text: source.slice(start, end),
      segment: { ...range.seg, start, end }
    })
    cursor = end
  }
  if (cursor < source.length) {
    parts.push({ key: `gap-${cursor}`, text: source.slice(cursor), segment: null })
  }
  return parts
}

function renumberSegments(list) {
  return list.map((seg, index) => ({ ...seg, id: `P${index + 1}` }))
}

/**
 * 重映射关系成员并重算 formal。成员去重；可选择删除退化关系（成员不足 2 个）
 * 并级联清理由此产生的悬空引用。
 */
export function remapRelations(relations, idMap = {}, options = {}) {
  const dropInvalid = options.dropInvalid === true
  const map = idMap && typeof idMap === 'object' ? idMap : {}
  const has = (key) => Object.prototype.hasOwnProperty.call(map, key)
  let result = (Array.isArray(relations) ? relations : []).map((rel, index) => {
    const raw = rel && typeof rel === 'object' ? rel : {}
    const type = String(raw.type || 'S').trim().toUpperCase() || 'S'
    const members = []
    for (const item of (Array.isArray(raw.members) ? raw.members : [])) {
      const key = String(item ?? '').trim()
      if (!key) continue
      const mapped = has(key) ? map[key] : key
      if (!members.includes(mapped)) members.push(mapped)
    }
    return {
      ...raw,
      id: String(raw.id ?? raw.relationId ?? raw.relationNo ?? `R${index + 1}`),
      type,
      members,
      formal: formatRelationFormal(type, members)
    }
  })
  if (!dropInvalid) return result
  let guard = 0
  while (guard < 100) {
    guard += 1
    const removed = new Set()
    result = result.filter((rel) => {
      if (rel.members.length < 2) {
        removed.add(rel.id)
        return false
      }
      return true
    })
    if (!removed.size) break
    result = result.map((rel) => {
      const members = rel.members.filter((member) => !removed.has(member))
      return { ...rel, members, formal: formatRelationFormal(rel.type, members) }
    })
  }
  return result
}

export function splitSegmentIdMap(segments, index) {
  const list = normalizeBaseSegments(segments)
  const map = {}
  list.forEach((seg, i) => {
    const newIndex = i <= index ? i : i + 1
    map[seg.id] = `P${newIndex + 1}`
  })
  return map
}

export function mergeSegmentIdMap(segments, index) {
  const list = normalizeBaseSegments(segments)
  const map = {}
  list.forEach((seg, i) => {
    let newIndex
    if (i <= index) newIndex = i
    else if (i === index + 1) newIndex = index
    else newIndex = i - 1
    map[seg.id] = `P${newIndex + 1}`
  })
  return map
}

/**
 * 在 splitPos（1..len-1）处拆分 index 对应的要素。
 * 段落编号重排为 P1..Pn；原段落编号（及后续编号）在关系成员中同步重映射，
 * 被拆分段落的所有旧引用指向拆分后的第一段，拆分出的第二段获得新编号。
 */
export function splitSegment(segments, relations, index, splitPos) {
  const list = normalizeBaseSegments(segments)
  const target = list[index]
  if (!target) throw new Error('无效的要素索引')
  const text = target.text
  const pos = Number(splitPos)
  if (!Number.isInteger(pos) || pos < 1 || pos >= text.length) {
    throw new Error(`拆分位置必须是 1 到 ${Math.max(0, text.length - 1)} 之间的整数`)
  }
  const first = { ...target, text: text.slice(0, pos) }
  const second = { ...target, text: text.slice(pos) }
  const nextSegments = renumberSegments([
    ...list.slice(0, index),
    first,
    second,
    ...list.slice(index + 1)
  ])
  const idMap = splitSegmentIdMap(list, index)
  const nextRelations = remapRelations(relations, idMap)
  return { segments: nextSegments, relations: nextRelations }
}

/**
 * 合并 index 与其下一段要素（文本直接拼接）。编号重排后，原下一段的所有引用
 * 合并到当前段编号，成员去重；成员不足 2 个的退化关系会被清理。
 */
export function mergeSegment(segments, relations, index) {
  const list = normalizeBaseSegments(segments)
  const target = list[index]
  const next = list[index + 1]
  if (!target || !next) throw new Error('没有可合并的下一个要素')
  const merged = { ...target, text: target.text + next.text }
  const nextSegments = renumberSegments([
    ...list.slice(0, index),
    merged,
    ...list.slice(index + 2)
  ])
  const idMap = mergeSegmentIdMap(list, index)
  const nextRelations = remapRelations(relations, idMap, { dropInvalid: true })
  return { segments: nextSegments, relations: nextRelations }
}

export const mergeWithNext = mergeSegment

/**
 * 要素编号变化后同步重映射图示节点与连线。
 */
export function remapDiagramIds(diagrams, idMap = {}, options = {}) {
  const dedupe = options.dedupeNodes === true
  const map = idMap && typeof idMap === 'object' ? idMap : {}
  const mapId = (id) => {
    const key = String(id ?? '')
    return Object.prototype.hasOwnProperty.call(map, key) ? map[key] : id
  }
  return (Array.isArray(diagrams) ? diagrams : []).filter(Boolean).map((raw) => {
    const dg = raw && typeof raw === 'object' ? raw : {}
    const seen = new Set()
    const nodes = []
    for (const node of (Array.isArray(dg.nodes) ? dg.nodes : [])) {
      if (!node || typeof node !== 'object') continue
      const nextId = mapId(node.id)
      if (dedupe && seen.has(nextId)) continue
      seen.add(nextId)
      nodes.push({ ...node, id: nextId })
    }
    const edges = []
    const edgeKeys = new Set()
    for (const edge of (Array.isArray(dg.edges) ? dg.edges : [])) {
      if (!edge || typeof edge !== 'object') continue
      const from = mapId(edge.from)
      const to = mapId(edge.to)
      if (dedupe && from === to) continue
      const key = `${from}->${to}:${edge.type || ''}`
      if (dedupe && edgeKeys.has(key)) continue
      edgeKeys.add(key)
      edges.push({ ...edge, from, to })
    }
    return {
      ...dg,
      nodes,
      relNodes: (Array.isArray(dg.relNodes) ? dg.relNodes : []).map((node) => ({ ...node })),
      edges
    }
  })
}

export function nextRelationId(relations) {
  const list = Array.isArray(relations) ? relations : []
  const used = new Set(list.map((rel) => String(rel?.id ?? '')).filter(Boolean))
  let max = 0
  for (const id of used) {
    const match = /^R(\d+)$/i.exec(id)
    if (match) max = Math.max(max, Number(match[1]))
  }
  let n = max + 1
  while (used.has(`R${n}`)) n += 1
  return `R${n}`
}

export function createRelation(relations, segments) {
  const list = Array.isArray(relations) ? relations : []
  const segIds = (Array.isArray(segments) ? segments : [])
    .map((seg) => String(seg?.id ?? ''))
    .filter(Boolean)
  const members = segIds.slice(0, 2)
  const id = nextRelationId(list)
  return { id, type: 'S', members, formal: formatRelationFormal('S', members) }
}

function blankSegmentMeta() {
  return {
    type: '',
    subtype: '',
    proposition: false,
    reason: '',
    difficultQuestion: ''
  }
}

function cloneSegmentMeta(seg) {
  if (!seg || typeof seg !== 'object') return blankSegmentMeta()
  const { id: _id, text: _text, start: _start, end: _end, ...rest } = seg
  return { ...blankSegmentMeta(), ...rest }
}

/** 把未切分区间中的纯空白并入相邻段落，避免换行/空格形成无意义缺口。 */
function absorbWhitespaceGaps(drafts, source) {
  const ordered = [...drafts].sort((a, b) => a.start - b.start)
  const gaps = []
  let cursor = 0
  for (const draft of ordered) {
    if (draft.start > cursor) gaps.push({ start: cursor, end: draft.start })
    cursor = Math.max(cursor, draft.end)
  }
  if (cursor < source.length) gaps.push({ start: cursor, end: source.length })
  for (const gap of gaps) {
    if (gap.end <= gap.start || source.slice(gap.start, gap.end).trim()) continue
    const prev = ordered.find((draft) => draft.end === gap.start)
    const next = ordered.find((draft) => draft.start === gap.end)
    if (prev) {
      prev.end = gap.end
    } else if (next) {
      next.start = gap.start
    }
  }
  return ordered
}

function identityIdMap(list) {
  return Object.fromEntries(list.map((seg) => [seg.id, seg.id]))
}

/**
 * 把拖选区间 [start, end) 的边界作为新切分边界（对齐标注员工作台）：
 * - 仅选区本身成为新的独立段落（若覆盖已有段落则继承其要素元数据）；
 * - 与选区重叠的旧段落被移除，选区之前/之后未选中的原文保持未切分，
 *   不会自动生成段落或要素；
 * - 若选区落在已有段落之外（未切分原文），新段落不带任何要素元数据；
 * - 不改写任何文字；纯空白缺口自动并入相邻段落；
 * - 重编号 P1..Pn，重映射关系成员（旧段 -> 覆盖它的新段或保留段）并清理失效关系。
 */
export function recutBySelection(segments, relations, start, end, sourceText = null) {
  const relList = Array.isArray(relations) ? relations : []
  const original = normalizeBaseSegments(segments)
  const { source, ranges } = resolveSourceAndRanges(segments, sourceText)
  const total = source.length
  const s = Number(start)
  const e = Number(end)
  if (!Number.isInteger(s) || !Number.isInteger(e) || s < 0 || e > total || e <= s) {
    throw new Error('选区无效，无法切分')
  }
  if (!total) throw new Error('原文为空，无法切分')
  const nonEmptyRanges = ranges.filter((range) => range.end > range.start)
  const overlapping = nonEmptyRanges.filter((range) => range.start < e && range.end > s)
  const unchanged = overlapping.length === 1
    && overlapping[0].start === s
    && overlapping[0].end === e
  if (unchanged) {
    return {
      segments: original,
      relations: relList,
      changed: false,
      idMap: identityIdMap(original),
      createdId: overlapping[0].seg.id,
      removedRelations: 0
    }
  }
  const kept = nonEmptyRanges
    .filter((range) => !(range.start < e && range.end > s))
    .map((range) => ({
      seg: { ...range.seg, start: range.start, end: range.end },
      start: range.start,
      end: range.end,
      isNew: false
    }))
  const owner = overlapping.find((range) => range.start <= s && range.end >= e) || overlapping[0] || null
  const drafts = [
    ...kept,
    {
      seg: { ...cloneSegmentMeta(owner?.seg), text: source.slice(s, e) },
      start: s,
      end: e,
      isNew: true
    }
  ]
  const ordered = absorbWhitespaceGaps(drafts, source)
  let createdId = ''
  const keptIdByOldId = new Map()
  const nextSegments = ordered.map((draft, index) => {
    const id = `P${index + 1}`
    if (draft.isNew) createdId = id
    else keptIdByOldId.set(String(draft.seg.id), id)
    return {
      ...draft.seg,
      id,
      text: source.slice(draft.start, draft.end),
      start: draft.start,
      end: draft.end
    }
  })
  const idMap = {}
  for (const range of ranges) {
    const oldId = String(range.seg.id)
    if (keptIdByOldId.has(oldId)) {
      idMap[range.seg.id] = keptIdByOldId.get(oldId)
    } else if (overlapping.some((item) => item.seg.id === range.seg.id) || createdId) {
      idMap[range.seg.id] = createdId || nextSegments[0]?.id || ''
    } else {
      idMap[range.seg.id] = nextSegments[0]?.id || ''
    }
  }
  const nextRelations = remapRelations(relList, idMap, { dropInvalid: true })
  const removedRelations = Math.max(0, relList.length - nextRelations.length)
  return {
    segments: nextSegments,
    relations: nextRelations,
    changed: true,
    idMap,
    createdId,
    removedRelations
  }
}

/**
 * 合并多选（必须为相邻且连续）的段落为一段；重编号、重映射关系并清理失效关系。
 * 若所选段落之间存在未切分原文，合并后的段落文本会按原文区间一并包含（与标注员合并一致）。
 */
export function mergeSelected(segments, relations, indexes, sourceText = null) {
  const relList = Array.isArray(relations) ? relations : []
  const original = normalizeBaseSegments(segments)
  const { source, ranges } = resolveSourceAndRanges(segments, sourceText)
  const idxs = [...new Set((Array.isArray(indexes) ? indexes : []).map((value) => Number(value)))]
    .filter((value) => Number.isInteger(value))
    .sort((a, b) => a - b)
  if (idxs.length < 2) throw new Error('请至少选择两个段落进行合并')
  for (let i = 0; i < idxs.length; i += 1) {
    const index = idxs[i]
    if (index < 0 || index >= ranges.length) throw new Error('合并的段落索引无效')
    if (i > 0 && index !== idxs[i - 1] + 1) throw new Error('只能合并相邻且连续选中的段落')
  }
  const firstIndex = idxs[0]
  const lastIndex = idxs[idxs.length - 1]
  const chosen = idxs.map((index) => ranges[index])
  const first = chosen[0]
  const last = chosen[chosen.length - 1]
  const mergedStart = first.start
  const mergedEnd = last.end
  const merged = {
    ...first.seg,
    text: source.slice(mergedStart, mergedEnd),
    start: mergedStart,
    end: mergedEnd
  }
  const drafts = []
  for (let i = 0; i < firstIndex; i += 1) {
    drafts.push({ seg: { ...ranges[i].seg, start: ranges[i].start, end: ranges[i].end }, start: ranges[i].start, end: ranges[i].end, isNew: false })
  }
  drafts.push({ seg: merged, start: mergedStart, end: mergedEnd, isNew: false, merged: true })
  for (let i = lastIndex + 1; i < ranges.length; i += 1) {
    drafts.push({ seg: { ...ranges[i].seg, start: ranges[i].start, end: ranges[i].end }, start: ranges[i].start, end: ranges[i].end, isNew: false })
  }
  const ordered = drafts.sort((a, b) => a.start - b.start)
  let focusId = ''
  const nextSegments = ordered.map((draft, index) => {
    const id = `P${index + 1}`
    if (draft.merged) focusId = id
    return {
      ...draft.seg,
      id,
      text: source.slice(draft.start, draft.end),
      start: draft.start,
      end: draft.end
    }
  })
  const oldToNewIndex = (index) => {
    if (index < firstIndex) return index
    if (index > lastIndex) return index - (idxs.length - 1)
    return firstIndex
  }
  const idMap = {}
  ranges.forEach((range, index) => {
    idMap[range.seg.id] = `P${oldToNewIndex(index) + 1}`
  })
  const nextRelations = remapRelations(relList, idMap, { dropInvalid: true })
  const removedRelations = Math.max(0, relList.length - nextRelations.length)
  return {
    segments: nextSegments,
    relations: nextRelations,
    changed: true,
    idMap,
    focusId: focusId || `P${firstIndex + 1}`,
    removedRelations
  }
}

const SENTENCE_END_CHARS = new Set(['。', '！', '？', '；', '!', '?', ';', '…'])
const SENTENCE_CLOSERS = new Set(['”', '’', '」', '』', '）', ')', '】', '》', '"', "'"])

function sentenceCutPositions(source) {
  const positions = []
  for (let i = 0; i < source.length; i += 1) {
    if (!SENTENCE_END_CHARS.has(source[i])) continue
    let j = i
    while (j + 1 < source.length
      && (SENTENCE_END_CHARS.has(source[j + 1]) || SENTENCE_CLOSERS.has(source[j + 1]))) {
      j += 1
    }
    const pos = j + 1
    if (pos > 0 && pos < source.length) positions.push(pos)
    i = j
  }
  return [...new Set(positions)].sort((a, b) => a - b)
}

export function hasUncutSentence(text) {
  const source = String(text ?? '')
  if (!source) return false
  return sentenceCutPositions(source).some((pos) => source.slice(pos).trim().length > 0)
}

/**
 * 按句号/分号等句末标点对整篇原文重新切分（仅移动切分边界，不丢失任何字符）。
 * 每个旧段落只有包含其起始位置的首个新片段继承要素元数据，其余新片段为
 * 未标注切分片段（不会自动继承/生成带类型与理由的要素）；旧关系重映射并清理失效关系。
 */
export function autoSentenceSplit(segments, relations, sourceText = null) {
  const relList = Array.isArray(relations) ? relations : []
  const original = normalizeBaseSegments(segments)
  const resolved = resolveSourceAndRanges(segments, sourceText)
  const source = resolved.source
  const allRanges = resolved.ranges
  const total = source.length
  const rawPositions = sentenceCutPositions(source)
  if (!total || !rawPositions.length) {
    return {
      segments: original,
      relations: relList,
      changed: false,
      idMap: identityIdMap(original),
      removedRelations: 0
    }
  }
  const intervals = []
  let prev = 0
  for (const pos of rawPositions) {
    if (pos > prev && pos < total) {
      intervals.push({ start: prev, end: pos })
      prev = pos
    }
  }
  if (prev < total) intervals.push({ start: prev, end: total })
  // 合并纯空白片段，避免出现仅含空白/换行的段落，同时保持全文严格一致
  const mergedIntervals = []
  let carryStart = null
  for (const interval of intervals) {
    const text = source.slice(interval.start, interval.end)
    if (!text.trim()) {
      if (mergedIntervals.length) {
        mergedIntervals[mergedIntervals.length - 1].end = interval.end
      } else if (carryStart === null) {
        carryStart = interval.start
      }
      continue
    }
    mergedIntervals.push({
      start: carryStart !== null ? carryStart : interval.start,
      end: interval.end
    })
    carryStart = null
  }
  if (!mergedIntervals.length) mergedIntervals.push({ start: 0, end: total })
  const oldRanges = allRanges.filter((range) => range.end > range.start)
  const oldBoundaries = [...new Set([0, ...oldRanges.map((range) => range.end)])].sort((a, b) => a - b)
  const newBoundaries = [...new Set([0, ...mergedIntervals.map((range) => range.end)])].sort((a, b) => a - b)
  const unchanged = oldBoundaries.length === newBoundaries.length
    && oldBoundaries.every((value, index) => value === newBoundaries[index])
  if (unchanged) {
    return {
      segments: original,
      relations: relList,
      changed: false,
      idMap: identityIdMap(original),
      removedRelations: 0
    }
  }
  const usedOldIds = new Set()
  const nextSegments = mergedIntervals.map((interval, index) => {
    // 只把旧段元数据交给包含其起始位置的那个新片段；旧段被切成多句时，其余句段保持未标注
    const owner = oldRanges.find((range) => !usedOldIds.has(String(range.seg.id))
      && range.start >= interval.start && range.start < interval.end)
      || oldRanges.find((range) => !usedOldIds.has(String(range.seg.id))
        && range.start < interval.end && range.end > interval.start)
    if (owner) usedOldIds.add(String(owner.seg.id))
    return {
      ...cloneSegmentMeta(owner?.seg),
      id: `P${index + 1}`,
      text: source.slice(interval.start, interval.end),
      start: interval.start,
      end: interval.end
    }
  })
  const idMap = {}
  for (const range of allRanges) {
    const hit = mergedIntervals.find((interval) => range.start >= interval.start && range.start < interval.end)
      || mergedIntervals.find((interval) => interval.start < range.end && interval.end > range.start)
      || mergedIntervals[0]
    if (hit) {
      const targetSeg = nextSegments[mergedIntervals.indexOf(hit)]
      idMap[range.seg.id] = targetSeg.id
    }
  }
  const nextRelations = remapRelations(relList, idMap, { dropInvalid: true })
  const removedRelations = Math.max(0, relList.length - nextRelations.length)
  return {
    segments: nextSegments,
    relations: nextRelations,
    changed: true,
    idMap,
    removedRelations
  }
}

export function relationMemberOptions(segments, relations, currentRelationId = '') {
  const selfId = String(currentRelationId ?? '')
  const options = []
  for (const seg of (Array.isArray(segments) ? segments : [])) {
    const id = String(seg?.id ?? '').trim()
    if (!id) continue
    const text = String(seg?.text ?? '').replace(/\s+/g, ' ').trim()
    options.push({
      value: id,
      label: text ? `${id} · ${text.length > 24 ? text.slice(0, 24) + '…' : text}` : id
    })
  }
  for (const rel of (Array.isArray(relations) ? relations : [])) {
    const id = String(rel?.id ?? '').trim()
    if (!id || id === selfId) continue
    const type = String(rel?.type || '').toUpperCase()
    options.push({ value: id, label: `${id} · ${type || '关系'}` })
  }
  return options
}

/**
 * 校验最终版本内容：关系成员至少 2 个、不能自引用、成员必须存在。
 * 返回空字符串表示通过，否则返回可读错误信息。
 */
export function validateFinalEditContent(content) {
  const segments = Array.isArray(content?.segments) ? content.segments : []
  const relations = Array.isArray(content?.relations) ? content.relations : []
  const segmentIds = new Set(segments.map((seg) => String(seg?.id ?? '')))
  const relationIds = new Set(relations.map((rel) => String(rel?.id ?? '')))
  const seenRelationIds = new Set()
  for (const rel of relations) {
    const id = String(rel?.id ?? '')
    if (!id) return '存在缺少编号的关系'
    if (seenRelationIds.has(id)) return `关系编号 ${id} 重复`
    seenRelationIds.add(id)
    const members = Array.isArray(rel?.members) ? rel.members.map((m) => String(m)) : []
    if (members.length < 2) return `关系 ${id} 至少需要选择 2 个成员`
    if (new Set(members).size !== members.length) return `关系 ${id} 存在重复成员`
    for (const member of members) {
      if (member === id) return `关系 ${id} 不能引用自身`
      if (!segmentIds.has(member) && !relationIds.has(member)) {
        return `关系 ${id} 的成员 ${member} 不存在`
      }
    }
  }
  return ''
}

/**
 * 删除关系并从其他关系中清理对它的引用。
 */
export function removeRelation(relations, relationId) {
  const id = String(relationId ?? '')
  const list = (Array.isArray(relations) ? relations : []).filter((rel) => String(rel?.id ?? '') !== id)
  return list.map((rel) => {
    const members = (Array.isArray(rel.members) ? rel.members : []).filter((member) => String(member) !== id)
    return { ...rel, members, formal: formatRelationFormal(rel.type, members) }
  })
}

/**
 * 把编辑数据整理成后端最终版本 content 结构。
 */
export function buildFinalContent(editState) {
  const segments = (Array.isArray(editState?.segments) ? editState.segments : []).map((seg, index) => ({
    id: String(seg?.id ?? `P${index + 1}`),
    text: String(seg?.text ?? ''),
    type: String(seg?.type ?? ''),
    subtype: String(seg?.subtype ?? ''),
    proposition: !!seg?.proposition,
    reason: String(seg?.reason ?? ''),
    difficultQuestion: String(seg?.difficultQuestion ?? '')
  }))
  const relations = (Array.isArray(editState?.relations) ? editState.relations : []).map((rel, index) => {
    const type = String(rel?.type || 'S').trim().toUpperCase() || 'S'
    const members = (Array.isArray(rel?.members) ? rel.members : []).map((m) => String(m))
    return {
      id: String(rel?.id ?? `R${index + 1}`),
      type,
      members,
      formal: formatRelationFormal(type, members)
    }
  })
  const diagram = JSON.parse(JSON.stringify(Array.isArray(editState?.diagram) ? editState.diagram : []))
  return { segments, relations, diagram }
}
