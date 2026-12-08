// 指南结构化内容：代码 + 中文名 + 分组 + 图示规则。
// 真实后端会返回任务绑定指南的内容；Mock 和旧数据缺少字段时回退到这里。

import { NON_PROP_TYPES, SUBTYPE_NAME } from './dict'

export const DEFAULT_NON_PROP_TYPES = NON_PROP_TYPES.map((item) => ({
  ...item,
  group: '非命题',
  description: ''
}))

export const DEFAULT_PROP_TYPES = [
  { code: 'SF', name: '个别事实判断', group: '事实', description: '关于案件中个别对象的事实判断，正确性依赖于具体的个案事实。' },
  { code: 'GF', name: '一般事实判断', group: '事实', description: '为规范适用提供经验或背景支撑，具有类案的可重复适用性。' },
  { code: 'SM', name: '个别规范判断', group: '个别规范', description: '具体相关主体做出的具有法律意义的评价判断。' },
  { code: 'SM-C', name: '合同及合同解释', group: '个别规范', description: '来源于合同条款或对合同条款的规范性解释。' },
  { code: 'GM', name: '一般规范判断', group: '一般规范', description: '构成法律论证的规范基础，是连接个案事实与裁判结论的核心要素。' },
  { code: 'GM-L', name: '法律条文', group: '一般规范', description: '对权威性规范性文件内容的直接引用或完全转述。' },
  { code: 'GM-I', name: '法律解释', group: '一般规范', description: '对法律条文含义、适用范围或适用条件所作的解释性判断。' },
  { code: 'GM-U', name: '习惯与行业惯例', group: '一般规范', description: '来源于社会习惯、交易习惯或行业通行规则的规范性判断。' },
  { code: 'GM-M', name: '道德与价值观念', group: '一般规范', description: '基于价值判断、公序良俗或基本原则作出的规范性判断。' },
  { code: 'GM-O', name: '其他规范判断', group: '一般规范', description: '无法稳定归入其他类型的一般规范判断。' }
]

export const DEFAULT_RELATION_TYPES = [
  { code: 'S', name: '支持关系', lineStyle: 'solid', arrow: true, color: '#303133', formal: 'S(pi, pj)', description: '任意两个命题之间的有序对，前者支持后者。' },
  { code: 'A', name: '反对关系', lineStyle: 'solid', arrow: true, color: '#303133', formal: 'A(po, pc)', description: '任意两个命题之间的有序对，前者反对后者。' },
  { code: 'J', name: '组合关系', lineStyle: 'solid', arrow: false, color: '#409eff', formal: 'J(p1, p2, …, pn)', description: '多个命题之间的合取结构。' },
  { code: 'M', name: '匹配关系', lineStyle: 'solid', arrow: true, color: '#409eff', formal: 'M(ps, pg)', description: '个别判断与一般判断之间的有序对。' },
  { code: 'I', name: '同一关系', lineStyle: 'solid', arrow: false, color: '#606266', formal: 'I(p1, p2, …, pn)', description: '多个命题语义等同。' }
]

export const DEFAULT_DIAGRAM_RULES = {
  nodes: Object.fromEntries(DEFAULT_PROP_TYPES.map((item) => [item.code, {
    shape: 'rect',
    fill: 'light',
    color: '#409eff',
    label: item.name
  }])),
  edges: {
    S: { lineStyle: 'solid', arrow: true, color: '#303133', nodeShape: 'circle', nodeFill: 'solid', label: '支持关系' },
    A: { lineStyle: 'solid', arrow: true, color: '#303133', nodeShape: 'circle', nodeFill: 'hollow', label: '反对关系' },
    J: { lineStyle: 'solid', arrow: false, color: '#409eff', nodeShape: 'circle', nodeFill: 'plus', label: '组合关系' },
    M: { lineStyle: 'solid', arrow: true, color: '#409eff', nodeShape: 'circle', nodeFill: 'plus', label: '匹配关系' },
    I: { lineStyle: 'solid', arrow: false, color: '#606266', nodeShape: 'square', nodeFill: 'slash', label: '同一关系' }
  },
  legend: [
    '实心圆：支持关系节点，箭头指向被支持命题',
    '空心圆：反对关系节点，箭头指向被反对命题',
    '“+”圆：组合或匹配关系节点',
    '“/”矩形：同一关系'
  ]
}

export const DEFAULT_GUIDE_CONTENT = {
  nonProps: DEFAULT_NON_PROP_TYPES,
  props: DEFAULT_PROP_TYPES,
  relations: DEFAULT_RELATION_TYPES,
  diagramRules: DEFAULT_DIAGRAM_RULES
}

const TYPE_NAME = Object.fromEntries(
  [...DEFAULT_NON_PROP_TYPES, ...DEFAULT_PROP_TYPES].map((item) => [item.code, item.name])
)
const RELATION_NAME = Object.fromEntries(DEFAULT_RELATION_TYPES.map((item) => [item.code, item.name]))

