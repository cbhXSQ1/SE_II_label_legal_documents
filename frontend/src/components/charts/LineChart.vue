<script setup>
// 轻量折线图：响应式 viewBox SVG，支持多系列、空值断点、单点显示、图例与空态。
import { computed } from 'vue'
import { CHART_PALETTE } from '@/utils/analytics'

const props = defineProps({
  series: { type: Array, default: () => [] },
  labels: { type: Array, default: () => [] },
  max: { type: Number, default: 100 },
  min: { type: Number, default: 0 },
  unit: { type: String, default: '%' },
  emptyText: { type: String, default: '暂无数据' }
})

const WIDTH = 640
const HEIGHT = 260
const PAD = { left: 52, right: 18, top: 22, bottom: 46 }
const PLOT_W = WIDTH - PAD.left - PAD.right
const PLOT_H = HEIGHT - PAD.top - PAD.bottom

function toFinite(value) {
  if (value === null || value === undefined || value === '' || typeof value === 'boolean') return null
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric : null
}

function shortLabel(label, max = 7) {
  const text = String(label ?? '')
  return text.length > max ? text.slice(0, max) + '…' : text
}

const normalized = computed(() => (Array.isArray(props.series) ? props.series : []).map((item, index) => {
  const raw = item && typeof item === 'object' ? item : {}
  const points = (Array.isArray(raw.points) ? raw.points : []).map((point) => {
    if (point && typeof point === 'object') {
      return { label: String(point.label ?? ''), value: toFinite(point.value) }
    }
    return { label: '', value: toFinite(point) }
  })
  return {
    name: String(raw.name ?? '') || `系列 ${index + 1}`,
    color: raw.color || CHART_PALETTE[index % CHART_PALETTE.length],
    points
  }
}).filter((item) => item.points.some((point) => point.value !== null)))

const isEmpty = computed(() => normalized.value.length === 0)

const xLabels = computed(() => {
  const explicit = (Array.isArray(props.labels) ? props.labels : []).map((label) => String(label ?? '')).filter(Boolean)
  if (explicit.length) return explicit
  let best = { count: 0, labels: [] }
  for (const item of normalized.value) {
    const labels = item.points.map((point) => point.label)
    const count = labels.filter(Boolean).length
    if (count > best.count) best = { count, labels }
  }
  if (best.count > 0) return best.labels
  const longest = normalized.value.reduce((max, item) => Math.max(max, item.points.length), 0)
  return Array.from({ length: longest }, (_, index) => `第 ${index + 1} 次`)
})

const xCount = computed(() => {
  let count = xLabels.value.length
  for (const item of normalized.value) count = Math.max(count, item.points.length)
  return Math.max(1, count)
})

const minValue = computed(() => (Number.isFinite(props.min) ? props.min : 0))
const maxValue = computed(() => (Number.isFinite(props.max) && props.max > minValue.value ? props.max : 100))

function xAt(index) {
  if (xCount.value <= 1) return PAD.left + PLOT_W / 2
  return PAD.left + (index / (xCount.value - 1)) * PLOT_W
}
function yAt(value) {
  const clamped = Math.min(maxValue.value, Math.max(minValue.value, value))
  const ratio = (clamped - minValue.value) / (maxValue.value - minValue.value || 1)
  return PAD.top + (1 - ratio) * PLOT_H
}
function xIndexOf(point, fallbackIndex) {
  if (point.label) {
    const found = xLabels.value.indexOf(point.label)
    if (found >= 0) return found
  }
  return fallbackIndex
}

const yTicks = computed(() => {
  const ticks = []
  for (let i = 0; i <= 4; i += 1) {
    const value = maxValue.value - ((maxValue.value - minValue.value) * i) / 4
    ticks.push({
      key: 'y' + i,
      y: PAD.top + (PLOT_H * i) / 4,
      text: `${Number(value.toFixed(1))}${props.unit}`
    })
  }
  return ticks
})

const xTicks = computed(() => {
  const labels = xLabels.value
  const count = labels.length
  if (!count) return []
  const step = Math.max(1, Math.ceil(count / 6))
  const indices = []
  for (let i = 0; i < count; i += step) indices.push(i)
  const last = count - 1
  if (!indices.includes(last)) {
    if (indices.length === 1 || last - indices[indices.length - 1] >= Math.ceil(step / 2)) indices.push(last)
    else indices[indices.length - 1] = last
  }
  return indices.map((index) => ({
    key: 'x' + index,
    index,
    label: shortLabel(labels[index] || ''),
    x: xAt(index)
  }))
})

