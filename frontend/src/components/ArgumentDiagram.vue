<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { DEFAULT_DIAGRAM_RULES } from '@/utils/guide'

// diagrams: 数组，每个 { id, title, nodes:[{id,type,x,y}], relNodes:[{id,type,kind,x,y}], edges:[{from,to,type,arrow}] }
// segments: 可选的命题段落，用于在节点里显示原文摘要，而不是只显示 P1/P2。
const props = defineProps({
  diagrams: { type: Array, required: true },
  segments: { type: Array, default: () => [] },
  rules: { type: Object, default: null },
  readonly: { type: Boolean, default: false },
  activeNodeId: { type: String, default: '' },
  activeNodeIds: { type: Array, default: () => [] },
  activeRelIds: { type: Array, default: () => [] },
  nodeStatusMap: { type: Object, default: () => ({}) },
  displayIdMap: { type: Object, default: () => ({}) },
  compact: { type: Boolean, default: false }
})
const emit = defineEmits(['change', 'node-click', 'rel-click'])

const localDiagrams = ref([])
const zoom = ref(1)
const rootRef = ref(null)
const baseWidth = ref(0)
let resizeObserver = null
let lastDevicePixelRatio = 1
let skipBaseWidthUntil = 0
// 拖动节点时保持当前可视区域不变，避免 viewBox 随坐标实时缩放导致节点看起来“拖不动”；松手后再重新适配视口
let viewBoxCache = new Map()

// 以当前容器宽度为基准计算像素宽度：
// - 普通窗口宽度变化时跟随容器重新适配；
// - 浏览器页面缩放会改变 devicePixelRatio，此时保留原基准宽度，让图示随页面一起缩放，
//   而不是因为容器 CSS 宽度变小被反向抵消。
function measureBaseWidth(force = false) {
  const dpr = window.devicePixelRatio || 1
  if (!force && Math.abs(dpr - lastDevicePixelRatio) > 0.001) {
    lastDevicePixelRatio = dpr
    skipBaseWidthUntil = performance.now() + 500
    return
  }
  if (!force && performance.now() < skipBaseWidthUntil) return
  lastDevicePixelRatio = dpr
  const root = rootRef.value
  if (!root) return
  const scroll = root.querySelector('.svg-scroll')
  const rawAvailable = scroll ? scroll.clientWidth - 28 : root.clientWidth - 30
  const available = props.compact ? Math.min(rawAvailable, 600) : rawAvailable
  if (available > 120) baseWidth.value = Math.floor(available)
}
const svgWidth = computed(() => baseWidth.value > 0
  ? `${Math.round(baseWidth.value * zoom.value)}px`
  : `${zoom.value * 100}%`)
const W = 1400
const H = 1000
const NODE_W = 252
const NODE_H = 112
const REL_R = 14
const PLUS_COLOR = 'var(--accent, #8a5a3b)'
function asArray(value) {
  return Array.isArray(value) ? value : []
}
function num(value, fallback = 0) {
  const n = Number(value)
  return Number.isFinite(n) ? n : fallback
}
function normalizeDiagram(dg, index) {
  const value = dg && typeof dg === 'object' ? dg : {}
  // 旧版图示按 170px 小卡片坐标保存，新版卡片放大到 252px 并需要更宽的间距；
  // 未带 layoutVersion 的旧数据在首次打开时等比放大坐标，保存后写入 layoutVersion=2 不再重复缩放。
  const legacyScale = value.layoutVersion === 2 ? 1 : 1.9
  return {
    ...value,
    layoutVersion: 2,
    id: value.id || 'dg' + (index + 1),
    title: value.title || '论证图示',
    nodes: asArray(value.nodes).map((n, i) => ({
      ...(n && typeof n === 'object' ? n : {}),
      id: n?.id || 'P' + (i + 1),
      x: Math.round(num(n?.x) * legacyScale),
      y: Math.round(num(n?.y) * legacyScale)
    })),
    relNodes: asArray(value.relNodes).map((n, i) => ({
      ...(n && typeof n === 'object' ? n : {}),
      id: n?.id || 'rn' + (i + 1),
      x: Math.round(num(n?.x) * legacyScale),
      y: Math.round(num(n?.y) * legacyScale)
    })),
    edges: asArray(value.edges).map((e) => {
      const edge = e && typeof e === 'object' ? e : {}
      return { ...edge, from: edge.from ?? '', to: edge.to ?? '', arrow: !!edge.arrow }
    })
  }
}

const rules = computed(() => {
  const source = props.rules && typeof props.rules === 'object' ? props.rules : {}
  const edges = { ...DEFAULT_DIAGRAM_RULES.edges, ...(source.edges || {}) }
  // 只在图示内替换指南的默认亮蓝色，节点、线条、箭头和图例共用同一色值。
  for (const type of ['J', 'M']) {
    const rule = edges[type]
    if (rule && String(rule.color).toLowerCase() === DEFAULT_DIAGRAM_RULES.edges[type].color) {
      edges[type] = { ...rule, color: PLUS_COLOR }
    }
  }
  return {
    nodes: { ...DEFAULT_DIAGRAM_RULES.nodes, ...(source.nodes || {}) },
    edges,
    legend: Array.isArray(source.legend) && source.legend.length ? source.legend : DEFAULT_DIAGRAM_RULES.legend
  }
})