export function normalizeGuideContent(raw) {
  const source = raw && typeof raw === 'object' ? raw : {}
  const nonProps = normalizeTypes(source.nonProps, DEFAULT_NON_PROP_TYPES, false)
  const props = normalizeTypes(source.props, DEFAULT_PROP_TYPES, true)
  const relations = normalizeRelations(source.relations)
  return {
    nonProps,
    props,
    relations,
    diagramRules: normalizeDiagramRules(source.diagramRules, props, relations)
  }
}

export function normalizeTypes(value, fallback, proposition) {
  if (!Array.isArray(value) || value.length === 0) return fallback
  return value
    .map((item) => {
      if (typeof item === 'string') {
        return {
          code: item,
          name: TYPE_NAME[item] || item,
          group: proposition ? guessGroup(item) : '非命题',
          description: ''
        }
      }
      if (!item || typeof item !== 'object' || !item.code) return null
      return {
        code: String(item.code),
        name: item.name || TYPE_NAME[item.code] || String(item.code),
        group: item.group || (proposition ? guessGroup(item.code) : '非命题'),
        description: item.description || ''
      }
    })
    .filter(Boolean)
}

function normalizeRelations(value) {
  if (!Array.isArray(value) || value.length === 0) return DEFAULT_RELATION_TYPES
  return value
    .map((item) => {
      if (typeof item === 'string') {
        const code = item.trim().split(/\s+/)[0]
        return relationDefaults(code, item.replace(code, '').trim())
      }
      if (!item || typeof item !== 'object' || !item.code) return null
      return relationDefaults(item.code, item.name, item)
    })
    .filter(Boolean)
}

function relationDefaults(code, name, source = {}) {
  const base = DEFAULT_RELATION_TYPES.find((item) => item.code === code) || {
    code,
    name: name || code,
    lineStyle: 'solid',
    arrow: true,
    color: '#909399',
    formal: '',
    description: ''
  }
  return {
    ...base,
    ...source,
    code,
    name: name || source.name || base.name,
    formal: source.formal || base.formal,
    description: source.description || base.description
  }
}

export function normalizeDiagramRules(value, props, relations) {
  const source = value && typeof value === 'object' ? value : {}
  const nodes = { ...DEFAULT_DIAGRAM_RULES.nodes }
  for (const item of props || []) {
    nodes[item.code] = {
      ...(nodes[item.code] || { shape: 'rect', fill: 'light', color: '#409eff' }),
      label: item.name,
      ...(source.nodes && source.nodes[item.code] ? source.nodes[item.code] : {})
    }
  }
  if (source.nodes && typeof source.nodes === 'object') {
    for (const [code, rule] of Object.entries(source.nodes)) {
      if (!rule || typeof rule !== 'object') continue
      nodes[code] = { ...(nodes[code] || { shape: 'rect', fill: 'light', color: '#409eff' }), ...rule }
    }
  }

  const edges = { ...DEFAULT_DIAGRAM_RULES.edges }
  for (const item of relations || []) {
    const base = DEFAULT_DIAGRAM_RULES.edges[item.code] || {
      lineStyle: item.lineStyle || 'solid',
      arrow: !!item.arrow,
      color: item.color || '#909399',
      nodeShape: 'circle',
      nodeFill: 'hollow',
      label: item.name
    }
    edges[item.code] = { ...base, label: item.name }
  }
  if (source.edges && typeof source.edges === 'object') {
    for (const [code, rule] of Object.entries(source.edges)) {
      if (!rule || typeof rule !== 'object') continue
      edges[code] = { ...(edges[code] || {}), ...rule }
    }
  }

  return {
    nodes,
    edges,
    legend: Array.isArray(source.legend) && source.legend.length
      ? source.legend.filter(Boolean)
      : DEFAULT_DIAGRAM_RULES.legend
  }
}

export function guideTypeName(content, code) {
  if (!code) return '未标'
  const found = [...(content?.nonProps || []), ...(content?.props || [])]
    .find((item) => item.code === code)
  return found?.name || TYPE_NAME[code] || SUBTYPE_NAME[code] || code
}

export function guideRelationName(content, code) {
  const found = (content?.relations || []).find((item) => item.code === code)
  return found?.name || RELATION_NAME[code] || code
}

export function basePropTypes(content) {
  const props = content?.props || DEFAULT_PROP_TYPES
  const bases = props.filter((item) => ['SF', 'GF', 'SM', 'GM'].includes(item.code))
  return bases.length ? bases : DEFAULT_PROP_TYPES.filter((item) => ['SF', 'GF', 'SM', 'GM'].includes(item.code))
}

export function subtypeItems(content, baseCode) {
  const props = content?.props || DEFAULT_PROP_TYPES
  if (baseCode === 'GM') return props.filter((item) => item.code.startsWith('GM-'))
  if (baseCode === 'SM') return props.filter((item) => item.code === 'SM-C')
  return []
}

function guessGroup(code) {
  if (code.startsWith('GM')) return '一般规范'
  if (code.startsWith('SM')) return '个别规范'
  if (code.startsWith('SF') || code.startsWith('GF')) return '事实'
  return ''
}
