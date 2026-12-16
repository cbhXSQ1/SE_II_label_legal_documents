<script setup>
import { computed, onMounted } from 'vue'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { MY_SUBMISSION, presentTasks } from '@/utils/taskPresentation'
import { fetchAllMyTasks, isHiddenForRole } from '@/utils/tasks'

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({ tasks: [] })
const rows = computed(() => presentTasks(data.value.tasks, { identity: 'ANNOTATOR' })
  .filter((row) => !isHiddenForRole(row.raw, 'ANNOTATOR')))

const ANNOTATING_PHASES = ['CUTTING_ANNOTATING', 'STRUCTURED_ANNOTATING']
const SUBMITTED_WAITING_PHASES = [
  'CUTTING_ARBITRATING',
  'STRUCTURED_ARBITRATING',
  'DIAGRAM_REVIEW_PENDING',
  'FINAL_CONFIRM_PENDING'
]

function mineReturnedOf(row) {
  if (row.mySubmissionStatus === MY_SUBMISSION.RETURNED) return true
  return row.returned && row.mySubmissionStatus !== MY_SUBMISSION.SUBMITTED
}

// 待我标注：标注中（含重开/已退回），且本人未提交或提交已退回。
const todoRows = computed(() => rows.value
  .filter((row) => ANNOTATING_PHASES.includes(row.phase)
    && (row.mySubmissionStatus !== MY_SUBMISSION.SUBMITTED || mineReturnedOf(row)))
  .sort((a, b) => String(a.deadline || '').localeCompare(String(b.deadline || ''))))

// 已提交且进入仲裁/图示审查/最终确认阶段，等待后续处理。
const submittedRows = computed(() => rows.value
  .filter((row) => row.mySubmissionStatus === MY_SUBMISSION.SUBMITTED
    && SUBMITTED_WAITING_PHASES.includes(row.phase)))

const confirmedRows = computed(() => rows.value.filter((row) => row.phase === 'CONFIRMED').slice(0, 6))
const confirmedAllRows = computed(() => rows.value.filter((row) => row.phase === 'CONFIRMED'))

const stats = computed(() => [
  { key: 'todo', label: '待我标注', value: todoRows.value.length, hint: '含待完成、重开继续标注与已退回待重交', tone: 'warning', to: '/annotate' },
  { key: 'submitted', label: '已提交待处理', value: submittedRows.value.length, hint: '等待裁定、图示审查或最终确认', tone: 'primary', to: '/task/progress' },
  { key: 'confirmed', label: '已完成', value: confirmedAllRows.value.length, hint: '任务已最终确认', tone: 'success', to: '/task/progress' },
  {
    key: 'overdue',
    label: '已逾期',
    value: rows.value.filter((row) => row.overdue && row.phase !== 'CONFIRMED' && row.phase !== 'WITHDRAWN').length,
    hint: '逾期后为只读',
    tone: 'danger',
    to: '/task/progress'
  }
])

const todoMoreText = computed(() => {
  const hidden = todoRows.value.length - Math.min(todoRows.value.length, 8)
  return hidden > 0 ? `还有 ${hidden} 条待标注任务，查看全部任务` : ''
})
const submittedMoreText = computed(() => {
  const hidden = submittedRows.value.length - Math.min(submittedRows.value.length, 6)
  return hidden > 0 ? `还有 ${hidden} 条已提交任务` : ''
})
const confirmedMoreText = computed(() => {
  const hidden = confirmedAllRows.value.length - confirmedRows.value.length
  return hidden > 0 ? `还有 ${hidden} 条已完成任务` : ''
})

function annotateTargetOf(row) {
  const next = row.nextStep
  if (next?.path) return { path: next.path, query: next.query || { taskId: row.id } }
  const documentId = row.documents?.[0]?.id || row.raw?.documentId || ''
  return { path: '/annotate', query: { taskId: row.id, ...(documentId ? { documentId } : {}) } }
}

const todos = computed(() => todoRows.value.slice(0, 8).map((row) => {
  const target = annotateTargetOf(row)
  const returned = mineReturnedOf(row)
  return {
    key: row.id,
    title: row.name,
    meta: `${row.currentRoundLabel} · ${row.documentText} · ${row.deadline || '未设置截止时间'}${row.showCountdown ? ' · ' + row.remainingText : ''}`,
    tag: returned
      ? { text: '已退回', type: 'danger' }
      : { text: row.phaseLabel || row.statusLabel, type: row.statusTag },
    actionLabel: row.nextStep?.actionLabel || (returned ? '重新提交' : '进入标注'),
    to: target.path,
    query: target.query,
    tone: returned || row.overdue ? 'danger' : 'primary'
  }
}))

function load() {
  return run(async ({ silent }) => {
    const result = await fetchAllMyTasks({ silent })
    return { tasks: result?.tasks || [] }
  })
}

onMounted(load)
</script>

<template>
  <div class="workbench">
    <LoadError v-if="loadError" :message="loadError" :retrying="loading" @retry="load" />
    <LoadError v-else-if="refreshWarning" variant="warning" :message="refreshWarning" :retrying="loading" retry-text="重新加载" @retry="load" />
    <template v-else>
      <WorkbenchStats :items="stats" />

      <WorkbenchPanel
        title="待我标注"
        action-text="打开标注任务"
        action-to="/annotate"
        :more-text="todoMoreText"
        :loading="loading"
        :empty="todos.length === 0"
        :empty-text="rows.length === 0 ? '还没有分配给你的任务，请联系任务管理者' : '当前没有待提交的标注任务'"
        empty-action-text="查看全部任务"
        empty-action-to="/task/progress"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <div class="two-col stagger">
        <WorkbenchPanel
          title="已提交，等待处理"
          action-text="查看全部任务"
          action-to="/task/progress"
          :more-text="submittedMoreText"
          :loading="loading"
          :empty="submittedRows.length === 0"
          empty-text="没有等待处理的提交"
        >
          <WorkItemList
            :items="submittedRows.slice(0, 6).map((row) => ({
              key: row.id,
              title: row.name,
              meta: `${row.currentRoundLabel} · ${row.documentText} · 提交于 ${row.mySubmissionAt || '—'}`,
              tag: { text: row.phaseLabel || row.statusLabel, type: row.statusTag },
              actionLabel: '查看已提交',
              to: '/annotate',
              query: { taskId: row.id, documentId: row.documents?.[0]?.id }
            }))"
          />
        </WorkbenchPanel>

        <WorkbenchPanel
          title="最近完成"
          action-text="查看全部任务"
          action-to="/task/progress"
          :more-text="confirmedMoreText"
          :loading="loading"
          :empty="confirmedRows.length === 0"
          empty-text="还没有已完成的任务"
        >
          <WorkItemList
            :items="confirmedRows.map((row) => ({
              key: row.id,
              title: row.name,
              meta: `${row.documentText} · 指南 ${row.guide || '—'}`,
              tag: { text: row.phaseLabel || '已确认', type: 'success' },
              actionLabel: '查看最终版本',
              to: '/annotate',
              query: { taskId: row.id, documentId: row.documents?.[0]?.id }
            }))"
          />
        </WorkbenchPanel>
      </div>
    </template>
  </div>
</template>

<style scoped>
.workbench { display: flex; flex-direction: column; gap: 14px; }
.two-col { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 14px; }
</style>