const segmentMap = computed(() => Object.fromEntries(
  asArray(props.segments).filter((item) => item?.id).map((item) => [item.id, item])
))
function segmentText(id) {
  return String(segmentMap.value[id]?.text || '').replace(/\s+/g, ' ').trim()
}

function nodeExcerpt(id) {
  // 卡片只展示摘要，保留命题内部标点及配对的引号、括号。
  return segmentText(id).replace(/[，。！？；：、,.!?;:…]+$/u, '').trimEnd()
}

// 图示样式严格读取指南的 diagramRules（节点形状/填充/颜色、关系节点与连线颜色/方向）。
function mixWithWhite(color, weight = 0.12) {
  const match = /^#([0-9a-f]{6})$/i.exec(String(color || ''))
  if (!match) return '#ecf5ff'
  const value = parseInt(match[1], 16)
  const channel = (shift) => Math.round(((value >> shift) & 255) * weight + 255 * (1 - weight))
  return '#' + [channel(16), channel(8), channel(0)]
    .map((v) => v.toString(16).padStart(2, '0')).join('')
}

function nodeStyle(node) {
  const rule = rules.value.nodes[node.type] || {}
  return {
    shape: rule.shape || 'rect',
    fill: rule.fill || 'light',
    color: rule.color || '#409eff',
    label: rule.label || node.type || '命题'
  }
}

function relStyle(rel) {
  const rule = rules.value.edges[rel.type] || {}
  const fallbackFill = rel.kind === 'support' ? 'solid' : rel.kind === 'attack' ? 'hollow' : 'plus'
  return {
    shape: rule.nodeShape || 'circle',
    fill: rule.nodeFill || fallbackFill,
    color: rule.color || (rel.kind === 'plus' ? PLUS_COLOR : '#303133')
  }
}

function fillColor(style) {
  if (style.fill === 'solid') return style.color
  if (style.fill === 'light') return mixWithWhite(style.color, 0.12)
  return '#fff'
}
function nodeStatus(id) {
  return props.nodeStatusMap && id ? props.nodeStatusMap[id] || '' : ''
}
function isNodeActive(id) {
  if (!id) return false
  return id === props.activeNodeId || (props.activeNodeIds || []).includes(id)
}
function isRelActive(id) {
  return !!id && (props.activeRelIds || []).includes(id)
}
function isEdgeActive(e) {
  return isRelActive(e?.from) || isRelActive(e?.to)
}
function displayNodeId(id) {
  return (props.displayIdMap && props.displayIdMap[id]) || id
}
function nodeVisual(node) {
  const base = nodeStyle(node)
  const st = nodeStatus(node?.id)
  if (st === 'ok') {
    return {
      ...base,
      color: '#15803d',
      stroke: '#16a34a',
      fill: isNodeActive(node.id) ? '#dcfce7' : '#f4fbf6',
      tagBg: '#dcfce7',
      dash: undefined
    }
  }
  if (st === 'cut_err') {
    return {
      ...base,
      color: '#b91c1c',
      stroke: '#dc2626',
      fill: isNodeActive(node.id) ? '#fee2e2' : '#fff8f8',
      tagBg: '#fee2e2',
      dash: '6 4'
    }
  }
  if (st === 'el_err' || st === 'diff') {
    return {
      ...base,
      color: '#b91c1c',
      stroke: '#dc2626',
      fill: isNodeActive(node.id) ? '#fee2e2' : '#fff8f8',
      tagBg: '#fee2e2',
      dash: undefined
    }
  }
  return {
    ...base,
    stroke: base.color,
    fill: isNodeActive(node?.id) ? mixWithWhite(base.color, 0.32) : '#fffefb',
    tagBg: mixWithWhite(base.color, 0.12),
    dash: undefined
  }
}
// 默认指南的矩形节点共享同一个蓝色。仅为这套默认样式区分命题类别，保留自定义指南颜色。
function cardStyle(node) {
  const st = nodeStatus(node?.id)
  if (st) {
    const visual = nodeVisual(node)
    return {
      '--tone': visual.color,
      '--outline': visual.stroke,
      '--tint': visual.fill
    }
  }
  const { color, fill } = nodeStyle(node)
  const standard = fill === 'light' && String(color).toLowerCase() === '#409eff'
  const family = String(node.type || '').split('-')[0]
  const tones = { GM: '#916139', SM: '#526c49', SF: '#66684f', GF: '#66684f' }
  const accent = standard ? tones[family] || '#766959' : color
  const emphasis = standard && family === 'SM'
  return {
    '--tone': accent,
    '--outline': standard && !emphasis ? '#dcd5c9' : mixWithWhite(accent, 0.72),
    '--tint': mixWithWhite(accent, emphasis || !standard ? 0.1 : 0.035)
  }
}
function legendColor(index) {
  const edges = rules.value.edges || {}
  if (index === 0) return edges.S?.color || '#303133'
  if (index === 1) return edges.A?.color || '#303133'
  if (index === 2) return edges.J?.color || edges.M?.color || PLUS_COLOR
  return edges.I?.color || '#606266'
}

