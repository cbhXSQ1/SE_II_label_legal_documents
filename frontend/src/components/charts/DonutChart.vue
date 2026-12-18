<script setup>
// 轻量环形图：纯 SVG 圆环 + CSS 图例，自动计算占比，空数据显示“暂无数据”。
import { computed } from 'vue'
import { CHART_PALETTE, formatPercent } from '@/utils/analytics'

const props = defineProps({
  items: { type: Array, default: () => [] },
  centerLabel: { type: String, default: '总计' },
  centerValue: { type: String, default: '' },
  emptyText: { type: String, default: '暂无数据' }
})

const RADIUS = 42
const CIRCUMFERENCE = 2 * Math.PI * RADIUS

const rows = computed(() => (Array.isArray(props.items) ? props.items : []).map((item, index) => {
  const raw = item && typeof item === 'object' ? item : {}
  const numeric = Number(raw.value)
  const value = raw.value !== null && raw.value !== undefined && raw.value !== ''
    && Number.isFinite(numeric) && numeric > 0
    ? numeric
    : 0
  return {
    key: raw.key ?? raw.label ?? index,
    label: String(raw.label ?? ''),
    value,
    display: raw.display !== undefined && raw.display !== null && raw.display !== '' ? String(raw.display) : String(value),
    color: raw.color || CHART_PALETTE[index % CHART_PALETTE.length]
  }
}).filter((item) => item.label !== '' || item.value > 0))

const total = computed(() => rows.value.reduce((sum, item) => sum + item.value, 0))
const isEmpty = computed(() => rows.value.length === 0 || total.value <= 0)

const slices = computed(() => {
  if (total.value <= 0) return []
  let offsetFraction = 0
  return rows.value.map((item) => {
    const fraction = item.value / total.value
    const length = fraction * CIRCUMFERENCE
    const slice = {
      ...item,
      fraction,
      shareText: formatPercent(fraction * 100, 1),
      dashArray: `${length.toFixed(2)} ${(CIRCUMFERENCE - length).toFixed(2)}`,
      dashOffset: (-offsetFraction * CIRCUMFERENCE).toFixed(2)
    }
    offsetFraction += fraction
    return slice
  })
})

const centerText = computed(() => (props.centerValue !== '' ? props.centerValue : String(Number(total.value.toFixed(1)))))
</script>

<template>
  <div v-if="isEmpty" class="chart-empty">{{ emptyText }}</div>
  <div v-else class="donut-chart">
    <svg class="donut-svg" viewBox="0 0 120 120" role="img" :aria-label="centerLabel || '占比环形图'">
      <circle cx="60" cy="60" :r="RADIUS" fill="none" stroke="#efeae0" stroke-width="16" />
      <circle
        v-for="slice in slices"
        :key="slice.key"
        cx="60"
        cy="60"
        :r="RADIUS"
        fill="none"
        :stroke="slice.color"
        stroke-width="16"
        :stroke-dasharray="slice.dashArray"
        :stroke-dashoffset="slice.dashOffset"
        transform="rotate(-90 60 60)"
      >
        <title>{{ slice.label }}：{{ slice.display }}（{{ slice.shareText }}）</title>
      </circle>
      <text x="60" y="57" text-anchor="middle" class="donut-value">{{ centerText }}</text>
      <text x="60" y="73" text-anchor="middle" class="donut-label">{{ centerLabel || '总计' }}</text>
    </svg>
    <div class="donut-legend">
      <div
        v-for="item in slices"
        :key="'legend-' + item.key"
        class="donut-legend-row"
        :title="item.label + '：' + item.display + '（' + item.shareText + '）'"
      >
        <span class="donut-legend-name">
          <i class="legend-swatch" :style="{ background: item.color }" />{{ item.label }}
        </span>
        <span class="donut-legend-value">{{ item.display }}<em>{{ item.shareText }}</em></span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.chart-empty { padding: 36px 12px; text-align: center; color: var(--faint); font-size: 13px; }
.donut-chart { display: flex; flex-wrap: wrap; align-items: center; gap: 16px 24px; min-width: 0; }
.donut-svg { width: 156px; height: 156px; flex: none; max-width: 100%; }
.donut-value { font-family: var(--font-display, serif); font-size: 17px; font-weight: 600; fill: var(--ink); }
.donut-label { font-size: 8px; fill: var(--faint); letter-spacing: .04em; }
.donut-legend { flex: 1 1 180px; min-width: 0; display: flex; flex-direction: column; gap: 8px; }
.donut-legend-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; font-size: 13px; color: var(--ink-2); line-height: 1.5; }
.donut-legend-name { display: inline-flex; align-items: center; gap: 6px; min-width: 0; word-break: break-word; }
.donut-legend-value { white-space: nowrap; font-weight: 600; color: var(--ink); font-variant-numeric: tabular-nums; }
.donut-legend-value em { font-style: normal; font-weight: 400; color: var(--faint); margin-left: 6px; font-size: 12px; }
.legend-swatch { width: 10px; height: 10px; border-radius: 3px; display: inline-block; flex: none; }
</style>
