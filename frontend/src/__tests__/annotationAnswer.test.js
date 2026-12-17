import { describe, it, expect } from 'vitest'
import {
  autoPunctuationCuts,
  buildAutoDiagram,
  buildCutSegments,
  buildMappedRelationRows,
  buildRelationObjects,
  buildSegElementComparisonRows,
  compareAnnotationAnswers,
  formatElementLines,
  hydrateRangeTypesFromText,
  isAnnotationQuestionType,
  isMultiRelationCode,
  normalizeRelationCanonical,
  parseAnnotationPayload,
  parseCutIndexes,
  parseElementTokens,
  parseRelationTokens
} from '@/utils/annotationAnswer'

describe('annotationAnswer utils', () => {
  it('按句号和分号自动计算切分点且包含闭合引号', () => {
    const text = '本院认为，“租赁合同”合法有效。被告应当返还房屋；否则承担违约责任。'
    const cuts = autoPunctuationCuts(text)
    expect(cuts).toEqual([16, 25])
    const segs = buildCutSegments(text, cuts)
    expect(segs.map((s) => s.text)).toEqual([
      '本院认为，“租赁合同”合法有效。',
      '被告应当返还房屋；',
      '否则承担违约责任。'
    ])
  })

  it('过滤非法或越界切分下标并去重升序', () => {
    const cuts = parseCutIndexes('30\n5, 0, abc, -2, 30, 12, 999', 40)
    expect(cuts).toEqual([5, 12, 30])
  })

  it('非命题标注会自动跳过 P 编号并在往返还原时保持一致', () => {
    const text = '第一句。第二句。第三句。'
    const cuts = autoPunctuationCuts(text)
    const nonPropCodes = new Set(['JG'])
    const initialMap = {
      '0-4': 'SF',
      '4-8': 'JG',
      '8-12': 'SM'
    }
    const segs = buildCutSegments(text, cuts, initialMap, nonPropCodes)
    expect(segs.map((s) => s.propLabel)).toEqual(['P1', 'JG', 'P2'])
    expect(segs.map((s) => s.isProp)).toEqual([true, false, true])

    const formatted = formatElementLines(segs)
    expect(formatted).toBe('P1:SF\nJG@seg2\nP2:SM')

    const restored = hydrateRangeTypesFromText(text, cuts, formatted, nonPropCodes)
    expect(restored).toEqual(initialMap)
  })

  it('保留无法自动识别的旧手写要素 token 提示', () => {
    const parsed = parseElementTokens('e1\nP1:SF\ne2')
    expect(parsed.propMap.get('P1')).toBe('SF')
    expect(parsed.unrecognized).toEqual(['e1', 'e2'])
  })

  it('解析关系列表时不拆分括号内部逗号', () => {
    const rels = parseRelationTokens('S(P1,P2), J(P1, P3, P4)\nA(P2,P5)')
    expect(rels).toEqual(['S(P1,P2)', 'J(P1, P3, P4)', 'A(P2,P5)'])
  })

  it('准确区分单对关系与多命题组合关系', () => {
    const opts = [
      { code: 'S', arrow: true },
      { code: 'J', arrow: false },
      { code: 'I', arrow: false }
    ]
    expect(isMultiRelationCode('S', opts)).toBe(false)
    expect(isMultiRelationCode('J', opts)).toBe(true)
    expect(isMultiRelationCode('I', opts)).toBe(true)
  })

  it('将关系文本解析为 RelationExpression 对象并生成自动布局图示', () => {
    const segs = [
      { index: 1, propLabel: 'P1', text: '甲交付了货物。', elementType: 'SF', isProp: true },
      { index: 2, propLabel: 'P2', text: '乙应当支付货款。', elementType: 'SM', isProp: true }
    ]
    const rels = buildRelationObjects('S(P1,P2)')
    expect(rels).toEqual([
      { id: 'R1', relationNo: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1,P2)' }
    ])

    const diagrams = buildAutoDiagram(rels, segs)
    expect(diagrams).toHaveLength(1)
    expect(diagrams[0].nodes.map((n) => n.id)).toEqual(['P1', 'P2'])
    expect(diagrams[0].relNodes).toHaveLength(1)
    expect(diagrams[0].relNodes[0]).toMatchObject({ id: 'R1', kind: 'support', type: 'S' })
    expect(diagrams[0].edges).toEqual([
      { from: 'P1', to: 'R1', type: 'S', arrow: false },
      { from: 'R1', to: 'P2', type: 'S', arrow: true }
    ])
  })

  it('规范化关系表达并按切分/要素/关系/图示识别真实差异', () => {
    expect(normalizeRelationCanonical('s( P1、 P2 )')).toBe('S(P1,P2)')
    expect(isAnnotationQuestionType('综合标注', '', '')).toBe(true)
    expect(isAnnotationQuestionType('单选', '{"answer":"A"}', '{"answer":"A"}')).toBe(false)

    const sourceText = '原告按约履行了交货义务。被告逾期未支付剩余货款。本院依法予以支持。'
    const stu = JSON.stringify({
      cut: '12\n24',
      element: 'P1:SF\nP2:SF\nP3:SM',
      relation: 'S(P1、P2)',
      diagram: 'S(P1、P2)'
    })
    const std = JSON.stringify({
      cut: '12\n24',
      element: 'P1:SF\nP2:GM-L\nP3:SM',
      relation: 'S(P1,P2)\nS(P2,P3)',
      diagram: 'S(P1,P2)\nS(P2,P3)'
    })

    const diff = compareAnnotationAnswers({
      sourceText,
      studentAnswer: stu,
      standardAnswer: std,
      questionType: '综合标注'
    })
    expect(diff.hasStandard).toBe(true)
    expect(diff.summary.cut.status).toBe('match')
    expect(diff.summary.element.status).toBe('diff')
    expect(diff.summary.element.matchedCount).toBe(2)
    expect(diff.summary.element.mismatchCount).toBe(1)
    expect(diff.student.segments[1].elementStatus).toBe('mismatch')
    expect(diff.student.segments[1].counterpartType).toBe('GM-L')
    expect(diff.summary.relation.status).toBe('diff')
    expect(diff.summary.relation.matchedCount).toBe(1)
    expect(diff.summary.relation.standardOnlyCount).toBe(1)
    expect(diff.student.relations[0].memberSnippets.map((m) => m.text)).toEqual([
      '原告按约履行了交货义务。',
      '被告逾期未支付剩余货款。'
    ])
    expect(diff.summary.hasAnyDiff).toBe(true)
  })

  it('在无原文或切分点越界时仍能识别切分与要素差异', () => {
    const stu = parseAnnotationPayload({ cut: '46', element: 'P1:SF\nP2:SF', relation: 'S(P1、P2)', diagram: 'S(P1、P2)' }, '综合标注')
    expect(stu.isAnnotation).toBe(true)

    const diff = compareAnnotationAnswers({
      sourceText: '短原文不足一百字。',
      studentAnswer: JSON.stringify({ cut: '46', element: 'P1:SF\nP2:SF', relation: 'S(P1、P2)', diagram: 'S(P1、P2)' }),
      standardAnswer: JSON.stringify({ cut: '357', element: 'P1:SF', relation: 'S(P1,P2)', diagram: 'S(P1,P2)' }),
      questionType: '综合标注'
    })
    expect(diff.summary.cut.status).toBe('diff')
    expect(diff.summary.cut.studentOnlyCuts).toEqual([46])
    expect(diff.summary.cut.standardOnlyCuts).toEqual([357])
    expect(diff.student.outOfRangeCuts).toEqual([46])
    expect(diff.standard.outOfRangeCuts).toEqual([357])
    expect(diff.summary.relation.status).toBe('match')
    expect(diff.summary.diagram.status).toBe('match')
    expect(diff.summary.hasAnyDiff).toBe(true)
  })

  it('兼容并自动修复历史按逗号拆碎的数组形式关系表达 ["S(P1", "P2)"]', () => {
    const legacy = JSON.stringify({
      cut: ['12'],
      element: ['P1:SF', 'P2:SM'],
      relation: ['S(P1', 'P2)', 'M(J(P1', 'P2)', 'P3)'],
      diagram: ['S(P1', 'P2)']
    })
    const parsed = parseAnnotationPayload(legacy, '综合标注')
    expect(parsed.relation).toBe('S(P1,P2)\nM(J(P1,P2),P3)')
    expect(parsed.diagram).toBe('S(P1,P2)')
  })

  it('区间对照支持顺延切分仍判一致、切分与要素独立判定，且关系按区间映射归为一致', () => {
    const sourceText = '本院认为，原告与被告签订的买卖合同系双方真实意思表示，合法有效。原告已依约履行全部交货义务，但被告逾期未支付货款。依据《民法典》第五百七十七条之规定，被告应当承担继续履行并支付违约金的违约责任。'
    const stuSegs = buildCutSegments(sourceText, [32, 46, 57], {
      '0-32': 'SF',
      '32-46': 'SF',
      '46-57': 'SF',
      '57-97': 'GM-L'
    })
    const stdSegs = buildCutSegments(sourceText, [32, 57], {
      '0-32': 'SF',
      '32-57': 'SF',
      '57-97': 'SM'
    })
    const segRows = buildSegElementComparisonRows({
      studentSegments: stuSegs,
      standardSegments: stdSegs,
      hasStandard: true
    })
    expect(segRows.map((r) => ({ cut: r.cutLabel, el: r.elLabel }))).toEqual([
      { cut: '✓ 一致', el: '✓ 一致' },
      { cut: '切分过细', el: '✓ 一致' },
      { cut: '切分过细', el: '✓ 一致' },
      { cut: '✓ 一致', el: '✗ 不同' }
    ])

    const relRows = buildMappedRelationRows({
      studentRelations: buildRelationObjects('S(P1,P4)\nS(P2,P4)'),
      standardRelations: buildRelationObjects('S(P1,P3)\nS(P2,P3)'),
      studentSegments: stuSegs,
      standardSegments: stdSegs,
      hasStandard: true
    })
    expect(relRows).toHaveLength(2)
    expect(relRows.every((r) => r.status === 'ok' && r.label === '✓ 一致')).toBe(true)
    expect(relRows[0].stuSegIndexes).toEqual([1, 4])
    expect(relRows[0].stdSegIndexes).toEqual([1, 3])
  })
})
