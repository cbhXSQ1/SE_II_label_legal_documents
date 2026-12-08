<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, adjudicationApi } from '@/api'
import { percent } from '@/utils/format'
import { TASK_STATUS } from '@/utils/dict'
import { diffIds, formatDiffValue } from '@/utils/diff'
import ConflictContextDialog from '@/components/ConflictContextDialog.vue'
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
const selectedAnnotators = ref([])
const compareResults = ref([])
const activeKey = ref('')
const contextVisible = ref(false)
const contextRow = ref(null)
const annotators = ref([])
const taskInfo = ref(null)
const invalidMessage = ref('')
const compareError = ref('')

const activeResult = computed(() => compareResults.value.find((item) => item.key === activeKey.value)
  || compareResults.value[0] || null)

// 当前任务实际存在的轮次：切分任务只比对切分轮，进入结构化后只比对结构化轮。
const availableRounds = computed(() => {
  if (!taskInfo.value) return []
  return STRUCTURED_STATUSES.includes(taskInfo.value.status) ? ['STRUCTURED'] : ['CUTTING']
})

let taskEpoch = 0
let compareSeq = 0

function invalidateResult() {
  // 让仍在途的比对请求失效，并清空旧结果。
  compareSeq++
  compareResults.value = []
  activeKey.value = ''
}

function invalid(message) {
  invalidMessage.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  annotators.value = []
  selectedAnnotators.value = []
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
  selectedAnnotators.value = []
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
    selectedAnnotators.value = [...ids]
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

function nameOf(id) {
  return annotators.value.find((item) => item.id === id)?.name || id
}

function pairsOf(ids) {
  const pairs = []
  for (let i = 0; i < ids.length; i++) {
    for (let j = i + 1; j < ids.length; j++) {
      pairs.push([ids[i], ids[j]])
    }
  }
  return pairs
}

async function onCompare() {
  if (comparing.value) return
  if (invalidMessage.value) return
  const ids = [...selectedAnnotators.value]
  if (ids.length < 2) {
    ElMessage.warning('请至少选择两个标注员')
    return
  }
  const pairs = pairsOf(ids)
  const seq = ++compareSeq
  comparing.value = true
  compareResults.value = []
  activeKey.value = ''
  compareError.value = ''
  try {
    const responses = await Promise.all(pairs.map(([annotatorA, annotatorB]) =>
      adjudicationApi.compare({
        taskId: taskId.value,
        documentId: documentId.value,
        round: round.value,
        annotatorA,
        annotatorB
      })
    ))
    if (seq !== compareSeq) return
    compareResults.value = pairs.map(([annotatorA, annotatorB], index) => ({
      ...responses[index],
      key: annotatorA + '|' + annotatorB,
      annotatorA,
      annotatorB,
      nameA: responses[index]?.nameA || nameOf(annotatorA),
      nameB: responses[index]?.nameB || nameOf(annotatorB)
    }))
    activeKey.value = compareResults.value[0]?.key || ''
  } catch (e) {
    if (seq !== compareSeq) return
    compareResults.value = []
    compareError.value = e?.message || '比对失败，请稍后重试'
  } finally {
    if (seq === compareSeq) comparing.value = false
  }
}

function toDecide() {
  if (!activeResult.value || selectedAnnotators.value.length !== 2) return
  router.push({
    path: '/arbiter/decide',
    query: {
      taskId: taskId.value,
      documentId: documentId.value,
      annotatorA: activeResult.value.annotatorA,
      annotatorB: activeResult.value.annotatorB
    }
  })
}

function annotatorName(index) {
  if (index === 0 && activeResult.value?.nameA) return activeResult.value.nameA
  if (index === 1 && activeResult.value?.nameB) return activeResult.value.nameB
  const names = taskInfo.value?.annotators || []
  return names[index] || (index === 0 ? '标注员一' : '标注员二')
}

function openContext(row) {
  contextRow.value = row
  contextVisible.value = true
}

onMounted(load)
watch([taskId, documentId], load)
watch([round, () => selectedAnnotators.value.join(',')], invalidateResult)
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
        <el-select v-model="selectedAnnotators" multiple collapse-tags placeholder="选择标注员（至少两人）" style="width: 280px;">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <el-button type="primary" :loading="comparing" :disabled="selectedAnnotators.length < 2" @click="onCompare">比对</el-button>
        <el-button type="success" :disabled="compareResults.length !== 1 || selectedAnnotators.length !== 2" @click="toDecide">进入裁定冲突</el-button>
      </div>
      <el-alert v-if="compareError" class="compare-error" type="error" :closable="false" show-icon :title="compareError" />
      <div v-if="compareResults.length" class="summary">
        <span>比对组合：</span>
        <el-tag
          v-for="item in compareResults"
          :key="item.key"
          class="pair-tag"
          :type="item.key === activeResult?.key ? 'primary' : 'info'"
          @click="activeKey = item.key"
        >
          {{ item.nameA }} vs {{ item.nameB }} · 一致度 {{ percent(item.agreement) }}
        </el-tag>
      </div>
    </el-card>

    <el-card v-if="activeResult" shadow="never">
      <template #header>
        <div class="head">
          <span class="title">差异明细（{{ annotatorName(0) }} vs {{ annotatorName(1) }}）</span>
          <span class="summary-inline">
            一致度 <b>{{ percent(activeResult.agreement) }}</b>
            <span class="sep">差异度 <b class="red">{{ percent(activeResult.difference) }}</b></span>
            <span class="sep">差异项 <b>{{ (activeResult.items || []).length }}</b> 条</span>
          </span>
        </div>
      </template>
      <el-table :data="activeResult.items || []">
        <el-table-column prop="type" label="差异类型" width="110" />
        <el-table-column prop="object" label="差异对象" width="90" />
        <el-table-column :label="annotatorName(0) + ' 的值'" min-width="180">
          <template #default="{ row }">
            <el-tooltip :content="String(row.valueA ?? '')" placement="top">
              <span>{{ formatDiffValue(row.valueA) }}</span>
            </el-tooltip>
            <div v-if="row.detailA" class="diff-detail">{{ row.detailA }}</div>
          </template>
        </el-table-column>
        <el-table-column :label="annotatorName(1) + ' 的值'" min-width="180">
          <template #default="{ row }">
            <el-tooltip :content="String(row.valueB ?? '')" placement="top">
              <span>{{ formatDiffValue(row.valueB) }}</span>
            </el-tooltip>
            <div v-if="row.detailB" class="diff-detail">{{ row.detailB }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="判定说明" min-width="220" />
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openContext(row)">原文</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>

  <ConflictContextDialog
    v-model="contextVisible"
    :document-text="activeResult?.documentText || ''"
    :segments-a="activeResult?.segmentsA || []"
    :segments-b="activeResult?.segmentsB || []"
    :name-a="annotatorName(0)"
    :name-b="annotatorName(1)"
    :highlight-a="diffIds(contextRow && contextRow.valueA)"
    :highlight-b="diffIds(contextRow && contextRow.valueB)"
    :row="contextRow"
  />
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 14px; }
.pair { display: flex; align-items: center; gap: 10px; }
.vs { color: #909399; }
.summary { margin-top: 12px; color: #606266; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.summary b { font-size: 18px; }
.summary .sep { margin-left: 20px; }
.pair-tag { cursor: pointer; }
.compare-error { margin-top: 12px; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.summary-inline { color: #606266; font-size: 13px; }
.red { color: #f56c6c; }
.diff-detail { color: #909399; font-size: 12px; line-height: 1.6; margin-top: 2px; word-break: break-all; }
</style>
