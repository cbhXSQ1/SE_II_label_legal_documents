<script setup>
// 学生 × 知识点掌握度热力图：CSS 网格 + 色阶，点击学生姓名可选中。
import { computed } from 'vue'
import {
  formatPercent,
  heatColor,
  heatLegend,
  heatTextColor,
  normalizeHeatmap
} from '@/utils/analytics'

const props = defineProps({
  points: { type: Array, default: () => [] },
  students: { type: Array, default: () => [] },
  selectedStudentId: { type: String, default: '' },
  threshold: { type: Number, default: 60 },
  emptyText: { type: String, default: '暂无数据' }
})

const emit = defineEmits(['select-student'])

const model = computed(() => normalizeHeatmap({ points: props.points, students: props.students }))
const isEmpty = computed(() => model.value.points.length === 0 || model.value.students.length === 0)

const pointNames = computed(() => {
  const map = {}
  for (const point of model.value.points) map[point.pointId] = point.pointName
  return map
})

const rows = computed(() => model.value.students.map((student) => ({
  studentId: student.studentId,
  name: student.name,
  cells: student.masteries.map((cell) => {
    const pointName = pointNames.value[cell.pointId] || cell.pointId
    const valueText = cell.mastery === null ? '暂无数据' : `${formatPercent(cell.mastery)}（作答 ${cell.attemptCount} 次）`
    return {
      ...cell,
      display: formatPercent(cell.mastery, 0),
      bg: heatColor(cell.mastery, props.threshold),
      color: heatTextColor(cell.mastery),
      title: `${student.name} · ${pointName}：${valueText}`
    }
  })
})))

const gridStyle = computed(() => {
  const count = Math.max(model.value.points.length, 1)
  return {
    gridTemplateColumns: `minmax(88px, 108px) repeat(${count}, minmax(68px, 1fr))`,
    minWidth: `${108 + count * 68}px`
  }
})

const legendItems = computed(() => heatLegend(props.threshold))

function selectStudent(studentId) {
  emit('select-student', studentId)
}
</script>

<template>
  <div v-if="isEmpty" class="chart-empty">{{ emptyText }}</div>
  <div v-else class="heatmap">
    <div class="heatmap-scroll">
      <div class="heatmap-grid" :style="gridStyle" role="grid" aria-label="学生知识点掌握度热力图">
        <div class="hm-cell hm-head hm-corner">学生</div>
        <div
          v-for="point in model.points"
          :key="point.pointId"
          class="hm-cell hm-head"
          :title="point.pointName"
        >{{ point.pointName }}</div>
        <template v-for="row in rows" :key="row.studentId">
          <button
            type="button"
            class="hm-cell hm-name"
            :class="{ selected: row.studentId === selectedStudentId }"
            :title="'点击查看 ' + row.name + ' 的错题推荐'"
            @click="selectStudent(row.studentId)"
          >{{ row.name }}</button>
          <div
            v-for="cell in row.cells"
            :key="row.studentId + ':' + cell.pointId"
            class="hm-cell hm-value"
            :class="{ selected: row.studentId === selectedStudentId, empty: cell.mastery === null }"
            :style="{ background: cell.bg, color: cell.color }"
            :title="cell.title"
          >{{ cell.display }}</div>
        </template>
      </div>
    </div>
    <div class="hm-legend">
      <span v-for="item in legendItems" :key="item.label" class="legend-item">
        <i class="legend-swatch" :style="{ background: item.color }" />{{ item.label }}
      </span>
      <span class="hm-tip">悬浮查看具体数值，点击学生可切换推荐对象</span>
    </div>
  </div>
</template>

<style scoped>
.chart-empty { padding: 36px 12px; text-align: center; color: var(--faint); font-size: 13px; }
.heatmap { min-width: 0; }
.heatmap-scroll { overflow-x: auto; padding-bottom: 4px; }
.heatmap-grid { display: grid; gap: 6px; align-items: stretch; }
.hm-cell { display: flex; align-items: center; justify-content: center; min-height: 38px; padding: 6px 6px; border-radius: 8px; font-size: 12px; line-height: 1.35; text-align: center; word-break: break-word; }
.hm-head { background: transparent; color: var(--muted); font-weight: 600; min-height: 32px; padding: 2px 4px; }
.hm-corner { justify-content: flex-start; padding-left: 10px; color: var(--faint); font-weight: 500; }
.hm-name { justify-content: flex-start; padding-left: 10px; background: #f7f4ee; border: 1px solid var(--line); color: var(--ink); font-family: inherit; font-size: 13px; font-weight: 500; cursor: pointer; text-align: left; transition: background .18s ease, color .18s ease, border-color .18s ease; }
.hm-name:hover { background: var(--accent-soft); border-color: var(--line-strong); }
.hm-name.selected { background: var(--ink); border-color: var(--ink); color: #fffdfa; }
.hm-value { font-weight: 600; font-variant-numeric: tabular-nums; transition: box-shadow .18s ease, transform .18s ease; }
.hm-value.selected { box-shadow: inset 0 0 0 2px var(--ink); }
.hm-value.empty { font-weight: 400; }
.hm-legend { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px; margin-top: 12px; font-size: 12px; color: var(--muted); }
.legend-item { display: inline-flex; align-items: center; gap: 6px; line-height: 1.5; }
.legend-swatch { width: 12px; height: 12px; border-radius: 4px; display: inline-block; flex: none; }
.hm-tip { color: var(--faint); }
</style>
