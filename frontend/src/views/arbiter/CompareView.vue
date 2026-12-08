<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, adjudicationApi } from '@/api'
import { percent } from '@/utils/format'
import { TASK_STATUS } from '@/utils/dict'
import { formatDiffValue } from '@/utils/diff'
import { actionableTasks, defaultRound, isActionableTask, matchesDocument, STRUCTURED_STATUSES } from '@/utils/tasks'

const route = useRoute()
const router = useRouter()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const needsPicker = computed(() => !taskId.value && !documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)

const pickerTasks = ref([])
const loading = ref(false)
const comparing = ref(false)
const round = ref('CUTTING')
const annotatorA = ref('')
const annotatorB = ref('')
const result = ref(null)
const resultContext = ref(null)
const annotators = ref([])
const taskInfo = ref(null)
const invalidMessage = ref('')
const compareError = ref('')

// 当前任务实际存在的轮次：切分任务只比对切分轮，进入结构化后只比对结构化轮。
const availableRounds = computed(() => {
  if (!taskInfo.value) return []
  return STRUCTURED_STATUSES.includes(taskInfo.value.status) ? ['STRUCTURED'] : ['CUTTING']
})

// 结果必须与当前任务/文书/轮次/标注员对完全匹配才展示，避免切换后残留上一次的结果。
const resultMatches = computed(() => {
  const ctx = resultContext.value
  return !!result.value && !!ctx &&
    ctx.taskId === taskId.value &&
    ctx.documentId === documentId.value &&
    ctx.round === round.value &&
    ctx.annotatorA === annotatorA.value &&
    ctx.annotatorB === annotatorB.value
})

let taskEpoch = 0
let compareSeq = 0

function invalidateResult() {
  // 让仍在途的比对请求失效，并清空旧结果。
  compareSeq++
  result.value = null
  resultContext.value = null
}

function invalid(message) {
  invalidMessage.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  annotators.value = []
  annotatorA.value = ''
  annotatorB.value = ''
  invalidateResult()
}

function goPicker() {
  router.push({ path: '/arbiter/compare' })
}

async function load() {
  invalidMessage.value = ''
  compareError.value = ''
  invalidateResult()
  annotators.value = []
  annotatorA.value = ''
  annotatorB.value = ''
  taskInfo.value = null

  if (needsPicker.value) {
    loading.value = true
    try { pickerTasks.value = actionableTasks((await taskApi.myTasks()).tasks) } catch (e) { pickerTasks.value = [] } finally { loading.value = false }
    return
  }
  if (hasPartialParams.value) {
    invalid('任务/文书不存在或缺少参数')
    return
  }

  const epoch = ++taskEpoch
  loading.value = true
  try {
    const { tasks } = await taskApi.myTasks()
    if (epoch !== taskEpoch) return
    const task = (tasks || []).find((x) => x.id === taskId.value)
    if (!task || !matchesDocument(task, documentId.value)) {
      invalid('任务/文书不存在或缺少参数')
      return
    }
    if (!isActionableTask(task)) {
      invalid('当前任务尚未进入可比对阶段')
      return
    }
    taskInfo.value = task
    const ids = task.annotatorIds || []
    const names = task.annotators || []
    annotators.value = ids.map((id, i) => ({ id, name: names[i] || id }))
    annotatorA.value = annotators.value[0]?.id || ''
    annotatorB.value = annotators.value[1]?.id || ''
    round.value = defaultRound(task.status)
    if (!availableRounds.value.includes(round.value)) {
      round.value = availableRounds.value[0] || 'CUTTING'
    }
  } catch (e) {
    if (epoch === taskEpoch) invalid(e?.message || '任务/文书不存在或缺少参数')
  } finally {
    if (epoch === taskEpoch) loading.value = false
  }
}

