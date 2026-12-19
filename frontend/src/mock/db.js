// 内置 Mock 数据库：种子数据复用原型，结构对齐后端《功能层对下接口》里的实体。
import { getSession, saveSession, clearSession } from '@/utils/session'
import { IDENTITIES, IDENTITY_SYSTEM, SYSTEMS, IDENTITY_DESC } from '@/utils/dict'
import { DEFAULT_GUIDE_CONTENT } from '@/utils/guide'
import { DIAGRAM_EXAMPLES, buildDiagramExample } from './diagramExamples'

const D1_REASON =
  '本院认为，依法成立的合同，自成立时生效。当事人应当按照约定全面履行自己的义务。' +
  '当事人一方未支付价款、报酬、租金、利息，或者不履行其他金钱债务的，对方可以请求其支付。' +
  '本案中，原、被告之间系劳务合同关系，原告已依约提供劳务，被告应按照原、被告之间的约定给付劳务报酬。' +
  '根据原告提交的欠条、微信转账记录可以认定，被告尚欠原告劳务报酬11000元，被告应向原告支付该11000元。' +
  '原告主张另有劳务报酬600元，但其提供的证据不足以证明其主张，对其主张被告支付该600元劳务报酬的请求，本院不予支持。' +
  '综上所述，依照《中华人民共和国民法典》第五百零二条、第五百零九条、第五百七十九条规定，判决如下：'

const D1_PIECES = [
  '依法成立的合同，自成立时生效。',
  '当事人应当按照约定全面履行自己的义务。',
  '当事人一方未支付价款、报酬、租金、利息，或者不履行其他金钱债务的，对方可以请求其支付。',
  '本案中，原、被告之间系劳务合同关系，',
  '原告已依约提供劳务，',
  '被告应按照原、被告之间的约定给付劳务报酬。',
  '根据原告提交的欠条、微信转账记录可以认定，',
  '被告尚欠原告劳务报酬11000元，',
  '被告应向原告支付该11000元。',
  '原告主张另有劳务报酬600元，',
  '但其提供的证据不足以证明其主张，',
  '对其主张被告支付该600元劳务报酬的请求，',
  '本院不予支持。'
]

const D1_SEGMENTS = [
  { id: 'P1', text: '依法成立的合同，自成立时生效。', type: 'GM-L' },
  { id: 'P2', text: '当事人应当按照约定全面履行自己的义务。', type: 'GM-L' },
  { id: 'P3', text: '当事人一方未支付价款、报酬、租金、利息，或者不履行其他金钱债务的，对方可以请求其支付。', type: 'GM-L' },
  { id: 'P4', text: '本案中，原、被告之间系劳务合同关系，', type: 'SM' },
  { id: 'P5', text: '原告已依约提供劳务，', type: 'SF' },
  { id: 'P6', text: '被告应按照原、被告之间的约定给付劳务报酬。', type: 'SM' },
  { id: 'P7', text: '根据原告提交的欠条、微信转账记录可以认定，', type: 'SF' },
  { id: 'P8', text: '被告尚欠原告劳务报酬11000元，', type: 'SF' },
  { id: 'P9', text: '被告应向原告支付该11000元。', type: 'SM' },
  { id: 'P10', text: '原告主张另有劳务报酬600元，', type: 'SF' },
  { id: 'P11', text: '但其提供的证据不足以证明其主张，', type: 'SF' },
  { id: 'P12', text: '对其主张被告支付该600元劳务报酬的请求，', type: 'SM' },
  { id: 'P13', text: '本院不予支持。', type: 'SM' }
]

const D1_RELATIONS = [
  { id: 'R1', type: 'J', members: ['P4', 'P5'], formal: 'J(P4, P5)' },
  { id: 'R2', type: 'M', members: ['R1', 'P2'], formal: 'M(J(P4, P5), P2)' },
  { id: 'R3', type: 'S', members: ['R2', 'P6'], formal: 'S(M(J(P4, P5), P2), P6)' },
  { id: 'R4', type: 'S', members: ['P7', 'P8'], formal: 'S(P7, P8)' },
  { id: 'R5', type: 'J', members: ['P8', 'P6'], formal: 'J(P8, P6)' },
  { id: 'R6', type: 'M', members: ['R5', 'P3'], formal: 'M(J(P8, P6), P3)' },
  { id: 'R7', type: 'S', members: ['R6', 'P9'], formal: 'S(M(J(P8, P6), P3), P9)' },
  { id: 'R8', type: 'S', members: ['P10', 'P12'], formal: 'S(P10, P12)' },
  { id: 'R9', type: 'A', members: ['P11', 'P10'], formal: 'A(P11, P10)' },
  { id: 'R10', type: 'S', members: ['P11', 'P13'], formal: 'S(P11, P13)' }
]

