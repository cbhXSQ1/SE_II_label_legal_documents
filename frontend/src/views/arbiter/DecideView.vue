<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { annotationApi, taskApi, adjudicationApi, userApi, documentApi } from '@/api'
import { normalizeGuideContent } from '@/utils/guide'
import { fetchAllMyTasks } from '@/utils/tasks'
import { presentTasks } from '@/utils/taskPresentation'
import { isArbiterTodoRow, isArbiterWaitingRow, isConfirmedRow, isOwnArbiter } from '@/utils/workbenchFilters'
import { percent, fmtDateTime } from '@/utils/format'
import {
  AI_FIELD_LIMITS,
  collectFieldLimitErrors,
  readableErrorMessage
} from '@/utils/ai'
import IntervalDiffTable from '@/components/IntervalDiffTable.vue'
import RelationDiffTable from '@/components/RelationDiffTable.vue'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import {
  classifyRelationConflict,
  isRelationConflict,
  isRelationValue,
  parseRelationFormula,
  relationTypeName,
  relationVerb,
  sortRelationConflicts
} from '@/utils/relationConflict'
import SourceDocumentPanel from '@/components/SourceDocumentPanel.vue'
import GuideReferenceDialog from '@/components/GuideReferenceDialog.vue'
import DifficultQuestionsDialog from '@/components/DifficultQuestionsDialog.vue'
import { useAiStore } from '@/store/ai'
import { useAuthStore } from '@/store/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const hasParams = computed(() => !!taskId.value && !!documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)
const needsPicker = computed(() => !taskId.value && !documentId.value)
const guideVisible = ref(false)
const guideContent = ref(normalizeGuideContent(null))
const ai = useAiStore()

const PHASE_LABELS = {
  DRAFT: '草稿',
  CUTTING_ANNOTATING: '切分标注中',
  CUTTING_ARBITRATING: '切分待裁定',
  STRUCTURED_ANNOTATING: '结构化标注中',
  STRUCTURED_ARBITRATING: '结构化待裁定',
  DIAGRAM_REVIEW_PENDING: '待图示审查',
  FINAL_CONFIRM_PENDING: '待最终确认',
  CONFIRMED: '已确认',
  WITHDRAWN: '已撤回'
}
const PHASE_TAGS = {
  DRAFT: 'info',
  CUTTING_ANNOTATING: 'primary',
  CUTTING_ARBITRATING: 'warning',
  STRUCTURED_ANNOTATING: 'primary',
  STRUCTURED_ARBITRATING: 'warning',
  DIAGRAM_REVIEW_PENDING: 'warning',
  FINAL_CONFIRM_PENDING: 'primary',
  CONFIRMED: 'success',
  WITHDRAWN: 'danger'
}
const ARBITRATING_PHASES = ['CUTTING_ARBITRATING', 'STRUCTURED_ARBITRATING']
const SUBMITTED_PHASES = ['DIAGRAM_REVIEW_PENDING', 'FINAL_CONFIRM_PENDING']

const pickerTasks = ref([])
function rowPhase(row) { return String(row?.raw?.phase || row?.phase || '').toUpperCase() }
function rowPhaseLabel(row) {
  const p = rowPhase(row)
  return row?.raw?.phaseLabel || row?.phaseLabel || PHASE_LABELS[p] || row?.statusLabel || p || '—'
}
function rowPhaseTag(row) {
  const p = rowPhase(row)
  return row?.raw?.statusTag || row?.statusTag || PHASE_TAGS[p] || 'info'
}
function rowDocumentId(row) {
  return row?.documents?.[0]?.id || row?.raw?.documentId
    || row?.raw?.documents?.[0]?.documentId || row?.raw?.documents?.[0]?.id || ''
}
// 裁定任务中心页签与仲裁员工作台语义分组保持一致：待裁定/待我处理/未结项/已确认/全部。
const DECIDE_TAB_DEFS = [
  { key: 'arbitration', label: '待裁定', match: (row) => row?.pendingArbitration === true },
  { key: 'todo', label: '待我处理', match: isArbiterTodoRow },
  { key: 'waiting', label: '未结项', match: isArbiterWaitingRow },
  { key: 'confirmed', label: '已确认', match: isConfirmedRow },
  { key: 'all', label: '全部', match: () => true }
]
const DECIDE_TAB_ALIASES = {
  'arbiter-todo': 'todo',
  'arbiter-waiting': 'waiting',
  'arbiter-confirmed': 'confirmed'
}
function resolveDecideTab(value) {
  const raw = String(value || '').trim()
  const mapped = DECIDE_TAB_ALIASES[raw] || raw
  return DECIDE_TAB_DEFS.some((tab) => tab.key === mapped) ? mapped : 'arbitration'
}
// /task/my 对仲裁员返回“仲裁员或最终审查人”的并集；裁定页只展示当前账号担任仲裁员的任务。
const pickerRows = computed(() => presentTasks(pickerTasks.value, { identity: 'ARBITER' })
  .filter((row) => {
    const raw = row.raw || {}
    const p = String(raw.phase || row.phase || '').toUpperCase()
    if (['WITHDRAWN', 'DRAFT'].includes(p) || ['WITHDRAWN', 'DRAFT'].includes(raw.status)) return false
    return isOwnArbiter(row, auth.accountId)
  }))
const decideTab = computed(() => resolveDecideTab(route.query.tab || route.query.preset))
const decideTabRows = computed(() => {
  const groups = { arbitration: [], todo: [], waiting: [], confirmed: [], all: pickerRows.value }
  for (const row of pickerRows.value) {
    if (row?.pendingArbitration === true) groups.arbitration.push(row)
    if (isArbiterTodoRow(row)) groups.todo.push(row)
    if (isArbiterWaitingRow(row)) groups.waiting.push(row)
    if (isConfirmedRow(row)) groups.confirmed.push(row)
  }
  return groups
})
const decideTabs = computed(() => DECIDE_TAB_DEFS.map((tab) => ({
  ...tab,
  count: decideTabRows.value[tab.key]?.length || 0
})))
const currentDecideRows = computed(() => decideTabRows.value[decideTab.value] || [])
function setDecideTab(key) {
  if (key === decideTab.value) return
  router.replace({ path: '/arbiter/decide', query: { tab: key } })
}
function pickerEntry(row) {
  const p = rowPhase(row)
  const query = { taskId: row.id, ...(rowDocumentId(row) ? { documentId: rowDocumentId(row) } : {}) }
  if (row?.pendingArbitration === true || p === 'CUTTING_ARBITRATING' || p === 'STRUCTURED_ARBITRATING') {
    return { label: '去裁定', path: '/arbiter/decide', query }
  }
  if (row?.pendingDiagramReview === true || p === 'DIAGRAM_REVIEW_PENDING') {
    return { label: '去图示审查', path: '/arbiter/review', query }
  }
  if (p === 'CONFIRMED') return { label: '查看最终版本', path: '/arbiter/final', query }
  if (row?.pendingFinalConfirm === true || p === 'FINAL_CONFIRM_PENDING') {
    return { label: '去最终确认', path: '/arbiter/final', query }
  }
  return { label: '查看进度', path: '/task/progress', query: { taskId: row.id } }
}
function openPickerRow(row) {
  const entry = pickerEntry(row)
  router.push({ path: entry.path, query: entry.query })
}
const loading = ref(false)
const round = ref('CUTTING')
const structuredPage = ref('annotation')
const taskInfo = ref(null)
const loadError = ref('')
const conflictError = ref('')
const phaseNotice = ref('')
const returnVisible = ref(false)
const returnAnnotatorIds = ref([])
const returnReason = ref('')
const returnSubmitting = ref(false)
const upstreamReturnVisible = ref(false)
const upstreamReturnReason = ref('')
const upstreamReturnSubmitting = ref(false)

function documentsOfTask(task) {
  const list = Array.isArray(task?.documents) ? task.documents : []
  const ids = list.map((doc) => (typeof doc === 'string' ? doc : (doc?.id || doc?.documentId))).filter(Boolean)
  if (ids.length) return ids
  if (Array.isArray(task?.documentIds) && task.documentIds.length) return task.documentIds.filter(Boolean)
  return task?.documentId ? [task.documentId] : []
}
function firstDocumentId(task) {
  return documentsOfTask(task)[0] || ''
}
function taskHasDocument(task, id) {
  const ids = documentsOfTask(task)
  return ids.length === 0 || ids.includes(id)
}
const documentOptions = computed(() => {
  const list = Array.isArray(taskInfo.value?.documents) ? taskInfo.value.documents : []
  const options = list
    .map((doc) => (typeof doc === 'string' ? { id: doc, title: doc } : {
      id: doc?.id || doc?.documentId || '',
      title: doc?.title || doc?.name || doc?.documentId || doc?.id || ''
    }))
    .filter((doc) => doc.id)
  if (options.length) return options
  return documentsOfTask(taskInfo.value).map((id) => ({ id, title: id }))
})
function switchDocument(id) {
  if (!id || id === documentId.value) return
  router.replace({ query: { ...route.query, documentId: id } })
}

function emptyData() {
  return {
    annotators: [], agreement: null, difference: null, documentText: '',
    conflicts: [], warnings: [], pairAgreements: [], maxAgreement: null,
    averageAgreement: null, allPairsAboveEighty: false, annotatorSegments: [],
    hasSubmissions: true, roundSubmitted: false
  }
}
const data = ref(emptyData())
const resolvedDiagram = ref([])
const resolvedSegments = ref([])
const submissionDiagrams = ref([])
const activeSubmissionDiagram = ref('')
const savingResolvedDiagram = ref(false)
const resolvedLoading = ref(false)
const resolvedError = ref('')
const resolvedMeta = ref({
  elementCount: 0, relationCount: 0, decidedConflicts: 0, pendingConflicts: 0,
  baseAnnotatorId: '', relationAnnotatorId: '', diagramId: ''
})
const resolvedBaseDiagram = ref([])
const resolvedRelations = ref([])
const layoutSource = ref('auto')
const diagramDirty = ref(false)
const documentMeta = ref(null)
const activeConflictId = ref('')
const activeSubmissionDiagramData = computed(() =>
  submissionDiagrams.value.find((item) => item.annotatorId === activeSubmissionDiagram.value) || null)

const decideVisible = ref(false)
const current = ref(null)
const mode = ref('adopt')
const selectedAnnotatorId = ref('')
const reason = ref('')
const submitting = ref(false)
const experts = ref([])
const expertQuestions = ref([])
const expertLoading = ref(false)
const expertReplyId = ref('')
const expertForm = reactive({
  expertId: '',
  guideClause: '',
  conflictLabel: '',
  annotatorResults: '',
  note: ''
})

const QUESTION_STATUS_LABEL = {
  PENDING: '待回复',
  REPLIED: '已回复',
  NEED_MORE: '需要补充信息',
  UNANSWERABLE: '无法判断'
}
const QUESTION_STATUS_TAG = {
  PENDING: 'warning',
  REPLIED: 'success',
  NEED_MORE: 'info',
  UNANSWERABLE: 'danger'
}
function questionStatus(q) {
  return String(q?.status || '').toUpperCase()
}
function isReplied(q) {
  if (!q) return false
  if (questionStatus(q) === 'REPLIED') return true
  if (q.repliedAt) return true
  return String(q.replyContent ?? '').trim() !== ''
}
function questionIdOf(q) {
  return q?.questionId || q?.id || ''
}
function replyIdOf(q) {
  // 优先使用后端返回的回复编号；旧后端只回问题编号时退化为按问题关联
  return q?.replyId || q?.expertReplyId || questionIdOf(q)
}
function questionContent(q) {
  return q?.content || [q?.guideClause, q?.annotatorResults].filter(Boolean).join('；') || '—'
}
function replyContent(q) {
  const text = String(q?.replyContent ?? '').trim()
  if (text) return text
  return [q?.conclusion, q?.reason].filter((v) => v != null && String(v).trim() !== '').join('；') || ''
}
// 每个冲突只保留最新一条问题（已回复优先），用于裁定弹窗展示与 expertReplyId 关联
const questionsByConflict = computed(() => {
  const map = new Map()
  for (const q of expertQuestions.value) {
    const key = q?.conflictId
    if (!key) continue
    const existing = map.get(key)
    if (!existing) { map.set(key, q); continue }
    if (isReplied(q) && !isReplied(existing)) { map.set(key, q); continue }
    if (isReplied(q) === isReplied(existing) && String(q.repliedAt || q.askedAt || '') > String(existing.repliedAt || existing.askedAt || '')) {
      map.set(key, q)
    }
  }
  return map
})
const currentExpertQuestion = computed(() => {
  if (!current.value?.conflictId) return null
  return questionsByConflict.value.get(current.value.conflictId) || null
})
// 冲突行已经带后端下发的专家状态时以它为准，避免问题列表尚未刷新导致重复提交。
const currentWaiting = computed(() => {
  const status = String(current.value?.expertStatus || '').toUpperCase()
  if (status === 'WAITING_EXPERT') return true
  if (status === 'REPLIED') return false
  return !!currentExpertQuestion.value && !isReplied(currentExpertQuestion.value)
})

