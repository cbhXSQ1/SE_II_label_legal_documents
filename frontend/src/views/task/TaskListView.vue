<script setup>
import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { taskApi, documentApi, userApi, guideApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { presentTask, presentTasks } from '@/utils/taskPresentation'
import { fetchAllMyTasks } from '@/utils/tasks'
import { TASK_PHASE } from '@/utils/dict'
import {
  isManagerActiveRow,
  isManagerConfirmedRow,
  isManagerTodoRow,
  isWithdrawnRow
} from '@/utils/workbenchFilters'
import {
  WORKFLOW_TEMPLATES,
  DEFAULT_WORKFLOW_TEMPLATE,
  templateDescription,
  buildWorkflow,
  normalizeWorkflow,
  workflowLabel,
  arbitrationLabel,
  minAnnotators
} from '@/utils/workflow'

const route = useRoute()
const router = useRouter()
// 响应式列布局：桌面全列；≤1320 隐藏文书列；≤1200 隐藏人员列；≤900 隐藏截止时间列；
// ≤760 进入移动端精简布局。保证 1024 等窄桌面下操作列无需横向滚动即可见。
const viewportWidth = ref(window.innerWidth)
const narrow = computed(() => viewportWidth.value <= 760)
const showDocument = computed(() => viewportWidth.value > 1320)
const showPeople = computed(() => viewportWidth.value > 1200)
const showDeadline = computed(() => viewportWidth.value > 900)
function syncViewport() { viewportWidth.value = window.innerWidth }
onMounted(() => window.addEventListener('resize', syncViewport))
onUnmounted(() => window.removeEventListener('resize', syncViewport))
const {
  loading,
  data,
  error: loadError,
  warning: refreshWarning,
  run,
  reloadAfter
} = useLoadState({ tasks: [], total: 0 })
// 模板沿用 tasks/total；加载失败时保留上一次成功的数据
const tasks = computed(() => data.value.tasks)
const keyword = ref('')
const initialPhase = String(route.query.phase || '').trim().toUpperCase()
const statusFilter = ref(initialPhase && TASK_PHASE[initialPhase] ? initialPhase : 'ALL')
const TASK_TAB_DEFS = [
  { key: 'all', label: '全部任务', match: () => true },
  { key: 'todo', label: '待办', match: isManagerTodoRow },
  { key: 'draft', label: '待发布', match: (row) => row?.status === 'DRAFT' },
  { key: 'active', label: '进行中', match: isManagerActiveRow },
  { key: 'confirmed', label: '已确认', match: isManagerConfirmedRow },
  { key: 'withdrawn', label: '已撤回', match: isWithdrawnRow }
]
const TASK_TAB_ALIASES = {
  'manager-todo': 'todo',
  'manager-draft': 'draft',
  'manager-active': 'active',
  'manager-confirmed': 'confirmed',
  'manager-withdrawn': 'withdrawn'
}
function resolveTaskTab(value) {
  const raw = String(value || '').trim()
  const mapped = TASK_TAB_ALIASES[raw] || raw
  return TASK_TAB_DEFS.some((tab) => tab.key === mapped) ? mapped : 'all'
}
const taskTab = computed(() => resolveTaskTab(route.query.tab || route.query.preset))
const page = ref(1)
const size = ref(10)

function setTaskTab(key) {
  if (key === taskTab.value) return
  const query = { ...route.query }
  delete query.preset
  delete query.phase
  if (key !== 'all') query.tab = key
  else delete query.tab
  router.replace({ path: '/task/list', query })
}
function clearTaskTab() {
  const query = { ...route.query }
  delete query.tab
  delete query.preset
  delete query.phase
  router.replace({ path: '/task/list', query })
}

// 列表行统一由 presenter 输出：状态、阶段、当前轮次、我的提交、允许动作、倒计时。
const allRows = computed(() => presentTasks(tasks.value, { identity: 'TASK_MANAGER' }))
const taskTabCounts = computed(() => Object.fromEntries(TASK_TAB_DEFS.map((tab) => [
  tab.key,
  allRows.value.filter((row) => tab.match(row)).length
])))
const taskTabs = computed(() => TASK_TAB_DEFS.map((tab) => ({
  ...tab,
  count: taskTabCounts.value[tab.key] || 0
})))
const rows = computed(() => {
  const search = keyword.value.trim().toLowerCase()
  const activeDef = TASK_TAB_DEFS.find((tab) => tab.key === taskTab.value) || TASK_TAB_DEFS[0]
  return allRows.value.filter((row) => {
    if (!activeDef.match(row)) return false
    if (statusFilter.value !== 'ALL' && row.phase !== statusFilter.value) return false
    if (!search) return true
    return [row.name, row.description, row.documentText, row.currentRoundLabel, row.phaseLabel]
      .filter(Boolean).join(' ').toLowerCase().includes(search)
  })
})
const total = computed(() => rows.value.length)
const pagedRows = computed(() => {
  const start = (page.value - 1) * size.value
  return rows.value.slice(start, start + size.value)
})
const statusOptions = computed(() => Object.entries(TASK_PHASE)
  .map(([value, meta]) => ({ value, label: meta.label })))
const detailProgress = ref(null)

const createVisible = ref(false)
const createForm = reactive({
  name: '', description: '', deadline: '', guideVersion: '', documentId: '',
  annotatorIds: [], arbiterId: '', finalReviewerId: '', draft: false,
  workflowTemplate: DEFAULT_WORKFLOW_TEMPLATE, arbitrationRequired: true
})
// 仲裁开关决定最少标注员数量，创建/修改时都按同一规则校验
const createMinAnnotators = computed(() => (createForm.arbitrationRequired ? 2 : 1))
const guides = ref([])
const documents = ref([])
const annotators = ref([])
const arbiters = ref([])
const creating = ref(false)

const editVisible = ref(false)
const editForm = reactive({ id: '', name: '', description: '', deadline: '', annotatorIds: [], arbiterId: '', finalReviewerId: '', arbiterReason: '' })
const editOriginalDeadline = ref('')
const editOriginalStatus = ref('')
const editHint = ref('')
const editTemplate = ref(DEFAULT_WORKFLOW_TEMPLATE)
const editArbitrationRequired = ref(true)
const editStoredWorkflow = ref(normalizeWorkflow(null))
// 草稿可改流程模板，其余状态沿用原流程（与后端能力保持一致）
const editWorkflow = computed(() => (editOriginalStatus.value === 'DRAFT'
  ? buildWorkflow(editTemplate.value, editArbitrationRequired.value)
  : editStoredWorkflow.value))
const editCanChangeWorkflow = computed(() => editOriginalStatus.value === 'DRAFT')
const editing = ref(false)
const editMinAnnotators = computed(() => minAnnotators(editWorkflow.value))

const detailVisible = ref(false)
const detailLoading = ref(false)
const taskDetail = ref(null)
const detailView = computed(() => taskDetail.value
  ? presentTask(taskDetail.value, { identity: 'TASK_MANAGER' }) : null)

// 重开本轮：可指定只轮转某篇文书
const reopenVisible = ref(false)
const reopenForm = reactive({ id: '', name: '', documentId: '', reason: '' })
const reopenDocuments = ref([])
const reopening = ref(false)

function isPastDeadline(value) {
  if (!value) return false
  const ts = new Date(String(value).replace(' ', 'T')).getTime()
  return !Number.isNaN(ts) && ts <= Date.now()
}

let handledRouteTaskId = ''

// 支持通知/深链 /task/list?taskId=...：加载完成后自动打开匹配任务详情，无匹配则忽略。
function tryOpenTaskFromRoute() {
  const id = route.query.taskId ? String(route.query.taskId) : ''
  if (!id) {
    handledRouteTaskId = ''
    return
  }
  if (handledRouteTaskId === id) return
  const matched = allRows.value.find((row) => row.id === id)
  if (!matched) return
  handledRouteTaskId = id
  openTaskDetail(matched)
}

async function load() {
  const result = await run(async ({ silent }) => {
    const result = await fetchAllMyTasks({ silent })
    return { tasks: result.tasks || [], total: result.total || 0 }
  })
  if (result?.ok) tryOpenTaskFromRoute()
  return result
}

function onSearch() {
  page.value = 1
  load()
}

function onResetSearch() {
  keyword.value = ''
  statusFilter.value = 'ALL'
  page.value = 1
  if (taskTab.value !== 'all' || route.query.phase || route.query.tab || route.query.preset) {
    clearTaskTab()
  }
}

watch(
  () => [route.query.tab, route.query.preset, route.query.phase],
  ([tab, preset, phase]) => {
    const nextPhase = String(phase || '').trim().toUpperCase()
    statusFilter.value = nextPhase && TASK_PHASE[nextPhase] ? nextPhase : 'ALL'
    keyword.value = ''
    page.value = 1
  }
)

async function loadPeople() {
  if (!annotators.value.length) annotators.value = (await userApi.list({ identity: 'ANNOTATOR' })).users || []
  if (!arbiters.value.length) arbiters.value = (await userApi.list({ identity: 'ARBITER' })).users || []
}

async function openCreate() {
  const [g, d, a, b] = await Promise.all([
    guideApi.list(),
    documentApi.list(),
    userApi.list({ identity: 'ANNOTATOR' }),
    userApi.list({ identity: 'ARBITER' })
  ])
  guides.value = g.versions || []
  documents.value = d.records || []
  annotators.value = a.users || []
  arbiters.value = b.users || []
  Object.assign(createForm, {
    name: '', description: '', deadline: '',
    guideVersion: '',
    documentId: '', annotatorIds: [], arbiterId: '', finalReviewerId: '', draft: false,
    workflowTemplate: DEFAULT_WORKFLOW_TEMPLATE, arbitrationRequired: true
  })
  createVisible.value = true
}

// 最终审查人默认同仲裁员：未单独指定或原本跟随旧仲裁员时，随仲裁员变更自动跟随。
function onCreateArbiterChange(value) {
  const previous = createForm.arbiterId
  createForm.arbiterId = value
  if (value && (!createForm.finalReviewerId || createForm.finalReviewerId === previous)) {
    createForm.finalReviewerId = value
  }
}

function onEditArbiterChange(value) {
  const previous = editForm.arbiterId
  editForm.arbiterId = value
  if (value && (!editForm.finalReviewerId || editForm.finalReviewerId === previous)) {
    editForm.finalReviewerId = value
  }
}

async function onCreate() {
  if (creating.value) return
  const min = createMinAnnotators.value
  if (!createForm.name || !createForm.guideVersion || !createForm.documentId || createForm.annotatorIds.length < min || !createForm.arbiterId) {
    ElMessage.warning(`请填写任务名称，并选择指南版本、至少一份文书、至少 ${min} 名标注员和一名仲裁员`)
    return
  }
  if (!createForm.finalReviewerId) {
    ElMessage.warning('请选择最终审查人')
    return
  }
  if (!createForm.deadline) {
    ElMessage.warning('请选择截止时间')
    return
  }
  if (isPastDeadline(createForm.deadline)) {
    ElMessage.warning('截止时间不能早于当前时间')
    return
  }
  creating.value = true
  try {
    const { workflowTemplate, arbitrationRequired, ...rest } = createForm
    await taskApi.create({
      ...rest,
      finalReviewerId: createForm.finalReviewerId || createForm.arbiterId,
      workflow: buildWorkflow(workflowTemplate, arbitrationRequired)
    })
    ElMessage.success(createForm.draft ? '草稿已保存' : '任务已发布')
    createVisible.value = false
    page.value = 1
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { creating.value = false }
}

async function onPublish(row) {
  try {
    await reloadAfter(() => taskApi.publish(row.id))
    ElMessage.success('已发布')
  } catch (e) { /* 拦截器已提示 */ }
}

// 重新发布：旧提交只读保留，系统会开启新一轮，历史提交不会阻塞新标注员。
async function onRepublish(row) {
  try {
    await ElMessageBox.confirm(
      `确认重新发布「${row.name}」？将开启新一轮，旧提交仅作只读历史保留，新轮从空白提交开始。`,
      '重新发布',
      { type: 'warning', confirmButtonText: '重新发布', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  try {
    await reloadAfter(() => taskApi.publish(row.id))
    ElMessage.success('已重新发布并开启新一轮')
  } catch (e) { /* 拦截器已提示 */ }
}

async function onWithdraw(row) {
  try { await ElMessageBox.confirm('确认撤回该任务？当前轮将暂停，已提交的标注结果保留为只读历史。', '撤回任务', { type: 'warning' }) } catch (e) { return }
  try {
    await reloadAfter(() => taskApi.withdraw(row.id, { reason: '手动撤回' }))
    ElMessage.success('已撤回')
  } catch (e) { /* 拦截器已提示 */ }
}

// 仅草稿或已撤回任务允许删除；已发布任务请使用撤回/重开，保留历史数据
async function onDelete(row) {
  const isDraft = row.status === 'DRAFT'
  try {
    await ElMessageBox.confirm(
      `确认删除${isDraft ? '草稿' : '已撤回任务'}「${row.name}」？删除后不可恢复。`,
      isDraft ? '删除草稿' : '删除任务',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  try {
    await taskApi.remove(row.id)
    ElMessage.success(isDraft ? '草稿已删除' : '任务已删除')
    if (tasks.value.length === 1 && page.value > 1) page.value -= 1
    load()
  } catch (e) { /* 拦截器已提示 */ }
}

function toProgress(row) {
  router.push({ path: '/task/progress', query: { taskId: row.id } })
}
function openReview(row) {
  if (!row) return
  const documentId = row.documents?.[0]?.id || row.raw?.documentId || ''
  router.push({ path: '/arbiter/review', query: { taskId: row.id, ...(documentId ? { documentId } : {}) } })
}

// 修改任务：优先使用详情返回的 annotatorIds 回填，避免同名学生/改名导致按姓名反查失败
async function openEdit(row) {
  try {
    const [d] = await Promise.all([taskApi.detail(row.id), loadPeople()])
    const names = d.annotators || []
    const ids = Array.isArray(d.annotatorIds) ? d.annotatorIds : null
    let annotatorIds = []
    let unmatched = []
    if (ids) {
      annotatorIds = ids.filter((id) => annotators.value.some((u) => u.id === id))
      unmatched = ids
        .map((id, index) => (annotators.value.some((u) => u.id === id) ? '' : (names[index] || id)))
        .filter(Boolean)
    } else {
      // 旧后端只返回姓名时的兼容回退
      annotatorIds = names
        .map((name) => annotators.value.find((u) => u.name === name))
        .filter(Boolean)
        .map((u) => u.id)
      unmatched = names.filter((name) => !annotators.value.some((u) => u.name === name))
    }
    const arbiter = d.arbiterId
      ? arbiters.value.find((u) => u.id === d.arbiterId)
      : arbiters.value.find((u) => u.name === d.arbiter)
    // 最终审查人回填：优先 finalReviewerId，其次默认跟随仲裁员，再按姓名匹配
    const finalReviewer = (d.finalReviewerId && arbiters.value.find((u) => u.id === d.finalReviewerId))
      || (d.arbiterId && arbiters.value.find((u) => u.id === d.arbiterId))
      || (d.finalReviewer && arbiters.value.find((u) => u.name === d.finalReviewer))
      || arbiter
    Object.assign(editForm, {
      id: row.id,
      name: d.name || '',
      description: d.description || '',
      deadline: d.deadline || '',
      annotatorIds,
      arbiterId: arbiter ? arbiter.id : '',
      finalReviewerId: finalReviewer ? finalReviewer.id : '',
      arbiterReason: ''
    })
    editOriginalDeadline.value = d.deadline || ''
    editOriginalStatus.value = d.status || row.status || ''
    const wf = normalizeWorkflow(d.workflow)
    editStoredWorkflow.value = wf
    editTemplate.value = wf.template
    editArbitrationRequired.value = wf.arbitrationRequired
    editHint.value = unmatched.length
      ? `以下标注员账号当前不可用：${unmatched.join('、')}，请重新选择`
      : ''
    editVisible.value = true
  } catch (e) { /* 拦截器已提示 */ }
}

async function onEdit() {
  if (editing.value) return
  if (!editForm.name || !editForm.name.trim()) {
    ElMessage.warning('请填写任务名称')
    return
  }
  if (editForm.annotatorIds.length < editMinAnnotators.value) {
    ElMessage.warning(`当前流程需至少 ${editMinAnnotators.value} 名标注员`)
    return
  }
  if (!editForm.arbiterId) {
    ElMessage.warning('请选择一名仲裁员')
    return
  }
  if (!editForm.finalReviewerId) {
    ElMessage.warning('请选择最终审查人')
    return
  }
  if (editForm.deadline && editForm.deadline !== editOriginalDeadline.value && isPastDeadline(editForm.deadline)) {
    ElMessage.warning('截止时间不能早于当前时间')
    return
  }
  editing.value = true
  try {
    const payload = {
      name: editForm.name.trim(),
      description: editForm.description,
      annotatorIds: editForm.annotatorIds,
      arbiterId: editForm.arbiterId,
      finalReviewerId: editForm.finalReviewerId || editForm.arbiterId
    }
    if (editForm.deadline && editForm.deadline !== editOriginalDeadline.value) payload.deadline = editForm.deadline
    if (editForm.arbiterReason) payload.arbiterReason = editForm.arbiterReason
    // 草稿态允许调整流程模板；其他状态不传 workflow，后端沿用原流程
    if (editCanChangeWorkflow.value) payload.workflow = buildWorkflow(editTemplate.value, editArbitrationRequired.value)
    await taskApi.update(editForm.id, payload)
    ElMessage.success('任务已修改')
    editVisible.value = false
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { editing.value = false }
}

// 撤回任务在 allowedActions 中包含“查看撤回原因”，这里提供对应入口
async function onViewWithdrawReason(row) {
  try {
    const d = await taskApi.detail(row.id)
    await ElMessageBox.alert(d.withdrawReason || '未填写撤回原因', '撤回原因', {
      confirmButtonText: '知道了'
    })
  } catch (e) { /* 拦截器已提示 */ }
}

async function onReopen(row) {
  reopenForm.id = row.id
  reopenForm.name = row.name
  reopenForm.reason = ''
  reopenDocuments.value = row.documents || []
  reopenForm.documentId = reopenDocuments.value[0]?.id || ''
  reopenVisible.value = true
}

async function confirmReopen() {
  if (reopening.value) return
  reopening.value = true
  try {
    const payload = { reason: reopenForm.reason || undefined }
    if (reopenForm.documentId) payload.documentId = reopenForm.documentId
    await taskApi.reopen(reopenForm.id, payload)
    ElMessage.success('已重开本轮，可开始新一轮标注')
    reopenVisible.value = false
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { reopening.value = false }
}

// 详情展示最终审查人：优先后端下发的姓名，其次按 finalReviewerId 匹配，缺省回退仲裁员
function finalReviewerNameOf(task) {
  if (!task) return '—'
  if (task.finalReviewer) return task.finalReviewer
  const reviewerId = task.finalReviewerId || task.arbiterId
  if (reviewerId) {
    const hit = arbiters.value.find((u) => u.id === reviewerId)
    if (hit) return hit.name
  }
  return task.arbiter || '—'
}

// 列表人员列：仅在最终审查人与仲裁员不同时额外展示
function hasDistinctFinalReviewer(row) {
  const raw = row?.raw || {}
  if (!raw.finalReviewer) return false
  if (raw.finalReviewerId && raw.arbiterId) {
    return String(raw.finalReviewerId) !== String(raw.arbiterId)
  }
  return raw.finalReviewer !== raw.arbiter
}

async function openTaskDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  taskDetail.value = null
  detailProgress.value = null
  try {
    const [detail, progress] = await Promise.all([
      taskApi.detail(row.id),
      taskApi.progress(row.id, { silent: true }).catch(() => null)
    ])
    taskDetail.value = detail
    detailProgress.value = progress
  } catch (e) {
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

watch(() => route.query.taskId, (id) => {
  if (!id) {
    handledRouteTaskId = ''
    return
  }
  if (!loading.value) tryOpenTaskFromRoute()
})

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">全部任务</span>
        <el-button type="primary" @click="openCreate">新建任务</el-button>
      </div>
    </template>
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="按任务名称/说明搜索"
        clearable
        style="width: 240px;"
        @keyup.enter="onSearch"
        @clear="onSearch"
      />
      <el-select v-model="statusFilter" style="width: 180px;" @change="page = 1">
        <el-option label="全部状态" value="ALL" />
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-button type="primary" @click="onSearch">查询</el-button>
      <el-button @click="onResetSearch">重置</el-button>
    </div>
    <div class="picker-tabs" role="tablist" aria-label="任务筛选">
      <button
        v-for="tab in taskTabs"
        :key="tab.key"
        type="button"
        role="tab"
        class="picker-tab"
        :class="{ active: taskTab === tab.key }"
        :aria-selected="taskTab === tab.key"
        @click="setTaskTab(tab.key)"
      >
        {{ tab.label }}
        <span class="picker-tab-count">{{ tab.count }}</span>
      </button>
    </div>
    <div class="mobile-hint">窄屏下可左右滑动表格查看完整内容；更多操作在“更多”菜单中</div>
    <LoadError
      v-if="loadError"
      :message="loadError"
      :retrying="loading"
      @retry="load"
    />
    <LoadError
      v-else-if="refreshWarning"
      variant="warning"
      :message="refreshWarning"
      :retrying="loading"
      retry-text="重新加载"
      @retry="load"
    />
    <el-table v-if="!loadError" :data="pagedRows" empty-text="暂无任务" style="width: 100%;">
      <el-table-column label="任务名称" :min-width="narrow ? 118 : 200">
        <template #default="{ row }">
          <div class="task-name">{{ row.name }}</div>
          <div class="task-sub">
            {{ row.stageLabel }} · 指南 {{ row.guide || '—' }}
            <template v-if="narrow"> · {{ row.documentText }}</template>
          </div>
          <div v-if="narrow" class="mobile-status">
            <el-tag :type="row.statusTag" size="small">{{ row.phaseLabel || row.statusLabel }}</el-tag>
            <span>{{ row.currentRoundLabel }}</span>
          </div>
          <div class="config-tags">
            <el-tag size="small" effect="plain">{{ row.workflow ? workflowLabel(row.workflow) : '—' }}</el-tag>
            <el-tag size="small" :type="row.workflow?.arbitrationRequired ? 'warning' : 'info'" effect="plain">
              {{ row.workflow?.arbitrationRequired ? '需仲裁' : '免仲裁' }}
            </el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column v-if="showDocument" label="文书" min-width="150" class-name="col-document" label-class-name="col-document">
        <template #default="{ row }">
          <el-tooltip v-if="row.documentText.length > 18" :content="row.documentText" placement="top">
            <span class="ellipsis">{{ row.documentText }}</span>
          </el-tooltip>
          <span v-else>{{ row.documentText }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="showDeadline" prop="deadline" label="截止时间" width="170" class-name="col-deadline" label-class-name="col-deadline">
        <template #default="{ row }">
          <span class="deadline-text" :title="row.deadline || ''">{{ row.deadline || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="showPeople" label="人员" min-width="120" class-name="col-people" label-class-name="col-people">
        <template #default="{ row }">
          <div class="people-line"><span>标注</span>{{ (row.raw.annotators || []).join('、') || '—' }}</div>
          <div class="people-line"><span>仲裁</span>{{ row.raw.arbiter || '—' }}</div>
          <div v-if="hasDistinctFinalReviewer(row)" class="people-line"><span>审查</span>{{ row.raw.finalReviewer }}</div>
        </template>
      </el-table-column>
      <el-table-column v-if="!narrow" label="状态" width="140">
        <template #default="{ row }">
          <el-tag :type="row.statusTag" size="small">{{ row.phaseLabel || row.statusLabel }}</el-tag>
          <div class="status-sub">{{ row.currentRoundLabel }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" :width="narrow ? 96 : 170">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button v-if="row.hasAction('publish')" type="primary" size="small" @click="onPublish(row)">发布</el-button>
            <el-button v-else-if="row.hasAction('republish')" type="primary" size="small" @click="onRepublish(row)">重新发布</el-button>
            <el-button v-else size="small" plain @click="row.nextStep?.path ? router.push({ path: row.nextStep.path, query: row.nextStep.query || {} }) : toProgress(row)">
              {{ row.nextStep?.actionLabel || '查看进度' }}
            </el-button>
            <el-dropdown trigger="click">
              <el-button size="small">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item @click="openTaskDetail(row)">任务详情</el-dropdown-item>
                  <el-dropdown-item @click="toProgress(row)">查看进度</el-dropdown-item>
                  <el-dropdown-item v-if="row.status === 'CONFIRMED'" @click="openReview(row)">查看图示审查</el-dropdown-item>
                  <el-dropdown-item v-if="row.hasAction('edit')" @click="openEdit(row)">修改任务</el-dropdown-item>
                  <el-dropdown-item v-if="row.hasAction('reopen')" @click="onReopen(row)">重开本轮</el-dropdown-item>
                  <el-dropdown-item v-if="row.hasAction('withdraw')" @click="onWithdraw(row)">撤回任务</el-dropdown-item>
                  <el-dropdown-item v-if="row.hasAction('withdrawReason')" @click="onViewWithdrawReason(row)">查看撤回原因</el-dropdown-item>
                  <el-dropdown-item v-if="row.hasAction('export')" @click="router.push('/export')">导出数据</el-dropdown-item>
                  <el-dropdown-item v-if="row.hasAction('delete')" divided @click="onDelete(row)">
                    {{ row.status === 'DRAFT' ? '删除草稿' : '删除任务' }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="!loadError" class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @size-change="onSearch"
      />
    </div>
  </el-card>

  <el-dialog v-model="createVisible" title="新建任务" width="min(620px, 94vw)" top="4vh">
    <el-form label-width="100px" @submit.prevent>
      <el-form-item label="任务名称" required><el-input v-model="createForm.name" /></el-form-item>
      <el-form-item label="任务说明"><el-input v-model="createForm.description" type="textarea" /></el-form-item>
      <el-form-item label="流程模板" required>
        <el-radio-group v-model="createForm.workflowTemplate" class="workflow-radio">
          <el-radio v-for="t in WORKFLOW_TEMPLATES" :key="t.value" :value="t.value">{{ t.label }}</el-radio>
        </el-radio-group>
        <div class="form-hint">{{ templateDescription(createForm.workflowTemplate) }}</div>
        <el-alert
          v-if="createForm.workflowTemplate === 'DIRECT_STRUCTURED'"
          type="info"
          :closable="false"
          show-icon
          title="发布后直接从标注开始"
          class="form-alert"
        />
      </el-form-item>
      <el-form-item label="需要仲裁">
        <el-switch
          v-model="createForm.arbitrationRequired"
          active-text="需要仲裁"
          inactive-text="免仲裁"
          inline-prompt
        />
        <div class="form-hint">
          {{ createForm.arbitrationRequired ? '需仲裁：至少 2 名标注员参与比对与裁定' : '免仲裁：至少 1 名标注员，无需冲突裁定' }}
        </div>
      </el-form-item>
      <el-form-item label="截止时间" required>
        <el-date-picker v-model="createForm.deadline" type="datetime" placeholder="选择截止时间" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%;" />
      </el-form-item>
      <el-form-item label="指南版本" required>
        <el-select v-model="createForm.guideVersion" style="width: 100%;">
          <el-option v-for="g in guides" :key="g.version" :label="g.version + '（' + g.scope + '）'" :value="g.version" />
        </el-select>
      </el-form-item>
      <el-form-item label="文书" required>
        <el-select
          v-model="createForm.documentId"
          filterable
          style="width: 100%;"
          placeholder="选择一份文书"
        >
          <el-option v-for="d in documents" :key="d.id" :label="d.title" :value="d.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="标注员" required>
        <el-select v-model="createForm.annotatorIds" multiple collapse-tags style="width: 100%;" :placeholder="`至少选择 ${createMinAnnotators} 名标注员`">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <div class="form-hint">当前流程至少需要 {{ createMinAnnotators }} 名标注员（已选 {{ createForm.annotatorIds.length }} 名）</div>
      </el-form-item>
      <el-form-item label="仲裁员" required>
        <el-select
          :model-value="createForm.arbiterId"
          style="width: 100%;"
          placeholder="选择一名仲裁员"
          @change="onCreateArbiterChange"
        >
          <el-option v-for="a in arbiters" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="最终审查人" required>
        <el-select
          v-model="createForm.finalReviewerId"
          style="width: 100%;"
          placeholder="选择负责图示审查与最终确认的审查人"
        >
          <el-option v-for="a in arbiters" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <div class="form-hint">负责图示审查与最终确认；默认同仲裁员</div>
      </el-form-item>
      <el-form-item label="保存为草稿"><el-switch v-model="createForm.draft" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createVisible = false">取消</el-button>
      <el-button type="primary" :loading="creating" :disabled="creating" @click="onCreate">
        {{ createForm.draft ? '保存草稿' : '创建并发布' }}
      </el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="editVisible" title="修改任务" width="min(620px, 94vw)" top="4vh">
    <el-form label-width="110px" @submit.prevent>
      <el-form-item label="任务名称" required>
        <el-input v-model="editForm.name" placeholder="任务名称" />
      </el-form-item>
      <el-form-item label="任务说明">
        <el-input v-model="editForm.description" type="textarea" :rows="3" placeholder="任务说明" />
      </el-form-item>
      <el-form-item label="流程">
        <template v-if="editCanChangeWorkflow">
          <el-radio-group v-model="editTemplate" class="workflow-radio">
            <el-radio v-for="t in WORKFLOW_TEMPLATES" :key="t.value" :value="t.value">{{ t.label }}</el-radio>
          </el-radio-group>
          <div class="form-hint">{{ templateDescription(editTemplate) }}</div>
          <el-switch
            v-model="editArbitrationRequired"
            active-text="需要仲裁"
            inactive-text="免仲裁"
            inline-prompt
            style="margin-top: 6px;"
          />
          <div class="form-hint">
            {{ editArbitrationRequired ? '需仲裁：至少 2 名标注员参与比对与裁定' : '免仲裁：至少 1 名标注员，无需冲突裁定' }}
            ；草稿可调整流程模板，发布后不可修改
          </div>
        </template>
        <template v-else>
          <div class="workflow-cell">
            <el-tag size="small" effect="plain">{{ workflowLabel(editWorkflow) }}</el-tag>
            <el-tag size="small" :type="editWorkflow.arbitrationRequired ? 'warning' : 'info'" effect="plain">
              {{ arbitrationLabel(editWorkflow) }}
            </el-tag>
          </div>
          <div class="form-hint">仅草稿可调整流程模板；任务发布后如需调整请新建任务</div>
        </template>
      </el-form-item>
      <el-form-item label="截止时间">
        <el-date-picker v-model="editForm.deadline" type="datetime" placeholder="选择截止时间" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%;" />
      </el-form-item>
      <el-form-item label="标注员">
        <el-select v-model="editForm.annotatorIds" multiple collapse-tags style="width: 100%;" :placeholder="`当前流程至少需要 ${editMinAnnotators} 名标注员`">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <div v-if="editHint" class="form-hint">{{ editHint }}</div>
      </el-form-item>
      <el-form-item label="仲裁员">
        <el-select
          :model-value="editForm.arbiterId"
          style="width: 100%;"
          placeholder="选择一名仲裁员"
          @change="onEditArbiterChange"
        >
          <el-option v-for="a in arbiters" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="最终审查人" required>
        <el-select
          v-model="editForm.finalReviewerId"
          style="width: 100%;"
          placeholder="选择负责图示审查与最终确认的审查人"
        >
          <el-option v-for="a in arbiters" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <div class="form-hint">负责图示审查与最终确认；默认同仲裁员</div>
      </el-form-item>
      <el-form-item label="更换仲裁员原因">
        <el-input v-model="editForm.arbiterReason" placeholder="可选，更换仲裁员时建议填写" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="editVisible = false">取消</el-button>
      <el-button type="primary" :loading="editing" :disabled="editing" @click="onEdit">保存修改</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="reopenVisible" title="重开本轮" width="min(520px, 94vw)">
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      title="重开会关闭所选文书的当前轮并开启新一轮。已提交标注、裁定与最终版本保留为只读历史，需重新完成本轮流程后才能再次确认。"
      class="form-alert"
    />
    <el-form label-width="90px" class="reopen-form" @submit.prevent>
      <el-form-item label="任务">{{ reopenForm.name }}</el-form-item>
      <el-form-item label="文书" required>
        <el-select v-if="reopenDocuments.length > 1" v-model="reopenForm.documentId" style="width: 100%;">
          <el-option v-for="doc in reopenDocuments" :key="doc.id" :label="doc.title" :value="doc.id" />
        </el-select>
        <span v-else>{{ reopenDocuments[0]?.title || '—' }}</span>
        <div class="form-hint">只轮转所选文书，其他文书的当前轮不受影响</div>
      </el-form-item>
      <el-form-item label="重开原因">
        <el-input v-model="reopenForm.reason" placeholder="重开原因（可选）" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="reopenVisible = false">取消</el-button>
      <el-button type="warning" :loading="reopening" :disabled="reopening" @click="confirmReopen">确认重开</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="detailVisible" title="任务详情" width="min(680px, 94vw)" v-loading="detailLoading">
    <el-descriptions v-if="detailView" :column="2" border>
      <el-descriptions-item label="任务名称" :span="2">{{ detailView.name }}</el-descriptions-item>
      <el-descriptions-item label="任务说明" :span="2">{{ detailView.raw.description || '—' }}</el-descriptions-item>
      <el-descriptions-item label="指南版本">{{ detailView.guide || '—' }}</el-descriptions-item>
      <el-descriptions-item label="流程">
        <div class="workflow-cell">
          <el-tag size="small" effect="plain">{{ workflowLabel(detailView.workflow) }}</el-tag>
          <el-tag size="small" :type="detailView.workflow.arbitrationRequired ? 'warning' : 'info'" effect="plain">
            {{ arbitrationLabel(detailView.workflow) }}
          </el-tag>
        </div>
      </el-descriptions-item>
      <el-descriptions-item label="截止时间">{{ detailView.deadline || '—' }}</el-descriptions-item>
      <el-descriptions-item label="当前轮次">{{ detailView.currentRoundLabel }}</el-descriptions-item>
      <el-descriptions-item label="阶段">{{ detailView.stageLabel }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag :type="detailView.statusTag" size="small">{{ detailView.statusLabel }}</el-tag>
      </el-descriptions-item>
      <template v-if="detailProgress">
        <el-descriptions-item label="提交进度">{{ detailProgress.submissionCount }} / {{ detailProgress.due }}</el-descriptions-item>
        <el-descriptions-item label="未裁定冲突">{{ detailProgress.pendingConflicts }}</el-descriptions-item>
        <el-descriptions-item label="最终版本">
          {{ detailProgress.status === 'CONFIRMED' ? '已生成' : '未生成' }}
        </el-descriptions-item>
      </template>
      <el-descriptions-item label="标注员" :span="2">{{ (detailView.raw.annotators || []).join('、') || '—' }}</el-descriptions-item>
      <el-descriptions-item label="仲裁员">{{ detailView.raw.arbiter || '—' }}</el-descriptions-item>
      <el-descriptions-item label="最终审查人">{{ finalReviewerNameOf(detailView.raw) }}</el-descriptions-item>
      <el-descriptions-item label="创建人">{{ detailView.raw.publisher || '—' }}</el-descriptions-item>
      <el-descriptions-item label="发布时间">{{ detailView.raw.publishedAt || '—' }}</el-descriptions-item>
      <el-descriptions-item label="文书" :span="2">
        <div v-if="detailView.documents.length" class="doc-list">
          <div v-for="doc in detailView.documents" :key="doc.id" class="doc-item">
            <span>{{ doc.title }}</span>
            <span v-if="doc.caseNo" class="doc-case">（{{ doc.caseNo }}）</span>
          </div>
        </div>
        <span v-else>—</span>
      </el-descriptions-item>
      <el-descriptions-item v-if="detailView.status === 'WITHDRAWN'" label="撤回原因" :span="2">
        {{ detailView.raw.withdrawReason || '—' }}
      </el-descriptions-item>
    </el-descriptions>
    <template #footer>
      <el-button @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: center; }
.title { font-weight: 600; }
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.mobile-hint { display: none; margin-bottom: 8px; color: var(--faint); font-size: 12px; }
.form-hint { color: #e6a23c; font-size: 12px; line-height: 1.4; margin-top: 4px; }
.task-name { font-weight: 600; color: var(--ink); font-size: 14px; }
.task-sub { margin-top: 2px; font-size: 11.5px; color: var(--faint); }
:deep(.col-deadline .cell) { white-space: nowrap; }
.config-guide { font-family: var(--font-display); font-size: 14px; color: var(--ink-2); }
.config-tags { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 5px; }
.people-line { font-size: 12.5px; color: var(--muted); line-height: 1.7; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.people-line span { display: inline-block; width: 30px; color: var(--faint); font-size: 11px; }
.status-sub { margin-top: 4px; font-size: 11.5px; color: var(--faint); }
.row-actions { display: flex; align-items: center; gap: 4px; }
.row-actions :deep(.el-button + .el-button) { margin-left: 0; }
.workflow-cell { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
.workflow-radio { display: flex; flex-wrap: wrap; gap: 4px 16px; }
.form-alert { margin-top: 8px; }
.reopen-form { margin-top: 14px; }
.ellipsis { display: inline-block; max-width: 170px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.doc-list { display: flex; flex-direction: column; gap: 4px; }
.doc-case { color: var(--faint); }
@media (max-width: 600px) {
  .toolbar { flex-wrap: wrap; }
  .pager { justify-content: center; }
}
@media (max-width: 760px) {
  .config-tags { display: none; }
}
.picker-tabs { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.picker-tab { display: inline-flex; align-items: center; gap: 6px; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 8px; padding: 6px 12px; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.picker-tab:hover { color: var(--ink); border-color: var(--line-strong); }
.picker-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.picker-tab-count { display: inline-flex; align-items: center; justify-content: center; min-width: 20px; height: 18px; padding: 0 5px; border-radius: 9px; background: rgba(0, 0, 0, .07); font-size: 11px; font-weight: 600; }
.picker-tab.active .picker-tab-count { background: rgba(255, 255, 255, .2); }
.mobile-status { display: flex; align-items: center; gap: 6px; margin: 4px 0; color: var(--faint); font-size: 12px; }
@media (max-width: 760px) {
  .mobile-hint { display: block; }
  .task-sub { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
  .mobile-status { flex-wrap: wrap; }
  .row-actions { flex-direction: column; align-items: stretch; gap: 4px; }
  .row-actions :deep(.el-button) { width: 100%; margin: 0; padding-left: 2px; padding-right: 2px; }
  .row-actions :deep(.el-dropdown) { width: 100%; }
}
</style>
