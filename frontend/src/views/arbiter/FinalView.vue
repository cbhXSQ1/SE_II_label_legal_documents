<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adjudicationApi, annotationApi, collabApi, taskApi } from '@/api'
import { basePropTypes, normalizeGuideContent, subtypeItems } from '@/utils/guide'
import { fmtDateTime } from '@/utils/format'
import { resolveUnifiedCutSourceName } from '@/utils/unifiedCutPresentation'
import { TASK_STATUS, TASK_STATUS_TAG } from '@/utils/dict'
import { fetchAllMyTasks } from '@/utils/tasks'
import {
  RELATION_TYPE_OPTIONS,
  autoSentenceSplit,
  buildFinalContent,
  createFinalEditState,
  createRelation,
  findUncoveredRanges,
  formatRelationFormal,
  hasUncutSentence,
  matchesFinalReviewer,
  mergeSelected,
  recutBySelection,
  remapDiagramIds,
  removeRelation,
  relationMemberOptions,
  validateFinalEditContent
} from '@/utils/finalEdit'
import { useAiStore } from '@/store/ai'
import { useAuthStore } from '@/store/auth'
import SourceDocumentPanel from '@/components/SourceDocumentPanel.vue'
import EditableDocumentPanel from '@/components/EditableDocumentPanel.vue'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import RelationExpression from '@/components/RelationExpression.vue'

const route = useRoute()
const router = useRouter()
const ai = useAiStore()
const auth = useAuthStore()
const taskId = computed(() => String(route.query.taskId || ''))
const documentId = computed(() => String(route.query.documentId || ''))
const needsPicker = computed(() => !taskId.value)

const loading = ref(false)
const loadError = ref('')
const gateError = ref('')
const pickerLoading = ref(false)
const pendingPickerRows = ref([])
const confirmedPickerRows = ref([])
const FINAL_TAB_DEFS = [
  { key: 'pending', label: '待最终确认' },
  { key: 'confirmed', label: '已确认' },
  { key: 'all', label: '全部' }
]
const finalPickerTab = computed(() => {
  const raw = String(route.query.tab || route.query.preset || '').trim()
  const mapped = raw === 'arbiter-confirmed' ? 'confirmed' : raw
  return FINAL_TAB_DEFS.some((tab) => tab.key === mapped) ? mapped : 'pending'
})
const finalPickerRows = computed(() => ({
  pending: pendingPickerRows.value,
  confirmed: confirmedPickerRows.value,
  all: [...pendingPickerRows.value, ...confirmedPickerRows.value]
}))
const finalPickerTabs = computed(() => FINAL_TAB_DEFS.map((tab) => ({
  ...tab,
  count: finalPickerRows.value[tab.key]?.length || 0
})))
const currentFinalPickerRows = computed(() => finalPickerRows.value[finalPickerTab.value] || [])
function setFinalPickerTab(key) {
  if (key === finalPickerTab.value) return
  router.replace({ path: '/arbiter/final', query: { tab: key } })
}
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
const taskInfo = ref(null)
const result = ref(null)
const readiness = ref(null)
const guideContent = ref(normalizeGuideContent(null))
const expertQuestions = ref([])
const difficultQuestions = ref([])
const decisionRecords = ref([])
const activeTab = ref('segments')
const selectedSegmentId = ref('')
const confirming = ref(false)
const editMode = ref(false)
const editSegments = ref([])
const editRelations = ref([])
const editDiagram = ref([])
const mergeCheckedIds = ref([])
const editDocPanelRef = ref(null)
const submittingFinal = ref(false)
const returnDialogVisible = ref(false)
const returnTargetRound = ref('STRUCTURED')
const returnReason = ref('')
const returning = ref(false)

// 统一切分来源：后端 readiness 已返回 unifiedCutSourceName；旧数据只给
// unifiedCutSourceAnnotatorId 时按任务标注员列表映射姓名；确认后轮次关闭、
// 后端可能不再回填来源，页面内保留确认前已解析出的来源姓名，避免退回模糊文案。
const rememberedUnifiedSource = ref({ key: '', name: '' })
const unifiedSourceKey = computed(() => `${taskId.value}:${documentId.value}`)
const readinessDocument = computed(() => {
  const docs = Array.isArray(readiness.value?.documents) ? readiness.value.documents : []
  return docs.find((doc) => String(doc?.documentId || '') === documentId.value) || null
})
const unifiedSourceName = computed(() => {
  const doc = readinessDocument.value
  if (!doc || doc.cuttingRequired === false) return ''
  const resolved = resolveUnifiedCutSourceName(doc, taskInfo.value)
  if (resolved) return resolved
  if (doc.unifiedCutReady === true && rememberedUnifiedSource.value.key === unifiedSourceKey.value) {
    return rememberedUnifiedSource.value.name
  }
  return ''
})
const unifiedCutReady = computed(() => readinessDocument.value?.cuttingRequired !== false
  && readinessDocument.value?.unifiedCutReady === true)

const confirmed = computed(() => result.value?.status === 'CONFIRMED' || readiness.value?.status === 'CONFIRMED')
const isFinalReviewer = computed(() => matchesFinalReviewer(taskInfo.value, auth.accountId))
const pendingFinalConfirm = computed(() => {
  const raw = taskInfo.value
  if (!raw) return false
  if (raw.pendingFinalConfirm === true) return true
  const phase = String(raw.phase || readiness.value?.phase || '').toUpperCase()
  if (phase === 'FINAL_CONFIRM_PENDING') return true
  // 旧版后端/旧 Mock 未提供阶段字段时，保持原先可确认的回退行为
  if (raw.pendingFinalConfirm === undefined && !raw.phase && !readiness.value?.phase) {
    return !gateError.value && !confirmed.value && !!result.value
  }
  return false
})
const canFinalEdit = computed(() => isFinalReviewer.value && pendingFinalConfirm.value
  && !confirmed.value && !gateError.value)
const segments = computed(() => result.value?.segments || [])
const relations = computed(() => result.value?.relations || [])
const diagram = computed(() => result.value?.diagram || [])
const documentOptions = computed(() => {
  const docs = Array.isArray(taskInfo.value?.documents) ? taskInfo.value.documents : []
  const list = docs
    .map((doc) => ({
      id: String(doc?.documentId || doc?.id || ''),
      title: doc?.title || doc?.name || doc?.documentId || doc?.id || ''
    }))
    .filter((doc) => doc.id)
  if (!list.length && documentId.value) {
    list.push({ id: documentId.value, title: result.value?.documentTitle || '裁判文书' })
  }
  return list
})
const documentTitle = computed(() => result.value?.documentTitle
  || documentOptions.value.find((doc) => doc.id === documentId.value)?.title
  || taskInfo.value?.documents?.[0]?.title
  || '裁判文书')