const D1_DIAGRAMS = [
  {
    id: 'dg1', title: '论证一（11000 元请求）',
    nodes: [
      { id: 'P2', x: 150, y: 110 }, { id: 'P4', x: 80, y: 300 }, { id: 'P5', x: 215, y: 300 },
      { id: 'P6', x: 410, y: 110 }, { id: 'P7', x: 80, y: 480 }, { id: 'P8', x: 225, y: 480 },
      { id: 'P3', x: 530, y: 300 }, { id: 'P9', x: 680, y: 300 }
    ],
    relNodes: [
      { id: 'n1', kind: 'plus', x: 145, y: 205 }, { id: 's1', kind: 'support', x: 280, y: 110 },
      { id: 's2', kind: 'support', x: 152, y: 480 }, { id: 'j2', kind: 'plus', x: 340, y: 260 },
      { id: 's3', kind: 'support', x: 605, y: 300 }
    ],
    edges: [
      { from: 'P4', to: 'n1' }, { from: 'P5', to: 'n1' }, { from: 'n1', to: 'P2', arrow: true },
      { from: 'P2', to: 's1' }, { from: 's1', to: 'P6', arrow: true },
      { from: 'P7', to: 's2' }, { from: 's2', to: 'P8', arrow: true },
      { from: 'P8', to: 'j2' }, { from: 'P6', to: 'j2' }, { from: 'j2', to: 'P3', arrow: true },
      { from: 'P3', to: 's3' }, { from: 's3', to: 'P9', arrow: true }
    ]
  },
  {
    id: 'dg2', title: '论证二（600 元请求）',
    nodes: [
      { id: 'P10', x: 120, y: 110 }, { id: 'P12', x: 400, y: 110 },
      { id: 'P11', x: 120, y: 340 }, { id: 'P13', x: 400, y: 340 }
    ],
    relNodes: [
      { id: 's4', kind: 'support', x: 260, y: 110 }, { id: 'a1', kind: 'attack', x: 120, y: 225 },
      { id: 's5', kind: 'support', x: 260, y: 340 }, { id: 'a2', kind: 'attack', x: 260, y: 225 }
    ],
    edges: [
      { from: 'P10', to: 's4' }, { from: 's4', to: 'P12', arrow: true },
      { from: 'P11', to: 'a1' }, { from: 'a1', to: 'P10', arrow: true },
      { from: 'P11', to: 's5' }, { from: 's5', to: 'P13', arrow: true },
      { from: 'P11', to: 'a2' }, { from: 'a2', to: 's4', arrow: true }
    ]
  }
]

// D2-D10 的切分段落（复用原型每份文书的 mock 标注数据）
const DOC_SEGMENTS = {
  D1: D1_SEGMENTS.map((s) => [s.text, s.type]),
  D2: [
    ['本案中，原、被告之间形成劳务合同关系，', 'SM'],
    ['原告已依约完成约定的劳务工作，', 'SF'],
    ['被告应当按约定支付相应劳务报酬。', 'SM'],
    ['被告抗辩原告的工作存在质量问题，', 'SF'],
    ['但未提供证据予以证明，', 'SF'],
    ['本院对该抗辩意见不予采纳。', 'SM']
  ],
  D3: [
    ['依法成立的合同受法律保护。', 'GM-L'],
    ['当事人一方不履行合同义务的，应当承担继续履行等违约责任。', 'GM-L'],
    ['本案中，被告拖欠原告劳务报酬的事实清楚，', 'SF'],
    ['双方结算确认欠付数额为 8600 元，', 'SF'],
    ['故被告应当支付原告劳务报酬 8600 元。', 'SM']
  ],
  D4: [
    ['当事人应当按照约定全面履行自己的义务。', 'GM-L'],
    ['买受人应当按照约定的数额支付价款。', 'GM-L'],
    ['被告收到货物后未按约定期限付款，', 'SF'],
    ['尚欠原告货款 25000 元。', 'SF'],
    ['被告应当支付上述货款并承担逾期付款的违约责任。', 'SM']
  ],
  D5: [
    ['当事人对自己提出的主张有责任提供证据。', 'GM-L'],
    ['原告提交的送货单与对账单可以相互印证，', 'SF'],
    ['能够证明被告尚欠货款 12000 元。', 'SF'],
    ['对原告要求支付该笔货款的请求，本院予以支持。', 'SM']
  ],
  D6: [
    ['出租人应当按照约定将租赁物交付承租人。', 'GM-L'],
    ['承租人应当按照约定的期限支付租金。', 'GM-L'],
    ['被告承租涉案房屋后连续两期未支付租金，', 'SF'],
    ['其行为已构成违约。', 'SM'],
    ['原告有权请求解除租赁合同。', 'SM']
  ],
  D7: [
    ['当事人协商一致，可以解除合同。', 'GM-L'],
    ['被告欠付租金且经原告催告后仍未支付，', 'SF'],
    ['双方租赁合同于催告期满之日解除。', 'SM']
  ],
  D8: [
    ['承租人无正当理由未支付租金的，', 'GM-L'],
    ['出租人可以要求承租人在合理期限内支付。', 'GM-L'],
    ['逾期不支付的，出租人可以解除合同。', 'GM-L'],
    ['被告逾期未付租金已明显超过合理期限。', 'SF']
  ],
  D9: [
    ['租赁期限届满，承租人应当返还租赁物。', 'GM-L'],
    ['原、被告之间的租赁合同已于上月到期，', 'SF'],
    ['被告仍占用涉案房屋拒不腾退。', 'SF'],
    ['被告应当腾退房屋并支付占用期间的使用费。', 'SM']
  ],
  D10: [
    ['依法成立的合同，自成立时生效。', 'GM-L'],
    ['本案中，双方之间存在买卖合同关系。', 'SM'],
    ['被告未按约定支付货款。', 'SF'],
    ['被告应当支付所欠货款。', 'SM']
  ]
}

