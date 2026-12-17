<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adjudicationApi, annotationApi, collabApi, taskApi } from '@/api'
import { normalizeGuideContent } from '@/utils/guide'
import { fmtDateTime } from '@/utils/format'
import { resolveUnifiedCutSourceName } from '@/utils/unifiedCutPresentation'
import { TASK_STATUS, TASK_STATUS_TAG } from '@/utils/dict'
import { fetchAllMyTasks } from '@/utils/tasks'
import {
  RELATION_TYPE_OPTIONS,
  buildFinalContent,
  createFinalEditState,
  createRelation,
  formatRelationFormal,
  matchesFinalReviewer,
  mergeSegment,
  mergeSegmentIdMap,
  remapDiagramIds,
  removeRelation,
  splitSegment,
  splitSegmentIdMap,
  relationMemberOptions,
  validateFinalEditContent
} from '@/utils/finalEdit'
import { useAiStore } from '@/store/ai'
import { useAuthStore } from '@/store/auth'
import SourceDocumentPanel from '@/components/SourceDocumentPanel.vue'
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

const segmentTypeOptions = computed(() => [...(guideContent.value?.nonProps || []), ...(guideContent.value?.props || [])]
  .filter((item) => item?.code)
  .map((item) => ({
    value: String(item.code),
    label: `${item.code} · ${item.name || item.code}`
  })))
