<script setup>
import { ref, computed } from 'vue'
import { DEFAULT_DIAGRAM_RULES } from '@/utils/guide'

// diagrams: 数组，每个 { id, title, nodes:[{id,type,x,y}], relNodes:[{id,type,kind,x,y}], edges:[{from,to,type,arrow}] }
// 直接改父组件传入的响应式数组里的坐标（拖动即改 x/y）
const props = defineProps({
  diagrams: { type: Array, required: true },
  rules: { type: Object, default: null },
  readonly: { type: Boolean, default: false }
})

const zoom = ref(1)
const W = 780
const H = 560

// 兼容历史/不完整数据：缺 text 的段落、缺 nodes/relNodes/edges 的图示
function asArray(value) {
  return Array.isArray(value) ? value : []
}
function num(value, fallback = 0) {
  const n = Number(value)
  return Number.isFinite(n) ? n : fallback
}
function normalizeDiagram(dg, index) {
  const value = dg && typeof dg === 'object' ? dg : {}
  return {
    ...value,
    id: value.id || 'dg' + (index + 1),
    title: value.title || '论证图示',
    nodes: asArray(value.nodes).map((n, i) => ({
      ...(n && typeof n === 'object' ? n : {}),
      id: n?.id || 'P' + (i + 1),
      x: num(n?.x),
      y: num(n?.y)
    })),
    relNodes: asArray(value.relNodes).map((n, i) => ({
      ...(n && typeof n === 'object' ? n : {}),
      id: n?.id || 'rn' + (i + 1),
      x: num(n?.x),
      y: num(n?.y)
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

function pos(diagram, id) {
  const n = diagram.nodes.find((n) => n.id === id)
  if (n) return { x: n.x, y: n.y, type: 'node' }
  const r = diagram.relNodes.find((r) => r.id === id)
  if (r) return { x: r.x, y: r.y, type: 'rel' }
  return null
}

function findNode(diagram, id) {
  return diagram.nodes.find((n) => n.id === id) || diagram.relNodes.find((r) => r.id === id)
}

function nodeRadius(diagram, id) {
  const node = diagram.nodes.find((n) => n.id === id)
  if (!node) return 14
  return nodeStyle(node).shape === 'circle' ? 16 : 20
}

function nodeStyle(node) {
  const rule = rules.value.nodes[node.type] || {}
  return {
    shape: rule.shape || 'rect',
    fill: rule.fill || 'light',
    color: rule.color || '#409eff'
  }
}

function relStyle(rel) {
  const rule = rules.value.edges[rel.type] || {}
  return {
    shape: rule.nodeShape || (rel.kind === 'support' || rel.kind === 'attack' ? 'circle' : 'circle'),
    fill: rule.nodeFill || (rel.kind === 'support' ? 'solid' : rel.kind === 'attack' ? 'hollow' : 'plus'),
    color: rule.color || '#409eff'
  }
}

function fillColor(style) {
  if (style.fill === 'solid') return style.color
  if (style.fill === 'light') return '#ecf5ff'
  return '#fff'
}

function textColor(style) {
  return style.fill === 'solid' ? '#fff' : '#303133'
}

function dashArray(style) {
  if (style === 'dashed') return '6 4'
  if (style === 'dotted') return '2 4'
  return undefined
}

function edgeStyle(e, diagram) {
  const relId = diagram.relNodes.some((r) => r.id === e.from) ? e.from
    : diagram.relNodes.some((r) => r.id === e.to) ? e.to : ''
  const rel = diagram.relNodes.find((r) => r.id === relId)
  const rule = rules.value.edges[e.type || rel?.type] || {}
  return {
    color: rule.color || '#909399',
    lineStyle: rule.lineStyle || 'solid',
    arrow: !!rule.arrow
  }
}

function arrowHeadPoints(tip, ux, uy) {
  const size = 8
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
  return diagram.edges.map((e) => {
    const a = pos(diagram, e.from)
    const b = pos(diagram, e.to)
    if (!a || !b) return { ...e, start: null, end: null, head: null, style: edgeStyle(e, diagram) }
    const r = nodeRadius(diagram, e.to)
    const dx = b.x - a.x
    const dy = b.y - a.y
    const len = Math.hypot(dx, dy) || 1
    const ux = dx / len
    const uy = dy / len
    const start = { x: a.x + ux * r, y: a.y + uy * r }
    const end = { x: b.x - ux * r, y: b.y - uy * r }
    const style = edgeStyle(e, diagram)
    const directed = a.type === 'rel' && b.type === 'node' ? style.arrow : e.arrow
    return {
      ...e,
      style,
      start,
      end,
      head: directed ? arrowHeadPoints(end, ux, uy) : null
    }
  })
}

const rendered = computed(() => asArray(props.diagrams).map((dg, index) => {
  const normalized = normalizeDiagram(dg, index)
  return { ...normalized, edges: edgesOf(normalized) }
}))

let dragging = null
function svgPoint(e, svg) {
  const rect = svg.getBoundingClientRect()
  const x = ((e.clientX - rect.left) / rect.width) * W
  const y = ((e.clientY - rect.top) / rect.height) * H
  return { x, y }
}
function onNodeDown(e, diagram, id) {
  if (props.readonly) return
  dragging = { diagram, id, svg: e.currentTarget.ownerSVGElement }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}
function onMove(e) {
  if (!dragging) return
  const p = svgPoint(e, dragging.svg)
  const node = findNode(dragging.diagram, dragging.id)
  if (node) { node.x = Math.round(p.x); node.y = Math.round(p.y) }
}
function onUp() {
  dragging = null
  window.removeEventListener('mousemove', onMove)
  window.removeEventListener('mouseup', onUp)
}
</script>

<template>
  <div>
    <div class="toolbar">
      <span class="legend">
        <span v-for="(item, index) in rules.legend" :key="index" class="lg">
          <i v-if="index === 0" class="dot solid" />
          <i v-else-if="index === 1" class="dot hollow" />
          <i v-else-if="index === 2" class="dot plus">+</i>
          <i v-else class="dot rect">/</i>
          {{ item }}
        </span>
      </span>
      <el-button-group>
        <el-button size="small" @click="zoom = Math.max(0.5, +(zoom - 0.2).toFixed(1))">−</el-button>
        <el-button size="small" @click="zoom = 1">重置</el-button>
        <el-button size="small" @click="zoom = Math.min(2, +(zoom + 0.2).toFixed(1))">＋</el-button>
      </el-button-group>
    </div>

    <div v-if="rendered.length === 0" class="empty">
      <el-empty description="暂无图示，请先在「关系」页建立关系后生成" />
    </div>

    <div v-for="dg in rendered" :key="dg.id" class="diagram-wrap">
      <div class="dg-title">{{ dg.title }}</div>
      <div class="svg-scroll">
        <svg :width="W * zoom" :height="H * zoom" viewBox="0 0 780 560" style="max-width: 100%; height: auto;">
          <!-- 边 -->
          <g v-for="e in dg.edges" :key="e.from + '-' + e.to">
            <line v-if="e.start && e.style.lineStyle !== 'none'" :x1="e.start.x" :y1="e.start.y" :x2="e.end.x" :y2="e.end.y"
                  :stroke="e.style.color" stroke-width="1.5" :stroke-dasharray="dashArray(e.style.lineStyle)" />
            <polygon v-if="e.head" :points="e.head" :fill="e.style.color" />
          </g>
          <!-- 关系节点 -->
          <g v-for="r in dg.relNodes" :key="r.id" :style="{ cursor: readonly ? 'default' : 'move' }" @mousedown="onNodeDown($event, dg, r.id)">
            <template v-if="relStyle(r).shape === 'square'">
              <rect :x="r.x - 13" :y="r.y - 13" width="26" height="26" rx="2" :fill="fillColor(relStyle(r))"
                    :stroke="relStyle(r).color" stroke-width="2" />
            </template>
            <template v-else>
              <circle :cx="r.x" :cy="r.y" r="12" :fill="fillColor(relStyle(r))"
                      :stroke="relStyle(r).color" :stroke-width="relStyle(r).fill === 'solid' ? 0 : 2" />
            </template>
            <text v-if="relStyle(r).fill === 'plus'" :x="r.x" :y="r.y" text-anchor="middle" dominant-baseline="central" font-size="14" :fill="relStyle(r).color">+</text>
            <text v-else-if="relStyle(r).fill === 'slash'" :x="r.x" :y="r.y" text-anchor="middle" dominant-baseline="central" font-size="16" :fill="relStyle(r).color">/</text>
          </g>
          <!-- 命题节点 -->
          <g v-for="n in dg.nodes" :key="n.id" :style="{ cursor: readonly ? 'default' : 'move' }" @mousedown="onNodeDown($event, dg, n.id)">
            <template v-if="nodeStyle(n).shape === 'circle'">
              <circle :cx="n.x" :cy="n.y" r="16" :fill="fillColor(nodeStyle(n))" :stroke="nodeStyle(n).color" stroke-width="1.5" />
            </template>
            <template v-else>
              <rect :x="n.x - 30" :y="n.y - 15" width="60" height="30" rx="4" :fill="fillColor(nodeStyle(n))" :stroke="nodeStyle(n).color" stroke-width="1.5" />
            </template>
            <text :x="n.x" :y="n.y" text-anchor="middle" dominant-baseline="central" font-size="13" :fill="textColor(nodeStyle(n))">{{ n.id }}</text>
          </g>
        </svg>
      </div>
    </div>
  </div>
</template>

<style scoped>
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; gap: 8px; }
.legend { display: inline-flex; gap: 14px; align-items: center; flex-wrap: wrap; }
.lg { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: #606266; }
.dot { display: inline-block; width: 16px; height: 16px; border-radius: 50%; text-align: center; line-height: 16px; font-size: 12px; }
.dot.solid { background: #303133; }
.dot.hollow { background: #fff; border: 2px solid #303133; }
.dot.plus { background: #fff; border: 2px solid #409eff; color: #409eff; }
.dot.rect { background: #fff; border: 1.5px solid #409eff; border-radius: 3px; color: #409eff; }
.diagram-wrap { background: #fff; border: 1px solid #e4e7ed; border-radius: 8px; padding: 12px; margin-bottom: 12px; }
.dg-title { font-weight: 600; margin-bottom: 8px; }
.svg-scroll { overflow: auto; max-height: 560px; border: 1px dashed #e4e7ed; border-radius: 4px; padding: 8px; }
.empty { padding: 20px 0; }
</style>