function buildAnnotation(segPairs) {
  const pieces = segPairs.map((p, i) => ({ id: 's' + (i + 1), text: p[0] }))
  const segments = segPairs.map((p, i) => ({ id: 'P' + (i + 1), text: p[0], type: p[1] || '' }))
  return { pieces, segments, relations: [], diagram: null }
}

// 演示任务始终有可编辑的期限，方便以后重新启动 Mock 时使用。
const demoDeadline = new Date(Date.now() + 30 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10) + ' 23:59:00'
const diagramExampleTasks = DIAGRAM_EXAMPLES.map(example => ({
  id: 'T-DG' + example.id,
  name: '【图示示例】' + example.name,
  guide: 'v1.2',
  documentId: 'D-DG' + example.id,
  annotators: ['刘标注', '陈标注'],
  annotatorIds: ['u3', 'u4'],
  arbiter: '王仲裁',
  arbiterId: 'u6',
  managerId: 'u8',
  due: demoDeadline,
  status: 'CUTTING_CONFIRMED',
  teaching: false,
  publishedAt: '2026-12-16 09:00:00',
  workflow: { template: 'DIRECT_STRUCTURED', cuttingRequired: false, structuredRequired: true, diagramReviewRequired: true, arbitrationRequired: true }
}))

const diagramExampleDocuments = DIAGRAM_EXAMPLES.map(example => {
  const segments = example.segments.map(([text, type]) => [text, type])
  const id = 'D-DG' + example.id
  DOC_SEGMENTS[id] = segments
  return {
    id, taskId: 'T-DG' + example.id,
    title: example.name.split(' · ')[0] + '（模拟案例）',
    caseNo: '图示示例 ' + example.id,
    type: '原始判决书'
  }
})

// 仲裁员查看非 D1 文书时，根据段落推导一份可审查的示例关系与图示，
// 避免图示审查页拿到空数据。标注员的工作台仍使用原始空关系/图示。
function derivedAnnotation(data, docId) {
  const segments = data.segments || []
  const propositions = segments.filter((s) => ['SF', 'GF', 'SM', 'SM-C', 'GM-L', 'GM-I', 'GM-U', 'GM-M', 'GM-O'].includes(s.type))
  const relations = propositions.length >= 2
    ? [{ id: 'R1', type: 'S', members: [propositions[0].id, propositions[1].id], formal: `S(${propositions[0].id}, ${propositions[1].id})` }]
    : []
  const nodes = propositions.map((s, i) => ({ id: s.id, x: 150 + (i % 3) * 220, y: 110 + Math.floor(i / 3) * 150 }))
  const pos = Object.fromEntries(nodes.map((n) => [n.id, n]))
  const relNodes = []
  const edges = []
  relations.forEach((r, i) => {
    const members = r.members.filter((m) => pos[m])
    if (members.length < 2) return
    const rid = 'rn' + (i + 1)
    relNodes.push({ id: rid, kind: 'support', x: Math.round((pos[members[0]].x + pos[members[1]].x) / 2), y: Math.round((pos[members[0]].y + pos[members[1]].y) / 2) - 40 })
    edges.push({ from: members[0], to: rid }, { from: rid, to: members[1], arrow: true })
  })
  const diagram = nodes.length
    ? [{ id: 'dg-' + (docId || 'auto'), title: '论证图示', nodes, relNodes, edges }]
    : []
  return { ...data, relations, diagram }
}

