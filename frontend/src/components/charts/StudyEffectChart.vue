<script setup>
// 学习投入与效果散点图：横轴总学习时长（分钟），纵轴平均分，纯 SVG viewBox 响应式。
import { computed } from 'vue'
import {
  buildStudyEffectPoints,
  formatLearningDuration,
  formatScore,
  formatStudyMinutes,
  masteryColor
} from '@/utils/analytics'

const props = defineProps({
  students: { type: Array, default: () => [] },
  threshold: { type: Number, default: 60 },
  emptyText: { type: String, default: '暂无学习投入数据' },
  emptyHint: { type: String, default: '学生产生学习时长并已有成绩后，这里会展示投入与效果的关系' }
})

const WIDTH = 640
const HEIGHT = 300
const PAD = { left: 56, right: 26, top: 26, bottom: 54 }
const PLOT_W = WIDTH - PAD.left - PAD.right
const PLOT_H = HEIGHT - PAD.top - PAD.bottom

function niceMax(value) {
  if (!Number.isFinite(value) || value <= 0) return 10
  const step = value <= 20 ? 5 : (value <= 60 ? 10 : (value <= 150 ? 25 : 50))
  return Math.ceil(value / step) * step
}

const model = computed(() => buildStudyEffectPoints(props.students, props.threshold))
const isEmpty = computed(() => model.value.points.length === 0)
const xMax = computed(() => niceMax(model.value.maxMinutes))

const yTicks = computed(() => [100, 75, 50, 25, 0].map((value) => ({
  key: 'y-' + value,
  value,
  y: PAD.top + (1 - value / 100) * PLOT_H
})))

const xTicks = computed(() => {
  const max = xMax.value
  return [0, 1, 2, 3, 4].map((index) => {
    const value = (max * index) / 4
    return {
      key: 'x-' + index,
      label: String(Number(value.toFixed(1))),
      x: PAD.left + (PLOT_W * index) / 4
    }
  })
})

const dots = computed(() => model.value.points.map((point) => {
  const ratio = Math.min(1, Math.max(0, point.minutes / xMax.value))
  const x = PAD.left + ratio * PLOT_W
  const y = PAD.top + (1 - Math.min(100, Math.max(0, point.score)) / 100) * PLOT_H
  const anchor = x > PAD.left + PLOT_W - 46 ? 'end' : 'start'
  const dx = anchor === 'end' ? -8 : 8
  const dy = y < PAD.top + 16 ? 17 : -8
  const minutesText = formatStudyMinutes(point.seconds)
  const durationText = formatLearningDuration(point.seconds)
  const scoreText = formatScore(point.score)
  const materialText = `${point.materialsCompleted}/${point.materialsTotal}`
  return {
    ...point,
    x: Number(x.toFixed(1)),
    y: Number(y.toFixed(1)),
    labelX: Number((x + dx).toFixed(1)),
    labelY: Number((y + dy).toFixed(1)),
    anchor,
    title: `${point.name}：学习投入 ${durationText}（${minutesText}），平均分 ${scoreText} 分，材料完成 ${materialText}`
  }
}))
</script>

<template>
  <div v-if="isEmpty" class="chart-empty">
    <div>{{ emptyText }}</div>
    <div v-if="emptyHint" class="empty-sub">{{ emptyHint }}</div>
  </div>
  <div v-else class="study-chart">
    <svg
      class="study-svg"
      :viewBox="`0 0 ${WIDTH} ${HEIGHT}`"
      preserveAspectRatio="xMidYMid meet"
      role="img"
      aria-label="学习投入与平均分散点图"
    >
      <g>
        <template v-for="tick in yTicks" :key="tick.key">
          <line :x1="PAD.left" :x2="WIDTH - PAD.right" :y1="tick.y" :y2="tick.y" class="grid-line" />
          <text :x="PAD.left - 8" :y="tick.y" class="axis-text" text-anchor="end" dominant-baseline="middle">{{ tick.value }}</text>
        </template>
      </g>
      <g>
        <template v-for="tick in xTicks" :key="tick.key">
          <line :x1="tick.x" :x2="tick.x" :y1="PAD.top" :y2="PAD.top + PLOT_H" class="grid-line vertical" />
          <text :x="tick.x" :y="PAD.top + PLOT_H + 20" class="axis-text" text-anchor="middle">{{ tick.label }}</text>
        </template>
      </g>
      <line :x1="PAD.left" :x2="PAD.left" :y1="PAD.top" :y2="PAD.top + PLOT_H" class="axis-line" />
      <line :x1="PAD.left" :x2="WIDTH - PAD.right" :y1="PAD.top + PLOT_H" :y2="PAD.top + PLOT_H" class="axis-line" />
      <text :x="PAD.left + PLOT_W / 2" :y="HEIGHT - 8" class="axis-caption" text-anchor="middle">学习投入（分钟）</text>
      <text
        :x="16"
        :y="PAD.top + PLOT_H / 2"
        class="axis-caption"
        text-anchor="middle"
        :transform="`rotate(-90 16 ${PAD.top + PLOT_H / 2})`"
      >平均分</text>
      <g v-for="dot in dots" :key="dot.studentId" class="study-point">
        <circle :cx="dot.x" :cy="dot.y" r="6" :fill="dot.color" stroke="#fffdfa" stroke-width="1.8">
          <title>{{ dot.title }}</title>
        </circle>
        <text :x="dot.labelX" :y="dot.labelY" :text-anchor="dot.anchor" class="point-label">{{ dot.name }}</text>
      </g>
    </svg>
    <div class="study-legend">
      <span class="legend-item">
        <i class="legend-swatch" :style="{ background: masteryColor('low') }" />低于 {{ threshold }} 分
      </span>
      <span class="legend-item">
        <i class="legend-swatch" :style="{ background: masteryColor('fair') }" />{{ threshold }}–79 分
      </span>
      <span class="legend-item">
        <i class="legend-swatch" :style="{ background: masteryColor('high') }" />80 分及以上
      </span>
      <span class="study-tip">悬浮圆点查看学习时长、平均分与材料完成情况</span>
    </div>
  </div>
</template>

<style scoped>
.chart-empty { padding: 34px 12px; text-align: center; color: var(--faint); font-size: 13px; line-height: 1.6; }
.empty-sub { margin-top: 4px; font-size: 12px; color: var(--faint); }
.study-chart { min-width: 0; }
.study-svg { width: 100%; height: auto; display: block; max-width: 100%; }
.grid-line { stroke: #ece7de; stroke-width: 1; stroke-dasharray: 3 5; }
.grid-line.vertical { stroke-dasharray: 2 6; opacity: .75; }
.axis-line { stroke: #d8d2c6; stroke-width: 1; }
.axis-text { font-size: 13px; fill: var(--muted); font-family: var(--font-sans, sans-serif); }
.axis-caption { font-size: 12px; fill: var(--faint); font-family: var(--font-sans, sans-serif); }
.point-label { font-size: 12px; font-weight: 500; fill: var(--ink-2); font-family: var(--font-sans, sans-serif); }
.study-legend { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px; margin-top: 8px; font-size: 12px; color: var(--muted); }
.legend-item { display: inline-flex; align-items: center; gap: 6px; line-height: 1.5; }
.legend-swatch { width: 10px; height: 10px; border-radius: 50%; display: inline-block; flex: none; }
.study-tip { color: var(--faint); }
</style>