const DEFAULT_LEGEND_SHORT = ['支持关系', '反对关系', '组合或匹配关系', '同一关系']
function legendLabel(item, index) {
  if (props.compact) {
    const text = String(item ?? '').trim()
    const matched = text.match(/^([^：:]+)[：:]/)
    if (matched) return matched[1].trim()
    if (text.length > 12) return `${text.slice(0, 12)}…`
  }
  return item === DEFAULT_DIAGRAM_RULES.legend[index] ? DEFAULT_LEGEND_SHORT[index] : item
}
function dashArray(style) {
  if (style === 'dashed') return '6 4'
  if (style === 'dotted') return '2 4'
  return undefined
}

function pos(diagram, id) {
  const node = diagram.nodes.find((item) => item.id === id)
  if (node) return { x: node.x, y: node.y, type: 'node' }
  const rel = diagram.relNodes.find((item) => item.id === id)
  if (rel) return { x: rel.x, y: rel.y, type: 'rel' }
  return null
}

function roundedOrthogonalPath(points, radius = 10) {
  if (!points.length) return ''
  let d = `M ${points[0].x} ${points[0].y}`
  for (let i = 1; i < points.length - 1; i += 1) {
    const prev = points[i - 1]
    const cur = points[i]
    const next = points[i + 1]
    const v1 = { x: cur.x - prev.x, y: cur.y - prev.y }
    const v2 = { x: next.x - cur.x, y: next.y - cur.y }
    const len1 = Math.hypot(v1.x, v1.y)
    const len2 = Math.hypot(v2.x, v2.y)
    const r = Math.min(radius, len1 / 2, len2 / 2)
    if (r <= 0.1) {
      d += ` L ${cur.x} ${cur.y}`
      continue
    }
    const p1 = { x: cur.x - (v1.x / len1) * r, y: cur.y - (v1.y / len1) * r }
    const p2 = { x: cur.x + (v2.x / len2) * r, y: cur.y + (v2.y / len2) * r }
    d += ` L ${p1.x} ${p1.y} Q ${cur.x} ${cur.y} ${p2.x} ${p2.y}`
  }
  const last = points[points.length - 1]
  return `${d} L ${last.x} ${last.y}`
}

function axisSegmentHitsRect(x1, y1, x2, y2, rect, pad = 8) {
  const left = rect.left - pad
  const right = rect.right + pad
  const top = rect.top - pad
  const bottom = rect.bottom + pad
  if (Math.abs(x1 - x2) < 0.001) {
    const minY = Math.min(y1, y2)
    const maxY = Math.max(y1, y2)
    return x1 >= left && x1 <= right && maxY >= top && minY <= bottom
  }
  if (Math.abs(y1 - y2) < 0.001) {
    const minX = Math.min(x1, x2)
    const maxX = Math.max(x1, x2)
    return y1 >= top && y1 <= bottom && maxX >= left && minX <= right
  }
  return false
}

