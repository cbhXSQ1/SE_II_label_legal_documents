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
let measureRaf = 0
let lastDevicePixelRatio = 1
let skipBaseWidthUntil = 0

// 以当前容器宽度为基准计算像素宽度：
// - 普通窗口宽度变化时跟随容器重新适配；
// - 浏览器页面缩放会改变 devicePixelRatio，此时保留原基准宽度，让图示随页面一起缩放，
//   而不是因为容器 CSS 宽度变小被反向抵消。
// 注意：必须使用外层 root 宽度并固定扣掉垂直滚动条槽位，不能读取 .svg-scroll.clientWidth。
// 否则当图示高度接近 max-height 时，内部纵向滚动条出现/消失会让 clientWidth 来回变化，
// 导致 SVG 宽度与高度反复震荡、下方内容持续位移和闪烁。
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
  let horizontalChrome = 30
  if (scroll) {
    const style = window.getComputedStyle(scroll)
    horizontalChrome = (parseFloat(style.borderLeftWidth) || 0)
      + (parseFloat(style.borderRightWidth) || 0)
      + (parseFloat(style.paddingLeft) || 0)
      + (parseFloat(style.paddingRight) || 0)
  }
  // 与 .svg-scroll 的 scrollbar-gutter: stable 对应，始终预留 10px 纵向滚动条宽度
  const rawAvailable = root.clientWidth - horizontalChrome - 10
  const available = props.compact ? Math.min(rawAvailable, 520) : rawAvailable
  if (available > 120) {
    const next = Math.floor(available)
    if (next !== baseWidth.value) baseWidth.value = next
  }
}
const svgWidth = computed(() => baseWidth.value > 0
  ? `${Math.round(baseWidth.value * zoom.value)}px`
  : `${zoom.value * 100}%`)
const W = 1400
const H = 1000
const NODE_W = 252
const NODE_H = 108
const REL_R = 17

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
  return {
    nodes: { ...DEFAULT_DIAGRAM_RULES.nodes, ...(source.nodes || {}) },
    edges: { ...DEFAULT_DIAGRAM_RULES.edges, ...(source.edges || {}) },
    legend: Array.isArray(source.legend) && source.legend.length ? source.legend : DEFAULT_DIAGRAM_RULES.legend
  }
})

function legendLabel(item) {
  if (!props.compact) return item
  const text = String(item ?? '').trim()
  const matched = text.match(/^([^：:]+)[：:]/)
  if (matched) return matched[1].trim()
  return text.length > 14 ? `${text.slice(0, 14)}…` : text
}

const segmentMap = computed(() => Object.fromEntries(
  asArray(props.segments).filter((item) => item?.id).map((item) => [item.id, item])
))
function segmentText(id) {
  return String(segmentMap.value[id]?.text || '').replace(/\s+/g, ' ').trim()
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
    color: rule.color || '#303133'
  }
}

