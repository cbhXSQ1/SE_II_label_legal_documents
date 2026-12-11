<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { taskApi, adjudicationApi } from '@/api'
import { fmtDateTime } from '@/utils/format'
import { TASK_STATUS, TASK_STATUS_TAG } from '@/utils/dict'
import { presentTasks } from '@/utils/taskPresentation'
import { normalizeWorkflow, workflowLabel, arbitrationLabel } from '@/utils/workflow'

const route = useRoute()
const router = useRouter()
// 最终确认改为任务级：只需 taskId，任务下的每篇文书各有检查项
const taskId = computed(() => String(route.query.taskId || ''))
const needsPicker = computed(() => !taskId.value)

const pickerTasks = ref([])
const showPickerHistory = ref(false)
const conflictCounts = ref({})
const pickerRows = computed(() => presentTasks(pickerTasks.value, { identity: 'ARBITER' }))
const PICKER_FINAL_STATUSES = ['STRUCTURED_PENDING']
const pendingPickerRows = computed(() => pickerRows.value.filter((row) => {
  if (!PICKER_FINAL_STATUSES.includes(row.status)) return false
  // 结构化轮仍有未裁定冲突时不能进入最终确认，放到历史区并标注状态。
  if (row.status === 'STRUCTURED_PENDING') {
    const count = conflictCounts.value[row.id]
    return count === undefined || count === null || count === 0
  }
  return true
}))
const historyPickerRows = computed(() => pickerRows.value.filter((row) => !pendingPickerRows.value.includes(row)))
const loading = ref(false)
const readiness = ref(null)
const taskInfo = ref(null)
const loadError = ref('')
const expanded = ref([])
const confirming = ref(false)

// 按文书维护“生成统一切分”的按钮 loading 与来源标注员选择
const cutting = reactive({})
const source = reactive({})

const finalVisible = ref(false)
const finalLoading = ref(false)
const finalDetail = ref(null)
const finalDocument = ref(null)
const finalCache = reactive({})

const workflow = computed(() => normalizeWorkflow(readiness.value?.workflow))
const confirmed = computed(() => readiness.value?.status === 'CONFIRMED')
const documents = computed(() => (Array.isArray(readiness.value?.documents) ? readiness.value.documents : []))
const ready = computed(() => !!readiness.value?.ready && !confirmed.value)
// 兼容后端 final-readiness 把“最终版本尚未生成”也计入 blockers 的口径：
// 该阻塞项会在任务级确认后自然消失，不应把确认按钮锁死。
const onlyFinalVersionBlockers = computed(() => documents.value.length > 0 && documents.value.every(
  (doc) => {
    const blockers = normalizeBlockers(doc.blockers)
    return blockers.length === 0 || blockers.every((b) => b.includes('最终版本尚未生成'))
  }
))
const confirmable = computed(() => !confirmed.value && (ready.value || onlyFinalVersionBlockers.value))

const annotatorOptions = computed(() => {
  const ids = Array.isArray(taskInfo.value?.annotatorIds) ? taskInfo.value.annotatorIds : []
  const names = Array.isArray(taskInfo.value?.annotators) ? taskInfo.value.annotators : []
  if (ids.length && ids.length === names.length) {
    return ids.map((id, i) => ({ id, name: names[i] || id }))
  }
  return names.map((name, i) => ({ id: '', index: i, name: name || `标注员${i + 1}` }))
})
// 没有标注员账号 id 时无法指定来源，交由后端默认第一位
const canChooseSource = computed(() => annotatorOptions.value.length > 1 && annotatorOptions.value.every((o) => o.id))
const firstAnnotatorId = computed(() => annotatorOptions.value.find((o) => o.id)?.id || '')

function docIdOf(doc) {
  return doc?.documentId || taskInfo.value?.documentId || ''
}

