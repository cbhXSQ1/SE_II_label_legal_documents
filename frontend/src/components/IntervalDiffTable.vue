<script setup>
import { computed, nextTick, ref } from 'vue'
import { fmtDateTime } from '@/utils/format'

// 按原文区间（start:end）对齐所有标注员的多人对照表。
// 每一行是一个原文区间，每个标注员占一列，避免退化成两人两两比对。
const props = defineProps({
  annotators: { type: Array, default: () => [] },
  conflicts: { type: Array, default: () => [] },
  documentText: { type: String, default: '' },
  readonly: { type: Boolean, default: false },
  showAction: { type: Boolean, default: true },
  showExpert: { type: Boolean, default: false },
  activeId: { type: String, default: '' },
  cuttingRound: { type: Boolean, default: false }
})

const emit = defineEmits(['decide', 'expert', 'focus'])

const contextVisible = ref(false)
const contextRow = ref(null)
const contextBody = ref(null)
const contextParts = computed(() => {
  const doc = String(props.documentText || '')
  const row = contextRow.value
  if (!doc || !row) return { before: '', hit: String(row?.text || ''), after: '' }
  let start = Number(row.start)
  let end = Number(row.end)
  if (!Number.isFinite(start) || !Number.isFinite(end) || start < 0 || end > doc.length || end <= start) {
    const index = doc.indexOf(String(row.text || ''))
    if (index < 0) return { before: '', hit: String(row.text || ''), after: '' }
    start = index
    end = index + String(row.text || '').length
  }
  return { before: doc.slice(0, start), hit: doc.slice(start, end), after: doc.slice(end) }
})

async function openContext(row) {
  contextRow.value = row
  contextVisible.value = true
  await nextTick()
  const hit = contextBody.value?.querySelector('.hit')
  if (hit) hit.scrollIntoView({ block: 'center' })
}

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

// 仅在信息不重复时展示补充说明，避免与主标签/原文列重复。
function extraElementHint(value, row) {
  if (!isCovered(value) || isCuttingValue(value)) return ''
  return elementHint(value, row)
}

function cellDetail(value, row) {
  if (!isCovered(value)) return ''
  const detail = String(value?.detail || '').trim()
  if (!detail) return ''
  const rowText = String(row?.text || '').trim()
  if (detail === rowText || detail === valueLabel(value)) return ''
  if (isCuttingValue(value) && detail === String(value?.value || '').trim()) return ''
  return detail
}

function rowClassName({ row }) {
  const classes = [row?.decided ? 'row-decided' : 'row-undecided']
  if (row?.conflictId && row.conflictId === props.activeId) classes.push('active-row')
  return classes.join(' ')
}

function onRowClick(row) {
  if (row?.conflictId) emit('focus', row)
}

// 兼容旧数据：没有 elementStart/elementEnd 时返回 null，不展示边界。
function elementBound(value) {
  if (!value || value.elementStart == null || value.elementEnd == null) return null
  const start = Number(value.elementStart)
  const end = Number(value.elementEnd)
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null
  return { start, end }
}

// 切分轮：直接展示该标注员自己划分出的区间与原文片段。
function cuttingRangeText(value, row) {
  const bound = elementBound(value)
  if (bound) return `[${bound.start}, ${bound.end})`
  const matched = String(value?.value || '').match(/\[(\d+)\s*,\s*(\d+)\)/)
  if (matched) return `[${matched[1]}, ${matched[2]})`
  return `[${row.start}, ${row.end})`
}

function cuttingText(value, row) {
  const detail = String(value?.detail || '').trim()
  if (detail) return detail
  const bound = elementBound(value)
  if (bound && props.documentText) {
    return String(props.documentText).slice(bound.start, bound.end)
  }
  return String(row?.text || '')
}

