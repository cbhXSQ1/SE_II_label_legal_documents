<script setup>
import { computed, onMounted, ref } from 'vue'
import { adjudicationApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import { useAuthStore } from '@/store/auth'
import { defaultRound, fetchAllMyTasks, isHiddenForRole } from '@/utils/tasks'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { presentTasks } from '@/utils/taskPresentation'
import { isOwnArbiter, isOwnFinalReviewer } from '@/utils/workbenchFilters'

const auth = useAuthStore()
const accountId = computed(() => auth.accountId || '')
const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({ tasks: [] })
const conflictCounts = ref({})
const countsLoading = ref(false)

// 已撤回任务对仲裁员隐藏（后端已过滤，前端兜底过滤旧数据/Mock）。
const rows = computed(() => presentTasks(data.value.tasks, { identity: 'ARBITER' })
  .filter((row) => !isHiddenForRole(row.raw, 'ARBITER')
    && row.phase !== 'WITHDRAWN'
    && row.status !== 'WITHDRAWN'))

// /task/my 返回“我是仲裁员或我是最终审查人”的并集；不同职责按归属拆分统计与待办。
const isArbiterRow = (row) => isOwnArbiter(row, accountId.value)
const isFinalReviewerRow = (row) => isOwnFinalReviewer(row, accountId.value)

// 待裁定 = 当前轮所有标注员均已提交且本轮裁定尚未提交；未做完标注的任务只算未结项任务。
const pendingArbitrationRows = computed(() => rows.value.filter((row) => isArbiterRow(row) && row.pendingArbitration === true))
const pendingDiagramReviewRows = computed(() => rows.value.filter((row) => isFinalReviewerRow(row) && row.pendingDiagramReview === true))
const pendingFinalRows = computed(() => rows.value.filter((row) => isFinalReviewerRow(row) && row.pendingFinalConfirm === true))
// 已确认任务：仲裁员与最终审查人均可查看最终版本
const confirmedAllRows = computed(() => rows.value.filter((row) => row.phase === 'CONFIRMED'
  && (isArbiterRow(row) || isFinalReviewerRow(row))))
const confirmedRows = computed(() => confirmedAllRows.value.slice(0, 6))
// 未结项任务归属仲裁员；仅作为最终审查人关联的任务不进入未结项列表
const waitingRows = computed(() => rows.value.filter((row) => {
  if (!isArbiterRow(row)) return false
  if (['CONFIRMED', 'WITHDRAWN', 'DRAFT'].includes(row.phase)) return false
  if (['CONFIRMED', 'WITHDRAWN', 'DRAFT'].includes(row.status)) return false
  if (row.pendingArbitration || row.pendingDiagramReview || row.pendingFinalConfirm) return false
  return true
}))

const stats = computed(() => [
  { key: 'decide', label: '待裁定', value: pendingArbitrationRows.value.length, hint: '当前轮全员已提交且尚未提交裁定', tone: 'warning', to: '/arbiter/decide', query: { tab: 'arbitration' } },
  { key: 'review', label: '待图示审查', value: pendingDiagramReviewRows.value.length, hint: '本轮裁定已提交，待审查图示', tone: 'warning', to: '/arbiter/review', query: { tab: 'review' } },
  { key: 'final', label: '待最终确认', value: pendingFinalRows.value.length, hint: '图示审查已通过，待确认最终版本', tone: 'primary', to: '/arbiter/final', query: { tab: 'pending' } },
  { key: 'waiting', label: '未结项', value: waitingRows.value.length, hint: '尚在标注中或等待标注员提交', tone: 'default', to: '/arbiter/decide', query: { tab: 'waiting' } },
  { key: 'done', label: '已确认', value: confirmedAllRows.value.length, hint: '历史最终版本', tone: 'success', to: '/arbiter/final', query: { tab: 'confirmed' } }
])

function taskTarget(row, path) {
  const documentId = row.documents?.[0]?.id || row.raw?.documentId || ''
  return { path, query: { taskId: row.id, ...(documentId ? { documentId } : {}) } }
}

const allTodos = computed(() => {
  const list = []
  for (const row of pendingArbitrationRows.value) {
    const count = conflictCounts.value[row.id]
    const readyToSubmit = count === 0
    const target = taskTarget(row, '/arbiter/decide')
    list.push({
      key: 'decide-' + row.id,
      title: (readyToSubmit ? '提交本轮裁定：' : '裁定冲突：') + row.name,
      meta: `${row.currentRoundLabel} · ${row.documentText}${readyToSubmit ? ' · 冲突已处理，待提交本轮裁定' : (typeof count === 'number' ? ` · ${count} 条待裁定` : ' · 待逐条裁定')}`,
      tag: { text: row.phaseLabel || '待裁定', type: row.statusTag === 'primary' ? 'warning' : (row.statusTag || 'warning') },
      actionLabel: '去裁定',
      to: target.path,
      query: target.query,
      tone: 'primary'
    })
  }
  for (const row of pendingDiagramReviewRows.value) {
    const target = taskTarget(row, '/arbiter/review')
    list.push({
      key: 'review-' + row.id,
      title: '审查图示：' + row.name,
      meta: `${row.currentRoundLabel} · ${row.documentText} · 待图示审查`,
      tag: { text: row.phaseLabel || '待图示审查', type: 'warning' },
      actionLabel: '去审查',
      to: target.path,
      query: target.query,
      tone: 'primary'
    })
  }
  for (const row of pendingFinalRows.value) {
    const target = taskTarget(row, '/arbiter/final')
    list.push({
      key: 'final-' + row.id,
      title: '最终确认：' + row.name,
      meta: `${row.currentRoundLabel} · ${row.documentText} · 待最终确认`,
      tag: { text: row.phaseLabel || '待最终确认', type: 'primary' },
      actionLabel: '去确认',
      to: target.path,
      query: target.query
    })
  }
  return list
})
const todos = computed(() => allTodos.value.slice(0, 8))
const todoMoreText = computed(() => {
  const hidden = allTodos.value.length - todos.value.length
  return hidden > 0 ? `还有 ${hidden} 条待办，请前往对应任务列表处理` : ''
})
const waitingMoreText = computed(() => {
  const hidden = waitingRows.value.length - 6
  return hidden > 0 ? `还有 ${hidden} 条未结项任务，去任务列表查看` : ''
})
const confirmedMoreText = computed(() => {
  const hidden = confirmedAllRows.value.length - confirmedRows.value.length
  return hidden > 0 ? `还有 ${hidden} 条已确认任务` : ''
})

// 冲突数仅针对待裁定任务加载，轮次以 presenter 输出的 currentRoundType 为准。
async function loadConflictCounts() {
  const targets = pendingArbitrationRows.value
  if (!targets.length) { conflictCounts.value = {}; return }
  countsLoading.value = true
  const results = await Promise.all(targets.map(async (row) => {
    const documentId = row.documents?.[0]?.id || row.raw?.documentId
    if (!documentId) return [row.id, null]
    try {
      const round = row.currentRoundType || defaultRound(row.status)
      const response = await adjudicationApi.intervalConflicts(
        { taskId: row.id, documentId, round },
        { silent: true }
      )
      const pending = (response?.conflicts || []).filter((item) => !item.decided).length
      return [row.id, pending]
    } catch (e) {
      return [row.id, null]
    }
  }))
  conflictCounts.value = Object.fromEntries(results)
  countsLoading.value = false
}

async function load() {
  await run(async ({ silent }) => {
    const result = await fetchAllMyTasks({ silent })
    return { tasks: result?.tasks || [] }
  })
  await loadConflictCounts()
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
        title="待我处理"
        action-text="查看全部待办"
        action-to="/arbiter/decide"
        :action-query="{ tab: 'todo' }"
        :more-text="todoMoreText"
        :loading="loading || countsLoading"
        :empty="todos.length === 0"
        empty-text="当前没有待裁定、待图示审查或待最终确认的任务"
        empty-action-text="查看裁定任务"
        empty-action-to="/arbiter/decide"
        :empty-action-query="{ tab: 'arbitration' }"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <div class="two-col stagger">
        <WorkbenchPanel
          title="未结项任务（等待标注员提交）"
          action-text="查看全部未结项"
          action-to="/arbiter/decide"
          :action-query="{ tab: 'waiting' }"
          :more-text="waitingMoreText"
          :loading="loading"
          :empty="waitingRows.length === 0"
          empty-text="没有未结项的标注任务"
        >
          <WorkItemList
            :items="waitingRows.slice(0, 6).map((row) => ({
              key: row.id,
              title: row.name,
              meta: `${row.currentRoundLabel} · ${row.documentText} · ${row.phaseLabel}${row.returned ? ' · 有提交被退回待重交' : ''}`,
              tag: { text: row.phaseLabel || row.statusLabel, type: row.statusTag },
              actionLabel: '查看进度',
              to: '/task/progress',
              query: { taskId: row.id }
            }))"
          />
        </WorkbenchPanel>

        <WorkbenchPanel
          title="已确认"
          action-text="查看最终版本"
          action-to="/arbiter/final"
          :action-query="{ tab: 'confirmed' }"
          :more-text="confirmedMoreText"
          :loading="loading"
          :empty="confirmedRows.length === 0"
          empty-text="还没有已确认的任务"
        >
          <WorkItemList
            :items="confirmedRows.map((row) => ({
              key: row.id,
              title: row.name,
              meta: `${row.documentText} · 指南 ${row.guide || '—'}`,
              tag: { text: row.phaseLabel || '已确认', type: 'success' },
              actionLabel: '查看最终版本',
              to: '/arbiter/final',
              query: taskTarget(row, '/arbiter/final').query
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