const relationTypeChoices = computed(() => {
  const names = Object.fromEntries((guideContent.value?.relations || [])
    .map((item) => [String(item.code || '').toUpperCase(), item.name]))
  return RELATION_TYPE_OPTIONS.map((item) => ({ ...item, name: names[item.code] || item.name }))
})
const relationMemberOptionsMap = computed(() => Object.fromEntries(
  editRelations.value.map((rel) => [rel.id, relationMemberOptions(editSegments.value, editRelations.value, rel.id)])
))
const editDocumentText = computed(() => String(result.value?.documentText || ''))
const editValidationError = computed(() => {
  if (!editMode.value) return ''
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
}

function goPicker() {
  router.push({ path: '/arbiter/final' })
}

function goBackDecide() {
  if (!taskId.value) {
    goPicker()
    return
  }
  router.push({
    path: '/arbiter/decide',
    query: {
      taskId: taskId.value,
      ...(documentId.value ? { documentId: documentId.value } : {}),
      round: 'STRUCTURED'
    }
  })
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
}

async function onSplitSegment(seg, index) {
  if (!editMode.value) return
  const text = String(seg?.text ?? '')
  if (text.length < 2) {
    ElMessage.warning('当前要素文本过短，无法拆分')
    return
  }
  let inputValue = ''
  try {
    const res = await ElMessageBox.prompt(`请输入拆分位置（第 1 ~ ${text.length - 1} 个字符之后）`, `拆分 ${seg.id}`, {
      confirmButtonText: '拆分',
      cancelButtonText: '取消',
      inputValidator: (value) => {
        const raw = String(value ?? '').trim()
        if (!/^\d+$/.test(raw)) return `请输入 1 到 ${text.length - 1} 之间的整数`
        const pos = Number(raw)
        if (!Number.isInteger(pos) || pos < 1 || pos >= text.length) {
          return `请输入 1 到 ${text.length - 1} 之间的整数`
        }
        return true
      }
    })
    inputValue = res.value
  } catch (e) {
    return
  }
  const pos = Number(String(inputValue).trim())
  try {
    const idMap = splitSegmentIdMap(editSegments.value, index)
    const { segments: nextSegments, relations: nextRelations } = splitSegment(editSegments.value, editRelations.value, index, pos)
    editDiagram.value = remapDiagramIds(editDiagram.value, idMap)
    editSegments.value = nextSegments
    editRelations.value = nextRelations
    selectedSegmentId.value = ''
    ElMessage.success('已拆分要素，请检查关系成员与图示节点')
  } catch (e) {
    ElMessage.warning(e?.message || '拆分失败')
  }
}

function onMergeNext(seg, index) {
  if (!editMode.value) return
  if (index >= editSegments.value.length - 1) return
  try {
    const idMap = mergeSegmentIdMap(editSegments.value, index)
    const { segments: nextSegments, relations: nextRelations } = mergeSegment(editSegments.value, editRelations.value, index)
    editDiagram.value = remapDiagramIds(editDiagram.value, idMap, { dedupeNodes: true })
    editSegments.value = nextSegments
    editRelations.value = nextRelations
    selectedSegmentId.value = ''
    ElMessage.success('已合并要素，请检查关系成员与图示节点')
  } catch (e) {
    ElMessage.warning(e?.message || '合并失败')
  }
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
        <el-button @click="goBackDecide">返回裁定结果</el-button>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading" class="final-page">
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
      <SourceDocumentPanel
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
          title="修改模式：可调整要素标注、关系与图示布局；提交后直接成为最终版本"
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
          type="error"
          :closable="false"
          show-icon
          :title="editValidationError"
          class="mb"
        />
        <el-tabs v-model="activeTab" class="result-tabs">
          <el-tab-pane label="切分与要素" name="segments">
            <template v-if="editMode">
              <el-empty v-if="!editSegments.length" description="暂无可编辑的要素" :image-size="56" />
              <div v-else class="segment-list">
                <div v-for="(seg, index) in editSegments" :key="seg.id + '-' + index" class="segment-card edit-card">
                  <div class="segment-head edit-seg-head">
                    <span class="segment-id">{{ seg.id }}</span>
                    <span class="edit-seg-actions">
                      <el-button size="small" :disabled="String(seg.text || '').length < 2" @click.stop="onSplitSegment(seg, index)">拆分</el-button>
                      <el-button size="small" :disabled="index >= editSegments.length - 1" @click.stop="onMergeNext(seg, index)">合并下段</el-button>
                    </span>
                  </div>
                  <div class="segment-text">{{ seg.text || '（空段落）' }}</div>
                  <div class="edit-grid">
                    <div class="edit-field">
                      <label class="edit-label">要素类型</label>
                      <el-select v-model="seg.type" size="small" placeholder="请选择要素类型" clearable filterable>
                        <el-option v-for="opt in segmentTypeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
                      </el-select>
                    </div>
                    <div class="edit-field">
                      <label class="edit-label">子类型</label>
                      <el-input v-model="seg.subtype" size="small" placeholder="可选" clearable />
                    </div>
                    <div class="edit-field edit-field-inline">
                      <label class="edit-label">命题</label>
                      <el-switch v-model="seg.proposition" />
                    </div>
                  </div>
                  <div class="edit-grid edit-grid-two">
                    <div class="edit-field">
                      <label class="edit-label">理由</label>
                      <el-input v-model="seg.reason" size="small" placeholder="理由（可选）" />
                    </div>
                    <div class="edit-field">
                      <label class="edit-label">疑难问题</label>
                      <el-input v-model="seg.difficultQuestion" size="small" placeholder="疑难问题（可选）" />
                    </div>
                  </div>
                </div>
              </div>
            </template>
            <template v-else>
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
            </template>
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

    <div class="final-footer">
      <div class="footer-inner">
        <el-button @click="goBackDecide">返回裁定结果</el-button>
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
.final-page { min-height: 100%; padding-bottom: 8px; }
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
.final-footer { position: sticky; bottom: 0; z-index: 5; margin-top: 12px; padding: 10px 0 2px; background: linear-gradient(180deg, rgba(247, 245, 239, 0), var(--paper) 30%); }
/* 右侧预留固定 AI 悬浮按钮（约 147px，right:22px）的安全区，避免操作按钮被遮挡 */
.footer-inner { display: flex; justify-content: flex-end; align-items: center; gap: 10px; flex-wrap: wrap; padding: 10px 180px 10px 14px; background: #fff; border: 1px solid var(--line); border-radius: 10px; box-shadow: 0 -4px 16px rgba(45, 36, 22, .06); }
@media (max-width: 1150px) {
  .final-layout { flex-direction: column; }
  .final-layout :deep(.source-shell) { --source-expanded: 100%; width: 100%; position: relative; height: 320px; min-height: 240px; }
  .final-main { width: 100%; box-sizing: border-box; }
}
@media (max-width: 640px) {
  .final-head { padding: 10px 12px; }
  /* 窄屏改为底部预留安全区，让按钮在悬浮按钮上方换行排列，避免横向溢出 */
  .footer-inner { justify-content: flex-start; padding: 8px 10px 82px; }
}
</style>