function fillColor(style) {
  if (style.fill === 'solid') return style.color
  if (style.fill === 'light') return mixWithWhite(style.color, 0.12)
  return '#fff'
}
function textColor(style) {
  return style.fill === 'solid' ? '#fff' : style.color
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
  const st = props.nodeStatusMap && node?.id ? props.nodeStatusMap[node.id] : ''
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
function nodeFill(node) {
  return nodeVisual(node).fill
}

function legendColor(index) {
  const edges = rules.value.edges || {}
  if (index === 0) return edges.S?.color || '#303133'
  if (index === 1) return edges.A?.color || '#303133'
  if (index === 2) return edges.J?.color || edges.M?.color || '#409eff'
  return edges.I?.color || '#606266'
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

// 从中心沿 (ux,uy) 到节点边界的距离；矩形要按半宽/半高裁切，否则线会钻进框里。
function nodeExtent(diagram, id, ux, uy) {
  const node = diagram.nodes.find((item) => item.id === id)
  if (!node) return REL_R
  if (nodeStyle(node).shape === 'circle') return 16
  const halfW = NODE_W / 2
  const halfH = NODE_H / 2
  const tx = Math.abs(ux) > 1e-6 ? halfW / Math.abs(ux) : Infinity
  const ty = Math.abs(uy) > 1e-6 ? halfH / Math.abs(uy) : Infinity
  return Math.min(tx, ty)
}

function edgeStyle(e, diagram) {
  const relId = diagram.relNodes.some((r) => r.id === e.from) ? e.from
    : diagram.relNodes.some((r) => r.id === e.to) ? e.to : ''
  const rel = diagram.relNodes.find((r) => r.id === relId)
  const type = e.type || rel?.type
  const rule = rules.value.edges[type] || {}
  return {
    color: rule.color || '#303133',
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
  return diagram.edges.map((e, index) => {
    const a = pos(diagram, e.from)
    const b = pos(diagram, e.to)
    if (!a || !b) return { ...e, key: index, start: null, end: null, head: null, style: edgeStyle(e, diagram) }
    const dx = b.x - a.x
    const dy = b.y - a.y
    const len = Math.hypot(dx, dy) || 1
    const ux = dx / len
    const uy = dy / len
    const startExtent = nodeExtent(diagram, e.from, ux, uy)
    const endExtent = nodeExtent(diagram, e.to, ux, uy)
    const start = { x: a.x + ux * startExtent, y: a.y + uy * startExtent }
    const end = { x: b.x - ux * endExtent, y: b.y - uy * endExtent }
    const style = edgeStyle(e, diagram)
    const directed = (a.type === 'rel' && b.type === 'node' && style.arrow) || (e.arrow && style.arrow)
    return {
      ...e,
      key: index,
      style,
      start,
      end,
      head: directed ? arrowHeadPoints(end, ux, uy) : null
    }
  })
}

// 本地保留一份可编辑的图示数据；拖动时修改它并触发重绘，松手后把完整布局回传给父页面保存。
watch(() => props.diagrams, (value) => {
  localDiagrams.value = asArray(value).map((dg, index) => normalizeDiagram(dg, index))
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
  const pad = 46
  const minW = 620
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
  return { ...normalized, edges: edgesOf(normalized), viewBox: diagramViewBox(normalized) }
}))

function wrapText(text, perLine = 15, maxLines = 3) {
  const clean = String(text || '').replace(/\s+/g, '').trim()
  if (!clean) return []
  const lines = []
  for (let i = 0; i < clean.length && lines.length < maxLines; i += perLine) {
    lines.push(clean.slice(i, i + perLine))
  }
  if (clean.length > perLine * maxLines) {
    lines[lines.length - 1] = lines[lines.length - 1].slice(0, perLine - 1) + '…'
  }
  return lines
}
function nodeLines(node) {
  return wrapText(segmentText(node.id), 15, 3)
}
function relationSymbol(rel) {
  const fill = relStyle(rel).fill
  if (fill === 'plus') return '+'
  if (fill === 'slash') return '/'
  if (['S', 'A', 'J', 'M', 'I'].includes(rel.type)) return rel.type
  return ''
}

let dragging = null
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
function onNodeDown(e, diagramIndex, kind, id) {
  if (props.readonly) return
  const diagram = localDiagrams.value[diagramIndex]
  if (!diagram) return
  e.preventDefault()
  dragging = { diagramIndex, kind, id, svg: e.currentTarget.ownerSVGElement, moved: false }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}
function onRelClick(r) {
  if (dragging?.moved) return
  emit('rel-click', r)
}
function onNodeClick(n) {
  if (dragging?.moved) return
  emit('node-click', n)
}
function onMove(e) {
  if (!dragging) return
  const diagram = localDiagrams.value[dragging.diagramIndex]
  if (!diagram) return
  const p = svgPoint(e, dragging.svg)
  const list = dragging.kind === 'rel' ? diagram.relNodes : diagram.nodes
  const node = list.find((item) => item.id === dragging.id)
  if (!node) return
  const pad = dragging.kind === 'rel' ? REL_R + 4 : 20
  node.x = Math.round(Math.min(W - pad, Math.max(pad, p.x)))
  node.y = Math.round(Math.min(H - pad, Math.max(pad, p.y)))
  dragging.moved = true
}
function onUp() {
  const active = dragging
  dragging = null
  window.removeEventListener('mousemove', onMove)
  window.removeEventListener('mouseup', onUp)
  if (active?.moved) {
    emit('change', JSON.parse(JSON.stringify(localDiagrams.value)))
  }
}
onMounted(() => {
  measureBaseWidth(true)
  if (typeof ResizeObserver !== 'undefined' && rootRef.value) {
    resizeObserver = new ResizeObserver(() => {
      if (measureRaf) return
      measureRaf = requestAnimationFrame(() => {
        measureRaf = 0
        measureBaseWidth()
      })
    })
    resizeObserver.observe(rootRef.value)
  } else {
    window.addEventListener('resize', measureBaseWidth)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('mousemove', onMove)
  window.removeEventListener('mouseup', onUp)
  if (measureRaf) {
    cancelAnimationFrame(measureRaf)
    measureRaf = 0
  }
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  } else {
    window.removeEventListener('resize', measureBaseWidth)
  }
})
</script>

<template>
  <div ref="rootRef" :class="{ compact }">
    <div class="toolbar">
      <span class="legend">
        <span v-for="(item, index) in rules.legend" :key="index" class="lg" :title="String(item || '')">
          <i v-if="index === 0" class="dot solid" :style="{ background: legendColor(0), color: '#fff' }" />
          <i v-else-if="index === 1" class="dot hollow" :style="{ borderColor: legendColor(1) }" />
          <i v-else-if="index === 2" class="dot plus" :style="{ color: legendColor(2), borderColor: legendColor(2) }">+</i>
          <i v-else class="dot rect" :style="{ color: legendColor(index), borderColor: legendColor(index) }">/</i>
          {{ legendLabel(item) }}
        </span>
      </span>
      <el-button-group class="zoom">
        <el-button size="small" @click="zoom = Math.max(0.5, +(zoom - 0.2).toFixed(1))">−</el-button>
        <el-button size="small" @click="zoom = 1">重置</el-button>
        <el-button size="small" @click="zoom = Math.min(2, +(zoom + 0.2).toFixed(1))">＋</el-button>
      </el-button-group>
    </div>

    <div v-if="rendered.length === 0" class="empty">
      <el-empty description="暂无图示，请先在「关系」页建立关系后生成" />
    </div>

    <div v-for="(dg, di) in rendered" :key="dg.id" class="diagram-wrap">
      <div class="dg-head">
        <div class="dg-title">{{ dg.title }}</div>
        <div class="dg-hint">{{ readonly ? '只读查看；节点内显示命题摘要' : '拖动节点可微调布局；节点内显示命题摘要' }}</div>
      </div>
      <div class="svg-scroll">
        <svg
          class="diagram-svg"
          :style="{ width: svgWidth }"
          :viewBox="dg.viewBox"
          preserveAspectRatio="xMidYMid meet"
        >
          <g v-for="e in dg.edges" :key="e.key">
            <line v-if="e.start && e.style.lineStyle !== 'none'" :x1="e.start.x" :y1="e.start.y" :x2="e.end.x" :y2="e.end.y"
                  :stroke="isEdgeActive(e) ? '#8b5e34' : e.style.color" :stroke-width="isEdgeActive(e) ? 3.2 : 2.2" stroke-linecap="round"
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
              <circle :cx="r.x" :cy="r.y" :r="REL_R + 7" :fill="isRelActive(r.id) ? '#8b5e34' : relStyle(r).color" :fill-opacity="isRelActive(r.id) ? .24 : .12" />
              <circle :cx="r.x" :cy="r.y" :r="REL_R" :fill="isRelActive(r.id) ? '#8b5e34' : fillColor(relStyle(r))"
                      :stroke="isRelActive(r.id) ? '#8b5e34' : relStyle(r).color" :stroke-width="relStyle(r).fill === 'solid' || isRelActive(r.id) ? 0 : 2.4" />
            </template>
            <text :x="r.x" :y="r.y + 0.5" text-anchor="middle" dominant-baseline="central" font-size="14"
                  font-weight="700" :fill="(relStyle(r).fill === 'solid' || isRelActive(r.id)) ? '#fff' : relStyle(r).color">{{ relationSymbol(r) }}</text>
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
              <rect v-if="isNodeActive(n.id)" :x="n.x - NODE_W / 2 - 5" :y="n.y - NODE_H / 2 - 5" :width="NODE_W + 10" :height="NODE_H + 10" rx="17"
                    fill="none" stroke="#8b5e34" stroke-width="3" />
              <rect :x="n.x - NODE_W / 2 + 2" :y="n.y - NODE_H / 2 + 4" :width="NODE_W" :height="NODE_H" rx="14"
                    fill="#3a2c18" fill-opacity=".08" />
              <rect :x="n.x - NODE_W / 2" :y="n.y - NODE_H / 2" :width="NODE_W" :height="NODE_H" rx="14"
                    :fill="nodeFill(n)" :stroke="nodeVisual(n).stroke" :stroke-width="isNodeActive(n.id) ? 2.6 : 1.8" :stroke-dasharray="nodeVisual(n).dash" />
              <rect :x="n.x - NODE_W / 2" :y="n.y - NODE_H / 2 + 14" width="5" :height="NODE_H - 28" rx="2.5"
                    :fill="nodeVisual(n).stroke" />
              <rect :x="n.x - NODE_W / 2 + 18" :y="n.y - NODE_H / 2 - 11" height="22" rx="11"
                    :width="Math.min(NODE_W - 36, 34 + String(displayNodeId(n.id) + ' · ' + nodeVisual(n).label).length * 10)"
                    :fill="nodeVisual(n).tagBg" />
              <text :x="n.x - NODE_W / 2 + 28" :y="n.y - NODE_H / 2 + 4" font-size="11.5" font-weight="700"
                    :fill="nodeVisual(n).color">{{ displayNodeId(n.id) }} · {{ nodeVisual(n).label }}</text>
              <text v-for="(line, li) in nodeLines(n)" :key="li" :x="n.x - NODE_W / 2 + 18" :y="n.y - NODE_H / 2 + 42 + li * 21"
                    font-size="14" font-weight="500" fill="#211e19">{{ line }}</text>
              <text v-if="nodeLines(n).length === 0" :x="n.x - NODE_W / 2 + 18" :y="n.y - NODE_H / 2 + 46"
                    font-size="13" fill="#a29c92">未填写命题内容</text>
            </template>
          </g>
        </svg>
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
.toolbar { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; }
.legend { display: inline-flex; gap: 14px; align-items: center; flex-wrap: wrap; min-width: 0; }
.lg { display: inline-flex; align-items: center; gap: 5px; font-size: 12.5px; color: var(--muted); }
.dot { display: inline-block; width: 18px; height: 18px; border-radius: 50%; text-align: center; line-height: 18px; font-size: 11px; font-weight: 600; }
.dot.solid { background: #303133; color: #fff; }
.dot.hollow { background: #fff; border: 2px solid #303133; }
.dot.plus { background: #fff; border: 2px solid #409eff; color: #409eff; }
.dot.rect { background: #fff; border: 1.5px solid #606266; border-radius: 4px; color: #606266; }
.zoom { flex: none; margin-left: auto; }
.diagram-wrap { background: var(--surface); border: 1px solid var(--line); border-radius: 14px; padding: 16px; margin-bottom: 12px; }
.dg-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-bottom: 10px; }
.dg-title { font-family: var(--font-display); font-weight: 600; font-size: 18px; }
.dg-hint { font-size: 12px; color: var(--faint); }
.svg-scroll {
  overflow: auto;
  scrollbar-gutter: stable;
  max-height: 74vh;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 14px;
  background-color: #fffdf9;
  background-image: radial-gradient(#e9e1d2 1px, transparent 1px);
  background-size: 18px 18px;
}
.diagram-svg { display: block; height: auto; max-width: none; margin: 0 auto; }
.node-group, .rel-group { transition: filter .15s ease; }
.node-group:hover, .rel-group:hover { filter: drop-shadow(0 2px 5px rgba(45, 36, 22, .14)); }
.empty { padding: 8px 0; }
.empty :deep(.el-empty) { padding: 10px 0; }
.empty :deep(.el-empty__image) { width: 56px; height: 56px; }
.empty :deep(.el-empty__description) { margin-top: 4px; }
.node-index { margin-top: 10px; border-top: 1px dashed var(--line); padding-top: 8px; }
.node-index summary { cursor: pointer; font-size: 12px; color: var(--muted); outline: none; }
.node-index summary:hover { color: var(--ink); }
.node-index-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(280px, 1fr)); gap: 6px 18px; margin-top: 8px; }
.node-index-item { display: flex; gap: 8px; font-size: 12px; line-height: 1.55; }
.node-index-item.active { background: #f7ead6; border-radius: 5px; box-shadow: inset 3px 0 0 var(--accent); }
.idx-id { color: var(--accent); font-weight: 600; flex: none; }
.idx-type { color: var(--faint); flex: none; }
.idx-text { color: var(--ink-2); word-break: break-all; }
.compact .diagram-wrap { padding: 10px; margin-bottom: 8px; border-radius: 12px; }
.compact .toolbar { margin-bottom: 8px; gap: 6px; }
.compact .legend { gap: 4px 10px; }
.compact .lg { font-size: 11.5px; gap: 4px; }
.compact .dot { width: 16px; height: 16px; line-height: 16px; font-size: 10px; }
.compact .dg-head { margin-bottom: 6px; }
.compact .dg-title { font-size: 15.5px; }
.compact .dg-hint { font-size: 11px; }
.compact .svg-scroll { max-height: 360px; padding: 8px; }
.compact .node-index { margin-top: 6px; padding-top: 6px; }
.compact .node-index-grid { grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 4px 14px; }
</style>