// 标注段与行区间不一致时给出提示；跨行元素明确标“覆盖更大区间”。
function elementHint(value, row) {
  if (!isCovered(value)) return ''
  if (isRelationRow(row)) return ''
  const bound = elementBound(value)
  if (!bound) return ''
  const larger = value.crossRow === true
    || bound.start < Number(row.start)
    || bound.end > Number(row.end)
  if (larger) return `覆盖更大区间 [${bound.start}, ${bound.end})`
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

// 长原文摘要：从区间起止处取最小唯一前缀/后缀，避免不同区间显示成同一段文字。
const SUMMARY_FULL_LIMIT = 80
const SUMMARY_MIN = 8
const SUMMARY_MAX = 24
const SUMMARY_FALLBACK = 20

function isRelationRow(row) {
  if (String(row?.differenceType || '').includes('关系')) return true
  return (row?.values || []).some((item) => {
    if (String(item?.type || '').includes('关系')) return true
    return /^[A-Za-z]{1,4}\s*\(/.test(String(item?.type || ''))
      || /^[A-Za-z]{1,4}\s*\(/.test(String(item?.value || ''))
      || /^[A-Za-z]{1,4}\s*\(/.test(String(item?.formal || ''))
  })
}

// 关系行的判定依据是完整关系式（value/formal），不能只看 type。
function relationText(item) {
  return String(item?.value ?? item?.formal ?? item?.type ?? '').trim()
}

// 前缀/后缀在全文中的唯一位置校验：只出现一次，且正好落在区间起止处。
function uniqueAt(doc, text, position) {
  if (!text || position < 0) return false
  return doc.indexOf(text) === position && doc.lastIndexOf(text) === position
}

// 长原文截取为“开头……结尾”的唯一标识摘要；短原文或无法对齐时直接显示全文。
function summaryText(text, row) {
  const full = String(text ?? '')
  if (full.length <= SUMMARY_FULL_LIMIT) return full
  const doc = String(props.documentText || '')
  let prefixLength = 0
  let suffixLength = 0
  if (doc) {
    for (let len = SUMMARY_MIN; len <= SUMMARY_MAX && len < full.length; len++) {
      if (uniqueAt(doc, full.slice(0, len), Number(row.start))) {
        prefixLength = len
        break
      }
    }
    const end = Number(row.end)
    for (let len = SUMMARY_MIN; len <= SUMMARY_MAX && len < full.length; len++) {
      if (uniqueAt(doc, full.slice(full.length - len), end - len)) {
        suffixLength = len
        break
      }
    }
  }
  if (!prefixLength) prefixLength = Math.min(SUMMARY_FALLBACK, full.length)
  if (!suffixLength) suffixLength = Math.min(SUMMARY_FALLBACK, full.length)
  // 避免前后缀重叠，重叠时退回全文。
  if (prefixLength + suffixLength >= full.length) return full
  return `${full.slice(0, prefixLength)}……${full.slice(full.length - suffixLength)}`
}

function situation(row) {
  const values = row.values || []
  if (!values.length) return '无标注'
  // 关系行：端点跨度不是切分问题，按完整关系式统计。
  if (isRelationRow(row)) {
    if (values.some((item) => item.covered === false)) return '缺失关系'
    const keys = values.map((item) => relationText(item) || '未标注')
    const counts = new Map()
    keys.forEach((key) => counts.set(key, (counts.get(key) || 0) + 1))
    if (counts.size <= 1) return '关系一致'
    if (counts.size === values.length) return `${values.length}人${values.length}种`
    return [...counts.values()].sort((a, b) => b - a).join(':')
  }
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
  if (text.endsWith('一致')) return 'success'
  if (text.includes('切分不同') || text === '缺失关系') return 'warning'
  return 'info'
}

function decidedBy(row) {
  if (!row?.selectedAnnotatorId) return ''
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

// K3：专家问题状态由后端冲突读模型下发，避免前端靠问题列表猜测。
function expertWaiting(row) {
  return String(row?.expertStatus || '').toUpperCase() === 'WAITING_EXPERT'
}
</script>

<template>
  <el-table
    :data="conflicts"
    border
    size="small"
    empty-text="暂无可对照的区间"
    class="interval-table"
    :row-class-name="rowClassName"
    @row-click="onRowClick"
  >
    <el-table-column label="区间" width="84">
      <template #default="{ row }">
        <div class="range">[{{ row.start }}, {{ row.end }})</div>
        <div class="range-length">长度 {{ Math.max(0, Number(row.end) - Number(row.start) || 0) }}</div>
      </template>
    </el-table-column>

    <el-table-column v-if="!cuttingRound" label="原文" min-width="150">
      <template #default="{ row }">
        <el-button v-if="row.text" link type="primary" class="source-text" :title="row.text || ''" @click="openContext(row)">
          {{ summaryText(row.text, row) }}
        </el-button>
        <span v-else class="muted">（无原文）</span>
      </template>
    </el-table-column>

    <el-table-column
      v-for="annotator in columns"
      :key="annotator.id"
      :label="annotator.name || annotator.id"
      :min-width="cuttingRound ? 150 : 130"
    >
      <template #default="{ row }">
        <template v-if="valueOf(row, annotator.id)">
          <template v-if="cuttingRound">
            <template v-if="isCovered(valueOf(row, annotator.id))">
              <div class="value-head">
                <el-tag size="small" effect="plain">{{ cuttingRangeText(valueOf(row, annotator.id), row) }}</el-tag>
                <el-tag v-if="valueOf(row, annotator.id).crossRow" size="small" type="warning" effect="plain">跨区间</el-tag>
              </div>
              <div class="cut-text">{{ cuttingText(valueOf(row, annotator.id), row) }}</div>
            </template>
            <el-tag v-else size="small" type="warning" effect="plain">该区间无划分</el-tag>
          </template>
          <template v-else>
            <div class="value-head">
              <template v-if="isCovered(valueOf(row, annotator.id))">
                <el-tag size="small" effect="plain">{{ valueLabel(valueOf(row, annotator.id)) }}</el-tag>
                <span v-if="valueOf(row, annotator.id).value && valueOf(row, annotator.id).value !== valueOf(row, annotator.id).type && !isCuttingValue(valueOf(row, annotator.id))" class="value-extra">
                  {{ valueOf(row, annotator.id).value }}
                </span>
              </template>
              <el-tag v-else size="small" type="warning" effect="plain">不同切分/未覆盖</el-tag>
            </div>
            <div v-if="extraElementHint(valueOf(row, annotator.id), row)" class="value-element">
              {{ extraElementHint(valueOf(row, annotator.id), row) }}
            </div>
            <div v-if="cellDetail(valueOf(row, annotator.id), row)" class="value-detail">
              {{ cellDetail(valueOf(row, annotator.id), row) }}
            </div>
          </template>
        </template>
        <span v-else class="muted">未提交</span>
      </template>
    </el-table-column>

    <el-table-column label="裁定结果 / 操作" min-width="200">
      <template #default="{ row }">
        <div v-if="row.decided" class="decided">
          <div class="decided-head">
            <span class="decided-title">已裁定</span>
            <el-button
              v-if="!readonly && showAction"
              link
              type="danger"
              size="small"
              class="edit-decision-btn"
              @click.stop="onDecide(row)"
            >修改裁定</el-button>
          </div>
          <div class="decided-line">
            <span class="decided-label">裁定结果：</span>
            <span class="decided-value">{{ row.selectedValue || '—' }}</span>
          </div>
          <div v-if="row.method" class="decided-line"><span class="decided-label">裁定方式：</span>{{ row.method }}</div>
          <div v-if="row.decidedByName" class="decided-line"><span class="decided-label">裁定人：</span>{{ row.decidedByName }}</div>
          <div v-if="row.decidedAt" class="decided-line"><span class="decided-label">裁定时间：</span>{{ fmtDateTime(row.decidedAt) }}</div>
          <div v-if="row.reason" class="decided-line decided-reason" :title="row.reason">
            <span class="decided-label">理由：</span>{{ row.reason }}
          </div>
        </div>
        <template v-else>
          <div v-if="!readonly && showAction" class="actions">
            <el-button
              type="primary"
              size="small"
              :disabled="expertWaiting(row)"
              :title="expertWaiting(row) ? '等待专家回复' : undefined"
              @click.stop="onDecide(row)"
            >裁定</el-button>
          </div>
          <span v-else class="muted">未裁定</span>
        </template>
      </template>
    </el-table-column>
  </el-table>

  <el-dialog v-model="contextVisible" title="文书上下文" width="min(760px, 94vw)">
    <p v-if="contextRow" class="context-meta">
      区间 [{{ contextRow.start }}, {{ contextRow.end }})
      <span v-if="!contextParts.before && !contextParts.after" class="muted">· 未找到全文，仅显示冲突区间</span>
    </p>
    <div ref="contextBody" class="context-body">
      <span v-if="contextParts.before" class="context-text">{{ contextParts.before }}</span>
      <span class="hit">{{ contextParts.hit }}</span>
      <span v-if="contextParts.after" class="context-text">{{ contextParts.after }}</span>
    </div>
    <template #footer>
      <el-button type="primary" @click="contextVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.interval-table { width: 100%; }
.interval-table :deep(.el-table__cell) { vertical-align: top; }
.interval-table :deep(.el-table__row) { cursor: pointer; }
.interval-table :deep(.el-table__row.row-undecided td.el-table__cell) { background: #fffaf0; }
.interval-table :deep(.el-table__row.row-undecided:hover td.el-table__cell) { background: #fff4dd; }
.interval-table :deep(.el-table__row.row-decided td.el-table__cell) { background: #f9fcf8; }
.interval-table :deep(.el-table__row.row-decided:hover td.el-table__cell) { background: #f2f8ef; }
.interval-table :deep(.el-table__row.active-row td.el-table__cell),
.interval-table :deep(.el-table__row.active-row:hover td.el-table__cell) { background: #fdf7ec; }
.interval-table :deep(.row-undecided td.el-table__cell:last-child) { box-shadow: inset 3px 0 0 #f0b95b; }
.interval-table :deep(.cell) { white-space: normal; overflow-wrap: anywhere; line-height: 1.6; }
.range { font-family: Consolas, Monaco, monospace; color: var(--ink-2); }
.range-length { color: var(--faint); font-size: 12px; margin-top: 2px; }
.source-text { height: auto; padding: 0; line-height: 1.7; word-break: break-all; white-space: pre-wrap; text-align: left; align-items: flex-start; }
.situation-tag { height: auto; white-space: normal; line-height: 1.5; padding: 2px 7px; }
.value-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.value-head :deep(.el-tag) { max-width: 100%; height: auto; white-space: normal; line-height: 1.5; padding: 2px 6px; }
.value-extra { color: var(--muted); font-size: 12px; word-break: break-all; }
.value-element { color: #e6a23c; font-size: 12px; line-height: 1.6; margin-top: 3px; }
.value-detail { color: var(--faint); font-size: 12px; line-height: 1.6; margin-top: 4px; word-break: break-all; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.cut-text { margin-top: 6px; font-size: 13px; line-height: 1.75; color: var(--ink); white-space: pre-wrap; word-break: break-word; }
.muted { color: var(--faint); font-size: 12px; }
.decided { display: flex; flex-direction: column; gap: 4px; }
.decided-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.decided-title { color: #1f1c18; font-weight: 700; font-size: 13px; }
.edit-decision-btn { color: #d03050; padding: 0; height: auto; }
.edit-decision-btn:hover { color: #b02440; }
.decided-line { color: var(--muted); font-size: 12px; line-height: 1.65; word-break: break-word; }
.decided-label { color: var(--faint); }
.decided-value { color: var(--ink); font-weight: 600; }
.decided-reason { color: var(--muted); display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; word-break: break-word; }
.actions { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
.context-meta { color: var(--muted); font-size: 13px; margin: 0 0 10px; }
.context-body { max-height: 56vh; overflow: auto; padding: 14px 16px; background: #faf8f3; border: 1px solid var(--line); border-radius: 8px; line-height: 1.9; font-size: 14px; white-space: pre-wrap; word-break: break-word; }
.context-text { color: var(--ink-2); }
.context-body .hit { background: #ffe8a3; box-shadow: 0 0 0 2px #ffe8a3; border-radius: 2px; }
</style>
