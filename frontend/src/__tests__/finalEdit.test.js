import { describe, expect, it } from 'vitest'
import {
  buildFinalContent,
  createFinalEditState,
  createRelation,
  formatRelationFormal,
  matchesFinalReviewer,
  mergeSegment,
  mergeSegmentIdMap,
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
