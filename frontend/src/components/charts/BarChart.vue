<script setup>
// 轻量柱状/条形图：纯 CSS 绘制，支持横向与纵向、颜色语义、图例、空态与悬浮提示。
import { computed } from 'vue'

const props = defineProps({
  items: { type: Array, default: () => [] },
  orientation: { type: String, default: 'horizontal' }, // horizontal | vertical
  max: { type: Number, default: 0 },
  unit: { type: String, default: '' },
  color: { type: String, default: '' },
  legend: { type: Array, default: () => [] },
  height: { type: Number, default: 220 },
  emptyText: { type: String, default: '暂无数据' }
})

const TONE_COLORS = {
  primary: 'var(--ink)',
  accent: 'var(--accent)',
  success: 'var(--success)',
  warning: 'var(--warning)',
  danger: 'var(--danger)',
  info: 'var(--info)'
}

function niceMax(value) {
  if (!Number.isFinite(value) || value <= 0) return 1
  const exponent = Math.floor(Math.log10(value))
  const base = Math.pow(10, exponent)
  const fraction = value / base
  const nice = fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 5 ? 5 : 10
  return nice * base
}

const rows = computed(() => (Array.isArray(props.items) ? props.items : []).map((item, index) => {
  const raw = item && typeof item === 'object' ? item : {}
  const numeric = Number(raw.value)
  const valid = raw.value !== null && raw.value !== undefined && raw.value !== '' && Number.isFinite(numeric)
  const value = valid ? Math.max(0, numeric) : 0
  const autoDisplay = valid ? `${Number(numeric.toFixed(1))}${props.unit}` : '—'
  const display = raw.display !== undefined && raw.display !== null && raw.display !== ''
    ? String(raw.display)
    : autoDisplay
  return {
    key: raw.key ?? raw.label ?? index,
    label: String(raw.label ?? ''),
    value,
    display,
    extra: raw.extra ? String(raw.extra) : '',
    color: raw.color || TONE_COLORS[raw.tone] || props.color || 'var(--accent)'
  }
}))

const isEmpty = computed(() => rows.value.length === 0)
const isVertical = computed(() => props.orientation === 'vertical')
const scaleMax = computed(() => {
  if (Number.isFinite(props.max) && props.max > 0) return props.max
  return niceMax(rows.value.reduce((max, item) => Math.max(max, item.value), 0))
})
const legendItems = computed(() => (Array.isArray(props.legend) ? props.legend : []).filter(Boolean))

function percentOf(item) {
  return Math.min(100, Math.max(0, (item.value / scaleMax.value) * 100))
}
function fillStyle(item) {
  return {
    background: item.color,
    width: percentOf(item) + '%',
    minWidth: item.value > 0 ? '2px' : '0'
  }
}
function columnStyle(item) {
  return {
    background: item.color,
    height: percentOf(item) + '%',
    minHeight: item.value > 0 ? '3px' : '0'
  }
}
function titleOf(item) {
  return `${item.label}：${item.display}${item.extra ? '（' + item.extra + '）' : ''}`
}
</script>

<template>
  <div v-if="isEmpty" class="chart-empty">{{ emptyText }}</div>
  <div v-else class="bar-chart">
    <div v-if="!isVertical" class="bars-horizontal" role="img" aria-label="条形图">
      <div v-for="item in rows" :key="item.key" class="h-row" :title="titleOf(item)">
        <div class="h-head">
          <span class="h-label">{{ item.label }}</span>
          <span class="h-value">{{ item.display }}</span>
        </div>
        <div class="h-track">
          <div class="h-fill" :style="fillStyle(item)" />
        </div>
        <div v-if="item.extra" class="h-extra">{{ item.extra }}</div>
      </div>
    </div>
    <div v-else class="bars-vertical" role="img" aria-label="柱状图">
      <div v-for="item in rows" :key="item.key" class="v-col" :title="titleOf(item)">
        <div class="v-track" :style="{ height: height + 'px' }">
          <span class="v-value" :style="{ bottom: percentOf(item) + '%' }">{{ item.display }}</span>
          <div class="v-bar" :style="columnStyle(item)" />
        </div>
        <div class="v-label">{{ item.label }}</div>
        <div v-if="item.extra" class="v-extra">{{ item.extra }}</div>
      </div>
    </div>
    <div v-if="legendItems.length" class="chart-legend">
      <span v-for="(entry, index) in legendItems" :key="entry.label || index" class="legend-item">
        <i class="legend-swatch" :style="{ background: entry.color || 'var(--accent)' }" />{{ entry.label }}
      </span>
    </div>
  </div>
</template>

<style scoped>
.chart-empty { padding: 36px 12px; text-align: center; color: var(--faint); font-size: 13px; }
.bar-chart { min-width: 0; }
.bars-horizontal { display: flex; flex-direction: column; gap: 14px; }
.h-row { min-width: 0; }
.h-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; }
.h-label { font-size: 13px; font-weight: 500; color: var(--ink-2); line-height: 1.5; word-break: break-word; }
.h-value { font-size: 13px; font-weight: 600; color: var(--ink); white-space: nowrap; font-variant-numeric: tabular-nums; }
.h-track { margin-top: 6px; height: 10px; border-radius: 999px; background: #efeae0; overflow: hidden; }
.h-fill { height: 100%; border-radius: 999px; transition: width .32s ease; }
.h-extra { margin-top: 4px; font-size: 12px; color: var(--faint); line-height: 1.5; word-break: break-word; }

.bars-vertical { display: flex; align-items: flex-start; gap: 12px; padding-top: 22px; }
.v-col { flex: 1 1 0; min-width: 0; display: flex; flex-direction: column; align-items: stretch; }
.v-track { position: relative; width: 100%; }
.v-bar { position: absolute; left: 50%; bottom: 0; width: min(46px, 72%); transform: translateX(-50%); border-radius: 8px 8px 3px 3px; transition: height .32s ease; }
.v-value { position: absolute; left: 0; right: 0; transform: translateY(-4px); text-align: center; font-size: 12px; font-weight: 600; color: var(--ink); white-space: nowrap; font-variant-numeric: tabular-nums; }
.v-label { margin-top: 9px; text-align: center; font-size: 12px; color: var(--ink-2); line-height: 1.45; word-break: keep-all; overflow-wrap: break-word; }
.v-extra { margin-top: 2px; text-align: center; font-size: 11px; color: var(--faint); line-height: 1.4; white-space: nowrap; }

.chart-legend { display: flex; flex-wrap: wrap; gap: 8px 16px; margin-top: 14px; font-size: 12px; color: var(--muted); }
.legend-item { display: inline-flex; align-items: center; gap: 6px; line-height: 1.5; }
.legend-swatch { width: 10px; height: 10px; border-radius: 3px; display: inline-block; flex: none; }
</style>