// 矩形使用边缘上的独立接点，避免多条指向同一命题的箭头重合。
function connector(diagram, from, to) {
  const start = pos(diagram, from)
  const end = pos(diagram, to)
  if (!start || !end) return null
  const dx = end.x - start.x
  const dy = end.y - start.y
  const length = Math.hypot(dx, dy) || 1
  const unit = { x: dx / length, y: dy / length }
  const horizontal = Math.abs(dx) > NODE_W / 2 + REL_R + 8
  const vertical = Math.abs(dy) > NODE_H / 2 + REL_R + 8 || (!horizontal && Math.abs(dy) > NODE_H / 2)
  const rect = (id) => {
    const node = diagram.nodes.find((item) => item.id === id)
    return node && nodeStyle(node).shape !== 'circle'
  }
  const anchor = (point, id, sign) => {
    if (rect(id)) {
      if (vertical) {
        const offset = Math.max(-68, Math.min(68, dx * 0.42))
        return { x: point.x + sign * offset, y: point.y + sign * Math.sign(dy) * NODE_H / 2 }
      }
      return { x: point.x + sign * Math.sign(dx) * NODE_W / 2, y: point.y }
    }
    const radius = point.type === 'rel' ? REL_R : 22
    const direction = vertical ? { x: 0, y: Math.sign(dy) }
      : horizontal ? { x: Math.sign(dx), y: 0 } : unit
    return { x: point.x + sign * direction.x * radius, y: point.y + sign * direction.y * radius }
  }
  const a = anchor(start, from, 1)
  const b = anchor(end, to, -1)
  const line = `M ${a.x} ${a.y}`
  let path = `${line} L ${b.x} ${b.y}`
  let direction = unit
  if (vertical || horizontal) {
    // 横向连线交换坐标轴，共用同一条圆角折线路径。
    const [x1, y1, x2, y2] = vertical ? [a.x, a.y, b.x, b.y] : [a.y, a.x, b.y, b.x]
    const point = (x, y) => vertical ? `${x} ${y}` : `${y} ${x}`
    const mid = (y1 + y2) / 2
    const radius = Math.min(11, Math.abs(x2 - x1) / 2, Math.abs(y2 - y1) / 3)
    const rx = radius * Math.sign(x2 - x1)
    const ry = radius * Math.sign(y2 - y1)
    path = `${line} L ${point(x1, mid - ry)} Q ${point(x1, mid)} ${point(x1 + rx, mid)}
      L ${point(x2 - rx, mid)} Q ${point(x2, mid)} ${point(x2, mid + ry)} L ${point(x2, y2)}`
    direction = vertical ? { x: 0, y: Math.sign(dy) } : { x: Math.sign(dx), y: 0 }
  }

  // 横向折线若会穿过其他命题卡片/关系节点，则改走上方或下方的绕行通道。
  if (!vertical && horizontal) {
    const obstacles = [
      ...diagram.nodes.filter(n => n.id !== from && n.id !== to).map(n => ({
        left: n.x - NODE_W / 2, right: n.x + NODE_W / 2,
        top: n.y - NODE_H / 2, bottom: n.y + NODE_H / 2
      })),
      ...diagram.relNodes.filter(r => r.id !== from && r.id !== to).map(r => ({
        left: r.x - REL_R - 6, right: r.x + REL_R + 6,
        top: r.y - REL_R - 6, bottom: r.y + REL_R + 6
      }))
    ]
    const midX = (a.x + b.x) / 2
    const baseSegments = [
      [a.x, a.y, midX, a.y],
      [midX, a.y, midX, b.y],
      [midX, b.y, b.x, b.y]
    ]
    const blocked = obstacles.some(rectItem => baseSegments.some(seg =>
      axisSegmentHitsRect(seg[0], seg[1], seg[2], seg[3], rectItem, 10)))
    if (blocked) {
      const corridorLeft = Math.min(a.x, b.x) - 10
      const corridorRight = Math.max(a.x, b.x) + 10
      const corridorObstacles = obstacles.filter(item => item.right > corridorLeft && item.left < corridorRight)
      const srcHalfH = start.type === 'rel' ? REL_R : NODE_H / 2
      const tgtHalfH = end.type === 'rel' ? REL_R : NODE_H / 2
      const laneAbove = Math.min(...corridorObstacles.map(item => item.top), start.y - srcHalfH, end.y - tgtHalfH) - 24
      const laneBelow = Math.max(...corridorObstacles.map(item => item.bottom), start.y + srcHalfH, end.y + tgtHalfH) + 24
      const abovePoints = [
        { x: start.x, y: start.y - srcHalfH },
        { x: start.x, y: laneAbove },
        { x: end.x, y: laneAbove },
        { x: end.x, y: end.y - tgtHalfH }
      ]
      const belowPoints = [
        { x: start.x, y: start.y + srcHalfH },
        { x: start.x, y: laneBelow },
        { x: end.x, y: laneBelow },
        { x: end.x, y: end.y + tgtHalfH }
      ]
      const aboveCost = Math.abs(abovePoints[0].y - laneAbove) + Math.abs(abovePoints[3].y - laneAbove)
      const belowCost = Math.abs(belowPoints[0].y - laneBelow) + Math.abs(belowPoints[3].y - laneBelow)
      const useBelow = belowCost <= aboveCost
      const points = useBelow ? belowPoints : abovePoints
      return {
        path: roundedOrthogonalPath(points, 10),
        tip: points[points.length - 1],
        direction: useBelow ? { x: 0, y: -1 } : { x: 0, y: 1 },
        fromRelation: start.type === 'rel' && end.type === 'node'
      }
    }
  }

  return { path, tip: b, direction, fromRelation: start.type === 'rel' && end.type === 'node' }
}
function edgeStyle(e, diagram) {
  const relId = diagram.relNodes.some((r) => r.id === e.from) ? e.from
    : diagram.relNodes.some((r) => r.id === e.to) ? e.to : ''
  const rel = diagram.relNodes.find((r) => r.id === relId)
  const type = e.type || rel?.type
  const rule = rules.value.edges[type] || {}
  return {
    color: rule.color || (rel?.kind === 'plus' ? PLUS_COLOR : '#303133'),
    lineStyle: rule.lineStyle || 'solid',
    arrow: rule.arrow != null ? !!rule.arrow : ['S', 'A', 'M'].includes(type)
  }
}

function arrowHeadPoints(tip, ux, uy) {
  const size = 9
  const px = -uy
  const py = ux
  const baseX = tip.x - ux * size
  const baseY = tip.y - uy * size
  return [
    `${tip.x},${tip.y}`,
    `${baseX + px * size * 0.55},${baseY + py * size * 0.55}`,
    `${baseX - px * size * 0.55},${baseY - py * size * 0.55}`
  ].join(' ')
}