const selectedSegment = computed(() => segments.value.find((item) => item.id === selectedSegmentId.value) || null)
// 再次点击同一要素/命题取消选中；切分与关系语法树共用同一套选中状态。
function toggleSegmentSelection(id) {
  if (!id) return
  selectedSegmentId.value = selectedSegmentId.value === String(id) ? '' : String(id)
}
const highlights = computed(() => {
  const seg = selectedSegment.value
  if (!seg || !Number.isFinite(Number(seg.start)) || !Number.isFinite(Number(seg.end))) return []
  const start = Number(seg.start)
  const end = Number(seg.end)
  if (end <= start) return []
  return [{ id: String(seg.id), start, end, label: `${seg.id} [${start}, ${end})` }]
})

function relationWord(code) {
  const key = String(code || '').toUpperCase()
  const hit = (guideContent.value?.relations || []).find((item) =>
    String(item?.code || '').toUpperCase() === key || String(item?.type || '').toUpperCase() === key)
  return hit?.name || key
}

function relationView(relation) {
  return {
    id: relation.relationId || relation.id,
    relationNo: relation.relationNo || relation.id,
    type: relation.type,
    members: relation.members || relation.elementIds || relation.memberIds || [],
    formal: relation.formal || relation.formalExpression || '',
    name: relationWord(relation.type)
  }
}
const relationViews = computed(() => relations.value.map(relationView))
const relationNames = computed(() => Object.fromEntries(
  (guideContent.value?.relations || []).map((item) => [String(item.code || '').toUpperCase(), item.name])
))
const segmentTypeNames = computed(() => Object.fromEntries(
  [...(guideContent.value?.nonProps || []), ...(guideContent.value?.props || [])]
    .map((item) => [String(item.code || ''), item.name])
))

const nonPropOptions = computed(() => (guideContent.value?.nonProps || []).filter((item) => item?.code))
const basePropOptions = computed(() => basePropTypes(guideContent.value) || [])
const BASE_PROP_CODES = ['SF', 'GF', 'SM', 'GM']
function normalizeBaseType(code) {
  const raw = String(code || '').trim()
  if (!raw) return ''
  if (BASE_PROP_CODES.includes(raw)) return raw
  if (raw === 'SM-C') return 'SM'
  if (/^GM[-_]/i.test(raw)) return 'GM'
  if (/^SM[-_]/i.test(raw)) return 'SM'
  return raw
}
function baseTypeOf(seg) {
  return normalizeBaseType(seg?.type)
}
function segmentSubtypeOf(seg) {
  const explicit = String(seg?.subtype ?? '').trim()
  if (explicit) return explicit
  const rawType = String(seg?.type ?? '').trim()
  const base = normalizeBaseType(rawType)
  if (rawType && base && rawType !== base) return rawType
  return ''
}
function subtypeOptionsForSegment(seg) {
  const base = baseTypeOf(seg)
  const list = []
  const seen = new Set()
  const add = (code, name) => {
    const value = String(code || '').trim()
    if (!value || seen.has(value)) return
    seen.add(value)
    list.push({ value, label: name && name !== value ? `${value} ${name}` : value })
  }
  for (const item of subtypeItems(guideContent.value, base)) add(item.code, item.name)
  if (!list.length) {
    for (const item of (guideContent.value?.props || [])) {
      if (item?.code && item.code !== base && String(item.code).startsWith(`${base}-`)) {
        add(item.code, item.name)
      }
    }
  }
  const current = segmentSubtypeOf(seg)
  if (current) add(current, '')
  return list
}
const relationTypeChoices = computed(() => {
  const names = Object.fromEntries((guideContent.value?.relations || [])
    .map((item) => [String(item.code || '').toUpperCase(), item.name]))
  return RELATION_TYPE_OPTIONS.map((item) => ({ ...item, name: names[item.code] || item.name }))
})
const relationMemberOptionsMap = computed(() => Object.fromEntries(
  editRelations.value.map((rel) => [rel.id, relationMemberOptions(editSegments.value, editRelations.value, rel.id)])
))
const editDocumentText = computed(() => String(result.value?.documentText || ''))
// 切分编辑允许暂时保留未切分原文：它们只以普通文本显示，不自动成为要素，提交前需补齐
const editGapCount = computed(() => {
  if (!editMode.value) return 0
  return findUncoveredRanges(editSegments.value, editDocumentText.value).length
})
const editValidationError = computed(() => {
  if (!editMode.value) return ''
  if (editGapCount.value > 0) {
    return `尚有 ${editGapCount.value} 处原文尚未切分：请在左侧原文拖选后点击「确认切分」，或点击「按句号/分号切分」补齐（选区外原文不会自动列为要素）`
  }
  const relationError = validateFinalEditContent({ segments: editSegments.value, relations: editRelations.value })
  if (relationError) return relationError
  const mergedText = editSegments.value.map((seg) => String(seg?.text ?? '')).join('')
  if (editDocumentText.value && mergedText !== editDocumentText.value) {
    return '要素文本与原文字不一致，请检查拆分/合并结果'
  }
  return ''
})
const canSubmitEdit = computed(() => editMode.value && !submittingFinal.value
  && !editValidationError.value && !confirmed.value)

function resetEditState() {
  const state = createFinalEditState(result.value)
  editSegments.value = state.segments
  editRelations.value = state.relations
  editDiagram.value = state.diagram
  mergeCheckedIds.value = []
  editDocPanelRef.value?.clearSelection?.()
}

function clearEditSelection() {
  mergeCheckedIds.value = []
  editDocPanelRef.value?.clearSelection?.()
}

function goPicker() {
  router.push({ path: '/arbiter/final' })
}

function openPickerTask(row) {
  router.push({
    path: '/arbiter/final',
    query: { taskId: row.id, ...(row.documentId ? { documentId: row.documentId } : {}) }
  })
}

function switchDocument(id) {
  if (!id || id === documentId.value) return
  selectedSegmentId.value = ''
  router.replace({ query: { ...route.query, taskId: taskId.value, documentId: id } })
}

async function loadPicker() {
  pickerLoading.value = true
  try {
    const { tasks } = await fetchAllMyTasks()
    // 仅保留当前账号担任最终确认仲裁员的任务（未单独指定时回退任务仲裁员；两字段都缺失时兼容旧数据）
    const rows = (tasks || [])
      .filter((task) => matchesFinalReviewer(task, auth.accountId))
      .map((task) => {
        const docs = Array.isArray(task.documents) ? task.documents : []
        const rawDoc = task.documentId || docs[0]?.id || docs[0]?.documentId || ''
        const phase = String(task.phase || '').toUpperCase()
        const label = task.phaseLabel || PHASE_LABELS[phase] || TASK_STATUS[task.status] || task.status || '—'
        return {
          id: task.id || task.taskId,
          name: task.name || '未命名任务',
          status: task.status || '',
          phase,
          phaseLabel: label,
          statusLabel: label,
          statusTag: PHASE_TAGS[phase] || TASK_STATUS_TAG[task.status] || 'info',
          pendingFinalConfirm: task.pendingFinalConfirm === true || phase === 'FINAL_CONFIRM_PENDING',
          documentId: rawDoc,
          documentTitle: docs[0]?.title || docs[0]?.name || rawDoc
        }
      })
    // 待最终确认只接受后端 pendingFinalConfirm/phase，不再按粗 status 猜测。
    pendingPickerRows.value = rows.filter((row) => row.pendingFinalConfirm
      && !['WITHDRAWN', 'DRAFT', 'CONFIRMED'].includes(row.phase))
    confirmedPickerRows.value = rows.filter((row) => (row.phase ? row.phase === 'CONFIRMED' : row.status === 'CONFIRMED'))
  } catch (e) {
    pendingPickerRows.value = []
    confirmedPickerRows.value = []
  } finally {
    pickerLoading.value = false
  }
}

