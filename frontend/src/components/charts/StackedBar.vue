<script setup>
// 轻量堆叠占比条：按各项权重计算占比，支持 0–1 比例或 0–100 百分数输入。
import { computed } from 'vue'
import { CHART_PALETTE, formatPercent } from '@/utils/analytics'

const props = defineProps({
  items: { type: Array, default: () => [] },
  emptyText: { type: String, default: '暂无数据' }
})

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
    color: raw.color || CHART_PALETTE[index % CHART_PALETTE.length]
  }
}))

const total = computed(() => rows.value.reduce((sum, item) => sum + item.value, 0))
const isEmpty = computed(() => rows.value.length === 0 || total.value <= 0)

const segments = computed(() => rows.value.map((item) => {
  const share = total.value > 0 ? (item.value / total.value) * 100 : 0
  const shareText = formatPercent(share, 1)
  return {
    ...item,
    share,
    shareText,
    title: `${item.label}：${shareText}`
  }
}))
</script>

<template>
  <div v-if="isEmpty" class="chart-empty">{{ emptyText }}</div>
  <div v-else class="stacked">
    <div class="stacked-track" role="img" aria-label="占比堆叠条">
      <div
        v-for="item in segments"
        v-show="item.share > 0"
        :key="item.key"
        class="stacked-seg"
        :style="{ width: item.share + '%', background: item.color }"
        :title="item.title"
      />
    </div>
    <div class="stacked-legend">
      <span v-for="item in segments" :key="'legend-' + item.key" class="legend-item" :title="item.title">
        <i class="legend-swatch" :style="{ background: item.color }" />{{ item.label }}
        <b class="legend-pct">{{ item.shareText }}</b>
      </span>
    </div>
  </div>
</template>

<style scoped>
.chart-empty { padding: 26px 12px; text-align: center; color: var(--faint); font-size: 13px; }
.stacked { min-width: 0; }
.stacked-track { display: flex; width: 100%; height: 14px; border-radius: 999px; overflow: hidden; background: #efeae0; }
.stacked-seg { height: 100%; transition: width .32s ease; }
.stacked-legend { display: flex; flex-wrap: wrap; gap: 8px 16px; margin-top: 12px; font-size: 12px; color: var(--muted); }
.legend-item { display: inline-flex; align-items: center; gap: 6px; line-height: 1.5; }
.legend-swatch { width: 10px; height: 10px; border-radius: 3px; display: inline-block; flex: none; }
.legend-pct { font-weight: 600; color: var(--ink); }
</style>
