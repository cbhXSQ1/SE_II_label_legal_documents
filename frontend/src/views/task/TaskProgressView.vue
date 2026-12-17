<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { taskApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { useAiStore } from '@/store/ai'
import {
  MY_SUBMISSION,
  documentsOf,
  nextStepOf,
  normalizeSubmissionStatus,
  presentProgress,
  presentTask,
  presentTasks
} from '@/utils/taskPresentation'
import { fetchAllMyTasks } from '@/utils/tasks'
import { TASK_PHASE } from '@/utils/dict'
import { PROGRESS_PRESETS } from '@/utils/workbenchFilters'
import { describeLoadError } from '@/composables/useLoadState'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const ai = useAiStore()
const taskId = computed(() => route.query.taskId || '')
const loading = ref(false)
const progress = ref(null)
const taskDetail = ref(null)
const tasks = ref([])
const loadError = ref('')
const arbitrateDocumentId = ref('')

// 任务选择列表同样只消费 presenter，不再各页猜轮次/状态。
const taskRows = computed(() => presentTasks(tasks.value, { identity: auth.identity }))
const pickerKeyword = ref('')
const pickerStatus = ref('ALL')
const pickerPage = ref(1)
const PICKER_PAGE_SIZE = 20
const pickerPresetKey = computed(() => String(route.query.preset || '').trim())
const pickerPreset = computed(() => PROGRESS_PRESETS[pickerPresetKey.value] || null)
const filteredTaskRows = computed(() => {
  const search = pickerKeyword.value.trim().toLowerCase()
  return taskRows.value.filter((row) => {
    if (pickerPreset.value && !pickerPreset.value.match(row)) return false
    if (pickerStatus.value !== 'ALL' && row.phase !== pickerStatus.value) return false
    if (!search) return true
    return [row.name, row.documentText, row.currentRoundLabel, row.guide]
      .filter(Boolean).join(' ').toLowerCase().includes(search)
  })
})

function clearPickerPreset() {
  const query = { ...route.query }
  delete query.preset
  router.replace({ path: '/task/progress', query })
}

watch(pickerPresetKey, () => {
  pickerKeyword.value = ''
  pickerStatus.value = 'ALL'
  pickerPage.value = 1
})
const pagedTaskRows = computed(() => {
  const start = (pickerPage.value - 1) * PICKER_PAGE_SIZE
  return filteredTaskRows.value.slice(start, start + PICKER_PAGE_SIZE)
})
const pickerStatusOptions = computed(() => Object.entries(TASK_PHASE)
  .map(([value, meta]) => ({ value, label: meta.label })))
const stats = computed(() => presentProgress(progress.value))
const currentRoundText = computed(() => stats.value?.currentRoundLabel || '—')
const progressDocuments = computed(() => {
  if (stats.value?.documents?.length) return stats.value.documents
  return documentsOf(taskDetail.value)
})

function annotatorRowPresentation(row) {
  if (!row) return null
  const reason = row.returnReason || row.myReturnReason || row.returnReasonText || ''
  let status = normalizeSubmissionStatus(row.submissionStatus ?? row.status)
  if (reason && (status === MY_SUBMISSION.NOT_SUBMITTED || status === MY_SUBMISSION.NO_ROUND)) {
    status = MY_SUBMISSION.RETURNED
  }
  const displayLabel = status === MY_SUBMISSION.SUBMITTED
    ? '已提交'
    : (status === MY_SUBMISSION.RETURNED
        ? '已退回'
        : (status === MY_SUBMISSION.NOT_SUBMITTED ? '未提交' : (row.status || '—')))
  const displayTag = status === MY_SUBMISSION.SUBMITTED
    ? 'success'
    : (status === MY_SUBMISSION.RETURNED ? 'danger' : 'info')
  return {
    ...row,
    displayStatus: status,
    displayLabel,
    displayTag,
    displayReason: reason
  }
}

const myProgressInfo = computed(() => {
  if (auth.identity !== 'ANNOTATOR') return null
  const p = progress.value || {}
  if (p.mySubmissionStatus != null || p.myReturnReason) {
    let status = normalizeSubmissionStatus(p.mySubmissionStatus)
    const reason = p.myReturnReason || ''
    if (reason && (status === MY_SUBMISSION.NOT_SUBMITTED || status === MY_SUBMISSION.NO_ROUND)) {
      status = MY_SUBMISSION.RETURNED
    }
    return { status, reason }
  }
  const list = p.annotators || []
  const self = list.find((item) => item.id === auth.accountId || item.accountId === auth.accountId)
  const view = annotatorRowPresentation(self)
  if (!view) return { status: MY_SUBMISSION.NO_ROUND, reason: '' }
  return { status: view.displayStatus, reason: view.displayReason }
})

// 合并进度与详情（详情提供 workflow/name），统一交给 presenter 推导 phase/flags。
const mergedTask = computed(() => {
  if (!progress.value && !taskDetail.value) return null
  const p = progress.value || {}
  const d = taskDetail.value || {}
  const documents = stats.value?.documents?.length ? stats.value.documents : documentsOf(d)
  const pickFlag = (key) => {
    if (typeof p[key] === 'boolean') return p[key]
    if (typeof d[key] === 'boolean') return d[key]
    return undefined
  }
  return {
    id: taskId.value || d.id || '',
    name: d.name || '',
    status: p.status || d.status || '',
    workflow: d.workflow || p.workflow,
    documents,
    documentId: d.documentId || documents[0]?.id || '',
    phase: p.phase || d.phase || '',
    phaseLabel: p.phaseLabel || d.phaseLabel || '',
    reopened: pickFlag('reopened'),
    returned: pickFlag('returned'),
    annotatorsSubmitted: pickFlag('annotatorsSubmitted'),
    roundSubmitted: pickFlag('roundSubmitted'),
    pendingArbitration: pickFlag('pendingArbitration'),
    pendingDiagramReview: pickFlag('pendingDiagramReview'),
    pendingFinalConfirm: pickFlag('pendingFinalConfirm'),
    currentRoundType: p.currentRoundType || d.currentRoundType || '',
    currentRoundSequence: p.currentRoundSequence ?? d.currentRoundSequence ?? null,
    currentRoundId: p.currentRoundId || d.currentRoundId || '',
    mySubmissionStatus: myProgressInfo.value?.status,
    myReturnReason: myProgressInfo.value?.reason || '',
    deadline: d.deadline || d.due || ''
  }
})
const phaseView = computed(() => (mergedTask.value
  ? presentTask(mergedTask.value, { identity: auth.identity })
  : null))
const phaseLabelText = computed(() => phaseView.value?.phaseLabel || phaseView.value?.statusLabel || '—')
const nextStep = computed(() => (mergedTask.value ? nextStepOf(mergedTask.value, auth.identity) : null))
const todoTitle = computed(() => {
  if (!nextStep.value?.text) return ''
  return `当前阶段：${phaseLabelText.value} · ${nextStep.value.text}`
})
const isWithdrawn = computed(() => phaseView.value?.phase === 'WITHDRAWN'
  || stats.value?.status === 'WITHDRAWN'
  || taskDetail.value?.status === 'WITHDRAWN')

// 只有后端标记当前轮全员已提交且本轮裁定未提交时，仲裁员才可进入裁定页。
const canArbitrate = computed(() => {
  if (!stats.value || !phaseView.value) return false
  if (auth.identity !== 'ARBITER' || isWithdrawn.value) return false
  return phaseView.value.pendingArbitration === true
})
const canReview = computed(() => auth.identity === 'ARBITER'
  && !isWithdrawn.value
  && phaseView.value?.pendingDiagramReview === true)
const canFinalConfirm = computed(() => auth.identity === 'ARBITER'
  && !isWithdrawn.value
  && phaseView.value?.pendingFinalConfirm === true)
const showDocumentSelector = computed(() => (canArbitrate.value || canReview.value || canFinalConfirm.value)
  && progressDocuments.value.length > 1)

const visibleAnnotators = computed(() => {
  const list = stats.value?.annotators || []
  // 标注员只看自己的提交状态，不看同侪名单和仲裁统计。
  const picked = auth.identity === 'ANNOTATOR'
    ? list.filter((item) => item.id === auth.accountId || item.accountId === auth.accountId)
    : list
  return picked.map(annotatorRowPresentation).filter(Boolean)
})
const returnedAlertTitle = computed(() => {
  const reason = myProgressInfo.value?.reason
  return reason
    ? `你的提交已被退回修改，请按退回原因修改后重新提交：${reason}`
    : '你的提交已被退回修改，请按退回原因修改后重新提交'
})

function timeText(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}
const remaining = computed(() => {
  const raw = taskDetail.value?.deadline
  if (!raw) return ''
  const at = new Date(String(raw).replace(' ', 'T')).getTime()
  if (Number.isNaN(at)) return ''
  const diff = at - Date.now()
  const minutes = Math.floor(Math.abs(diff) / 60000)
  const days = Math.floor(minutes / 1440)
  const hours = Math.floor((minutes % 1440) / 60)
  const span = days > 0 ? `${days} 天 ${hours} 小时` : `${hours} 小时 ${minutes % 60} 分`
  return diff >= 0 ? `剩余 ${span}` : `已逾期 ${span}`
})

async function load() {
  loadError.value = ''
  progress.value = null
  taskDetail.value = null
  arbitrateDocumentId.value = ''
  if (!taskId.value) {
    await ai.resetToSite()
    if (auth.identity === 'ANNOTATOR') {
      const presetMap = {
        'annotator-todo': 'todo',
        'annotator-submitted': 'submitted',
        'annotator-confirmed': 'confirmed',
        'annotator-overdue': 'overdue'
      }
      const rawTab = String(route.query.tab || '').trim()
      const mapped = presetMap[String(route.query.preset || '').trim()] || rawTab
      const tab = ['todo', 'submitted', 'confirmed', 'overdue', 'all'].includes(mapped) ? mapped : 'todo'
      router.replace({ path: '/annotate', query: { tab } })
      return
    }
    loading.value = true
    try { tasks.value = (await fetchAllMyTasks()).tasks || [] } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
    return
  }
  loading.value = true
  try {
    const [progressData, detailData] = await Promise.all([
      taskApi.progress(taskId.value, { silent: true }),
      taskApi.detail(taskId.value, { silent: true }).catch(() => null)
    ])
    progress.value = progressData
    taskDetail.value = detailData
    ai.setScope('TASK', taskId.value, detailData?.name || progressData?.taskName || progressData?.name || '')
    const docs = progressData?.documents?.length ? progressData.documents : documentsOf(detailData)
    arbitrateDocumentId.value = docs[0]?.id || ''
  } catch (e) {
    progress.value = null
    taskDetail.value = null
    loadError.value = describeLoadError(e, '任务进度加载失败，请重试')
  } finally {
    loading.value = false
  }
}

function pick(row) {
  router.push({ path: '/task/progress', query: { taskId: row.id } })
}

function toArbitrate() {
  if (!taskId.value) return
  if (!arbitrateDocumentId.value) {
    // 缺少文书信息时进入裁定选择页，由裁定页选择任务与文书
    router.push({ path: '/arbiter/decide' })
    return
  }
  router.push({ path: '/arbiter/decide', query: { taskId: taskId.value, documentId: arbitrateDocumentId.value } })
}

function toFinal() {
  if (!taskId.value) return
  router.push({
    path: '/arbiter/final',
    query: { taskId: taskId.value, ...(arbitrateDocumentId.value ? { documentId: arbitrateDocumentId.value } : {}) }
  })
}

// 图示审查入口：仲裁员待审查任务与任务管理者只读查看共用
function toReview() {
  if (!taskId.value) return
  const documentId = arbitrateDocumentId.value || progressDocuments.value[0]?.id || ''
  router.push({ path: '/arbiter/review', query: { taskId: taskId.value, ...(documentId ? { documentId } : {}) } })
}

function backToSelect() {
  router.push({ path: '/task/progress' })
}

onMounted(load)
onBeforeUnmount(() => {
  ai.resetToSite()
})
watch(taskId, load)
</script>

<template>
  <div>
    <!-- 未选任务：先选 -->
    <el-card v-if="!taskId" shadow="never" v-loading="loading">
      <template #header>
        <div class="picker-head">
          <span class="title">{{ pickerPreset ? pickerPreset.label : '选择任务查看进度' }}</span>
          <span v-if="pickerPreset" class="preset-hint">已按工作台入口筛选 · 共 {{ filteredTaskRows.length }} 条</span>
          <el-button v-if="pickerPreset" link type="primary" size="small" @click="clearPickerPreset">清除筛选</el-button>
        </div>
      </template>
      <div class="picker-toolbar">
        <el-input
          v-model="pickerKeyword"
          placeholder="搜索任务名称 / 文书 / 轮次"
          clearable
          style="width: 240px;"
          @input="pickerPage = 1"
        />
        <el-select v-model="pickerStatus" style="width: 160px;" @change="pickerPage = 1">
          <el-option label="全部状态" value="ALL" />
          <el-option v-for="item in pickerStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-button @click="load">刷新</el-button>
      </div>
      <el-table :data="pagedTaskRows" empty-text="暂无任务">
        <el-table-column prop="name" label="任务名称" min-width="180" />
        <el-table-column prop="documentText" label="文书" min-width="150" />
        <el-table-column prop="guide" label="指南版本" width="90" />
        <el-table-column prop="deadline" label="截止时间" width="140" />
        <el-table-column label="当前轮次" width="100">
          <template #default="{ row }">{{ row.currentRoundLabel }}</template>
        </el-table-column>
        <el-table-column label="状态" width="180" class-name="col-phase-status">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" size="small" class="phase-status-tag">{{ row.phaseLabel || row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" size="small" @click="pick(row)">打开</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="filteredTaskRows.length > PICKER_PAGE_SIZE" class="picker-pager">
        <el-pagination
          v-model:current-page="pickerPage"
          background
          layout="prev, pager, next, total"
          :page-size="PICKER_PAGE_SIZE"
          :total="filteredTaskRows.length"
        />
      </div>
    </el-card>

    <!-- 进度 -->
    <div v-else v-loading="loading">
      <el-card v-if="loadError" shadow="never">
        <el-empty :description="loadError" :image-size="80">
          <el-button type="primary" @click="load">重试</el-button>
          <el-button @click="backToSelect">返回选择任务</el-button>
        </el-empty>
      </el-card>

      <template v-else-if="stats">
        <el-alert
          v-if="isWithdrawn"
          class="mb"
          type="warning"
          :closable="false"
          show-icon
          title="任务已撤回，提交与裁定已停止；当前为只读状态，已提交的数据保留为历史。"
        />
        <el-alert
          v-if="!isWithdrawn && auth.identity === 'ANNOTATOR' && myProgressInfo?.status === MY_SUBMISSION.RETURNED"
          class="mb"
          type="warning"
          :closable="false"
          show-icon
          :title="returnedAlertTitle"
        />
        <el-card v-if="!isWithdrawn" shadow="never" class="mb">
          <template #header>
            <div class="head">
              <div class="task-head">
                <div class="title-line">
                  <span class="title">{{ taskDetail?.name || '任务进度' }}</span>
                  <el-tag v-if="phaseView" :type="phaseView.statusTag" size="small" effect="light" class="phase-tag">
                    {{ phaseLabelText }}
                  </el-tag>
                </div>
                <span v-if="taskDetail" class="task-meta">
                  阶段 {{ phaseView?.stageLabel || '—' }} · 指南 {{ taskDetail.guideVersion || '—' }} ·
                  仲裁员 {{ taskDetail.arbiter || '—' }} · 截止 {{ timeText(taskDetail.deadline) }}
                  <template v-if="remaining">（{{ remaining }}）</template>
                </span>
                <div v-if="taskDetail?.description" class="task-desc">{{ taskDetail.description }}</div>
              </div>
              <div class="round-box">
                <span class="round-label">当前轮次：{{ currentRoundText }}</span>
                <el-select
                  v-if="showDocumentSelector"
                  v-model="arbitrateDocumentId"
                  size="small"
                  style="width: 180px;"
                >
                  <el-option v-for="doc in progressDocuments" :key="doc.id" :label="doc.title" :value="doc.id" />
                </el-select>
                <el-button v-if="canArbitrate" type="primary" size="small" @click="toArbitrate">去裁定</el-button>
                <el-button v-if="canReview" type="primary" size="small" @click="toReview">去图示审查</el-button>
                <el-button v-if="canFinalConfirm" type="primary" size="small" @click="toFinal">去最终确认</el-button>
                <el-button v-if="auth.identity === 'TASK_MANAGER' && progressDocuments.length" size="small" @click="toReview">查看图示审查</el-button>
              </div>
            </div>
          </template>
          <div v-if="auth.identity !== 'ANNOTATOR'" class="stat-row">
            <div class="stat"><div class="num">{{ stats.annotatorCount }}</div><div class="lbl">标注员人数</div></div>
            <div class="stat"><div class="num">{{ stats.documentCount }}</div><div class="lbl">文书数</div></div>
            <div class="stat"><div class="num">{{ stats.due }}</div><div class="lbl">应提交（文书×标注员）</div></div>
            <div class="stat"><div class="num green">{{ stats.submissionCount }}</div><div class="lbl">已提交（文书×标注员）</div></div>
            <div class="stat"><div class="num red">{{ stats.unsubmitted }}</div><div class="lbl">未提交</div></div>
            <div class="stat"><div class="num">{{ stats.confirmedDocumentCount }}</div><div class="lbl">本轮全员已提交文书</div></div>
          </div>
          <div v-if="auth.identity !== 'ANNOTATOR'" class="stat-row second">
            <div class="stat"><div class="num red">{{ stats.pendingConflicts }}</div><div class="lbl">未裁定冲突</div></div>
            <div class="stat"><div class="num">{{ stats.adjudicatedConflicts }}</div><div class="lbl">已裁定冲突</div></div>
          </div>
          <div v-if="auth.identity !== 'ANNOTATOR'" class="unit-hint">统计单位：每篇文书的每位标注员各计一份，多文书不会重复计人</div>
        </el-card>

        <el-alert
          v-if="!isWithdrawn && nextStep && nextStep.text"
          class="mb next-step"
          type="info"
          :closable="false"
          show-icon
          :title="todoTitle"
        >
          <template v-if="nextStep.path" #default>
            <el-button link type="primary" size="small" @click="router.push({ path: nextStep.path, query: nextStep.query || {} })">
              {{ nextStep.actionLabel }}
            </el-button>
          </template>
        </el-alert>

        <el-card shadow="never" class="mb">
          <template #header><span class="title">文书</span></template>
          <div v-if="stats.documents.length" class="doc-list">
            <div v-for="doc in stats.documents" :key="doc.id" class="doc-item">
              <span>{{ doc.title }}</span>
              <span v-if="doc.caseNo" class="doc-case">（{{ doc.caseNo }}）</span>
            </div>
          </div>
          <span v-else>—</span>
        </el-card>

        <el-card v-if="!isWithdrawn" shadow="never">
          <template #header><span class="title">{{ auth.identity === 'ANNOTATOR' ? '我的提交情况' : '标注员提交情况' }}</span></template>
          <el-table :data="visibleAnnotators" :empty-text="auth.identity === 'ANNOTATOR' ? '暂无我的提交记录' : '暂无标注员提交记录'">
            <el-table-column prop="name" label="标注员" width="120" />
            <el-table-column label="提交状态" width="120">
              <template #default="{ row }">
                <el-tag :type="row.displayTag" size="small">{{ row.displayLabel }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="最近提交时间" min-width="160">
              <template #default="{ row }">{{ row.submittedAt || '—' }}</template>
            </el-table-column>
            <el-table-column label="退回原因" min-width="200">
              <template #default="{ row }">
                <span v-if="row.displayReason" class="return-reason">{{ row.displayReason }}</span>
                <span v-else-if="row.displayStatus === MY_SUBMISSION.RETURNED" class="return-reason muted">已退回，等待重新提交</span>
                <span v-else>—</span>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </template>
    </div>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.title-line { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.phase-tag { font-weight: 500; }
.picker-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.preset-hint { color: var(--faint); font-size: 12px; }
.picker-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.picker-pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.task-head { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.task-meta { color: var(--muted); font-size: 12px; }
.task-desc { color: var(--faint); font-size: 12px; line-height: 1.5; max-width: 620px; }
.round-box { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.round-label { color: var(--muted); font-size: 13px; }
.mb { margin-bottom: 14px; }
.stat-row { display: flex; gap: 24px; flex-wrap: wrap; }
.stat-row.second { margin-top: 16px; }
.stat { text-align: center; min-width: 90px; }
.num { font-size: 28px; font-weight: 700; }
.num.green { color: #67c23a; }
.num.red { color: #f56c6c; }
.lbl { color: var(--faint); font-size: 12px; }
.unit-hint { margin-top: 12px; color: var(--faint); font-size: 12px; }
.doc-list { display: flex; flex-direction: column; gap: 4px; }
.doc-case { color: var(--faint); }
.return-reason { color: #b88230; word-break: break-word; }
.return-reason.muted { color: var(--faint); }
:deep(.col-phase-status .cell) { white-space: nowrap; }
.phase-status-tag { white-space: nowrap; }
</style>
