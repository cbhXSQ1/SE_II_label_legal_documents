<script setup>
import { computed } from 'vue'
import { fmtDateTime } from '@/utils/format'
import {
  parseRelationFormula,
  relationTypeName,
  relationVerb
} from '@/utils/relationConflict'

// 关系分歧独立表格：关系是“类型 + 成员命题”的结构，不与要素区间分歧混在同一张表里。
const props = defineProps({
  annotators: { type: Array, default: () => [] },
  conflicts: { type: Array, default: () => [] },
  segments: { type: Array, default: () => [] },
  relationNames: { type: Object, default: () => ({}) },
  readonly: { type: Boolean, default: false },
  showAction: { type: Boolean, default: true },
  activeId: { type: String, default: '' }
})
const emit = defineEmits(['decide', 'focus'])

const columns = computed(() => (Array.isArray(props.annotators) ? props.annotators : []))
const segmentMap = computed(() => Object.fromEntries(
  (Array.isArray(props.segments) ? props.segments : [])
    .filter((item) => item && item.id)
    .map((item) => [String(item.id), item])
))

function valueOf(row, annotatorId) {
  return (row?.values || []).find((item) => item.annotatorId === annotatorId) || null
}

function isCovered(value) {
  return !!value && value.covered !== false
}

function parsedOf(value) {
  return parseRelationFormula(value)
}

function formulaOf(value) {
  const parsed = parsedOf(value)
  return parsed.formal || String(value?.value ?? value?.formal ?? '').trim() || '关系'
}

function relationTypeOf(value) {
  return relationTypeName(parsedOf(value).code, props.relationNames)
}

function relationVerbOf(value) {
  return relationVerb(parsedOf(value).code, props.relationNames)
}

function membersOf(value) {
  const parsed = parsedOf(value)
  return parsed.members.map((id) => {
    const seg = segmentMap.value[String(id)]
    return { id, text: String(seg?.text || '').trim() }
  })
}

function situation(row) {
  const values = row?.values || []
  if (!values.length) return '无标注'
  if (values.some((item) => !isCovered(item))) return '缺失关系'
  const keys = values.map((item) => formulaOf(item))
  const counts = new Map()
  keys.forEach((key) => counts.set(key, (counts.get(key) || 0) + 1))
  if (counts.size <= 1) return '关系一致'
  if (counts.size === values.length) return `${values.length}人${values.length}种`
  return [...counts.values()].sort((a, b) => b - a).join(':')
}

function situationType(row) {
  const text = situation(row)
  if (text === '关系一致') return 'success'
  if (text === '缺失关系') return 'warning'
  return 'info'
}

function expertWaiting(row) {
  return String(row?.expertStatus || '').toUpperCase() === 'WAITING_EXPERT'
}

function rowClassName({ row }) {
  const classes = [row?.decided ? 'row-decided' : 'row-undecided']
  if (row?.conflictId && row.conflictId === props.activeId) classes.push('active-row')
  return classes.join(' ')
}

function onRowClick(row) {
  if (row?.conflictId) emit('focus', row)
}

function onDecide(row) {
  if (props.readonly) return
  emit('decide', row)
}
</script>

<template>
  <el-table
    :data="conflicts"
    border
    size="small"
    empty-text="暂无关系分歧"
    class="relation-table"
    :row-class-name="rowClassName"
    @row-click="onRowClick"
  >
    <el-table-column label="关系分歧" width="84">
      <template #default="{ row, $index }">
        <div class="range">关系 {{ $index + 1 }}</div>
        <el-tag size="small" :type="situationType(row)" effect="plain" class="situation-tag">
          {{ situation(row) }}
        </el-tag>
      </template>
    </el-table-column>

    <el-table-column
      v-for="annotator in columns"
      :key="annotator.id"
      :label="annotator.name || annotator.id"
      min-width="168"
    >
      <template #default="{ row }">
        <template v-if="valueOf(row, annotator.id)">
          <div v-if="isCovered(valueOf(row, annotator.id))" class="relation-cell">
            <div class="relation-head">
              <el-tag size="small" effect="plain">{{ relationTypeOf(valueOf(row, annotator.id)) }}</el-tag>
              <span class="relation-formula">{{ formulaOf(valueOf(row, annotator.id)) }}</span>
            </div>
            <div v-if="membersOf(valueOf(row, annotator.id)).length" class="relation-statement">
              <template v-for="(member, index) in membersOf(valueOf(row, annotator.id))" :key="'st-' + member.id">
                <span v-if="index > 0" class="relation-op">{{ relationVerbOf(valueOf(row, annotator.id)) }}</span>
                <span class="member-chip">{{ member.id }}</span>
              </template>
            </div>
            <div class="relation-members">
              <div v-for="member in membersOf(valueOf(row, annotator.id))" :key="'m-' + member.id" class="relation-member-row">
                <span class="member-chip">{{ member.id }}</span>
                <span class="member-text">{{ member.text || '（未找到该命题原文）' }}</span>
              </div>
            </div>
          </div>
          <el-tag v-else size="small" type="warning" effect="plain">未标注此关系</el-tag>
        </template>
        <span v-else class="muted">未提交</span>
      </template>
    </el-table-column>

    <el-table-column label="裁定结果 / 操作" min-width="150">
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
</template>

<style scoped>
.relation-table { width: 100%; }
.relation-table :deep(.el-table__cell) { vertical-align: top; }
.relation-table :deep(.el-table__row) { cursor: pointer; }
.relation-table :deep(.el-table__row.row-undecided td.el-table__cell) { background: #fffaf0; }
.relation-table :deep(.el-table__row.row-undecided:hover td.el-table__cell) { background: #fff4dd; }
.relation-table :deep(.el-table__row.row-decided td.el-table__cell) { background: #f9fcf8; }
.relation-table :deep(.el-table__row.row-decided:hover td.el-table__cell) { background: #f2f8ef; }
.relation-table :deep(.el-table__row.active-row td.el-table__cell),
.relation-table :deep(.el-table__row.active-row:hover td.el-table__cell) { background: #fdf7ec; }
.relation-table :deep(.row-undecided td.el-table__cell:last-child) { box-shadow: inset 3px 0 0 #f0b95b; }
.relation-table :deep(.cell) { white-space: normal; overflow-wrap: anywhere; line-height: 1.6; }
.range { font-family: Consolas, Monaco, monospace; color: var(--ink-2); }
.situation-tag { margin-top: 4px; height: auto; white-space: normal; line-height: 1.5; padding: 2px 7px; }
.muted { color: var(--faint); font-size: 12px; }
.member-chip {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 6px;
  border-radius: 5px;
  background: #f5efe4;
  color: #6e512b;
  font-size: 11px;
  font-weight: 600;
  font-family: Consolas, Monaco, monospace;
}
.relation-cell { display: flex; flex-direction: column; gap: 6px; }
.relation-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.relation-head :deep(.el-tag) { height: auto; line-height: 1.5; padding: 2px 6px; }
.relation-formula { color: var(--ink-2); font-family: Consolas, Monaco, monospace; font-size: 12px; font-weight: 600; word-break: break-all; }
.relation-statement { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; font-size: 12px; color: var(--muted); }
.relation-op { color: #8a6a3d; font-size: 12px; font-weight: 600; }
.relation-members { display: flex; flex-direction: column; gap: 4px; }
.relation-member-row { display: flex; align-items: flex-start; gap: 6px; }
.relation-member-row .member-chip { flex: none; margin-top: 1px; }
.member-text { flex: 1; min-width: 0; color: var(--ink-2); font-size: 12px; line-height: 1.65; word-break: break-word; }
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
</style>
