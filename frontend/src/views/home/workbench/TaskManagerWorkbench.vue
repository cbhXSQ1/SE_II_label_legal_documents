<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { taskApi, documentApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { presentTasks } from '@/utils/taskPresentation'
import { fetchAllMyTasks } from '@/utils/tasks'

const router = useRouter()
const ACTIVE_STATUSES = ['PUBLISHED', 'CUTTING_PENDING', 'CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'REOPENED']
const PENDING_STATUSES = ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED']

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({
  tasks: [],
  documentTotal: 0
})

const rows = computed(() => presentTasks(data.value.tasks, { identity: 'TASK_MANAGER' }))
const activeAllRows = computed(() => rows.value
  .filter((row) => ACTIVE_STATUSES.includes(row.status))
  .sort((a, b) => String(a.deadline || '').localeCompare(String(b.deadline || ''))))
const activeRows = computed(() => activeAllRows.value.slice(0, 6))
const activeMoreText = computed(() => {
  const hidden = activeAllRows.value.length - activeRows.value.length
  return hidden > 0 ? `还有 ${hidden} 条进行中任务，查看全部任务` : ''
})

function countBy(statuses) {
  return rows.value.filter((row) => statuses.includes(row.status)).length
}

const progressById = ref({})
const pendingTasks = computed(() => rows.value.filter((row) => PENDING_STATUSES.includes(row.status)))
const pendingProgress = (row) => progressById.value[row.id] || null
const conflictTasks = computed(() => pendingTasks.value.filter((row) => (pendingProgress(row)?.pendingConflicts || 0) > 0))
const unsubmittedPendingTasks = computed(() => pendingTasks.value.filter((row) => {
  const progress = pendingProgress(row)
  return progress && Number(progress.pendingConflicts || 0) === 0 && Number(progress.unsubmitted || 0) > 0
}))
const readyPendingTasks = computed(() => pendingTasks.value.filter((row) => {
  const progress = pendingProgress(row)
  return progress && Number(progress.pendingConflicts || 0) === 0 && Number(progress.unsubmitted || 0) === 0
}))
const unknownPendingTasks = computed(() => pendingTasks.value.filter((row) => !pendingProgress(row)))

async function loadProgress() {
  const targets = pendingTasks.value
  const results = await Promise.all(targets.map(async (row) => {
    try {
      const progress = await taskApi.progress(row.id, { silent: true })
      return [row.id, {
        pendingConflicts: Number(progress?.pendingConflicts ?? progress?.conflictCount ?? 0),
        unsubmitted: Number(progress?.unsubmitted ?? 0)
      }]
    } catch (e) {
      return [row.id, null]
    }
  }))
  progressById.value = Object.fromEntries(results.filter(([, value]) => value))
}

const stats = computed(() => [
  { key: 'draft', label: '待发布', value: countBy(['DRAFT']), hint: '草稿任务需发布后生效', tone: 'warning', to: '/task/list', query: { tab: 'draft' } },
  {
    key: 'active',
    label: '等待标注',
    value: countBy(['PUBLISHED', 'CUTTING_CONFIRMED']) + unsubmittedPendingTasks.value.length,
    hint: '已发布/切分已统一，或重开轮仍有标注员未提交',
    tone: 'primary',
    to: '/task/list',
    query: { tab: 'active' }
  },
  { key: 'pending', label: '待裁定冲突', value: conflictTasks.value.length, hint: '确有未裁定冲突，等待仲裁员逐项裁定', tone: 'warning', to: '/task/list', query: { tab: 'active' } },
  { key: 'ready', label: '待统一 / 确认', value: readyPendingTasks.value.length + unknownPendingTasks.value.length, hint: '无未裁定冲突，等待生成统一切分或最终确认（含状态待确认）', tone: 'primary', to: '/task/list', query: { tab: 'active' } },
  { key: 'confirmed', label: '已确认', value: countBy(['CONFIRMED']), hint: '可导出标注结果', tone: 'success', to: '/task/list', query: { tab: 'confirmed' } },
  { key: 'withdrawn', label: '已撤回', value: countBy(['WITHDRAWN']), hint: '可重新发布，旧提交保留为历史', tone: 'info', to: '/task/list', query: { tab: 'withdrawn' } }
])

const allTodos = computed(() => {
  const list = []
  for (const row of rows.value) {
    if (row.status === 'DRAFT') {
      list.push({
        key: 'draft-' + row.id,
        title: '发布任务：' + row.name,
        meta: '草稿 · 发布后标注员才能看到',
        tag: { text: '待发布', type: 'warning' },
        actionLabel: '立即发布',
        action: 'publish',
        taskId: row.id,
        tone: 'primary'
      })
    }
  }
  for (const row of rows.value) {
    if (row.overdue && ACTIVE_STATUSES.includes(row.status)) {
      list.push({
        key: 'overdue-' + row.id,
        title: '已逾期：' + row.name,
        meta: `截止 ${row.deadline || '—'} · ${row.currentRoundLabel}`,
        tag: { text: '逾期', type: 'danger' },
        actionLabel: '查看进度',
        to: '/task/progress',
        query: { taskId: row.id },
        tone: 'danger'
      })
    }
  }
  for (const row of conflictTasks.value) {
    list.push({
      key: 'conflict-' + row.id,
      title: '待裁定冲突：' + row.name,
      meta: `${row.currentRoundLabel} · ${row.documentText} · ${pendingProgress(row)?.pendingConflicts || 0} 条未裁定`,
      tag: { text: '待裁定', type: 'warning' },
      actionLabel: '查看进度',
      to: '/task/progress',
      query: { taskId: row.id }
    })
  }
  for (const row of unsubmittedPendingTasks.value) {
    list.push({
      key: 'wait-submit-' + row.id,
      title: '等待标注提交：' + row.name,
      meta: `${row.currentRoundLabel} · 还有 ${pendingProgress(row)?.unsubmitted || 0} 份提交未完成`,
      tag: { text: '待提交', type: 'primary' },
      actionLabel: '查看进度',
      to: '/task/progress',
      query: { taskId: row.id }
    })
  }
  for (const row of readyPendingTasks.value) {
    list.push({
      key: 'ready-' + row.id,
      title: '待仲裁员统一/确认：' + row.name,
      meta: `${row.currentRoundLabel} · 无未裁定冲突`,
      tag: { text: '待确认', type: 'primary' },
      actionLabel: '查看进度',
      to: '/task/progress',
      query: { taskId: row.id }
    })
  }
  for (const row of rows.value) {
    if (row.status === 'WITHDRAWN') {
      list.push({
        key: 'withdrawn-' + row.id,
        title: '已撤回：' + row.name,
        meta: '可重新发布，旧提交保留为只读历史',
        tag: { text: '已撤回', type: 'info' },
        actionLabel: '去任务列表',
        to: '/task/list',
        query: { taskId: row.id },
        plain: true
      })
    }
  }
  return list
})
const todos = computed(() => allTodos.value.slice(0, 6))
const todoMoreText = computed(() => {
  const hidden = allTodos.value.length - todos.value.length
  return hidden > 0 ? `还有 ${hidden} 条待办，去任务列表处理` : ''
})

async function load() {
  const result = await run(async ({ silent }) => {
    const [taskResult, documentResult] = await Promise.allSettled([
      fetchAllMyTasks({ silent }),
      documentApi.list({ page: 1, size: 1 }, { silent })
    ])
    if (taskResult.status !== 'fulfilled') throw taskResult.reason
    const documents = documentResult.status === 'fulfilled' ? documentResult.value : null
    const total = Array.isArray(documents)
      ? documents.length
      : Number(documents?.total ?? documents?.records?.length ?? documents?.documents?.length ?? 0)
    return {
      tasks: taskResult.value?.tasks || [],
      documentTotal: Number.isFinite(total) ? total : 0
    }
  })
  if (result.ok) await loadProgress()
  return result
}

onMounted(load)

async function onTodoAction(item) {
  if (item?.action !== 'publish' || !item.taskId) return
  try {
    await ElMessageBox.confirm(
      `发布后标注员会立即看到「${String(item.title).replace(/^发布任务：/, '')}」并开始标注。`,
      '发布任务',
      { type: 'warning', confirmButtonText: '确认发布', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await taskApi.publish(item.taskId)
    ElMessage.success('任务已发布')
    await load()
  } catch (e) {
    // 拦截器已提示失败原因，保留待办供重试
  }
}

function go(path) { router.push(path) }
</script>

<template>
  <div class="workbench">
    <LoadError v-if="loadError" :message="loadError" :retrying="loading" @retry="load" />
    <LoadError v-else-if="refreshWarning" variant="warning" :message="refreshWarning" :retrying="loading" retry-text="重新加载" @retry="load" />
    <template v-else>
      <WorkbenchStats :items="stats" />

      <div class="two-col stagger">
        <WorkbenchPanel
          title="待我处理"
          action-text="全部任务"
          action-to="/task/list"
          :more-text="todoMoreText"
          more-to="/task/list"
          :more-query="{ tab: 'todo' }"
          :loading="loading"
          :empty="todos.length === 0"
          empty-text="当前没有需要你处理的事项"
          empty-action-text="新建任务"
          empty-action-to="/task/list"
        >
          <WorkItemList :items="todos" @action="onTodoAction" />
        </WorkbenchPanel>

        <WorkbenchPanel
          title="进行中的任务"
          action-text="全部任务"
          action-to="/task/list"
          :action-query="{ tab: 'active' }"
          :more-text="activeMoreText"
          :loading="loading"
          :empty="activeRows.length === 0"
          empty-text="还没有进行中的任务"
          empty-action-text="新建任务"
          empty-action-to="/task/list"
        >
          <WorkItemList
            :items="activeRows.map((row) => ({
              key: row.id,
              title: row.name,
              meta: `${row.currentRoundLabel} · ${row.documentText} · ${row.deadline || '未设置截止时间'}${row.showCountdown ? ' · ' + row.remainingText : ''}`,
              tag: { text: row.statusLabel, type: row.statusTag },
              actionLabel: row.nextStep?.actionLabel || '查看进度',
              to: row.nextStep?.path || '/task/progress',
              query: row.nextStep?.query || { taskId: row.id }
            }))"
          />
        </WorkbenchPanel>
      </div>

      <WorkbenchPanel title="快捷操作">
        <div class="quick-actions">
          <el-button type="primary" @click="go('/task/list')">任务列表</el-button>
          <el-button @click="go('/task/documents')">上传文书（{{ data.documentTotal }} 份）</el-button>
          <el-button @click="go('/task/progress')">查看任务进度</el-button>
          <el-button @click="go('/export')">导出标注结果</el-button>
        </div>
      </WorkbenchPanel>
    </template>
  </div>
</template>

<style scoped>
.workbench { display: flex; flex-direction: column; gap: 14px; }
.two-col { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 14px; }
.quick-actions { display: flex; flex-wrap: wrap; gap: 10px; }
</style>
