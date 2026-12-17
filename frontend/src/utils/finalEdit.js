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
  return {
    id: String(raw.id ?? `P${index + 1}`),
    text: String(raw.text ?? ''),
    type: String(raw.type ?? ''),
    subtype: String(raw.subtype ?? ''),
    proposition: raw.proposition === true || raw.proposition === 'true' || raw.proposition === 1,
    reason: String(raw.reason ?? ''),
    difficultQuestion: String(raw.difficultQuestion ?? '')
  }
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

function cloneSegmentMeta(seg) {
  if (!seg || typeof seg !== 'object') return {}
  const { id: _id, text: _text, ...rest } = seg
  return rest
}

function rangesWithOffsets(list) {
  let cursor = 0
  return list.map((seg, index) => {
    const text = String(seg?.text ?? '')
    const start = cursor
    cursor += text.length
    return { seg, index, start, end: cursor, text }
  })
}

function identityIdMap(list) {
  return Object.fromEntries(list.map((seg) => [seg.id, seg.id]))
}

/**
 * 把拖选区间 [start, end) 的边界作为新切分边界：
 * - 选区本身成为独立段落；
 * - 选区之前/之后的原文保留（原有切分边界保留，选区内部的旧边界移除）；
 * - 若选区跨多段，则选区内文字合并为一段并保留前后缀；
 * - 不改写任何文字，保证 join === 原文；
 * - 重编号 P1..Pn，重映射关系成员（旧段 -> 其第一个新片段）并清理失效关系。
 */
export function recutBySelection(segments, relations, start, end) {
  const list = normalizeBaseSegments(segments)
  const relList = Array.isArray(relations) ? relations : []
  const source = list.map((seg) => seg.text).join('')
  const total = source.length
  const s = Number(start)
  const e = Number(end)
  if (!Number.isInteger(s) || !Number.isInteger(e) || s < 0 || e > total || e <= s) {
    throw new Error('选区无效，无法切分')
  }
  if (!total) throw new Error('原文为空，无法切分')
  const allRanges = rangesWithOffsets(list)
  const oldRanges = allRanges.filter((range) => range.end > range.start)
  const oldBoundaries = [...new Set([0, ...oldRanges.map((range) => range.end)])].sort((a, b) => a - b)
  const boundaries = new Set([0, total, s, e])
  for (const range of oldRanges) {
    if (range.end > 0 && range.end < total && (range.end <= s || range.end >= e)) {
      boundaries.add(range.end)
    }
  }
  const cuts = [...boundaries].sort((a, b) => a - b)
  const unchanged = cuts.length === oldBoundaries.length
    && cuts.every((value, index) => value === oldBoundaries[index])
  if (unchanged) {
    return { segments: list, relations: relList, changed: false, idMap: identityIdMap(list), createdId: '' }
  }
  const firstSelectedOld = oldRanges.find((range) => range.start < e && range.end > s)?.seg
  const pieceDrafts = []
  for (let i = 0; i < cuts.length - 1; i += 1) {
    const from = cuts[i]
    const to = cuts[i + 1]
    if (to <= from) continue
    const isSelected = from === s && to === e
    const refOld = isSelected
      ? firstSelectedOld
      : (oldRanges.find((range) => range.start <= from && range.end >= to)?.seg || firstSelectedOld)
    pieceDrafts.push({
      from,
      to,
      meta: cloneSegmentMeta(refOld),
      text: source.slice(from, to)
    })
  }
  const pieceOffsets = []
  const nextSegments = pieceDrafts.map((piece, index) => {
    const id = `P${index + 1}`
    pieceOffsets.push({ id, start: piece.from, end: piece.to })
    return { ...piece.meta, id, text: piece.text }
  })
  const idMap = {}
  for (const range of allRanges) {
    const hit = pieceOffsets.find((piece) => piece.start < range.end && piece.end > range.start)
      || pieceOffsets.find((piece) => piece.start <= range.start && range.start <= piece.end)
      || pieceOffsets[0]
    if (hit) idMap[range.seg.id] = hit.id
  }
  const nextRelations = remapRelations(relList, idMap, { dropInvalid: true })
  const selectedPiece = pieceOffsets.find((piece) => piece.start === s && piece.end === e)
  return {
    segments: nextSegments,
    relations: nextRelations,
    changed: true,
    idMap,
    createdId: selectedPiece?.id || ''
  }
}