// 兼容 blockers 为数组或按类别分组对象（结构化/专家/图示）两种形态
function blockerText(item) {
  if (item == null) return ''
  if (typeof item === 'object') {
    return String(item.message || item.label || item.reason || item.text || item.name || '').trim()
  }
  return String(item).trim()
}
function normalizeBlockers(value) {
  if (Array.isArray(value)) return value.map(blockerText).filter(Boolean)
  if (value && typeof value === 'object') {
    return Object.values(value)
      .flatMap((item) => (Array.isArray(item) ? item : (item ? [item] : [])))
      .map(blockerText)
      .filter(Boolean)
  }
  return []
}
function blockerGroup(doc, keys) {
  const value = doc?.blockers
  if (!value || Array.isArray(value) || typeof value !== 'object') return []
  const parts = []
  keys.forEach((key) => {
    const item = value[key]
    if (Array.isArray(item)) parts.push(...item)
    else if (item) parts.push(item)
  })
  return parts.map(blockerText).filter(Boolean)
}

// “最终版本尚未生成”由任务级确认负责生成，展示时不作为待处理项
function displayBlockers(doc) {
  if (confirmed.value) return []
  return normalizeBlockers(doc?.blockers).filter((b) => !b.includes('最终版本尚未生成'))
}

function blockerList(doc) {
  return normalizeBlockers(doc?.blockers)
}
function hasBlocker(doc, keyword) {
  return blockerList(doc).some((item) => item.includes(keyword))
}

// —— 结构化标注 ——
function structuredReady(doc) {
  if (confirmed.value) return true
  if (doc?.structuredReady != null) return !!doc.structuredReady
  if (doc?.structureReady != null) return !!doc.structureReady
  if (doc?.structuredCompleted != null) return !!doc.structuredCompleted
  return !hasBlocker(doc, '结构化')
}
function structuredBlockers(doc) {
  const list = Array.isArray(doc?.structuredBlockers) ? doc.structuredBlockers.filter(Boolean) : []
  if (list.length) return list.map(String)
  const grouped = blockerGroup(doc, ['structured', 'structuredBlockers', 'structure'])
  if (grouped.length) return grouped
  return blockerList(doc).filter((item) => item.includes('结构化'))
}

// —— 专家问题 ——
const EXPERT_COUNT_KEYS = [
  'unansweredExpertQuestions',
  'unansweredExpertCount',
  'pendingExpertQuestions',
  'pendingExpertCount',
  'expertQuestionPendingCount',
  'expertPendingCount',
  'expertUnansweredCount'
]
function expertPendingCount(doc) {
  for (const key of EXPERT_COUNT_KEYS) {
    const value = doc?.[key]
    if (value != null && Number.isFinite(Number(value))) return Math.max(0, Number(value))
  }
  if (doc?.expertQuestionsAnswered === false) return 1
  return hasBlocker(doc, '专家') ? 1 : 0
}
function expertReady(doc) {
  if (confirmed.value) return true
  if (doc?.expertQuestionsReady != null) return !!doc.expertQuestionsReady
  if (doc?.expertsReplied != null) return !!doc.expertsReplied
  return expertPendingCount(doc) === 0
}
function expertRequiredOf(doc) {
  if (doc?.expertQuestionsRequired != null) return !!doc.expertQuestionsRequired
  if (doc?.expertQuestionsReady === false) return true
  return expertPendingCount(doc) > 0 || hasBlocker(doc, '专家')
}
function expertBlockers(doc) {
  const list = Array.isArray(doc?.expertBlockers) ? doc.expertBlockers.filter(Boolean) : []
  if (list.length) return list.map(String)
  const grouped = blockerGroup(doc, ['expert', 'experts', 'expertQuestions', 'expertQuestion'])
  if (grouped.length) return grouped
  return blockerList(doc).filter((item) => item.includes('专家'))
}

// —— 图示 ——
function diagramReady(doc) {
  if (confirmed.value) return true
  if (doc?.diagramReviewPassed != null) return !!doc.diagramReviewPassed
  return !hasBlocker(doc, '图示')
}
function diagramBlockers(doc) {
  const list = Array.isArray(doc?.diagramBlockers) ? doc.diagramBlockers.filter(Boolean) : []
  if (list.length) return list.map(String)
  const grouped = blockerGroup(doc, ['diagram', 'diagrams', 'diagramReview'])
  if (grouped.length) return grouped
  return blockerList(doc).filter((item) => item.includes('图示'))
}

