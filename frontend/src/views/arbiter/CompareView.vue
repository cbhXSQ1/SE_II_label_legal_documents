<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, adjudicationApi } from '@/api'
import { percent } from '@/utils/format'
import { TASK_STATUS } from '@/utils/dict'
import IntervalDiffTable from '@/components/IntervalDiffTable.vue'
import SourceDocumentPanel from '@/components/SourceDocumentPanel.vue'
import { actionableTasks, defaultRound, fetchAllMyTasks, isActionableTask, matchesDocument, STRUCTURED_STATUSES } from '@/utils/tasks'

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
const annotators = ref([])
const taskInfo = ref(null)
const invalidMessage = ref('')
const compareError = ref('')
const hasResult = ref(false)
const result = ref(emptyResult())
const activeConflictId = ref('')

function emptyResult() {
  return { annotators: [], agreement: null, difference: null, documentText: '', conflicts: [], warnings: [], annotatorSegments: [] }
}

// 当前任务实际存在的轮次：切分任务只查看切分轮，进入结构化后只看结构化轮。
const availableRounds = computed(() => {
  if (!taskInfo.value) return []
  return STRUCTURED_STATUSES.includes(taskInfo.value.status) ? ['STRUCTURED'] : ['CUTTING']
})

// 优先使用接口返回的标注员（含真实姓名），回退到任务里的名单。
const tableAnnotators = computed(() => {
  if (result.value.annotators?.length) return result.value.annotators
  return annotators.value.filter((item) => selectedAnnotators.value.includes(item.id))
})

const decidedCount = computed(() => (result.value.conflicts || []).filter((item) => item.decided).length)

const conflictHighlights = computed(() => (result.value.conflicts || [])
  .filter((row) => Number.isFinite(Number(row.start)) && Number.isFinite(Number(row.end))
    && Number(row.end) > Number(row.start))
  .map((row) => ({
    id: String(row.conflictId),
    start: Number(row.start),
    end: Number(row.end),
    label: `${row.differenceType || '冲突'} [${row.start}, ${row.end})`
  })))

const documentTitle = computed(() => {
  const docs = Array.isArray(taskInfo.value?.documents) ? taskInfo.value.documents : []
  const hit = docs.find((doc) => (doc?.id || doc?.documentId) === documentId.value)
  return hit?.title || hit?.name || taskInfo.value?.documentName || '裁判文书'
})

function focusConflict(row) {
  if (!row?.conflictId) return
  activeConflictId.value = activeConflictId.value === row.conflictId ? '' : row.conflictId
}

let taskEpoch = 0
let compareSeq = 0

function invalidateResult() {
  // 让仍在途的请求失效，并清空旧结果，避免旧区间挂在新轮次/新标注员组合下。
  compareSeq++
  comparing.value = false
  result.value = emptyResult()
  hasResult.value = false
  activeConflictId.value = ''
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
    try { pickerTasks.value = actionableTasks((await fetchAllMyTasks()).tasks) } catch (e) { pickerTasks.value = [] } finally { loading.value = false }
    return
  }
  if (hasPartialParams.value) {
    invalid('任务/文书不存在或缺少参数')
    return
  }

  const epoch = ++taskEpoch
  loading.value = true
  try {
    const { tasks } = await fetchAllMyTasks()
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
    loading.value = false
    await onCompare(true)
  } catch (e) {
    if (epoch === taskEpoch) invalid(e?.message || '任务/文书不存在或缺少参数')
  } finally {
    if (epoch === taskEpoch) loading.value = false
  }
}

function nameOf(id) {
  return annotators.value.find((item) => item.id === id)?.name || id
}

async function onCompare(silent = false) {
  if (comparing.value) return
  if (invalidMessage.value) return
  const ids = [...selectedAnnotators.value]
  if (ids.length < 2) {
    if (!silent) ElMessage.warning('请至少选择两个标注员')
    return
  }
  const seq = ++compareSeq
  comparing.value = true
  compareError.value = ''
  hasResult.value = false
  try {
    const res = await adjudicationApi.intervalConflicts({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value,
      annotatorIds: ids.join(',')
    })
    if (seq !== compareSeq) return
    result.value = {
      annotators: Array.isArray(res?.annotators) && res.annotators.length
        ? res.annotators
        : ids.map((id) => ({ id, name: nameOf(id) })),
      agreement: res?.agreement ?? null,
      difference: res?.difference ?? null,
      documentText: res?.documentText || '',
      conflicts: res?.conflicts || [],
      warnings: Array.isArray(res?.warnings) ? res.warnings : [],
      annotatorSegments: Array.isArray(res?.annotatorSegments) ? res.annotatorSegments : []
    }
    hasResult.value = true
  } catch (e) {
    if (seq !== compareSeq) return
    result.value = emptyResult()
    compareError.value = e?.message || '比对失败，请稍后重试'
  } finally {
    if (seq === compareSeq) comparing.value = false
  }
}

function onAnnotatorChange() {
  invalidateResult()
  if (selectedAnnotators.value.length >= 2) onCompare(true)
}

function onRoundChange() {
  if (!availableRounds.value.includes(round.value)) return
  invalidateResult()
  onCompare(true)
}