const seed = {
  accounts: [
    { id: 'u1', account: 'admin', password: '123456', name: '李管理', unit: '课程组', status: 'ENABLED', roles: ['ADMIN', 'TEACHING_ADMIN'] },
    { id: 'u2', account: 'zhao', password: '123456', name: '赵老师', unit: '法学院', status: 'ENABLED', roles: ['TEACHER'] },
    { id: 'u3', account: 'liu', password: '123456', name: '刘标注', unit: '法学院', status: 'ENABLED', roles: ['ANNOTATOR'] },
    { id: 'u4', account: 'chen', password: '123456', name: '陈标注', unit: '法学院', status: 'ENABLED', roles: ['ANNOTATOR'] },
    { id: 'u5', account: 'zhangsan', password: '123456', name: '张三', unit: '法学院', status: 'ENABLED', roles: ['STUDENT', 'ANNOTATOR'] },
    { id: 'u6', account: 'wang', password: '123456', name: '王仲裁', unit: '课程组', status: 'ENABLED', roles: ['ARBITER'] },
    { id: 'u7', account: 'sun', password: '123456', name: '孙专家', unit: '法学院', status: 'ENABLED', roles: ['EXPERT'] },
    { id: 'u8', account: 'qian', password: '123456', name: '钱任务', unit: '课程组', status: 'ENABLED', roles: ['TASK_MANAGER'] },
    { id: 'u9', account: 'unitadmin', password: '123456', name: '王单元', unit: '软件学院', status: 'ENABLED', roles: ['UNIT_ADMIN'] },
    // 教学班级补充学生（供班级学习情况、分析中心等多班级/多学生学情数据使用）
    { id: 'u10', account: 'linxiao', password: '123456', name: '林晓', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u11', account: 'zhouran', password: '123456', name: '周然', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u12', account: 'wutong', password: '123456', name: '吴桐', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u13', account: 'zhengnan', password: '123456', name: '郑楠', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u14', account: 'xunuo', password: '123456', name: '许诺', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u15', account: 'shenning', password: '123456', name: '沈宁', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u16', account: 'suqing', password: '123456', name: '苏晴', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u17', account: 'hechuan', password: '123456', name: '何川', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u18', account: 'tangyue', password: '123456', name: '唐悦', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u19', account: 'luyao', password: '123456', name: '陆遥', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    { id: 'u20', account: 'jiangyu', password: '123456', name: '江予', unit: '法学院', status: 'ENABLED', roles: ['STUDENT'] },
    // 标注员补充账号（供标注质量分析、标注员画像等多标注员统计使用）
    { id: 'u21', account: 'guming', password: '123456', name: '顾明', unit: '法学院', status: 'ENABLED', roles: ['ANNOTATOR'] },
    { id: 'u22', account: 'xuning', password: '123456', name: '许宁', unit: '法学院', status: 'ENABLED', roles: ['ANNOTATOR'] }
  ],
  guide: {
    version: 'v1.2',
    importedAt: '2026-09-20 10:12',
    operator: '李管理',
    scope: '全部任务',
    // 可用版本列表：按导入时间倒序，最新版本在前（对齐后端 GuideRepository.findAvailable）
    versions: [
      { version: 'v1.2', importedAt: '2026-09-20 10:12', operator: '李管理', scope: '全部任务', status: 'ACTIVE' },
      { version: 'v1.1', importedAt: '2026-04-14 00:00', operator: '李管理', scope: '全部任务', status: 'ACTIVE' }
    ],
    parsed: JSON.parse(JSON.stringify(DEFAULT_GUIDE_CONTENT)),
    // 指南解析内容按版本保存：导入新版本时只覆盖对应版本，任务读取时取 task.guide 对应版本。
    parsedByVersion: {
      'v1.1': JSON.parse(JSON.stringify(DEFAULT_GUIDE_CONTENT)),
      'v1.2': JSON.parse(JSON.stringify(DEFAULT_GUIDE_CONTENT))
    },
    history: [
      { version: 'v1.1', date: '2026-04-14', operator: '李管理', note: '初版试用' },
      { version: 'v1.2', date: '2026-09-18', operator: '李管理', note: '六类非论证成分、SM-C 调整、图示规范' }
    ]
  },
  tasks: [
    ...diagramExampleTasks,
    { id: 'T1', name: '劳务合同纠纷标注（第一期）', guide: 'v1.2', documentId: 'D1', annotators: ['刘标注', '陈标注'], annotatorIds: ['u3', 'u4'], arbiter: '王仲裁', arbiterId: 'u6', managerId: 'u8', due: '2027-01-15 23:59:00', status: 'PUBLISHED', teaching: false, publishedAt: '2026-09-20 09:30:00', workflow: { template: 'FULL', cuttingRequired: true, structuredRequired: true, diagramReviewRequired: true, arbitrationRequired: true } },
    { id: 'T2', name: '买卖合同纠纷标注', guide: 'v1.2', documentId: 'D4', annotators: ['刘标注', '陈标注'], annotatorIds: ['u3', 'u4'], arbiter: '王仲裁', arbiterId: 'u6', managerId: 'u8', due: '2027-02-15 23:59:00', status: 'STRUCTURED_PENDING', teaching: false, publishedAt: '2026-09-15 10:00:00', workflow: { template: 'DIRECT_STRUCTURED', cuttingRequired: false, structuredRequired: true, diagramReviewRequired: true, arbitrationRequired: true } },
    { id: 'T3', name: '租赁合同纠纷标注', guide: 'v1.1', documentId: 'D6', annotators: ['刘标注', '陈标注'], annotatorIds: ['u3', 'u4'], arbiter: '王仲裁', arbiterId: 'u6', managerId: 'u8', due: '2026-11-30 23:59:00', status: 'CONFIRMED', teaching: false, publishedAt: '2026-09-01 08:45:00', workflow: { template: 'LIGHT', cuttingRequired: true, structuredRequired: true, diagramReviewRequired: false, arbitrationRequired: true } },
    { id: 'T4', name: '教学练习：文书一标准样例', guide: 'v1.2', documentId: 'D10', annotators: ['张三'], annotatorIds: ['u5'], arbiter: '赵老师', arbiterId: 'u2', managerId: 'u2', due: '2027-06-30 23:59:00', status: 'PUBLISHED', teaching: true, publishedAt: '2026-09-18 14:00:00', workflow: { template: 'LIGHT', cuttingRequired: true, structuredRequired: true, diagramReviewRequired: false, arbitrationRequired: false } }
  ],
  documents: [
    { id: 'D1', taskId: 'T1', title: '余某、徐某劳务合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初18909号', type: '原始判决书' },
    { id: 'D2', taskId: 'T1', title: '冯某与周某劳务合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初19012号', type: '原始判决书' },
    { id: 'D3', taskId: 'T1', title: '许某诉某装饰公司劳务合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初19107号', type: '原始判决书' },
    { id: 'D4', taskId: 'T2', title: '某商贸公司与某建材公司买卖合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初20101号', type: '原始判决书' },
    { id: 'D5', taskId: 'T2', title: '钱某与某五金公司买卖合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初20122号', type: '原始判决书' },
    { id: 'D6', taskId: 'T3', title: '郑某与王某房屋租赁合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初30001号', type: '原始判决书' },
    { id: 'D7', taskId: 'T3', title: '某地产公司与某餐饮公司房屋租赁合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初30015号', type: '原始判决书' },
    { id: 'D8', taskId: 'T3', title: '孙某与某物业公司房屋租赁合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初30028号', type: '原始判决书' },
    { id: 'D9', taskId: 'T3', title: '李某与某某公司房屋租赁合同纠纷民事一审民事判决书', caseNo: '(2023)苏0106民初30044号', type: '原始判决书' },
    { id: 'D10', taskId: 'T4', title: '教学练习：文书一标准样例', caseNo: '教学样例', type: '原始判决书' },
    { id: 'D11', taskId: '', title: '教学示例：买卖合同纠纷民事一审判决书', caseNo: '(2024)苏0106民初10001号', type: '原始判决书', system: 'TEACHING' },
    ...diagramExampleDocuments
  ],
  D1: {
    reasonText: D1_REASON,
    pieces: D1_PIECES.map((t, i) => ({ id: 's' + (i + 1), text: t })),
    segments: D1_SEGMENTS,
    relations: D1_RELATIONS,
    diagram: D1_DIAGRAMS,
    caseInfo: {
      caseNo: '(2023)苏0106民初18909号', court: '江苏省南京市鼓楼区人民法院', level: '基层法院',
      trial: '一审', date: '2023年12月28日', nature: '民事', cause: '劳务合同纠纷', resultType: '部分支持'
    }
  },
  adjudication: {
    versionA: '刘标注',
    versionB: '陈标注',
    diffs: [
      { id: 'd1', kind: '标签选择', target: 'P4', desc: 'P4 的要素类型不一致', a: 'SM', b: 'SF', resolved: false },
      { id: 'd2', kind: '标注边界', target: 'P7-P8', desc: '切割范围不一致：A 合并为一个要素，B 分为两个要素', a: '合并（1 个要素）', b: '拆分（2 个要素）', resolved: false },
      { id: 'd3', kind: '关系指向', target: 'R9', desc: '反对关系方向相反', a: 'A(P11, P10)', b: 'A(P10, P11)', resolved: false }
    ]
  },
  teaching: {
    quiz: [
      { q: '“应当理解为”最可能对应下列哪一标签？', options: ['GM-L 法律条文', 'GM-I 法律解释', 'GM-U 习惯与行业惯例'], answer: 1 },
      { q: '“本院不予采纳”属于哪一类非论证成分？', options: ['态度声明', '总结性陈述', '判决依据'], answer: 0 }
    ],
    studentDiffs: [
      { kind: '标签选择', desc: 'P4：标准为 SM，学生标为 SF', standard: 'SM', student: 'SF' },
      { kind: '标注边界', desc: 'P7–P8：标准为两个要素，学生合并为一个', standard: '拆分（P7、P8）', student: '合并（1 个）' },
      { kind: '关系指向', desc: 'R8：标准 S(P10, P12)，学生为 S(P12, P10)（方向相反）', standard: 'S(P10, P12)', student: 'S(P12, P10)' }
    ],
    comments: [
      { teacher: '赵老师', time: '2026-09-22 21:05', text: '整体结构正确；注意“道义概念（应/应当）是规范判断标志”，P4 属法律关系表述，应为 SM。' }
    ]
  },
  expertQuestions: [
    { id: 'q1', taskId: 'T1', documentId: 'D1', conflictId: 'd3', guideClause: '指南 8.2.4（关系方向判定）', conflictLabel: '关系方向', annotatorResults: '甲 A(P11, P10)；乙 A(P10, P11)', expertId: 'u7', status: 'PENDING', submittedAt: '2026-09-28 10:12' }
  ],
  finalVersion: {
    taskId: 'T3', documentId: 'D6', guideVersion: 'v1.1', confirmedBy: '王仲裁', confirmedAt: '2026-09-12T10:00:00', status: 'CONFIRMED'
  },
  // 按任务 + 文书隔离的最终版本（对齐后端 findFinalVersion(taskId, documentId, versionType)）
  finalVersions: [
    { taskId: 'T3', documentId: 'D6', guideVersion: 'v1.1', versionType: 'FINAL', confirmedBy: '王仲裁', confirmedAt: '2026-09-12T10:00:00', status: 'CONFIRMED' },
    { taskId: 'T3', documentId: 'D7', guideVersion: 'v1.1', versionType: 'FINAL', confirmedBy: '王仲裁', confirmedAt: '2026-09-12T10:00:00', status: 'CONFIRMED' },
    { taskId: 'T3', documentId: 'D8', guideVersion: 'v1.1', versionType: 'FINAL', confirmedBy: '王仲裁', confirmedAt: '2026-09-12T10:00:00', status: 'CONFIRMED' },
    { taskId: 'T3', documentId: 'D9', guideVersion: 'v1.1', versionType: 'FINAL', confirmedBy: '王仲裁', confirmedAt: '2026-09-12T10:00:00', status: 'CONFIRMED' }
  ],
  applications: [
    { id: 'ap1', account: 'zhou_annotator', name: '周同学', unit: '法学院', system: 'ANNOTATION', identity: 'ANNOTATOR', studentNo: '', teacherNo: '', note: '申请成为标注员，参与课程标注', submittedAt: '2026-09-25 09:00', status: 'PENDING' },
    { id: 'ap2', account: 'T002', name: '吴老师', unit: '法学院', system: 'TEACHING', identity: 'TEACHER', studentNo: '', teacherNo: 'T002', note: '申请教师账号', submittedAt: '2026-09-25 10:30', status: 'PENDING' },
    { id: 'ap3', account: 'zheng_admin', name: '郑管理', unit: '课程组', system: 'TEACHING', identity: 'TEACHING_ADMIN', studentNo: '', teacherNo: '', note: '申请教学系统管理员账号', submittedAt: '2026-09-24 14:00', status: 'PENDING' }
  ],
  notifications: [
    { id: 'n1', receiverId: 'u1', content: '周同学申请成为标注员，等待审批', type: '审批', time: '2026-09-25 09:00', read: false }
  ],
  knowledgePoints: [
    { id: 'kp1', teacherId: 'u2', name: '命题要素', category: '命题要素', description: 'SF/GF/SM/GM 及子类型', difficulty: '中', materialCount: 1, questionCount: 2 },
    { id: 'kp2', teacherId: 'u2', name: '支持关系', category: '关系类型', description: 'S 支持关系的判定', difficulty: '中', materialCount: 1, questionCount: 1 },
    { id: 'kp3', teacherId: 'u2', name: '文本切割', category: '文本切割', description: '按句号/分号/逗号切分', difficulty: '易', materialCount: 0, questionCount: 1 },
    { id: 'kp4', teacherId: 'u2', name: '反对关系', category: '关系类型', description: '反对关系 A(po, pc) 的识别与方向', difficulty: '中', materialCount: 0, questionCount: 0 },
    { id: 'kp5', teacherId: 'u2', name: '组合与匹配关系', category: '关系类型', description: '组合 J 与匹配 M 的区分与嵌套', difficulty: '难', materialCount: 0, questionCount: 0 },
    { id: 'kp6', teacherId: 'u2', name: '论证图示', category: '论证图示', description: '图示节点、连线与关系链规则', difficulty: '中', materialCount: 0, questionCount: 0 },
    { id: 'kp7', teacherId: 'u2', name: '判决依据识别', category: '非论证成分', description: '判决依据 JG 与判决结果 JD 的区分', difficulty: '易', materialCount: 0, questionCount: 0 }
  ],
  materials: [
    { id: 'm1', materialId: 'm1', teacherId: 'u2', title: '指南讲解：命题要素', type: '指南讲解', guideVersion: 'v1.2', points: ['kp1'], pointIds: ['kp1'], classId: 'c1', content: '', fileId: 'f_m1', fileName: '指南讲解-命题要素.pdf', fileFormat: 'pdf', status: '已发布', publishedAt: '2026-09-20 10:00' }
  ],
  questions: [
    { id: 'q1', classId: 'c1', teacherId: 'u2', type: '单选', stem: '“应当理解为”最可能对应哪一标签？', difficulty: '中', points: ['kp1'], options: ['GM-L 法律条文', 'GM-I 法律解释', 'GM-U 习惯与行业惯例'], answer: 'B', version: 1, status: '已发布' },
    { id: 'q2', classId: 'c1', teacherId: 'u2', type: '切割', stem: '请对裁判理由部分进行切分', difficulty: '中', points: ['kp3'], documentId: 'D1', guideVersion: 'v1.2', options: [], answer: JSON.stringify({ cut: ['20', '39', '82', '131', '185', '244'] }), version: 1, status: '已发布' }
  ],
  exercises: [
    { id: 'e1', teacherId: 'u2', name: '第一次理解确认练习', description: '指南学习后确认理解', deadline: '2027-06-30 23:59', allowRedo: true, guideVersion: 'v1.2', classId: 'c1', questionIds: ['q1'], status: '已发布', publishedAt: '2026-09-21 09:00' }
  ],
  answers: [
    { id: 'a1', studentId: 'u5', exerciseId: 'e1', score: 87.5, status: '已批改', submittedAt: '2026-09-22 20:18', differences: [{ dimension: '标签选择', object: 'P4', standard: 'SM', student: 'SF', note: '类型不一致' }], systemFeedback: '整体良好', teacherFeedback: { teacher: '赵老师', time: '2026-09-22 21:05', text: '注意道义概念是规范判断标志' }, items: [
      { questionId: 'q1', type: '单选', stem: '“应当理解为”最可能对应哪一标签？', answer: 'B', score: 100, differences: [], questionVersion: 1, standardAnswer: 'B' }
    ] }
  ],
  classes: [
    { id: 'c1', classId: 'c1', code: 'LAW-2501', classCode: 'LAW-2501', name: '法学2501班', term: '2026-2027-1', teacherId: 'u2', studentCount: 4 },
    { id: 'c2', classId: 'c2', code: 'LAW-2502', classCode: 'LAW-2502', name: '法学2502班', term: '2026-2027-1', teacherId: 'u2', studentCount: 4 },
    { id: 'c3', classId: 'c3', code: 'LAW-2503', classCode: 'LAW-2503', name: '法学2503班', term: '2026-2027-1', teacherId: 'u2', studentCount: 4 }
  ],
  classMembers: [
    { classId: 'c1', studentId: 'u5', studentNo: '20250001', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c1', studentId: 'u10', studentNo: '20250002', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c1', studentId: 'u11', studentNo: '20250003', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c1', studentId: 'u12', studentNo: '20250004', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c2', studentId: 'u13', studentNo: '20250101', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c2', studentId: 'u14', studentNo: '20250102', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c2', studentId: 'u15', studentNo: '20250103', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c2', studentId: 'u16', studentNo: '20250104', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c3', studentId: 'u17', studentNo: '20250201', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c3', studentId: 'u18', studentNo: '20250202', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c3', studentId: 'u19', studentNo: '20250203', joinedAt: '2026-09-01', status: '在班' },
    { classId: 'c3', studentId: 'u20', studentNo: '20250204', joinedAt: '2026-09-01', status: '在班' }
  ],
  // 已确认任务对应的统一切分（演示数据）
  unifiedCuts: [
    { taskId: 'T3', documentId: 'D6', round: 'CUTTING', sourceAnnotatorId: 'u3', createdAt: '2026-09-05 10:00:00' },
    { taskId: 'T3', documentId: 'D7', round: 'CUTTING', sourceAnnotatorId: 'u3', createdAt: '2026-09-05 10:00:00' },
    { taskId: 'T3', documentId: 'D8', round: 'CUTTING', sourceAnnotatorId: 'u3', createdAt: '2026-09-05 10:00:00' },
    { taskId: 'T3', documentId: 'D9', round: 'CUTTING', sourceAnnotatorId: 'u3', createdAt: '2026-09-05 10:00:00' }
  ],
  // 单位（单元）与申请（演示数据）
  units: [
    { unitId: 'unit1', name: '软件学院', nameNorm: '软件学院', code: 'SE', status: 'ACTIVE', adminAccountId: 'u9', adminName: '王单元', adminLogin: 'unitadmin', memberCount: 1, createdAt: '2026-09-01 10:00:00' },
    { unitId: 'unit2', name: '法学院', nameNorm: '法学院', code: 'LAW', status: 'ACTIVE', adminAccountId: 'u2', adminName: '赵老师', adminLogin: 'zhao', memberCount: 2, createdAt: '2026-09-01 10:00:00' }
  ],
  // 单位管理员审批：申请加入已有单位
  unitApplications: [
    { applicationId: 'uja1', name: '周同学', unitId: 'unit1', unitName: '软件学院', identity: 'STUDENT', identityName: '学生', systemName: '教学系统', studentNo: '20250002', submittedAt: '2026-09-25 09:00', status: 'PENDING', note: '申请加入软件学院', approvals: [] }
  ],
  // 总管理员审批：申请新建单位
  newUnitApplications: [
    { applicationId: 'nua1', name: '郑老师', unitMode: 'NEW', requestedUnitName: '数学学院', identity: 'TEACHER', identityName: '教师', teacherNo: 'T003', submittedAt: '2026-09-24 14:00', status: 'PENDING', note: '申请新建数学学院单元', approvals: [] }
  ]
}

// 每次请求临时保存的标注修改（内存态，刷新后回到种子）
const annotations = Object.fromEntries(DIAGRAM_EXAMPLES.flatMap(example =>
  ['u3', 'u4'].map(annotatorId => [
    `${annotatorId}:T-DG${example.id}:D-DG${example.id}`,
    { ...buildDiagramExample(example, buildAnnotation), annotatorId }
  ])
))

function docSegmentsOf(docId) {
  return DOC_SEGMENTS[docId] || []
}

const db = {
  accounts: seed.accounts,
  guide: seed.guide,
  tasks: seed.tasks,
  documents: seed.documents,
  D1: seed.D1,
  adjudication: seed.adjudication,
  teaching: seed.teaching,
  expertQuestions: seed.expertQuestions,
  finalVersion: seed.finalVersion,
  finalVersions: seed.finalVersions,
  applications: seed.applications,
  notifications: seed.notifications,
  knowledgePoints: seed.knowledgePoints,
  materials: seed.materials,
  questions: seed.questions,
  exercises: seed.exercises,
  answers: seed.answers,
  classes: seed.classes,
  classMembers: seed.classMembers,
  unifiedCuts: seed.unifiedCuts,
  units: seed.units,
  unitApplications: seed.unitApplications,
  newUnitApplications: seed.newUnitApplications,
  annotations,
  guideReadings: {},
  materialReadings: {},
  // 运行时新增状态：冲突集合、图示审查记录、上传文件、导入去重指纹等
  conflictSets: {},
  diagramReviews: {},
  uploadedFiles: {},
  importedFiles: [],
  importedFingerprints: [],
  studentDrafts: {},
  teacherThresholds: {},
  importRecords: {},
  session: getSession() || null,
  docSegmentsOf,
  buildAnnotation,
  derivedAnnotation
}

// —— 身份与会话辅助 ——

export function describeIdentity(identity) {
  return {
    system: IDENTITY_SYSTEM[identity],
    systemName: SYSTEMS[IDENTITY_SYSTEM[identity]],
    identity,
    identityName: IDENTITIES[identity],
    description: IDENTITY_DESC[identity]
  }
}

export function accountOptions(account) {
  return account.roles.map((r) => describeIdentity(r))
}

export function makeSession(account, system, identity) {
  return {
    credential: 'mock-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8),
    accountId: account.id,
    name: account.name,
    unit: account.unit,
    system: system || null,
    identity: identity || null,
    systemName: system ? SYSTEMS[system] : '',
    identityName: identity ? IDENTITIES[identity] : ''
  }
}

export function currentAccount(dbState) {
  const s = dbState.session
  if (!s) return null
  return dbState.accounts.find((a) => a.id === s.accountId) || null
}

export function requireSession(ctx) {
  const s = ctx.db.session
  const cred = (ctx.headers && ctx.headers.Authorization) || ''
  if (!s || !cred || cred !== s.credential) {
    return { fail: true, message: '登录已失效，请重新登录' }
  }
  const account = currentAccount(ctx.db)
  if (!account) {
    return { fail: true, message: '账号不存在' }
  }
  if (account.status !== 'ENABLED') {
    return { fail: true, message: '账号已停用，请联系管理员' }
  }
  // 管理员可能在会话存续期间收回身份，必须每次校验账号当前角色。
  if (s.identity && !account.roles.includes(s.identity)) {
    return { fail: true, message: '当前账号已失去该身份，请重新登录' }
  }
  return { fail: false, session: s, account }
}

// —— Mock 数据持久化（localStorage）：刷新后新建/修改的数据不丢失，方便手测 ——
const PERSIST_KEYS = [
  'accounts', 'guide', 'tasks', 'documents', 'D1', 'adjudication', 'teaching',
  'expertQuestions', 'finalVersion', 'finalVersions', 'applications', 'notifications',
  'knowledgePoints', 'materials', 'questions', 'exercises', 'answers', 'classes',
  'classMembers', 'unifiedCuts', 'annotations', 'guideReadings', 'materialReadings',
  'conflictSets', 'diagramReviews', 'uploadedFiles', 'importedFiles',
  'importedFingerprints', 'studentDrafts', 'teacherThresholds', 'importRecords'
]
const STORAGE_KEY = 'seii.mock.db.v2'

export function saveDbState(dbState) {
  try {
    const snapshot = {}
    for (const key of PERSIST_KEYS) snapshot[key] = dbState[key]
    localStorage.setItem(STORAGE_KEY, JSON.stringify(snapshot))
  } catch (e) { /* 忽略序列化失败（如含不可序列化的文件对象） */ }
}

function restoreDbState(dbState) {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY))
    if (!saved) return
    for (const key of PERSIST_KEYS) {
      if (saved[key] != null) dbState[key] = saved[key]
    }
  } catch (e) { /* 忽略损坏的本地数据，回退到种子数据 */ }
}

let _db = null
export function getDb() {
  if (!_db) {
    restoreDbState(db)
    _db = db
  }
  return _db
}