/**
 * 合并多选（必须为相邻且连续）的段落为一段；重编号、重映射关系并清理失效关系。
 */
export function mergeSelected(segments, relations, indexes) {
  const list = normalizeBaseSegments(segments)
  const relList = Array.isArray(relations) ? relations : []
  const idxs = [...new Set((Array.isArray(indexes) ? indexes : []).map((value) => Number(value)))]
    .filter((value) => Number.isInteger(value))
    .sort((a, b) => a - b)
  if (idxs.length < 2) throw new Error('请至少选择两个段落进行合并')
  for (let i = 0; i < idxs.length; i += 1) {
    const index = idxs[i]
    if (index < 0 || index >= list.length) throw new Error('合并的段落索引无效')
    if (i > 0 && index !== idxs[i - 1] + 1) throw new Error('只能合并相邻且连续选中的段落')
  }
  const firstIndex = idxs[0]
  const lastIndex = idxs[idxs.length - 1]
  const count = idxs.length
  const chosen = idxs.map((index) => list[index])
  const merged = {
    ...chosen[0],
    text: chosen.map((seg) => seg.text).join('')
  }
  const mergedIndex = firstIndex
  const raw = []
  for (let i = 0; i < firstIndex; i += 1) raw.push(list[i])
  raw.push(merged)
  for (let i = lastIndex + 1; i < list.length; i += 1) raw.push(list[i])
  const nextSegments = raw.map((seg, index) => ({ ...seg, id: `P${index + 1}` }))
  const oldToNewIndex = (index) => {
    if (index < firstIndex) return index
    if (index > lastIndex) return index - (count - 1)
    return mergedIndex
  }
  const idMap = {}
  list.forEach((seg, index) => {
    idMap[seg.id] = `P${oldToNewIndex(index) + 1}`
  })
  const nextRelations = remapRelations(relList, idMap, { dropInvalid: true })
  return {
    segments: nextSegments,
    relations: nextRelations,
    changed: true,
    idMap,
    focusId: `P${mergedIndex + 1}`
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
 * 旧段落元数据按“首个重叠的原段落”继承；旧关系重映射并清理失效关系。
 */
export function autoSentenceSplit(segments, relations) {
  const list = normalizeBaseSegments(segments)
  const relList = Array.isArray(relations) ? relations : []
  const source = list.map((seg) => seg.text).join('')
  const total = source.length
  const rawPositions = sentenceCutPositions(source)
  if (!total || !rawPositions.length) {
    return {
      segments: list,
      relations: relList,
      changed: false,
      idMap: identityIdMap(list),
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
  const allRanges = rangesWithOffsets(list)
  const oldRanges = allRanges.filter((range) => range.end > range.start)
  const oldBoundaries = [...new Set([0, ...oldRanges.map((range) => range.end)])].sort((a, b) => a - b)
  const newBoundaries = [...new Set([0, ...mergedIntervals.map((range) => range.end)])].sort((a, b) => a - b)
  const unchanged = oldBoundaries.length === newBoundaries.length
    && oldBoundaries.every((value, index) => value === newBoundaries[index])
  if (unchanged) {
    return {
      segments: list,
      relations: relList,
      changed: false,
      idMap: identityIdMap(list),
      removedRelations: 0
    }
  }
  const nextSegments = mergedIntervals.map((interval, index) => {
    const ref = oldRanges.find((range) => range.start < interval.end && range.end > interval.start)?.seg
    return {
      ...cloneSegmentMeta(ref),
      id: `P${index + 1}`,
      text: source.slice(interval.start, interval.end)
    }
  })
  const idMap = {}
  for (const range of allRanges) {
    const hit = mergedIntervals.find((interval) => interval.start < range.end && interval.end > range.start)
      || mergedIntervals.find((interval) => interval.start <= range.start && range.start <= interval.end)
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