function edgesOf(diagram) {
  // 生成器会同时保存「目标 → 关系」和「关系 → 目标」，只绘制一次重合的线段。
  const arrows = new Set(diagram.edges.filter(e => e.arrow).map(e => JSON.stringify([e.from, e.to, e.type])))
  return diagram.edges.flatMap((edge, index) => {
    if (!edge.arrow && arrows.has(JSON.stringify([edge.to, edge.from, edge.type]))) return []
    const route = connector(diagram, edge.from, edge.to)
    if (!route) return []
    const style = edgeStyle(edge, diagram)
    const directed = style.arrow && (route.fromRelation || edge.arrow)
    return [{
      key: index,
      from: edge.from,
      to: edge.to,
      style,
      path: route.path,
      head: directed ? arrowHeadPoints(route.tip, route.direction.x, route.direction.y) : null
    }]
  })
}
// 本地保留一份可编辑的图示数据；拖动时修改它并触发重绘，松手后把完整布局回传给父页面保存。
watch(() => props.diagrams, (value) => {
  localDiagrams.value = asArray(value).map((dg, index) => normalizeDiagram(dg, index))
  viewBoxCache = new Map()
}, { immediate: true, deep: true })
watch(() => props.compact, () => { measureBaseWidth(true) })

function diagramViewBox(diagram) {
  if (!diagram.nodes.length && !diagram.relNodes.length) return '0 0 900 520'
  let minX = Infinity
  let maxX = -Infinity
  let minY = Infinity
  let maxY = -Infinity
  const extend = (x1, y1, x2, y2) => {
    minX = Math.min(minX, x1, x2)
    maxX = Math.max(maxX, x1, x2)
    minY = Math.min(minY, y1, y2)
    maxY = Math.max(maxY, y1, y2)
  }
  for (const node of diagram.nodes) {
    extend(node.x - NODE_W / 2, node.y - NODE_H / 2, node.x + NODE_W / 2, node.y + NODE_H / 2)
  }
  for (const rel of diagram.relNodes) {
    const r = REL_R + 12
    extend(rel.x - r, rel.y - r, rel.x + r, rel.y + r)
  }
  // 留出适量周边空白，拖动节点时仍有调整空间
  const pad = 64
  const minW = 790
  const minH = 360
  let x = minX - pad
  let y = minY - pad
  let width = maxX - minX + pad * 2
  let height = maxY - minY + pad * 2
  if (width < minW) {
    x -= (minW - width) / 2
    width = minW
  }
  if (height < minH) {
    y -= (minH - height) / 2
    height = minH
  }
  return `${Math.round(x)} ${Math.round(y)} ${Math.round(width)} ${Math.round(height)}`
}

const rendered = computed(() => localDiagrams.value.map((dg, index) => {
  const normalized = normalizeDiagram(dg, index)
  const cacheKey = `${index}:${normalized.id}`
  let box = viewBoxCache.get(cacheKey)
  if (!box) {
    box = diagramViewBox(normalized)
    viewBoxCache.set(cacheKey, box)
  }
  return { ...normalized, edges: edgesOf(normalized), viewBox: box }
}))

function relationSymbol(rel) {
  const fill = relStyle(rel).fill
  if (fill === 'plus') return '+'
  if (fill === 'slash') return '/'
  if (['S', 'A', 'J', 'M', 'I'].includes(rel.type)) return rel.type
  return ''
}

