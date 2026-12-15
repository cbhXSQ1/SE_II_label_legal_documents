<script setup>
import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { documentApi, annotationApi, taskApi, adjudicationApi, aiApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { useAiStore } from '@/store/ai'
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
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import GuideDiagramRulesPanel from '@/components/GuideDiagramRulesPanel.vue'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'

const auth = useAuthStore()
const ai = useAiStore()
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
const guideChecked = ref(false)
const guideContent = ref(normalizeGuideContent(null))
const nonPropOptions = computed(() => guideContent.value.nonProps)
const propOptions = computed(() => basePropTypes(guideContent.value))
const relationOptions = computed(() => guideContent.value.relations)
const diagramRules = computed(() => guideContent.value.diagramRules)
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
const readOnly = computed(() => (submitted.value && taskInfo.value?.status !== 'REOPENED')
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
const isReopened = computed(() => taskInfo.value?.status === 'REOPENED')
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
  && (allows('保存草稿') || (isReopened.value && allows(reopenAction))))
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
const showPickerHistory = ref(false)
// 选择页只把“现在能标注”的任务放在主列表，历史/已提交流程折叠到只读区。
const pickerRows = computed(() => presentTasks(pickerTasks.value, { identity: 'ANNOTATOR' }))
const actionablePickerRows = computed(() => pickerRows.value.filter((row) => (
  ['PUBLISHED', 'CUTTING_CONFIRMED', 'REOPENED'].includes(row.status)
  && (row.status === 'REOPENED' || row.mySubmissionStatus !== MY_SUBMISSION.SUBMITTED)
)))
const historyPickerRows = computed(() => pickerRows.value.filter((row) => !actionablePickerRows.value.includes(row)))
const pickerKeyword = ref('')
const pickerPage = ref(1)
const PICKER_PAGE_SIZE = 10
const filteredPickerRows = computed(() => {
  const keyword = pickerKeyword.value.trim().toLowerCase()
  if (!keyword) return actionablePickerRows.value
  return actionablePickerRows.value.filter((row) => [row.name, row.documentText, row.currentRoundLabel, row.statusLabel]
    .filter(Boolean).join(' ').toLowerCase().includes(keyword))
})
const pagedPickerRows = computed(() => {
  const start = (pickerPage.value - 1) * PICKER_PAGE_SIZE
  return filteredPickerRows.value.slice(start, start + PICKER_PAGE_SIZE)
})
watch(pickerKeyword, () => { pickerPage.value = 1 })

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

async function load() {
  loadError.value = ''
  if (needPicker.value) {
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
      if (taskRes.status === 'WITHDRAWN') {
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
    if (taskRes.status === 'WITHDRAWN') {
      resetWorkbenchContent()
      failLoad('任务已撤回，无法继续标注')
      return
    }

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
    relations.value = asArray(content.relations)
    diagram.value = normalizeDiagramList(content.diagram)
    origDiagram.value = JSON.parse(JSON.stringify(diagram.value))
    submitted.value = !!annRes.submitted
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
      guideChecked.value = !!guideRes.confirmed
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
  load()
})
onUnmounted(() => {
  if (clock) clearInterval(clock)
  clock = null
  window.removeEventListener('beforeunload', onBeforeUnload)
  window.removeEventListener('keydown', onKeydown)
  ai.removeToolHandler('set_ai_cutting_column')
  ai.removeToolHandler('set_ai_structured_column')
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
// 空文书（尤其切分轮）没有段落时，按原文标点自动生成段落
function autoSegment() {
  if (!canEdit.value) return
  if (segments.value.length) {
    ElMessage.info('已有段落，可在「自由拆分」中按标点、光标位置或换行继续调整')
    return
  }
  const source = doc.value?.reasonText || doc.value?.content || ''
  const parts = splitSentences(source)
  if (parts.length === 0) {
    ElMessage.warning('原文为空或没有可切分的内容，无法自动生成初稿')
    return
  }
  const hadRelations = relations.value.length > 0 || diagram.value.length > 0
  segments.value = parts.map((text, index) => ({ id: 'P' + (index + 1), text, type: '' }))
  // pieces 与段落使用同一份文本，保证切分点与原文长度一致
  pieces.value = parts.map((text, index) => ({ id: 's' + (index + 1), text }))
  relations.value = []
  diagram.value = []
  selected.value = []
  ElMessage.success(hadRelations
    ? `已生成 ${parts.length} 个段落，原有关系与图示已清空`
    : `已生成 ${parts.length} 个段落，可继续自由拆分或合并`)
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
  rels.forEach((r) => r.members.forEach((m) => expand(m)))
  const props = [...propSet].sort((a, b) => pNum(a) - pNum(b))
  const typeOf = Object.fromEntries((segs || []).map((s) => [s.id, s.type || '']))
  const COLS = 3
  const nodes = props.map((p, i) => ({
    id: p,
    type: typeOf[p] || '',
    x: 130 + (i % COLS) * 250,
    y: 120 + Math.floor(i / COLS) * 170
  }))
  const posMap = Object.fromEntries(nodes.map((n) => [n.id, n]))
  const relNodes = []
  const edges = []
  rels.forEach((r, i) => {
    const members = r.members.map((m) => expand(m)[0]).filter((m) => posMap[m])
    if (members.length === 0) return
    const cx = members.reduce((s, m) => s + posMap[m].x, 0) / members.length
    const cy = members.reduce((s, m) => s + posMap[m].y, 0) / members.length
    const rid = r.id || ('R' + (i + 1))
    const kind = r.type === 'S' ? 'support' : r.type === 'A' ? 'attack' : 'plus'
    relNodes.push({ id: rid, kind, type: r.type, x: Math.round(cx), y: Math.round(cy) - 58 })
    members.forEach((m) => edges.push({ from: m, to: rid, type: r.type, arrow: false }))
    if (['S', 'A', 'M'].includes(r.type) && members.length >= 2) {
      edges.push({ from: rid, to: members[1], type: r.type, arrow: true })
    }
  })
  return [{ id: 'auto', title: '论证图示（自动布局）', nodes, relNodes, edges }]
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
const aiColumn = reactive({ segments: [], elements: [], relations: [] })
const aiRunning = ref(false)
const mergeSelected = ref([])
const aiSelectedCutIndexes = ref([])
let draggedAiCuts = null

const cutSourceText = computed(() => doc.value?.reasonText || doc.value?.content
  || pieces.value.map((p) => p.text || '').join(''))

function renumberParts() {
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

function replaceHumanWithAiCut(card) {
  const source = cutSourceText.value || ''
  const start = Number(card.start)
  const end = Number(card.end)
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return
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
  piecesToKeep.push({ start, end, reason: card.cutReason || '', ai: true })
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
  cards.forEach(replaceHumanWithAiCut)
  draggedAiCuts = null
  aiSelectedCutIndexes.value = []
}

function toggleAiCutSelect(index) {
  const set = new Set(aiSelectedCutIndexes.value)
  if (set.has(index)) set.delete(index); else set.add(index)
  aiSelectedCutIndexes.value = [...set]
}

function toggleMerge(id) {
  const set = new Set(mergeSelected.value)
  if (set.has(id)) set.delete(id); else set.add(id)
  mergeSelected.value = [...set]
}

function mergeSelectedParts() {
  const indexes = mergeSelected.value
    .map((id) => segments.value.findIndex((segment) => segment.id === id))
    .filter((index) => index >= 0)
    .sort((a, b) => a - b)
  if (indexes.length < 2) return
  if (indexes.some((value, i) => i > 0 && value !== indexes[i - 1] + 1)) {
    ElMessage.warning('只能合并相邻且连续选中的段落')
    return
  }
  const selected = indexes.map((index) => segments.value[index])
  const reasons = selected.map((segment) => String(segment.cutReason || '').trim()).filter(Boolean)
  const merged = {
    id: '',
    text: selected.map((segment) => segment.text).join(''),
    type: '',
    cutReason: reasons.join('\n')
  }
  segments.value.splice(indexes[0], indexes.length, merged)
  renumberParts()
  mergeSelected.value = []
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
    row.type = element.subtype || element.type || row.type
    row.reason = element.reason.trim()
    ElMessage.success('已把 AI 类型和理由填入人工栏')
  } catch (e) {
    // 不是 AI 卡片拖拽
  }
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
      aiColumn.relations = Array.isArray(parsed.relations) ? parsed.relations : []
    } else {
      aiColumn.segments = []
      aiColumn.elements = []
      aiColumn.relations = []
    }
  } catch (e) {
    // 没有 AI 工作区时保持空
  }
}

async function runAiCutting() {
  if (!canEdit.value || aiRunning.value) return
  aiRunning.value = true
  try {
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

async function runAiStructured() {
  if (!canEdit.value || aiRunning.value) return
  aiRunning.value = true
  try {
    await ai.send({
      action: 'STRUCTURED_ANNOTATE',
      pageContext: {
        documentText: cutSourceText.value,
        segments: segments.value.map((segment) => ({ id: segment.id, text: segment.text })),
        taskId: taskId.value,
        documentId: documentId.value
      }
    })
  } finally {
    aiRunning.value = false
  }
}

function installAiToolHandlers() {
  ai.registerToolHandler('set_ai_cutting_column', async (payload) => {
    aiColumn.segments = normalizeAiCuts(payload?.segments || [])
    await saveAiWorkspace()
    return { ok: true, count: aiColumn.segments.length }
  })
  ai.registerToolHandler('set_ai_structured_column', async (payload) => {
    aiColumn.elements = (payload?.elements || []).filter((item) => item && item.reason?.trim())
    aiColumn.relations = payload?.relations || []
    await saveAiWorkspace()
    return { ok: true, elements: aiColumn.elements.length, relations: aiColumn.relations.length }
  })
}

// —— 指南 ——
const guideVisible = ref(false)
function openGuide() {
  guideChecked.value = !!guideInfo.value.confirmed
  guideVisible.value = true
}
function guideBlocked() {
  ElMessage.warning('请先阅读并确认本任务指南，再保存或提交')
  openGuide()
}
async function onConfirmGuide() {
  if (!guideChecked.value) { ElMessage.warning('请先勾选“我已阅读并理解”'); return }
  try {
    await annotationApi.confirmGuide({ taskId: taskId.value, confirmed: true })
  } catch (e) {
    return
  }
  guideInfo.value = { ...guideInfo.value, confirmed: true }
  guideVisible.value = false
  ElMessage.success('已记录指南阅读确认')
}
</script>

<template>
  <!-- 未指定任务时：只列当前可标注任务，历史任务折叠为只读 -->
  <div v-if="needPicker" class="page-card" v-loading="pickerLoading">
    <div class="picker-head">
      <div>
        <div class="picker-title">待我标注</div>
        <div class="picker-sub">只显示现在可以进入的任务；已提交和已完成的任务在下方历史中查看。</div>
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
    <el-table :data="pagedPickerRows" :empty-text="pickerRows.length ? '当前没有待标注任务' : '没有分配给你的任务'">
      <el-table-column prop="name" label="任务名称" min-width="200" />
      <el-table-column prop="documentText" label="文书" min-width="160" show-overflow-tooltip />
      <el-table-column prop="currentRoundLabel" label="当前轮次" width="110" />
      <el-table-column label="截止时间" width="170">
        <template #default="{ row }">
          <div>{{ row.deadline || '—' }}</div>
          <div v-if="row.showCountdown && row.deadline" class="due-extra" :class="{ overdue: row.overdue }">{{ row.remainingText }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="enterTask(row.raw)">
            {{ row.nextStep?.actionLabel || '进入标注' }}
          </el-button>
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

    <div v-if="historyPickerRows.length" class="history-toggle">
      <el-switch v-model="showPickerHistory" size="small" />
      <span>显示历史与只读任务（{{ historyPickerRows.length }}）</span>
    </div>
    <el-table v-if="showPickerHistory" :data="historyPickerRows" empty-text="暂无历史任务">
      <el-table-column prop="name" label="任务名称" min-width="200" />
      <el-table-column prop="documentText" label="文书" min-width="160" show-overflow-tooltip />
      <el-table-column prop="currentRoundLabel" label="轮次" width="110" />
      <el-table-column label="我的提交" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="row.mySubmissionTag">{{ row.mySubmissionLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag size="small" :type="row.statusTag">{{ row.statusLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button size="small" @click="router.push({ path: '/task/progress', query: { taskId: row.id } })">查看进度</el-button>
        </template>
      </el-table-column>
    </el-table>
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
        <el-button :disabled="!canSaveDraft || savingDraft" :loading="savingDraft" @click="saveDraft">保存草稿</el-button>
        <el-button type="primary" :disabled="readOnly || !canSubmit || submitting" :loading="submitting" @click="submit()">{{ submitButtonText }}</el-button>
      </div>
    </div>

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

    <div class="two-col">
      <!-- 左：原文 -->
      <div class="col left">
        <el-collapse v-model="activeCollapse">
          <el-collapse-item title="裁判理由原文" name="origin">
            <div class="reason-text scroll">{{ doc?.reasonText }}</div>
          </el-collapse-item>
        </el-collapse>
      </div>

      <!-- 中：标注操作 -->
      <div class="col mid">
        <el-tabs v-model="activeTab">
          <!-- 切分：无切分流程（DIRECT_STRUCTURED）不显示该步骤 -->
          <el-tab-pane v-if="cuttingRequired && effectiveRound === 'CUTTING'" label="切分" name="cut">
            <div class="tab-tip">每句句号/分号后必须有切分点。选中段落可「自由拆分」：把光标放到任意位置、按所有标点或按换行拆成多段；也可「按句号/分号补齐」。</div>
            <div v-if="!segments.length" class="empty-cut">
              <div>当前文书还没有段落。可先生成初稿，再继续自由拆分或合并。</div>
              <el-button v-if="canEdit" type="primary" size="small" @click="autoSegment">按句号/分号生成初稿</el-button>
            </div>
            <div class="ai-two-column"><div class="ai-human-column"><div class="seg-list scroll" style="max-height: 60vh;" @dragover.prevent @drop="onDropAiCuts">
              <div v-for="s in segments" :key="s.id" class="cut-row"
                   :class="{ selected: selected.includes(s.id) }" @click="toggleSelect(s.id)">
                <button type="button" class="merge-dot" :class="{ checked: mergeSelected.includes(s.id) }" @click.stop="toggleMerge(s.id)"><span v-if="mergeSelected.includes(s.id)">✓</span></button>
                <span class="seg-id">{{ s.id }}</span>
                <span class="seg-text">{{ s.text }}</span>
                <el-tag v-if="hasUncutSentence(s.text)" size="small" type="warning">句号/分号后未拆</el-tag>
                <span class="count">{{ s.text.length }} 字</span>
                <el-input v-model="s.cutReason" size="small" placeholder="切分理由（可空）" style="width: 190px;" :disabled="!canEdit" @click.stop />
              </div>
            </div>
            <div class="bar">
              <el-button size="small" :disabled="!canEdit" :loading="aiRunning" @click="runAiCutting">AI 标注</el-button>
              <el-button size="small" :disabled="!canEdit || mergeSelected.length < 2" @click="mergeSelectedParts">合并选中</el-button>
              <el-button size="small" type="primary" plain :disabled="!canEdit" @click="openSplitDialog">自由拆分</el-button>
              <el-button size="small" :disabled="!canEdit" @click="completeSentenceCuts">按句号/分号补齐</el-button>
            </div>
            
          </div><div class="ai-column">
              <div class="ai-column-head">
                <span>AI 标注</span>
                <span class="hint">{{ aiColumn.segments.length ? '可拖入左侧人工栏，支持多选' : '点击 AI 标注生成独立切分方案' }}</span>
              </div>
              <div v-if="aiColumn.segments.length" class="ai-cut-list">
                <div v-for="(card, index) in aiColumn.segments" :key="'aic-' + index" class="ai-cut-card"
                     draggable="true" @dragstart="onAiCutDragStart(index, $event)">
                  <el-checkbox :model-value="aiSelectedCutIndexes.includes(index)" size="small" @change="toggleAiCutSelect(index)" />
                  <div class="ai-cut-main">
                    <div class="ai-cut-text">{{ card.text }}</div>
                    <div class="ai-cut-reason">{{ card.cutReason || '（无理由）' }}</div>
                  </div>
                </div>
              </div>
              <el-empty v-else :image-size="46" description="尚无 AI 切分，点击上方「AI 标注」" />
            </div></div></el-tab-pane>

          <!-- 要素 -->
          <el-tab-pane v-if="effectiveRound === 'STRUCTURED'" label="要素" name="elements">
            <div class="tab-tip">{{ cuttingRequired ? '统一切分已由仲裁固定，本页只标注要素、关系与图示；如需重新切分，请联系任务管理者重开切分轮。' : '免切分流程已按句生成段落，本页直接标注要素、关系与图示。' }}先标非命题要素或「命题」，标为命题的段落再选择命题类型与子类型。</div>
            <div class="ai-toolbar">
              <el-button size="small" type="primary" :loading="aiRunning" :disabled="!canEdit" @click="runAiStructured">AI 标注</el-button>
              <span class="hint">AI 卡片拖到左侧对应段落；类型、子类型、理由会一起替换</span>
            </div>
            
            <div class="ai-two-column"><div class="ai-human-column"><div class="seg-list scroll" style="max-height: 62vh;">
              <div v-for="s in segments" :key="s.id" class="elem-row" @dragover.prevent @drop="onDropAiElement($event, s)">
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
                  <el-input v-model="s.reason" size="small" placeholder="理由（可空）" style="width: 190px;" :disabled="!canEdit" />
                </div>
              </div>
            </div>
            </div><div class="ai-column">
              <div class="ai-column-head"><span>AI 要素与关系</span></div>
              <div class="ai-element-list">
                <div v-for="element in aiColumn.elements" :key="'aie-' + element.segmentId" class="ai-element-card"
                     draggable="true" @dragstart="onAiElementDragStart(element, $event)">
                  <div class="ai-element-head"><b>{{ element.segmentId }}</b> · {{ element.subtype || element.type }}</div>
                  <div class="ai-cut-reason">{{ element.reason }}</div>
                </div>
                <el-empty v-if="!aiColumn.elements.length" :image-size="46" description="尚无 AI 要素建议" />
              </div>
              <div v-if="aiColumn.relations.length" class="ai-relation-list">
                <div v-for="(relation, index) in aiColumn.relations" :key="'air-' + index" class="ai-relation-card"
                     draggable="true" @dragstart="onAiRelationDragStart(relation, $event)">
                  {{ relation.formal || `${relation.type}(${(relation.members || []).join(', ')})` }}
                </div>
              </div>
            </div></div>
          </el-tab-pane>

          <!-- 关系 -->
          <el-tab-pane v-if="effectiveRound === 'STRUCTURED'" label="关系" name="relations">
            <div class="tab-tip">按支持 → 组合 → 匹配，同时标同一与反对的顺序建立关系。</div>
            <div class="rel-form">
              <el-radio-group v-model="relForm.type" size="small" :disabled="!canEdit">
                <el-radio-button
                  v-for="r in relationOptions"
                  :key="r.code"
                  :value="r.code"
                  :title="`${r.name}：${r.description || ''}${r.arrow ? '（有方向）' : '（无方向）'}`"
                >{{ r.code }} {{ r.name }}</el-radio-button>
              </el-radio-group>
              <template v-if="['S', 'A', 'M'].includes(relForm.type)">
                <el-select v-model="relForm.src" :placeholder="relForm.type === 'M' ? '个别判断' : '命题一'" size="small" style="width: 120px;" :disabled="!canEdit">
                  <el-option v-for="p in propositions" :key="p.id" :label="p.id" :value="p.id" />
                </el-select>
                <el-select v-model="relForm.dst" :placeholder="relForm.type === 'M' ? '一般判断' : '命题二'" size="small" style="width: 120px;" :disabled="!canEdit">
                  <el-option v-for="p in propositions" :key="p.id" :label="p.id" :value="p.id" />
                </el-select>
              </template>
              <el-select v-else v-model="relForm.multi" multiple collapse-tags placeholder="选择命题（≥2）" size="small" style="width: 260px;" :disabled="!canEdit">
                <el-option v-for="p in propositions" :key="p.id" :label="p.id" :value="p.id" />
              </el-select>
              <el-button type="primary" size="small" :disabled="!canEdit" @click="addRelation">添加关系</el-button>
            </div>
            <div v-if="propositions.length === 0" class="hint">暂无命题：请先在「要素」页把段落标为命题类型。</div>
            <div class="rel-list scroll" style="max-height: 48vh;" @dragover.prevent @drop="onDropAiRelation">
              <div v-for="r in relations" :key="r.id" class="rel-row">
                <span class="rid">{{ r.id }}</span>
                <code>{{ r.formal }}</code>
                <el-tag size="small">{{ r.type }} {{ relationName(r.type) }}</el-tag>
                <el-button link type="danger" size="small" :disabled="!canEdit" @click="deleteRelation(r.id)">删除</el-button>
              </div>
            </div>
            <div v-if="aiColumn.relations.length" class="ai-column" style="margin-top: 10px;">
              <div class="ai-column-head"><span>AI 关系建议（拖入上方关系列表）</span></div>
              <div class="ai-relation-list">
                <div v-for="(relation, index) in aiColumn.relations" :key="'air2-' + index" class="ai-relation-card"
                     draggable="true" @dragstart="onAiRelationDragStart(relation, $event)">
                  {{ relation.formal || `${relation.type}(${(relation.members || []).join(', ')})` }}
                </div>
              </div>
            </div>
          </el-tab-pane>

          <!-- 图示 -->
          <el-tab-pane v-if="effectiveRound === 'STRUCTURED'" label="图示" name="diagram">
            <div class="tab-tip">按关系区生成论证图示，支持拖动节点与缩放。</div>
            <el-button size="small" type="primary" style="margin-bottom:8px;" :disabled="!canEdit" @click="regenerate">重新生成</el-button>
            <ArgumentDiagram :diagrams="diagram" :segments="segments" :rules="diagramRules" :readonly="!canEdit" @change="onDiagramChange" />
          </el-tab-pane>
        </el-tabs>
      </div>

    </div>

    <el-dialog v-model="splitDialogVisible" title="自由拆分段落" width="680px" top="6vh">
      <div class="split-tip">
        在下面文本里点一下要断开的位置，再点「在光标处拆分」；也可以直接插入换行，一次拆成多段。
      </div>
      <el-input
        v-model="splitDialogText"
        type="textarea"
        :rows="9"
        @click="updateSplitCursor"
        @keyup="updateSplitCursor"
        @select="updateSplitCursor"
      />
      <div class="split-meta">当前光标位置：{{ splitCursor }} / {{ splitDialogText.length }}</div>
      <div class="split-preview" v-if="splitCursor > 0 && splitCursor < splitDialogText.length">
        <div><b>前一段：</b>{{ splitDialogText.slice(0, splitCursor) }}</div>
        <div><b>后一段：</b>{{ splitDialogText.slice(splitCursor) }}</div>
      </div>
      <template #footer>
        <el-button @click="splitDialogVisible = false">取消</el-button>
        <el-button @click="applySplitByPunctuation">按标点拆分</el-button>
        <el-button v-if="splitDialogText.includes('\n')" @click="applySplitByLines">按换行拆分</el-button>
        <el-button type="primary" :disabled="splitCursor <= 0 || splitCursor >= splitDialogText.length" @click="applySplitAtCursor">在光标处拆分</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="guideVisible" :title="`标注指南（${guideInfo.version}）`" width="min(820px, 94vw)" @closed="guideChecked = !!guideInfo.confirmed">
      <p><b>适用范围：</b>{{ guideInfo.scope }}</p>
      <p><b>阅读确认：</b><el-tag size="small" :type="guideInfo.confirmed ? 'success' : 'warning'">{{ guideInfo.confirmed ? '已确认' : '未确认' }}</el-tag></p>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb"
        title="先看“说明”和“关系方向”再判断；指南未写清的，提交后可请仲裁员裁定。"
      />
      <el-tabs>
        <el-tab-pane label="完整指南" lazy>
          <div class="scroll" style="max-height: 420px; overflow: auto;">
            <GuideDocumentPreview :version="guideInfo.version" />
          </div>
        </el-tab-pane>
        <el-tab-pane :label="`非命题要素（${guideContent.nonProps.length}）`">
          <el-table :data="guideContent.nonProps" size="small" max-height="320">
            <el-table-column prop="code" label="代码" width="90" />
            <el-table-column prop="name" label="名称" width="130" />
            <el-table-column prop="group" label="分组" width="110" />
            <el-table-column prop="description" label="说明" min-width="300" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane :label="`命题要素（${guideContent.props.length}）`">
          <el-table :data="guideContent.props" size="small" max-height="320">
            <el-table-column prop="code" label="代码" width="90" />
            <el-table-column prop="name" label="名称" width="150" />
            <el-table-column prop="group" label="分组" width="110" />
            <el-table-column prop="description" label="说明" min-width="300" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane :label="`关系（${guideContent.relations.length}）`">
          <el-table :data="guideContent.relations" size="small" max-height="320">
            <el-table-column prop="code" label="代码" width="70" />
            <el-table-column prop="name" label="名称" width="110" />
            <el-table-column prop="formal" label="形式" width="150" />
            <el-table-column label="方向 / 说明" min-width="320">
              <template #default="{ row }">{{ row.description }}（{{ row.arrow ? '箭头指向被作用命题' : '无箭头' }}）</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="图示规则">
          <div class="scroll" style="max-height: 360px; overflow: auto;">
            <GuideDiagramRulesPanel :rules="guideContent.diagramRules" />
          </div>
        </el-tab-pane>
      </el-tabs>
      <el-checkbox v-model="guideChecked">我已阅读并理解</el-checkbox>
      <template #footer>
        <el-button @click="guideVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!guideChecked" @click="onConfirmGuide">确认理解</el-button>
      </template>
    </el-dialog>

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
  </div>
</template>

<style scoped>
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
.due-extra { color: var(--faint); font-size: 12px; margin-top: 2px; }
.due-extra.overdue { color: #f56c6c; }
.history-toggle { display: flex; align-items: center; gap: 8px; margin: 14px 0 8px; color: var(--muted); font-size: 13px; }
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
.rel-row { display: flex; align-items: center; gap: 8px; padding: 4px 0; border-bottom: 1px dashed #f0f0f0; }
.rid { font-weight: 700; color: #e6a23c; }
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
</style>