function toDecide() {
  router.push({
    path: '/arbiter/decide',
    query: {
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value,
      annotatorIds: selectedAnnotators.value.join(',')
    }
  })
}

onMounted(load)
watch([taskId, documentId], load)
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

  <div v-else v-loading="loading" class="compare-layout">
    <SourceDocumentPanel
      :text="result.documentText"
      :title="documentTitle"
      subtitle="裁判理由原文"
      :highlights="conflictHighlights"
      :segments="round === 'CUTTING' ? result.annotatorSegments : []"
      :annotators="tableAnnotators"
      :active-id="activeConflictId"
    />
    <div class="compare-main">
    <div v-if="result.warnings.length" class="warnings">
      <el-alert
        v-for="(warning, index) in result.warnings"
        :key="index"
        type="warning"
        :closable="false"
        show-icon
        :title="warning"
      />
    </div>
    <el-card shadow="never" class="mb">
      <template #header><span class="title">查看多人标注结果</span></template>
      <div class="controls">
        <el-radio-group v-model="round" size="small" @change="onRoundChange">
          <el-radio-button value="CUTTING" :disabled="!availableRounds.includes('CUTTING')">切分轮</el-radio-button>
          <el-radio-button value="STRUCTURED" :disabled="!availableRounds.includes('STRUCTURED')">标注轮</el-radio-button>
        </el-radio-group>
        <el-select
          v-model="selectedAnnotators"
          multiple
          collapse-tags
          collapse-tags-tooltip
          placeholder="选择标注员（至少两人）"
          style="width: 300px;"
          @change="onAnnotatorChange"
        >
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <el-button type="primary" :loading="comparing" :disabled="selectedAnnotators.length < 2" @click="onCompare()">{{ hasResult ? '重新比对' : '开始比对' }}</el-button>
        <el-button type="success" :disabled="!hasResult || !result.conflicts.length" @click="toDecide">进入裁定冲突</el-button>
      </div>
      <el-alert v-if="compareError" class="compare-error" type="error" :closable="false" show-icon :title="compareError" />
    </el-card>

    <el-card v-if="hasResult" shadow="never" class="mb">
      <template #header>
        <div class="head">
          <span class="title">区间一致度</span>
          <span class="summary-inline">
            共 <b>{{ result.conflicts.length }}</b> 个区间
            <span class="sep">已裁定 <b>{{ decidedCount }}</b> / 未裁定 <b class="red">{{ result.conflicts.length - decidedCount }}</b></span>
          </span>
        </div>
      </template>
      <div class="stat-row">
        <div class="stat-block">
          <div class="stat-label">平均一致度</div>
          <div class="stat-value green">{{ percent(result.agreement) }}</div>
        </div>
        <div class="stat-block">
          <div class="stat-label">平均差异度</div>
          <div class="stat-value red">{{ percent(result.difference) }}</div>
        </div>
        <div class="annotator-list">
          <span class="stat-label">参与标注员</span>
          <div class="tags">
            <el-tag v-for="a in tableAnnotators" :key="a.id" size="small" effect="plain">{{ a.name }}</el-tag>
          </div>
        </div>
      </div>
    </el-card>

    <el-card v-if="hasResult" shadow="never">
      <template #header>
        <div class="head">
          <span class="title">区间对照（按原文位置对齐）</span>
          <span class="table-hint">点击任意行可在左侧原文高亮定位</span>
        </div>
      </template>
      <IntervalDiffTable
        :annotators="tableAnnotators"
        :conflicts="result.conflicts"
        :document-text="result.documentText"
        :readonly="true"
        :show-action="false"
        :active-id="activeConflictId"
        :cutting-round="round === 'CUTTING'"
        @focus="focusConflict"
      />
    </el-card>
    </div>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.table-hint { color: var(--faint); font-size: 12px; }
.compare-layout { display: flex; gap: 12px; align-items: flex-start; min-width: 0; }
.compare-main { flex: 1; min-width: 0; }
.compare-layout :deep(.source-shell) { position: sticky; top: 0; height: calc(100vh - 168px); min-height: 460px; }
@media (max-width: 1150px) {
  .compare-layout { flex-direction: column; }
  .compare-layout :deep(.source-shell) { position: relative; height: auto; width: 100%; }
}
.mb { margin-bottom: 14px; }
.controls { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.compare-error { margin-top: 12px; }
.warnings { display: flex; flex-direction: column; gap: 8px; margin-bottom: 12px; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.summary-inline { color: var(--muted); font-size: 13px; }
.summary-inline b { font-size: 16px; }
.summary-inline .sep { margin-left: 16px; }
.red { color: #f56c6c; }
.green { color: #67c23a; }
.stat-row { display: flex; align-items: center; gap: 40px; flex-wrap: wrap; }
.stat-block { min-width: 120px; }
.stat-label { color: var(--faint); font-size: 13px; margin-bottom: 4px; }
.stat-value { font-size: 26px; font-weight: 700; line-height: 1.2; }
.annotator-list { display: flex; flex-direction: column; gap: 6px; }
.tags { display: flex; gap: 6px; flex-wrap: wrap; }
</style>
