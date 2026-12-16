<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, annotationApi, adjudicationApi } from '@/api'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import GuideReferenceDialog from '@/components/GuideReferenceDialog.vue'
import RelationExpression from '@/components/RelationExpression.vue'
import { normalizeGuideContent, guideRelationName } from '@/utils/guide'
import { presentTasks } from '@/utils/taskPresentation'
import { useAuthStore } from '@/store/auth'
import { useAiStore } from '@/store/ai'
import { TASK_STATUS } from '@/utils/dict'
import { fmtDateTime } from '@/utils/format'
import { fetchAllMyTasks } from '@/utils/tasks'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const ai = useAiStore()
const isArbiter = computed(() => auth.identity === 'ARBITER')
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const needsPicker = computed(() => !taskId.value && !documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)
const guideVisible = ref(false)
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

// 多文书任务允许在审查页直接切换文书，不用手改地址栏。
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

const pickerTasks = ref([])
const pickerRows = computed(() => presentTasks(pickerTasks.value, { identity: 'ARBITER' }).filter((row) => {
  const raw = row.raw || {}
  const p = String(raw.phase || row.phase || '').toUpperCase()
  return !['WITHDRAWN', 'DRAFT'].includes(p) && !['WITHDRAWN', 'DRAFT'].includes(raw.status)
}))
const pendingPickerRows = computed(() => pickerRows.value.filter((row) => row?.pendingDiagramReview === true || (row.raw || {}).pendingDiagramReview === true))
const confirmedPickerRows = computed(() => pickerRows.value.filter((row) => rowPhase(row) === 'CONFIRMED'))
const unfinishedPickerRows = computed(() => pickerRows.value.filter((row) =>
  !pendingPickerRows.value.includes(row) && !confirmedPickerRows.value.includes(row)))
const REVIEW_TAB_DEFS = [
  { key: 'review', label: '待图示审查' },
  { key: 'unfinished', label: '未结项' },
  { key: 'confirmed', label: '已确认' },
  { key: 'all', label: '全部' }
]
const reviewPickerTab = computed(() => {
  const raw = String(route.query.tab || '').trim()
  return REVIEW_TAB_DEFS.some((tab) => tab.key === raw) ? raw : 'review'
})
const reviewPickerRows = computed(() => ({
  review: pendingPickerRows.value,
  unfinished: unfinishedPickerRows.value,
  confirmed: confirmedPickerRows.value,
  all: pickerRows.value
}))
const reviewTabs = computed(() => REVIEW_TAB_DEFS.map((tab) => ({
  ...tab,
  count: reviewPickerRows.value[tab.key]?.length || 0
})))
const currentReviewPickerRows = computed(() => reviewPickerRows.value[reviewPickerTab.value] || [])
function setReviewPickerTab(key) {
  if (key === reviewPickerTab.value) return
  router.replace({ path: '/arbiter/review', query: { tab: key } })
}
function pickerAction(row) {
  if (row?.pendingDiagramReview === true || (row.raw || {}).pendingDiagramReview === true || rowPhase(row) === 'DIAGRAM_REVIEW_PENDING') {
    return { label: '去审查', primary: true, run: () => openPickerReview(row) }
  }
  return { label: '查看进度', primary: false, run: () => router.push({ path: '/task/progress', query: { taskId: row.id } }) }
}
function rowPhase(row) { return String(row?.raw?.phase || row?.phase || '').toUpperCase() }
function rowPhaseLabel(row) {
  const p = rowPhase(row)
  return row?.raw?.phaseLabel || row?.phaseLabel || PHASE_LABELS[p] || row?.statusLabel || p || '—'
}
function rowPhaseTag(row) {
  const p = rowPhase(row)
  return PHASE_TAGS[p] || row?.statusTag || 'info'
}
function rowDocumentId(row) {
  return row?.documents?.[0]?.id || row?.raw?.documentId
    || row?.raw?.documents?.[0]?.documentId || row?.raw?.documents?.[0]?.id || ''
}
function openPickerReview(row) {
  router.push({
    path: '/arbiter/review',
    query: { taskId: row.id, ...(rowDocumentId(row) ? { documentId: rowDocumentId(row) } : {}) }
  })
}
const loading = ref(false)
const relations = ref([])
const diagram = ref([])
const segments = ref([])
const taskInfo = ref(null)
const guideContent = ref(normalizeGuideContent(null))
const loadError = ref('')
const errorVisible = ref(false)
const errors = ref('')
const submitting = ref(false)
const selectedDiagramId = ref('')
const persistedDiagramId = ref('')
const activeSegmentId = ref('')
const reviews = ref([])