function arbitrationRequiredOf(doc) {
  return doc?.arbitrationRequired != null ? !!doc.arbitrationRequired : workflow.value.arbitrationRequired
}

function prerequisiteChecks(doc) {
  const list = []
  if (workflow.value.cuttingRequired) list.push(!!doc.unifiedCutReady)
  if (workflow.value.structuredRequired) list.push(structuredReady(doc))
  if (arbitrationRequiredOf(doc)) list.push(!!doc.arbitrationReady)
  if (arbitrationRequiredOf(doc) && expertRequiredOf(doc)) list.push(expertReady(doc))
  if (workflow.value.diagramReviewRequired) list.push(diagramReady(doc))
  return list
}

const totalChecks = computed(() => documents.value.reduce((sum, d) => sum + prerequisiteChecks(d).length, 0))
const doneChecks = computed(() => {
  if (confirmed.value) return totalChecks.value
  return documents.value.reduce(
    (sum, d) => sum + prerequisiteChecks(d).filter(Boolean).length,
    0
  )
})
const readyDocs = computed(() => confirmed.value
  ? documents.value.length
  : documents.value.filter((d) => displayBlockers(d).length === 0).length)
const progressPercent = computed(() => {
  if (!documents.value.length) return 0
  if (totalChecks.value === 0) return confirmed.value ? 100 : 0
  return Math.round((doneChecks.value / totalChecks.value) * 100)
})

function invalid(message) {
  loadError.value = message || '任务不存在或缺少参数'
  readiness.value = null
  taskInfo.value = null
}

function goPicker() {
  router.push({ path: '/arbiter/final' })
}

async function loadFinalDetails() {
  // 已确认任务：逐篇读取最终版本信息，供只读展示
  await Promise.all(documents.value.filter((d) => d.finalVersionReady).map(async (doc) => {
    const id = docIdOf(doc)
    if (!id || id in finalCache) return
    finalCache[id] = await adjudicationApi
      .final({ taskId: taskId.value, documentId: id }, { silent: true })
      .catch(() => null)
  }))
}

async function loadPickerConflicts() {
  const targets = pickerRows.value.filter((row) => row.status === 'STRUCTURED_PENDING').slice(0, 8)
  const results = await Promise.all(targets.map(async (row) => {
    const documentId = row.documents?.[0]?.id || row.raw?.documentId
    if (!documentId) return [row.id, null]
    try {
      const response = await adjudicationApi.intervalConflicts(
        { taskId: row.id, documentId, round: 'STRUCTURED' },
        { silent: true }
      )
      return [row.id, (response?.conflicts || []).filter((item) => !item.decided).length]
    } catch (e) {
      return [row.id, null]
    }
  }))
  conflictCounts.value = Object.fromEntries(results)
}

async function load() {
  loadError.value = ''
  if (needsPicker.value) {
    loading.value = true
    try {
      pickerTasks.value = (await taskApi.myTasks()).tasks || []
      await loadPickerConflicts()
    } catch (e) {
      pickerTasks.value = []
    } finally {
      loading.value = false
    }
    return
  }

  loading.value = true
  readiness.value = null
  taskInfo.value = null
  Object.keys(finalCache).forEach((key) => delete finalCache[key])
  try {
    const [res, detail] = await Promise.all([
      adjudicationApi.finalReadiness({ taskId: taskId.value }, { silent: true }),
      taskApi.detail(taskId.value, { silent: true }).catch(() => null)
    ])
    if (!res || res.taskId !== taskId.value) {
      invalid('任务不存在或缺少参数')
      return
    }
    readiness.value = res
    taskInfo.value = detail
    const docs = Array.isArray(res.documents) ? res.documents : []
    expanded.value = docs.map((d) => d.documentId || docIdOf(d)).filter(Boolean)
    docs.forEach((doc) => {
      const id = docIdOf(doc)
      if (id && !source[id]) source[id] = firstAnnotatorId.value
    })
    if (res.status === 'CONFIRMED') await loadFinalDetails()
  } catch (e) {
    invalid(e?.message || '任务不存在或缺少参数')
  } finally {
    loading.value = false
  }
}

