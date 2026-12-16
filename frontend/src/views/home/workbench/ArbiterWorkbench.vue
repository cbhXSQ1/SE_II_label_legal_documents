<script setup>
import { computed, onMounted, ref } from 'vue'
import { taskApi, adjudicationApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import { defaultRound, fetchAllMyTasks } from '@/utils/tasks'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { presentTasks } from '@/utils/taskPresentation'

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({ tasks: [] })
const conflictCounts = ref({})
const countsLoading = ref(false)

const rows = computed(() => presentTasks(data.value.tasks, { identity: 'ARBITER' }))
// 待裁定 = 当前轮所有标注员均已提交且本轮裁定尚未提交；未做完标注的任务只算未结项任务。
const pendingArbitrationRows = computed(() => rows.value.filter((row) => row.pendingArbitration === true))
const readyFinalRows = computed(() => rows.value.filter((row) => row.status === 'STRUCTURED_PENDING' && row.roundSubmitted === true))
const confirmedRows = computed(() => rows.value.filter((row) => row.status === 'CONFIRMED').slice(0, 6))
const waitingRows = computed(() => rows.value.filter((row) => {
  if (row.pendingArbitration) return false
  if (row.status === 'STRUCTURED_PENDING' && row.roundSubmitted) return false
  return ['PUBLISHED', 'CUTTING_PENDING', 'CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'REOPENED'].includes(row.status)
}))

const stats = computed(() => [
  { key: 'total', label: '全部任务', value: rows.value.length, hint: '当前账号参与的全部任务', tone: 'default', to: '/arbiter/decide' },
  { key: 'decide', label: '待裁定', value: pendingArbitrationRows.value.length, hint: '当前轮全员已提交且尚未提交裁定', tone: 'warning', to: '/arbiter/decide' },
  { key: 'final', label: '待最终确认', value: readyFinalRows.value.length, hint: '本轮裁定已提交，待图示审查与确认', tone: 'primary', to: '/arbiter/final' },
  { key: 'waiting', label: '未结项', value: waitingRows.value.length, hint: '尚在标注中或等待标注员提交', tone: 'default', to: '/arbiter/decide' },
  { key: 'done', label: '已确认', value: rows.value.filter((row) => row.status === 'CONFIRMED').length, hint: '历史最终版本', tone: 'success', to: '/arbiter/final' },
  { key: 'withdrawn', label: '已撤回', value: rows.value.filter((row) => row.status === 'WITHDRAWN').length, hint: '已停止提交，历史保留只读', tone: 'info', to: '/arbiter/decide' }
])

const allTodos = computed(() => {
  const list = []
  for (const row of pendingArbitrationRows.value) {
    const count = conflictCounts.value[row.id]
    const readyToSubmit = count === 0
    list.push({
      key: 'decide-' + row.id,
      title: (readyToSubmit ? '提交本轮裁定：' : '裁定冲突：') + row.name,
      meta: `${row.currentRoundLabel} · ${row.documentText}${readyToSubmit ? ' · 冲突已处理，待提交本轮裁定' : (typeof count === 'number' ? ` · ${count} 条待裁定` : '')}`,
      tag: { text: '待裁定', type: 'warning' },
      actionLabel: '去裁定',
      to: '/arbiter/decide',
      query: { taskId: row.id, documentId: row.documents?.[0]?.id },
      tone: 'primary'
    })
  }
  for (const row of readyFinalRows.value) {
    list.push({
      key: 'final-' + row.id,
      title: '审查并确认：' + row.name,
      meta: `${row.documentText} · 本轮裁定已提交，待图示审查与最终确认`,
      tag: { text: '待确认', type: 'primary' },
      actionLabel: '去确认',
      to: '/arbiter/final',
      query: { taskId: row.id, documentId: row.documents?.[0]?.id }
    })
  }
  return list
})
const todos = computed(() => allTodos.value.slice(0, 8))
const todoMoreText = computed(() => {
  const hidden = allTodos.value.length - todos.value.length
  return hidden > 0 ? `还有 ${hidden} 条待办，去裁定任务列表处理` : ''
})
const waitingMoreText = computed(() => {
  const hidden = waitingRows.value.length - 6
  return hidden > 0 ? `还有 ${hidden} 条未结项任务，去任务选择页查看` : ''
})
const confirmedMoreText = computed(() => {
  const hidden = rows.value.filter((row) => row.status === 'CONFIRMED').length - confirmedRows.value.length
  return hidden > 0 ? `还有 ${hidden} 条已确认任务` : ''
})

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
        action-text="全部裁定任务"
        action-to="/arbiter/decide"
        :more-text="todoMoreText"
        :loading="loading || countsLoading"
        :empty="todos.length === 0"
        empty-text="当前没有待裁定或待确认的任务"
        empty-action-text="查看全部任务"
        empty-action-to="/arbiter/decide"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <div class="two-col stagger">
        <WorkbenchPanel
          title="未结项任务（等待标注员提交）"
          action-text="全部任务"
          action-to="/arbiter/decide"
          :more-text="waitingMoreText"
          :loading="loading"
          :empty="waitingRows.length === 0"
          empty-text="没有未结项的标注任务"
        >
          <WorkItemList
            :items="waitingRows.slice(0, 6).map((row) => ({
              key: row.id,
              title: row.name,
              meta: `${row.currentRoundLabel} · ${row.documentText} · ${row.status === 'PUBLISHED' ? '尚未开始标注' : (row.status === 'CUTTING_CONFIRMED' ? '切分已统一，等待结构化标注' : '等待标注员提交本轮标注')}`,
              tag: { text: row.statusLabel, type: row.statusTag },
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
              tag: { text: '已确认', type: 'success' },
              actionLabel: '查看最终版本',
              to: '/arbiter/final',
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