function deriveLegacyPhase(task) {
  if (!task) return ''
  const status = String(task.status || '')
  const roundType = String(task.currentRoundType || '').toUpperCase()
  if (['DRAFT', 'WITHDRAWN', 'CONFIRMED'].includes(status)) return status
  if (status === 'CUTTING_PENDING') {
    return task.pendingArbitration === false ? 'CUTTING_ANNOTATING' : 'CUTTING_ARBITRATING'
  }
  if (status === 'STRUCTURED_PENDING') {
    if (task.pendingArbitration === true) return 'STRUCTURED_ARBITRATING'
    if (task.pendingDiagramReview === true) return 'DIAGRAM_REVIEW_PENDING'
    if (task.pendingFinalConfirm === true || task.roundSubmitted === true) return 'FINAL_CONFIRM_PENDING'
    return 'STRUCTURED_ANNOTATING'
  }
  if (status === 'REOPENED') {
    if (task.pendingArbitration === true) {
      return roundType === 'STRUCTURED' ? 'STRUCTURED_ARBITRATING' : 'CUTTING_ARBITRATING'
    }
    return roundType === 'STRUCTURED' ? 'STRUCTURED_ANNOTATING' : 'CUTTING_ANNOTATING'
  }
  if (status === 'CUTTING_CONFIRMED') return 'STRUCTURED_ANNOTATING'
  if (status === 'PUBLISHED') return roundType === 'STRUCTURED' ? 'STRUCTURED_ANNOTATING' : 'CUTTING_ANNOTATING'
  return ''
}

function defaultRoundOf(task) {
  const explicit = String(task?.phase || '').toUpperCase()
  if (explicit.startsWith('STRUCTURED_') || ['DIAGRAM_REVIEW_PENDING', 'FINAL_CONFIRM_PENDING', 'CONFIRMED'].includes(explicit)) {
    return 'STRUCTURED'
  }
  if (explicit.startsWith('CUTTING_') || ['DRAFT', 'WITHDRAWN'].includes(explicit)) return 'CUTTING'
  return ['STRUCTURED_PENDING', 'CONFIRMED'].includes(task?.status) ? 'STRUCTURED' : 'CUTTING'
}

const explicitPhase = computed(() => String(taskInfo.value?.phase || '').toUpperCase())
const phase = computed(() => explicitPhase.value || deriveLegacyPhase(taskInfo.value))
const phaseLabel = computed(() => taskInfo.value?.phaseLabel || PHASE_LABELS[phase.value] || phase.value || '')
const isWithdrawnPhase = computed(() => phase.value === 'WITHDRAWN')
const isConfirmedPhase = computed(() => phase.value === 'CONFIRMED')
const isArbitratingPhase = computed(() => ARBITRATING_PHASES.includes(phase.value))
const isSubmittedPhase = computed(() => SUBMITTED_PHASES.includes(phase.value))
const isWaitingPhase = computed(() => !!taskInfo.value && !isWithdrawnPhase.value && !isConfirmedPhase.value
  && !isArbitratingPhase.value && !isSubmittedPhase.value)
const pendingArbitration = computed(() => {
  const raw = taskInfo.value
  if (!raw) return false
  if (typeof raw.pendingArbitration === 'boolean') return raw.pendingArbitration
  return isArbitratingPhase.value
})
const pendingDiagramReview = computed(() => {
  const raw = taskInfo.value
  if (!raw) return false
  if (typeof raw.pendingDiagramReview === 'boolean') return raw.pendingDiagramReview
  return phase.value === 'DIAGRAM_REVIEW_PENDING'
})
const pendingFinalConfirm = computed(() => {
  const raw = taskInfo.value
  if (!raw) return false
  if (typeof raw.pendingFinalConfirm === 'boolean') return raw.pendingFinalConfirm
  return phase.value === 'FINAL_CONFIRM_PENDING'
})
const returned = computed(() => taskInfo.value?.returned === true)
const annotatorsSubmitted = computed(() => {
  const raw = taskInfo.value
  if (!raw) return false
  if (typeof raw.annotatorsSubmitted === 'boolean') return raw.annotatorsSubmitted
  return isArbitratingPhase.value || isSubmittedPhase.value || isConfirmedPhase.value
})
const readOnly = computed(() => isConfirmedPhase.value)
const stageReady = computed(() => !!taskInfo.value && !isWithdrawnPhase.value
  && (isArbitratingPhase.value || isSubmittedPhase.value || isConfirmedPhase.value))
const availableRounds = computed(() => {
  if (!taskInfo.value) return []
  const workflow = taskInfo.value.workflow || {}
  const cuttingRequired = workflow.cuttingRequired !== false && workflow.mode !== 'DIRECT_STRUCTURED'
  return cuttingRequired ? ['CUTTING', 'STRUCTURED'] : ['STRUCTURED']
})
const statusHint = computed(() => {
  if (loadError.value) return loadError.value
  if (!taskInfo.value) return '正在加载任务信息…'
  if (isWithdrawnPhase.value) return '任务已撤回，不能继续裁定'
  if (readOnly.value) return '任务已确认，当前为只读状态，不能继续裁定冲突'
  if (!stageReady.value) return ''
  return ''
})
const waitingPhaseMessage = computed(() => {
  if (!taskInfo.value || !isWaitingPhase.value) return ''
  if (phase.value === 'DRAFT') return '当前阶段：草稿。任务尚未发布，暂不能裁定'
  const label = phaseLabel.value || '未知阶段'
  const detail = annotatorsSubmitted.value
    ? '本轮裁定已提交，请等待后续处理'
    : '需等待当前轮所有标注员提交（或重新提交被退回的标注）后再裁定'
  return `当前阶段：${label}。${detail}`
})
const bannerStatusText = computed(() => {
  if (isWithdrawnPhase.value) return '已撤回'
  if (readOnly.value) return '已确认，只读'
  if (isSubmittedPhase.value) return phaseLabel.value || '本轮已提交'
  if (isArbitratingPhase.value) return phaseLabel.value || '裁定中'
  return phaseLabel.value || '等待中'
})
const bannerStatusTag = computed(() => {
  if (isWithdrawnPhase.value) return 'danger'
  if (readOnly.value) return 'info'
  if (isSubmittedPhase.value) return 'success'
  if (isArbitratingPhase.value) return 'warning'
  return 'info'
})

const tableAnnotators = computed(() => {
  if (data.value.annotators?.length) return data.value.annotators
  const ids = taskInfo.value?.annotatorIds || []
  const names = taskInfo.value?.annotators || []
  return ids.map((id, i) => ({ id, name: names[i] || id }))
})
const relationNameMap = computed(() => Object.fromEntries(
  (guideContent.value?.relations || [])
    .map((item) => [String(item?.code || item?.type || '').toUpperCase(), item?.name || ''])
    .filter(([code]) => code)
))
const conflictList = computed(() => data.value.conflicts || [])
const elementConflictList = computed(() => conflictList.value.filter((row) => !isRelationConflict(row)))
const relationConflictList = computed(() => sortRelationConflicts(conflictList.value.filter((row) => isRelationConflict(row))))
const relationConflictSummary = computed(() => {
  const summary = { matched: 0, mismatch: 0, misjudged: 0 }
  for (const row of relationConflictList.value) {
    const info = classifyRelationConflict(row)
    if (summary[info.key] !== undefined) summary[info.key] += 1
  }
  return summary
})
const resolvedRelationLabels = computed(() => (resolvedRelations.value || []).map((rel, index) => {
  const rawFormal = String(rel?.formal || rel?.formalExpression || '').trim()
  const parsed = parseRelationFormula(rawFormal)
  const code = String(rel?.type || parsed.code || '').trim().toUpperCase()
  const members = Array.isArray(rel?.members)
    ? rel.members
    : (Array.isArray(rel?.elementIds) ? rel.elementIds : parsed.members)
  const formal = rawFormal || (code ? `${code}(${members.join(', ')})` : `关系${index + 1}`)
  return {
    id: String(rel?.id || rel?.relationId || rel?.relationNo || `R${index + 1}`),
    label: `${relationTypeName(code || parsed.code, relationNameMap.value)} ${formal}`
  }
}))
const layoutSourceLabel = computed(() => {
  if (layoutSource.value === 'auto') return '按裁定自动生成'
  const hit = submissionDiagrams.value.find((item) => String(item.annotatorId) === String(layoutSource.value))
  return hit ? `采用 ${hit.annotatorName || hit.annotatorId} 的节点坐标` : '按裁定自动生成'
})
const decidedCount = computed(() => conflictList.value.filter((item) => item.decided).length)
const undecidedCount = computed(() => conflictList.value.filter((item) => !item.decided).length)
const currentIsRelation = computed(() => isRelationConflict(current.value))
const decideDialogTitle = computed(() => {
  if (current.value?.decided) return '修改裁定'
  return currentIsRelation.value ? '裁定关系差异' : '裁定区间差异'
})
const roundFrozen = computed(() => readOnly.value || isSubmittedPhase.value || !!data.value.roundSubmitted)
const isTaskArbiter = computed(() => isOwnArbiter(taskInfo.value, auth.accountId))
const arbitratingRound = computed(() => (phase.value === 'CUTTING_ARBITRATING' ? 'CUTTING'
  : (phase.value === 'STRUCTURED_ARBITRATING' ? 'STRUCTURED' : '')))
// 结构化裁定未冻结时，任务仲裁员可将任务退回切分轮重新裁定。
const canReturnToCutting = computed(() => round.value === 'STRUCTURED'
  && phase.value === 'STRUCTURED_ARBITRATING'
  && isArbitratingPhase.value
  && !roundFrozen.value
  && !readOnly.value
  && isTaskArbiter.value)
const canReturn = computed(() => stageReady.value && !readOnly.value && !roundFrozen.value
  && pendingArbitration.value && isArbitratingPhase.value
  && (!arbitratingRound.value || round.value === arbitratingRound.value))
const canSubmitCurrentRound = computed(() => stageReady.value && !readOnly.value && !roundFrozen.value
  && isArbitratingPhase.value && (!arbitratingRound.value || round.value === arbitratingRound.value)
  && data.value.hasSubmissions !== false)
const returnCandidates = computed(() => {
  const list = Array.isArray(data.value.annotators) && data.value.annotators.length
    ? data.value.annotators
    : tableAnnotators.value
  return list.map((item) => ({
    id: String(item?.id || item?.annotatorId || ''),
    name: String(item?.name || item?.annotatorName || item?.id || item?.annotatorId || '')
  })).filter((item) => item.id)
})
const roundWaiting = computed(() => stageReady.value && !isSubmittedPhase.value
  && !conflictError.value && !data.value.hasSubmissions && (data.value.conflicts || []).length === 0)
const roundBlocked = computed(() => roundWaiting.value || !!conflictError.value)
const waitingText = computed(() => (round.value === 'STRUCTURED'
  ? '当前尚无标注轮提交的分歧' : '当前尚无切分轮提交的分歧'))
const roundBusy = ref(false)
const difficultVisible = ref(false)

const documentFullText = computed(() => data.value.documentText
  || documentMeta.value?.reasonText || documentMeta.value?.content || '')
const documentTitle = computed(() => documentMeta.value?.title
  || documentOptions.value.find((doc) => doc.id === documentId.value)?.title || '裁判文书')
const conflictHighlights = computed(() => (data.value.conflicts || [])
  .filter((row) => Number.isFinite(Number(row.start)) && Number.isFinite(Number(row.end))
    && Number(row.end) > Number(row.start))
  .map((row) => ({
    id: String(row.conflictId),
    start: Number(row.start),
    end: Number(row.end),
    label: `${row.differenceType || '冲突'} [${row.start}, ${row.end})`
  })))