// 审查只认后端持久化图示编号；提交内容里的 id 可能只是临时编号。
const diagramId = computed(() => persistedDiagramId.value || '')
const hasDiagramContent = computed(() => diagram.value.some((item) => {
  const nodes = Array.isArray(item?.nodes) ? item.nodes : []
  const relNodes = Array.isArray(item?.relNodes) ? item.relNodes : []
  const edges = Array.isArray(item?.edges) ? item.edges : []
  return nodes.length > 0 || relNodes.length > 0 || edges.length > 0
}))
const multiDiagram = computed(() => diagram.value.length > 1)
const diagramOptions = computed(() => diagram.value.map((item, index) => ({
  id: item.id || item.diagramId || `dg${index + 1}`,
  title: item.title || item.name || item.id || `论证图示 ${index + 1}`
})))
// 审查区只渲染当前选中的图示，避免多图示叠加后难以判断
const visibleDiagrams = computed(() => {
  if (!diagram.value.length) return []
  const target = selectedDiagramId.value || persistedDiagramId.value
  const hit = diagram.value.find((item) => (item.id || item.diagramId) === target)
  return hit ? [hit] : diagram.value
})
// 仅展示当前选中图示的审查记录；记录缺少图示编号时按整篇文书展示
const currentReviews = computed(() => {
  const all = reviews.value.filter((item) => item && typeof item === 'object')
  if (!diagramId.value) return all
  const scoped = all.filter((item) => !item.diagramId || item.diagramId === diagramId.value)
  return scoped.length ? scoped : all
})
// 通过/退回以最新一次审查为准
const latestReview = computed(() => {
  const list = [...currentReviews.value]
  if (!list.length) return null
  return list.sort((a, b) => {
    const left = Date.parse(String(a.reviewedAt || a.reviewTime || a.time || '').replace(' ', 'T')) || 0
    const right = Date.parse(String(b.reviewedAt || b.reviewTime || b.time || '').replace(' ', 'T')) || 0
    return left - right
  })[list.length - 1]
})
const reviewPassed = computed(() => {
  if (!latestReview.value) return false
  return !!latestReview.value.passed
})
const reviewReason = computed(() => reviewReasonOf(latestReview.value))
const sortedReviews = computed(() => [...currentReviews.value].sort((a, b) => {
  const left = Date.parse(String(a.reviewedAt || a.reviewTime || a.time || '').replace(' ', 'T')) || 0
  const right = Date.parse(String(b.reviewedAt || b.reviewTime || b.time || '').replace(' ', 'T')) || 0
  return right - left
}))
const reviewStateLabel = computed(() => {
  if (latestReview.value) return reviewPassed.value ? '已通过' : '已退回修改'
  return pendingDiagramReview.value ? '待审查' : '暂无审查结论'
})
const reviewStateTag = computed(() => {
  if (latestReview.value) return reviewPassed.value ? 'success' : 'danger'
  return pendingDiagramReview.value ? 'warning' : 'info'
})
const currentDiagramStats = computed(() => {
  const item = visibleDiagrams.value[0] || {}
  return {
    nodes: Array.isArray(item.nodes) ? item.nodes.length : 0,
    relNodes: Array.isArray(item.relNodes) ? item.relNodes.length : 0,
    edges: Array.isArray(item.edges) ? item.edges.length : 0
  }
})
const propositionCount = computed(() => segments.value.filter((item) => {
  const type = String(item?.type || '').trim().toUpperCase()
  return item?.proposition === true
    || ['SF', 'GF', 'SM', 'GM'].some((prefix) => type.startsWith(prefix))
}).length)
const relationCoveredCount = computed(() => {
  const segmentIds = new Set()
  for (const segment of segments.value) {
    for (const key of [segment?.id, segment?.elementId]) {
      const id = String(key ?? '').trim()
      if (id) segmentIds.add(id)
    }
  }
  const covered = new Set()
  const collect = (relation, path = []) => {
    if (!relation) return
    const members = Array.isArray(relation.members)
      ? relation.members
      : (Array.isArray(relation.elementIds) ? relation.elementIds : [])
    for (const raw of members) {
      const id = String(raw ?? '').trim()
      if (!id) continue
      const nested = relations.value.find((item) => item && [item.id, item.relationNo, item.relationId]
        .map((value) => String(value ?? '').trim())
        .includes(id))
      if (nested && !path.includes(id)) collect(nested, [...path, id])
      else if (segmentIds.has(id)) covered.add(id)
    }
  }
  for (const relation of relations.value) collect(relation)
  return covered.size
})
const reviewNotice = computed(() => {
  if (isWithdrawnPhase.value) return { type: 'warning', text: '任务已撤回，当前为只读状态，不能继续审查图示' }
  if (isConfirmedPhase.value) return { type: 'info', text: '任务已确认，当前为只读状态，不能继续审查图示' }
  if (!isArbiter.value) return { type: 'info', text: '当前身份以只读方式查看图示；通过/退回仅仲裁员可操作' }
  if (!diagramId.value || !hasDiagramContent.value) return { type: 'warning', text: '尚未生成可审查图示，通过/退回操作已禁用' }
  if (phase.value && !pendingDiagramReview.value) return { type: 'info', text: `当前阶段：${phaseLabel.value}，当前不在待图示审查阶段` }
  if (canReview.value) return { type: 'success', text: '当前处于待图示审查阶段：请对照下方论证图示与关系区语法树逐项核对，确认无误后点击“审查通过”，需要修改则点击“退回修改”。' }
  return null
})
const roundLabel = computed(() => {
  const type = String(taskInfo.value?.currentRoundType || '').trim().toUpperCase()
  if (type === 'CUTTING') return '切分轮'
  if (type === 'STRUCTURED') return '结构化标注轮'
  return '—'
})
const relationNames = computed(() => Object.fromEntries(
  (guideContent.value?.relations || []).map((item) => [String(item.code || '').toUpperCase(), item.name])
))
const segmentTypeNames = computed(() => Object.fromEntries(
  [...(guideContent.value?.nonProps || []), ...(guideContent.value?.props || [])]
    .map((item) => [String(item.code || ''), item.name])
))
function relationWord(relation) {
  const code = String(relation?.type
    || String(relation?.formal || '').match(/^\s*([A-Za-z]+)/)?.[1]
    || '').trim().toUpperCase()
  return guideRelationName(guideContent.value, code)
}
function reviewReviewer(review) {
  const value = review?.reviewer || review?.reviewedBy || review?.reviewerName || review?.reviewedByName
  if (!value) return '—'
  if (typeof value === 'object') return value.name || value.id || '—'
  return String(value)
}
function deriveReviewPhase(task) {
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
    if (task.pendingFinalConfirm === true) return 'FINAL_CONFIRM_PENDING'
    if (task.roundSubmitted === true) return 'DIAGRAM_REVIEW_PENDING'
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
const phase = computed(() => String(taskInfo.value?.phase || '').toUpperCase() || deriveReviewPhase(taskInfo.value))
const phaseLabel = computed(() => taskInfo.value?.phaseLabel || PHASE_LABELS[phase.value]
  || TASK_STATUS[taskInfo.value?.status] || taskInfo.value?.status || phase.value || '')
const isWithdrawnPhase = computed(() => phase.value === 'WITHDRAWN')
const isConfirmedPhase = computed(() => phase.value === 'CONFIRMED')
const pendingDiagramReview = computed(() => {
  const raw = taskInfo.value
  if (!raw) return false
  if (typeof raw.pendingDiagramReview === 'boolean') return raw.pendingDiagramReview
  if (phase.value) return phase.value === 'DIAGRAM_REVIEW_PENDING'
  return ['STRUCTURED_PENDING', 'REOPENED'].includes(raw.status)
    || (raw.status === 'CUTTING_CONFIRMED' && !raw.workflow?.cuttingRequired)
})
const readOnly = computed(() => isWithdrawnPhase.value || isConfirmedPhase.value
  || taskInfo.value?.status === 'WITHDRAWN')
const canReview = computed(() => isArbiter.value && !!diagramId.value && hasDiagramContent.value
  && !readOnly.value && !loadError.value && pendingDiagramReview.value)
// 仲裁员在待图示审查阶段可拖动微调图示布局并自动保存；其他身份/阶段仅只读查看
const canEditDiagram = computed(() => isArbiter.value && !readOnly.value && !loadError.value
  && pendingDiagramReview.value && !submitting.value)

function reviewReasonOf(review) {
  if (!review) return ''
  const errors = Array.isArray(review.errors) ? review.errors : []
  const parts = errors.map((item) => {
    if (item == null) return ''
    if (typeof item === 'string') return item
    return [item.position, item.type, item.note].filter(Boolean).join(' ')
  }).filter(Boolean)
  return parts.join('；') || review.reason || review.remark || review.comment || ''
}
function normalizeReview(raw, fallbackDiagramId = '') {
  const item = raw && typeof raw === 'object' ? raw : {}
  const resultText = String(item.result ?? item.status ?? '').toUpperCase()
  const rejected = resultText.includes('不通过') || resultText.includes('未通过')
  const passed = item.passed != null
    ? !!item.passed
    : (rejected ? false : (resultText.includes('通过')
      || ['PASSED', 'APPROVED'].includes(resultText)))
  return {
    ...item,
    diagramId: item.diagramId || item.diagram || fallbackDiagramId || '',
    passed,
    reviewedAt: item.reviewedAt || item.reviewTime || item.updatedAt || item.time || ''
  }
}
// 兼容后端把审查记录放在 load 响应、content 或图示节点上的多种形态
function extractReviews(ann, content) {
  const collected = []
  const push = (value, fallbackDiagramId = '') => {
    if (!value) return
    if (Array.isArray(value)) { value.forEach((item) => push(item, fallbackDiagramId)); return }
    if (typeof value === 'object') collected.push(normalizeReview(value, fallbackDiagramId))
  }
  push(ann?.reviews)
  push(ann?.diagramReviews)
  push(ann?.review)
  push(ann?.latestReview)
  push(content?.reviews)
  push(content?.diagramReviews)
  push(content?.review)
  ;(content?.diagram || []).forEach((entry, index) => {
    const id = entry?.id || entry?.diagramId || `dg${index + 1}`
    push(entry?.review, id)
    push(entry?.diagramReview, id)
    push(entry?.reviews, id)
  })
  return collected
}

function invalid(message) {
  ai.resetToSite()
  loadError.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  relations.value = []
  diagram.value = []
  reviews.value = []
  selectedDiagramId.value = ''
  persistedDiagramId.value = ''
}

// 负载接口未返回审查记录时，尝试从任务级 readiness 的文书检查项补最新结论
async function loadReviewFallback() {
  if (loadError.value || reviews.value.length || !taskId.value || !documentId.value) return
  try {
    const res = await adjudicationApi.finalReadiness({ taskId: taskId.value }, { silent: true })
    const doc = (res?.documents || []).find((item) => (item.documentId || '') === documentId.value)
    if (!doc) return
    const collected = []
    ;['review', 'latestReview', 'diagramReview', 'diagramReviews'].forEach((key) => {
      const value = doc[key]
      if (Array.isArray(value)) collected.push(...value)
      else if (value) collected.push(value)
    })
    const hasEvidence = !!(doc.diagramReviewReason || doc.diagramReviewErrors
      || doc.diagramReviewNote || doc.diagramReviewedAt || doc.diagramReviewTime)
    // 不因“尚未审查”的 false 生成一条退回记录；仅在确有通过/退回依据时补一条
    if (!collected.length && (hasEvidence
      || (doc.diagramReviewRequired !== false && doc.diagramReviewPassed === true))) {
      collected.push({
        passed: !!doc.diagramReviewPassed,
        errors: doc.diagramReviewErrors,
        reason: doc.diagramReviewReason || doc.diagramReviewNote,
        reviewedAt: doc.diagramReviewedAt || doc.diagramReviewTime,
        diagramId: doc.diagramId
      })
    }
    reviews.value = collected.filter(Boolean).map((item) => normalizeReview(item))
  } catch (e) {
    // 审查记录不是必需数据，失败时保持空状态
  }
}

// 持久化审查记录按文书读取，避免把提交内容里的临时图示 id 当成审查目标。
async function loadPersistedReviews() {
  if (!taskId.value || !documentId.value) return
  try {
    const res = await adjudicationApi.diagramReviews(
      { taskId: taskId.value, documentId: documentId.value }, { silent: true })
    const list = Array.isArray(res) ? res : (res?.records || [])
    if (list.length) reviews.value = list.filter(Boolean).map((item) => normalizeReview(item))
  } catch (e) {
    // 审查记录不是必需数据，失败时保留负载里的历史形态
  }
}

const backButtonLabel = computed(() => {
  if (isArbiter.value) return '返回待审查列表'
  if (auth.identity === 'TASK_MANAGER') return '返回任务列表'
  if (auth.identity === 'ANNOTATOR') return '返回标注任务'
  return '返回工作台'
})

function goPicker() {
  if (isArbiter.value) {
    router.push({ path: '/arbiter/review' })
  } else if (auth.identity === 'TASK_MANAGER') {
    router.push({ path: '/task/list' })
  } else if (auth.identity === 'ANNOTATOR') {
    router.push({ path: '/annotate' })
  } else {
    router.push({ path: '/' })
  }
}

async function load() {
  loadError.value = ''
  if (needsPicker.value) {
    await ai.resetToSite()
    loading.value = true
    try { pickerTasks.value = (await fetchAllMyTasks()).tasks || [] } catch (e) { pickerTasks.value = [] } finally { loading.value = false }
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

  loading.value = true
  let task = null
  try {
    task = await taskApi.detail(taskId.value)
  } catch (e) {
    invalid('任务不存在或无权访问')
    loading.value = false
    return
  }
  if (!task || task.id !== taskId.value) {
    invalid('任务不存在或无权访问')
    loading.value = false
    return
  }
  if (!taskHasDocument(task, documentId.value)) {
    invalid('文书不存在或不属于该任务')
    loading.value = false
    return
  }
  taskInfo.value = task
  ai.setScope('TASK', taskId.value, task.name || '')
  const guideRes = await annotationApi
    .guide(taskId.value, { silent: true })
    .catch(() => null)
  if (guideRes) guideContent.value = normalizeGuideContent(guideRes)
  try {
    const ann = await annotationApi.load(taskId.value, documentId.value)
    const content = ann?.content || {}
    relations.value = content.relations || []
    segments.value = content.segments || []
    const typeMap = Object.fromEntries((content.segments || []).map((s) => [s.id, s.type || '']))
    // 兼容后端返回的图示缺少某些字段的情况，避免 ArgumentDiagram 渲染时报错。
    diagram.value = (content.diagram || []).filter(Boolean).map((item) => ({
      ...item,
      nodes: (item.nodes || []).map((node) => ({ ...node, type: node.type || typeMap[node.id] || '' })),
      relNodes: item.relNodes || [],
      edges: item.edges || []
    }))
    if (isArbiter.value || !diagram.value.some((item) => (item.nodes || []).length || (item.relNodes || []).length)) {
      // 仲裁员审查的对象是本轮权威图示；专家提交的图示也可能不属于某一标注员提交内容。
      const authoritative = await adjudicationApi.reviewDiagram({
        taskId: taskId.value,
        documentId: documentId.value,
        round: task.currentRoundType || 'STRUCTURED'
      }, { silent: true }).catch(() => null)
      const payload = authoritative?.diagram || authoritative?.data?.diagram || []
      const authoritativeSegments = authoritative?.segments || authoritative?.data?.segments || []
      const authoritativeRelations = authoritative?.relations ?? authoritative?.data?.relations
      if (Array.isArray(authoritativeSegments) && authoritativeSegments.length) {
        segments.value = authoritativeSegments
      }
      if (Array.isArray(authoritativeRelations)) {
        relations.value = authoritativeRelations
      }
      if (Array.isArray(payload) && payload.length) {
        const typeMap = Object.fromEntries(authoritativeSegments.map((s) => [s.id, s.type || '']))
        diagram.value = payload.filter(Boolean).map((item) => ({
          ...item,
          nodes: (item.nodes || []).map((node) => ({ ...node, type: node.type || typeMap[node.id] || '' })),
          relNodes: item.relNodes || [],
          edges: item.edges || []
        }))
      }
      if (authoritative?.diagramId) persistedDiagramId.value = authoritative.diagramId
    }
    reviews.value = extractReviews(ann, content)
    if (!persistedDiagramId.value) persistedDiagramId.value = ann?.diagramId || ''
    selectedDiagramId.value = diagram.value.length
      ? (diagram.value[0].id || diagram.value[0].diagramId || '')
      : ''
  } catch (e) {
    invalid(e?.message ? `无法加载标注数据：${e.message}` : '无法加载标注数据，请稍后重试')
  } finally {
    loading.value = false
  }
  await loadPersistedReviews()
  await loadReviewFallback()
}

function mergeEditedDiagram(value) {
  if (!multiDiagram.value || !Array.isArray(value) || !value.length) return value
  const targetId = selectedDiagramId.value || diagramId.value
  const index = diagram.value.findIndex((item) => (item.id || item.diagramId) === targetId)
  if (index < 0) return value
  const merged = diagram.value.map((item) => ({ ...item }))
  merged[index] = value[0]
  return merged
}

async function onDiagramChange(value) {
  if (!canEditDiagram.value) return
  const previous = JSON.parse(JSON.stringify(diagram.value))
  diagram.value = mergeEditedDiagram(value)
  try {
    const savedId = await adjudicationApi.saveArbiterDiagram({
      taskId: taskId.value,
      documentId: documentId.value,
      round: taskInfo.value?.currentRoundType || 'STRUCTURED',
      diagram: diagram.value
    })
    if (typeof savedId === 'string' && savedId) persistedDiagramId.value = savedId
    ElMessage.success('图示布局已保存')
  } catch (e) {
    diagram.value = previous
  }
}

async function onPass() {
  if (submitting.value) return
  if (!canReview.value) {
    ElMessage.warning(diagramId.value ? '当前不可审查图示' : '暂无可审查的图示')
    return
  }
  submitting.value = true
  try {
    await adjudicationApi.diagramReview({
      taskId: taskId.value,
      documentId: documentId.value,
      diagramId: diagramId.value,
      passed: true,
      errors: []
    })
    reviews.value.push({ diagramId: diagramId.value, passed: true, errors: [], reviewedAt: new Date().toISOString() })
    ElMessage.success('已通过审查')
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

function openReturn() {
  if (!canReview.value) {
    ElMessage.warning(diagramId.value ? '当前不可审查图示' : '暂无可审查的图示')
    return
  }
  errors.value = ''
  errorVisible.value = true
}

async function onReturn() {
  if (submitting.value) return
  if (!canReview.value) {
    ElMessage.warning(diagramId.value ? '当前不可审查图示' : '暂无可审查的图示')
    return
  }
  submitting.value = true
  try {
    await adjudicationApi.diagramReview({
      taskId: taskId.value,
      documentId: documentId.value,
      diagramId: diagramId.value,
      passed: false,
      errors: [{ position: '', type: '', note: errors.value.trim() }]
    })
    reviews.value.push({
      diagramId: diagramId.value,
      passed: false,
      errors: [{ position: '', type: '', note: errors.value.trim() }],
      reviewedAt: new Date().toISOString()
    })
    errorVisible.value = false
    ElMessage.success('已退回修改')
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => {
  ai.resetToSite()
})
watch([taskId, documentId], load)
</script>

<template>
  <div v-if="needsPicker" v-loading="loading" class="picker-wrap">
    <el-card shadow="never" class="picker-card">
      <template #header>
        <div class="picker-head">
          <div>
            <div class="title">图示审查</div>
            <div class="picker-sub">按阶段查看待图示审查、未结项与已确认任务；点击去审查进入当前任务图示审查页。</div>
          </div>
        </div>
      </template>
      <div class="picker-tabs" role="tablist" aria-label="图示审查任务筛选">
        <button
          v-for="tab in reviewTabs"
          :key="tab.key"
          type="button"
          role="tab"
          class="picker-tab"
          :class="{ active: reviewPickerTab === tab.key }"
          :aria-selected="reviewPickerTab === tab.key"
          @click="setReviewPickerTab(tab.key)"
        >
          {{ tab.label }}
          <span class="picker-tab-count">{{ tab.count }}</span>
        </button>
      </div>
      <el-table :data="currentReviewPickerRows" :empty-text="pickerRows.length ? '当前筛选下没有任务' : '没有分配给你的任务'">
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
              :type="pickerAction(row).primary ? 'primary' : undefined"
              size="small"
              @click="pickerAction(row).run()"
            >{{ pickerAction(row).label }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法打开图示审查" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">{{ backButtonLabel }}</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading">
    <div v-if="taskInfo" class="task-banner">
      <div class="task-banner-main">
        <span class="task-name">{{ taskInfo.name }}</span>
        <el-tag size="small" :type="PHASE_TAGS[phase] || 'info'">{{ phaseLabel }}</el-tag>
        <span class="task-meta">文书 {{ documentOptions.find((doc) => doc.id === documentId)?.title || documentId }}</span>
        <span class="task-meta">轮次 {{ roundLabel }}</span>
        <span class="task-meta">图示编号 {{ diagramId || '尚未生成' }}</span>
        <el-button size="small" @click="guideVisible = true">查看标注指南</el-button>
        <el-button size="small" @click="goPicker">{{ backButtonLabel }}</el-button>
      </div>
      <div v-if="taskInfo.description" class="task-desc">{{ taskInfo.description }}</div>
    </div>

    <el-card shadow="never" class="mb review-overview-card">
      <template #header>
        <div class="head">
          <div>
            <div class="title">审查概览与操作</div>
            <div class="card-sub">先核对图示与关系区语法树、原文是否一致，再给出审查结论；通过/退回仅仲裁员可操作。</div>
          </div>
          <div class="head-actions">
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
            <span v-if="isArbiter && !readOnly" class="review-actions">
              <el-button type="danger" :disabled="!canReview || submitting" @click="openReturn">退回修改</el-button>
              <el-button type="success" :disabled="!canReview || submitting" :loading="submitting" @click="onPass">审查通过</el-button>
            </span>
          </div>
        </div>
      </template>
      <div class="overview-grid">
        <div class="overview-item">
          <div class="ov-label">当前阶段</div>
          <div class="ov-value"><el-tag size="small" :type="PHASE_TAGS[phase] || 'info'">{{ phaseLabel }}</el-tag></div>
        </div>
        <div class="overview-item">
          <div class="ov-label">审查状态</div>
          <div class="ov-value"><el-tag size="small" :type="reviewStateTag">{{ reviewStateLabel }}</el-tag></div>
        </div>
        <div class="overview-item">
          <div class="ov-label">图示编号</div>
          <div class="ov-value mono">{{ diagramId || '尚未生成' }}</div>
        </div>
        <div class="overview-item">
          <div class="ov-label">图示规模</div>
          <div class="ov-value">
            {{ currentDiagramStats.nodes }} 个命题节点 · {{ currentDiagramStats.relNodes }} 个关系节点 · {{ currentDiagramStats.edges }} 条连线
          </div>
        </div>
        <div class="overview-item">
          <div class="ov-label">关系区覆盖</div>
          <div class="ov-value">
            {{ relations.length }} 条关系 · 关联 {{ relationCoveredCount }} 个原文成员（命题段落 {{ propositionCount }} 个）
          </div>
        </div>
        <div class="overview-item">
          <div class="ov-label">最新结论</div>
          <div class="ov-value">
            {{ latestReview ? (reviewPassed ? '通过' : '退回修改') + ' · ' + (fmtDateTime(latestReview.reviewedAt) || '—') : '暂无审查结论' }}
          </div>
        </div>
      </div>
      <el-alert
        v-if="reviewNotice"
        :type="reviewNotice.type"
        :closable="false"
        show-icon
        :title="reviewNotice.text"
        class="review-notice"
      />
      <div class="review-checklist">
        <div class="checklist-title">审查要点</div>
        <ol>
          <li>命题节点与关系区列出的原文是否一致，是否遗漏关系涉及的命题。</li>
          <li>关系节点类型、连线方向、符号与关系区语法树的类型和嵌套层级是否一致。</li>
          <li>节点位置、连线走向是否清晰可读，是否存在明显重叠或文字截断。</li>
        </ol>
      </div>
    </el-card>

    <el-card shadow="never" class="mb">
      <template #header>
        <div class="head">
          <div>
            <div class="title">审查记录</div>
            <div class="card-sub">每次审查都会记录结论、审查人和退回原因；通过/退回以最新一次记录为准。</div>
          </div>
          <el-tag size="small" :type="reviewStateTag">{{ reviewStateLabel }}</el-tag>
        </div>
      </template>
      <template v-if="latestReview">
        <div class="latest-review">
          <div class="latest-review-head">
            <el-tag size="small" :type="reviewPassed ? 'success' : 'danger'">{{ reviewPassed ? '通过' : '退回修改' }}</el-tag>
            <span class="latest-review-time">{{ fmtDateTime(latestReview.reviewedAt) || '—' }}</span>
            <span class="latest-review-by">审查人：{{ reviewReviewer(latestReview) }}</span>
          </div>
          <div v-if="!reviewPassed && reviewReason" class="latest-reason"><b>退回原因：</b>{{ reviewReason }}</div>
          <div v-else-if="reviewPassed" class="latest-pass-note">当前权威图示已通过本次审查。</div>
        </div>
        <div v-if="sortedReviews.length > 1" class="review-history">
          <div class="history-title">全部审查记录（{{ sortedReviews.length }}）</div>
          <div
            v-for="(item, index) in sortedReviews"
            :key="(item.diagramId || 'review') + '-' + (item.reviewedAt || index)"
            class="history-row"
          >
            <el-tag size="small" :type="item.passed ? 'success' : 'danger'">{{ item.passed ? '通过' : '退回修改' }}</el-tag>
            <span class="history-time">{{ fmtDateTime(item.reviewedAt) || '—' }}</span>
            <span class="history-by">{{ reviewReviewer(item) }}</span>
            <span v-if="!item.passed && reviewReasonOf(item)" class="history-reason">{{ reviewReasonOf(item) }}</span>
          </div>
        </div>
      </template>
      <div v-else class="review-empty">
        <el-empty description="暂无审查记录" :image-size="54" />
        <p class="empty-hint">尚未提交图示审查结论。仲裁员点击“审查通过”或“退回修改”后，这里会显示结论、审查人、时间以及退回原因。</p>
      </div>
    </el-card>

    <el-card shadow="never" class="mb">
      <template #header>
        <div class="head">
          <div>
            <div class="title">论证图示</div>
            <div class="card-sub">拖动节点可微调布局并自动保存；多张图示时请切换后逐一审查。</div>
          </div>
          <el-select
            v-if="multiDiagram"
            v-model="selectedDiagramId"
            size="small"
            class="diagram-select"
            placeholder="选择图示"
          >
            <el-option v-for="item in diagramOptions" :key="item.id" :label="`${item.title}（${item.id}）`" :value="item.id" />
          </el-select>
        </div>
      </template>
      <el-alert
        v-if="multiDiagram"
        type="info"
        :closable="false"
        show-icon
        title="该文书包含多张图示，请切换选择后逐一审查"
        class="mb-sm"
      />
      <ArgumentDiagram
        :diagrams="visibleDiagrams"
        :segments="segments"
        :rules="guideContent.diagramRules"
        :readonly="!canEditDiagram"
        @change="onDiagramChange"
      />
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="head">
          <div>
            <div class="title">关系区（{{ relations.length }} 条）</div>
            <div class="card-sub">按语法树展开每条关系及其命题成员，并列出对应原文，便于与上方图示逐项核对。</div>
          </div>
        </div>
      </template>
      <div v-if="relations.length" class="rel-tree-list">
        <div v-for="r in relations" :key="r.id || r.relationNo || r.relationId" class="rel-tree-card">
          <span class="rid">{{ r.id || r.relationNo || r.relationId }}</span>
          <RelationExpression
            :relation="r"
            :relations="relations"
            :segments="segments"
            :word="relationWord(r)"
            :names="relationNames"
            :type-names="segmentTypeNames"
            :active-id="activeSegmentId"
            @pick="activeSegmentId = $event"
          />
        </div>
      </div>
      <el-empty v-else description="暂无关系" />
    </el-card>

    <el-dialog v-model="errorVisible" title="退回修改" width="460px">
      <el-input v-model="errors" type="textarea" :rows="4" placeholder="填写错误位置与说明" />
      <template #footer>
        <el-button :disabled="submitting" @click="errorVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="onReturn">确认退回</el-button>
      </template>
    </el-dialog>
  </div>

  <GuideReferenceDialog v-model="guideVisible" :task-id="taskId" />
</template>

<style scoped>
.title { font-weight: 600; }
.card-sub { margin-top: 3px; color: var(--faint); font-size: 12px; font-weight: 400; line-height: 1.55; }
.task-banner { background: #fff; border-radius: 8px; padding: 12px 16px; margin-bottom: 12px; }
.task-banner-main { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.task-name { font-family: var(--font-display); font-size: 17px; font-weight: 700; }
.task-meta { color: var(--faint); font-size: 12px; }
.task-desc { margin-top: 4px; color: var(--muted); font-size: 13px; }
.picker-card { margin-bottom: 14px; }
.picker-card :deep(.el-card__body) { padding-top: 8px; }
.picker-tabs { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.picker-tab { display: inline-flex; align-items: center; gap: 6px; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 8px; padding: 6px 12px; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.picker-tab:hover { color: var(--ink); border-color: var(--line-strong); }
.picker-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.picker-tab-count { display: inline-flex; align-items: center; justify-content: center; min-width: 20px; height: 18px; padding: 0 5px; border-radius: 9px; background: rgba(0, 0, 0, .07); font-size: 11px; font-weight: 600; }
.picker-tab.active .picker-tab-count { background: rgba(255, 255, 255, .2); }
.picker-history-table { margin-top: 8px; }
.picker-head { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.picker-sub { color: var(--faint); font-size: 12px; font-weight: 400; }
.history-toggle { display: flex; align-items: center; gap: 8px; margin: 14px 0 8px; color: var(--muted); font-size: 13px; flex-wrap: wrap; }
.history-toggle-btn { padding: 0; height: auto; }
.history-toggle-hint { color: var(--faint); font-size: 12px; }
.mb { margin-bottom: 14px; }
.mb-sm { margin-bottom: 10px; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.review-actions { display: inline-flex; align-items: center; gap: 6px; }
.doc-select { width: 220px; margin-left: auto; }
.hint { color: var(--faint); font-size: 12px; }
.review-line { margin: 0 0 8px; font-size: 13px; line-height: 1.7; }
.muted { color: var(--faint); font-size: 12px; }
.diagram-select { width: 240px; }
.overview-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap: 10px; margin-bottom: 12px; }
.overview-item { padding: 9px 12px; border: 1px solid var(--line); border-radius: 8px; background: #faf8f3; min-width: 0; }
.ov-label { color: var(--faint); font-size: 11.5px; margin-bottom: 4px; }
.ov-value { color: var(--ink); font-size: 13px; line-height: 1.6; word-break: break-word; }
.ov-value.mono { font-family: ui-monospace, Consolas, monospace; font-size: 12px; }
.review-notice { margin-bottom: 12px; }
.review-checklist { padding: 10px 12px; border: 1px dashed var(--line-strong, #d6cbb8); border-radius: 8px; background: #fffdf9; }
.checklist-title { font-size: 12.5px; font-weight: 600; color: var(--ink-2, var(--ink)); margin-bottom: 4px; }
.review-checklist ol { margin: 0; padding-left: 20px; color: var(--muted); font-size: 12.5px; line-height: 1.75; }
.latest-review { padding: 10px 12px; border: 1px solid var(--line); border-radius: 8px; background: #faf8f3; }
.latest-review-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 12.5px; color: var(--muted); }
.latest-review-time { color: var(--faint); }
.latest-review-by { color: var(--muted); }
.latest-reason { margin-top: 8px; padding: 7px 9px; border-radius: 6px; background: #fff4f2; border: 1px solid #f3d3cc; color: #8b3d30; font-size: 12.5px; line-height: 1.65; word-break: break-word; }
.latest-pass-note { margin-top: 8px; color: #4b6b52; font-size: 12.5px; }
.review-history { margin-top: 12px; padding-top: 10px; border-top: 1px dashed var(--line); }
.history-title { font-size: 12.5px; font-weight: 600; color: var(--muted); margin-bottom: 6px; }
.history-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 5px 0; font-size: 12.5px; color: var(--muted); }
.history-time { color: var(--faint); }
.history-reason { flex: 1 1 220px; min-width: 0; color: #8b3d30; word-break: break-word; }
.review-empty { text-align: center; padding: 4px 0 8px; }
.review-empty :deep(.el-empty) { padding: 8px 0; }
.empty-hint { margin: 0 auto; max-width: 560px; color: var(--faint); font-size: 12.5px; line-height: 1.7; }
.rel-tree-list { display: flex; flex-direction: column; gap: 10px; }
.rel-tree-card { display: flex; align-items: flex-start; gap: 10px; padding: 10px 12px; border: 1px solid var(--line); border-radius: 9px; background: #fffdf9; min-width: 0; }
.rel-tree-card > .rid { flex: none; margin-top: 5px; }
.rel-tree-card > .rel-tree { flex: 1; min-width: 0; }
.rid { font-weight: 700; color: #e6a23c; margin-right: 8px; }
</style>