const chartSeries = computed(() => normalized.value.map((item) => {
  const mapped = item.points.map((point, index) => {
    const xIndex = xIndexOf(point, index)
    return {
      label: point.label,
      value: point.value,
      x: xAt(xIndex),
      y: point.value === null ? null : yAt(point.value),
      display: point.value === null ? '—' : `${Number(point.value.toFixed(1))}${props.unit}`
    }
  }).filter((point) => point.value !== null)
  mapped.sort((left, right) => left.x - right.x)
  const gap = xCount.value > 1 ? (PLOT_W / (xCount.value - 1)) * 1.6 : PLOT_W
  let path = ''
  let previous = null
  for (const point of mapped) {
    const startNew = !previous || Math.abs(point.x - previous.x) > gap
    path += `${startNew ? 'M' : 'L'} ${point.x.toFixed(1)} ${point.y.toFixed(1)} `
    previous = point
  }
  return { ...item, path: path.trim(), dots: mapped }
}))
</script>

<template>
  <div v-if="isEmpty" class="chart-empty">{{ emptyText }}</div>
  <div v-else class="line-chart">
    <svg
      class="line-svg"
      :viewBox="`0 0 ${WIDTH} ${HEIGHT}`"
      preserveAspectRatio="xMidYMid meet"
      role="img"
      aria-label="折线图"
    >
      <g>
        <template v-for="tick in yTicks" :key="tick.key">
          <line :x1="PAD.left" :x2="WIDTH - PAD.right" :y1="tick.y" :y2="tick.y" class="grid-line" />
          <text :x="PAD.left - 8" :y="tick.y" class="axis-text" text-anchor="end" dominant-baseline="middle">{{ tick.text }}</text>
        </template>
      </g>
      <line :x1="PAD.left" :x2="PAD.left" :y1="PAD.top" :y2="PAD.top + PLOT_H" class="axis-line" />
      <line :x1="PAD.left" :x2="WIDTH - PAD.right" :y1="PAD.top + PLOT_H" :y2="PAD.top + PLOT_H" class="axis-line" />
      <g>
        <text
          v-for="tick in xTicks"
          :key="tick.key"
          :x="tick.x"
          :y="PAD.top + PLOT_H + 20"
          class="axis-text"
          text-anchor="middle"
        >{{ tick.label }}</text>
      </g>
      <g v-for="item in chartSeries" :key="item.name">
        <path
          v-if="item.dots.length > 1"
          :d="item.path"
          fill="none"
          :stroke="item.color"
          stroke-width="2.2"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
        <circle
          v-for="(dot, index) in item.dots"
          :key="item.name + '-' + index"
          :cx="dot.x"
          :cy="dot.y"
          r="3.8"
          :fill="item.color"
          stroke="#fffdfa"
          stroke-width="1.5"
        >
          <title>{{ item.name }} · {{ dot.label }}：{{ dot.display }}</title>
        </circle>
      </g>
    </svg>
    <div class="chart-legend">
      <span v-for="item in normalized" :key="item.name" class="legend-item">
        <i class="legend-swatch" :style="{ background: item.color }" />{{ item.name }}
      </span>
    </div>
  </div>
</template>

<style scoped>
.chart-empty { padding: 36px 12px; text-align: center; color: var(--faint); font-size: 13px; }
.line-chart { min-width: 0; }
.line-svg { width: 100%; height: auto; display: block; max-width: 100%; }
.grid-line { stroke: #ece7de; stroke-width: 1; stroke-dasharray: 3 5; }
.axis-line { stroke: #d8d2c6; stroke-width: 1; }
.axis-text { font-size: 13px; fill: var(--muted); font-family: var(--font-sans, sans-serif); }
.chart-legend { display: flex; flex-wrap: wrap; gap: 8px 16px; margin-top: 8px; font-size: 12px; color: var(--muted); }
.legend-item { display: inline-flex; align-items: center; gap: 6px; line-height: 1.5; }
.legend-swatch { width: 10px; height: 10px; border-radius: 3px; display: inline-block; flex: none; }
</style>
