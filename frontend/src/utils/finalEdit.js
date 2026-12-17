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