async function load() {
  if (needsPicker.value) {
    await ai.resetToSite()
    pendingPickerRows.value = []
    confirmedPickerRows.value = []
    await loadPicker()
    return
  }
  loading.value = true
  loadError.value = ''
  gateError.value = ''
  result.value = null
  readiness.value = null
  taskInfo.value = null
  decisionRecords.value = []
  expertQuestions.value = []
  difficultQuestions.value = []
  selectedSegmentId.value = ''
  editMode.value = false
  editSegments.value = []
  editRelations.value = []
  editDiagram.value = []
  mergeCheckedIds.value = []
  if (['cut', 'elements'].includes(activeTab.value)) activeTab.value = 'segments'
  returnDialogVisible.value = false
  returnReason.value = ''
  try {
    let detail = await taskApi.detail(taskId.value)
    let docId = documentId.value || detail?.documentId || detail?.documents?.[0]?.id || detail?.documents?.[0]?.documentId || ''
    if (!docId) {
      loadError.value = '任务缺少对应文书'
      return
    }
    if (!documentId.value) {
      router.replace({ query: { ...route.query, taskId: taskId.value, documentId: docId } })
      return
    }
    const [readinessRes, finalRes] = await Promise.all([
      adjudicationApi.finalReadiness({ taskId: taskId.value }, { silent: true }),
      adjudicationApi.finalResult({ taskId: taskId.value, documentId: docId }, { silent: true })
    ])
    taskInfo.value = detail
    ai.setScope('TASK', taskId.value, detail?.name || finalRes?.taskName || '')
    readiness.value = readinessRes || null
    result.value = finalRes || null
    const readinessDocs = Array.isArray(readinessRes?.documents) ? readinessRes.documents : []
    const currentDoc = readinessDocs.find((doc) => String(doc?.documentId || '') === docId) || null
    const sourceName = resolveUnifiedCutSourceName(currentDoc, detail)
    if (sourceName && currentDoc?.unifiedCutReady === true) {
      rememberedUnifiedSource.value = { key: `${taskId.value}:${docId}`, name: sourceName }
    }
    const status = finalRes?.status || readinessRes?.status
    if (status !== 'CONFIRMED' && !readinessRes?.ready) {
      gateError.value = '当前任务尚未进入最终结果确认阶段'
      return
    }
    const guideRes = await annotationApi.guide(taskId.value, { silent: true }).catch(() => null)
    guideContent.value = normalizeGuideContent(guideRes)
    const [difficults, experts, cuttingRes, structuredRes] = await Promise.all([
      collabApi.difficultQuestions({ taskId: taskId.value }, { silent: true }).catch(() => []),
      adjudicationApi.expertQuestionsOfTask(taskId.value, { silent: true }).catch(() => []),
      adjudicationApi.intervalConflicts({ taskId: taskId.value, documentId: docId, round: 'CUTTING' }, { silent: true }).catch(() => null),
      adjudicationApi.intervalConflicts({ taskId: taskId.value, documentId: docId, round: 'STRUCTURED' }, { silent: true }).catch(() => null)
    ])
    difficultQuestions.value = Array.isArray(difficults) ? difficults : []
    expertQuestions.value = Array.isArray(experts) ? experts : []
    const records = []
    for (const [roundKey, res] of [['CUTTING', cuttingRes], ['STRUCTURED', structuredRes]]) {
      for (const row of (res?.conflicts || [])) {
        if (!row?.decided) continue
        records.push({ ...row, roundKey })
      }
    }
    decisionRecords.value = records
  } catch (e) {
    ai.resetToSite()
    loadError.value = e?.message || '最终结果加载失败'
  } finally {
    loading.value = false
  }
}

