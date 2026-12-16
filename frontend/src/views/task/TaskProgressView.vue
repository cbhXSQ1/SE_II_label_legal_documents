<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { taskApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { presentProgress, presentTasks, nextStepOf } from '@/utils/taskPresentation'
import { fetchAllMyTasks } from '@/utils/tasks'
import { TASK_STATUS } from '@/utils/dict'
import { describeLoadError } from '@/composables/useLoadState'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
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
const filteredTaskRows = computed(() => {
  const search = pickerKeyword.value.trim().toLowerCase()
  return taskRows.value.filter((row) => {
    if (pickerStatus.value !== 'ALL' && row.status !== pickerStatus.value) return false
    if (!search) return true
    return [row.name, row.documentText, row.currentRoundLabel, row.guide]
      .filter(Boolean).join(' ').toLowerCase().includes(search)
  })
})
const pagedTaskRows = computed(() => {
  const start = (pickerPage.value - 1) * PICKER_PAGE_SIZE
  return filteredTaskRows.value.slice(start, start + PICKER_PAGE_SIZE)
})
const pickerStatusOptions = computed(() => Object.entries(TASK_STATUS)
  .map(([value, label]) => ({ value, label })))
const stats = computed(() => presentProgress(progress.value))
const currentRoundText = computed(() => stats.value?.currentRoundLabel || '—')
// 只有当前轮所有标注员均已提交且本轮裁定未提交时，仲裁员才可进入裁定页。
const ARBITRATE_STATUSES = ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED']
const canArbitrate = computed(() => {
  if (!stats.value) return false
  if (auth.identity !== 'ARBITER') return false
  if (typeof stats.value.pendingArbitration === 'boolean') return stats.value.pendingArbitration
  // Mock/旧数据缺状态时保留入口，由裁定页自行校验。
  if (stats.value.status) return ARBITRATE_STATUSES.includes(stats.value.status)
  return true
})
const canFinalConfirm = computed(() => auth.identity === 'ARBITER'
  && stats.value?.status === 'STRUCTURED_PENDING'
  && stats.value?.roundSubmitted === true)
const statusText = computed(() => {
  const current = stats.value
  if (!current) return ''
  if (current.roundSubmitted && current.status === 'STRUCTURED_PENDING') return '标注已提交待确认'
  if (current.roundSubmitted && current.status === 'CUTTING_PENDING') return '切分已提交'
  return TASK_STATUS[current.status] || taskDetail.value?.status || current.status || ''
})
const progressDocuments = computed(() => stats.value?.documents || [])
const visibleAnnotators = computed(() => {
  const list = stats.value?.annotators || []
  // 标注员只看自己的提交状态，不看同侪名单和仲裁统计。
  return auth.identity === 'ANNOTATOR'
    ? list.filter((item) => item.id === auth.accountId)
    : list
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

// 进度页统一给“下一步”提示：不同角色看到的是自己该做的事。
const nextStep = computed(() => nextStepOf({
  id: taskId.value,
  status: progress.value?.status,
  workflow: progress.value?.workflow,
  documents: progressDocuments.value,
  currentRoundType: stats.value?.currentRoundType,
  currentRoundSequence: stats.value?.currentRoundSequence,
  annotatorsSubmitted: stats.value?.annotatorsSubmitted,
  roundSubmitted: stats.value?.roundSubmitted,
  pendingArbitration: stats.value?.pendingArbitration
}, auth.identity))

async function load() {
  loadError.value = ''
  progress.value = null
  arbitrateDocumentId.value = ''
  if (!taskId.value) {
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
    arbitrateDocumentId.value = progressDocuments.value[0]?.id || ''
  } catch (e) {
    progress.value = null
    taskDetail.value = null
    loadError.value = describeLoadError(e, '任务进度加载失败，请重试')
  } finally { loading.value = false }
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

// 任务管理者可以只读查看自己任务的图示审查，便于核对最终产物。
function toReview() {
  if (!taskId.value) return
  const documentId = progressDocuments.value[0]?.id || ''
  router.push({ path: '/arbiter/review', query: { taskId: taskId.value, ...(documentId ? { documentId } : {}) } })
}

function backToSelect() {
  router.push({ path: '/task/progress' })
}

onMounted(load)
watch(taskId, load)
</script>

<template>
  <div>
    <!-- 未选任务：先选 -->
    <el-card v-if="!taskId" shadow="never" v-loading="loading">
      <template #header><span class="title">选择任务查看进度</span></template>
      <div class="picker-toolbar">
        <el-input
          v-model="pickerKeyword"
          placeholder="搜索任务名称 / 文书 / 轮次"
          clearable
          style="width: 240px;"
          @input="pickerPage = 1"
        />
        <el-select v-model="pickerStatus" style="width: 150px;" @change="pickerPage = 1">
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
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" size="small">{{ row.statusLabel }}</el-tag>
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
          v-if="stats.status === 'WITHDRAWN'"
          class="mb"
          type="warning"
          :closable="false"
          show-icon
          title="任务已撤回，提交与裁定已停止；已提交的数据保留为历史。"
        />
        <el-card v-if="stats.status !== 'WITHDRAWN'" shadow="never" class="mb">
          <template #header>
            <div class="head">
              <div class="task-head">
                <span class="title">{{ taskDetail?.name || '任务进度' }}</span>
                <span v-if="taskDetail" class="task-meta">
                  {{ statusText }} · 指南 {{ taskDetail.guideVersion || '—' }} ·
                  仲裁员 {{ taskDetail.arbiter || '—' }} · 截止 {{ timeText(taskDetail.deadline) }}
                  <template v-if="remaining">（{{ remaining }}）</template>
                </span>
                <div v-if="taskDetail?.description" class="task-desc">{{ taskDetail.description }}</div>
              </div>
              <div class="round-box">
                <span class="round-label">当前轮次：{{ currentRoundText }}</span>
                <el-select
                  v-if="canArbitrate && progressDocuments.length > 1"
                  v-model="arbitrateDocumentId"
                  size="small"
                  style="width: 180px;"
                >
                  <el-option v-for="doc in progressDocuments" :key="doc.id" :label="doc.title" :value="doc.id" />
                </el-select>
                <el-button v-if="canArbitrate" type="primary" size="small" @click="toArbitrate">去裁定</el-button>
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
          v-if="nextStep && nextStep.text"
          class="mb next-step"
          type="info"
          :closable="false"
          show-icon
          :title="'下一步：' + nextStep.text"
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

        <el-card v-if="stats.status !== 'WITHDRAWN'" shadow="never">
          <template #header><span class="title">{{ auth.identity === 'ANNOTATOR' ? '我的提交情况' : '标注员提交情况' }}</span></template>
          <el-table :data="visibleAnnotators">
            <el-table-column prop="name" label="标注员" width="120" />
            <el-table-column prop="status" label="提交状态" width="120">
              <template #default="{ row }">
                <el-tag :type="row.status === '已提交' ? 'success' : 'info'" size="small">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="submittedAt" label="最近提交时间" min-width="160" />
          </el-table>
        </el-card>
      </template>
    </div>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.picker-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.picker-pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.task-head { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.task-meta { color: var(--muted); font-size: 12px; }
.task-desc { color: var(--faint); font-size: 12px; line-height: 1.5; max-width: 620px; }
.round-box { display: flex; align-items: center; gap: 10px; }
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
</style>