const resolvedBaseText = computed(() => {
  const baseId = resolvedMeta.value.baseAnnotatorId
  if (!baseId) return ''
  const base = annotatorName(baseId)
  const relationId = resolvedMeta.value.relationAnnotatorId
  const relationNameText = relationId && relationId !== baseId ? annotatorName(relationId) : ''
  const pending = Number(resolvedMeta.value.pendingConflicts || 0)
  const suffix = pending > 0
    ? `（当前仍有 ${pending} 项冲突未裁定，未裁定部分暂沿用该基准作为预览，最终以逐项裁定为准）`
    : '（所有冲突均已裁定，图示按裁定结果合成）'
  return relationNameText
    ? `要素/结构基准：${base}；关系基准：${relationNameText}。${suffix}`
    : `基准标注员：${base}。${suffix}`
})

function focusConflict(row) {
  if (!row?.conflictId) return
  activeConflictId.value = activeConflictId.value === row.conflictId ? '' : row.conflictId
}

const selectedValue = computed(() => {
  if (!current.value) return null
  return (current.value.values || []).find((item) => item.annotatorId === selectedAnnotatorId.value) || null
})

function isCuttingValue(value) {
  const type = String(value?.type || '').trim()
  if (type === '切分') return true
  return !type && /^切分\s*\[/.test(String(value?.value || '').trim())
}

// 采用值：优先后端给的 value，type 为空或 value 缺失时回退 type，避免切分轮被误判为空。
function adoptValue(value) {
  const text = String(value?.value ?? '').trim()
  if (text) return text
  return String(value?.type ?? '').trim()
}

function valueText(value) {
  if (!value) return '未标注'
  if (isCuttingValue(value)) return adoptValue(value) || '切分'
  if (isRelationValue(value)) return relationFormulaOf(value) || value.value || '关系'
  return value.type || value.value || '未标注'
}

function relationFormulaOf(item) {
  const parsed = parseRelationFormula(item)
  return parsed.formal || String(item?.value ?? item?.formal ?? '').trim() || '关系'
}

function relationTypeOf(item) {
  const parsed = parseRelationFormula(item)
  return relationTypeName(parsed.code, relationNameMap.value)
}

function relationVerbOf(item) {
  const parsed = parseRelationFormula(item)
  return relationVerb(parsed.code, relationNameMap.value)
}

function relationMembersOf(item) {
  const parsed = parseRelationFormula(item)
  const byId = new Map((resolvedSegments.value || []).map((seg) => [String(seg.id), seg]))
  return parsed.members.map((id) => {
    const seg = byId.get(String(id))
    return { id, text: String(seg?.text || '').trim() }
  })
}

function annotatorName(id) {
  const byTask = tableAnnotators.value.find((item) => item.id === id)?.name
  if (byTask) return byTask
  const hit = (current.value?.values || []).find((item) => item.annotatorId === id)
  return hit?.annotatorName || id || '—'
}

// 裁定弹窗中避免重复展示区块原文或值标签本身已包含的内容。
function detailForDecide(item) {
  if (!item || item.covered === false) return ''
  if (currentIsRelation.value) return ''
  const detail = String(item.detail || '').trim()
  if (!detail) return ''
  if (detail === String(current.value?.text || '').trim()) return ''
  if (detail === adoptValue(item)) return ''
  return detail
}

// 深链校验：参数缺失/任务不存在/文书不匹配时给出明确提示，而不是空白页。
function invalid(message) {
  ai.resetToSite()
  loadError.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  data.value = emptyData()
}

function goPicker() {
  router.push({ path: '/arbiter/decide' })
}

function goFinal() {
  router.push({
    path: '/arbiter/final',
    query: { taskId: taskId.value, ...(documentId.value ? { documentId: documentId.value } : {}) }
  })
}

function goReview() {
  router.push({
    path: '/arbiter/review',
    query: { taskId: taskId.value, ...(documentId.value ? { documentId: documentId.value } : {}) }
  })
}

async function loadExperts() {
  try {
    const res = await userApi.list({ identity: 'EXPERT' })
    experts.value = (res?.users || []).filter((u) => !u.identity || u.identity === 'EXPERT')
  } catch (e) {
    experts.value = []
  }
}

// 仲裁员按 taskId 查询本任务的专家问题与回复
async function loadExpertQuestions() {
  if (!taskId.value) {
    expertQuestions.value = []
    return
  }
  expertLoading.value = true
  try {
    const res = await adjudicationApi.expertQuestionsOfTask(taskId.value, { silent: true })
    const list = Array.isArray(res) ? res : (res?.records || res?.questions || res?.items || [])
    // 多文书任务的冲突编号可能重复，当前裁定页只取本片文书的问题。
    const scoped = Array.isArray(list)
      ? list.filter((item) => item && (!item.documentId || item.documentId === documentId.value))
      : []
    expertQuestions.value = scoped
  } catch (e) {
    expertQuestions.value = []
  } finally {
    expertLoading.value = false
  }
}

// 把区间上的多人取值拼成文本，供专家问题留档。
function annotatorResultsText(row) {
  if (isRelationConflict(row)) {
    return (row?.values || []).map((item) => {
      const name = item.annotatorName || annotatorName(item.annotatorId)
      if (item.covered === false) return `${name}：未标注此关系`
      const members = relationMembersOf(item).map((member) => member.id).join('、')
      return `${name}：${relationTypeOf(item)} ${relationFormulaOf(item)}${members ? `（涉及 ${members}）` : ''}`
    }).join('；')
  }
  return (row?.values || []).map((item) => {
    const name = item.annotatorName || annotatorName(item.annotatorId)
    const text = item.covered === false ? '不同切分/未覆盖' : valueText(item)
    const detail = String(item.detail || '').trim()
    const detailText = detail && detail !== text && detail !== String(row?.text || '').trim()
      ? `（${detail}）` : ''
    return `${name}：${text}${detailText}`
  }).join('；')
}

// 各标注员取值对象，作为 decide 的 valueB 一并提交，便于后端精确回读。
function annotatorValuesPayload(row, selectedId = '', selectedValue = '') {
  return JSON.stringify({
    selectedAnnotatorId: selectedId || '',
    selectedValue: selectedValue || '',
    values: row?.values || []
  })
}

function baseDecidePayload(row, selectedId = '', selectedValue = '') {
  const first = row?.values?.[0]
  return {
    taskId: taskId.value,
    documentId: documentId.value,
    round: round.value,
    conflictId: row.conflictId,
    differenceType: row.differenceType || '区间标注',
    differenceObject: `${row.start}:${row.end}`,
    valueA: selectedValue || (first ? adoptValue(first) : ''),
    valueB: annotatorValuesPayload(row, selectedId, selectedValue),
    conflictKind: String(row.differenceType || '').includes('关系')
      ? 'RELATION' : (round.value === 'CUTTING' ? 'CUTTING' : 'ELEMENT'),
    targetStart: row.start,
    targetEnd: row.end,
    selectedAnnotatorId: selectedId || '',
    selectedPayload: selectedValue || ''
  }
}

let taskEpoch = 0
let conflictSeq = 0

async function load(keepRound = false) {
  loadError.value = ''
  // 同一任务内切换文书或重新加载时，丢弃旧页面尚未返回的 AI 请求，避免回填到新文书
  ai.cancelSend(false)
  if (needsPicker.value) {
    await ai.resetToSite()
    loading.value = true
    try {
      pickerTasks.value = (await fetchAllMyTasks()).tasks || []
    } catch (e) {
      pickerTasks.value = []
    } finally {
      loading.value = false
    }
    return
  }
  if (taskId.value && !documentId.value) {
    loading.value = true
    try {
      const task = await taskApi.detail(taskId.value, { silent: true })
      const docId = firstDocumentId(task)
      if (docId) {
        router.replace({ query: { ...route.query, documentId: docId } })
        return
      }
      invalid('任务没有可用的文书')
    } catch (e) {
      invalid('任务不存在或无权访问')
    } finally {
      loading.value = false
    }
    return
  }
  if (hasPartialParams.value) {
    invalid('缺少任务参数')
    return
  }

  if (!keepRound) structuredPage.value = 'annotation'
  const epoch = ++taskEpoch
  conflictSeq++
  loading.value = true
  conflictError.value = ''
  try {
    let task = null
    let taskFailure = ''
    try {
      task = await taskApi.detail(taskId.value, { silent: true })
    } catch (e) {
      task = null
      taskFailure = readableErrorMessage(e, '任务不存在或无权访问')
    }
    if (epoch !== taskEpoch) return
    if (!task || task.id !== taskId.value) {
      invalid(taskFailure || '任务不存在或无权访问')
      return
    }
    if (!taskHasDocument(task, documentId.value)) {
      invalid('文书不存在或不属于该任务')
      return
    }
    taskInfo.value = task
    ai.setScope('TASK', taskId.value, task.name || '')
    const guideRes = await annotationApi.guide(taskId.value, { silent: true }).catch(() => null)
    if (epoch !== taskEpoch) return
    guideContent.value = normalizeGuideContent(guideRes)
    // 切分轮提交后停留在切分轮只读结果页；仅进入标注轮任务时默认标注轮。
    const preferred = route.query.round
    const fallback = defaultRoundOf(task)
    if (keepRound && availableRounds.value.includes(round.value)) {
      // 保留当前选择，不因提交后的状态变化自动跳轮次
    } else if (preferred && availableRounds.value.includes(preferred)) {
      round.value = preferred
    } else if (availableRounds.value.includes(fallback)) {
      round.value = fallback
    } else {
      round.value = availableRounds.value[0] || 'CUTTING'
    }
    const initialRound = round.value
    data.value = emptyData()
    activeConflictId.value = ''
    await loadConflicts(epoch)
    if (epoch !== taskEpoch) return
    // 默认进入当前轮无提交时，自动探测另一可用轮次是否有提交，避免页面看起来像加载失败。
    if (!keepRound && !preferred && data.value.hasSubmissions === false && !conflictError.value
        && availableRounds.value.length > 1) {
      let picked = initialRound
      for (const candidate of availableRounds.value) {
        if (candidate === initialRound) continue
        await loadConflicts(epoch, candidate)
        if (epoch !== taskEpoch) return
        if (!conflictError.value && data.value.hasSubmissions !== false) {
          picked = candidate
          break
        }
      }
      round.value = picked
      await loadConflicts(epoch)
      if (epoch !== taskEpoch) return
    }
    loading.value = false
    await Promise.all([
      loadDocumentMeta(epoch),
      loadExpertQuestions(),
      loadResolvedDiagram(epoch),
      loadSubmissionDiagrams(epoch)
    ])
  } catch (e) {
    if (epoch !== taskEpoch) return
    const message = String(e?.message || '')
    invalid(message.includes('撤回') ? message : '任务或文书不存在，请重新选择')
  } finally {
    if (epoch === taskEpoch) loading.value = false
  }
}

async function loadDocumentMeta(epoch = taskEpoch) {
  if (!hasParams.value || !documentId.value) {
    documentMeta.value = null
    return
  }
  try {
    const res = await documentApi.detail(documentId.value, { silent: true })
    if (epoch === taskEpoch) documentMeta.value = res || null
  } catch (e) {
    if (epoch === taskEpoch) documentMeta.value = null
  }
}

async function loadSubmissionDiagrams(epoch = taskEpoch) {
  if (!hasParams.value || !stageReady.value || round.value !== 'STRUCTURED') {
    submissionDiagrams.value = []
    activeSubmissionDiagram.value = ''
    return
  }
  try {
    const res = await adjudicationApi.submissionDiagrams({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value
    }, { silent: true })
    if (epoch !== taskEpoch) return
    const list = Array.isArray(res) ? res : (res?.data || [])
    submissionDiagrams.value = list.map((item) => {
      let parsed = []
      try { parsed = item.diagramJson ? JSON.parse(item.diagramJson) : [] } catch (e) { parsed = [] }
      return { ...item, diagram: parsed }
    })
    if (!submissionDiagrams.value.some((item) => item.annotatorId === activeSubmissionDiagram.value)) {
      activeSubmissionDiagram.value = submissionDiagrams.value[0]?.annotatorId || ''
    }
  } catch (e) {
    if (epoch === taskEpoch) submissionDiagrams.value = []
  }
}

function cloneResolvedDiagram(list) {
  try {
    return JSON.parse(JSON.stringify(Array.isArray(list) ? list : []))
  } catch (e) {
    return []
  }
}

function layoutHintOf(annotatorId) {
  const item = submissionDiagrams.value.find((entry) => String(entry.annotatorId) === String(annotatorId))
  const diagram = Array.isArray(item?.diagram) ? item.diagram[0] : null
  if (!diagram) return null
  return {
    nodes: Object.fromEntries((Array.isArray(diagram.nodes) ? diagram.nodes : []).map((node) => [String(node.id), node])),
    relNodes: Object.fromEntries((Array.isArray(diagram.relNodes) ? diagram.relNodes : []).map((node) => [String(node.id), node]))
  }
}

// 图示结构始终以第一页裁定出的要素/关系为准；布局底稿仅覆盖同名节点坐标。
function syncResolvedDiagramFromSource() {
  const base = cloneResolvedDiagram(resolvedBaseDiagram.value)
  if (!layoutSource.value || layoutSource.value === 'auto') {
    resolvedDiagram.value = base
    return
  }
  const hint = layoutHintOf(layoutSource.value)
  if (!hint) {
    layoutSource.value = 'auto'
    resolvedDiagram.value = base
    return
  }
  resolvedDiagram.value = base.map((diagram) => ({
    ...diagram,
    nodes: (Array.isArray(diagram.nodes) ? diagram.nodes : []).map((node) => {
      const hit = hint.nodes[String(node.id)]
      if (!hit) return node
      const x = Number(hit.x)
      const y = Number(hit.y)
      return Number.isFinite(x) && Number.isFinite(y) ? { ...node, x, y } : node
    }),
    relNodes: (Array.isArray(diagram.relNodes) ? diagram.relNodes : []).map((node) => {
      const hit = hint.relNodes[String(node.id)]
      if (!hit) return node
      const x = Number(hit.x)
      const y = Number(hit.y)
      return Number.isFinite(x) && Number.isFinite(y) ? { ...node, x, y } : node
    })
  }))
}

function onLayoutSourceChange() {
  syncResolvedDiagramFromSource()
  diagramDirty.value = true
}

function resetResolvedLayout() {
  layoutSource.value = 'auto'
  syncResolvedDiagramFromSource()
  diagramDirty.value = true
}

async function loadResolvedDiagram(epoch = taskEpoch) {
  resolvedError.value = ''
  if (!hasParams.value || !stageReady.value || round.value !== 'STRUCTURED') {
    resolvedDiagram.value = []
    resolvedBaseDiagram.value = []
    resolvedSegments.value = []
    resolvedRelations.value = []
    layoutSource.value = 'auto'
    diagramDirty.value = false
    return
  }
  resolvedLoading.value = true
  try {
    const res = await adjudicationApi.resolvedDiagram({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value
    }, { silent: true })
    if (epoch !== taskEpoch) return
    const payload = res?.diagram || res?.data?.diagram || []
    resolvedBaseDiagram.value = cloneResolvedDiagram(Array.isArray(payload) ? payload : [])
    resolvedSegments.value = Array.isArray(res?.segments) ? res.segments : []
    resolvedRelations.value = Array.isArray(res?.relations) ? res.relations : []
    resolvedMeta.value = {
      elementCount: res?.elementCount ?? 0,
      relationCount: res?.relationCount ?? 0,
      decidedConflicts: res?.decidedConflicts ?? 0,
      pendingConflicts: res?.pendingConflicts ?? 0,
      baseAnnotatorId: res?.baseAnnotatorId || '',
      relationAnnotatorId: res?.relationAnnotatorId || '',
      diagramId: res?.diagramId || ''
    }
    syncResolvedDiagramFromSource()
    diagramDirty.value = false
    if (!resolvedDiagram.value.length) {
      resolvedError.value = '当前轮次暂无标注员提交的图示数据'
    }
  } catch (e) {
    if (epoch === taskEpoch) {
      resolvedDiagram.value = []
      resolvedBaseDiagram.value = []
      resolvedSegments.value = []
      resolvedRelations.value = []
      resolvedError.value = e?.message || '裁定图示加载失败'
    }
  } finally {
    if (epoch === taskEpoch) resolvedLoading.value = false
  }
}

function onResolvedDiagramChange(value) {
  resolvedDiagram.value = value
  diagramDirty.value = true
}
async function saveResolvedDiagram() {
  if (savingResolvedDiagram.value || !resolvedDiagram.value.length) return
  savingResolvedDiagram.value = true
  try {
    const saved = await adjudicationApi.saveArbiterDiagram({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value,
      diagram: resolvedDiagram.value
    })
    const savedId = typeof saved === 'string'
      ? saved
      : (saved?.diagramId || saved?.data?.diagramId || saved?.data || saved?.id || 'saved')
    resolvedMeta.value = { ...resolvedMeta.value, diagramId: String(savedId || 'saved') }
    diagramDirty.value = false
    ElMessage.success('裁定图示已保存，最终确认将使用这份图示')
  } catch (e) {
    // 拦截器已提示
  } finally {
    savingResolvedDiagram.value = false
  }
}

async function loadConflicts(epoch = taskEpoch, targetRound = round.value) {
  if (!hasParams.value) return
  const seq = ++conflictSeq
  conflictError.value = ''
  if (!stageReady.value) {
    data.value = emptyData()
    return
  }
  data.value = emptyData()
  try {
    const res = await adjudicationApi.intervalConflicts({
      taskId: taskId.value,
      documentId: documentId.value,
      round: targetRound
    }, { silent: true })
    // 只接受当前任务 + 最后一次请求的响应，防止快速切换轮次时旧数据覆盖新数据。
    if (seq !== conflictSeq || epoch !== taskEpoch) return
    data.value = {
      annotators: Array.isArray(res?.annotators) ? res.annotators : [],
      agreement: res?.agreement ?? null,
      difference: res?.difference ?? null,
      documentText: res?.documentText || '',
      conflicts: res?.conflicts || [],
      warnings: Array.isArray(res?.warnings) ? res.warnings : [],
      pairAgreements: Array.isArray(res?.pairAgreements) ? res.pairAgreements : [],
      maxAgreement: res?.maxAgreement ?? null,
      averageAgreement: res?.averageAgreement ?? null,
      allPairsAboveEighty: !!res?.allPairsAboveEighty,
      annotatorSegments: Array.isArray(res?.annotatorSegments) ? res.annotatorSegments : [],
      hasSubmissions: res?.hasSubmissions !== false,
      roundSubmitted: !!res?.roundSubmitted
    }
  } catch (e) {
    if (seq !== conflictSeq || epoch !== taskEpoch) return
    const message = String(e?.response?.data?.message || e?.message || '').trim()
    data.value = { ...emptyData(), hasSubmissions: false, conflicts: [] }
    // “当前轮没有可用提交”属于业务空态，不是错误；其余加载失败保留本地错误态与重试入口
    if (!/没有可用提交|暂无.*提交|尚未提交|没有.*提交/.test(message)) {
      conflictError.value = readableErrorMessage(e, '裁定数据加载失败，请重试')
    }
  }
}

function retryConflicts() {
  conflictError.value = ''
  loadConflicts()
  loadResolvedDiagram()
  loadSubmissionDiagrams()
}

function openRow(row, nextMode, options = {}) {
  if (!stageReady.value) {
    ElMessage.warning('任务尚未进入裁定阶段')
    return
  }
  if (roundFrozen.value) {
    ElMessage.warning(readOnly.value ? '任务已确认，当前为只读状态' : '本轮裁定已提交，当前不可修改')
    return
  }
  focusConflict(row)
  current.value = row
  mode.value = nextMode
  // 修改已裁定项时回填原选择与理由（历史超长值按当前上限截断）
  reason.value = row?.decided ? String(row.reason || '').slice(0, AI_FIELD_LIMITS.reason) : ''
  // 存在专家回复时自动带上 expertReplyId，允许专家回复后重新裁定
  const replied = questionsByConflict.value.get(row.conflictId)
  expertReplyId.value = options.expertReplyId
    || (replied && isReplied(replied) ? replyIdOf(replied) : '')
  const existing = row?.decided && row.selectedAnnotatorId
    && (row.values || []).some((item) => item.annotatorId === row.selectedAnnotatorId)
    ? row.selectedAnnotatorId : ''
  // 跨行元素只用于展示，默认值必须排除，避免把“覆盖更大区间”误当成当前行结果。
  const preferred = (row.values || []).find(
    (item) => item.covered !== false && item.crossRow !== true && adoptValue(item)
  )
    || (row.values || []).find((item) => item.covered !== false && adoptValue(item))
    || (row.values || [])[0]
  selectedAnnotatorId.value = existing || preferred?.annotatorId || ''
  Object.assign(expertForm, {
    expertId: experts.value.length === 1 ? experts.value[0].id : '',
    guideClause: '',
    conflictLabel: [row.differenceType, `${row.start}:${row.end}`].filter(Boolean).join(' / ').slice(0, AI_FIELD_LIMITS.conflictLabel),
    annotatorResults: annotatorResultsText(row).slice(0, AI_FIELD_LIMITS.annotatorResults),
    note: ''
  })
  decideVisible.value = true
}

function openDecide(row, options = {}) {
  openRow(row, 'adopt', options)
}

function openExpert(row) {
  if (String(row?.expertStatus || '').toUpperCase() === 'WAITING_EXPERT') {
    ElMessage.info('该冲突正在等待专家回复，请勿重复提交')
    return
  }
  const existing = questionsByConflict.value.get(row.conflictId)
  if (existing && !isReplied(existing)) {
    ElMessage.info('该冲突已有待回复的专家问题，请等待专家回复后再重新裁定')
    return
  }
  openRow(row, 'expert')
}

// 专家回复后，从问题列表直接回到对应冲突重新裁定
function reDecideFromQuestion(question) {
  const row = (data.value.conflicts || []).find((item) => item.conflictId === question?.conflictId)
  if (!row) {
    ElMessage.info('未找到对应冲突，可能已处理或不在当前轮次')
    return
  }
  openDecide(row, { expertReplyId: replyIdOf(question) })
}

function onSubmit() {
  if (mode.value === 'expert') return onAskExpert()
  return onDecide()
}

async function onDecide() {
  if (submitting.value || !current.value) return
  if (readOnly.value) {
    ElMessage.warning('任务已确认，当前为只读状态，不能继续裁定冲突')
    return
  }
  const picked = selectedValue.value
  if (!picked) {
    ElMessage.warning('请选择要采用的标注员结果')
    return
  }
  if (picked.covered === false) {
    ElMessage.warning('该标注员在此区间为不同切分或未覆盖，请选择其他标注员')
    return
  }
  const result = adoptValue(picked)
  if (!result) {
    ElMessage.warning('该标注员在此区间没有可采用的标注值，请选择其他标注员')
    return
  }
  if (!reason.value.trim()) {
    ElMessage.warning('请填写裁定理由')
    return
  }
  const name = picked.annotatorName || annotatorName(picked.annotatorId)
  submitting.value = true
  try {
    await adjudicationApi.decide({
      ...baseDecidePayload(current.value, picked.annotatorId, result),
      valueA: result,
      method: `选择 ${name}`,
      result,
      reason: reason.value.trim().slice(0, AI_FIELD_LIMITS.reason),
      ...(expertReplyId.value ? { expertReplyId: expertReplyId.value } : {})
    })
    decideVisible.value = false
    ElMessage.success(current.value?.decided ? '已更新裁定结果' : '已保存裁定结果')
    // 保持当前轮次，不自动跳轮次；全部裁定后由底部按钮显式提交。
    await load(true)
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

async function submitCurrentRound() {
  if (roundBusy.value || roundFrozen.value || !canSubmitCurrentRound.value) return
  if (undecidedCount.value > 0) {
    ElMessage.warning(`还有 ${undecidedCount.value} 项分歧未裁定`)
    return
  }
  const label = round.value === 'CUTTING' ? '切分轮裁定' : '标注轮裁定'
  try {
    await ElMessageBox.confirm(
      `确认提交${label}？提交后本轮裁定将冻结，不再允许直接修改。`,
      '提交本轮裁定',
      { type: 'warning', confirmButtonText: '提交', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  roundBusy.value = true
  try {
    await adjudicationApi.roundSubmit({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value
    })
    const submittedRound = round.value
    await load(true)
    round.value = submittedRound
    phaseNotice.value = ''
    ElMessage.success(`${label}已提交`)
  } catch (e) {
    // 拦截器已提示
  } finally {
    roundBusy.value = false
  }
}

function openUpstreamReturnDialog() {
  if (!canReturnToCutting.value) return
  upstreamReturnReason.value = ''
  upstreamReturnVisible.value = true
}

async function confirmUpstreamReturn() {
  if (upstreamReturnSubmitting.value) return
  const text = upstreamReturnReason.value.trim()
  if (!text) {
    ElMessage.warning('请填写退回切分轮的原因')
    return
  }
  upstreamReturnSubmitting.value = true
  try {
    await adjudicationApi.returnToRound({
      taskId: taskId.value,
      documentId: documentId.value,
      targetRound: 'CUTTING',
      reason: text
    })
    upstreamReturnVisible.value = false
    upstreamReturnReason.value = ''
    ElMessage.success('已退回切分轮重新裁定')
    phaseNotice.value = ''
    round.value = 'CUTTING'
    if (route.query.round) {
      const query = { ...route.query }
      delete query.round
      await router.replace({ path: route.path, query })
    }
    await load(true)
  } catch (e) {
    // 拦截器已提示
  } finally {
    upstreamReturnSubmitting.value = false
  }
}

function openReturnDialog() {
  if (!canReturn.value) return
  returnAnnotatorIds.value = returnCandidates.value.map((item) => item.id)
  returnReason.value = ''
  returnVisible.value = true
}

async function onRoundReturn() {
  if (returnSubmitting.value) return
  if (!returnAnnotatorIds.value.length) {
    ElMessage.warning('请选择要退回的标注员')
    return
  }
  if (!returnReason.value.trim()) {
    ElMessage.warning('请填写退回原因')
    return
  }
  returnSubmitting.value = true
  try {
    await adjudicationApi.roundReturn({
      taskId: taskId.value,
      documentId: documentId.value,
      round: arbitratingRound.value || round.value,
      annotatorIds: [...returnAnnotatorIds.value],
      reason: returnReason.value.trim()
    })
    returnVisible.value = false
    ElMessage.success('已退回标注员修改，等待重新提交')
    await load(true)
  } catch (e) {
    // 拦截器已提示
  } finally {
    returnSubmitting.value = false
  }
}

async function onAskExpert() {
  if (submitting.value || !current.value) return
  if (roundFrozen.value) {
    ElMessage.warning(readOnly.value ? '任务已确认，当前为只读状态，不能继续提交领域专家' : '本轮裁定已提交，当前不可修改')
    return
  }
  if (currentWaiting.value) {
    ElMessage.info('该冲突正在等待专家回复，请勿重复提交')
    return
  }
  if (!reason.value.trim()) {
    ElMessage.warning('请填写裁定理由')
    return
  }
  if (!expertForm.expertId) {
    ElMessage.warning('请选择领域专家')
    return
  }
  const guideClause = expertForm.guideClause.trim()
  const conflictLabel = expertForm.conflictLabel.trim()
  // 指南条款与冲突标签至少填写一项，避免生成一条没有依据的专家问题。
  if (!guideClause && !conflictLabel) {
    ElMessage.warning('请填写指南条款或冲突标签后再提交领域专家')
    return
  }
  submitting.value = true
  try {
    // 裁定理由是必填项：既单独提交，也并入备注，兼容尚未新增 reason 字段的后端；
    // 合并后的备注仍受 note<=2000 上限约束，优先保留裁定理由。
    const reasonText = reason.value.trim()
    const rawNote = String(expertForm.note || '').trim()
    const reasonLine = `裁定理由：${reasonText}`
    const noteBudget = Math.max(0, AI_FIELD_LIMITS.note - reasonLine.length - (rawNote ? 1 : 0))
    const safeNote = rawNote.length > noteBudget ? rawNote.slice(0, noteBudget).trim() : rawNote
    if (rawNote.length > noteBudget) {
      ElMessage.warning('备注与裁定理由合并后超过 2000 字上限，已截断部分备注内容')
    }
    const noteWithReason = [safeNote, reasonLine].filter(Boolean).join('\n')
    await adjudicationApi.expertQuestion({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value,
      conflictId: current.value.conflictId,
      conflictStart: current.value.start,
      conflictEnd: current.value.end,
      conflictText: current.value.text,
      guideClause: guideClause.slice(0, AI_FIELD_LIMITS.guideClause),
      conflictLabel: conflictLabel.slice(0, AI_FIELD_LIMITS.conflictLabel),
      annotatorResults: String(expertForm.annotatorResults || '').trim().slice(0, AI_FIELD_LIMITS.annotatorResults),
      expertId: expertForm.expertId,
      note: noteWithReason,
      diagram: resolvedDiagram.value,
      // 裁定理由仍必填，随问题一并留档
      reason: reasonText.slice(0, AI_FIELD_LIMITS.expertReason)
    })
    // 只创建专家问题，不再调用 decide：冲突保持未裁定，等专家回复后再裁定。
    // 立即把当前行标记为等待专家，避免弹窗关闭前的重复点击。
    current.value.expertStatus = 'WAITING_EXPERT'
    decideVisible.value = false
    ElMessage.success('已提交领域专家，回复后可重新裁定')
    await Promise.all([loadConflicts(), loadExpertQuestions()])
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

function decidePageContext() {
  if (ai.scope.type !== 'TASK' || !taskId.value || ai.scope.id !== taskId.value) return null
  const row = current.value
  const activeRow = (data.value.conflicts || []).find((item) => item.conflictId === activeConflictId.value) || null
  const valuesOf = (target) => (target?.values || []).slice(0, 8).map((item) => ({
    annotatorId: item.annotatorId,
    annotatorName: item.annotatorName || annotatorName(item.annotatorId),
    value: valueText(item).slice(0, 120),
    covered: item.covered !== false
  }))
  let currentConflict
  if (row) {
    currentConflict = {
      conflictId: row.conflictId,
      start: row.start,
      end: row.end,
      conflictText: String(row.text || row.conflictText || '').slice(0, 400),
      decided: !!row.decided,
      values: valuesOf(row)
    }
  } else if (activeRow) {
    currentConflict = {
      conflictId: activeRow.conflictId,
      start: activeRow.start,
      end: activeRow.end,
      conflictText: String(activeRow.text || activeRow.conflictText || '').slice(0, 400),
      decided: !!activeRow.decided,
      values: valuesOf(activeRow)
    }
  }
  return {
    page: 'decide',
    taskId: taskId.value,
    taskName: taskInfo.value?.name || '',
    documentId: documentId.value,
    documentTitle: documentTitle.value,
    round: round.value,
    phase: phase.value,
    phaseLabel: phaseLabel.value,
    readOnly: readOnly.value,
    roundFrozen: roundFrozen.value,
    conflictCount: (data.value.conflicts || []).length,
    decidedCount: decidedCount.value,
    undecidedCount: undecidedCount.value,
    activeConflictId: activeConflictId.value,
    currentConflict,
    currentDecision: row ? {
      conflictId: row.conflictId,
      mode: mode.value,
      selectedAnnotatorId: selectedAnnotatorId.value,
      reasonDraft: String(reason.value || '').slice(0, AI_FIELD_LIMITS.reason)
    } : undefined,
    expertDraft: {
      expertId: expertForm.expertId,
      guideClause: String(expertForm.guideClause || '').slice(0, AI_FIELD_LIMITS.guideClause),
      conflictLabel: String(expertForm.conflictLabel || '').slice(0, AI_FIELD_LIMITS.conflictLabel)
    }
  }
}

function installAiHandlers() {
  ai.registerPageContextProvider('decide', decidePageContext)
  ai.registerToolHandler('fill_decision_draft', (payload) => {
    if (payload?.conflictId && current.value?.conflictId && payload.conflictId !== current.value.conflictId) {
      return { ok: false, error: '当前裁定冲突已切换，请重新发起 AI 建议' }
    }
    const rawReason = String(payload?.reason || '').trim()
    const check = collectFieldLimitErrors([
      { field: 'reason', label: '裁定理由', value: rawReason, maxLength: AI_FIELD_LIMITS.reason }
    ])
    if (!check.ok) {
      ElMessage.warning(`AI 生成的裁定理由超出字数上限，未填入表单：${check.summary}；已返回校验失败，等待模型精简后重试`)
      return { ok: false, error: check.error, violations: check.violations }
    }
    if (rawReason) reason.value = rawReason
    return { ok: true, filled: 'reason', length: rawReason.length, maxLength: AI_FIELD_LIMITS.reason }
  })
  ai.registerToolHandler('fill_expert_question', (payload) => {
    if (!payload) return { ok: false, error: '缺少专家问题字段' }
    const entries = [
      { field: 'guideClause', label: '指南条款', value: String(payload.guideClause || '').trim(), maxLength: AI_FIELD_LIMITS.guideClause },
      { field: 'conflictLabel', label: '冲突标签', value: String(payload.conflictLabel || '').trim(), maxLength: AI_FIELD_LIMITS.conflictLabel },
      { field: 'annotatorResults', label: '标注员结果/理由', value: String(payload.annotatorResults || '').trim(), maxLength: AI_FIELD_LIMITS.annotatorResults },
      { field: 'note', label: '备注', value: String(payload.note || '').trim(), maxLength: AI_FIELD_LIMITS.note },
      { field: 'reason', label: '裁定理由', value: String(payload.reason || '').trim(), maxLength: AI_FIELD_LIMITS.expertReason }
    ]
    const check = collectFieldLimitErrors(entries.filter((item) => item.value))
    if (!check.ok) {
      ElMessage.warning(`AI 生成的专家问题字段超出字数上限，未填入表单：${check.summary}；已返回校验失败，等待模型精简后重试`)
      return { ok: false, error: check.error, violations: check.violations }
    }
    for (const item of entries) {
      if (!item.value) continue
      if (item.field === 'guideClause') expertForm.guideClause = item.value
      else if (item.field === 'conflictLabel') expertForm.conflictLabel = item.value
      else if (item.field === 'annotatorResults') expertForm.annotatorResults = item.value
      else if (item.field === 'note') expertForm.note = item.value
      else if (item.field === 'reason') reason.value = item.value
    }
    return { ok: true }
  })
}

function aiConflictContext() {
  const row = current.value || {}
  return {
    conflictId: row.conflictId,
    differenceType: row.differenceType,
    differenceObject: row.differenceObject,
    start: row.start,
    end: row.end,
    conflictText: row.conflictText,
    values: row.values,
    annotatorResults: annotatorResultsText(row),
    currentReason: reason.value,
    expertForm: { ...expertForm },
    taskId: taskId.value,
    documentId: documentId.value,
    round: round.value
  }
}

async function askAiDecision() {
  if (!current.value) return
  ai.openDrawer()
  await ai.send({
    action: 'ARBITRATION_REASON',
    targetId: current.value.conflictId,
    pageContext: aiConflictContext()
  })
}

async function askAiExpertReport() {
  if (!current.value) return
  ai.openDrawer()
  await ai.send({
    action: 'EXPERT_REPORT',
    targetId: current.value.conflictId,
    pageContext: aiConflictContext()
  })
}

onMounted(() => {
  installAiHandlers()
  load()
  loadExperts()
})
onBeforeUnmount(() => {
  ai.removePageContextProvider('decide')
  ai.removeToolHandler('fill_decision_draft')
  ai.removeToolHandler('fill_expert_question')
  ai.resetToSite()
})
watch([taskId, documentId], () => load(false))
</script>

<template>
  <div v-if="needsPicker" v-loading="loading" class="picker-wrap">
    <el-card shadow="never" class="picker-card">
      <template #header>
        <div class="picker-head">
          <div>
            <div class="title">裁定任务</div>
            <div class="picker-sub">按工作台语义筛选任务，并按阶段进入裁定、图示审查或最终确认。</div>
          </div>
        </div>
      </template>
      <div class="picker-tabs" role="tablist" aria-label="裁定任务筛选">
        <button
          v-for="tab in decideTabs"
          :key="tab.key"
          type="button"
          role="tab"
          class="picker-tab"
          :class="{ active: decideTab === tab.key }"
          :aria-selected="decideTab === tab.key"
          @click="setDecideTab(tab.key)"
        >
          {{ tab.label }}
          <span class="picker-tab-count">{{ tab.count }}</span>
        </button>
      </div>
      <el-table :data="currentDecideRows" :empty-text="pickerRows.length ? '当前筛选下没有任务' : '没有分配给你的任务'">
        <el-table-column prop="name" label="任务名称" min-width="220" />
        <el-table-column prop="documentText" label="文书" min-width="160" show-overflow-tooltip />
        <el-table-column prop="currentRoundLabel" label="轮次" width="110" />
        <el-table-column label="状态" width="140">
          <template #default="{ row }">
            <el-tag size="small" :type="rowPhaseTag(row)">{{ rowPhaseLabel(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130">
          <template #default="{ row }">
            <el-button
              :type="pickerEntry(row).path === '/task/progress' ? undefined : 'primary'"
              size="small"
              @click="openPickerRow(row)"
            >{{ pickerEntry(row).label }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法打开裁定页面" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading" class="decide-layout">
    <SourceDocumentPanel
      :text="documentFullText"
      :title="documentTitle"
      :case-no="documentMeta?.caseNo || ''"
      :document-id="documentId"
      subtitle="裁判理由原文"
      :highlights="conflictHighlights"
      :segments="round === 'CUTTING' ? data.annotatorSegments : []"
      :annotators="tableAnnotators"
      :active-id="activeConflictId"
    />
    <div class="decide-main">
    <div v-if="taskInfo" class="task-banner">
      <div class="task-banner-main">
        <span class="task-name">{{ taskInfo.name }}</span>
        <el-tag size="small" :type="bannerStatusTag">{{ bannerStatusText }}</el-tag>
        <el-tag v-if="phaseLabel && phaseLabel !== bannerStatusText" size="small" type="info" effect="plain">{{ phaseLabel }}</el-tag>
        <span class="task-meta">{{ round === 'CUTTING' ? '切分轮' : '标注轮' }} · 文书 {{ documentOptions.find((doc) => doc.id === documentId)?.title || documentId }}</span>
        <el-button size="small" @click="guideVisible = true">查看标注指南</el-button>
        <el-button size="small" @click="difficultVisible = true">疑难问题</el-button>
      </div>
      <div v-if="taskInfo.description" class="task-desc">{{ taskInfo.description }}</div>
    </div>
    <el-card v-if="isWithdrawnPhase" shadow="never">
      <el-result
        icon="warning"
        title="任务已撤回，不能继续裁定"
        sub-title="任务已撤回，不能继续裁定；当前仅可只读查看原文。"
      >
        <template #extra>
          <el-button type="primary" @click="goPicker">返回待裁定列表</el-button>
        </template>
      </el-result>
    </el-card>
    <el-card v-else-if="isWaitingPhase" shadow="never" class="waiting-card">
      <el-alert type="info" :closable="false" show-icon :title="waitingPhaseMessage" />
      <div class="waiting-sub">当前没有可裁定的分歧，原文可在左侧查看。</div>
    </el-card>
    <template v-else>
    <el-card v-if="conflictError" shadow="never" class="mb">
      <el-result icon="error" title="裁定数据加载失败" :sub-title="conflictError">
        <template #extra>
          <el-button type="primary" @click="retryConflicts">重新加载</el-button>
        </template>
      </el-result>
    </el-card>
    <div v-if="data.warnings.length" class="warnings">
      <el-alert
        v-for="(warning, index) in data.warnings"
        :key="index"
        type="warning"
        :closable="false"
        show-icon
        :title="warning"
      />
    </div>
    <el-card v-if="!conflictError" shadow="never" class="mb">
      <template #header>
        <div class="head">
          <span class="title">裁定概览</span>
          <el-select
            v-if="documentOptions.length > 1"
            :model-value="documentId"
            size="small"
            class="doc-select"
            placeholder="切换文书"
            @change="switchDocument"
          >
            <el-option v-for="doc in documentOptions" :key="doc.id" :label="doc.title" :value="doc.id" />
          </el-select>
          <span v-if="!roundBlocked" class="stat">
            已裁定 <b class="green">{{ decidedCount }}</b>　未裁定 <b class="red">{{ undecidedCount }}</b>
          </span>
        </div>
      </template>
      <div v-if="roundWaiting" class="waiting-state">{{ waitingText }}</div>
      <template v-else>
        <el-alert
          v-if="statusHint"
          :type="readOnly ? 'info' : 'warning'"
          :closable="false"
          show-icon
          :title="statusHint"
          class="mb"
        />
        <el-alert
          v-if="phaseNotice"
          type="success"
          :closable="false"
          show-icon
          :title="phaseNotice"
          class="mb"
        />
        <el-alert
          v-if="roundFrozen && stageReady && !readOnly"
          type="success"
          :closable="false"
          show-icon
          :title="round === 'CUTTING' ? '切分轮裁定已提交，结果已冻结' : '标注轮裁定已提交，结果已冻结'"
          class="mb"
        >
          <template v-if="isSubmittedPhase || round === 'STRUCTURED'" #default>
            <div class="frozen-actions">
              <el-button v-if="pendingDiagramReview" size="small" type="primary" @click="goReview">去图示审查</el-button>
              <el-button v-else-if="pendingFinalConfirm || !isSubmittedPhase" size="small" type="primary" @click="goFinal">进入最终结果确认</el-button>
            </div>
          </template>
        </el-alert>
        <div class="stat-row">
          <div class="stat-block">
            <div class="stat-label">整体一致度</div>
            <div class="stat-value green">{{ percent(data.agreement) }}</div>
          </div>
          <div class="stat-block">
            <div class="stat-label">整体差异度</div>
            <div class="stat-value red">{{ percent(data.difference) }}</div>
          </div>
          <div class="stat-block annotators">
            <div class="stat-label">参与标注员</div>
            <div class="tags">
              <el-tag v-for="a in tableAnnotators" :key="a.id" size="small" effect="plain">{{ a.name }}</el-tag>
            </div>
          </div>
        </div>
        <div v-if="data.pairAgreements.length" class="pair-row">
          <span class="stat-label">逐对一致度</span>
          <el-tag
            v-for="pair in data.pairAgreements"
            :key="pair.annotatorAId + '-' + pair.annotatorBId"
            size="small"
            :type="pair.agreement > 80 ? 'success' : 'warning'"
            effect="plain"
          >{{ pair.annotatorAName || pair.annotatorAId }} / {{ pair.annotatorBName || pair.annotatorBId }}：{{ percent(pair.agreement) }}</el-tag>
          <span class="pair-summary">最大 {{ percent(data.maxAgreement) }} · 平均 {{ percent(data.averageAgreement) }}</span>
        </div>
      </template>
    </el-card>

    <el-card v-if="!roundBlocked && round === 'STRUCTURED'" shadow="never" class="stage-card mb">
      <div class="stage-tabs" role="tablist" aria-label="标注轮裁定步骤">
        <button
          type="button"
          role="tab"
          class="stage-tab"
          :class="{ active: structuredPage === 'annotation' }"
          :aria-selected="structuredPage === 'annotation'"
          @click="structuredPage = 'annotation'"
        >
          <span class="stage-num">1</span>
          <span class="stage-copy">
            <b>要素与关系比对</b>
            <small>先逐项裁定要素类型与关系分歧</small>
          </span>
          <span class="stage-meta">已裁定 {{ decidedCount }} / {{ data.conflicts.length }}</span>
        </button>
        <button
          type="button"
          role="tab"
          class="stage-tab"
          :class="{ active: structuredPage === 'diagram' }"
          :aria-selected="structuredPage === 'diagram'"
          @click="structuredPage = 'diagram'"
        >
          <span class="stage-num">2</span>
          <span class="stage-copy">
            <b>图示比对与仲裁</b>
            <small>对比提交图示，按已裁定要素/关系自动生成裁定图示</small>
          </span>
          <span class="stage-meta">图示 {{ resolvedMeta.elementCount }} 要素 · {{ resolvedMeta.relationCount }} 关系</span>
        </button>
      </div>
    </el-card>

    <template v-if="!roundBlocked && (round !== 'STRUCTURED' || structuredPage === 'annotation')">
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="head">
            <span class="title">{{ round === 'STRUCTURED' ? '要素标注比对' : '需裁定的分析' }}</span>
            <span v-if="round === 'STRUCTURED'" class="table-hint">要素类型分歧 {{ elementConflictList.length }} 项</span>
          </div>
        </template>
        <IntervalDiffTable
          :annotators="tableAnnotators"
          :conflicts="round === 'STRUCTURED' ? elementConflictList : data.conflicts"
          :document-text="data.documentText"
          :readonly="readOnly || !stageReady || roundFrozen"
          :show-action="true"
          :show-expert="true"
          :active-id="activeConflictId"
          :cutting-round="round === 'CUTTING'"
          @decide="openDecide"
          @expert="openExpert"
          @focus="focusConflict"
        />
      </el-card>

      <el-card v-if="round === 'STRUCTURED'" shadow="never" class="mb">
        <template #header>
          <div class="head">
            <span class="title">关系标注比对</span>
            <span v-if="relationConflictList.length" class="table-hint relation-summary-hint">
              关系分歧 {{ relationConflictList.length }} 项 · 相关要素匹配 {{ relationConflictSummary.matched }} ·
              涉及要素不一致 {{ relationConflictSummary.mismatch }} · 关系判断失误 {{ relationConflictSummary.misjudged }}
            </span>
            <span v-else class="table-hint">关系分歧 0 项</span>
          </div>
        </template>
        <el-empty v-if="!relationConflictList.length" description="关系标注一致，暂无需要裁定的关系分歧" :image-size="54" />
        <RelationDiffTable
          v-else
          :annotators="tableAnnotators"
          :conflicts="relationConflictList"
          :segments="resolvedSegments"
          :relation-names="relationNameMap"
          :readonly="readOnly || !stageReady || roundFrozen"
          :show-action="true"
          :active-id="activeConflictId"
          @decide="openDecide"
          @focus="focusConflict"
        />
      </el-card>

      <div v-if="round === 'CUTTING' && (canSubmitCurrentRound || canReturnToCutting || canReturn)" class="round-action-bar">
        <div class="round-action-left">
          <el-button v-if="canReturnToCutting" type="danger" plain size="small" @click="openUpstreamReturnDialog">退回切分轮</el-button>
          <el-button v-if="canReturn" type="warning" plain size="small" @click="openReturnDialog">退回修改</el-button>
        </div>
        <div class="round-action-right">
          <span v-if="canSubmitCurrentRound" class="submit-count">已裁定 <b class="green">{{ decidedCount }}</b> / 共 {{ data.conflicts.length }} 项</span>
          <el-button
            v-if="canSubmitCurrentRound"
            type="primary"
            :loading="roundBusy"
            :disabled="undecidedCount > 0"
            @click="submitCurrentRound"
          >提交切分轮裁定</el-button>
        </div>
      </div>

      <div v-if="round === 'STRUCTURED' && canSubmitCurrentRound" class="round-action-bar">
        <div class="round-action-left">
          <el-button v-if="canReturnToCutting" type="danger" plain size="small" @click="openUpstreamReturnDialog">退回切分轮</el-button>
          <el-button v-if="canReturn" type="warning" plain size="small" @click="openReturnDialog">退回修改</el-button>
        </div>
        <div class="round-action-right">
          <span class="submit-count">
            已裁定 <b class="green">{{ decidedCount }}</b> / 共 {{ data.conflicts.length }} 项
            <template v-if="undecidedCount > 0">，还有 <b class="red">{{ undecidedCount }}</b> 项待裁定</template>
          </span>
          <el-button
            type="primary"
            :disabled="undecidedCount > 0"
            @click="structuredPage = 'diagram'"
          >下一步：图示比对与仲裁</el-button>
        </div>
      </div>

    <el-card v-if="!roundBlocked" shadow="never" v-loading="expertLoading">
      <template #header>
        <div class="head">
          <span class="title">本任务专家问题</span>
          <span class="stat">
            共 {{ expertQuestions.length }} 条
            <el-button link type="primary" size="small" :loading="expertLoading" @click="loadExpertQuestions">刷新</el-button>
          </span>
        </div>
      </template>
      <el-empty v-if="!expertQuestions.length" description="暂无专家问题" />
      <el-table v-else :data="expertQuestions" size="small" empty-text="暂无专家问题">
        <el-table-column label="冲突" width="130">
          <template #default="{ row }">{{ row.conflictLabel || row.conflictId || '—' }}</template>
        </el-table-column>
        <el-table-column label="文书 / 区间" min-width="150">
          <template #default="{ row }">
            <div>{{ row.documentTitle || '—' }}</div>
            <div class="muted">{{ row.start != null && row.end != null ? `[${row.start}, ${row.end})` : '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="问题" min-width="200">
          <template #default="{ row }">{{ questionContent(row) }}</template>
        </el-table-column>
        <el-table-column label="回复" min-width="200">
          <template #default="{ row }">
            <span v-if="replyContent(row)">{{ replyContent(row) }}</span>
            <span v-else class="muted">尚未回复</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="QUESTION_STATUS_TAG[questionStatus(row)] || 'info'">
              {{ row.statusLabel || QUESTION_STATUS_LABEL[questionStatus(row)] || row.status || '—' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="回复时间" width="150">
          <template #default="{ row }">{{ fmtDateTime(row.repliedAt) || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button
              v-if="isReplied(row)"
              type="primary"
              link
              size="small"
              :disabled="readOnly || !stageReady || roundFrozen"
              @click="reDecideFromQuestion(row)"
            >重新裁定</el-button>
            <span v-else class="muted">等待专家</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
    </template>

    <template v-if="!roundBlocked && round === 'STRUCTURED' && structuredPage === 'diagram'">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb diagram-guide-alert"
      >
        <template #title>图示仲裁：结构按第 1 页已裁定的要素与关系自动生成，本页确认最终图示布局</template>
        <div class="diagram-arbitrate-guide">
          ① 切换查看标注员提交的图示 → ② 在“裁定图示”中选择布局底稿（按裁定自动生成，或采用某位标注员的节点坐标）→ ③ 拖动节点微调布局 → ④ 点击“保存为裁定图示”。未裁定部分暂按基准标注预览，最终以逐项裁定为准。
        </div>
      </el-alert>
      <el-card v-if="submissionDiagrams.length" shadow="never" class="mb diagram-card">
        <template #header>
          <div class="head">
            <span class="title">标注员提交的图示</span>
            <el-radio-group v-model="activeSubmissionDiagram" size="small">
              <el-radio-button
                v-for="item in submissionDiagrams"
                :key="item.annotatorId"
                :value="item.annotatorId"
              >{{ item.annotatorName || item.annotatorId }}</el-radio-button>
            </el-radio-group>
          </div>
        </template>
        <ArgumentDiagram
          v-if="activeSubmissionDiagramData"
          :diagrams="activeSubmissionDiagramData.diagram"
          :segments="resolvedSegments"
          :rules="guideContent.diagramRules"
          readonly
          compact
        />
        <el-empty v-else description="暂无标注员提交的图示" :image-size="54" />
      </el-card>
      <el-card v-else shadow="never" class="mb diagram-card">
        <template #header><div class="head"><span class="title">标注员提交的图示</span></div></template>
        <el-empty description="暂无标注员提交的图示" :image-size="54" />
      </el-card>

      <el-card shadow="never" v-loading="resolvedLoading" class="mb diagram-card">
        <template #header>
          <div class="head">
            <span class="title">裁定图示（按已裁定要素 / 关系自动生成）</span>
            <span class="table-hint">
              要素 {{ resolvedMeta.elementCount }} · 关系 {{ resolvedMeta.relationCount }} ·
              已裁定 {{ resolvedMeta.decidedConflicts }} / 未裁定 {{ resolvedMeta.pendingConflicts }}
            </span>
          </div>
        </template>
        <div v-if="resolvedBaseText" class="base-note">{{ resolvedBaseText }}</div>
        <div v-if="resolvedRelationLabels.length" class="resolved-relations">
          <span class="resolved-relations-label">图示结构</span>
          <el-tag v-for="rel in resolvedRelationLabels" :key="rel.id" size="small" effect="plain">{{ rel.label }}</el-tag>
        </div>
        <div v-if="resolvedDiagram.length" class="layout-picker">
          <div class="layout-picker-head">
            <span class="layout-label">布局底稿</span>
            <span class="field-hint">图示结构不变，只切换节点初始布局；可拖动节点微调</span>
          </div>
          <el-radio-group v-model="layoutSource" size="small" :disabled="readOnly || roundFrozen" @change="onLayoutSourceChange">
            <el-radio-button value="auto">按裁定自动生成</el-radio-button>
            <el-radio-button
              v-for="item in submissionDiagrams"
              :key="'layout-' + item.annotatorId"
              :value="item.annotatorId"
            >采用{{ item.annotatorName || item.annotatorId }}布局</el-radio-button>
          </el-radio-group>
          <div class="layout-current">当前底稿：{{ layoutSourceLabel }}</div>
        </div>
        <ArgumentDiagram
          v-if="resolvedDiagram.length"
          :diagrams="resolvedDiagram"
          :segments="resolvedSegments"
          :rules="guideContent.diagramRules"
          :readonly="readOnly || roundFrozen"
          compact
          @change="onResolvedDiagramChange"
        />
        <el-empty v-else :description="resolvedError || '当前没有可生成的裁定图示'" :image-size="70" />
        <div v-if="resolvedDiagram.length" class="diagram-arbitrate-actions">
          <div class="diagram-state">
            <el-tag v-if="diagramDirty" size="small" type="warning" effect="plain">布局已调整，尚未保存</el-tag>
            <el-tag v-else-if="resolvedMeta.diagramId" size="small" type="success" effect="plain">裁定图示已保存</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">尚未保存裁定图示</el-tag>
            <span class="field-hint">{{ roundFrozen ? '本轮已冻结，图示保持当前内容' : '保存后将作为最终图示使用' }}</span>
          </div>
          <div v-if="!readOnly && !roundFrozen" class="diagram-actions">
            <el-button size="small" :disabled="!diagramDirty && layoutSource === 'auto'" @click="resetResolvedLayout">恢复自动布局</el-button>
            <el-button
              size="small"
              type="primary"
              :loading="savingResolvedDiagram"
              :disabled="!diagramDirty && !!resolvedMeta.diagramId"
              @click="saveResolvedDiagram"
            >{{ resolvedMeta.diagramId ? '保存布局调整' : '保存为裁定图示' }}</el-button>
          </div>
        </div>
      </el-card>

      <div v-if="canSubmitCurrentRound" class="round-action-bar">
        <div class="round-action-left">
          <el-button size="small" @click="structuredPage = 'annotation'">返回要素与关系比对</el-button>
          <el-button v-if="canReturnToCutting" type="danger" plain size="small" @click="openUpstreamReturnDialog">退回切分轮</el-button>
          <el-button v-if="canReturn" type="warning" plain size="small" @click="openReturnDialog">退回修改</el-button>
        </div>
        <div class="round-action-right">
          <span v-if="undecidedCount > 0" class="submit-count">还有 <b class="red">{{ undecidedCount }}</b> 项要素/关系分歧未裁定，请先返回第一页完成裁定</span>
          <span v-else class="submit-count">已裁定 <b class="green">{{ decidedCount }}</b> / 共 {{ data.conflicts.length }} 项，图示确认后可提交标注轮裁定</span>
          <el-button
            type="primary"
            :loading="roundBusy"
            :disabled="undecidedCount > 0"
            @click="submitCurrentRound"
          >提交标注轮裁定</el-button>
        </div>
      </div>
    </template>

    </template>
    </div>
  </div>

  <el-dialog v-model="decideVisible" :title="decideDialogTitle" width="min(700px, 94vw)" top="6vh">
    <template v-if="current">
      <div v-if="!currentIsRelation" class="dialog-block">
        <div class="dialog-label">区间</div>
        <div class="dialog-range">[{{ current.start }}, {{ current.end }})</div>
        <div class="dialog-label">原文</div>
        <div class="dialog-text">{{ current.text || '（无原文）' }}</div>
      </div>
      <div v-else class="dialog-block">
        <div class="dialog-label">关系比对</div>
        <div class="dialog-text relation-dialog-tip">
          两位标注员对同一关系的类型或成员判定不同。请选择要采用的关系标注，下方按关系式分别展示所涉命题。
        </div>
      </div>
      <div v-if="currentExpertQuestion" class="dialog-block expert-block">
        <div class="dialog-label">
          专家问题
          <el-tag size="small" :type="QUESTION_STATUS_TAG[questionStatus(currentExpertQuestion)] || 'info'">
            {{ QUESTION_STATUS_LABEL[questionStatus(currentExpertQuestion)] || currentExpertQuestion.status || '—' }}
          </el-tag>
          <el-tag v-if="expertReplyId" size="small" type="success">引用专家回复</el-tag>
        </div>
        <div class="dialog-text muted-text">{{ questionContent(currentExpertQuestion) }}</div>
        <div v-if="replyContent(currentExpertQuestion)" class="expert-answer">
          <b>专家回复：</b>{{ replyContent(currentExpertQuestion) }}
        </div>
        <div v-else class="hint">专家尚未回复，可先按现有标注裁定，或等待回复后重新裁定</div>
      </div>
      <el-form label-width="90px">
        <el-form-item label="处理方式">
          <el-radio-group v-model="mode">
            <el-radio value="adopt">采纳标注员结果</el-radio>
            <el-radio value="expert" :disabled="currentWaiting">提交领域专家</el-radio>
          </el-radio-group>
          <div v-if="currentWaiting" class="hint">该冲突正在等待专家回复，暂不能重复提交</div>
        </el-form-item>

        <template v-if="mode === 'adopt'">
          <el-form-item label="采用标注" required>
            <el-radio-group v-model="selectedAnnotatorId" class="value-radio">
              <el-radio
                v-for="item in current.values || []"
                :key="item.annotatorId"
                :value="item.annotatorId"
                class="value-radio-item"
                :class="{ 'relation-radio-item': currentIsRelation }"
              >
                <template v-if="currentIsRelation">
                  <div v-if="item.covered !== false" class="relation-choice">
                    <div class="relation-choice-head">
                      <span class="radio-name">{{ item.annotatorName || annotatorName(item.annotatorId) }}</span>
                      <el-tag size="small" type="primary" effect="plain">{{ relationTypeOf(item) }}</el-tag>
                      <span class="relation-formula">{{ relationFormulaOf(item) }}</span>
                    </div>
                    <div v-if="relationMembersOf(item).length" class="relation-statement">
                      <template v-for="(member, index) in relationMembersOf(item)" :key="'st-' + member.id">
                        <span v-if="index > 0" class="relation-op">{{ relationVerbOf(item) }}</span>
                        <span class="relation-member-chip">{{ member.id }}</span>
                      </template>
                    </div>
                    <div v-if="relationMembersOf(item).length" class="relation-member-list">
                      <div v-for="member in relationMembersOf(item)" :key="'m-' + member.id" class="relation-member-row">
                        <span class="relation-member-chip">{{ member.id }}</span>
                        <span class="relation-member-text">{{ member.text || '（未找到该命题原文）' }}</span>
                      </div>
                    </div>
                    <div v-else class="radio-detail">未提供关系成员，仅以关系式 {{ relationFormulaOf(item) }} 采用</div>
                  </div>
                  <el-tag v-else size="small" type="warning" effect="plain">未标注此关系</el-tag>
                </template>
                <template v-else>
                  <span class="radio-name">{{ item.annotatorName || annotatorName(item.annotatorId) }}</span>
                  <template v-if="item.covered !== false">
                    <el-tag size="small" effect="plain">{{ valueText(item) }}</el-tag>
                    <el-tag v-if="item.crossRow" size="small" type="warning" effect="plain">覆盖更大区间，不建议直接采用</el-tag>
                    <span v-if="detailForDecide(item)" class="radio-detail">{{ detailForDecide(item) }}</span>
                  </template>
                  <el-tag v-else size="small" type="warning" effect="plain">不同切分/未覆盖</el-tag>
                </template>
              </el-radio>
              <span v-if="!(current.values || []).length" class="muted">该区间没有标注员结果</span>
            </el-radio-group>
          </el-form-item>
        </template>

        <template v-else>
          <el-form-item label="领域专家" required>
            <el-select v-model="expertForm.expertId" placeholder="请选择领域专家" style="width: 100%;">
              <el-option v-for="u in experts" :key="u.id" :label="u.name" :value="u.id" />
            </el-select>
            <div v-if="experts.length === 0" class="hint">暂无可用领域专家</div>
          </el-form-item>
          <el-form-item label="指南条款">
            <el-input v-model="expertForm.guideClause" maxlength="500" placeholder="如：指南 8.2.4 关系类型判定" />
            <div class="hint">指南条款与冲突标签至少填写一项</div>
          </el-form-item>
          <el-form-item label="冲突标签">
            <el-input v-model="expertForm.conflictLabel" maxlength="200" placeholder="冲突差异标签" />
          </el-form-item>
          <el-form-item label="标注员结果/理由">
            <el-input v-model="expertForm.annotatorResults" type="textarea" :rows="3" maxlength="2000" show-word-limit placeholder="各标注员的标注结果与理由" />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="expertForm.note" type="textarea" :rows="2" maxlength="2000" show-word-limit placeholder="补充说明" />
          </el-form-item>
        </template>

        <el-form-item label="裁定理由" required>
          <div style="display:flex; gap:8px; margin-bottom:6px; flex-wrap:wrap;">
            <el-button size="small" :loading="ai.sending" @click="askAiDecision">AI 生成裁定理由</el-button>
            <el-button v-if="mode === 'expert'" size="small" type="primary" plain :loading="ai.sending" @click="askAiExpertReport">AI 生成问题报告</el-button>
          </div>
          <el-input
            v-model="reason"
            type="textarea"
            :rows="3"
            maxlength="300"
            show-word-limit
            :placeholder="mode === 'expert' ? '写明提交领域专家的依据' : '写明采纳该标注员标注结果的依据'"
          />
        </el-form-item>
      </el-form>
    </template>
    <template #footer>
      <el-button :disabled="submitting" @click="decideVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="mode === 'expert' && currentWaiting" @click="onSubmit">{{ mode === 'expert' ? '提交专家' : (current?.decided ? '保存修改' : '保存裁定') }}</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="returnVisible" title="退回修改" width="min(560px, 94vw)" top="8vh">
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      class="mb"
      title="退回只在裁定前；退回后标注员修改重交，本轮已保存的裁定将被清空。"
    />
    <div class="return-block">
      <div class="dialog-label">选择要退回的标注员</div>
      <el-checkbox-group v-if="returnCandidates.length" v-model="returnAnnotatorIds" class="return-annotators">
        <el-checkbox v-for="item in returnCandidates" :key="item.id" :value="item.id">
          {{ item.name }}（{{ item.id }}）
        </el-checkbox>
      </el-checkbox-group>
      <div v-else class="muted">当前轮暂无可退回的已提交标注员</div>
    </div>
    <div class="return-block">
      <div class="dialog-label">退回原因（必填）</div>
      <el-input
        v-model="returnReason"
        type="textarea"
        :rows="4"
        maxlength="300"
        show-word-limit
        placeholder="请说明需要修改的问题，标注员将按此原因修改后重新提交"
      />
    </div>
    <template #footer>
      <el-button :disabled="returnSubmitting" @click="returnVisible = false">取消</el-button>
      <el-button type="danger" :loading="returnSubmitting" @click="onRoundReturn">确认退回</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="upstreamReturnVisible" title="退回切分轮" width="min(520px, 94vw)" top="10vh">
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      class="mb"
      title="退回后任务将回到切分轮重新进行裁定，请填写退回原因。"
    />
    <div class="return-block">
      <div class="dialog-label">退回原因（必填）</div>
      <el-input
        v-model="upstreamReturnReason"
        type="textarea"
        :rows="4"
        maxlength="500"
        show-word-limit
        placeholder="请说明需要退回切分轮重新裁定的原因"
      />
    </div>
    <template #footer>
      <el-button :disabled="upstreamReturnSubmitting" @click="upstreamReturnVisible = false">取消</el-button>
      <el-button type="danger" :loading="upstreamReturnSubmitting" @click="confirmUpstreamReturn">确认退回</el-button>
    </template>
  </el-dialog>

  <GuideReferenceDialog v-model="guideVisible" :task-id="taskId" />
  <DifficultQuestionsDialog
    v-model="difficultVisible"
    :task-id="taskId"
    :documents="documentOptions"
    :default-document-id="documentId"
    :default-source-text="current?.text || ''"
  />
</template>

<style scoped>
.title { font-weight: 600; }
.doc-select { width: 220px; margin-left: auto; }
.picker-head { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.picker-sub { color: var(--faint); font-size: 12px; font-weight: 400; }
.picker-card { margin-bottom: 14px; }
.picker-card :deep(.el-card__body) { padding-top: 8px; }
.picker-tabs { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.picker-tab { display: inline-flex; align-items: center; gap: 6px; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 8px; padding: 6px 12px; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.picker-tab:hover { color: var(--ink); border-color: var(--line-strong); }
.picker-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.picker-tab-count { display: inline-flex; align-items: center; justify-content: center; min-width: 20px; height: 18px; padding: 0 5px; border-radius: 9px; background: rgba(0, 0, 0, .07); font-size: 11px; font-weight: 600; }
.picker-tab.active .picker-tab-count { background: rgba(255, 255, 255, .2); }
.picker-history-table { margin-top: 8px; }
.history-toggle { display: flex; align-items: center; gap: 8px; margin: 14px 0 8px; color: var(--muted); font-size: 13px; flex-wrap: wrap; }
.history-toggle-btn { padding: 0; height: auto; }
.history-toggle-hint { color: var(--faint); font-size: 12px; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.table-hint { color: var(--faint); font-size: 12px; }
.task-banner { background: #fff; border-radius: 8px; padding: 12px 16px; margin-bottom: 12px; }
.task-banner-main { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.task-name { font-family: var(--font-display); font-size: 17px; font-weight: 700; }
.task-meta { color: var(--faint); font-size: 12px; }
.task-desc { margin-top: 4px; color: var(--muted); font-size: 13px; }
.pair-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 14px; padding-top: 12px; border-top: 1px solid var(--line); }
.pair-summary { color: var(--faint); font-size: 12px; }
.waiting-state { padding: 42px 12px; text-align: center; color: var(--muted); font-size: 14px; }
.waiting-card :deep(.el-card__body) { padding: 26px 20px; }
.waiting-sub { margin-top: 10px; color: var(--muted); font-size: 13px; line-height: 1.7; }
.return-block { margin-bottom: 14px; }
.return-annotators { display: flex; flex-direction: column; gap: 4px; margin-top: 6px; }
.return-annotators :deep(.el-checkbox) { margin-right: 0; height: auto; line-height: 1.7; }
.frozen-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 8px; }
.submit-count { color: var(--muted); font-size: 13px; }
.submit-count b { font-size: 15px; }
.mb { margin-bottom: 14px; }
.stat { color: var(--muted); }
.stat b { font-size: 16px; }
.green { color: #67c23a; }
.red { color: #f56c6c; }
.stat-row { display: flex; align-items: center; gap: 40px; flex-wrap: wrap; }
.stat-block { min-width: 110px; }
.stat-label { color: var(--faint); font-size: 13px; margin-bottom: 4px; }
.stat-value { font-size: 24px; font-weight: 700; line-height: 1.2; }
.tags { display: flex; gap: 6px; flex-wrap: wrap; }
.warnings { display: flex; flex-direction: column; gap: 8px; margin-bottom: 12px; }
.dialog-block { margin-bottom: 16px; }
.dialog-label { color: var(--faint); font-size: 13px; margin-bottom: 4px; }
.dialog-range { font-family: Consolas, Monaco, monospace; color: var(--ink-2); margin-bottom: 10px; }
.dialog-text {
  background: #f7f4ee;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 10px;
  line-height: 1.8;
  font-size: 13px;
  color: var(--ink-2);
  word-break: break-all;
}
.value-radio { display: flex; flex-direction: column; align-items: stretch; gap: 6px; width: 100%; }
.value-radio :deep(.el-radio) { display: flex; align-items: flex-start; height: auto; margin-right: 0; padding: 4px 0; }
.value-radio :deep(.el-radio__label) { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; white-space: normal; line-height: 1.6; }
.radio-name { color: var(--ink-2); font-weight: 600; }
.radio-detail { color: var(--faint); font-size: 12px; }
.muted { color: var(--faint); font-size: 12px; }
.hint { color: #e6a23c; font-size: 12px; }
.expert-block { padding: 8px 10px; background: #f7f4ee; border-radius: 6px; }
.expert-block .dialog-label { display: flex; align-items: center; gap: 8px; }
.muted-text { color: var(--muted); }
.expert-answer { margin-top: 6px; color: var(--ink-2); font-size: 13px; line-height: 1.7; word-break: break-all; }
.mb { margin-bottom: 12px; }
.diagram-explain { line-height: 1.6; margin-bottom: 6px; }
.base-note { margin-bottom: 10px; padding: 7px 10px; border-radius: 7px; background: #faf5ea; color: #8a6a3d; font-size: 12px; line-height: 1.6; }
.stage-card :deep(.el-card__body) { padding: 12px 14px; }
.relation-summary-hint { line-height: 1.6; }
.stage-tabs { display: flex; gap: 10px; flex-wrap: wrap; }
.stage-tab {
  flex: 1 1 280px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #faf8f3;
  color: var(--muted);
  cursor: pointer;
  text-align: left;
  transition: border-color .15s ease, background .15s ease, box-shadow .15s ease;
}
.stage-tab:hover { border-color: var(--line-strong); background: #fff; }
.stage-tab.active { background: #fff; border-color: var(--accent); box-shadow: inset 3px 0 0 var(--accent); }
.stage-num {
  width: 26px;
  height: 26px;
  flex: none;
  border-radius: 50%;
  background: #ece4d6;
  color: #6e512b;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 700;
}
.stage-tab.active .stage-num { background: var(--ink); color: #fff; }
.stage-copy { display: flex; flex-direction: column; gap: 2px; min-width: 0; flex: 1; }
.stage-copy b { font-size: 13.5px; color: var(--ink); }
.stage-copy small { font-size: 11.5px; color: var(--faint); line-height: 1.5; }
.stage-meta { flex: none; font-size: 11.5px; color: var(--muted); white-space: nowrap; }
.round-action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
}
.round-action-left, .round-action-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.round-action-right { margin-left: auto; }
.diagram-card :deep(.el-card__body) { padding: 12px; }
.diagram-guide-alert :deep(.el-alert__content) { line-height: 1.6; }
.diagram-arbitrate-guide { margin-top: 4px; color: var(--muted); font-size: 12px; line-height: 1.7; }
.resolved-relations { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
.resolved-relations-label { color: var(--faint); font-size: 12px; }
.resolved-relations :deep(.el-tag) { height: auto; padding: 2px 7px; line-height: 1.5; white-space: normal; }
.layout-picker { display: flex; flex-direction: column; gap: 6px; margin-bottom: 8px; padding: 8px 10px; border: 1px solid var(--line); border-radius: 8px; background: #fffdf9; }
.layout-picker-head { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
.layout-label { font-size: 12px; font-weight: 600; color: var(--ink-2); }
.layout-picker :deep(.el-radio-button__inner) { padding: 6px 10px; }
.layout-current { font-size: 12px; color: var(--muted); }
.diagram-arbitrate-actions { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-top: 10px; padding-top: 10px; border-top: 1px dashed var(--line); }
.diagram-state { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.diagram-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-left: auto; }
.relation-dialog-tip { color: var(--muted); font-size: 12.5px; line-height: 1.7; }
.value-radio :deep(.relation-radio-item) { align-items: flex-start; padding: 8px 6px; border-radius: 8px; }
.value-radio :deep(.relation-radio-item .el-radio__label) {
  display: block;
  flex: 1;
  min-width: 0;
  white-space: normal;
  line-height: 1.5;
}
.relation-choice { display: flex; flex-direction: column; gap: 6px; }
.relation-choice-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.relation-formula { font-family: Consolas, Monaco, monospace; font-size: 12.5px; font-weight: 600; color: var(--ink-2); word-break: break-all; }
.relation-statement { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; font-size: 12px; color: var(--muted); }
.relation-op { color: #8a6a3d; font-size: 12px; font-weight: 600; }
.relation-member-chip {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 6px;
  border-radius: 5px;
  background: #f5efe4;
  color: #6e512b;
  font-size: 11px;
  font-weight: 600;
  font-family: Consolas, Monaco, monospace;
  flex: none;
}
.relation-member-list { display: flex; flex-direction: column; gap: 4px; }
.relation-member-row { display: flex; align-items: flex-start; gap: 6px; }
.relation-member-row .relation-member-chip { margin-top: 1px; }
.relation-member-text { flex: 1; min-width: 0; color: var(--ink-2); font-size: 12px; line-height: 1.65; word-break: break-word; }
@media (max-width: 640px) {
  .stage-meta { white-space: normal; }
  .round-action-right { margin-left: 0; }
}
.decide-layout { display: flex; gap: 12px; align-items: flex-start; min-width: 0; }
.decide-main { flex: 1; min-width: 0; }
.decide-layout :deep(.source-shell) { position: sticky; top: 8px; height: calc(100vh - 112px); min-height: 520px; }
@media (max-width: 1100px) {
  .decide-layout { flex-direction: column; }
  .decide-layout :deep(.source-shell) { position: relative; top: auto; height: auto; width: 100%; min-height: 0; }
}
</style>
