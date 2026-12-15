<script setup>
import { computed } from 'vue'

const props = defineProps({
  rules: { type: Object, default: () => ({ nodes: {}, edges: {}, legend: [] }) }
})

const NODE_ORDER = ['SF', 'GF', 'SM', 'SM-C', 'GM', 'GM-L', 'GM-I', 'GM-U', 'GM-M', 'GM-O']
const EDGE_ORDER = ['S', 'A', 'J', 'M', 'I']

function orderedRows(source, order) {
  const entries = Object.entries(source || {})
  return entries
    .sort(([a], [b]) => {
      const ai = order.indexOf(a)
      const bi = order.indexOf(b)
      return (ai < 0 ? 999 : ai) - (bi < 0 ? 999 : bi)
    })
    .map(([code, rule]) => ({ code, ...(rule || {}) }))
}

const nodeRows = computed(() => orderedRows(props.rules?.nodes, NODE_ORDER))
const edgeRows = computed(() => orderedRows(props.rules?.edges, EDGE_ORDER))
const legend = computed(() => Array.isArray(props.rules?.legend) ? props.rules.legend : [])

function shapeName(value) {
  return { rect: '矩形', circle: '圆形', square: '方形' }[value] || value || '矩形'
}
function fillName(value) {
  return { solid: '实心', hollow: '空心', light: '浅色', plus: '加号', slash: '斜线', none: '无' }[value] || value || '浅色'
}
function lineStyleName(value) {
  return { solid: '实线', dashed: '虚线', dotted: '点线', none: '无' }[value] || value || '实线'
}
</script>

<template>
  <div class="guide-diagram-rules">
    <div class="sub-title">命题节点</div>
    <el-table :data="nodeRows" size="small" max-height="200" empty-text="指南未定义命题节点规则">
      <el-table-column prop="code" label="代码" width="78" />
      <el-table-column prop="label" label="图例名" width="130" />
      <el-table-column label="形状" width="70">
        <template #default="{ row }">{{ shapeName(row.shape) }}</template>
      </el-table-column>
      <el-table-column label="填充" width="70">
        <template #default="{ row }">{{ fillName(row.fill) }}</template>
      </el-table-column>
      <el-table-column label="颜色" min-width="110">
        <template #default="{ row }">
          <span class="swatch" :style="{ background: row.color || '#409eff' }" />
          <span class="code-text">{{ row.color || '—' }}</span>
        </template>
      </el-table-column>
    </el-table>

    <div class="sub-title">关系节点与连线</div>
    <el-table :data="edgeRows" size="small" max-height="220" empty-text="指南未定义关系连线规则">
      <el-table-column prop="code" label="代码" width="60" />
      <el-table-column prop="label" label="图例名" width="96" />
      <el-table-column label="节点" width="108">
        <template #default="{ row }">{{ shapeName(row.nodeShape) }} / {{ fillName(row.nodeFill) }}</template>
      </el-table-column>
      <el-table-column label="连线" width="66">
        <template #default="{ row }">{{ lineStyleName(row.lineStyle) }}</template>
      </el-table-column>
      <el-table-column label="箭头" width="60">
        <template #default="{ row }">{{ row.arrow ? '有' : '无' }}</template>
      </el-table-column>
      <el-table-column label="颜色" min-width="110">
        <template #default="{ row }">
          <span class="swatch" :style="{ background: row.color || '#303133' }" />
          <span class="code-text">{{ row.color || '—' }}</span>
        </template>
      </el-table-column>
    </el-table>

    <div class="sub-title">图例说明</div>
    <div v-if="legend.length" class="legend-lines">
      <div v-for="(line, index) in legend" :key="index" class="legend-line">{{ line }}</div>
    </div>
    <div v-else class="empty">指南未提供图例说明</div>
  </div>
</template>

<style scoped>
.guide-diagram-rules { padding-bottom: 4px; }
.sub-title { font-weight: 600; font-size: 13px; margin: 12px 0 6px; }
.sub-title:first-child { margin-top: 0; }
.swatch { display: inline-block; width: 12px; height: 12px; border-radius: 3px; margin-right: 6px; vertical-align: -1px; border: 1px solid rgba(0, 0, 0, .12); }
.code-text { color: var(--muted); font-size: 12px; }
.legend-lines { display: flex; flex-direction: column; gap: 4px; font-size: 13px; color: var(--ink-2); }
.empty { color: var(--faint); font-size: 12px; }
</style>
