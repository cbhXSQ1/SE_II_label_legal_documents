// 结构化标注演示用的虚构案例。预置坐标以便进入「图示」页即可查看完整布局。
export const DIAGRAM_EXAMPLES = [
  {
    id: '01',
    name: '买卖合同纠纷 · 多重支持',
    segments: [
      ['当事人应当按照约定全面履行自己的义务。', 'GM-L', 220, 180],
      ['买受人应当按照约定的数额支付价款。', 'GM-L', 548, 180],
      ['被告收到货物后未按约定期限付款，', 'SF', 876, 180],
      ['尚欠原告货款25000元。', 'SF', 876, 462],
      ['被告应当支付上述货款并承担逾期付款的违约责任。', 'SM', 384, 462]
    ],
    relations: [
      ['S', ['P1', 'P5'], 220, 321],
      ['S', ['P2', 'P5'], 548, 321],
      ['S', ['P3', 'P4'], 876, 321],
      ['S', ['P4', 'P5'], 630, 462]
    ]
  },
  {
    id: '02',
    name: '劳务报酬争议 · 支持与反对',
    segments: [
      ['原告主张另有劳务报酬600元，', 'SF', 220, 180],
      ['但其提供的证据不足以证明其主张，', 'SF', 548, 180],
      ['对其主张被告支付该600元劳务报酬的请求，', 'SM', 220, 462],
      ['本院不予支持。', 'SM', 548, 462]
    ],
    relations: [
      ['S', ['P1', 'P3'], 220, 321],
      ['A', ['P2', 'P1'], 384, 180],
      ['S', ['P2', 'P4'], 548, 321]
    ]
  },
  {
    id: '03',
    name: '房屋租赁纠纷 · 组合与匹配',
    segments: [
      ['承租人应当按照约定的期限支付租金。', 'GM-L', 220, 462],
      ['被告应于每月十日前支付涉案房屋租金。', 'SM', 220, 180],
      ['被告连续两个月未按时支付租金。', 'SF', 548, 180],
      ['被告未履行合同付款义务，构成违约。', 'SM', 548, 462]
    ],
    relations: [
      ['J', ['P2', 'P3'], 384, 180],
      ['M', ['P2', 'P1'], 220, 321],
      ['S', ['P3', 'P4'], 548, 321]
    ]
  },
  {
    id: '04',
    name: '民间借贷纠纷 · 同一关系',
    segments: [
      ['借款合同与银行转账凭证能够相互印证。', 'SF', 220, 180],
      ['被告尚欠原告借款本金30000元。', 'SF', 548, 180],
      ['被告未偿还的借款本金为30000元。', 'SF', 548, 462],
      ['被告应当偿还上述借款本金。', 'SM', 220, 462]
    ],
    relations: [
      ['S', ['P1', 'P2'], 384, 180],
      ['I', ['P2', 'P3'], 548, 321],
      ['S', ['P3', 'P4'], 384, 462]
    ]
  }
]

// 由同一组命题及关系生成标注记录和图示，保证命题编号、关系编号、方向一致。
export function buildDiagramExample(example, buildAnnotation) {
  const annotation = buildAnnotation(example.segments.map(([text, type]) => [text, type]))
  const nodes = annotation.segments.map(({ id, type }, index) => {
    const [, , x, y] = example.segments[index]
    return { id, type, x, y }
  })
  const relNodes = []
  const edges = []
  annotation.relations = example.relations.map(([type, members, x, y], index) => {
    const id = 'R' + (index + 1)
    const kind = type === 'S' ? 'support' : type === 'A' ? 'attack' : 'plus'
    relNodes.push({ id, type, kind, x, y })
    const directed = ['S', 'A', 'M'].includes(type)
    if (directed) {
      edges.push({ from: members[0], to: id, type, arrow: false })
      edges.push({ from: id, to: members[1], type, arrow: true })
    } else {
      members.forEach(from => edges.push({ from, to: id, type, arrow: false }))
    }
    return { id, type, members: [...members], formal: `${type}(${members.join(', ')})` }
  })
  annotation.diagram = [{
    id: 'dg-mock-' + example.id,
    title: '论证图示 · ' + example.name,
    layoutVersion: 2,
    nodes, relNodes, edges
  }]
  return { ...annotation, round: 'STRUCTURED', submitted: false }
}