async function onUnifiedCut(doc) {
  const id = docIdOf(doc)
  if (!id || confirmed.value || cutting[id]) return
  const payload = { taskId: taskId.value, documentId: id }
  const sourceAnnotatorId = source[id] || firstAnnotatorId.value
  if (sourceAnnotatorId) payload.sourceAnnotatorId = sourceAnnotatorId
  cutting[id] = true
  try {
    await adjudicationApi.unifiedCut(payload)
    ElMessage.success('已生成统一切分')
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    cutting[id] = false
  }
}

function goDecide(doc) {
  const id = docIdOf(doc)
  router.push({ path: '/arbiter/decide', query: { taskId: taskId.value, ...(id ? { documentId: id } : {}) } })
}

function goReview(doc) {
  const id = docIdOf(doc)
  router.push({ path: '/arbiter/review', query: { taskId: taskId.value, ...(id ? { documentId: id } : {}) } })
}

async function openFinal(doc) {
  const id = docIdOf(doc)
  if (!id) return
  finalDocument.value = doc
  finalDetail.value = finalCache[id] || null
  finalVisible.value = true
  if (finalDetail.value) return
  finalLoading.value = true
  try {
    const res = await adjudicationApi.final({ taskId: taskId.value, documentId: id }, { silent: true })
    finalDetail.value = res
    finalCache[id] = res
    if (!res) ElMessage.info('该文书尚无最终版本，随任务确认后生成')
  } catch (e) {
    ElMessage.warning('无法读取最终版本信息，请稍后重试')
  } finally {
    finalLoading.value = false
  }
}

async function onConfirm() {
  if (confirming.value || !confirmable.value) return
  try {
    await ElMessageBox.confirm(
      '确认后任务进入只读状态，全部文书的最终版本将生成，是否继续？',
      '确认最终版本',
      { type: 'warning' }
    )
  } catch (e) {
    return
  }
  confirming.value = true
  try {
    await adjudicationApi.finalConfirmTask({ taskId: taskId.value })
    ElMessage.success('任务已确认，最终版本已生成')
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    confirming.value = false
  }
}

onMounted(load)
watch(taskId, load)
</script>

