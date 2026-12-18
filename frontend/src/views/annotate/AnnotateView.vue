<script setup>
import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { documentApi, annotationApi, taskApi, adjudicationApi, aiApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { useAiStore } from '@/store/ai'
import { useChatStore } from '@/store/chat'
import {
  AI_FIELD_LIMITS,
  boundedFieldText,
  clampText,
  collectFieldLimitErrors
} from '@/utils/ai'
import {
  buildSuggestionContent,
  mapSuggestionsByClientKey
} from '@/utils/aiTracking'
import {
  normalizeGuideContent,
  basePropTypes,
  subtypeItems,
  guideTypeName,
  guideRelationName
} from '@/utils/guide'
import { normalizeWorkflow } from '@/utils/workflow'
import { MY_SUBMISSION, presentTasks } from '@/utils/taskPresentation'
import { fetchAllMyTasks } from '@/utils/tasks'
import {
  isAnnotatorOverdueRow,
  isAnnotatorSubmittedWaitingRow,
  isAnnotatorTodoRow,
  isConfirmedRow
} from '@/utils/workbenchFilters'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import RelationExpression from '@/components/RelationExpression.vue'
import GuideReferenceDialog from '@/components/GuideReferenceDialog.vue'
import DifficultQuestionsDialog from '@/components/DifficultQuestionsDialog.vue'

const auth = useAuthStore()
const ai = useAiStore()
const chat = useChatStore()
const route = useRoute()
const router = useRouter()

const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const needPicker = computed(() => !taskId.value)
const missingDocument = computed(() => !!taskId.value && !documentId.value)

// 多文书任务：后端返回 documentIds/documents 时允许在工作台内切换文书
const documentOptions = computed(() => {
  const task = taskInfo.value
  if (!task) return []
  const list = Array.isArray(task.documents) ? task.documents : []
  if (list.length) {
    return list
      .map((item) => {
        const value = typeof item === 'string' ? { id: item, title: item } : (item || {})
        const id = value.id || value.documentId || value.value || ''
        return id ? { id, title: value.title || value.documentTitle || value.name || id } : null
      })
      .filter(Boolean)
  }
  const ids = Array.isArray(task.documentIds) && task.documentIds.length
    ? task.documentIds
    : (task.documentId ? [task.documentId] : [])
  return ids.filter(Boolean).map((id) => ({ id, title: id }))
})
const multiDocument = computed(() => documentOptions.value.length > 1)
function switchDocument(id) {
  if (!id || id === documentId.value) return
  router.replace({ query: { ...route.query, documentId: id } })
}

const loading = ref(false)
const loadError = ref('')
const savingDraft = ref(false)
const submitting = ref(false)
const problemVisible = ref(false)
const problemList = ref([])
const doc = ref(null)
const pieces = ref([])
const segments = ref([])
const relations = ref([])
const diagram = ref([])
const origDiagram = ref([])
const docVisible = ref(true)
const paperBodyRef = ref(null)
const pendingSelection = ref(null)
const difficultVisible = ref(false)
const activeTab = ref('cut')
// 先按切分轮兜底，加载后以 annotationApi.load 返回的 round 为准
const round = ref('CUTTING')
const allowedActions = ref([])
const actionsLoaded = ref(false)
const activeCollapse = ref(['origin'])
const submitted = ref(false)
const taskInfo = ref(null)
const finalInfo = ref(null)
const guideInfo = ref({ version: 'v1.2', scope: '全部任务', confirmed: false })
const guideContent = ref(normalizeGuideContent(null))
const returnReason = ref('')
const returnedFromLoad = ref(false)
const isReturnedTask = computed(() => {
  const task = taskInfo.value
  if (!task && !returnedFromLoad.value) return false
  const phase = String(task?.phase || '').toUpperCase()
  const annotating = !phase || phase === 'CUTTING_ANNOTATING' || phase === 'STRUCTURED_ANNOTATING'
  const returnedFlag = task?.returned === true || task?.mySubmissionStatus === 'RETURNED' || returnedFromLoad.value
  return annotating && returnedFlag
})
function isWithdrawnTask(task) {
  return task?.status === 'WITHDRAWN' || String(task?.phase || '').toUpperCase() === 'WITHDRAWN'
}
const isReopened = computed(() => taskInfo.value?.status === 'REOPENED' || isReturnedTask.value)
const nonPropOptions = computed(() => guideContent.value.nonProps)
const propOptions = computed(() => basePropTypes(guideContent.value))
const relationOptions = computed(() => guideContent.value.relations)
const diagramRules = computed(() => guideContent.value.diagramRules)
const relationNameMap = computed(() => Object.fromEntries(
  (guideContent.value.relations || []).map((item) => [String(item.code || '').toUpperCase(), item.name])
))
const segmentTypeNameMap = computed(() => Object.fromEntries(
  [...(guideContent.value.nonProps || []), ...(guideContent.value.props || [])]
    .map((item) => [String(item.code || ''), item.name])
))
const taskName = computed(() => taskInfo.value?.name || '')
const taskDescription = computed(() => taskInfo.value?.description || '')
const taskRoundLabel = computed(() => {
  const type = effectiveRound.value === 'CUTTING' ? '切分' : '标注'
  const sequence = Number(taskInfo.value?.currentRoundSequence)
  return Number.isFinite(sequence) && sequence > 0 ? `${type}第 ${sequence} 轮` : `${type}轮`
})

// 未保存修改提醒：切分/要素/关系/图示任一变化都算脏数据。
const cleanSnapshot = ref('')
function currentSnapshot() {
  return JSON.stringify({
    pieces: pieces.value,
    segments: segments.value,
    relations: relations.value,
    diagram: diagram.value
  })
}
function markClean() {
  cleanSnapshot.value = currentSnapshot()
}
const isDirty = computed(() => !!cleanSnapshot.value && currentSnapshot() !== cleanSnapshot.value)

// —— 流程 / 截止时间 ——
const workflow = computed(() => normalizeWorkflow(taskInfo.value?.workflow))
const cuttingRequired = computed(() => workflow.value.cuttingRequired)
// 无切分流程（DIRECT_STRUCTURED）始终按标注轮展示，避免误显示切分步骤
const effectiveRound = computed(() => (cuttingRequired.value ? round.value : 'STRUCTURED'))
const deadlineValue = computed(() => taskInfo.value?.deadline || taskInfo.value?.due || '')
const deadlineAt = computed(() => parseTime(deadlineValue.value))
const now = ref(Date.now())
let clock = null

// 兼容 LocalDateTime 序列化出的 "yyyy-MM-dd HH:mm:ss"、ISO 字符串、时间戳
function parseTime(value) {
  if (value == null || value === '') return null
  if (typeof value === 'number') return Number.isFinite(value) ? value : null
  if (value instanceof Date) {
    const time = value.getTime()
    return Number.isNaN(time) ? null : time
  }
  const text = String(value).trim()
  if (!text) return null
  const parsed = new Date(text.replace(' ', 'T'))
  if (!Number.isNaN(parsed.getTime())) return parsed.getTime()
  const fallback = new Date(text)
  return Number.isNaN(fallback.getTime()) ? null : fallback.getTime()
}
function formatDuration(ms) {
  const totalMinutes = Math.max(0, Math.floor(Math.abs(ms) / 60000))
  const days = Math.floor(totalMinutes / 1440)
  const hours = Math.floor((totalMinutes % 1440) / 60)
  const minutes = totalMinutes % 60
  if (days > 0) return `${days} 天 ${hours} 小时`
  if (hours > 0) return `${hours} 小时 ${minutes} 分`
  return `${minutes} 分`
}
const overdue = computed(() => deadlineAt.value != null && now.value > deadlineAt.value)
const remainingText = computed(() => {
  if (deadlineAt.value == null) return '未设置截止时间'
  const diff = deadlineAt.value - now.value
  return diff >= 0 ? `剩余 ${formatDuration(diff)}` : `已逾期 ${formatDuration(diff)}`
})

// 已提交 / 任务已确认 / 逾期 / 存在最终版本时统一只读
const taskConfirmed = computed(() => taskInfo.value?.status === 'CONFIRMED' || !!finalInfo.value)
const readOnly = computed(() => (submitted.value && !isReopened.value)
  || taskConfirmed.value || overdue.value)
const readOnlyReason = computed(() => {
  if (finalInfo.value) {
    const at = finalInfo.value.confirmedAt ? `（${finalInfo.value.confirmedAt}）` : ''
    return `最终版本已确认${at}，当前为只读状态`
  }
  if (taskConfirmed.value) return '任务已确认，当前为只读状态'
  if (overdue.value) {
    return `已超过截止时间${deadlineValue.value ? `（${deadlineValue.value}）` : ''}，当前为只读状态`
  }
  if (submitted.value) {
    return effectiveRound.value === 'CUTTING'
      ? '切分已提交，当前为只读状态'
      : '标注和图示已提交，当前为只读状态'
  }
  return ''
})

// —— 后端 allowedActions ——
// 空数组也是有效结果：表示当前状态没有任何可写动作，必须按“不可编辑”处理。
const actionsKnown = computed(() => actionsLoaded.value)
const reopenAction = '继续修改并重新提交'
function allows(action) {
  if (actionsKnown.value) return allowedActions.value.includes(action)
  // 兼容旧后端未返回 allowedActions 的情况，仅按明确可写的任务状态兜底
  const status = taskInfo.value?.status
  if (status === 'PUBLISHED') return ['保存草稿', '提交切分'].includes(action)
  if (status === 'CUTTING_CONFIRMED') return ['保存草稿', '提交标注和图示'].includes(action)
  if (status === 'REOPENED') return action === reopenAction
  return false
}
const roundSubmitLabel = computed(() => {
  if (isReopened.value) return reopenAction
  return effectiveRound.value === 'CUTTING' ? '提交切分' : '提交标注和图示'
})
// REOPENED 只有“继续修改并重新提交”一个写动作，草稿保存沿用该动作
const canSaveDraft = computed(() => !readOnly.value
  && (allows('保存草稿') || isReopened.value))
const submitButtonText = computed(() => {
  if (!readOnly.value) return roundSubmitLabel.value
  if (overdue.value) return '已逾期（只读）'
  if (submitted.value) return '已提交（只读）'
  return '只读'
})
function canSubmitRound(value) {
  if (readOnly.value) return false
  if (isReopened.value && value === effectiveRound.value) return true
  if (actionsKnown.value) {
    const label = value === 'CUTTING' ? '提交切分' : '提交标注和图示'
    return allowedActions.value.includes(label)
  }
  const status = taskInfo.value?.status
  if (status === 'PUBLISHED') return value === 'CUTTING'
  if (status === 'CUTTING_CONFIRMED') return value === 'STRUCTURED'
  return false
}
const canSubmit = computed(() => canSubmitRound(effectiveRound.value))
const canEdit = computed(() => {
  if (readOnly.value) return false
  if (isReopened.value) return true
  if (!actionsKnown.value) {
    const status = taskInfo.value?.status
    return status === 'PUBLISHED' || status === 'CUTTING_CONFIRMED'
  }
  return allowedActions.value.some((action) =>
    ['保存草稿', '提交切分', '提交标注和图示', reopenAction].includes(action)
  )
})
const actionBlockedReason = computed(() => {
  if (readOnly.value || canEdit.value) return ''
  if (overdue.value) return '已过截止时间，仅供查看'
  const status = taskInfo.value?.status
  if (status === 'DRAFT') return '任务尚未发布，不能进行标注'
  if (status === 'WITHDRAWN') return '任务已撤回，不能进行标注'
  if (status === 'CUTTING_PENDING') return '切分已提交，等待汇总或裁定'
  if (status === 'STRUCTURED_PENDING') return '标注已提交，等待裁定或确认'
  if (status === 'CONFIRMED') return '任务已确认，仅供查看'
  return '当前任务状态不可编辑，仅供查看'
})

// 选择任务
const pickerTasks = ref([])
const pickerLoading = ref(false)
// 标注任务页是标注员的统一任务中心：顶部页签与工作台语义分组保持一致。
const PICKER_TAB_DEFS = [
  { key: 'todo', label: '待我标注', match: isAnnotatorTodoRow },
  { key: 'submitted', label: '已提交待处理', match: isAnnotatorSubmittedWaitingRow },
  { key: 'confirmed', label: '已完成', match: isConfirmedRow },
  { key: 'overdue', label: '已逾期', match: isAnnotatorOverdueRow },
  { key: 'all', label: '全部', match: () => true }
]
const PICKER_TAB_ALIASES = {
  'annotator-todo': 'todo',
  'annotator-submitted': 'submitted',
  'annotator-confirmed': 'confirmed',
  'annotator-overdue': 'overdue'
}
function resolvePickerTab(value) {
  const key = String(value || '').trim()
  const mapped = PICKER_TAB_ALIASES[key] || key
  return PICKER_TAB_DEFS.some((item) => item.key === mapped) ? mapped : 'todo'
}
const pickerTab = computed(() => resolvePickerTab(route.query.tab || route.query.preset))
// 选择页只列未撤回/未草稿任务，各页签共享同一份数据，避免重复请求和口径漂移。
const pickerRows = computed(() => presentTasks(pickerTasks.value, { identity: 'ANNOTATOR' })
  .filter((row) => {
    const raw = row.raw || {}
    const p = String(raw.phase || row.phase || '').toUpperCase()
    return !['WITHDRAWN', 'DRAFT'].includes(p) && !['WITHDRAWN', 'DRAFT'].includes(row.status)
  }))
const pickerTabRows = computed(() => {
  const groups = { todo: [], submitted: [], confirmed: [], overdue: [], all: pickerRows.value }
  for (const row of pickerRows.value) {
    if (isAnnotatorTodoRow(row)) groups.todo.push(row)
    if (isAnnotatorSubmittedWaitingRow(row)) groups.submitted.push(row)
    if (isConfirmedRow(row)) groups.confirmed.push(row)
    if (isAnnotatorOverdueRow(row)) groups.overdue.push(row)
  }
  return groups
})
const pickerTabs = computed(() => PICKER_TAB_DEFS.map((tab) => ({
  ...tab,
  count: pickerTabRows.value[tab.key]?.length || 0
})))
const currentPickerRows = computed(() => pickerTabRows.value[pickerTab.value] || [])
const pickerKeyword = ref('')
const pickerPage = ref(1)
const PICKER_PAGE_SIZE = 10
const filteredPickerRows = computed(() => {
  const keyword = pickerKeyword.value.trim().toLowerCase()
  if (!keyword) return currentPickerRows.value
  return currentPickerRows.value.filter((row) => [row.name, row.documentText, row.currentRoundLabel, row.statusLabel, row.mySubmissionLabel]
    .filter(Boolean).join(' ').toLowerCase().includes(keyword))
})
const pagedPickerRows = computed(() => {
  const start = (pickerPage.value - 1) * PICKER_PAGE_SIZE
  return filteredPickerRows.value.slice(start, start + PICKER_PAGE_SIZE)
})
function setPickerTab(key) {
  if (key === pickerTab.value) return
  router.replace({ path: '/annotate', query: { tab: key } })
}
watch(pickerKeyword, () => { pickerPage.value = 1 })
watch(() => [route.query.tab, route.query.preset], () => {
  pickerKeyword.value = ''
  pickerPage.value = 1
})

const PROP_CODES = computed(() => new Set(guideContent.value.props.map((item) => item.code)))
const isProp = (t) => PROP_CODES.value.has(t)

function baseType(t) {
  if (!t) return ''
  if (['SF', 'GF'].includes(t)) return t
  if (t === 'SM' || t === 'SM-C') return 'SM'
  if (t.startsWith('GM')) return 'GM'
  return t
}
function subtypeOptions(t) {
  return subtypeItems(guideContent.value, baseType(t))
}
function typeName(t) {
  return guideTypeName(guideContent.value, t)
}
function relationName(t) {
  return guideRelationName(guideContent.value, t)
}

// —— 兼容历史/不完整标注内容 ——
function asArray(value) {
  return Array.isArray(value) ? value : []
}
function textValue(value) {
  return value == null ? '' : String(value)
}
function numberOrNull(value) {
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}
// 历史提交可能只有 {id,start,end} 而没有 text，用文书原文按位置回填
function normalizeTextRows(raw, sourceText, idPrefix) {
  return asArray(raw).map((item, index) => {
    const row = item && typeof item === 'object' ? item : {}
    const start = numberOrNull(row.start)
    const end = numberOrNull(row.end)
    let text = textValue(row.text)
    if (!text && sourceText && start !== null && end !== null && end > start) {
      text = sourceText.slice(start, end)
    }
    return {
      ...row,
      id: row.id || idPrefix + (index + 1),
      text,
      type: row.type || ''
    }
  })
}
function normalizeDiagramList(raw) {
  return asArray(raw).map((item, index) => {
    const dg = item && typeof item === 'object' ? item : {}
    return {
      ...dg,
      id: dg.id || 'dg' + (index + 1),
      title: dg.title || '论证图示',
      nodes: asArray(dg.nodes),
      relNodes: asArray(dg.relNodes),
      edges: asArray(dg.edges)
    }
  })
}
function resetWorkbenchContent() {
  pieces.value = []
  segments.value = []
  relations.value = []
  diagram.value = []
  origDiagram.value = []
  submitted.value = false
}
function failLoad(message) {
  ai.resetToSite()
  loadError.value = message
  ElMessage.error(message)
}

async function loadPicker() {
  pickerLoading.value = true
  try {
    const result = await fetchAllMyTasks()
    pickerTasks.value = result?.tasks || []
  } catch (e) {
    pickerTasks.value = []
  } finally {
    pickerLoading.value = false
  }
}

async function loadReturnReason(targetTaskId = taskId.value) {
  const task = taskInfo.value
  if (!task) return
  if (task.myReturnReason) {
    returnReason.value = String(task.myReturnReason)
    return
  }
  if (!targetTaskId) return
  try {
    const progress = await taskApi.progress(targetTaskId, { silent: true })
    if (targetTaskId !== taskId.value) return
    const list = Array.isArray(progress?.annotators) ? progress.annotators : []
    const mine = list.find((item) => String(item?.id || item?.annotatorId || '') === String(auth.accountId || ''))
    returnReason.value = String(progress?.myReturnReason || mine?.returnReason || '')
  } catch (e) {
    // 退回原因只是辅助提示，读取失败不阻塞修改与重交
  }
}

async function load() {
  loadError.value = ''
  returnReason.value = ''
  returnedFromLoad.value = false
  // 切换任务/文书或重新加载时清空本地应用事件去重集合
  aiAppliedReported.clear()
  // 同一组件内切换任务/文书（或重新加载）时丢弃旧页面尚未返回的 AI 请求与工具调用
  ai.cancelSend(false)
  if (needPicker.value) {
    await ai.resetToSite()
    await loadPicker()
    return
  }
  if (missingDocument.value) {
    // 多文书任务只带 taskId 时，自动补上任务下第一篇文书；任务不存在/已撤回则明确报错。
    loading.value = true
    try {
      const taskRes = await taskApi.detail(taskId.value, { silent: true }).catch(() => null)
      if (!taskRes) {
        failLoad('任务不存在或无权访问，请重新选择')
        return
      }
      if (isWithdrawnTask(taskRes)) {
        failLoad('任务已撤回，无法继续标注')
        return
      }
      taskInfo.value = taskRes
      const first = documentOptions.value[0]?.id
      if (first) {
        router.replace({ query: { ...route.query, documentId: first } })
        return
      }
      failLoad('任务没有可用的文书，请重新选择')
    } finally {
      loading.value = false
    }
    return
  }
  loading.value = true
  try {
    // 先校验任务/文书，再加载标注内容；所有校验请求静默失败，只提示一次。
    let taskRes = null
    try {
      taskRes = await taskApi.detail(taskId.value, { silent: true })
    } catch (e) {
      taskRes = null
    }
    if (!taskRes) {
      resetWorkbenchContent()
      taskInfo.value = null
      failLoad('任务不存在或无权访问，请重新选择')
      return
    }
    taskInfo.value = taskRes
    if (isWithdrawnTask(taskRes)) {
      resetWorkbenchContent()
      ai.resetToSite()
      failLoad('任务已撤回，无法继续标注')
      return
    }
    ai.setScope('TASK', taskId.value, taskRes.name || '')

    let docRes = null
    try {
      docRes = await documentApi.detail(documentId.value, { silent: true })
    } catch (e) {
      docRes = null
    }
    if (!docRes) {
      resetWorkbenchContent()
      failLoad('文书不存在或不属于该任务，请重新选择')
      return
    }
    doc.value = docRes

    let annRes = null
    try {
      annRes = await annotationApi.load(taskId.value, documentId.value, { silent: true })
    } catch (e) {
      resetWorkbenchContent()
      failLoad(e?.message || '标注数据加载失败，请重新选择')
      return
    }
    const content = annRes.content || {}
    const hasContent = asArray(content.segments).length > 0
      || asArray(content.relations).length > 0
      || asArray(content.diagram).length > 0
    if (!annRes.round && !hasContent) {
      resetWorkbenchContent()
      failLoad('当前文书没有可标注的轮次或不属于该任务，请重新选择')
      return
    }

    const guideRes = await annotationApi
      .guide(taskId.value, { silent: true })
      .catch(() => null)

    const sourceText = docRes.reasonText || docRes.content
      || asArray(content.pieces).map((p) => textValue(p?.text)).join('')
    pieces.value = normalizeTextRows(content.pieces, sourceText, 's')
    segments.value = normalizeTextRows(content.segments, sourceText, 'P')
    // 免切分流程（DIRECT_STRUCTURED）不展示切分页：若后端/Mock 未预置段落，按句自动生成初始段落
    if (!normalizeWorkflow(taskRes?.workflow).cuttingRequired && segments.value.length === 0 && sourceText.trim()) {
      const parts = splitSentences(sourceText)
      if (parts.length > 0) {
        segments.value = parts.map((text, index) => ({ id: 'P' + (index + 1), text, type: '' }))
        if (pieces.value.length === 0) {
          pieces.value = parts.map((text, index) => ({ id: 's' + (index + 1), text }))
        }
      }
    }
    syncSegmentRanges()
    renumberParts()
    relations.value = asArray(content.relations)
    diagram.value = normalizeDiagramList(content.diagram)
    origDiagram.value = JSON.parse(JSON.stringify(diagram.value))
    submitted.value = !!annRes.submitted
    returnedFromLoad.value = taskRes?.returned === true
      || taskRes?.mySubmissionStatus === 'RETURNED'
      || annRes?.returned === true
      || annRes?.mySubmissionStatus === 'RETURNED'
    returnReason.value = String(taskRes?.myReturnReason || annRes?.myReturnReason || '')
    if (annRes.round === 'CUTTING' || annRes.round === 'STRUCTURED') {
      round.value = annRes.round
    }
    actionsLoaded.value = Array.isArray(annRes.allowedActions)
    allowedActions.value = actionsLoaded.value ? [...annRes.allowedActions] : []

    if (guideRes) {
      guideInfo.value = {
        version: guideRes.version || guideInfo.value.version,
        scope: guideRes.scope || '全部任务',
        confirmed: !!guideRes.confirmed
      }
      guideContent.value = normalizeGuideContent(guideRes)
    } else if (taskRes?.guideVersion) {
      guideInfo.value = { ...guideInfo.value, version: taskRes.guideVersion }
    }

    // 任务详情缺失时也尝试查询最终版本，避免只读状态漏判
    const needCheckFinal = taskRes.status === 'CONFIRMED'
    if (needCheckFinal && documentId.value) {
      finalInfo.value = await adjudicationApi
        .final({ taskId: taskId.value, documentId: documentId.value }, { silent: true })
        .catch(() => null)
    } else {
      finalInfo.value = null
    }
    await loadAiWorkspace()
    markClean()
    if (isReturnedTask.value && !returnReason.value) {
      await loadReturnReason(taskId.value)
    }
  } catch (e) {
    if (!loadError.value) failLoad(e?.message || '标注数据加载失败，请重新选择')
  } finally {
    loading.value = false
  }
}

function onBeforeUnload(event) {
  if (!isDirty.value || readOnly.value || !canEdit.value) return
  event.preventDefault()
  event.returnValue = ''
  return ''
}

function onKeydown(event) {
  if ((event.ctrlKey || event.metaKey) && String(event.key).toLowerCase() === 's') {
    event.preventDefault()
    if (!readOnly.value && canEdit.value && canSaveDraft.value) saveDraft()
  }
}

// 站内离开提醒：未保存的标注先确认，避免用户重开任务后才发现草稿没保存。
function confirmLeave(next) {
  if (!isDirty.value || readOnly.value || !canEdit.value) return next()
  ElMessageBox.confirm(
    '当前标注还有未保存的修改，离开将丢失。建议先留在本页保存草稿。',
    '离开标注页',
    { type: 'warning', confirmButtonText: '仍然离开', cancelButtonText: '留在本页' }
  ).then(() => next()).catch(() => next(false))
}
onBeforeRouteLeave((to, from, next) => confirmLeave(next))
// 同一路由切换文书（query 变化）也会重新加载，必须同样拦住。
onBeforeRouteUpdate((to, from, next) => confirmLeave(next))

onMounted(() => {
  clock = setInterval(() => { now.value = Date.now() }, 30000)
  window.addEventListener('beforeunload', onBeforeUnload)
  window.addEventListener('keydown', onKeydown)
  installAiToolHandlers()
  ai.registerPageContextProvider('annotate', annotatePageContext)
  load()
})
onUnmounted(() => {
  if (clock) clearInterval(clock)
  clock = null
  window.removeEventListener('beforeunload', onBeforeUnload)
  window.removeEventListener('keydown', onKeydown)
  ai.removePageContextProvider('annotate')
  ai.removeToolHandler('set_ai_cutting_column')
  ai.removeToolHandler('set_ai_element_column')
  ai.removeToolHandler('set_ai_relation_column')
  ai.resetToSite()
})
watch([taskId, documentId], load)
watch(effectiveRound, (r) => { activeTab.value = r === 'CUTTING' ? 'cut' : 'elements' })

function enterTask(task) {
  const fallbackDocument = Array.isArray(task.documentIds) && task.documentIds.length
    ? task.documentIds[0]
    : (Array.isArray(task.documents) && task.documents.length
      ? (task.documents[0]?.id || task.documents[0]?.documentId || '')
      : '')
  const targetDocument = task.documentId || fallbackDocument
  router.push({ path: '/annotate', query: { taskId: task.id, ...(targetDocument ? { documentId: targetDocument } : {}) } })
}
function goPicker() {
  router.push({ path: '/annotate' })
}

// —— 切分 ——
const selected = ref([])
// 结构化标注页：原文矩形框与右侧要素/关系/图示的联动高亮
const activeSegmentId = ref('')
function selectStructuredSegment(id) {
  if (!id) return
  activeSegmentId.value = activeSegmentId.value === id ? '' : id
}
function toggleSelect(id) {
  if (!canEdit.value) return
  const i = selected.value.indexOf(id)
  if (i >= 0) selected.value.splice(i, 1)
  else selected.value.push(id)
}
function renumber() {
  segments.value.forEach((s, i) => { s.id = 'P' + (i + 1) })
}
const SENTENCE_END = new Set(['。', '！', '？', '；', '!', '?', ';', '…'])
const PUNCTUATION = new Set([...SENTENCE_END, '，', '、', '：', ',', ':', '—'])
const CLOSERS = new Set(['”', '’', '」', '』', '）', ')', '】', '》', '"', "'"])
function splitSentences(text) {
  const source = String(text || '').replace(/\r\n?/g, '\n')
  const parts = []
  let current = ''
  const flush = () => {
    const value = current.trim()
    if (value) parts.push(value)
    current = ''
  }
  for (let i = 0; i < source.length; i++) {
    const ch = source[i]
    if (ch === '\n') { flush(); continue }
    current += ch
    // 连续标点（如“？！”）作为整体，在最后一个标点后切分
    if (SENTENCE_END.has(ch) && !SENTENCE_END.has(source[i + 1] || '')) flush()
  }
  flush()
  return parts
}
function splitAtPunctuation(text) {
  const source = String(text || '')
  const parts = []
  let current = ''
  for (let i = 0; i < source.length; i++) {
    const ch = source[i]
    current += ch
    if (!PUNCTUATION.has(ch)) continue
    while (i + 1 < source.length && CLOSERS.has(source[i + 1])) {
      current += source[++i]
    }
    if (current.trim()) parts.push(current)
    current = ''
  }
  if (current.trim()) parts.push(current)
  return parts
}
function splitAtSentenceEnd(text) {
  const source = String(text || '')
  const parts = []
  let current = ''
  let inQuote = false
  for (let i = 0; i < source.length; i++) {
    const ch = source[i]
    if (ch === '“' || ch === '「') inQuote = true
    current += ch
    if (ch === '”' || ch === '」') { inQuote = false; continue }
    if (ch === '"') { inQuote = !inQuote; continue }
    if (inQuote || !SENTENCE_END.has(ch)) continue
    while (i + 1 < source.length && CLOSERS.has(source[i + 1])) {
      current += source[++i]
    }
    if (current.trim()) parts.push(current)
    current = ''
  }
  if (current.trim()) parts.push(current)
  return parts
}
// 后端要求每句句号/分号后都有切分点；这里提前标出还没断开的段落
function hasUncutSentence(text) {
  const source = String(text || '')
  let inQuote = false
  for (let i = 0; i < source.length; i++) {
    const ch = source[i]
    if (ch === '“' || ch === '「') { inQuote = true; continue }
    if (ch === '”' || ch === '」') { inQuote = false; continue }
    if (ch === '"') { inQuote = !inQuote; continue }
    if (inQuote) continue
    if ((ch === '。' || ch === '；' || ch === ';') && i + 1 < source.length) return true
  }
  return false
}
// 按句号/分号切分全文（按钮位于原文上方）：显式点击才执行，已有段落时先确认再覆盖
async function autoSegment() {
  if (!canEdit.value) return
  if (segments.value.length) {
    try {
      await ElMessageBox.confirm(
        '将按句号/分号重新切分全文并覆盖当前段落（原有关系与图示会清空），是否继续？',
        '按句号/分号切分',
        { type: 'warning', confirmButtonText: '重新切分', cancelButtonText: '取消' }
      )
    } catch (e) {
      return
    }
  }
  const source = doc.value?.reasonText || doc.value?.content || ''
  const parts = splitSentences(source)
  if (parts.length === 0) {
    ElMessage.warning('原文为空或没有可切分的内容')
    return
  }
  const hadRelations = relations.value.length > 0 || diagram.value.length > 0
  let cursor = 0
  segments.value = parts.map((text, index) => {
    const found = source.indexOf(text, cursor)
    const start = found >= 0 ? found : cursor
    const end = Math.min(source.length, start + text.length)
    cursor = end
    return { id: 'P' + (index + 1), text, type: '', cutReason: '', start, end }
  })
  // pieces 与段落使用同一份文本，保证切分点与原文长度一致
  pieces.value = parts.map((text, index) => ({ id: 's' + (index + 1), text }))
  relations.value = []
  diagram.value = []
  selected.value = []
  clearPaperSelection()
  ElMessage.success(hadRelations
    ? `已按句号/分号切分为 ${parts.length} 个段落，原有关系与图示已清空`
    : `已按句号/分号切分为 ${parts.length} 个段落`)
}
function mergeSegments() {
  if (!canEdit.value) return
  if (selected.value.length !== 2) { ElMessage.warning('请选择两个相邻段落进行合并'); return }
  const idx = selected.value.map((id) => segments.value.findIndex((s) => s.id === id)).sort((a, b) => a - b)
  if (idx[1] - idx[0] !== 1) { ElMessage.warning('请选择相邻的两个段落'); return }
  const a = segments.value[idx[0]]
  const b = segments.value[idx[1]]
  a.text = a.text + b.text
  a.type = ''
  segments.value.splice(idx[1], 1)
  renumber()
  syncSegmentRanges()
  selected.value = []
  ElMessage.warning('段落已重排，请检查已建立的关系是否受影响')
}

// 自由拆分：可以把光标放在任意位置，或直接插入换行一次拆成多段
const splitDialogVisible = ref(false)
const splitDialogText = ref('')
const splitTargetId = ref('')
const splitCursor = ref(0)

function firstSentenceCut(text) {
  for (let i = 0; i < text.length; i++) {
    if (SENTENCE_END.has(text[i]) && i + 1 < text.length) return i + 1
  }
  for (let i = 0; i < text.length; i++) {
    if (PUNCTUATION.has(text[i]) && i + 1 < text.length) return i + 1
  }
  return Math.floor(text.length / 2)
}
function openSplitDialog() {
  if (!canEdit.value) return
  if (selected.value.length !== 1) { ElMessage.warning('请选择一个段落进行拆分'); return }
  const seg = segments.value.find((s) => s.id === selected.value[0])
  if (!seg) return
  splitTargetId.value = seg.id
  splitDialogText.value = seg.text
  splitCursor.value = firstSentenceCut(seg.text)
  splitDialogVisible.value = true
}
function updateSplitCursor(event) {
  splitCursor.value = Number(event?.target?.selectionStart ?? 0)
}
function applySplitParts(parts) {
  if (!canEdit.value) return
  const values = (parts || []).map((v) => String(v).trim()).filter(Boolean)
  if (values.length < 2) {
    ElMessage.warning('没有产生新的段落，请检查拆分位置')
    return
  }
  const idx = segments.value.findIndex((s) => s.id === splitTargetId.value)
  if (idx < 0) return
  const news = values.map((text) => ({ id: '', text, type: '' }))
  segments.value.splice(idx, 1, ...news)
  renumber()
  syncSegmentRanges()
  selected.value = []
  splitDialogVisible.value = false
  ElMessage.warning('段落已重排，请检查已建立的关系是否受影响')
}
function applySplitAtCursor() {
  const text = splitDialogText.value
  const pos = splitCursor.value
  if (pos <= 0 || pos >= text.length) {
    ElMessage.warning('请先在文本框中点选一个拆分位置')
    return
  }
  applySplitParts([text.slice(0, pos), text.slice(pos)])
}
function applySplitByPunctuation() {
  applySplitParts(splitAtPunctuation(splitDialogText.value))
}
function applySplitByLines() {
  applySplitParts(splitDialogText.value.split(/\r?\n/))
}
// 一键把每个段落内部所有句号/分号后补齐切分点，解决“存在未切分位置”
function completeSentenceCuts() {
  if (!canEdit.value) return
  const next = []
  let changed = false
  for (const seg of segments.value) {
    const parts = splitAtSentenceEnd(seg.text)
    if (parts.length > 1) {
      changed = true
      for (const text of parts) next.push({ id: '', text, type: '' })
    } else {
      next.push(seg)
    }
  }
  if (!changed) {
    ElMessage.info('当前段落在句号/分号后都已断开，不需要补齐')
    return
  }
  segments.value = next
  renumber()
  syncSegmentRanges()
  selected.value = []
  relations.value = []
  diagram.value = []
  ElMessage.warning('已按句号/分号补齐切分，原有关系与图示已清空，请重新建立')
}

// —— 要素 ——
function onBaseChange(seg, base) {
  if (!canEdit.value) return
  if (!base) { seg.type = ''; return }
  if (base === 'GM') seg.type = 'GM-L'
  else if (base === 'SM') seg.type = 'SM'
  else seg.type = base
}

// —— 关系 ——
const propositions = computed(() => segments.value.filter((s) => isProp(s.type)))
const relForm = reactive({ type: 'S', src: '', dst: '', multi: [] })
function pNum(id) { return parseInt(String(id).replace(/\D/g, ''), 10) || 0 }
function briefSegmentText(text) {
  const clean = String(text || '').replace(/\s+/g, ' ').trim()
  if (!clean) return '（空）'
  if (clean.length <= 18) return clean
  return `${clean.slice(0, 10)}…${clean.slice(-7)}`
}
function propositionOptionLabel(proposition) {
  return `${proposition.id}「${briefSegmentText(proposition.text)}」`
}
function relationTypeCode(relation) {
  const raw = relation?.type || String(relation?.formal || '').match(/^\s*([A-Za-z]+)/)?.[1] || ''
  return String(raw).trim().toUpperCase()
}
function relationWord(relation) {
  return relationName(relationTypeCode(relation))
}
function relationMemberIds(relation) {
  if (Array.isArray(relation?.members)) {
    const list = relation.members.map((item) => String(item || '').trim()).filter(Boolean)
    if (list.length) return list
  }
  const match = String(relation?.formal || '').match(/\(([^)]*)\)/)
  if (!match) return []
  return match[1].split(/[,，、\s]+/).map((item) => item.trim()).filter(Boolean)
}
function relationCategory(type) {
  const value = String(type || '').trim().toUpperCase()
  if (['SF', 'SM', 'SM-C'].includes(value)) return 'individual'
  if (value === 'GF' || value === 'GM' || value.startsWith('GM-')) return 'general'
  return ''
}
function buildFormal() {
  const f = relForm
  if (['S', 'A', 'M'].includes(f.type)) return `${f.type}(${f.src}, ${f.dst})`
  const sorted = [...f.multi].sort((a, b) => pNum(a) - pNum(b))
  return `${f.type}(${sorted.join(', ')})`
}
function addRelation() {
  if (!canEdit.value) return
  const f = relForm
  if (['S', 'A', 'M'].includes(f.type) && (!f.src || !f.dst)) { ElMessage.warning('请选择两个命题'); return }
  if (['S', 'A', 'M'].includes(f.type) && f.src === f.dst) { ElMessage.warning('不能选择同一个段落'); return }
  if (f.type === 'M') {
    const src = segments.value.find((s) => s.id === f.src)
    const dst = segments.value.find((s) => s.id === f.dst)
    if (relationCategory(src?.type) !== 'individual' || relationCategory(dst?.type) !== 'general') {
      ElMessage.warning('匹配关系 M 需要“个别判断 → 一般判断”，请检查两个命题的类型与顺序')
      return
    }
  }
  if (['J', 'I'].includes(f.type) && f.multi.length < 2) { ElMessage.warning('请至少选择两个命题'); return }
  const members = ['J', 'I'].includes(f.type) ? [...f.multi].sort((a, b) => pNum(a) - pNum(b)) : [f.src, f.dst]
  relations.value.push({ id: 'R' + (relations.value.length + 1), type: f.type, members, formal: buildFormal() })
  relForm.src = ''; relForm.dst = ''; relForm.multi = []
}
function deleteRelation(id) {
  if (!canEdit.value) return
  relations.value = relations.value.filter((r) => r.id !== id)
  relations.value.forEach((r, i) => { r.id = 'R' + (i + 1) })
  ElMessage.warning('已删除并重新编号，请检查嵌套关系的影响')
}

