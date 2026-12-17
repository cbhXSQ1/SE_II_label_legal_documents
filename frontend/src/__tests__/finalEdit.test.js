import { describe, expect, it } from 'vitest'
import {
  autoSentenceSplit,
  buildDocumentParts,
  buildFinalContent,
  createFinalEditState,
  createRelation,
  findUncoveredRanges,
  formatRelationFormal,
  hasUncutSentence,
  matchesFinalReviewer,
  mergeSegment,
  mergeSegmentIdMap,
  mergeSelected,
  recutBySelection,
  relationMemberOptions,
  remapDiagramIds,
  removeRelation,
  splitSegment,
  splitSegmentIdMap,
  validateFinalEditContent
} from '@/utils/finalEdit'

function baseSegments() {
  return [
    { id: 'P1', text: '甲乙双方签订合同。', type: 'SF' },
    { id: 'P2', text: '被告应当承担违约责任。', type: 'SM' },
    { id: 'P3', text: '本院予以支持。', type: 'SM' }
  ]
}

function baseRelations() {
  return [
    { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
    { id: 'R2', type: 'J', members: ['P2', 'P3'], formal: 'J(P2, P3)' },
    { id: 'R3', type: 'M', members: ['R1', 'P3'], formal: 'M(R1, P3)' }
  ]
}

describe('finalEdit 辅助函数', () => {
  it('匹配有效最终确认仲裁员并兼容旧数据', () => {
    expect(matchesFinalReviewer({ finalReviewerId: 'u6', arbiterId: 'u6' }, 'u6')).toBe(true)
    expect(matchesFinalReviewer({ finalReviewerId: 'u7', arbiterId: 'u6' }, 'u6')).toBe(false)
    expect(matchesFinalReviewer({ finalReviewerId: 'u7', arbiterId: 'u6' }, 'u7')).toBe(true)
    expect(matchesFinalReviewer({ arbiterId: 'u6' }, 'u6')).toBe(true)
    expect(matchesFinalReviewer({ arbiterId: 'u6' }, 'u7')).toBe(false)
    expect(matchesFinalReviewer({}, 'u6')).toBe(true)
    expect(matchesFinalReviewer(null, 'u6')).toBe(true)
  })

  it('关系 formal 按 type(members) 自动生成', () => {
    expect(formatRelationFormal('s', ['P1', 'P2'])).toBe('S(P1, P2)')
    expect(formatRelationFormal('M', ['R1', 'P3'])).toBe('M(R1, P3)')
  })

  it('进入编辑时规范化段落、关系与图示副本', () => {
    const state = createFinalEditState({
      segments: [{ id: 'P1', text: '原文', type: 'SF', reason: '理由' }],
      relations: [{ id: 'R1', type: 'S', members: ['P1', 'P2'] }],
      diagram: [{
        id: 'dg1',
        nodes: [{ id: 'P1', x: 10, y: 20 }],
        relNodes: [{ id: 'n1', kind: 'support', x: 30, y: 40 }],
        edges: [{ from: 'P1', to: 'n1', arrow: true }]
      }]
    })
    expect(state.segments).toEqual([{
      id: 'P1',
      text: '原文',
      type: 'SF',
      subtype: '',
      proposition: false,
      reason: '理由',
      difficultQuestion: ''
    }])
    expect(state.relations).toEqual([{ id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' }])
    expect(state.diagram[0].id).toBe('dg1')
    expect(state.diagram[0].layoutVersion).toBe(1)
    expect(state.diagram[0].nodes[0]).toMatchObject({ id: 'P1', type: 'SF', x: 10, y: 20 })
    expect(state.diagram[0].edges[0]).toMatchObject({ from: 'P1', to: 'n1', arrow: true })
  })

  it('拆分要素时重排编号并重映射关系成员与正式表达式', () => {
    const originText = baseSegments().map((seg) => seg.text).join('')
    const { segments, relations } = splitSegment(baseSegments(), baseRelations(), 1, 4)
    expect(segments.map((seg) => seg.id)).toEqual(['P1', 'P2', 'P3', 'P4'])
    expect(segments[1].text).toBe('被告应当')
    expect(segments[2].text).toBe('承担违约责任。')
    expect(segments.map((seg) => seg.text).join('')).toBe(originText)
    expect(relations).toEqual([
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
      { id: 'R2', type: 'J', members: ['P2', 'P4'], formal: 'J(P2, P4)' },
      { id: 'R3', type: 'M', members: ['R1', 'P4'], formal: 'M(R1, P4)' }
    ])
    expect(splitSegmentIdMap(baseSegments(), 1)).toEqual({ P1: 'P1', P2: 'P2', P3: 'P4' })
  })

  it('拆分位置非法或索引无效时抛出错误', () => {
    expect(() => splitSegment(baseSegments(), baseRelations(), 0, 0)).toThrow()
    expect(() => splitSegment(baseSegments(), baseRelations(), 0, 99)).toThrow()
    expect(() => splitSegment(baseSegments(), baseRelations(), 0, 1.5)).toThrow()
    expect(() => splitSegment(baseSegments(), baseRelations(), 9, 1)).toThrow()
  })

  it('合并下段时拼接文本、重映射编号并去重/清理退化关系', () => {
    const originText = baseSegments().map((seg) => seg.text).join('')
    const { segments, relations } = mergeSegment(baseSegments(), baseRelations(), 0)
    expect(segments.map((seg) => seg.id)).toEqual(['P1', 'P2'])
    expect(segments[0].text).toBe('甲乙双方签订合同。被告应当承担违约责任。')
    expect(segments[1].text).toBe('本院予以支持。')
    expect(segments.map((seg) => seg.text).join('')).toBe(originText)
    // R1 的 P1/P2 合并后只剩 P1（不足 2 个成员）被清理；R3 失去对 R1 的引用也退化被清理
    expect(relations).toEqual([
      { id: 'R2', type: 'J', members: ['P1', 'P2'], formal: 'J(P1, P2)' }
    ])
    expect(mergeSegmentIdMap(baseSegments(), 0)).toEqual({ P1: 'P1', P2: 'P1', P3: 'P2' })
    expect(() => mergeSegment(baseSegments(), baseRelations(), 2)).toThrow()
  })

  it('拆分后再合并可还原文本拼接与要素数量', () => {
    const splitted = splitSegment(baseSegments(), baseRelations(), 1, 4)
    const merged = mergeSegment(splitted.segments, splitted.relations, 1)
    expect(merged.segments.map((seg) => seg.id)).toEqual(['P1', 'P2', 'P3'])
    expect(merged.segments.map((seg) => seg.text).join('')).toBe(baseSegments().map((seg) => seg.text).join(''))
  })

  it('图示节点随要素编号重映射，合并时去除重复节点与自连线', () => {
    const diagrams = [{
      id: 'dg1',
      nodes: [{ id: 'P1', x: 1, y: 1 }, { id: 'P2', x: 2, y: 2 }, { id: 'P3', x: 3, y: 3 }],
      relNodes: [{ id: 'n1', kind: 'support', x: 5, y: 5 }],
      edges: [
        { from: 'P1', to: 'n1' },
        { from: 'P2', to: 'P3', arrow: true },
        { from: 'n1', to: 'P3', arrow: true }
      ]
    }]
    const splitMapped = remapDiagramIds(diagrams, { P1: 'P1', P2: 'P2', P3: 'P4' })
    expect(splitMapped[0].nodes.map((node) => node.id)).toEqual(['P1', 'P2', 'P4'])
    expect(splitMapped[0].edges[1]).toMatchObject({ from: 'P2', to: 'P4' })

    const mergeMapped = remapDiagramIds(diagrams, { P1: 'P1', P2: 'P1', P3: 'P2' }, { dedupeNodes: true })
    expect(mergeMapped[0].nodes.map((node) => node.id)).toEqual(['P1', 'P2'])
    expect(mergeMapped[0].edges).toEqual([
      { from: 'P1', to: 'n1' },
      { from: 'P1', to: 'P2', arrow: true },
      { from: 'n1', to: 'P2', arrow: true }
    ])
  })

  it('添加关系使用下一个 R 编号与前两个要素，成员选项排除自身', () => {
    const rels = baseRelations().slice(0, 2)
    const created = createRelation(rels, baseSegments())
    expect(created).toEqual({ id: 'R3', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' })
    const options = relationMemberOptions(baseSegments(), rels, 'R1')
    const values = options.map((opt) => opt.value)
    expect(values).toContain('P1')
    expect(values).toContain('P2')
    expect(values).toContain('R2')
    expect(values).not.toContain('R1')
  })

  it('删除关系时同步清理其他关系的引用', () => {
    const next = removeRelation(baseRelations(), 'R1')
    expect(next.map((rel) => rel.id)).toEqual(['R2', 'R3'])
    expect(next[1]).toEqual({ id: 'R3', type: 'M', members: ['P3'], formal: 'M(P3)' })
  })

  it('提交前校验关系成员数量、自引用、重复成员与不存在的成员', () => {
    const segments = baseSegments()
    expect(validateFinalEditContent({ segments, relations: baseRelations() })).toBe('')
    expect(validateFinalEditContent({
      segments,
      relations: [{ id: 'R1', type: 'S', members: ['P1'] }]
    })).toContain('至少需要选择 2 个成员')
    expect(validateFinalEditContent({
      segments,
      relations: [{ id: 'R1', type: 'S', members: ['R1', 'P1'] }]
    })).toContain('不能引用自身')
    expect(validateFinalEditContent({
      segments,
      relations: [{ id: 'R1', type: 'S', members: ['P9', 'P1'] }]
    })).toContain('不存在')
    expect(validateFinalEditContent({
      segments,
      relations: [{ id: 'R1', type: 'S', members: ['P1', 'P1'] }]
    })).toContain('重复成员')
  })

  it('进入编辑时保留后端段落原文偏移，供未切分原文展示使用', () => {
    const state = createFinalEditState({
      segments: [{ id: 'P1', text: '甲', start: 2, end: 3, type: 'SF' }]
    })
    expect(state.segments[0]).toMatchObject({ id: 'P1', text: '甲', start: 2, end: 3, type: 'SF' })
  })

  it('findUncoveredRanges 与 buildDocumentParts 识别未切分原文并完整还原原文', () => {
    const segments = [
      { id: 'P1', text: '乙丙', start: 1, end: 3, type: 'SF' },
      { id: 'P2', text: '己庚', start: 5, end: 7, type: 'SM' }
    ]
    const source = '甲乙丙丁戊己庚'
    expect(findUncoveredRanges(segments, source)).toEqual([
      { start: 0, end: 1, text: '甲' },
      { start: 3, end: 5, text: '丁戊' }
    ])
    const parts = buildDocumentParts(segments, source)
    expect(parts.map((part) => part.text).join('')).toBe(source)
    expect(parts.map((part) => (part.segment ? part.segment.id : 'gap'))).toEqual(['gap', 'P1', 'gap', 'P2'])
    expect(findUncoveredRanges([], source)).toEqual([{ start: 0, end: source.length, text: source }])
  })

  it('按选区切分：仅选区成为独立段落，前后缀保持未切分且不自动列为要素', () => {
    const segments = [
      { id: 'P1', text: '甲乙丙丁戊', type: 'SF', reason: '原段落' },
      { id: 'P2', text: '己庚', type: 'SM' }
    ]
    const relations = [
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
      { id: 'R2', type: 'J', members: ['P1', 'P1'], formal: 'J(P1, P1)' }
    ]
    const source = '甲乙丙丁戊己庚'
    const result = recutBySelection(segments, relations, 1, 3, source)
    expect(result.changed).toBe(true)
    expect(result.segments.map((seg) => seg.id)).toEqual(['P1', 'P2'])
    expect(result.segments.map((seg) => seg.text)).toEqual(['乙丙', '己庚'])
    expect(result.segments[0]).toMatchObject({ id: 'P1', type: 'SF', reason: '原段落', start: 1, end: 3 })
    expect(result.segments[1]).toMatchObject({ id: 'P2', type: 'SM', start: 5, end: 7 })
    expect(result.createdId).toBe('P1')
    expect(result.idMap).toEqual({ P1: 'P1', P2: 'P2' })
    expect(result.relations).toEqual([
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' }
    ])
    expect(result.removedRelations).toBe(1)
    // 选区前后的原文保持未切分，不自动成为段落或要素
    expect(result.segments.some((seg) => seg.text === '甲' || seg.text === '丁戊')).toBe(false)
    expect(findUncoveredRanges(result.segments, source).map((gap) => gap.text)).toEqual(['甲', '丁戊'])
  })

  it('跨多段选区合并为一段：前后未选中的原文保持未切分并清理失效关系', () => {
    const segments = [
      { id: 'P1', text: '甲乙丙', type: 'SF' },
      { id: 'P2', text: '丁戊己', type: 'GM' },
      { id: 'P3', text: '庚辛', type: 'SM' }
    ]
    const relations = [
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
      { id: 'R2', type: 'J', members: ['P2', 'P3'], formal: 'J(P2, P3)' },
      { id: 'R3', type: 'M', members: ['R2', 'P1'], formal: 'M(R2, P1)' }
    ]
    const source = '甲乙丙丁戊己庚辛'
    const result = recutBySelection(segments, relations, 2, 7, source)
    expect(result.changed).toBe(true)
    expect(result.segments.map((seg) => seg.text)).toEqual(['丙丁戊己庚'])
    expect(result.segments.map((seg) => seg.id)).toEqual(['P1'])
    expect(result.segments[0]).toMatchObject({ type: 'SF', start: 2, end: 7 })
    expect(findUncoveredRanges(result.segments, source).map((gap) => gap.text)).toEqual(['甲乙', '辛'])
    expect(result.idMap).toEqual({ P1: 'P1', P2: 'P1', P3: 'P1' })
    expect(result.relations).toEqual([])
    expect(result.removedRelations).toBe(3)
  })

  it('在未切分原文中确认切分：新段不继承原要素元数据', () => {
    const segments = [
      { id: 'P1', text: '甲乙丙丁戊', type: 'SF', reason: '原段落' },
      { id: 'P2', text: '己庚', type: 'SM' }
    ]
    const source = '甲乙丙丁戊己庚'
    const first = recutBySelection(segments, [], 1, 3, source)
    const gap = findUncoveredRanges(first.segments, source)[0]
    const result = recutBySelection(first.segments, [], gap.start, gap.end, source)
    expect(result.changed).toBe(true)
    expect(result.segments.map((seg) => seg.text)).toEqual(['甲', '乙丙', '己庚'])
    expect(result.segments.map((seg) => seg.id)).toEqual(['P1', 'P2', 'P3'])
    expect(result.segments[0]).toMatchObject({ type: '', reason: '', start: 0, end: 1 })
    expect(result.segments[1]).toMatchObject({ type: 'SF', reason: '原段落', start: 1, end: 3 })
    expect(result.segments[2]).toMatchObject({ type: 'SM', start: 5, end: 7 })
    expect(findUncoveredRanges(result.segments, source).map((item) => item.text)).toEqual(['丁戊'])
  })

  it('选区边界外仅剩纯空白时自动并入相邻段落，不产生空白缺口', () => {
    const source = '第一句。 第二句。'
    const segments = [
      { id: 'P1', text: '第一句。 ', type: 'SF' },
      { id: 'P2', text: '第二句。', type: 'SM' }
    ]
    const result = recutBySelection(segments, [], 0, 4, source)
    expect(result.changed).toBe(true)
    expect(result.segments.map((seg) => seg.id)).toEqual(['P1', 'P2'])
    expect(result.segments.map((seg) => seg.text)).toEqual(['第一句。 ', '第二句。'])
    expect(findUncoveredRanges(result.segments, source)).toEqual([])
  })

  it('选区重切：无效选区抛错，原样选区不修改', () => {
    expect(() => recutBySelection(baseSegments(), baseRelations(), -1, 2)).toThrow()
    expect(() => recutBySelection(baseSegments(), baseRelations(), 2, 2)).toThrow()
    expect(() => recutBySelection(baseSegments(), baseRelations(), 0, 999)).toThrow()
    const unchanged = recutBySelection(baseSegments(), baseRelations(), 0, baseSegments()[0].text.length)
    expect(unchanged.changed).toBe(false)
    expect(unchanged.segments).toEqual(baseSegments())
    expect(unchanged.relations).toEqual(baseRelations())
  })

  it('合并跨未切分原文的相邻段落时一并包含中间原文，不丢失文字', () => {
    const source = '甲乙丙丁戊己庚'
    const segments = [
      { id: 'P1', text: '甲乙丙丁戊', type: 'SF' },
      { id: 'P2', text: '己庚', type: 'SM' }
    ]
    const recut = recutBySelection(segments, [], 1, 3, source)
    const merged = mergeSelected(recut.segments, [], [0, 1], source)
    expect(merged.segments.map((seg) => seg.text)).toEqual(['乙丙丁戊己庚'])
    expect(merged.segments[0]).toMatchObject({ id: 'P1', type: 'SF', start: 1, end: 7 })
    expect(findUncoveredRanges(merged.segments, source).map((gap) => gap.text)).toEqual(['甲'])
  })

  it('多选合并相邻连续段落：拼接文本、重编号、清理失效关系并支持图示重映射', () => {
    const segments = [
      { id: 'P1', text: '甲', type: 'SF', reason: 'r1' },
      { id: 'P2', text: '乙', type: 'SF', reason: 'r2' },
      { id: 'P3', text: '丙', type: 'SM', reason: 'r3' },
      { id: 'P4', text: '丁', type: 'GM', reason: 'r4' }
    ]
    const relations = [
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
      { id: 'R2', type: 'S', members: ['P2', 'P4'], formal: 'S(P2, P4)' },
      { id: 'R3', type: 'J', members: ['P1', 'P3'], formal: 'J(P1, P3)' },
      { id: 'R4', type: 'M', members: ['R1', 'P4'], formal: 'M(R1, P4)' }
    ]
    const result = mergeSelected(segments, relations, [0, 1, 2])
    expect(result.segments.map((seg) => seg.id)).toEqual(['P1', 'P2'])
    expect(result.segments.map((seg) => seg.text)).toEqual(['甲乙丙', '丁'])
    expect(result.segments[0]).toMatchObject({ id: 'P1', type: 'SF', reason: 'r1' })
    expect(result.segments[1]).toMatchObject({ id: 'P2', type: 'GM', reason: 'r4' })
    expect(result.focusId).toBe('P1')
    expect(result.idMap).toEqual({ P1: 'P1', P2: 'P1', P3: 'P1', P4: 'P2' })
    expect(result.relations).toEqual([
      { id: 'R2', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' }
    ])
    const diagram = [{
      id: 'dg1',
      nodes: [{ id: 'P1', x: 1, y: 1 }, { id: 'P2', x: 2, y: 2 }, { id: 'P3', x: 3, y: 3 }, { id: 'P4', x: 4, y: 4 }],
      relNodes: [{ id: 'n1', x: 5, y: 5 }],
      edges: [{ from: 'P2', to: 'P4', arrow: true }, { from: 'P1', to: 'P2' }]
    }]
    const mapped = remapDiagramIds(diagram, result.idMap, { dedupeNodes: true })
    // 已有节点不丢失：合并后的 P1 保留一个节点，P2 保留原 P4 节点
    expect(mapped[0].nodes.map((node) => node.id)).toEqual(['P1', 'P2'])
    expect(mapped[0].edges).toContainEqual({ from: 'P1', to: 'P2', arrow: true })
  })

  it('多选合并：非连续选择或不足两段时抛错', () => {
    expect(() => mergeSelected(baseSegments(), baseRelations(), [0])).toThrow()
    expect(() => mergeSelected(baseSegments(), baseRelations(), [0, 2])).toThrow()
    expect(() => mergeSelected(baseSegments(), baseRelations(), [0, 5])).toThrow()
  })

  it('按句号/分号自动切分全文：不改写原文、重映射关系，仅旧段首片段继承元数据', () => {
    const segments = [
      { id: 'P1', text: '第一句。第二句；', type: 'SF', reason: 'r1' },
      { id: 'P2', text: '第三句！第四句', type: 'GM', reason: 'r2' }
    ]
    const relations = [
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
      { id: 'R2', type: 'M', members: ['R1', 'P2'], formal: 'M(R1, P2)' }
    ]
    const result = autoSentenceSplit(segments, relations)
    expect(result.changed).toBe(true)
    expect(result.segments.map((seg) => seg.id)).toEqual(['P1', 'P2', 'P3', 'P4'])
    expect(result.segments.map((seg) => seg.text)).toEqual(['第一句。', '第二句；', '第三句！', '第四句'])
    expect(result.segments.map((seg) => seg.text).join('')).toBe('第一句。第二句；第三句！第四句')
    expect(result.segments[0]).toMatchObject({ type: 'SF', reason: 'r1' })
    expect(result.segments[1]).toMatchObject({ type: '', reason: '' })
    expect(result.segments[2]).toMatchObject({ type: 'GM', reason: 'r2' })
    expect(result.segments[3]).toMatchObject({ type: '', reason: '' })
    expect(result.idMap).toEqual({ P1: 'P1', P2: 'P3' })
    expect(result.relations).toEqual([
      { id: 'R1', type: 'S', members: ['P1', 'P3'], formal: 'S(P1, P3)' },
      { id: 'R2', type: 'M', members: ['R1', 'P3'], formal: 'M(R1, P3)' }
    ])
    expect(result.removedRelations).toBe(0)
  })

  it('按句号/分号切分：清理因跨旧段合并而失效的关系，保留空白不丢字符', () => {
    const segments = [
      { id: 'P1', text: '甲乙', type: 'SF' },
      { id: 'P2', text: '丙丁。 戊己；\n庚辛。', type: 'SM' }
    ]
    const relations = [
      { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
      { id: 'R2', type: 'J', members: ['R1', 'P1'], formal: 'J(R1, P1)' }
    ]
    const source = segments.map((seg) => seg.text).join('')
    const result = autoSentenceSplit(segments, relations)
    expect(result.changed).toBe(true)
    expect(result.segments.map((seg) => seg.text).join('')).toBe(source)
    expect(result.segments.every((seg) => seg.text.trim().length > 0)).toBe(true)
    expect(result.segments.map((seg) => seg.text)).toEqual(['甲乙丙丁。', ' 戊己；', '\n庚辛。'])
    // P1 与 P2 的第一重叠片段都是第一段 => R1 成员退化被清理，R2 级联清理
    expect(result.relations).toEqual([])
    expect(result.removedRelations).toBe(2)
  })

  it('按句号/分号切分：已符合句末切分时不做改动，无标点时保持原样', () => {
    const already = [
      { id: 'P1', text: '第一句。', type: 'SF' },
      { id: 'P2', text: '第二句；', type: 'GM' }
    ]
    const rels = [{ id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' }]
    const noChange = autoSentenceSplit(already, rels)
    expect(noChange.changed).toBe(false)
    expect(noChange.segments).toEqual(already)
    expect(noChange.relations).toEqual(rels)
    const single = [{ id: 'P1', text: '没有句末标点的段落', type: 'SF' }]
    const untouched = autoSentenceSplit(single, [])
    expect(untouched.changed).toBe(false)
    expect(untouched.segments).toEqual(single)
  })

  it('hasUncutSentence 判断段落内是否仍存在句号/分号后未拆内容', () => {
    expect(hasUncutSentence('第一句。')).toBe(false)
    expect(hasUncutSentence('第一句。 ')).toBe(false)
    expect(hasUncutSentence('第一句。第二句')).toBe(true)
    expect(hasUncutSentence('第一句；第二句')).toBe(true)
    expect(hasUncutSentence('第一句！“第二句”')).toBe(true)
    expect(hasUncutSentence('无标点')).toBe(false)
  })

  it('构建最终提交 content 时整理字段并重算 formal', () => {
    const content = buildFinalContent({
      segments: [{ id: 'P1', text: '甲', type: 'SF', subtype: '', proposition: 1, reason: 'r', difficultQuestion: 'q', extra: 'x' }],
      relations: [{ id: 'R1', type: 'j', members: ['P1', 'P1'], formal: 'J(P1, P1)' }],
      diagram: []
    })
    expect(content.segments).toEqual([{
      id: 'P1',
      text: '甲',
      type: 'SF',
      subtype: '',
      proposition: true,
      reason: 'r',
      difficultQuestion: 'q'
    }])
    expect(content.relations).toEqual([{ id: 'R1', type: 'J', members: ['P1', 'P1'], formal: 'J(P1, P1)' }])
    expect(content.diagram).toEqual([])
  })
})