async function onConfirm() {
  if (confirming.value || confirmed.value || !canFinalEdit.value) return
  try {
    await ElMessageBox.confirm('确认后生成最终版本并将全部结果设为只读，是否继续？', '确认最终版本', {
      type: 'warning',
      confirmButtonText: '确认',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  confirming.value = true
  try {
    if (unifiedSourceName.value) {
      rememberedUnifiedSource.value = { key: unifiedSourceKey.value, name: unifiedSourceName.value }
    }
    await adjudicationApi.finalConfirmTask({ taskId: taskId.value })
    ElMessage.success('最终版本已确认')
    await load()
  } catch (e) {
    // 拦截器提示
  } finally {
    confirming.value = false
  }
}

function onEnterEdit() {
  if (!canFinalEdit.value || confirmed.value) return
  resetEditState()
  selectedSegmentId.value = ''
  editMode.value = true
  activeTab.value = 'cut'
}

async function onCancelEdit() {
  if (submittingFinal.value) return
  try {
    await ElMessageBox.confirm('确定取消修改吗？未提交的修改将被丢弃。', '取消修改', {
      type: 'warning',
      confirmButtonText: '丢弃修改',
      cancelButtonText: '继续编辑'
    })
  } catch (e) {
    return
  }
  editMode.value = false
  resetEditState()
  selectedSegmentId.value = ''
  activeTab.value = 'segments'
}

function onSelectEditSegment(id) {
  if (!id) return
  selectedSegmentId.value = String(id)
}

function toggleMergeChecked(id) {
  if (!id) return
  const key = String(id)
  const set = new Set(mergeCheckedIds.value)
  if (set.has(key)) set.delete(key)
  else set.add(key)
  mergeCheckedIds.value = [...set]
}

function onPaperCut(payload) {
  if (!editMode.value) return
  const { start, end } = payload || {}
  try {
    const result = recutBySelection(editSegments.value, editRelations.value, start, end, editDocumentText.value)
    if (!result.changed) {
      ElMessage.info('当前选区已是独立段落，无需调整切分')
      return
    }
    const removed = Math.max(0, editRelations.value.length - result.relations.length)
    editDiagram.value = remapDiagramIds(editDiagram.value, result.idMap, { dedupeNodes: true })
    editSegments.value = result.segments
    editRelations.value = result.relations
    clearEditSelection()
    selectedSegmentId.value = result.createdId || ''
    const remainingGaps = findUncoveredRanges(result.segments, editDocumentText.value).length
    const gapTip = remainingGaps > 0 ? `；选区外有 ${remainingGaps} 处原文保持未切分` : ''
    ElMessage.success(removed > 0
      ? `已完成切分，共 ${result.segments.length} 段；已清理 ${removed} 条失效关系${gapTip}`
      : `已完成切分，共 ${result.segments.length} 段${gapTip}`)
  } catch (e) {
    ElMessage.warning(e?.message || '切分失败')
  }
}

async function onAutoSentenceSplit() {
  if (!editMode.value) return
  try {
    await ElMessageBox.confirm(
      '将按句号/分号重新切分全文（仅调整切分边界，不改写原文）；原有关系会自动重映射，失效关系将被清理，是否继续？',
      '按句号/分号切分',
      { type: 'warning', confirmButtonText: '重新切分', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    const result = autoSentenceSplit(editSegments.value, editRelations.value, editDocumentText.value)
    if (!result.changed) {
      ElMessage.info('当前文本已按句号/分号切分，无需调整')
      return
    }
    const removed = Math.max(0, editRelations.value.length - result.relations.length)
    editDiagram.value = remapDiagramIds(editDiagram.value, result.idMap, { dedupeNodes: true })
    editSegments.value = result.segments
    editRelations.value = result.relations
    clearEditSelection()
    selectedSegmentId.value = ''
    ElMessage.success(removed > 0
      ? `已按句号/分号切分为 ${result.segments.length} 段，已移除 ${removed} 条失效关系`
      : `已按句号/分号切分为 ${result.segments.length} 段`)
  } catch (e) {
    ElMessage.warning(e?.message || '按句号/分号切分失败')
  }
}

function onMergeSelected() {
  if (!editMode.value) return
  const indexes = [...new Set(mergeCheckedIds.value
    .map((id) => editSegments.value.findIndex((seg) => seg.id === id))
    .filter((index) => index >= 0))]
    .sort((a, b) => a - b)
  if (indexes.length < 2) {
    ElMessage.warning('请先勾选至少两个相邻段落')
    return
  }
  if (indexes.some((value, i) => i > 0 && value !== indexes[i - 1] + 1)) {
    ElMessage.warning('只能合并相邻且连续勾选的段落')
    return
  }
  try {
    const result = mergeSelected(editSegments.value, editRelations.value, indexes, editDocumentText.value)
    const removed = Math.max(0, editRelations.value.length - result.relations.length)
    editDiagram.value = remapDiagramIds(editDiagram.value, result.idMap, { dedupeNodes: true })
    editSegments.value = result.segments
    editRelations.value = result.relations
    clearEditSelection()
    selectedSegmentId.value = result.focusId || ''
    ElMessage.success(removed > 0
      ? `已合并所选段落，并清理 ${removed} 条失效关系`
      : '已合并所选段落，请检查关系与图示')
  } catch (e) {
    ElMessage.warning(e?.message || '合并失败')
  }
}

function onEditBaseTypeChange(seg, base) {
  if (!seg) return
  const previousBase = baseTypeOf(seg)
  const previousSubtype = segmentSubtypeOf(seg)
  const value = String(base || '')
  if (!value) {
    seg.type = ''
    seg.subtype = ''
    seg.proposition = false
    return
  }
  seg.type = value
  const propCodes = new Set((guideContent.value?.props || []).map((item) => String(item.code)))
  const isProp = propCodes.has(value) || BASE_PROP_CODES.includes(value)
  seg.proposition = isProp
  if (!isProp) {
    seg.subtype = ''
    return
  }
  const allowed = (subtypeItems(guideContent.value, value) || []).map((item) => item.code)
  if (previousBase === value) {
    seg.subtype = previousSubtype || (value === 'GM' && allowed.includes('GM-L') ? 'GM-L' : '')
    return
  }
  if (value === 'GM' && allowed.includes('GM-L')) seg.subtype = 'GM-L'
  else if (previousSubtype && allowed.includes(previousSubtype)) seg.subtype = previousSubtype
  else seg.subtype = ''
}

function onEditSubtypeChange(seg, value) {
  if (!seg) return
  seg.subtype = String(value ?? '').trim()
}

function onRelationChange(rel) {
  if (!rel) return
  rel.type = String(rel.type || 'S').trim().toUpperCase() || 'S'
  rel.formal = formatRelationFormal(rel.type, rel.members)
}

function onAddRelation() {
  if (!editMode.value) return
  editRelations.value.push(createRelation(editRelations.value, editSegments.value))
}

function onDeleteRelation(rel) {
  if (!rel) return
  editRelations.value = removeRelation(editRelations.value, rel.id)
}

function onEditDiagramChange(value) {
  editDiagram.value = Array.isArray(value) ? JSON.parse(JSON.stringify(value)) : []
}

async function onSubmitFinal() {
  if (submittingFinal.value || !editMode.value) return
  if (editValidationError.value) {
    ElMessage.warning(editValidationError.value)
    return
  }
  try {
    await ElMessageBox.confirm('提交后直接成为最终版本，不再保留修订版本，是否继续？', '提交最终版本', {
      type: 'warning',
      confirmButtonText: '提交最终版本',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  submittingFinal.value = true
  try {
    if (unifiedSourceName.value) {
      rememberedUnifiedSource.value = { key: unifiedSourceKey.value, name: unifiedSourceName.value }
    }
    const content = buildFinalContent({
      segments: editSegments.value,
      relations: editRelations.value,
      diagram: editDiagram.value
    })
    await adjudicationApi.finalConfirmTask({ taskId: taskId.value, content })
    ElMessage.success('最终版本已确认')
    editMode.value = false
    await load()
  } catch (e) {
    // 拦截器提示；提交失败时保留编辑状态
  } finally {
    submittingFinal.value = false
  }
}

function openReturnDialog() {
  if (!canFinalEdit.value) return
  returnTargetRound.value = 'STRUCTURED'
  returnReason.value = ''
  returnDialogVisible.value = true
}

async function onSubmitReturn() {
  if (returning.value) return
  const reason = returnReason.value.trim()
  if (!reason) {
    ElMessage.warning('请填写退回原因')
    return
  }
  returning.value = true
  try {
    await adjudicationApi.returnToRound({
      taskId: taskId.value,
      documentId: documentId.value,
      targetRound: returnTargetRound.value,
      reason
    })
    ElMessage.success('已退回重新裁定')
    returnDialogVisible.value = false
    returnReason.value = ''
    editMode.value = false
    await router.replace({ path: '/arbiter/final' })
  } catch (e) {
    // 拦截器提示
  } finally {
    returning.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => {
  ai.resetToSite()
})
watch(() => [taskId.value, documentId.value], load)
</script>

<template>
  <el-card v-if="needsPicker" shadow="never" v-loading="pickerLoading">
    <template #header>
      <div class="head picker-head">
        <div>
          <span class="title">最终结果确认</span>
          <div class="picker-sub">按工作台语义筛选待最终确认与已确认任务。</div>
        </div>
        <el-button size="small" :loading="pickerLoading" @click="loadPicker">刷新</el-button>
      </div>
    </template>
    <div class="picker-tabs" role="tablist" aria-label="最终确认任务筛选">
      <button
        v-for="tab in finalPickerTabs"
        :key="tab.key"
        type="button"
        role="tab"
        class="picker-tab"
        :class="{ active: finalPickerTab === tab.key }"
        :aria-selected="finalPickerTab === tab.key"
        @click="setFinalPickerTab(tab.key)"
      >
        {{ tab.label }}
        <span class="picker-tab-count">{{ tab.count }}</span>
      </button>
    </div>
    <el-table :data="currentFinalPickerRows" :empty-text="finalPickerTab === 'confirmed' ? '暂无已确认任务' : (finalPickerTab === 'pending' ? '当前没有待最终确认的任务' : '暂无任务')">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="文书" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ row.documentTitle || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="140">
        <template #default="{ row }">
          <el-tag size="small" :type="row.statusTag">{{ row.statusLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130">
        <template #default="{ row }">
          <el-button
            :type="row.pendingFinalConfirm ? 'primary' : undefined"
            size="small"
            @click="openPickerTask(row)"
          >{{ row.pendingFinalConfirm ? '去确认' : '查看最终版本' }}</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法打开最终结果确认" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <el-card v-else-if="gateError" shadow="never">
    <el-result icon="info" title="暂不可确认最终结果" :sub-title="gateError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading" class="final-page">
    <div class="final-scroll">
    <div class="final-head">
      <div class="head-main">
        <div class="final-title">{{ result?.taskName || readiness?.taskName || taskInfo?.name || '最终结果确认' }}</div>
        <div class="head-meta">
          <el-tag size="small" :type="confirmed ? 'success' : 'warning'">{{ confirmed ? '已确认，只读' : '待最终确认' }}</el-tag>
          <span>文书：{{ documentTitle }}</span>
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
          <span v-if="result?.guideVersion">指南：{{ result.guideVersion }}</span>
          <span v-if="unifiedSourceName" class="unified-source">统一切分来源：{{ unifiedSourceName }}</span>
          <span v-else-if="unifiedCutReady" class="unified-source">统一切分：已确认</span>
        </div>
      </div>
      <div class="head-stats">
        <span class="stat-chip">要素 <b>{{ result?.elementCount ?? 0 }}</b></span>
        <span class="stat-chip">关系 <b>{{ result?.relationCount ?? 0 }}</b></span>
        <span class="stat-chip">图示节点 <b>{{ result?.diagramNodeCount ?? 0 }}</b></span>
        <span class="stat-chip">图示关系 <b>{{ result?.diagramRelationCount ?? 0 }}</b></span>
      </div>
    </div>

    <div class="final-layout">
      <EditableDocumentPanel
        v-if="editMode"
        ref="editDocPanelRef"
        :text="result?.documentText || ''"
        :title="documentTitle"
        :case-no="result?.caseNo || ''"
        :document-id="documentId"
        :segments="editSegments"
        :active-id="selectedSegmentId"
        :checked-ids="mergeCheckedIds"
        @select="onSelectEditSegment"
        @confirm-cut="onPaperCut"
      />
      <SourceDocumentPanel
        v-else
        :text="result?.documentText || ''"
        :title="documentTitle"
        :case-no="result?.caseNo || ''"
        :document-id="documentId"
        subtitle="裁判理由原文"
        :highlights="highlights"
        :active-id="selectedSegmentId"
      />

      <div class="final-main">
        <el-alert
          v-if="confirmed"
          type="success"
          :closable="false"
          show-icon
          :title="`最终版本已确认${result?.confirmedBy ? ' · ' + result.confirmedBy : ''}${result?.confirmedAt ? ' · ' + fmtDateTime(result.confirmedAt) : ''}`"
          class="mb"
        />
        <el-alert
          v-if="editMode"
          type="warning"
          :closable="false"
          show-icon
          title="修改模式：左侧原文可拖选切分或点击段落；在「切分」「要素」「关系」「论证图示」中调整，提交后直接成为最终版本"
          class="mb"
        />
        <el-alert
          v-else-if="pendingFinalConfirm && !confirmed && !isFinalReviewer"
          type="info"
          :closable="false"
          show-icon
          title="当前为只读查看，仅最终确认仲裁员可修改、退回或确认最终版本"
          class="mb"
        />
        <el-alert
          v-if="editMode && editValidationError"
          :type="editGapCount > 0 ? 'warning' : 'error'"
          :closable="false"
          show-icon
          :title="editValidationError"
          class="mb"
        />
        <el-tabs v-model="activeTab" class="result-tabs">
          <el-tab-pane v-if="editMode" label="切分" name="cut">
            <div class="cut-toolbar">
              <el-button size="small" type="primary" plain @click="onAutoSentenceSplit">按句号/分号切分</el-button>
              <el-button size="small" :disabled="mergeCheckedIds.length < 2" @click="onMergeSelected">合并选中</el-button>
              <span class="cut-count">
                共 {{ editSegments.length }} 段
                <span v-if="editGapCount > 0" class="cut-gap-inline"> · 尚有 {{ editGapCount }} 处原文未切分</span>
              </span>
            </div>
            <div class="tab-tip cut-tip">
              在左侧原文拖选文字后点击「确认切分」：仅选区成为独立段落，选区前后的原文保持未切分，不会自动列为要素；点击段落可选中并同步右侧；勾选左侧圆点选择相邻连续段落后点击「合并选中」。提交前需补齐全部未切分原文。
            </div>
            <div v-if="!editSegments.length" class="cut-empty">
              <div class="cut-empty-title">尚未切分</div>
              <div class="cut-empty-sub">在左侧原文中拖选文字后点击「确认切分」，或点击上方「按句号/分号切分」。</div>
            </div>
            <div v-else class="seg-list cut-list">
              <div
                v-for="seg in editSegments"
                :key="seg.id"
                class="cut-row"
                :class="{ active: selectedSegmentId === seg.id, checked: mergeCheckedIds.includes(seg.id) }"
                :data-edit-seg="seg.id"
                @click="onSelectEditSegment(seg.id)"
              >
                <button
                  type="button"
                  class="merge-dot"
                  :class="{ checked: mergeCheckedIds.includes(seg.id) }"
                  title="勾选相邻连续段落可合并"
                  @click.stop="toggleMergeChecked(seg.id)"
                ><span v-if="mergeCheckedIds.includes(seg.id)">✓</span></button>
                <span class="seg-id">{{ seg.id }}</span>
                <div class="cut-body">
                  <div class="seg-text">{{ seg.text }}</div>
                  <div class="cut-sub">
                    <el-tag v-if="hasUncutSentence(seg.text)" size="small" type="warning">句号/分号后未拆</el-tag>
                    <span class="count">{{ seg.text.length }} 字</span>
                  </div>
                </div>
                <el-input
                  v-model="seg.reason"
                  size="small"
                  class="cut-reason-input"
                  maxlength="500"
                  placeholder="理由（可空）"
                  @click.stop
                />
              </div>
            </div>
          </el-tab-pane>

          <el-tab-pane v-if="editMode" label="要素" name="elements">
            <div class="tab-tip">
              先选择要素基础类型；一般规范、个别规范等可继续选择子类型（支持自定义文本）。命题状态随类型自动判断，也可手动调整。
            </div>
            <div v-if="!editSegments.length" class="cut-empty">
              <div class="cut-empty-title">暂无要素</div>
              <div class="cut-empty-sub">请先在「切分」页完成段落切分。</div>
            </div>
            <div v-else class="seg-list elem-list">
              <div
                v-for="seg in editSegments"
                :key="seg.id"
                class="elem-row edit-elem-row"
                :class="{ active: selectedSegmentId === seg.id }"
                :data-edit-seg="seg.id"
                @click="onSelectEditSegment(seg.id)"
              >
                <div class="elem-main">
                  <span class="seg-id">{{ seg.id }}</span>
                  <span class="seg-text">{{ seg.text }}</span>
                  <div class="elem-type-controls" @click.stop>
                    <el-select
                      :model-value="baseTypeOf(seg)"
                      placeholder="基础类型"
                      size="small"
                      class="elem-type-select"
                      @change="(v) => onEditBaseTypeChange(seg, v)"
                    >
                      <el-option-group label="非命题要素">
                        <el-option v-for="t in nonPropOptions" :key="t.code" :label="t.code + ' ' + t.name" :value="t.code" />
                      </el-option-group>
                      <el-option-group label="命题要素">
                        <el-option v-for="t in basePropOptions" :key="t.code" :label="t.code + ' ' + t.name" :value="t.code" />
                      </el-option-group>
                    </el-select>
                    <el-select
                      :model-value="segmentSubtypeOf(seg)"
                      placeholder="子类型（可选）"
                      size="small"
                      class="elem-subtype-select"
                      clearable
                      filterable
                      allow-create
                      default-first-option
                      @change="(v) => onEditSubtypeChange(seg, v)"
                    >
                      <el-option v-for="st in subtypeOptionsForSegment(seg)" :key="st.value" :label="st.label" :value="st.value" />
                    </el-select>
                  </div>
                </div>
                <div class="elem-controls" @click.stop>
                  <label class="elem-prop">
                    <el-switch v-model="seg.proposition" size="small" />
                    <span>命题</span>
                  </label>
                  <el-input
                    v-model="seg.reason"
                    size="small"
                    class="elem-reason-input"
                    maxlength="500"
                    placeholder="理由（可空）"
                  />
                  <el-input
                    v-model="seg.difficultQuestion"
                    size="small"
                    class="elem-difficult-input"
                    maxlength="500"
                    placeholder="疑难问题（可空）"
                  />
                </div>
              </div>
            </div>
          </el-tab-pane>

          <el-tab-pane v-if="!editMode" label="切分与要素" name="segments">
            <el-empty v-if="!segments.length" description="暂无切分与要素结果" :image-size="56" />
            <div v-else class="segment-list">
              <div
                v-for="seg in segments"
                :key="seg.id + '-' + (seg.elementId || '')"
                class="segment-card"
                :class="{ active: seg.id === selectedSegmentId }"
                @click="toggleSegmentSelection(seg.id)"
              >
                <div class="segment-head">
                  <span class="segment-id">{{ seg.id }}</span>
                  <el-tag v-if="seg.type" size="small" effect="plain">{{ seg.type }}</el-tag>
                  <el-tag v-if="seg.subtype" size="small" type="info" effect="plain">{{ seg.subtype }}</el-tag>
                  <el-tag v-if="seg.proposition" size="small" type="success" effect="plain">命题</el-tag>
                </div>
                <div class="segment-text">{{ seg.text || '（空段落）' }}</div>
                <div v-if="seg.reason" class="segment-extra">理由：{{ seg.reason }}</div>
                <div v-if="seg.difficultQuestion" class="segment-extra">疑难：{{ seg.difficultQuestion }}</div>
              </div>
            </div>
          </el-tab-pane>

          <el-tab-pane label="关系" name="relations">
            <template v-if="editMode">
              <div class="edit-toolbar">
                <el-button type="primary" size="small" @click="onAddRelation">添加关系</el-button>
                <span class="hint-text">成员可引用全部当前要素或已有关系（不能引用自身），至少选择 2 个。</span>
              </div>
              <el-empty v-if="!editRelations.length" description="暂无关系，可点击「添加关系」创建" :image-size="56" />
              <div v-else class="relation-list">
                <div v-for="rel in editRelations" :key="rel.id" class="relation-card edit-relation-card">
                  <div class="edit-relation-head">
                    <span class="relation-id">{{ rel.id }}</span>
                    <el-select v-model="rel.type" size="small" class="rel-type-select" @change="onRelationChange(rel)">
                      <el-option v-for="opt in relationTypeChoices" :key="opt.code" :label="`${opt.code} · ${opt.name}`" :value="opt.code" />
                    </el-select>
                    <el-button type="danger" size="small" plain @click="onDeleteRelation(rel)">删除</el-button>
                  </div>
                  <div class="edit-relation-body">
                    <label class="edit-label">成员（至少 2 个）</label>
                    <el-select
                      v-model="rel.members"
                      multiple
                      filterable
                      size="small"
                      class="rel-members-select"
                      placeholder="选择要素或关系"
                      @change="onRelationChange(rel)"
                    >
                      <el-option
                        v-for="opt in (relationMemberOptionsMap[rel.id] || [])"
                        :key="opt.value"
                        :label="opt.label"
                        :value="opt.value"
                      />
                    </el-select>
                    <div class="edit-formal" :class="{ invalid: (rel.members || []).length < 2 }">
                      {{ rel.formal || formatRelationFormal(rel.type, rel.members) }}
                      <span v-if="(rel.members || []).length < 2" class="invalid-hint">至少需要 2 个成员</span>
                    </div>
                  </div>
                </div>
              </div>
            </template>
            <template v-else>
              <el-empty v-if="!relationViews.length" description="暂无关系结果" :image-size="56" />
              <div v-else class="relation-list">
                <div v-for="rel in relationViews" :key="rel.id || rel.relationNo" class="relation-card">
                  <span class="relation-id">{{ rel.id || rel.relationNo }}</span>
                  <RelationExpression
                    :relation="rel"
                    :relations="relationViews"
                    :segments="segments"
                    :word="rel.name"
                    :names="relationNames"
                    :type-names="segmentTypeNames"
                    :active-id="selectedSegmentId"
                    @pick="toggleSegmentSelection"
                  />
                </div>
              </div>
            </template>
          </el-tab-pane>

          <el-tab-pane label="论证图示" name="diagram">
            <template v-if="editMode">
              <ArgumentDiagram
                :diagrams="editDiagram"
                :segments="editSegments"
                :rules="guideContent.diagramRules"
                :readonly="false"
                @change="onEditDiagramChange"
              />
            </template>
            <template v-else>
              <ArgumentDiagram
                v-if="diagram.length"
                :diagrams="diagram"
                :segments="segments"
                :rules="guideContent.diagramRules"
                readonly
              />
              <el-empty v-else description="暂无论证图示" :image-size="56" />
            </template>
          </el-tab-pane>

          <el-tab-pane label="裁定与疑难" name="records">
            <div class="record-section">
              <div class="section-title">裁定记录（{{ decisionRecords.length }}）</div>
              <el-empty v-if="!decisionRecords.length" description="暂无裁定记录" :image-size="44" />
              <div v-for="item in decisionRecords" :key="item.roundKey + '-' + item.conflictId" class="record-card">
                <div class="record-head">
                  <span class="record-label">
                    {{ item.roundKey === 'CUTTING' ? '切分轮' : '标注轮' }} · [{{ item.start }}, {{ item.end }})
                  </span>
                  <el-tag size="small" type="success">{{ item.selectedValue || '已裁定' }}</el-tag>
                </div>
                <div v-if="item.text" class="record-quote">{{ item.text }}</div>
                <div class="record-text">
                  <b>裁定结果：</b>{{ item.selectedValue || '—' }}
                  <span v-if="item.method">（{{ item.method }}）</span>
                </div>
                <div v-if="item.reason" class="record-text"><b>理由：</b>{{ item.reason }}</div>
                <div class="record-meta-line">
                  {{ item.decidedByName || item.decidedBy || '' }} {{ fmtDateTime(item.decidedAt) || '' }}
                </div>
              </div>
            </div>
            <div class="record-section">
              <div class="section-title">专家问题（{{ expertQuestions.length }}）</div>
              <el-empty v-if="!expertQuestions.length" description="暂无专家问题" :image-size="44" />
              <div v-for="q in expertQuestions" :key="q.questionId || q.id" class="record-card">
                <div class="record-head">
                  <span class="record-label">{{ q.conflictLabel || q.conflictId || '问题' }}</span>
                  <el-tag size="small" :type="q.status === 'PENDING' ? 'warning' : 'success'">
                    {{ q.status === 'PENDING' ? '待回复' : '已回复' }}
                  </el-tag>
                </div>
                <div class="record-text">{{ q.content || '—' }}</div>
                <div v-if="q.replyContent" class="record-reply"><b>专家回复：</b>{{ q.replyContent }}</div>
              </div>
            </div>
            <div class="record-section">
              <div class="section-title">疑难问题（{{ difficultQuestions.length }}）</div>
              <el-empty v-if="!difficultQuestions.length" description="暂无疑难问题记录" :image-size="44" />
              <div v-for="item in difficultQuestions" :key="item.questionId" class="record-card">
                <div class="record-head">
                  <span class="record-label">{{ item.documentTitle || item.documentId || '文书' }}</span>
                  <span class="record-meta">{{ item.createdByName || '' }} {{ fmtDateTime(item.createdAt) || '' }}</span>
                </div>
                <div class="record-quote">{{ item.sourceText || '—' }}</div>
                <div class="record-text"><b>问题描述：</b>{{ item.description || '—' }}</div>
                <div class="record-text"><b>处理方法：</b>{{ item.handlingMethod || '—' }}</div>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>
    </div>

    <div class="final-footer">
      <div class="footer-inner">
        <template v-if="editMode">
          <el-button :disabled="submittingFinal" @click="onCancelEdit">取消修改</el-button>
          <el-button
            type="primary"
            :disabled="!canSubmitEdit"
            :loading="submittingFinal"
            @click="onSubmitFinal"
          >提交最终版本</el-button>
        </template>
        <template v-else-if="canFinalEdit">
          <el-button :disabled="!result || loading" @click="onEnterEdit">修改内容</el-button>
          <el-button type="danger" plain :disabled="!result || loading" @click="openReturnDialog">退回重新裁定</el-button>
          <el-button
            type="primary"
            :disabled="!result || confirming"
            :loading="confirming"
            @click="onConfirm"
          >确认最终版本</el-button>
        </template>
        <el-button v-else-if="confirmed" type="primary" disabled>已确认，只读</el-button>
      </div>
    </div>

    <el-dialog
      v-model="returnDialogVisible"
      title="退回重新裁定"
      width="480px"
      :close-on-click-modal="!returning"
      :close-on-press-escape="!returning"
    >
      <div class="return-form">
        <div class="return-field">
          <label class="edit-label">退回轮次</label>
          <el-radio-group v-model="returnTargetRound" :disabled="returning">
            <el-radio value="CUTTING">切分轮</el-radio>
            <el-radio value="STRUCTURED">标注轮</el-radio>
          </el-radio-group>
          <div class="hint-text">退回给对应轮次仲裁员重新裁定，必须填写理由</div>
        </div>
        <div class="return-field">
          <label class="edit-label">退回原因</label>
          <el-input
            v-model="returnReason"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            :disabled="returning"
            placeholder="请填写退回原因（必填）"
          />
        </div>
      </div>
      <template #footer>
        <el-button :disabled="returning" @click="returnDialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="returning" @click="onSubmitReturn">确认退回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.picker-head { align-items: flex-start; }
.picker-sub { color: var(--faint); font-size: 12px; margin-top: 4px; font-weight: 400; }
.picker-tabs { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.picker-tab { display: inline-flex; align-items: center; gap: 6px; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 8px; padding: 6px 12px; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.picker-tab:hover { color: var(--ink); border-color: var(--line-strong); }
.picker-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.picker-tab-count { display: inline-flex; align-items: center; justify-content: center; min-width: 20px; height: 18px; padding: 0 5px; border-radius: 9px; background: rgba(0, 0, 0, .07); font-size: 11px; font-weight: 600; }
.picker-tab.active .picker-tab-count { background: rgba(255, 255, 255, .2); }
.history-toggle { display: flex; align-items: center; gap: 8px; margin: 14px 0 8px; color: var(--muted); font-size: 13px; }
.history-toggle-btn { padding: 0; height: auto; }
.title { font-weight: 600; }
.mb { margin-bottom: 12px; }
/* 最终确认详情页：撑满 .main 内容区高度，内容独立滚动，底部操作栏始终停靠在可视区底部 */
.final-page {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 26px 30px 0;
  box-sizing: border-box;
  overflow: hidden;
}
.final-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 0 4px 16px 0;
}
.final-scroll .final-head,
.final-scroll .final-layout { box-sizing: border-box; }
:global(.main:has(.final-page)) {
  overflow: hidden;
  padding: 0;
}
.final-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 12px 16px; margin-bottom: 12px; }
.head-main { min-width: 0; }
.final-title { font-family: var(--font-display); font-size: 18px; font-weight: 700; color: var(--ink); }
.head-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; color: var(--faint); font-size: 12px; margin-top: 6px; }
.unified-source { color: var(--muted); }
.head-stats { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.stat-chip { font-size: 12px; color: var(--muted); background: #faf8f3; border: 1px solid var(--line); border-radius: 6px; padding: 4px 8px; }
.stat-chip b { color: var(--ink); font-size: 14px; }
.final-layout { display: flex; gap: 12px; align-items: flex-start; min-width: 0; }
.final-layout :deep(.source-shell) { position: sticky; top: 8px; height: calc(100vh - 292px); min-height: 460px; }
.final-main { flex: 1; min-width: 0; background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 6px 14px 12px; }
.segment-list { display: flex; flex-direction: column; gap: 8px; }
.segment-card { border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; cursor: pointer; transition: border-color .15s ease, background .15s ease; background: #fff; }
.segment-card:hover { border-color: var(--line-strong); background: #fdfbf7; }
.segment-card.active { border-color: var(--accent); background: #faf5ea; }
.segment-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 6px; }
.segment-id { font-weight: 700; color: var(--ink); }
.segment-text { font-size: 13.5px; line-height: 1.8; color: var(--ink); white-space: pre-wrap; word-break: break-word; }
.segment-extra { margin-top: 4px; font-size: 12px; line-height: 1.65; color: var(--faint); white-space: pre-wrap; word-break: break-word; }
.record-meta-line { margin-top: 4px; font-size: 12px; color: var(--faint); }
.relation-list { display: flex; flex-direction: column; gap: 8px; }
.relation-card { display: flex; align-items: center; gap: 10px; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; min-width: 0; }
.relation-id { flex: none; font-size: 12px; color: var(--faint); font-family: Consolas, Monaco, monospace; }
.record-section { margin-bottom: 18px; }
.section-title { font-weight: 600; color: var(--ink-2); margin-bottom: 8px; }
.record-card { border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; margin-bottom: 8px; background: #fdfbf7; }
.record-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 6px; }
.record-label { font-weight: 600; color: var(--ink); }
.record-meta { font-size: 12px; color: var(--faint); }
.record-quote { border-left: 3px solid #c9a46b; background: #f7f0e2; border-radius: 4px; padding: 6px 8px; margin-bottom: 6px; font-size: 12.5px; line-height: 1.7; white-space: pre-wrap; word-break: break-word; }
.record-text { font-size: 13px; line-height: 1.7; color: var(--ink-2); white-space: pre-wrap; word-break: break-word; }
.record-reply { margin-top: 6px; padding: 6px 8px; background: #f4f9f1; border-radius: 5px; font-size: 13px; line-height: 1.7; white-space: pre-wrap; word-break: break-word; }
.edit-card { cursor: default; }
.edit-card:hover { background: #fff; border-color: var(--line); }
.edit-seg-head { justify-content: space-between; }
.edit-seg-actions { display: inline-flex; align-items: center; gap: 6px; }
.edit-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 10px; }
.edit-grid-two { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.edit-field { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.edit-field-inline { flex-direction: row; align-items: center; gap: 8px; }
.edit-field :deep(.el-select), .edit-field :deep(.el-input) { width: 100%; }
.edit-label { font-size: 12px; color: var(--muted); font-weight: 600; }
.hint-text { font-size: 12px; color: var(--faint); line-height: 1.6; }
.edit-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 10px; }
.edit-relation-card { flex-direction: column; align-items: stretch; gap: 8px; }
.edit-relation-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.edit-relation-body { display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.rel-type-select { width: 180px; }
.rel-members-select { width: 100%; }
.edit-formal { font-size: 12px; color: var(--muted); font-family: Consolas, Monaco, monospace; word-break: break-word; }
.edit-formal.invalid { color: #c45656; }
.invalid-hint { margin-left: 8px; font-family: inherit; }
.return-form { display: flex; flex-direction: column; gap: 14px; }
.return-field { display: flex; flex-direction: column; gap: 6px; }
@media (max-width: 640px) {
  .edit-grid, .edit-grid-two { grid-template-columns: 1fr; }
}
.cut-toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.cut-toolbar .el-button + .el-button { margin-left: 0; }
.cut-count { margin-left: auto; color: var(--faint); font-size: 12px; }
.cut-gap-inline { color: #c9842a; font-weight: 600; }
.tab-tip { color: var(--faint); font-size: 12px; margin: 8px 0; line-height: 1.65; }
.cut-empty { padding: 18px 12px; border: 1px dashed var(--line-strong); border-radius: 8px; background: #faf8f3; }
.cut-empty-title { font-weight: 600; color: var(--ink); font-size: 13px; margin-bottom: 4px; }
.cut-empty-sub { color: var(--muted); font-size: 12px; line-height: 1.65; }
.cut-list, .elem-list { display: flex; flex-direction: column; max-height: min(560px, 58vh); min-height: 160px; overflow: auto; overscroll-behavior: contain; padding-right: 2px; }
.cut-row { display: flex; align-items: flex-start; gap: 8px; padding: 8px 6px; border-bottom: 1px solid #f0f0f0; border-radius: 6px; cursor: pointer; }
.cut-row:hover { background: #fdfbf7; }
.cut-row.checked { background: #f3ede2; }
.cut-row.active { background: #f7ead6; box-shadow: inset 3px 0 0 var(--accent); }
.merge-dot { width: 18px; height: 18px; border-radius: 50%; border: 1.5px solid #b9b2a6; background: #fff; padding: 0; line-height: 14px; font-size: 11px; color: #fff; cursor: pointer; flex: none; margin-top: 3px; }
.merge-dot.checked { background: var(--accent); border-color: var(--accent); }
.cut-body { flex: 1; min-width: 0; }
.cut-sub { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-top: 4px; }
.cut-reason-input { width: 180px; flex: none; }
.seg-id { font-weight: 700; color: var(--ink); min-width: 32px; flex: none; }
.seg-text { font-size: 13px; line-height: 1.65; color: var(--ink); word-break: break-word; white-space: pre-wrap; }
.count { color: #b6afa4; font-size: 12px; white-space: nowrap; }
.elem-row { display: flex; flex-direction: column; align-items: stretch; gap: 8px; padding: 9px 8px; border-bottom: 1px solid #f0f0f0; border-radius: 8px; cursor: pointer; }
.elem-row:hover { background: #fdfbf7; }
.elem-row.active { background: #f7ead6; box-shadow: inset 3px 0 0 var(--accent); }
.elem-main { display: flex; align-items: flex-start; gap: 8px; min-width: 0; }
.elem-main .seg-text { flex: 1; min-width: 0; }
.elem-type-controls { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; justify-content: flex-end; flex: none; }
.elem-type-select { width: 132px; }
.elem-subtype-select { width: 148px; }
.elem-controls { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding-left: 40px; }
.elem-prop { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: var(--muted); white-space: nowrap; }
.elem-reason-input, .elem-difficult-input { flex: 1 1 160px; min-width: 120px; }

/* 底部操作栏：作为 .final-page 的 flex 兄弟节点固定停靠在可视区底部，完全不透明并遮挡内容区 */
.final-footer {
  flex: none;
  position: relative;
  z-index: 6;
  margin: 0 -30px;
  padding: 12px 30px 14px;
  background: var(--paper);
  border-top: 1px solid var(--line);
  box-shadow: none;
}
.footer-inner {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 10px 180px 10px 14px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  box-shadow: none;
}
@media (max-width: 1200px) {
  .final-page { padding: 20px 18px 0; }
  .final-footer { margin: 0 -18px; padding: 12px 18px 14px; }
}
@media (max-width: 1150px) {
  .final-layout { flex-direction: column; }
  .final-layout :deep(.source-shell) { --source-expanded: 100%; width: 100%; position: relative; top: auto; height: 380px; min-height: 260px; }
  .final-main { width: 100%; box-sizing: border-box; }
}
@media (max-width: 640px) {
  .final-page { padding: 14px 12px 0; }
  .final-footer { margin: 0 -12px; padding: 10px 12px 0; }
  .final-head { padding: 10px 12px; }
  /* 窄屏改为底部预留安全区，让按钮在悬浮按钮上方换行排列，避免横向溢出 */
  .footer-inner { justify-content: flex-start; padding: 8px 10px 82px; }
  .cut-row { flex-wrap: wrap; }
  .cut-reason-input { width: 100%; margin-left: 26px; }
  .elem-controls { padding-left: 0; }
}
</style>