async function onCompare() {
  if (comparing.value) return
  if (invalidMessage.value) return
  if (!annotatorA.value || !annotatorB.value) {
    ElMessage.warning('请选择两个标注员')
    return
  }
  if (annotatorA.value === annotatorB.value) {
    ElMessage.warning('请选择两个不同的标注员')
    return
  }
  const seq = ++compareSeq
  const context = {
    taskId: taskId.value,
    documentId: documentId.value,
    round: round.value,
    annotatorA: annotatorA.value,
    annotatorB: annotatorB.value
  }
  comparing.value = true
  result.value = null
  resultContext.value = null
  try {
    const res = await adjudicationApi.compare({
      taskId: context.taskId,
      documentId: context.documentId,
      round: context.round,
      annotatorA: context.annotatorA,
      annotatorB: context.annotatorB
    })
    if (seq !== compareSeq) return
    result.value = res
    resultContext.value = context
  } catch (e) {
    if (seq !== compareSeq) return
    result.value = null
    resultContext.value = null
  } finally {
    if (seq === compareSeq) comparing.value = false
  }
}

function toDecide() {
  router.push({ path: '/arbiter/decide', query: { taskId: taskId.value, documentId: documentId.value } })
}

onMounted(load)
watch([taskId, documentId], load)
watch([round, annotatorA, annotatorB], invalidateResult)
</script>

<template>
  <el-card v-if="needsPicker" shadow="never" v-loading="loading">
    <template #header><span class="title">选择任务进行比对</span></template>
    <el-table :data="pickerTasks" empty-text="暂无可比对任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column prop="guide" label="指南版本" width="100" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">{{ TASK_STATUS[row.status] || row.status }}</template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="router.push({ path: '/arbiter/compare', query: { taskId: row.id, documentId: row.documentId } })">比对</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="invalidMessage" shadow="never">
    <el-result icon="warning" title="无法进行比对" :sub-title="invalidMessage">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header><span class="title">查看并比对多人标注结果</span></template>
      <div class="pair">
        <el-radio-group v-model="round" size="small">
          <el-radio-button value="CUTTING" :disabled="!availableRounds.includes('CUTTING')">切分轮</el-radio-button>
          <el-radio-button value="STRUCTURED" :disabled="!availableRounds.includes('STRUCTURED')">结构化轮</el-radio-button>
        </el-radio-group>
        <el-select v-model="annotatorA" style="width: 160px;">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <span class="vs">对</span>
        <el-select v-model="annotatorB" style="width: 160px;">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <el-button type="primary" :loading="comparing" @click="onCompare">比对</el-button>
        <el-button type="success" :disabled="!resultMatches" @click="toDecide">进入裁定冲突</el-button>
      </div>
      <div v-if="resultMatches" class="summary">
        <span>一致度 <b>{{ percent(result.agreement) }}</b></span>
        <span class="sep">差异度 <b class="red">{{ percent(result.difference) }}</b></span>
        <span class="sep">差异项 <b>{{ (result.items || []).length }}</b> 条</span>
      </div>
    </el-card>

    <el-card v-if="resultMatches" shadow="never">
      <template #header><span class="title">差异明细（{{ result.versionA }} vs {{ result.versionB }}）</span></template>
      <el-table :data="result.items || []">
        <el-table-column prop="type" label="差异类型" width="110" />
        <el-table-column prop="object" label="差异对象" width="90" />
        <el-table-column label="甲的值" min-width="180">
          <template #default="{ row }">
            <el-tooltip :content="String(row.valueA ?? '')" placement="top">
              <span>{{ formatDiffValue(row.valueA) }}</span>
            </el-tooltip>
            <div v-if="row.detailA" class="diff-detail">{{ row.detailA }}</div>
          </template>
        </el-table-column>
        <el-table-column label="乙的值" min-width="180">
          <template #default="{ row }">
            <el-tooltip :content="String(row.valueB ?? '')" placement="top">
              <span>{{ formatDiffValue(row.valueB) }}</span>
            </el-tooltip>
            <div v-if="row.detailB" class="diff-detail">{{ row.detailB }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="判定说明" min-width="220" />
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 14px; }
.pair { display: flex; align-items: center; gap: 10px; }
.vs { color: #909399; }
.summary { margin-top: 12px; color: #606266; }
.summary b { font-size: 18px; }
.summary .sep { margin-left: 20px; }
.red { color: #f56c6c; }
.diff-detail { color: #909399; font-size: 12px; line-height: 1.6; margin-top: 2px; word-break: break-all; }
</style>
