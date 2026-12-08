<script setup>
import { computed } from 'vue'

// 按原文区间（start:end）对齐所有标注员的多人对照表。
// 每一行是一个原文区间，每个标注员占一列，避免退化成两人两两比对。
const props = defineProps({
  annotators: { type: Array, default: () => [] },
  conflicts: { type: Array, default: () => [] },
  readonly: { type: Boolean, default: false },
  showAction: { type: Boolean, default: true },
  showExpert: { type: Boolean, default: false }
})

const emit = defineEmits(['decide', 'expert'])

const columns = computed(() => (Array.isArray(props.annotators) ? props.annotators : []))

function valueOf(row, annotatorId) {
  return (row.values || []).find((item) => item.annotatorId === annotatorId) || null
}

function nameOf(id) {
  return columns.value.find((item) => item.id === id)?.name || id || '—'
}

function isCuttingValue(value) {
  const type = String(value?.type || '').trim()
  if (type === '切分') return true
  // 兼容旧数据：type 为空但取值本身是“切分 [s,e)”的形式。
  return !type && /^切分\s*\[/.test(String(value?.value || '').trim())
}

function valueLabel(value) {
  if (isCuttingValue(value)) {
    const text = String(value?.value || '').trim()
    return text || '切分'
  }
  return value?.type || value?.value || '未标注'
}

function isCovered(value) {
  return !!value && value.covered !== false
}

// 兼容旧数据：没有 elementStart/elementEnd 时返回 null，不展示边界。
function elementBound(value) {
  if (!value || value.elementStart == null || value.elementEnd == null) return null
  const start = Number(value.elementStart)
  const end = Number(value.elementEnd)
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null
  return { start, end }
}

// 标注段与行区间不一致时给出提示；等于行区间或旧数据不显示。
function elementHint(value, row) {
  if (!isCovered(value)) return ''
  const bound = elementBound(value)
  if (!bound) return ''
  if (bound.start === Number(row.start) && bound.end === Number(row.end)) return ''
  return `标注段 [${bound.start}, ${bound.end})`
}

// 有人标注段与行区间不同，或各标注员的标注段彼此不一致，都算边界差异。
function hasBoundaryDifference(row) {
  const values = (row.values || []).filter((item) => isCovered(item))
  const spans = new Set()
  let seen = false
  for (const item of values) {
    const bound = elementBound(item)
    if (!bound) continue
    seen = true
    spans.add(`${bound.start}:${bound.end}`)
    if (bound.start !== Number(row.start) || bound.end !== Number(row.end)) return true
  }
  return seen && spans.size > 1
}

// 情况统计：未覆盖 → 切分不同；标注段不一致 → 边界不同；否则按 type 分布。
function situation(row) {
  const values = row.values || []
  if (!values.length) return '无标注'
  if (values.some((item) => item.covered === false)) return '切分不同'
  if (hasBoundaryDifference(row)) return '切分不同/边界不同'
  const keys = values.map((item) => {
    const text = String(item.type || item.value || '').trim()
    return text || '未标注'
  })
  const counts = new Map()
  keys.forEach((key) => counts.set(key, (counts.get(key) || 0) + 1))
  if (counts.size <= 1) return `${values.length}人一致`
  if (counts.size === values.length) return `${values.length}人${values.length}种`
  return [...counts.values()].sort((a, b) => b - a).join(':')
}

function situationType(row) {
  const text = situation(row)
  if (text.endsWith('人一致')) return 'success'
  if (text.includes('切分不同')) return 'warning'
  return 'info'
}

function decidedBy(row) {
  if (!row.selectedAnnotatorId) return ''
  const hit = valueOf(row, row.selectedAnnotatorId)
  return hit?.annotatorName || nameOf(row.selectedAnnotatorId)
}

function onDecide(row) {
  if (props.readonly) return
  emit('decide', row)
}

function onExpert(row) {
  if (props.readonly) return
  emit('expert', row)
}
</script>

<template>
  <el-table
    :data="conflicts"
    border
    size="small"
    empty-text="暂无可对照的区间"
    class="interval-table"
  >
    <el-table-column label="区间" width="118" fixed="left">
      <template #default="{ row }">
        <div class="range">[{{ row.start }}, {{ row.end }})</div>
        <div class="range-length">长度 {{ Math.max(0, Number(row.end) - Number(row.start) || 0) }}</div>
      </template>
    </el-table-column>

    <el-table-column label="原文" min-width="230" show-overflow-tooltip>
      <template #default="{ row }">
        <span class="source-text">{{ row.text || '（无原文）' }}</span>
      </template>
    </el-table-column>

    <el-table-column
      v-for="annotator in columns"
      :key="annotator.id"
      :label="annotator.name || annotator.id"
      min-width="156"
    >
      <template #default="{ row }">
        <template v-if="valueOf(row, annotator.id)">
          <div class="value-head">
            <template v-if="isCovered(valueOf(row, annotator.id))">
              <el-tag size="small" effect="plain">{{ valueLabel(valueOf(row, annotator.id)) }}</el-tag>
              <span v-if="valueOf(row, annotator.id).value && valueOf(row, annotator.id).value !== valueOf(row, annotator.id).type && !isCuttingValue(valueOf(row, annotator.id))" class="value-extra">
                {{ valueOf(row, annotator.id).value }}
              </span>
            </template>
            <el-tag v-else size="small" type="warning" effect="plain">不同切分/未覆盖</el-tag>
          </div>
          <div v-if="elementHint(valueOf(row, annotator.id), row)" class="value-element">
            {{ elementHint(valueOf(row, annotator.id), row) }}
          </div>
          <div v-if="isCovered(valueOf(row, annotator.id)) && valueOf(row, annotator.id).detail" class="value-detail">
            {{ valueOf(row, annotator.id).detail }}
          </div>
        </template>
        <span v-else class="muted">未提交</span>
      </template>
    </el-table-column>

    <el-table-column label="情况" width="140" align="center">
      <template #default="{ row }">
        <el-tag size="small" :type="situationType(row)">{{ situation(row) }}</el-tag>
      </template>
    </el-table-column>

    <el-table-column label="裁定结果 / 操作" min-width="196">
      <template #default="{ row }">
        <div v-if="row.decided" class="decided">
          <div class="decided-head">
            <el-tag size="small" type="success">{{ row.selectedValue || '—' }}</el-tag>
            <span class="decided-by">采用 {{ decidedBy(row) }}</span>
          </div>
          <div v-if="row.method" class="decided-meta">{{ row.method }}</div>
          <div v-if="row.reason" class="decided-reason" :title="row.reason">理由：{{ row.reason }}</div>
        </div>
        <template v-else>
          <div v-if="showAction" class="actions">
            <el-button
              type="primary"
              size="small"
              :disabled="readonly"
              @click="onDecide(row)"
            >
              裁定
            </el-button>
            <el-button
              v-if="showExpert"
              link
              type="primary"
              size="small"
              :disabled="readonly"
              @click="onExpert(row)"
            >
              提交专家
            </el-button>
          </div>
          <span v-else class="muted">未裁定</span>
        </template>
      </template>
    </el-table-column>
  </el-table>
</template>

<style scoped>
.interval-table { width: 100%; }
.range { font-family: Consolas, Monaco, monospace; color: #303133; }
.range-length { color: #909399; font-size: 12px; margin-top: 2px; }
.source-text { line-height: 1.7; word-break: break-all; }
.value-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.value-extra { color: #606266; font-size: 12px; }
.value-element { color: #e6a23c; font-size: 12px; line-height: 1.6; margin-top: 3px; }
.value-detail { color: #909399; font-size: 12px; line-height: 1.6; margin-top: 4px; word-break: break-all; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.muted { color: #909399; font-size: 12px; }
.decided { display: flex; flex-direction: column; gap: 3px; }
.decided-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.decided-by { color: #606266; font-size: 12px; }
.decided-meta { color: #909399; font-size: 12px; }
.decided-reason { color: #606266; font-size: 12px; line-height: 1.6; word-break: break-all; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.actions { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
</style>
