<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { taskApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { presentProgress, presentTasks, nextStepOf } from '@/utils/taskPresentation'
import { fetchAllMyTasks } from '@/utils/tasks'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const taskId = computed(() => route.query.taskId || '')
const loading = ref(false)
const progress = ref(null)
const tasks = ref([])
const loadError = ref('')
const arbitrateDocumentId = ref('')

// 任务选择列表同样只消费 presenter，不再各页猜轮次/状态。
const taskRows = computed(() => presentTasks(tasks.value, { identity: auth.identity }))
const stats = computed(() => presentProgress(progress.value))
const currentRoundText = computed(() => stats.value?.currentRoundLabel || '—')
// 有未裁定冲突或处于待裁定轮次时，仲裁员可以直接进入裁定页。
const ARBITRATE_STATUSES = ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED']
const canArbitrate = computed(() => {
  if (!stats.value) return false
  if (auth.identity !== 'ARBITER') return false
  // 后端返回状态时严格判断；Mock/旧数据缺状态时保留入口，由裁定页自行校验。
  if (stats.value.status) return ARBITRATE_STATUSES.includes(stats.value.status)
  return true
})
const progressDocuments = computed(() => stats.value?.documents || [])

// 进度页统一给“下一步”提示：不同角色看到的是自己该做的事。
const nextStep = computed(() => nextStepOf({
  id: taskId.value,
  status: progress.value?.status,
  workflow: progress.value?.workflow,
  documents: progressDocuments.value,
  currentRoundType: stats.value?.currentRoundType,
  currentRoundSequence: stats.value?.currentRoundSequence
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
    progress.value = await taskApi.progress(taskId.value, { silent: true })
    arbitrateDocumentId.value = progressDocuments.value[0]?.id || ''
  } catch (e) {
    progress.value = null
    loadError.value = e?.message || '任务不存在或无权查看'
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
      <el-table :data="taskRows" empty-text="暂无任务">
        <el-table-column prop="name" label="任务名称" min-width="220" />
        <el-table-column prop="documentText" label="文书" min-width="180" />
        <el-table-column prop="guide" label="指南版本" width="100" />
        <el-table-column prop="deadline" label="截止时间" width="160" />
        <el-table-column label="当前轮次" width="120">
          <template #default="{ row }">{{ row.currentRoundLabel }}</template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" size="small">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" size="small" @click="pick(row)">打开</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 进度 -->
    <div v-else v-loading="loading">
      <el-card v-if="loadError" shadow="never">
        <el-empty :description="loadError" :image-size="80">
          <el-button type="primary" @click="backToSelect">返回选择任务</el-button>
        </el-empty>
      </el-card>

      <template v-else-if="stats">
        <el-card shadow="never" class="mb">
          <template #header>
            <div class="head">
              <span class="title">任务进度</span>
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
                <el-button v-if="auth.identity === 'TASK_MANAGER' && progressDocuments.length" size="small" @click="toReview">查看图示审查</el-button>
              </div>
            </div>
          </template>
          <div class="stat-row">
            <div class="stat"><div class="num">{{ stats.annotatorCount }}</div><div class="lbl">标注员人数</div></div>
            <div class="stat"><div class="num">{{ stats.documentCount }}</div><div class="lbl">文书数</div></div>
            <div class="stat"><div class="num">{{ stats.due }}</div><div class="lbl">应提交（文书×标注员）</div></div>
            <div class="stat"><div class="num green">{{ stats.submissionCount }}</div><div class="lbl">已提交（文书×标注员）</div></div>
            <div class="stat"><div class="num red">{{ stats.unsubmitted }}</div><div class="lbl">未提交</div></div>
            <div class="stat"><div class="num">{{ stats.confirmedDocumentCount }}</div><div class="lbl">已完成文书</div></div>
          </div>
          <div class="stat-row second">
            <div class="stat"><div class="num red">{{ stats.pendingConflicts }}</div><div class="lbl">未裁定冲突</div></div>
            <div class="stat"><div class="num">{{ stats.adjudicatedConflicts }}</div><div class="lbl">已裁定冲突</div></div>
          </div>
          <div class="unit-hint">统计单位：每篇文书的每位标注员各计一份，多文书不会重复计人</div>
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

        <el-card shadow="never">
          <template #header><span class="title">标注员提交情况</span></template>
          <el-table :data="stats.annotators">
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
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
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