<template>
  <el-card v-if="needsPicker" shadow="never" v-loading="loading">
    <template #header>
      <div class="picker-head">
        <span class="title">待确认最终版本的任务</span>
        <span class="picker-sub">只列可进入最终确认的任务；已确认任务在下方历史中查看。</span>
      </div>
    </template>
    <el-table :data="pendingPickerRows" empty-text="当前没有可确认任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <el-tag :type="row.statusTag" size="small">{{ row.statusLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="流程" width="170">
        <template #default="{ row }">
          <div class="workflow-cell">
            <el-tag size="small" effect="plain">{{ row.workflow ? workflowLabel(row.workflow) : '—' }}</el-tag>
            <el-tag
              size="small"
              :type="row.workflow && !row.workflow.arbitrationRequired ? 'info' : 'warning'"
              effect="plain"
            >{{ row.workflow ? arbitrationLabel(row.workflow) : '—' }}</el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="deadline" label="截止时间" width="160" />
      <el-table-column label="操作" width="150">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="router.push({ path: '/arbiter/final', query: { taskId: row.id } })">
            进入最终确认
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <div v-if="historyPickerRows.length" class="history-toggle">
      <el-switch v-model="showPickerHistory" size="small" />
      <span>显示历史与其他任务（{{ historyPickerRows.length }}）</span>
    </div>
    <el-table v-if="showPickerHistory" :data="historyPickerRows" empty-text="暂无历史任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <el-tag :type="row.statusTag" size="small">{{ row.statusLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130">
        <template #default="{ row }">
          <el-button size="small" @click="router.push({ path: '/task/progress', query: { taskId: row.id } })">查看进度</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法进入最终确认" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="head">
          <span class="title">最终确认<span v-if="readiness?.taskName" class="task-name">· {{ readiness.taskName }}</span></span>
          <span class="head-actions">
            <el-button @click="goPicker">切换任务</el-button>
            <el-button
              type="success"
              :disabled="!confirmable || confirming"
              :loading="confirming"
              @click="onConfirm"
            >
              {{ confirmed ? '已确认（只读）' : (confirmable ? '确认最终版本' : '尚未满足确认条件') }}
            </el-button>
          </span>
        </div>
      </template>

      <el-alert
        v-if="confirmed"
        type="success"
        :closable="false"
        show-icon
        title="任务已确认，以下最终版本信息为只读状态"
        class="mb-sm"
      />
      <el-alert
        v-else-if="!confirmable"
        type="warning"
        :closable="false"
        show-icon
        title="仍有文书未完成前置检查，完成后方可确认最终版本"
        class="mb-sm"
      />

      <el-descriptions :column="2" border>
        <el-descriptions-item label="任务">{{ readiness?.taskName || taskId }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="TASK_STATUS_TAG[readiness?.status]" size="small">
            {{ TASK_STATUS[readiness?.status] || readiness?.status }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="流程">
          <div class="workflow-cell">
            <el-tag size="small" effect="plain">{{ workflowLabel(workflow) }}</el-tag>
            <el-tag size="small" :type="workflow.arbitrationRequired ? 'warning' : 'info'" effect="plain">
              {{ arbitrationLabel(workflow) }}
            </el-tag>
            <el-tag v-if="!workflow.cuttingRequired" size="small" type="info" effect="plain">无需切分</el-tag>
            <el-tag v-if="!workflow.diagramReviewRequired" size="small" type="info" effect="plain">无需图示审查</el-tag>
          </div>
        </el-descriptions-item>
        <el-descriptions-item label="文书数量">{{ documents.length }} 篇</el-descriptions-item>
        <el-descriptions-item label="总进度" :span="2">
          <div class="progress">
            <el-progress
              :percentage="progressPercent"
              :status="confirmed ? 'success' : (progressPercent === 100 ? 'success' : '')"
              class="progress-bar"
            />
            <span class="progress-text">
              前置检查 {{ doneChecks }} / {{ totalChecks }} 项通过 · 文书就绪 {{ readyDocs }} / {{ documents.length }} 篇
            </span>
          </div>
        </el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <span class="title">文书检查项</span>
      </template>

      <el-empty v-if="!documents.length" description="该任务暂无可确认的文书" />

      <el-collapse v-else v-model="expanded">
        <el-collapse-item
          v-for="doc in documents"
          :key="docIdOf(doc)"
          :name="docIdOf(doc)"
        >
          <template #title>
            <div class="doc-title">
              <span class="doc-name">{{ doc.documentTitle || docIdOf(doc) }}</span>
              <span class="doc-id">{{ docIdOf(doc) }}</span>
              <el-tag
                size="small"
                :type="displayBlockers(doc).length === 0 ? 'success' : 'warning'"
              >{{ displayBlockers(doc).length === 0 ? '已就绪' : `待处理 ${displayBlockers(doc).length} 项` }}</el-tag>
            </div>
          </template>

          <el-alert
            v-if="displayBlockers(doc).length"
            type="warning"
            :closable="false"
            show-icon
            :title="`未完成：${displayBlockers(doc).join('、')}`"
            class="mb-sm"
          />

          <div v-if="workflow.cuttingRequired" class="check-row">
            <div class="check-name">统一切分</div>
            <div class="check-state">
              <el-tag size="small" :type="confirmed || doc.unifiedCutReady ? 'success' : 'info'">
                {{ confirmed ? '确认时已完成' : (doc.unifiedCutReady ? '已确认' : '待确认') }}
              </el-tag>
            </div>
            <div class="check-action">
              <template v-if="!confirmed && !doc.unifiedCutReady">
                <el-select
                  v-if="canChooseSource"
                  v-model="source[docIdOf(doc)]"
                  size="small"
                  placeholder="来源标注员"
                  class="source-select"
                >
                  <el-option v-for="a in annotatorOptions" :key="a.id" :label="a.name" :value="a.id" />
                </el-select>
                <el-button
                  type="primary"
                  size="small"
                  :loading="cutting[docIdOf(doc)]"
                  @click="onUnifiedCut(doc)"
                >生成统一切分</el-button>
                <span v-if="!canChooseSource && annotatorOptions.length" class="muted">默认采用第一位标注员</span>
              </template>
              <span v-else class="muted">
                <template v-if="doc.unifiedCutReady">
                  采用 {{ doc.unifiedCutSourceName || '已保存的统一切分' }}
                  <template v-if="doc.unifiedCutVersionId">· 版本 {{ doc.unifiedCutVersionId }}</template>
                </template>
                <template v-else>—</template>
              </span>
            </div>
          </div>

          <div v-if="workflow.structuredRequired" class="check-row">
            <div class="check-name">结构化标注</div>
            <div class="check-state">
              <el-tag size="small" :type="confirmed || structuredReady(doc) ? 'success' : 'warning'">
                {{ confirmed ? '确认时已完成' : (structuredReady(doc) ? '已完成' : '未完成') }}
              </el-tag>
              <span v-if="!confirmed && structuredBlockers(doc).length" class="muted">
                {{ structuredBlockers(doc).join('；') }}
              </span>
            </div>
            <div class="check-action">
              <span v-if="confirmed" class="muted">任务已确认</span>
              <span v-else-if="structuredReady(doc)" class="muted">已完成</span>
              <span v-else class="muted">结构化标注尚未完成</span>
            </div>
          </div>

          <div v-if="arbitrationRequiredOf(doc)" class="check-row">
            <div class="check-name">冲突裁定</div>
            <div class="check-state">
              <el-tag size="small" :type="confirmed || doc.arbitrationReady ? 'success' : 'warning'">
                {{ confirmed ? '确认时已完成' : (doc.arbitrationReady ? '已裁定完成' : '存在未裁定冲突') }}
              </el-tag>
              <span v-if="!confirmed" class="muted">已裁定 {{ doc.decidedCount ?? 0 }} · 未裁定 {{ doc.undecidedCount ?? 0 }}</span>
            </div>
            <div class="check-action">
              <el-button
                v-if="!confirmed && !doc.arbitrationReady"
                size="small"
                @click="goDecide(doc)"
              >去裁定</el-button>
              <el-button v-else-if="!confirmed" size="small" plain @click="goDecide(doc)">查看裁定</el-button>
              <span v-else class="muted">任务已确认</span>
            </div>
          </div>
          <div v-else class="check-row">
            <div class="check-name">冲突裁定</div>
            <div class="check-state"><el-tag size="small" type="info" effect="plain">免仲裁</el-tag></div>
            <div class="check-action"><span class="muted">本流程无需冲突裁定</span></div>
          </div>

          <div v-if="expertRequiredOf(doc)" class="check-row">
            <div class="check-name">专家问题</div>
            <div class="check-state">
              <el-tag size="small" :type="confirmed || expertReady(doc) ? 'success' : 'danger'">
                {{ confirmed ? '确认时已完成' : (expertReady(doc) ? '已全部回复' : `待回复 ${expertPendingCount(doc)} 条`) }}
              </el-tag>
              <span v-if="!confirmed && expertBlockers(doc).length" class="muted">
                {{ expertBlockers(doc).join('；') }}
              </span>
            </div>
            <div class="check-action">
              <el-button v-if="!confirmed && !expertReady(doc)" size="small" @click="goDecide(doc)">去查看专家问题</el-button>
              <el-button v-else-if="!confirmed" size="small" plain @click="goDecide(doc)">查看裁定</el-button>
              <span v-else class="muted">任务已确认</span>
            </div>
          </div>

          <div v-if="workflow.diagramReviewRequired" class="check-row">
            <div class="check-name">图示审查</div>
            <div class="check-state">
              <el-tag size="small" :type="confirmed || diagramReady(doc) ? 'success' : 'warning'">
                {{ confirmed ? '确认时已完成' : (diagramReady(doc) ? '已通过' : '未通过') }}
              </el-tag>
              <span v-if="!confirmed && diagramBlockers(doc).length" class="muted">
                {{ diagramBlockers(doc).join('；') }}
              </span>
            </div>
            <div class="check-action">
              <el-button
                v-if="!confirmed && !diagramReady(doc)"
                type="primary"
                size="small"
                plain
                @click="goReview(doc)"
              >去审查</el-button>
              <el-button v-else-if="!confirmed" size="small" plain @click="goReview(doc)">查看审查</el-button>
              <span v-else class="muted">任务已确认</span>
            </div>
          </div>
          <div v-else class="check-row">
            <div class="check-name">图示审查</div>
            <div class="check-state"><el-tag size="small" type="info" effect="plain">免审查</el-tag></div>
            <div class="check-action"><span class="muted">本流程不要求图示审查</span></div>
          </div>

          <div class="check-row">
            <div class="check-name">最终版本</div>
            <div class="check-state">
              <el-tag size="small" :type="doc.finalVersionReady ? 'success' : 'info'">
                {{ doc.finalVersionReady ? '已生成' : '未生成' }}
              </el-tag>
            </div>
            <div class="check-action">
              <el-button v-if="doc.finalVersionReady" size="small" plain @click="openFinal(doc)">查看最终版本</el-button>
              <span v-else class="muted">随任务确认生成</span>
            </div>
          </div>

          <el-descriptions
            v-if="confirmed && finalCache[docIdOf(doc)]"
            :column="2"
            size="small"
            border
            class="final-info"
          >
            <el-descriptions-item label="指南版本">{{ finalCache[docIdOf(doc)].guideVersion || '—' }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              {{ finalCache[docIdOf(doc)].status === 'CONFIRMED' ? '已确认' : '待确认' }}
            </el-descriptions-item>
            <el-descriptions-item label="确认人">{{ finalCache[docIdOf(doc)].confirmedBy || '—' }}</el-descriptions-item>
            <el-descriptions-item label="确认时间">{{ fmtDateTime(finalCache[docIdOf(doc)].confirmedAt) || '—' }}</el-descriptions-item>
          </el-descriptions>
        </el-collapse-item>
      </el-collapse>
    </el-card>

    <el-dialog v-model="finalVisible" title="最终版本" width="560px">
      <div v-loading="finalLoading">
        <el-descriptions v-if="finalDetail" :column="2" border>
          <el-descriptions-item label="任务">{{ readiness?.taskName || taskId }}</el-descriptions-item>
          <el-descriptions-item label="文书">{{ finalDocument?.documentTitle || docIdOf(finalDocument) }}</el-descriptions-item>
          <el-descriptions-item label="指南版本">{{ finalDetail.guideVersion || '—' }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ finalDetail.status === 'CONFIRMED' ? '已确认' : '待确认' }}</el-descriptions-item>
          <el-descriptions-item label="确认人">{{ finalDetail.confirmedBy || '—' }}</el-descriptions-item>
          <el-descriptions-item label="确认时间">{{ fmtDateTime(finalDetail.confirmedAt) || '—' }}</el-descriptions-item>
        </el-descriptions>
        <el-empty v-else-if="!finalLoading" description="该文书尚无最终版本" />
      </div>
      <template #footer>
        <el-button @click="finalVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.picker-head { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.picker-sub { color: var(--faint); font-size: 12px; font-weight: 400; }
.history-toggle { display: flex; align-items: center; gap: 8px; margin: 14px 0 8px; color: var(--muted); font-size: 13px; }
.task-name { font-weight: 400; color: var(--muted); margin-left: 4px; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.head-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.mb { margin-bottom: 12px; }
.mb-sm { margin-bottom: 10px; }
.workflow-cell { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
.progress { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; width: 100%; }
.progress-bar { flex: 1; min-width: 180px; }
.progress-text { color: var(--faint); font-size: 12px; }
.doc-title { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.doc-name { font-weight: 600; }
.doc-id { color: var(--faint); font-size: 12px; }
.check-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 0;
  border-bottom: 1px dashed #f0f0f0;
  flex-wrap: wrap;
}
.check-row:last-of-type { border-bottom: none; }
.check-name { width: 80px; color: var(--ink-2); font-weight: 600; flex: none; }
.check-state { display: flex; align-items: center; gap: 8px; flex: 1; min-width: 180px; flex-wrap: wrap; }
.check-action { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.source-select { width: 140px; }
.muted { color: var(--faint); font-size: 12px; }
.final-info { margin-top: 10px; }
</style>