let dragging = null
let lastDragEndAt = -Infinity
function clickAfterDrag() {
  return performance.now() - lastDragEndAt < 150
}
function onRelClick(r) {
  if (clickAfterDrag()) return
  emit('rel-click', r)
}
function onNodeClick(n) {
  if (clickAfterDrag()) return
  emit('node-click', n)
}
function svgPoint(e, svg) {
  const matrix = svg?.getScreenCTM?.()
  if (matrix && svg.createSVGPoint) {
    const pt = svg.createSVGPoint()
    pt.x = e.clientX
    pt.y = e.clientY
    const local = pt.matrixTransform(matrix.inverse())
    return { x: local.x, y: local.y }
  }
  const rect = svg.getBoundingClientRect()
  return {
    x: ((e.clientX - rect.left) / rect.width) * W,
    y: ((e.clientY - rect.top) / rect.height) * H
  }
}
function parseViewBox(value) {
  const parts = String(value || '').trim().split(/\s+/).map(Number)
  if (parts.length === 4 && parts.every(Number.isFinite) && parts[2] > 0 && parts[3] > 0) {
    return { x: parts[0], y: parts[1], width: parts[2], height: parts[3] }
  }
  return { x: 0, y: 0, width: W, height: H }
}
function onNodeDown(e, diagramIndex, kind, id) {
  if (props.readonly) return
  const diagram = localDiagrams.value[diagramIndex]
  if (!diagram) return
  e.preventDefault()
  const target = e.currentTarget
  const svg = target?.ownerSVGElement || target?.closest?.('svg') || null
  if (!svg) return
  const point = svgPoint(e, svg)
  const node = (kind === 'rel' ? diagram.relNodes : diagram.nodes).find(item => item.id === id)
  if (!node) return
  const box = parseViewBox(rendered.value[diagramIndex]?.viewBox)
  const halfW = kind === 'rel' ? REL_R + 2 : NODE_W / 2
  const halfH = kind === 'rel' ? REL_R + 2 : NODE_H / 2
  const edgePad = 4
  const minX = box.x + halfW + edgePad
  const minY = box.y + halfH + edgePad
  const maxX = Math.max(minX, box.x + box.width - halfW - edgePad)
  const maxY = Math.max(minY, box.y + box.height - halfH - edgePad)
  // 冻结当前 viewBox，拖动时只移动节点，不让整张图跟着缩放或平移
  const cacheKey = `${diagramIndex}:${diagram.id || normalizedIdOf(diagram, diagramIndex)}`
  if (!viewBoxCache.has(cacheKey)) viewBoxCache.set(cacheKey, rendered.value[diagramIndex]?.viewBox || diagramViewBox(diagram))
  dragging = {
    diagramIndex, kind, id, svg, moved: false,
    offsetX: point.x - node.x, offsetY: point.y - node.y,
    minX, maxX, minY, maxY
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}
function normalizedIdOf(diagram, index) {
  return diagram?.id || `dg${index + 1}`
}
function onMove(e) {
  if (!dragging) return
  const diagram = localDiagrams.value[dragging.diagramIndex]
  if (!diagram) return
  const p = svgPoint(e, dragging.svg)
  const list = dragging.kind === 'rel' ? diagram.relNodes : diagram.nodes
  const node = list.find((item) => item.id === dragging.id)
  if (!node) return
  node.x = Math.round(Math.min(dragging.maxX, Math.max(dragging.minX, p.x - dragging.offsetX)))
  node.y = Math.round(Math.min(dragging.maxY, Math.max(dragging.minY, p.y - dragging.offsetY)))
  dragging.moved = true
}
function onUp() {
  const active = dragging
  dragging = null
  window.removeEventListener('mousemove', onMove)
  window.removeEventListener('mouseup', onUp)
  if (active?.moved) {
    lastDragEndAt = performance.now()
    emit('change', JSON.parse(JSON.stringify(localDiagrams.value)))
  }
}
onMounted(() => {
  measureBaseWidth(true)
  if (typeof ResizeObserver !== 'undefined' && rootRef.value) {
    resizeObserver = new ResizeObserver(() => measureBaseWidth())
    resizeObserver.observe(rootRef.value)
  } else {
    window.addEventListener('resize', measureBaseWidth)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('mousemove', onMove)
  window.removeEventListener('mouseup', onUp)
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  } else {
    window.removeEventListener('resize', measureBaseWidth)
  }
})
</script>

<template>
  <div ref="rootRef" class="diagram-panel" :class="{ compact }">
    <div v-if="rendered.length === 0" class="empty">
      <el-empty description="暂无图示，请先在「关系」页建立关系后生成" />
    </div>

    <div v-for="(dg, di) in rendered" :key="dg.id" class="diagram-wrap">
      <div class="dg-head">
        <div class="dg-title">{{ dg.title }}</div>
        <el-button-group class="zoom">
          <el-button size="small" aria-label="缩小" :disabled="zoom <= 0.5" @click="zoom = Math.max(0.5, +(zoom - 0.2).toFixed(1))">−</el-button>
          <el-button size="small" aria-label="重置" title="重置缩放" @click="zoom = 1">{{ Math.round(zoom * 100) }}%</el-button>
          <el-button size="small" aria-label="放大" :disabled="zoom >= 2" @click="zoom = Math.min(2, +(zoom + 0.2).toFixed(1))">＋</el-button>
        </el-button-group>
      </div>
      <div class="svg-scroll">
        <svg
          class="diagram-svg"
          :style="{ width: svgWidth }"
          :viewBox="dg.viewBox"
          preserveAspectRatio="xMidYMid meet"
        >
          <g v-for="e in dg.edges" :key="e.key">
            <path v-if="e.style.lineStyle !== 'none'" :d="e.path" fill="none"
                  :stroke="isEdgeActive(e) ? '#8b5e34' : e.style.color" :stroke-width="isEdgeActive(e) ? 2.8 : 1.55" stroke-linecap="round"
                  :stroke-dasharray="dashArray(e.style.lineStyle)" />
            <polygon v-if="e.head" :points="e.head" :fill="isEdgeActive(e) ? '#8b5e34' : e.style.color" />
          </g>

          <g v-for="r in dg.relNodes" :key="r.id" class="rel-group"
             :style="{ cursor: readonly ? 'pointer' : 'move' }" @mousedown="onNodeDown($event, di, 'rel', r.id)" @click.stop="onRelClick(r)">
            <title>{{ r.id }} · {{ r.type }}</title>
            <template v-if="relStyle(r).shape === 'square'">
              <rect :x="r.x - 17" :y="r.y - 17" width="34" height="34" rx="8" :fill="isRelActive(r.id) ? '#8b5e34' : fillColor(relStyle(r))"
                    :stroke="isRelActive(r.id) ? '#8b5e34' : relStyle(r).color" :stroke-width="isRelActive(r.id) ? 3 : 2.4" />
            </template>
            <template v-else>
              <circle :cx="r.x" :cy="r.y" :r="REL_R + 6" fill="transparent" />
              <circle :cx="r.x" :cy="r.y" :r="REL_R" :fill="isRelActive(r.id) ? '#8b5e34' : fillColor(relStyle(r))"
                      :stroke="isRelActive(r.id) ? '#8b5e34' : relStyle(r).color" :stroke-width="relStyle(r).fill === 'solid' || isRelActive(r.id) ? 0 : 2" />
            </template>
            <text :x="r.x" :y="r.y + (relStyle(r).fill === 'plus' ? -2 : 0.5)" text-anchor="middle" dominant-baseline="central"
                  :font-size="relStyle(r).fill === 'plus' ? 18 : 14"
                  font-weight="700" :fill="relStyle(r).fill === 'solid' || isRelActive(r.id) ? '#fff' : relStyle(r).color">{{ relationSymbol(r) }}</text>
          </g>

          <g v-for="n in dg.nodes" :key="n.id" class="node-group"
             :style="{ cursor: readonly ? 'pointer' : 'move' }" @mousedown="onNodeDown($event, di, 'node', n.id)" @click.stop="onNodeClick(n)">
            <title>{{ displayNodeId(n.id) }} · {{ n.type }} {{ segmentText(n.id) }}</title>
            <template v-if="nodeStyle(n).shape === 'circle'">
              <circle :cx="n.x" :cy="n.y" :r="REL_R + 6" :fill="nodeVisual(n).stroke" fill-opacity=".12" />
              <circle :cx="n.x" :cy="n.y" r="22" :fill="isNodeActive(n.id) ? nodeVisual(n).fill : '#fff'" :stroke="nodeVisual(n).stroke" :stroke-width="isNodeActive(n.id) ? 3 : 2" :stroke-dasharray="nodeVisual(n).dash" />
              <text :x="n.x" :y="n.y + 1" text-anchor="middle" dominant-baseline="central" font-size="15" font-weight="700"
                    :fill="nodeVisual(n).color">{{ displayNodeId(n.id) }}</text>
            </template>
            <template v-else>
              <foreignObject :x="n.x - NODE_W / 2" :y="n.y - NODE_H / 2" :width="NODE_W" :height="NODE_H" overflow="visible">
                <div xmlns="http://www.w3.org/1999/xhtml" class="proposition"
                     :class="{ active: isNodeActive(n.id), 'status-ok': nodeStatus(n.id) === 'ok', 'status-cut-err': nodeStatus(n.id) === 'cut_err', 'status-error': ['el_err', 'diff'].includes(nodeStatus(n.id)) }"
                     :style="cardStyle(n)" :title="displayNodeId(n.id) + ' · ' + nodeStyle(n).label + ' ' + segmentText(n.id)"
                     @mousedown.stop="onNodeDown($event, di, 'node', n.id)" @click.stop="onNodeClick(n)">
                  <div class="proposition-head">
                    <span class="number">{{ displayNodeId(n.id) }}</span>
                    <span class="category">{{ nodeStyle(n).label }}</span>
                  </div>
                  <div class="excerpt" :class="{ placeholder: !nodeExcerpt(n.id) }">{{ nodeExcerpt(n.id) || '未填写命题内容' }}</div>
                </div>
              </foreignObject>
            </template>
          </g>
        </svg>
      </div>

      <div class="legend">
        <span v-for="(item, index) in rules.legend" :key="index" class="lg" :title="item">
          <i v-if="index === 0" class="dot solid" :style="{ background: legendColor(0) }" />
          <i v-else-if="index === 1" class="dot hollow" :style="{ borderColor: legendColor(1) }" />
          <i v-else-if="index === 2" class="dot plus" :style="{ color: legendColor(2), borderColor: legendColor(2) }">+</i>
          <i v-else class="dot rect" :style="{ color: legendColor(index), borderColor: legendColor(index) }">/</i>
          {{ legendLabel(item, index) }}
        </span>
      </div>
      <details v-if="dg.nodes.length" class="node-index">
        <summary>命题索引（{{ dg.nodes.length }}）</summary>
        <div class="node-index-grid">
          <div v-for="n in dg.nodes" :key="'idx-' + n.id" class="node-index-item" :class="{ active: isNodeActive(n.id) }" @click.stop="onNodeClick(n)">
            <span class="idx-id">{{ displayNodeId(n.id) }}</span>
            <span class="idx-type">{{ n.type || '命题' }}</span>
            <span class="idx-text">{{ segmentText(n.id) || '未填写命题内容' }}</span>
          </div>
        </div>
      </details>
    </div>
  </div>
</template>

<style scoped>
.diagram-panel { min-height: 0; overflow: auto; }
.diagram-wrap {
  background: linear-gradient(140deg, #fdfbf7, #f8f6f1 48%, #fcfbf8);
  border: 1px solid var(--line);
  border-radius: 14px;
  padding: 14px 16px 10px;
  margin-bottom: 12px;
}
.dg-head, .legend, .lg { display: flex; align-items: center; }
.dg-head { justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.dg-title { font-family: var(--font-display); font-weight: 600; font-size: 18px; }
.legend { gap: 8px 22px; flex-wrap: wrap; padding-top: 12px; border-top: 1px solid var(--line); }
.lg { gap: 7px; font-size: 12px; color: var(--ink-2); }
.dot {
  display: inline-grid; place-items: center; flex: none;
  width: 15px; height: 15px; border-radius: 50%;
  border: 1.5px solid transparent; background: white;
  font: 600 12px/1 var(--font-sans);
}
.dot.plus { padding-bottom: 2px; }
.dot.rect { border-radius: 4px; }
.zoom {
  display: inline-flex; align-items: center; flex: none; margin-left: auto; padding: 2px;
  border-radius: 18px; border: 1px solid var(--line);
  background: #ffffffc9; box-shadow: 0 2px 6px #49371b0c;
}
.zoom :deep(.el-button) { background: transparent; border: 0; border-radius: 14px; font-variant-numeric: tabular-nums; }
.zoom :deep(.el-button:hover:not(:disabled)) { background: var(--paper-deep); }
.svg-scroll {
  overflow: auto;
  max-height: 74vh;
  padding: 14px;
  background: radial-gradient(#978a6b30 .75px, transparent 1px) center / 18px 18px;
}
.diagram-svg { display: block; height: auto; max-width: none; margin: 0 auto; user-select: none; }
.rel-group:hover { filter: drop-shadow(0 2px 3px #39280e33); }
.proposition {
  height: 100%; padding: 0 16px; border-radius: 11px;
  border: 1px solid var(--outline);
  background: linear-gradient(148deg, #fffffff2, #ffffff57 62%, #ffffff13), var(--tint);
  background: linear-gradient(148deg, #fffffff2, #ffffff57 62%, #ffffff13), color-mix(in srgb, var(--tint) 76%, transparent);
  backdrop-filter: blur(8px);
  box-shadow: inset 0 1px 1px #fff, inset 0 -1px 2px #ffffffb3, 0 2px 3px #40331b08, 0 6px 12px #40331b10;
  transition: border-color .15s, box-shadow .15s;
}
.proposition:hover {
  border-color: var(--tone);
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--tone) 15%, transparent), 0 6px 15px #40331b1c;
}
.proposition.status-cut-err { border-style: dashed; }
.proposition.active {
  border-color: #8b5e34;
  border-style: solid;
  box-shadow: 0 0 0 2px color-mix(in srgb, #8b5e34 22%, transparent), 0 6px 15px #40331b1c;
  background: color-mix(in srgb, var(--tone) 16%, white);
}
.proposition-head {
  display: flex; align-items: center; gap: 12px; height: 36px;
  border-bottom: 1px solid #7f745926; font-size: 13px; font-weight: 600;
}
.number { font: 600 13px var(--font-sans); color: var(--ink-2); }
.category { color: var(--tone); white-space: nowrap; text-overflow: ellipsis; overflow: hidden; }
.category::before {
  content: ''; display: inline-block; width: 8px; height: 8px;
  border-radius: 50%; background: currentColor; margin-right: 6px; vertical-align: 1px;
}
.excerpt {
  margin-top: 6px; display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3;
  overflow: hidden; overflow-wrap: anywhere; line-break: strict; text-align: left;
  font: 500 15px/21px var(--font-display); color: var(--ink);
}
.placeholder { color: var(--muted); }
.empty { padding: 8px 0; }
.empty :deep(.el-empty) { padding: 10px 0; }
.empty :deep(.el-empty__image) { width: 56px; height: 56px; }
.empty :deep(.el-empty__description) { margin-top: 4px; }
.node-index { margin-top: 10px; border-top: 1px dashed var(--line); padding-top: 8px; }
.node-index summary { cursor: pointer; font-size: 12px; color: var(--muted); outline: none; }
.node-index summary:hover { color: var(--ink); }
.node-index-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr)); gap: 6px 18px; margin-top: 8px; }
.node-index-item { display: flex; gap: 8px; font-size: 12px; line-height: 1.55; cursor: pointer; }
.node-index-item.active { background: #f7ead6; border-radius: 5px; box-shadow: inset 3px 0 0 var(--accent); }
.idx-id { color: var(--accent); font-weight: 600; flex: none; }
.idx-type { color: var(--faint); flex: none; }
.idx-text { color: var(--ink-2); word-break: break-all; }
.compact .diagram-wrap { padding: 8px 10px; margin-bottom: 6px; border-radius: 12px; }
.compact .dg-title { font-size: 15px; }
.compact .dg-head { gap: 6px; }
.compact .zoom :deep(.el-button) { padding: 4px 8px; font-size: 11px; }
.compact .svg-scroll { max-height: 330px; padding: 8px; }
.compact .legend { padding-top: 8px; gap: 4px 14px; }
.compact .lg { font-size: 11px; gap: 5px; }
.compact .dot { width: 13px; height: 13px; font-size: 10px; }
.compact .node-index { margin-top: 6px; padding-top: 6px; }
.compact .node-index-grid { grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr)); gap: 4px 14px; }
/* 紧凑模式下 SVG 会按容器宽度等比缩小，适当放大卡片内文字以保持可读性 */
.compact .proposition { padding: 0 14px; }
.compact .proposition-head { height: 40px; gap: 8px; font-size: 17px; }
.compact .number { font-size: 17px; }
.compact .category::before { width: 9px; height: 9px; margin-right: 4px; }
.compact .excerpt { margin-top: 5px; font-size: 20px; line-height: 25px; -webkit-line-clamp: 2; }
@media (max-width: 640px) {
  .compact .svg-scroll { max-height: 280px; }
}
</style>