// —— 图示 ——
function autoLayout(rels, segs) {
  const propSet = new Set()
  const expand = (id) => {
    if (id.startsWith('P')) { propSet.add(id); return [id] }
    const r = rels.find((x) => x.id === id)
    if (r) return r.members.flatMap((m) => expand(m))
    return []
  }
  const membersByRelation = rels.map(r => r.members.map(m => expand(m)[0]).filter(Boolean))
  const props = [...propSet].sort((a, b) => pNum(a) - pNum(b))
  const typeOf = Object.fromEntries((segs || []).map((s) => [s.id, s.type || '']))
  const posMap = new Map()
  const columns = props.length === 4 ? 2 : 3
  const gapX = 328
  const gapY = 282
  // 同一排的命题靠近上一排与它相连的命题，减少交叉。这里只改新图的坐标。
  for (let i = 0; i < props.length; i += columns) {
    const row = props.slice(i, i + columns)
    const points = row.map((id, index) => {
      const parents = membersByRelation.filter(ids => ids.includes(id))
        .flatMap(ids => ids.map(other => posMap.get(other))).filter(Boolean)
      const preferred = parents.length
        ? parents.reduce((sum, n) => sum + n.x, 0) / parents.length
        : 220 + (index + (columns - row.length) / 2) * gapX
      return { id, preferred }
    }).sort((a, b) => a.preferred - b.preferred)
    let left = 220
    points.forEach(({ id, preferred }, index) => {
      const right = 220 + (columns - row.length + index) * gapX
      const x = Math.round(Math.min(right, Math.max(left, preferred)))
      const node = { id, type: typeOf[id] || '', x, y: 180 + (i / columns) * gapY }
      posMap.set(id, node)
      left = x + gapX
    })
  }
  const nodes = props.map(id => posMap.get(id))
  const relNodes = []
  const edges = []
  rels.forEach((r, i) => {
    const members = membersByRelation[i]
    if (members.length === 0) return
    const points = members.map(id => posMap.get(id))
    const first = points[0]
    const otherRow = points.find(n => n.y !== first.y)
    const center = points.reduce((sum, n) => sum + n.x, 0) / points.length
    let x = otherRow ? first.x : Math.round(center)
    let y = first.y
    const occupied = () => relNodes.some(n => n.y === y && Math.abs(n.x - x) < 48)
    if (otherRow) {
      y += Math.sign(otherRow.y - first.y) * gapY / 2
    } else if (points.length !== 2 || occupied() || nodes.some(n => n.y === y && Math.abs(n.x - x) < 155)) {
      y -= gapY / 2
    }
    // 相同起点的多条关系在行间分开，保留每个关系节点的独立拖动区域。
    while (occupied()) x += 52
    const rid = r.id || ('R' + (i + 1))
    const kind = r.type === 'S' ? 'support' : r.type === 'A' ? 'attack' : 'plus'
    relNodes.push({ id: rid, kind, type: r.type, x, y })
    members.forEach((m) => edges.push({ from: m, to: rid, type: r.type, arrow: false }))
    if (['S', 'A', 'M'].includes(r.type) && members.length >= 2) {
      edges.push({ from: rid, to: members[1], type: r.type, arrow: true })
    }
  })
  return [{ id: 'auto', title: '论证图示（自动布局）', layoutVersion: 2, nodes, relNodes, edges }]
}
async function regenerate() {
  if (!canEdit.value) return
  try {
    await ElMessageBox.confirm('重新生成会覆盖当前手工布局，是否继续？', '提示', { type: 'warning' })
  } catch (e) { return }
  diagram.value = autoLayout(relations.value, segments.value)
  ElMessage.success('已重新生成')
}
function onDiagramChange(value) {
  diagram.value = value
}

// —— 提交 / 保存 ——
// 汇总所有未完成项：提交前一次性告知，避免用户反复试错
function collectProblems(target) {
  const problems = []
  if (target === 'CUTTING' && !cuttingRequired.value) return problems
  if (segments.value.length === 0) {
    problems.push('尚未切分：请先点击「按标点自动生成段落」，或拆分/合并出至少一个段落')
    return problems
  }
  const blank = segments.value
    .filter((s) => !String(s.text || '').trim())
    .map((s) => s.id)
  if (blank.length) problems.push(`存在空段落：${blank.join('、')}，请先合并或拆分调整`)
  if (target === 'CUTTING') {
    const source = cutSourceText.value || ''
    if (source) {
      const ranges = segments.value
        .map((segment) => ({ start: Number(segment.start), end: Number(segment.end) }))
        .filter((range) => Number.isFinite(range.start) && Number.isFinite(range.end) && range.end > range.start)
        .sort((a, b) => a.start - b.start)
      let cursor = 0
      let gapCount = 0
      for (const range of ranges) {
        if (range.start > cursor && source.slice(cursor, range.start).trim()) gapCount++
        cursor = Math.max(cursor, range.end)
      }
      if (cursor < source.length && source.slice(cursor).trim()) gapCount++
      if (gapCount > 0) {
        problems.push(`尚有 ${gapCount} 处原文尚未切分，请在原文中拖选后点击「确认切分」，或点击原文上方「按句号 / 分号切分」`)
      }
    }
    const uncut = segments.value.filter((s) => hasUncutSentence(s.text)).map((s) => s.id)
    if (uncut.length) problems.push(`以下段落内部还有句号或分号，必须继续拆分：${uncut.join('、')}`)
    return problems
  }
  const untyped = segments.value.filter((s) => !s.type).map((s) => s.id)
  if (untyped.length) problems.push(`存在未标注要素类型的段落：${untyped.join('、')}`)
  if (propositions.value.length === 0) problems.push('请至少将一个段落标注为命题要素')
  if (relations.value.length === 0) problems.push('存在命题但尚未建立关系，请先在「关系」页添加关系')
  if (diagram.value.length === 0) problems.push('请先在「图示」页点击「重新生成」生成论证图示')
  return problems
}

function escapeHtml(text) {
  return String(text).replace(/[&<>"']/g, (ch) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[ch]))
}

function showProblems(problems) {
  problemList.value = problems.slice()
  problemVisible.value = true
}

function goProblemTab(tab) {
  activeTab.value = tab
  problemVisible.value = false
}

async function saveDraft() {
  if (savingDraft.value) return
  if (readOnly.value) { ElMessage.warning('当前为只读状态，不能保存草稿'); return }
  if (!guideInfo.value.confirmed) { guideBlocked(); return }
  if (!canSaveDraft.value) { ElMessage.warning('当前任务状态不能保存草稿'); return }
  savingDraft.value = true
  try {
    await annotationApi.saveDraft({ taskId: taskId.value, documentId: documentId.value, round: effectiveRound.value, pieces: pieces.value, segments: segments.value, relations: relations.value, diagram: diagram.value })
    markClean()
    ElMessage.success('草稿已保存')
  } catch (e) {
    // 拦截器已提示错误，保留当前页面可编辑状态
  } finally {
    savingDraft.value = false
  }
}
async function submit() {
  if (submitting.value) return
  // 轮次以 load 返回为准；DIRECT_STRUCTURED 固定按标注轮提交
  const target = effectiveRound.value
  if (readOnly.value) { ElMessage.warning('当前为只读状态，不能重复提交'); return }
  if (!guideInfo.value.confirmed) { guideBlocked(); return }
  if (!canSubmitRound(target)) {
    ElMessage.warning(target === 'CUTTING' ? '当前任务状态不能提交切分' : '当前任务状态不能提交标注和图示')
    return
  }
  const problems = collectProblems(target)
  if (problems.length) { await showProblems(problems); return }
  const title = isReopened.value
    ? reopenAction
    : (target === 'CUTTING' ? '提交切分' : '提交标注和图示')
  const tips = []
  if (target !== 'CUTTING') tips.push('本页结构、关系与图示将一并提交')
  tips.push(isReopened.value ? '提交后重新进入待裁定流程' : '提交后保持只读')
  try {
    await ElMessageBox.confirm(`${tips.join('；')}，是否继续？`, title, { type: 'warning' })
  } catch (e) { return }
  submitting.value = true
  try {
    await annotationApi.submit({
      taskId: taskId.value,
      documentId: documentId.value,
      round: target,
      requestId: 'req-' + Date.now(),
      pieces: pieces.value,
      segments: segments.value,
      relations: relations.value,
      diagram: diagram.value
    })
    submitted.value = true
    ElMessage.success(target === 'CUTTING' ? '切分已提交，当前为只读状态' : '标注和图示已提交，当前为只读状态')
    // 重新拉取提交后的权威内容与 allowedActions
    await load()
  } catch (e) {
    // 拦截器已提示错误；保持页面可编辑，避免未捕获的 Promise 异常
  } finally {
    submitting.value = false
  }
}

// —— AI 标注栏（独立于人工栏，只依据原文和指南生成） ——
const aiColumn = reactive({ segments: [], elements: [], relations: [], relationContext: '' })
// AI 标注建议埋点：本地记录已上报 APPLIED 的 suggestionId，避免重复请求
const aiAppliedReported = new Set()
let aiClientKeySeq = 0
const aiRunning = ref(false)
const aiElementRunning = ref(false)
const aiRelationRunning = ref(false)
const aiSelectedCutIndexes = ref([])
const aiElementsReady = computed(() => segments.value.length > 0
  && segments.value.every((segment) => String(segment.type || '').trim() !== ''))
const aiRelationsReady = computed(() => aiElementsReady.value && propositions.value.length >= 2)
const aiRelationContextKey = computed(() => segments.value
  .map((segment) => `${segment.id}:${String(segment.type || '').trim()}:${String(segment.reason || '').trim()}`)
  .join('|'))
watch(aiRelationContextKey, (next) => {
  if (aiColumn.relations.length && aiColumn.relationContext && aiColumn.relationContext !== next) {
    aiColumn.relations = []
    aiColumn.relationContext = ''
  }
})
let draggedAiCuts = null

const cutSourceText = computed(() => doc.value?.reasonText || doc.value?.content
  || pieces.value.map((p) => p.text || '').join(''))

function syncSegmentRanges() {
  const source = cutSourceText.value || ''
  let cursor = 0
  segments.value.forEach((segment) => {
    const text = String(segment.text || '')
    let start = Number.isFinite(Number(segment.start)) ? Number(segment.start) : NaN
    let end = Number.isFinite(Number(segment.end)) ? Number(segment.end) : NaN
    if (!Number.isFinite(start) || !Number.isFinite(end) || end < start || source.slice(start, end) !== text) {
      const found = source.indexOf(text, cursor)
      if (found >= 0) {
        start = found
        end = found + text.length
      } else {
        start = cursor
        end = Math.min(source.length, start + text.length)
      }
    }
    segment.start = start
    segment.end = end
    cursor = end
  })
}

// 原文以“纸张”方式呈现；已切分片段用 span 标记，支持点击选中与直接拖选文字切分
const paperParts = computed(() => {
  const source = cutSourceText.value || ''
  if (!source) return []
  const ranges = segments.value
    .map((segment) => {
      const start = Number(segment.start)
      const end = Number(segment.end)
      return { segment, start, end }
    })
    .filter((range) => Number.isFinite(range.start) && Number.isFinite(range.end)
      && range.end > range.start && range.start < source.length)
    .sort((a, b) => a.start - b.start)
  const parts = []
  let cursor = 0
  for (const range of ranges) {
    const start = Math.max(cursor, Math.min(source.length, range.start))
    const end = Math.max(start, Math.min(source.length, range.end))
    if (start > cursor) {
      parts.push({ key: 'gap-' + cursor, text: source.slice(cursor, start), segment: null })
    }
    if (end > start) {
      parts.push({ key: range.segment.id + '-' + start, text: source.slice(start, end), segment: range.segment })
      cursor = end
    }
  }
  if (cursor < source.length) {
    parts.push({ key: 'gap-end', text: source.slice(cursor), segment: null })
  }
  return parts
})

function pointOffsetInRoot(root, node, offset) {
  if (!root) return 0
  if (node === root) {
    let sum = 0
    for (let i = 0; i < offset && i < root.childNodes.length; i++) {
      sum += root.childNodes[i].textContent?.length || 0
    }
    return sum
  }
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  let total = 0
  let current = walker.nextNode()
  while (current) {
    if (current === node) return total + Math.min(offset, current.textContent?.length || 0)
    total += current.textContent?.length || 0
    current = walker.nextNode()
  }
  return total
}

let suppressPaperClick = false

function clearPaperSelection() {
  pendingSelection.value = null
  const selection = window.getSelection?.()
  if (selection) selection.removeAllRanges()
}

function applySelectionRange(start, end) {
  if (!canEdit.value) return
  const source = cutSourceText.value || ''
  if (!Number.isFinite(start) || !Number.isFinite(end) || start < 0 || end > source.length || end <= start) return
  syncSegmentRanges()
  if (segments.value.some((segment) => Number(segment.start) === start && Number(segment.end) === end)) {
    clearPaperSelection()
    ElMessage.info('该片段已经切分')
    return
  }
  // 只新增用户选中的片段；前后未选中的原文保持原样，不自动生成段落。
  // 若选区与已有切分重叠，说明用户要重切该区域：移除被覆盖的旧切分，仅保留本次选区。
  const kept = segments.value.filter((segment) => {
    const segStart = Number(segment.start)
    const segEnd = Number(segment.end)
    if (!Number.isFinite(segStart) || !Number.isFinite(segEnd)) return true
    return segEnd <= start || segStart >= end
  })
  kept.push({
    id: '',
    text: source.slice(start, end),
    type: '',
    cutReason: '',
    start,
    end
  })
  segments.value = kept
  renumberParts()
  syncSegmentRanges()
  selected.value = []
  clearPaperSelection()
  const newIndex = segments.value.findIndex((segment) => Number(segment.start) === start && Number(segment.end) === end)
  ElMessage.success(newIndex >= 0
    ? `已切分为 P${newIndex + 1}（${end - start} 字）`
    : `已完成切分（共 ${segments.value.length} 段）`)
}

// 在原文中拖选文字后记录选区：切分轮可确认切分，所有轮次可引用到 AI / 任务讨论
function capturePaperSelection() {
  const selection = window.getSelection?.()
  if (!selection || selection.rangeCount === 0 || selection.isCollapsed) {
    pendingSelection.value = null
    return
  }
  const range = selection.getRangeAt(0)
  const root = paperBodyRef.value
  if (!root || !root.contains(range.commonAncestorContainer)) {
    pendingSelection.value = null
    return
  }
  let start = pointOffsetInRoot(root, range.startContainer, range.startOffset)
  let end = pointOffsetInRoot(root, range.endContainer, range.endOffset)
  if (start > end) [start, end] = [end, start]
  const source = cutSourceText.value || ''
  while (start < end && /\s/.test(source[start])) start++
  while (end > start && /\s/.test(source[end - 1])) end--
  if (end <= start) {
    pendingSelection.value = null
    return
  }
  if (canEdit.value && effectiveRound.value === 'CUTTING') {
    suppressPaperClick = true
    setTimeout(() => { suppressPaperClick = false }, 0)
  }
  const rect = range.getBoundingClientRect()
  const left = Math.min(Math.max(8, rect.left + rect.width / 2 - 108), Math.max(8, window.innerWidth - 232))
  const top = Math.max(8, rect.top - 46)
  pendingSelection.value = { start, end, text: source.slice(start, end), top, left }
}

function quoteSelectionAi() {
  const selection = pendingSelection.value
  if (!selection) return
  ai.quoteToAi({ text: selection.text, title: doc.value?.title || '' })
  clearPaperSelection()
}

function quoteSelectionChat() {
  const selection = pendingSelection.value
  if (!selection) return
  if (ai.scope.type !== 'TASK' || !ai.scope.id) {
    ElMessage.warning('请先进入具体任务后再引用到任务讨论')
    return
  }
  chat.setQuote({
    taskId: taskId.value,
    documentId: documentId.value,
    start: selection.start,
    end: selection.end,
    text: selection.text
  })
  ai.openTab('chat')
  clearPaperSelection()
}

function confirmPaperSelection() {
  const selection = pendingSelection.value
  if (!selection) return
  applySelectionRange(selection.start, selection.end)
}

function deleteSegment(id) {
  if (!canEdit.value) return
  const idx = segments.value.findIndex((segment) => segment.id === id)
  if (idx < 0) return
  segments.value.splice(idx, 1)
  renumberParts()
  syncSegmentRanges()
  selected.value = []
  clearPaperSelection()
  ElMessage.success('已删除该切分，可重新选择原文片段切分')
}

function onPaperSegmentClick(segment) {
  if (suppressPaperClick) {
    suppressPaperClick = false
    return
  }
  const selection = window.getSelection?.()
  if (selection && String(selection.toString() || '').trim()) return
  if (effectiveRound.value === 'CUTTING') {
    if (!canEdit.value) return
    toggleSelect(segment.id)
    return
  }
  if (effectiveRound.value === 'STRUCTURED') {
    selectStructuredSegment(segment.id)
  }
}

function renumberParts() {
  // 按要素在原文中的起始位置排序后统一分配 P1、P2…
  const indexed = segments.value.map((segment, index) => ({
    segment,
    index,
    start: Number(segment.start)
  }))
  indexed.sort((a, b) => {
    const aValid = Number.isFinite(a.start)
    const bValid = Number.isFinite(b.start)
    if (aValid && bValid && a.start !== b.start) return a.start - b.start
    if (aValid !== bValid) return aValid ? -1 : 1
    return a.index - b.index
  })
  segments.value = indexed.map((item) => item.segment)
  segments.value.forEach((segment, index) => { segment.id = 'P' + (index + 1) })
}

function humanRanges() {
  let cursor = 0
  return segments.value.map((segment) => {
    const text = String(segment.text || '')
    const start = Number.isFinite(Number(segment.start)) ? Number(segment.start) : cursor
    const end = start + text.length
    cursor = end
    return { segment, start, end, text }
  })
}

function normalizeAiCuts(cards) {
  const source = cutSourceText.value || ''
  let cursor = 0
  return (cards || []).filter(Boolean).map((card) => {
    const clean = String(card.text || '').trim()
    let start = source ? source.indexOf(clean, cursor) : -1
    if (start < 0) start = cursor
    const end = Math.min(source.length || (start + clean.length), start + clean.length)
    const text = source ? source.slice(start, end) : clean
    cursor = end
    return { text, start, end, cutReason: String(card.cutReason || '').trim() }
  }).filter((card) => card.text)
}

function nextAiClientKey(action) {
  aiClientKeySeq += 1
  const random = Math.random().toString(36).slice(2, 8)
  return `${String(action || 'AI').toLowerCase()}-${Date.now().toString(36)}-${aiClientKeySeq}-${random}`
}

// 生成批次登记：把后端返回的 suggestionId / batchId 按 clientKey 回填到 AI 栏条目。
// 失败静默，不阻塞 AI 结果写入与用户编辑。
async function registerAiBatch(action, entries, assign) {
  if (!taskId.value || !documentId.value) return null
  const list = (Array.isArray(entries) ? entries : []).filter((item) => item && typeof item === 'object')
  if (!list.length) return null
  try {
    const pending = list.map((item) => ({
      item,
      clientKey: nextAiClientKey(action),
      content: buildSuggestionContent(action, item, {
        segment: item.segmentId
          ? segments.value.find((segment) => segment.id === item.segmentId) || null
          : null
      })
    }))
    const response = await aiApi.saveAnnotationBatch({
      taskId: taskId.value,
      documentId: documentId.value,
      roundType: effectiveRound.value,
      action,
      items: pending.map((entry) => ({ clientKey: entry.clientKey, content: entry.content }))
    }, { silent: true })
    const batchId = String(response?.batchId ?? '')
    const byClientKey = mapSuggestionsByClientKey(response?.suggestions)
    pending.forEach((entry) => {
      const matched = byClientKey.get(entry.clientKey)
      if (!matched) return
      if (matched.suggestionId) entry.item.suggestionId = String(matched.suggestionId)
      const resolvedBatchId = batchId || String(matched.batchId ?? '')
      if (resolvedBatchId) entry.item.aiBatchId = resolvedBatchId
      if (typeof assign === 'function') assign(entry.item, matched, resolvedBatchId)
    })
    return response
  } catch (e) {
    // 埋点失败静默：保留 AI 栏内容与现有编辑流程
    return null
  }
}

// 应用事件上报：仅带 suggestionId + aiBatchId 的建议上报；同一 suggestionId 本地去重。
function reportAiApplied(item, action) {
  const suggestionId = item?.suggestionId ? String(item.suggestionId) : ''
  const batchId = item?.aiBatchId ? String(item.aiBatchId) : ''
  if (!suggestionId || !batchId) return false
  if (aiAppliedReported.has(suggestionId)) return false
  aiAppliedReported.add(suggestionId)
  try {
    const request = aiApi.logAnnotationEvent({
      batchId,
      suggestionId,
      eventType: 'APPLIED',
      metadata: { action }
    }, { silent: true })
    if (request && typeof request.catch === 'function') request.catch(() => {})
  } catch (e) {
    // 事件上报失败不阻塞标注
  }
  return true
}

function replaceHumanWithAiCut(card) {
  const source = cutSourceText.value || ''
  const start = Number(card.start)
  const end = Number(card.end)
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return false
  const piecesToKeep = []
  for (const range of humanRanges()) {
    if (range.end <= start || range.start >= end) {
      piecesToKeep.push({ start: range.start, end: range.end, reason: range.segment.cutReason || '', ai: false })
      continue
    }
    if (range.start < start) {
      piecesToKeep.push({ start: range.start, end: start, reason: range.segment.cutReason || '', ai: false })
    }
    if (range.end > end) {
      piecesToKeep.push({ start: end, end: range.end, reason: range.segment.cutReason || '', ai: false })
    }
  }
  const safeReason = boundedFieldText(String(card.cutReason || '').trim(), AI_FIELD_LIMITS.cutReason, '切分理由')
  piecesToKeep.push({ start, end, reason: safeReason, ai: true })
  piecesToKeep.sort((a, b) => a.start - b.start)
  segments.value = piecesToKeep.map((piece) => ({
    id: '',
    text: source.slice(piece.start, piece.end),
    type: '',
    cutReason: piece.reason,
    start: piece.start,
    end: piece.end
  })).filter((piece) => piece.text)
  renumberParts()
  syncSegmentRanges()
  return true
}

function onAiCutDragStart(index, event) {
  const indexes = aiSelectedCutIndexes.value.includes(index)
    ? [...aiSelectedCutIndexes.value] : [index]
  draggedAiCuts = indexes.map((i) => aiColumn.segments[i]).filter(Boolean)
  event.dataTransfer.effectAllowed = 'copy'
  event.dataTransfer.setData('text/plain', 'ai-cuts')
}

function onDropAiCuts(event) {
  event.preventDefault()
  if (!draggedAiCuts?.length) return
  const cards = [...draggedAiCuts].sort((a, b) => Number(a.start) - Number(b.start))
  cards.forEach((card) => {
    if (replaceHumanWithAiCut(card)) reportAiApplied(card, 'CUTTING_ANNOTATE')
  })
  draggedAiCuts = null
  aiSelectedCutIndexes.value = []
}

function toggleAiCutSelect(index) {
  const set = new Set(aiSelectedCutIndexes.value)
  if (set.has(index)) set.delete(index); else set.add(index)
  aiSelectedCutIndexes.value = [...set]
}

function mergeSelectedParts() {
  const indexes = selected.value
    .map((id) => segments.value.findIndex((segment) => segment.id === id))
    .filter((index) => index >= 0)
    .sort((a, b) => a - b)
  if (indexes.length < 2) return
  if (indexes.some((value, i) => i > 0 && value !== indexes[i - 1] + 1)) {
    ElMessage.warning('只能合并相邻且连续选中的段落')
    return
  }
  const chosen = indexes.map((index) => segments.value[index])
  const reasons = chosen.map((segment) => String(segment.cutReason || '').trim()).filter(Boolean)
  const source = cutSourceText.value || ''
  const firstStart = Number(chosen[0].start)
  const lastEnd = Number(chosen[chosen.length - 1].end)
  const mergedText = Number.isFinite(firstStart) && Number.isFinite(lastEnd)
    && lastEnd > firstStart && source.slice(firstStart, lastEnd)
    ? source.slice(firstStart, lastEnd)
    : chosen.map((segment) => segment.text).join('')
  const merged = {
    id: '',
    text: mergedText,
    type: '',
    cutReason: boundedFieldText(reasons.join('\n'), AI_FIELD_LIMITS.cutReason, '切分理由'),
    start: Number.isFinite(firstStart) ? firstStart : undefined,
    end: Number.isFinite(lastEnd) ? lastEnd : undefined
  }
  segments.value.splice(indexes[0], indexes.length, merged)
  renumberParts()
  syncSegmentRanges()
  selected.value = []
  clearPaperSelection()
  ElMessage.success('已合并所选段落')
}

function onAiElementDragStart(element, event) {
  event.dataTransfer.effectAllowed = 'copy'
  event.dataTransfer.setData('text/plain', JSON.stringify(element))
}

function onDropAiElement(event, row) {
  event.preventDefault()
  try {
    const element = JSON.parse(event.dataTransfer.getData('text/plain') || '{}')
    if (!element.segmentId || !element.reason?.trim()) {
      ElMessage.warning('AI 要素卡片必须同时包含类型和理由')
      return
    }
    if (element.segmentId !== row.id) {
      ElMessage.warning(`AI 卡片只能应用到对应段落 ${element.segmentId}`)
      return
    }
    row.type = element.subtype || element.type || row.type
    row.reason = boundedFieldText(element.reason.trim(), AI_FIELD_LIMITS.elementReason, '要素理由')
    reportAiApplied(element, 'ELEMENT_ANNOTATE')
    ElMessage.success('已把 AI 类型和理由填入人工栏')
  } catch (e) {
    // 不是 AI 卡片拖拽
  }
}

function applyAiElement(element) {
  if (!canEdit.value) return
  const reason = String(element?.reason || '').trim()
  if (!element?.segmentId || !(element.subtype || element.type) || !reason) {
    ElMessage.warning('AI 要素卡片必须同时包含类型和理由')
    return
  }
  const row = segments.value.find((item) => item.id === element.segmentId)
  if (!row) {
    ElMessage.warning(`未找到对应段落 ${element.segmentId}，请检查当前切分是否已变化`)
    return
  }
  row.type = element.subtype || element.type
  row.reason = boundedFieldText(reason, AI_FIELD_LIMITS.elementReason, '要素理由')
  reportAiApplied(element, 'ELEMENT_ANNOTATE')
  ElMessage.success(`已将 AI 建议应用到 ${element.segmentId}`)
}

function isAiElementApplied(element) {
  const row = segments.value.find((item) => item.id === element?.segmentId)
  if (!row) return false
  const expectedReason = clampText(String(element.reason || '').trim(), AI_FIELD_LIMITS.elementReason).text
  return row.type === (element.subtype || element.type)
    && String(row.reason || '').trim() === expectedReason
}

function applyAiRelation(relation) {
  if (!canEdit.value) return
  const type = relationTypeCode(relation)
  const members = relationMemberIds(relation)
  if (!type || members.length < 2) {
    ElMessage.warning('AI 关系缺少类型或成员，无法应用')
    return
  }
  const missing = members.filter((id) => !segments.value.some((segment) => segment.id === id))
  if (missing.length) {
    ElMessage.warning(`未找到对应段落 ${missing.join('、')}，请检查当前切分是否已变化`)
    return
  }
  const nonProp = members.filter((id) => !isProp(segments.value.find((segment) => segment.id === id)?.type))
  if (nonProp.length) {
    ElMessage.warning(`请先在「要素」页把 ${nonProp.join('、')} 设为命题类型（SF/SM/GF/GM 等），再添加该关系`)
    return
  }
  const keyOf = (t, list) => `${String(t).toUpperCase()}:${[...list].sort((a, b) => pNum(a) - pNum(b)).join(',')}`
  if (relations.value.some((item) => keyOf(relationTypeCode(item), relationMemberIds(item)) === keyOf(type, members))) {
    ElMessage.info('该 AI 关系已存在于人工关系中')
    return
  }
  if (type === 'M') {
    const src = segments.value.find((segment) => segment.id === members[0])
    const dst = segments.value.find((segment) => segment.id === members[1])
    if (relationCategory(src?.type) !== 'individual' || relationCategory(dst?.type) !== 'general') {
      ElMessage.warning('匹配关系 M 需要“个别判断 → 一般判断”，请先调整对应命题类型')
      return
    }
  }
  relations.value.push({
    id: 'R' + (relations.value.length + 1),
    type,
    members,
    formal: relation.formal || `${type}(${members.join(', ')})`
  })
  reportAiApplied(relation, 'RELATION_ANNOTATE')
  ElMessage.success('已添加 AI 建议关系，可在「关系」页查看或继续调整')
}

function onAiRelationDragStart(relation, event) {
  event.dataTransfer.effectAllowed = 'copy'
  event.dataTransfer.setData('text/plain', JSON.stringify(relation))
}

function relationCategoryOf(id) {
  const segment = segments.value.find((item) => item.id === id)
  return relationCategory(segment?.type)
}

function onDropAiRelation(event) {
  event.preventDefault()
  try {
    const relation = JSON.parse(event.dataTransfer.getData('text/plain') || '{}')
    if (!relation.type || !Array.isArray(relation.members) || relation.members.length < 2) return
    if (relation.type === 'M' && (relationCategoryOf(relation.members[0]) !== 'individual'
        || relationCategoryOf(relation.members[1]) !== 'general')) {
      ElMessage.warning('匹配关系 M 需要“个别判断 → 一般判断”，已拒绝该 AI 关系')
      return
    }
    relations.value.push({
      id: 'R' + (relations.value.length + 1),
      type: relation.type,
      members: relation.members,
      formal: relation.formal || `${relation.type}(${relation.members.join(', ')})`
    })
    relations.value.forEach((item, index) => { item.id = 'R' + (index + 1) })
    reportAiApplied(relation, 'RELATION_ANNOTATE')
    ElMessage.success('已添加 AI 关系')
  } catch (e) {
    // 不是 AI 卡片拖拽
  }
}

async function saveAiWorkspace() {
  if (!taskId.value || !documentId.value) return
  try {
    await aiApi.saveWorkspace({
      taskId: taskId.value,
      documentId: documentId.value,
      roundType: effectiveRound.value,
      contentJson: JSON.stringify(aiColumn)
    })
  } catch (e) {
    // AI 工作区保存失败不阻塞人工标注
  }
}

async function loadAiWorkspace() {
  if (!taskId.value || !documentId.value) return
  ai.setScope('TASK', taskId.value, taskInfo.value?.name || '')
  try {
    const data = await aiApi.workspace({
      taskId: taskId.value,
      documentId: documentId.value,
      roundType: effectiveRound.value
    })
    if (data?.contentJson) {
      const parsed = JSON.parse(data.contentJson)
      aiColumn.segments = Array.isArray(parsed.segments) ? parsed.segments : []
      aiColumn.elements = Array.isArray(parsed.elements) ? parsed.elements : []
      // 兼容旧工作区：旧版要素/关系是同一次生成且没有上下文签名，
      // 关系建议已与当前人工要素脱节，直接丢弃，等待要素填好后重新生成。
      const savedContext = typeof parsed.relationContext === 'string' ? parsed.relationContext : ''
      if (savedContext && savedContext === aiRelationContextKey.value) {
        aiColumn.relations = Array.isArray(parsed.relations) ? parsed.relations : []
        aiColumn.relationContext = savedContext
      } else {
        aiColumn.relations = []
        aiColumn.relationContext = ''
      }
    } else {
      aiColumn.segments = []
      aiColumn.elements = []
      aiColumn.relations = []
      aiColumn.relationContext = ''
    }
  } catch (e) {
    // 没有 AI 工作区时保持空
  }
}

async function ensureAiScope() {
  if (!taskId.value) return
  if (ai.scope.type !== 'TASK' || ai.scope.id !== taskId.value) {
    await ai.setScope('TASK', taskId.value, taskInfo.value?.name || '')
  }
}

async function runAiCutting() {
  if (aiRunning.value || !taskId.value) return
  aiRunning.value = true
  try {
    await ensureAiScope()
    await ai.send({
      action: 'CUTTING_ANNOTATE',
      pageContext: {
        documentText: cutSourceText.value,
        documentTitle: doc.value?.title || '',
        taskId: taskId.value,
        documentId: documentId.value
      }
    })
  } finally {
    aiRunning.value = false
  }
}

async function runAiElements() {
  if (aiElementRunning.value || !taskId.value) return
  aiElementRunning.value = true
  try {
    await ensureAiScope()
    await ai.send({
      action: 'ELEMENT_ANNOTATE',
      pageContext: {
        documentText: cutSourceText.value,
        segments: segments.value.map((segment) => ({ id: segment.id, text: segment.text })),
        taskId: taskId.value,
        documentId: documentId.value
      }
    })
  } finally {
    aiElementRunning.value = false
  }
}

async function runAiRelations() {
  if (aiRelationRunning.value || !taskId.value) return
  if (!aiElementsReady.value) {
    ElMessage.warning('请先在「要素」页为所有段落填好要素类型，再让 AI 生成关系')
    return
  }
  if (propositions.value.length < 2) {
    ElMessage.warning('请先在「要素」页至少将两个段落标为命题类型，再让 AI 生成关系')
    return
  }
  aiRelationRunning.value = true
  try {
    await ensureAiScope()
    const contextKey = aiRelationContextKey.value
    aiColumn.relationContext = contextKey
    await ai.send({
      action: 'RELATION_ANNOTATE',
      pageContext: {
        documentText: cutSourceText.value,
        segments: segments.value.map((segment) => ({
          id: segment.id,
          text: segment.text,
          type: segment.type,
          reason: segment.reason || ''
        })),
        propositions: propositions.value.map((segment) => ({
          id: segment.id,
          text: segment.text,
          type: segment.type,
          reason: segment.reason || ''
        })),
        taskId: taskId.value,
        documentId: documentId.value
      }
    })
  } finally {
    aiRelationRunning.value = false
  }
}

function annotatePageContext() {
  const pending = pendingSelection.value
  return {
    page: 'annotate',
    taskId: taskId.value,
    taskName: taskName.value,
    documentId: documentId.value,
    documentTitle: doc.value?.title || '',
    round: effectiveRound.value,
    phase: taskInfo.value?.phase || '',
    status: taskInfo.value?.status || '',
    activeTab: activeTab.value,
    readOnly: readOnly.value,
    submitted: submitted.value,
    segmentCount: segments.value.length,
    filledElementCount: segments.value.filter((item) => String(item.type || '').trim() !== '').length,
    relationCount: relations.value.length,
    diagramCount: diagram.value.length,
    activeSegmentId: activeSegmentId.value,
    selectedSegmentIds: selected.value.slice(0, 20),
    pendingSelection: pending
      ? { start: pending.start, end: pending.end, text: String(pending.text || '').slice(0, 200) }
      : undefined,
    aiCutsCount: aiColumn.segments.length,
    aiElementsCount: aiColumn.elements.length,
    aiRelationsCount: aiColumn.relations.length,
    aiElementsReady: aiElementsReady.value,
    aiRelationsReady: aiRelationsReady.value
  }
}

function installAiToolHandlers() {
  ai.registerToolHandler('set_ai_cutting_column', async (payload) => {
    const cards = (Array.isArray(payload?.segments) ? payload.segments : []).map((card) => ({
      ...(card || {}),
      cutReason: String(card?.cutReason || '').trim()
    }))
    const check = collectFieldLimitErrors(cards.map((card, index) => ({
      field: `segments[${index}].cutReason`,
      label: `第 ${index + 1} 段切分理由`,
      value: card.cutReason,
      maxLength: AI_FIELD_LIMITS.cutReason
    })))
    if (!check.ok) {
      ElMessage.warning(`AI 生成的切分理由超出字数上限，未写入 AI 标注栏：${check.summary}；已返回校验失败，等待模型精简后重试`)
      return { ok: false, error: check.error, violations: check.violations }
    }
    aiColumn.segments = normalizeAiCuts(cards)
    await registerAiBatch('CUTTING_ANNOTATE', aiColumn.segments)
    await saveAiWorkspace()
    return { ok: true, count: aiColumn.segments.length }
  })
  ai.registerToolHandler('set_ai_element_column', async (payload) => {
    const rawElements = (Array.isArray(payload?.elements) ? payload.elements : [])
      .filter((item) => item && typeof item === 'object')
    const check = collectFieldLimitErrors(rawElements.map((item, index) => ({
      field: `elements[${index}].reason`,
      label: `要素 ${item.segmentId || index + 1} 理由`,
      value: item.reason,
      maxLength: AI_FIELD_LIMITS.elementReason
    })))
    if (!check.ok) {
      ElMessage.warning(`AI 生成的要素理由超出字数上限，未写入 AI 标注栏：${check.summary}；已返回校验失败，等待模型精简后重试`)
      return { ok: false, error: check.error, violations: check.violations }
    }
    aiColumn.elements = rawElements
      .map((item) => {
        const reason = String(item.reason || '').trim()
        return reason ? { ...item, reason } : null
      })
      .filter(Boolean)
    // 要素重新生成后，基于旧要素的关系建议失效
    aiColumn.relations = []
    aiColumn.relationContext = ''
    await registerAiBatch('ELEMENT_ANNOTATE', aiColumn.elements)
    await saveAiWorkspace()
    return { ok: true, elements: aiColumn.elements.length }
  })
  ai.registerToolHandler('set_ai_relation_column', async (payload) => {
    const relations = Array.isArray(payload?.relations) ? payload.relations : []
    aiColumn.relations = relations.filter((item) => {
      if (!item) return false
      const members = Array.isArray(item.members) ? item.members.filter(Boolean) : []
      return String(item.type || '').trim() !== '' && members.length >= 2
    })
    await registerAiBatch('RELATION_ANNOTATE', aiColumn.relations)
    await saveAiWorkspace()
    return { ok: true, relations: aiColumn.relations.length }
  })
}

// —— 指南 ——
const guideVisible = ref(false)
function openGuide() {
  guideVisible.value = true
}
function guideBlocked() {
  ElMessage.warning('请先阅读并确认本任务指南，再保存或提交')
  openGuide()
}
function onGuideConfirmed() {
  guideInfo.value = { ...guideInfo.value, confirmed: true }
  ElMessage.success('已记录指南阅读确认')
}
</script>

<template>
  <!-- 未指定任务时：标注任务中心，按工作台语义分组展示 -->
  <div v-if="needPicker" class="page-card" v-loading="pickerLoading">
    <div class="picker-head">
      <div>
        <div class="picker-title">标注任务</div>
        <div class="picker-sub">按工作台语义筛选任务；进入任务可继续标注或查看已提交/最终结果。</div>
      </div>
      <div class="picker-actions">
        <el-input
          v-model="pickerKeyword"
          size="small"
          clearable
          placeholder="搜索任务名称 / 文书 / 轮次"
          style="width: 240px;"
        />
        <el-button link type="primary" @click="loadPicker">刷新</el-button>
      </div>
    </div>
    <div class="picker-tabs" role="tablist" aria-label="标注任务筛选">
      <button
        v-for="tab in pickerTabs"
        :key="tab.key"
        type="button"
        role="tab"
        class="picker-tab"
        :class="{ active: pickerTab === tab.key }"
        :aria-selected="pickerTab === tab.key"
        @click="setPickerTab(tab.key)"
      >
        {{ tab.label }}
        <span class="picker-tab-count">{{ tab.count }}</span>
      </button>
    </div>
    <el-table :data="pagedPickerRows" :empty-text="pickerRows.length ? '当前筛选下没有任务' : '没有分配给你的任务'">
      <el-table-column prop="name" label="任务名称" min-width="200" />
      <el-table-column prop="documentText" label="文书" min-width="160" show-overflow-tooltip />
      <el-table-column prop="currentRoundLabel" label="当前轮次" width="110" />
      <el-table-column label="截止时间" width="170">
        <template #default="{ row }">
          <div>{{ row.deadline || '—' }}</div>
          <div v-if="row.showCountdown && row.deadline" class="due-extra" :class="{ overdue: row.overdue }">{{ row.remainingText }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <el-tag size="small" :type="row.statusTag">{{ row.phaseLabel || row.statusLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="我的提交" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.showMySubmission && row.mySubmissionLabel && row.mySubmissionLabel !== '—'" size="small" :type="row.mySubmissionTag">
            {{ row.mySubmissionLabel }}
          </el-tag>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150">
        <template #default="{ row }">
          <el-button
            :type="pickerTab === 'todo' || pickerTab === 'overdue' ? 'primary' : undefined"
            size="small"
            @click="enterTask(row.raw)"
          >
            {{ row.nextStep?.actionLabel || (pickerTab === 'confirmed' ? '查看最终版本' : '进入任务') }}
          </el-button>
          <el-button
            v-if="pickerTab === 'all'"
            link
            type="primary"
            size="small"
            @click="router.push({ path: '/task/progress', query: { taskId: row.id } })"
          >进度</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="filteredPickerRows.length > PICKER_PAGE_SIZE" class="picker-pager">
      <el-pagination
        v-model:current-page="pickerPage"
        background
        layout="prev, pager, next, total"
        :page-size="PICKER_PAGE_SIZE"
        :total="filteredPickerRows.length"
      />
    </div>
  </div>

  <!-- 任务/文书不存在或无权访问 -->
  <div v-else-if="loadError" class="page-card">
    <el-empty :description="loadError">
      <el-button type="primary" @click="goPicker">返回任务列表</el-button>
    </el-empty>
  </div>

  <!-- 缺少文书 -->
  <div v-else-if="missingDocument" class="page-card">
    <el-empty description="请选择文书">
      <el-button type="primary" @click="goPicker">返回任务列表</el-button>
    </el-empty>
  </div>

  <!-- 工作台 -->
  <div v-else class="workbench" v-loading="loading">
    <div v-if="taskName" class="task-heading">
      <div class="task-heading-main">
        <span class="task-title">{{ taskName }}</span>
        <el-tag size="small" type="info">{{ taskRoundLabel }}</el-tag>
      </div>
      <div v-if="taskDescription" class="task-desc">{{ taskDescription }}</div>
    </div>
    <div class="topbar">
      <div class="doc-title">
        <el-select
          v-if="multiDocument"
          :model-value="documentId"
          size="small"
          class="doc-select"
          placeholder="切换文书"
          @change="switchDocument"
        >
          <el-option v-for="item in documentOptions" :key="item.id" :label="item.title" :value="item.id" />
        </el-select>
        <span v-else class="doc-name">{{ doc?.title }}</span>
        <el-tag v-if="doc?.caseNo" size="small" type="info">{{ doc.caseNo }}</el-tag>
        <el-tag v-if="deadlineValue" size="small" :type="overdue ? 'danger' : 'success'">
          截止 {{ deadlineValue }} · {{ remainingText }}
        </el-tag>
        <el-tag v-else size="small" type="warning">未设置截止时间</el-tag>
      </div>
      <div class="actions">
        <el-tag v-if="isDirty" size="small" type="warning" effect="plain">未保存</el-tag>
        <el-button @click="openGuide">指南 {{ guideInfo.version }}{{ guideInfo.confirmed ? '（已确认）' : '' }}</el-button>
        <el-button @click="difficultVisible = true">疑难问题</el-button>
        <el-button :disabled="!canSaveDraft || savingDraft" :loading="savingDraft" @click="saveDraft">保存草稿</el-button>
        <el-button type="primary" :disabled="readOnly || !canSubmit || submitting" :loading="submitting" @click="submit()">{{ submitButtonText }}</el-button>
      </div>
    </div>

    <el-alert
      v-if="isReturnedTask"
      class="readonly-tip returned-tip"
      type="warning"
      :closable="false"
      show-icon
      title="你的提交已被退回修改，请按退回原因修改后重新提交"
    >
      <span v-if="returnReason">退回原因：{{ returnReason }}</span>
      <span v-else>请对照仲裁员退回意见修改后重新提交。</span>
    </el-alert>

    <el-alert
      v-if="readOnly || actionBlockedReason"
      class="readonly-tip"
      type="info"
      :closable="false"
      show-icon
      :title="readOnlyReason || actionBlockedReason"
    >
      <template v-if="finalInfo" #default>
        <span>指南版本：{{ finalInfo.guideVersion || guideInfo.version }}；确认人：{{ finalInfo.confirmedBy || '-' }}</span>
      </template>
    </el-alert>

    <el-alert
      v-if="!guideInfo.confirmed && !readOnly"
      class="readonly-tip"
      type="warning"
      :closable="false"
      show-icon
      title="尚未确认本任务指南，保存和提交会被阻止"
    >
      <el-button link type="primary" @click="openGuide">阅读并确认指南</el-button>
    </el-alert>

    <div class="workspace-body">
      <div class="doc-shell" :class="{ collapsed: !docVisible }">
      <aside class="doc-pane">
        <div class="doc-pane-head">
          <div class="doc-pane-titles">
            <div class="doc-pane-title">裁判理由原文</div>
            <div class="doc-pane-sub">
              {{ effectiveRound === 'CUTTING' ? '拖选文字，确认切分' : '文书原文阅读' }}
            </div>
          </div>
          <div class="doc-pane-actions">
            <el-button
              v-if="effectiveRound === 'CUTTING' && canEdit"
              size="small"
              type="primary"
              plain
              class="doc-auto-btn"
              @click="autoSegment"
            >按句号 / 分号切分</el-button>
            <el-button text size="small" class="doc-collapse-btn" @click="docVisible = false">« 收起</el-button>
          </div>
        </div>
        <div class="pdf-scroll">
          <article class="paper-sheet">
            <header class="paper-head">
              <div v-if="doc?.caseNo" class="paper-case">{{ doc.caseNo }}</div>
              <h1 class="paper-title">{{ doc?.title || '裁判文书' }}</h1>
              <div class="paper-sub">裁判理由原文</div>
            </header>
            <div class="paper-rule"></div>
            <div
              ref="paperBodyRef"
              class="paper-body selectable"
              @mouseup="capturePaperSelection"
              @keyup="capturePaperSelection"
            >
              <template v-for="part in paperParts" :key="part.key">
                <span
                  v-if="part.segment"
                  class="paper-seg"
                  :class="{
                    selected: selected.includes(part.segment.id),
                    active: effectiveRound === 'STRUCTURED' && activeSegmentId === part.segment.id
                  }"
                  :data-seg="part.segment.id"
                  @click="onPaperSegmentClick(part.segment)"
                >{{ part.text }}</span>
                <template v-else>{{ part.text }}</template>
              </template>
              <span v-if="!paperParts.length" class="paper-empty">（原文为空）</span>
            </div>
            <footer class="paper-foot">
              — {{ effectiveRound === 'CUTTING' ? '拖选文字，确认后切分' : '原文' }} —
            </footer>
          </article>
        </div>
        <div v-if="effectiveRound === 'CUTTING' && canEdit && pendingSelection" class="paper-selection-bar">
          <div class="selection-info"><b>已选 {{ pendingSelection.text.length }} 字：</b>{{ pendingSelection.text }}</div>
          <div class="selection-actions">
            <el-button size="small" type="primary" @click="confirmPaperSelection">确认切分</el-button>
            <el-button size="small" @click="clearPaperSelection">取消</el-button>
          </div>
        </div>
      </aside>
      <button type="button" class="doc-rail" title="展开裁判理由原文" @click="docVisible = true">
        <span class="doc-rail-arrow">»</span>
        <span class="doc-rail-text">裁判理由原文</span>
      </button>
      </div>

      <section class="workspace-main">
        <el-tabs v-model="activeTab">
          <!-- 切分：无切分流程（DIRECT_STRUCTURED）不显示该步骤 -->
          <el-tab-pane v-if="cuttingRequired && effectiveRound === 'CUTTING'" label="切分" name="cut">
            <div class="cut-toolbar">
              <el-button size="small" :disabled="!canEdit || selected.length < 2" @click="mergeSelectedParts">合并选中</el-button>
              <span v-if="segments.length" class="cut-count">共 {{ segments.length }} 段</span>
            </div>
            <div class="ai-split">
              <div class="human-pane">
                <div v-if="!segments.length" class="cut-empty">
                  <div class="cut-empty-title">尚未切分</div>
                  <div class="cut-empty-sub">在左侧原文中拖选文字后点击「确认切分」，或点击原文上方的「按句号 / 分号切分」。</div>
                </div>
                <div v-else class="seg-list cut-list panel-scroll" @dragover.prevent @drop="onDropAiCuts">
                  <div v-for="s in segments" :key="s.id" class="cut-row">
                    <button
                      type="button"
                      class="merge-dot"
                      :class="{ checked: selected.includes(s.id) }"
                      title="勾选相邻连续段落可合并"
                      @click.stop="toggleSelect(s.id)"
                    >
                      <span v-if="selected.includes(s.id)">✓</span>
                    </button>
                    <span class="seg-id">{{ s.id }}</span>
                    <div class="cut-body">
                      <div class="seg-text">{{ s.text }}</div>
                      <div class="cut-sub">
                        <el-tag v-if="hasUncutSentence(s.text)" size="small" type="warning">句号/分号后未拆</el-tag>
                        <span class="count">{{ s.text.length }} 字</span>
                      </div>
                    </div>
                    <el-input
                      v-model="s.cutReason"
                      size="small"
                      class="cut-reason-input"
                      maxlength="500"
                      placeholder="切分理由（可空）"
                      :disabled="!canEdit"
                      @click.stop
                    />
                    <el-button
                      link
                      type="danger"
                      size="small"
                      class="cut-delete-btn"
                      :disabled="!canEdit"
                      @click.stop="deleteSegment(s.id)"
                    >删除</el-button>
                  </div>
                </div>
              </div>
              <aside class="ai-panel">
                <div class="ai-panel-head">
                  <div class="ai-panel-heading">
                    <div class="ai-panel-title">AI 切分标注</div>
                    <div class="ai-panel-sub">
                      {{ aiColumn.segments.length ? '勾选卡片后拖入左侧人工栏，支持多选' : '依据原文与指南生成独立切分方案' }}
                    </div>
                  </div>
                  <el-button
                    type="primary"
                    size="small"
                    class="ai-generate-btn"
                    :loading="aiRunning"
                    :disabled="!taskId"
                    @click="runAiCutting"
                  >AI 生成切分</el-button>
                </div>
                <div v-if="aiColumn.segments.length" class="ai-cut-list panel-scroll">
                  <div
                    v-for="(card, index) in aiColumn.segments"
                    :key="'aic-' + index"
                    class="ai-cut-card"
                    draggable="true"
                    @dragstart="onAiCutDragStart(index, $event)"
                  >
                    <el-checkbox :model-value="aiSelectedCutIndexes.includes(index)" size="small" @change="toggleAiCutSelect(index)" />
                    <div class="ai-cut-main">
                      <div class="ai-cut-text">{{ card.text }}</div>
                      <div class="ai-cut-reason">{{ card.cutReason || '（无理由）' }}</div>
                    </div>
                  </div>
                </div>
                <div v-else class="ai-panel-empty">
                  <div>
                    <div class="ai-empty-title">尚无 AI 切分建议</div>
                    <div class="ai-empty-sub">点击上方「AI 生成切分」，AI 会仅依据原文和指南独立生成切分及理由，不会改动人工栏。</div>
                  </div>
                </div>
              </aside>
            </div>
          </el-tab-pane>

          <!-- 要素 -->
          <el-tab-pane v-if="effectiveRound === 'STRUCTURED'" label="要素" name="elements">
            <div class="tab-tip">
              {{ cuttingRequired ? '统一切分已由仲裁固定，本页只标注要素、关系与图示；如需重新切分，请联系任务管理者重开切分轮。' : '免切分流程已按句生成段落，本页直接标注要素、关系与图示。' }}
              先标非命题要素或「命题」，标为命题的段落再选择命题类型与子类型。
            </div>
            <div class="ai-split">
              <div class="human-pane">
                <div class="seg-list elem-list panel-scroll">
                  <div
                    v-for="s in segments"
                    :key="s.id"
                    class="elem-row"
                    :class="{ active: activeSegmentId === s.id }"
                    :data-seg="s.id"
                    @click="selectStructuredSegment(s.id)"
                  >
                    <div class="elem-main">
                      <span class="seg-id">{{ s.id }}</span>
                      <span class="seg-text">{{ s.text }}</span>
                    </div>
                    <div class="elem-controls">
                      <el-select :model-value="baseType(s.type)" placeholder="类型" size="small" style="min-width: 120px;" :disabled="!canEdit" @change="(v) => onBaseChange(s, v)">
                        <el-option-group label="非命题要素">
                          <el-option v-for="t in nonPropOptions" :key="t.code" :label="t.code + ' ' + t.name" :value="t.code" />
                        </el-option-group>
                        <el-option-group label="命题要素">
                          <el-option v-for="t in propOptions" :key="t.code" :label="t.code + ' ' + t.name" :value="t.code" />
                        </el-option-group>
                      </el-select>
                      <el-select v-if="subtypeOptions(s.type).length" :model-value="s.type" size="small" style="min-width: 150px;" :disabled="!canEdit"
                                 @change="(v) => { if (canEdit) s.type = v }">
                        <el-option v-for="st in subtypeOptions(s.type)" :key="st.code" :label="st.code + ' ' + st.name" :value="st.code" />
                      </el-select>
                      <el-input v-model="s.reason" size="small" class="elem-reason-input" maxlength="500" placeholder="理由（可空）" :disabled="!canEdit" />
                    </div>
                  </div>
                </div>
              </div>
              <aside class="ai-panel">
                <div class="ai-panel-head">
                  <div class="ai-panel-heading">
                    <div class="ai-panel-title">AI 要素标注</div>
                    <div class="ai-panel-sub">点击卡片上的「应用到 P×」即可把类型、子类型、理由一起填入对应段落，无需拖动</div>
                  </div>
                  <el-button
                    type="primary"
                    size="small"
                    class="ai-generate-btn"
                    :loading="aiElementRunning"
                    :disabled="!taskId || aiElementRunning || aiRelationRunning"
                    @click="runAiElements"
                  >AI 生成要素</el-button>
                </div>
                <div class="ai-element-list panel-scroll">
                  <div
                    v-for="element in aiColumn.elements"
                    :key="'aie-' + element.segmentId"
                    class="ai-element-card"
                  >
                    <div class="ai-element-head"><b>{{ element.segmentId }}</b> · {{ element.subtype || element.type }}</div>
                    <div class="ai-cut-reason">{{ element.reason }}</div>
                    <div class="ai-card-foot">
                      <el-button
                        size="small"
                        type="primary"
                        plain
                        :disabled="!canEdit"
                        @click="applyAiElement(element)"
                      >应用到 {{ element.segmentId }}</el-button>
                      <span v-if="isAiElementApplied(element)" class="ai-applied-tag">已应用</span>
                    </div>
                  </div>
                  <div v-if="!aiColumn.elements.length" class="ai-inline-empty">
                    尚无 AI 要素建议，点击上方「AI 生成要素」
                  </div>
                </div>
              </aside>
            </div>
          </el-tab-pane>

          <!-- 关系 -->
          <el-tab-pane v-if="effectiveRound === 'STRUCTURED'" label="关系" name="relations">
            <div class="tab-tip">按支持 → 组合 → 匹配，同时标同一与反对的顺序建立关系。</div>
            <div v-if="propositions.length === 0" class="rel-empty-state">
              <div class="rel-empty-title">暂无可用于建立关系的命题</div>
              <div class="rel-empty-sub">关系只能建立在已标为命题类型的段落上：请先到「要素」页为段落选择 SF / SM / GF / GM 等命题类型。</div>
              <el-button size="small" type="primary" plain @click="activeTab = 'elements'">去「要素」页设置命题类型</el-button>
            </div>
            <div v-else class="rel-form">
              <el-radio-group v-model="relForm.type" size="small" :disabled="!canEdit">
                <el-radio-button
                  v-for="r in relationOptions"
                  :key="r.code"
                  :value="r.code"
                  :title="`${r.name}：${r.description || ''}${r.arrow ? '（有方向）' : '（无方向）'}`"
                >{{ r.code }} {{ r.name }}</el-radio-button>
              </el-radio-group>
              <template v-if="['S', 'A', 'M'].includes(relForm.type)">
                <el-select
                  v-model="relForm.src"
                  class="rel-operand-select"
                  :placeholder="relForm.type === 'M' ? '个别判断' : '命题一'"
                  size="small"
                  :fit-input-width="false"
                  :disabled="!canEdit"
                >
                  <el-option v-for="p in propositions" :key="p.id" :label="propositionOptionLabel(p)" :value="p.id" />
                </el-select>
                <el-select
                  v-model="relForm.dst"
                  class="rel-operand-select"
                  :placeholder="relForm.type === 'M' ? '一般判断' : '命题二'"
                  size="small"
                  :fit-input-width="false"
                  :disabled="!canEdit"
                >
                  <el-option v-for="p in propositions" :key="p.id" :label="propositionOptionLabel(p)" :value="p.id" />
                </el-select>
              </template>
              <el-select
                v-else
                v-model="relForm.multi"
                class="rel-operand-select rel-operand-select-multi"
                multiple
                collapse-tags
                placeholder="选择命题（≥2）"
                size="small"
                :fit-input-width="false"
                :disabled="!canEdit"
              >
                <el-option v-for="p in propositions" :key="p.id" :label="propositionOptionLabel(p)" :value="p.id" />
              </el-select>
              <el-button type="primary" size="small" :disabled="!canEdit" @click="addRelation">添加关系</el-button>
            </div>
            <div class="rel-list panel-scroll">
              <div v-for="r in relations" :key="r.id" class="rel-row">
                <span class="rid">{{ r.id }}</span>
                <div class="rel-row-main">
                  <RelationExpression :relation="r" :relations="relations" :segments="segments" :word="relationWord(r)" :names="relationNameMap" :type-names="segmentTypeNameMap" :active-id="activeSegmentId" @pick="selectStructuredSegment" />
                </div>
                <el-button link type="danger" size="small" :disabled="!canEdit" @click="deleteRelation(r.id)">删除</el-button>
              </div>
              <div v-if="relations.length === 0" class="rel-list-empty">尚未建立关系</div>
            </div>
            <div class="ai-panel ai-relations-panel">
              <div class="ai-panel-head">
                <div class="ai-panel-heading">
                  <div class="ai-panel-title">AI 关系建议</div>
                  <div class="ai-panel-sub">
                    {{ aiRelationsReady
                      ? '基于「要素」页已填好的要素类型与原文生成关系建议，点击「添加关系」加入上方人工关系'
                      : (aiElementsReady
                        ? '请先在「要素」页至少将两个段落标为命题类型，再让 AI 生成关系'
                        : '请先在「要素」页为所有段落填好要素类型，再让 AI 生成关系') }}
                  </div>
                </div>
                <el-button
                  type="primary"
                  size="small"
                  class="ai-generate-btn"
                  :loading="aiRelationRunning"
                  :disabled="!taskId || !canEdit || !aiRelationsReady || aiRelationRunning || aiElementRunning"
                  @click="runAiRelations"
                >AI 生成关系</el-button>
              </div>
              <div v-if="aiColumn.relations.length" class="ai-relation-list panel-scroll">
                <div
                  v-for="(relation, index) in aiColumn.relations"
                  :key="'air2-' + index"
                  class="ai-relation-card"
                >
                  <RelationExpression :relation="relation" :relations="aiColumn.relations" :segments="segments" :word="relationWord(relation)" :names="relationNameMap" :type-names="segmentTypeNameMap" :active-id="activeSegmentId" @pick="selectStructuredSegment" />
                  <div class="ai-card-foot">
                    <el-button size="small" type="primary" plain :disabled="!canEdit" @click="applyAiRelation(relation)">添加关系</el-button>
                  </div>
                </div>
              </div>
              <div v-else class="ai-inline-empty">
                {{ aiRelationsReady ? '尚无 AI 关系建议，点击上方「AI 生成关系」' : '请先在「要素」页填好要素类型（并至少标出两个命题），再生成关系建议' }}
              </div>
            </div>
          </el-tab-pane>

          <!-- 图示 -->
          <el-tab-pane v-if="effectiveRound === 'STRUCTURED'" label="图示" name="diagram">
            <div class="diagram-tab-head">
              <div class="tab-tip">{{ canEdit ? '可拖动命题和关系节点调整布局，悬停查看原文。' : '只读查看，悬停命题可查看原文。' }}</div>
              <el-button size="small" type="primary" :disabled="!canEdit" @click="regenerate">重新生成</el-button>
            </div>
            <ArgumentDiagram :diagrams="diagram" :segments="segments" :rules="diagramRules" :readonly="!canEdit" :active-node-id="activeSegmentId" @change="onDiagramChange" />
          </el-tab-pane>
        </el-tabs>
      </section>
    </div>

    <GuideReferenceDialog
      v-model="guideVisible"
      :task-id="taskId"
      confirmable
      :confirmed="guideInfo.confirmed"
      @confirm="onGuideConfirmed"
    />

    <el-dialog v-model="problemVisible" title="提交前检查" width="min(560px, 94vw)">
      <p>提交前还有以下未完成项：</p>
      <ul class="problem-list">
        <li v-for="(item, index) in problemList" :key="index">{{ item }}</li>
      </ul>
      <template #footer>
        <el-button v-if="effectiveRound === 'CUTTING'" @click="goProblemTab('cut')">去切分</el-button>
        <template v-else>
          <el-button @click="goProblemTab('elements')">去要素</el-button>
          <el-button @click="goProblemTab('relations')">去关系</el-button>
          <el-button @click="goProblemTab('diagram')">去图示</el-button>
        </template>
        <el-button type="primary" @click="problemVisible = false">知道了</el-button>
      </template>
    </el-dialog>
    <div
      v-if="pendingSelection && taskId && !missingDocument"
      class="quote-pop"
      :style="{ top: pendingSelection.top + 'px', left: pendingSelection.left + 'px' }"
      @mousedown.prevent
    >
      <button type="button" @click="quoteSelectionAi">引用到 AI</button>
      <span class="quote-sep"></span>
      <button type="button" @click="quoteSelectionChat">引用到讨论</button>
    </div>
    <DifficultQuestionsDialog
      v-model="difficultVisible"
      :task-id="taskId"
      :documents="documentOptions"
      :default-document-id="documentId"
      :default-source-text="pendingSelection?.text || ''"
    />
  </div>
</template>

<style scoped>
.quote-pop {
  position: fixed;
  z-index: 2600;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 4px 6px;
  border-radius: 8px;
  background: #1f1d1a;
  color: #fff;
  box-shadow: 0 6px 20px rgba(0, 0, 0, .22);
  white-space: nowrap;
}
.quote-pop button {
  border: none;
  background: transparent;
  color: #f7f4ed;
  font-size: 12px;
  padding: 4px 7px;
  cursor: pointer;
  border-radius: 5px;
}
.quote-pop button:hover { background: rgba(255, 255, 255, .14); }
.quote-sep { width: 1px; height: 14px; background: rgba(255, 255, 255, .22); }
.workbench { display: flex; flex-direction: column; height: 100%; min-width: 0; }
.task-heading { background: #fff; border-radius: 8px; padding: 12px 16px 10px; margin-bottom: 10px; }
.task-heading-main { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.task-title { font-family: var(--font-display); font-weight: 700; font-size: 18px; }
.task-desc { margin-top: 4px; color: var(--muted); font-size: 13px; line-height: 1.6; }
.topbar { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 8px; background: #fff; border-radius: 8px; padding: 10px 16px; margin-bottom: 12px; }
.doc-title { font-weight: 600; display: flex; align-items: center; flex-wrap: wrap; gap: 8px; min-width: 0; }
.doc-name { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.doc-select { width: 220px; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; }
.readonly-tip { margin-bottom: 12px; }
.picker-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.picker-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.picker-pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.picker-title { font-weight: 600; font-size: 15px; }
.picker-sub { color: var(--faint); font-size: 12px; margin-top: 3px; }
.picker-tabs { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.picker-tab { display: inline-flex; align-items: center; gap: 6px; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 8px; padding: 6px 12px; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.picker-tab:hover { color: var(--ink); border-color: var(--line-strong); }
.picker-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.picker-tab-count { display: inline-flex; align-items: center; justify-content: center; min-width: 20px; height: 18px; padding: 0 5px; border-radius: 9px; background: rgba(0, 0, 0, .07); font-size: 11px; font-weight: 600; }
.picker-tab.active .picker-tab-count { background: rgba(255, 255, 255, .2); }
.due-extra { color: var(--faint); font-size: 12px; margin-top: 2px; }
.due-extra.overdue { color: #f56c6c; }
.history-toggle { display: flex; align-items: center; gap: 8px; margin: 14px 0 8px; color: var(--muted); font-size: 13px; }
.history-toggle-btn { padding: 0; height: auto; }
.two-col { flex: 1; display: grid; grid-template-columns: 300px minmax(0, 1fr); gap: 12px; min-height: 0; }
.col { background: #fff; border-radius: 8px; padding: 12px; overflow: hidden; display: flex; flex-direction: column; min-width: 0; }
.seg-title { font-weight: 600; margin: 10px 0 8px; }
.scroll { overflow: auto; }
.reason-text { max-height: 200px; font-size: 13px; color: var(--muted); }
.seg-list { flex: 1; min-height: 0; }
.seg-row, .cut-row, .elem-row { display: flex; align-items: center; gap: 8px; padding: 4px 6px; border-radius: 4px; }
.seg-row { border-bottom: 1px dashed #f0f0f0; }
.cut-row { cursor: pointer; border-bottom: 1px solid #f0f0f0; }
.cut-row.selected { background: #e8ddcb; }
.elem-row { flex-direction: column; align-items: stretch; gap: 6px; padding: 9px 6px; border-bottom: 1px solid #f0f0f0; }
.elem-main { display: flex; align-items: flex-start; gap: 8px; min-width: 0; }
.elem-main .seg-text { flex: 1; min-width: 0; }
.elem-controls { display: flex; flex-wrap: wrap; gap: 8px; padding-left: 40px; }
.elem-controls :deep(.el-select) { flex: 1 1 120px; max-width: 240px; }
.elem-row { border-bottom: 1px solid #f0f0f0; }
.seg-id { font-weight: 700; color: var(--ink); min-width: 32px; }
.untag { color: #b6afa4; font-size: 12px; }
.seg-text { flex: 1; min-width: 0; word-break: break-all; font-size: 13px; }
.count { color: #b6afa4; font-size: 12px; white-space: nowrap; }
.tab-tip { color: var(--faint); font-size: 12px; margin-bottom: 8px; }
.bar { display: flex; gap: 8px; margin-top: 10px; }
.empty-cut { display: flex; flex-direction: column; align-items: flex-start; gap: 10px; padding: 12px; margin-bottom: 10px; border: 1px dashed var(--line-strong); border-radius: 6px; color: var(--faint); font-size: 13px; }
.rel-form { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin-bottom: 10px; }
.rel-row { display: flex; align-items: flex-start; gap: 10px; padding: 10px 2px; border-bottom: 1px dashed #f0f0f0; }
.rel-row:last-child { border-bottom: none; }
.rid { font-weight: 700; color: #e6a23c; padding-top: 2px; flex: none; }
.rel-row-main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.rel-row > .el-button { flex: none; margin-left: 0; }
.rel-form :deep(.el-radio-group) { flex: 1 1 100%; }
.rel-operand-select { flex: 1 1 220px; min-width: 180px; max-width: 330px; }
.rel-operand-select-multi { flex: 1 1 320px; max-width: 460px; }
.rel-empty-state { flex: none; display: flex; flex-direction: column; align-items: flex-start; gap: 6px; padding: 14px; border: 1px dashed var(--line-strong); border-radius: 10px; background: #fffdf9; }
.rel-empty-title { font-weight: 600; color: var(--ink); font-size: 13px; }
.rel-empty-sub { color: var(--muted); font-size: 12px; line-height: 1.65; }
.rel-list-empty { padding: 18px 8px; text-align: center; color: var(--faint); font-size: 12px; }
.hint { color: #e6a23c; font-size: 12px; padding: 8px 0; }
.split-tip { color: var(--muted); font-size: 13px; margin-bottom: 8px; line-height: 1.6; }
.split-meta { color: var(--faint); font-size: 12px; margin-top: 6px; }
.split-preview { margin-top: 10px; padding: 8px 10px; background: #f7f4ee; border-radius: 6px; font-size: 13px; line-height: 1.7; word-break: break-all; }
.split-preview b { color: var(--ink); }

/* 窄屏：三栏改为纵向堆叠，顶栏换行，提交按钮始终可达 */
@media (max-width: 1280px) {
  .workbench { height: auto; min-height: 100%; }
  .three-col { grid-template-columns: minmax(0, 1fr); }
  .three-col.two-col { grid-template-columns: minmax(0, 1fr); }
  .col { overflow: visible; }
  .seg-list { max-height: 320px; }
}
@media (max-width: 600px) {
  .topbar { align-items: flex-start; padding: 10px; }
  .doc-title, .actions { width: 100%; }
  .doc-name { width: 100%; white-space: normal; word-break: break-all; }
  .actions .el-button { flex: 1 1 auto; margin-left: 0; }
  .bar { flex-wrap: wrap; }
  .bar .el-button { margin-left: 0; }
  .rel-form .el-select { max-width: 100%; }
}
.merge-dot { width: 18px; height: 18px; border-radius: 50%; border: 1.5px solid #b9b2a6; background: #fff; padding: 0; line-height: 14px; font-size: 11px; color: #fff; cursor: pointer; flex: none; }
.merge-dot.checked { background: var(--accent); border-color: var(--accent); }
.ai-two-column { display: grid; grid-template-columns: minmax(0, 1.35fr) minmax(300px, .9fr); gap: 12px; align-items: start; }
.ai-human-column { min-width: 0; }
.ai-column { margin-top: 0; border: 1px solid var(--line); border-radius: 10px; padding: 10px; background: #faf8f3; }
.ai-column-head { display: flex; justify-content: space-between; gap: 8px; font-weight: 600; font-size: 13px; margin-bottom: 8px; }
.ai-cut-list, .ai-element-list, .ai-relation-list { display: flex; flex-direction: column; gap: 6px; max-height: 260px; overflow: auto; }
.ai-cut-card { display: flex; gap: 8px; align-items: flex-start; background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 8px; cursor: grab; }
.ai-cut-main { min-width: 0; }
.ai-cut-text { font-size: 13px; line-height: 1.5; color: var(--ink); }
.ai-cut-reason { margin-top: 3px; font-size: 11.5px; color: var(--muted); line-height: 1.5; white-space: pre-wrap; }
.ai-element-card { background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 8px; cursor: grab; }
.ai-relation-card { background: #fff; border: 1px dashed var(--line-strong); border-radius: 8px; padding: 7px 9px; font-size: 12px; cursor: grab; }
.ai-toolbar { display: flex; gap: 8px; align-items: center; margin: 8px 0; flex-wrap: wrap; }
﻿
/* —— 标注工作台 v2：可收起 PDF 风格原文 + 独立 AI 标注面板 —— */
.workbench { min-height: 0; }
.workspace-body { flex: 1; min-height: 0; min-width: 0; display: flex; gap: 12px; align-items: stretch; }
.doc-shell { --doc-expanded: clamp(320px, 33vw, 520px); position: relative; flex: 0 0 auto; width: var(--doc-expanded); min-width: 0; min-height: 0; overflow: hidden; transition: width .34s cubic-bezier(.4, 0, .2, 1); }
.doc-shell.collapsed { width: 42px; }
.doc-pane { width: var(--doc-expanded); height: 100%; min-width: 0; min-height: 0; display: flex; flex-direction: column; border: 1px solid var(--line); border-radius: 12px; background: #fff; overflow: hidden; transform: translateX(0); opacity: 1; transition: transform .34s cubic-bezier(.4, 0, .2, 1), opacity .22s ease, border-color .22s ease; }
.doc-shell.collapsed .doc-pane { transform: translateX(-56px); opacity: .08; pointer-events: none; border-color: transparent; }
.doc-pane-head { flex: none; display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 8px; padding: 10px 12px; border-bottom: 1px solid var(--line); background: #fffdf9; }
.doc-pane-actions { flex: none; display: flex; align-items: center; gap: 4px; flex-wrap: wrap; justify-content: flex-end; }
.doc-pane-actions .el-button + .el-button { margin-left: 0; }
.doc-auto-btn { font-size: 12px; }
.doc-pane-title { font-weight: 600; font-size: 14px; color: var(--ink); }
.doc-pane-sub { font-size: 12px; color: var(--faint); margin-top: 2px; line-height: 1.5; }
.doc-collapse-btn { flex: none; padding: 0; color: var(--muted); }
.pdf-scroll { flex: 1; min-height: 0; overflow: auto; overscroll-behavior: contain; padding: 14px; background: linear-gradient(180deg, #eae4d8 0%, #f1ece2 100%); }
.paper-sheet { max-width: 720px; margin: 0 auto; min-height: 100%; box-sizing: border-box; background: #fffefa; border: 1px solid #e7e0d2; border-radius: 4px; box-shadow: 0 10px 28px rgba(45, 36, 22, .13); padding: 36px 42px 28px; display: flex; flex-direction: column; }
.paper-head { text-align: center; }
.paper-case { font-family: var(--font-sans); font-size: 12px; letter-spacing: .14em; color: #7b7468; margin-bottom: 10px; }
.paper-title { margin: 0 0 8px; font-family: var(--font-display); font-size: 24px; font-weight: 600; line-height: 1.4; color: #171512; letter-spacing: .02em; }
.paper-sub { font-family: var(--font-sans); font-size: 12px; color: #8a8378; letter-spacing: .12em; }
.paper-rule { height: 1px; margin: 18px 0 22px; background: linear-gradient(90deg, transparent, #c9bfad, transparent); }
.paper-body { font-family: "Songti SC", "STSong", "SimSun", "Noto Serif SC", serif; font-size: 17px; line-height: 2.08; color: #1f1c18; white-space: pre-wrap; word-break: break-word; letter-spacing: .01em; text-align: justify; }
.paper-body.selectable { cursor: text; }
.paper-body ::selection { background: #ecd5ac; color: #171512; }
.paper-seg {
  background: rgba(214, 178, 120, .28);
  border-radius: 5px;
  padding: 1px 3px;
  margin: 0 1px;
  box-decoration-break: clone;
  -webkit-box-decoration-break: clone;
  box-shadow: 0 0 0 1px rgba(185, 146, 100, .2);
  transition: background .15s ease, box-shadow .15s ease;
  cursor: pointer;
}
.paper-seg:hover { background: #f1dfc3; }
.paper-seg.selected { background: #e9d2ab; box-shadow: 0 0 0 1px rgba(176, 130, 81, .34); }
.paper-seg.active { background: #e4b97f; box-shadow: 0 0 0 2px rgba(160, 110, 55, .42); }
.elem-row.active { background: #f7ead6; border-radius: 8px; box-shadow: inset 3px 0 0 var(--accent); }
.ai-relations-panel { max-height: 280px; }
.ai-relations-panel .ai-panel-head { align-items: flex-start; }
.paper-empty { color: var(--faint); font-family: var(--font-sans); font-size: 13px; }
.paper-foot { margin-top: auto; padding-top: 28px; text-align: center; font-family: var(--font-sans); font-size: 11.5px; color: #a29a8d; letter-spacing: .14em; }
.paper-selection-bar { flex: none; display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; padding: 8px 12px; border-top: 1px solid var(--line); background: #fffdf9; }
.selection-info { flex: 1 1 220px; min-width: 0; font-size: 12px; color: var(--muted); line-height: 1.5; max-height: 42px; overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.selection-info b { color: var(--ink); }
.selection-actions { display: flex; gap: 6px; flex: none; }
.selection-actions .el-button + .el-button { margin-left: 0; }
.selection-tip { font-size: 12px; color: var(--faint); }
.doc-rail { position: absolute; left: 0; top: 0; bottom: 0; width: 42px; border: 1px solid var(--line); border-radius: 12px; background: #fffdf9; color: var(--ink); cursor: pointer; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8px; padding: 12px 0; opacity: 0; transform: translateX(-14px); pointer-events: none; transition: opacity .18s ease .1s, transform .34s cubic-bezier(.4, 0, .2, 1), background .15s ease, border-color .15s ease; }
.doc-shell.collapsed .doc-rail { opacity: 1; transform: translateX(0); pointer-events: auto; }
.doc-rail:hover { background: #f7f1e6; border-color: var(--line-strong); }
.doc-rail-arrow { font-size: 16px; color: var(--accent); line-height: 1; }
.doc-rail-text { writing-mode: vertical-rl; letter-spacing: .28em; font-size: 13px; color: var(--muted); }
.workspace-main { flex: 1; min-width: 0; min-height: 0; display: flex; flex-direction: column; background: #fff; border: 1px solid var(--line); border-radius: 12px; padding: 10px 14px 12px; overflow: hidden; }
.workspace-main :deep(.el-tabs) { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.workspace-main :deep(.el-tabs__header) { flex: none; margin-bottom: 8px; }
.workspace-main :deep(.el-tabs__content) { flex: 1; min-height: 0; overflow: hidden; }
.workspace-main :deep(.el-tab-pane) { height: 100%; min-height: 0; display: flex; flex-direction: column; gap: 8px; overflow: hidden; }
.cut-guide { flex: none; display: flex; align-items: center; gap: 6px; flex-wrap: wrap; padding: 8px 10px; border-radius: 8px; background: #faf8f3; border: 1px solid var(--line); color: var(--muted); font-size: 12px; line-height: 1.6; }
.cut-guide strong { color: var(--ink); font-weight: 600; }
.cut-guide-step { width: 18px; height: 18px; flex: none; border-radius: 50%; display: inline-grid; place-items: center; background: var(--accent); color: #fff; font-size: 11px; font-weight: 600; }
.cut-guide-sep { color: #c8c0b4; margin: 0 2px; }
.cut-toolbar { flex: none; display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.cut-toolbar .el-button + .el-button { margin-left: 0; }
.cut-count { margin-left: auto; color: var(--faint); font-size: 12px; }
.ai-split { flex: 1; min-height: 0; display: grid; grid-template-columns: minmax(0, 1.35fr) minmax(280px, .95fr); gap: 12px; align-items: stretch; }
.human-pane { min-width: 0; min-height: 0; display: flex; flex-direction: column; overflow: hidden; }
.ai-panel { min-width: 0; min-height: 0; display: flex; flex-direction: column; gap: 8px; border: 1px solid var(--line); border-radius: 12px; padding: 12px; background: #faf8f3; overflow: hidden; }
.ai-panel-head { flex: none; display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.ai-panel-heading { min-width: 0; flex: 1 1 150px; }
.ai-panel-title { font-weight: 600; font-size: 14px; color: var(--ink); line-height: 1.4; }
.ai-panel-sub { margin-top: 3px; font-size: 12px; color: var(--muted); line-height: 1.55; }
.ai-generate-btn { flex: none; margin-left: auto; }
.ai-panel-empty { flex: 1; min-height: 160px; display: grid; place-items: center; text-align: center; padding: 18px; border: 1px dashed var(--line-strong); border-radius: 10px; background: #fff; }
.ai-empty-title { font-size: 13px; font-weight: 600; color: var(--ink); margin-bottom: 6px; }
.ai-empty-sub { font-size: 12px; color: var(--faint); line-height: 1.7; max-width: 260px; margin: 0 auto; }
.ai-inline-empty { padding: 18px 10px; text-align: center; font-size: 12px; color: var(--faint); border: 1px dashed var(--line); border-radius: 8px; background: #fff; }
.ai-subhead { flex: none; font-size: 12px; font-weight: 600; color: var(--muted); padding-top: 2px; }
.panel-scroll { flex: 1; min-height: 0; overflow: auto; overscroll-behavior: contain; padding-right: 2px; }
.ai-cut-list, .ai-element-list, .ai-relation-list { display: flex; flex-direction: column; gap: 8px; max-height: none; }
.ai-cut-list, .ai-element-list { flex: 1; min-height: 0; }
.ai-relation-list { flex: 0 0 auto; max-height: 180px; overflow: auto; }
.ai-relation-list-short { max-height: 150px; }
.ai-cut-card { display: flex; gap: 8px; align-items: flex-start; background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 9px 10px; cursor: grab; transition: border-color .15s ease, box-shadow .15s ease; }
.ai-cut-card:hover { border-color: var(--line-strong); box-shadow: 0 2px 8px rgba(45, 36, 22, .06); }
.ai-cut-main { flex: 1; min-width: 0; }
.ai-cut-text { font-size: 13px; line-height: 1.65; color: var(--ink); white-space: pre-wrap; word-break: break-word; }
.ai-cut-reason { margin-top: 4px; font-size: 12px; color: var(--muted); line-height: 1.6; white-space: pre-wrap; word-break: break-word; }
.ai-element-card { background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 10px; cursor: default; }
.ai-element-head { font-size: 13px; color: var(--ink); margin-bottom: 4px; word-break: break-word; }
.ai-relation-card { background: #fff; border: 1px dashed var(--line-strong); border-radius: 8px; padding: 8px 10px; font-size: 12px; line-height: 1.5; cursor: default; word-break: break-word; }
.ai-card-foot { display: flex; align-items: center; gap: 8px; margin-top: 8px; flex-wrap: wrap; }
.ai-card-foot .el-button { margin-left: 0; }
.ai-applied-tag { font-size: 11.5px; color: #3f6b4f; background: #e9f0ea; border-radius: 999px; padding: 2px 8px; line-height: 1.5; }
.ai-relation-card :deep(.rel-expression) { margin-bottom: 2px; }
.cut-empty { border: 1px dashed var(--line-strong); border-radius: 10px; padding: 18px; display: flex; flex-direction: column; gap: 10px; align-items: flex-start; background: #fffdf9; }
.cut-empty-title { font-size: 14px; font-weight: 600; color: var(--ink); }
.cut-empty-sub { font-size: 12.5px; color: var(--muted); line-height: 1.75; }
.cut-list { border: 1px solid var(--line); border-radius: 10px; padding: 4px 8px; }
.cut-row {
  display: grid;
  grid-template-columns: 22px 34px minmax(0, 1fr) 40px;
  grid-template-areas:
    "dot id body body"
    "dot id reason delete";
  align-items: start;
  column-gap: 10px;
  row-gap: 8px;
  padding: 10px 2px;
  border-bottom: 1px solid #f0ede6;
  cursor: default;
}
.cut-row:last-child { border-bottom: none; }
.cut-row .merge-dot { grid-area: dot; margin-top: 3px; }
.cut-row .seg-id { grid-area: id; padding-top: 2px; }
.cut-body { grid-area: body; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.cut-body .seg-text { font-size: 13px; line-height: 1.65; word-break: break-word; }
.cut-sub { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; min-height: 18px; }
.cut-reason-input { grid-area: reason; width: 100%; max-width: 100%; }
.cut-delete-btn { grid-area: delete; margin: 0; padding: 0; height: 24px; font-size: 12px; justify-self: end; align-self: center; }
.elem-list { border: 1px solid var(--line); border-radius: 10px; padding: 4px 6px; }
.elem-controls { padding-left: 40px; }
.elem-controls :deep(.el-input) { flex: 1 1 150px; max-width: 220px; width: auto; }
.rel-list { border: 1px solid var(--line); border-radius: 10px; padding: 4px 8px; min-height: 90px; }
.hint { flex: none; padding: 2px 0; }
.ai-relations-panel { flex: 0 0 auto; max-height: 220px; margin-top: 2px; }
.ai-relations-panel .ai-relation-list { flex: 1; max-height: none; min-height: 40px; }
.diagram-tab-head { flex: none; display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.diagram-tab-head .tab-tip { margin-bottom: 0; padding-top: 4px; }
@media (max-width: 1320px) {
  .doc-shell { --doc-expanded: 320px; }
  .ai-split { grid-template-columns: minmax(0, 1.2fr) minmax(260px, .9fr); }
}
@media (max-width: 1280px) {
  .workbench { height: 100%; min-height: 0; }
}
@media (max-width: 1080px) {
  .workbench { height: auto; min-height: 100%; }
  .workspace-body { flex-direction: column; min-height: 0; }
  .doc-shell { width: 100%; height: 60vh; transition: height .34s cubic-bezier(.4, 0, .2, 1); }
  .doc-shell.collapsed { width: 100%; height: 42px; }
  .doc-pane { width: 100%; max-height: 60vh; }
  .doc-shell.collapsed .doc-pane { transform: translateY(-28px); }
  .doc-rail { width: 100%; height: 42px; flex-direction: row; padding: 0 12px; transform: translateY(14px); }
  .doc-shell.collapsed .doc-rail { transform: translateY(0); }
  .doc-rail-text { writing-mode: horizontal-tb; letter-spacing: .08em; }
  .workspace-main { min-height: 600px; overflow: visible; }
  .workspace-main :deep(.el-tabs) { min-height: 560px; }
  .workspace-main :deep(.el-tabs__content) { overflow: visible; }
  .workspace-main :deep(.el-tab-pane) { height: auto; overflow: visible; }
  .ai-split { grid-template-columns: minmax(0, 1fr); }
  .ai-panel { max-height: 520px; }
  .panel-scroll { max-height: 360px; }
  .cut-list, .elem-list, .rel-list { max-height: 360px; }
}

</style>
