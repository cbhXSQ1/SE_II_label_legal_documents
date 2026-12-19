<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teacherApi, guideApi, documentApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import AnnotationAnswerEditor from '@/components/AnnotationAnswerEditor.vue'
import { QUESTION_TYPES } from '@/utils/dict'
import { normalizeGuideContent } from '@/utils/guide'
import { exerciseStatus } from '@/utils/teachingPresentation'

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

const OBJECTIVE_TYPES = ['单选', '多选', '判断']
const CHOICE_TYPES = ['单选', '多选']
const STANDARD_FIELDS = {
  切割: [
    { key: 'cut', formKey: 'standardCut', label: '标准切割', placeholder: '每行一个切分点，如：10' }
  ],
  要素标注: [
    { key: 'cut', formKey: 'standardCut', label: '标准切割', placeholder: '每行一个切分点，如：10' },
    { key: 'element', formKey: 'standardElement', label: '标准要素', placeholder: '每行一个要素，如：e1' }
  ],
  关系标注: [
    { key: 'cut', formKey: 'standardCut', label: '标准切割', placeholder: '每行一个切分点，如：10' },
    { key: 'element', formKey: 'standardElement', label: '标准要素', placeholder: '每行一个要素，如：e1' },
    { key: 'relation', formKey: 'standardRelation', label: '标准关系', placeholder: '每行一个关系，如：S(P1,P2)' }
  ],
  综合标注: [
    { key: 'cut', formKey: 'standardCut', label: '标准切割', placeholder: '每行一个切分点，如：10' },
    { key: 'element', formKey: 'standardElement', label: '标准要素', placeholder: '每行一个元素，如：e1' },
    { key: 'relation', formKey: 'standardRelation', label: '标准关系', placeholder: '每行一个关系，如：S(P1,P2)' },
    { key: 'diagram', formKey: 'standardDiagram', label: '标准图示', placeholder: '每行一个图示结构，如：S(P1,P2)' }
  ]
}

const {
  loading,
  data: lists,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState({ exercises: [], questions: [], classes: [], points: [], documents: [] })
// 模板沿用 exercises/questions/classes/points，失败时保留上一次的数据
const exercises = computed(() => lists.value.exercises)
const questions = computed(() => lists.value.questions)
const classes = computed(() => lists.value.classes)
const points = computed(() => lists.value.points)
const documents = computed(() => lists.value.documents || [])
const activeTab = ref('exercises')
const guideVersions = ref([])

const exerciseVisible = ref(false)
const exerciseForm = reactive({
  id: '', name: '', description: '', deadline: '', allowRedo: true,
  guideVersion: '', classId: '', questionIds: [], status: '',
  mode: 'HOMEWORK', aiReviewEnabled: true, aiReviewTiming: 'AFTER_SUBMIT'
})

const questionVisible = ref(false)
const questionUsage = ref(null)
const questionUsageLoading = ref(false)
const questionForm = reactive({
  id: '', type: '单选', stem: '', documentId: '', guideVersion: '', difficulty: '中', pointIds: [], options: ['', ''],
  answer: '', standardCut: '', standardElement: '', standardRelation: '', standardDiagram: ''
})
const questionDocLoading = ref(false)
const questionDocDetail = ref(null)
const questionGuideContent = ref(normalizeGuideContent(null))
const docCache = new Map()
const guideCache = new Map()
let docReqToken = 0
let guideReqToken = 0

const questionDocText = computed(() => {
  const doc = questionDocDetail.value
  if (doc && (doc.reasonText || doc.content)) return String(doc.reasonText || doc.content)
  const fallback = documents.value.find((d) => (d.id || d.documentId) === questionForm.documentId)
  return String(fallback?.reasonText || fallback?.content || '')
})
const questionDocTitle = computed(() => {
  const doc = questionDocDetail.value || documents.value.find((d) => (d.id || d.documentId) === questionForm.documentId)
  return doc?.title || ''
})
const questionDocCaseNo = computed(() => {
  const doc = questionDocDetail.value || documents.value.find((d) => (d.id || d.documentId) === questionForm.documentId)
  return doc?.caseNo || ''
})
const questionEditorStats = ref({ cutCount: 0, elementCount: 0, relationCount: 0, diagramNodeCount: 0 })
function onQuestionEditorStats(stats) {
  if (stats) questionEditorStats.value = stats
}

async function loadQuestionDocument(docId) {
  const token = ++docReqToken
  if (!docId) {
    questionDocDetail.value = null
    questionDocLoading.value = false
    return
  }
  if (docCache.has(docId)) {
    questionDocDetail.value = docCache.get(docId)
    questionDocLoading.value = false
    return
  }
  questionDocLoading.value = true
  try {
    const detail = await documentApi.detail(docId, { silent: true })
    if (token !== docReqToken) return
    if (detail) docCache.set(docId, detail)
    questionDocDetail.value = detail || null
  } catch (e) {
    if (token === docReqToken) questionDocDetail.value = null
  } finally {
    if (token === docReqToken) questionDocLoading.value = false
  }
}

async function loadQuestionGuide(version) {
  const token = ++guideReqToken
  if (!version) {
    questionGuideContent.value = normalizeGuideContent(null)
    return
  }
  if (guideCache.has(version)) {
    questionGuideContent.value = guideCache.get(version)
    return
  }
  try {
    const data = await guideApi.content(version, { silent: true })
    if (token !== guideReqToken) return
    const normalized = normalizeGuideContent(data)
    guideCache.set(version, normalized)
    questionGuideContent.value = normalized
  } catch (e) {
    if (token === guideReqToken) questionGuideContent.value = normalizeGuideContent(null)
  }
}

watch(
  () => [questionVisible.value, questionForm.documentId, questionForm.type],
  ([visible, docId, type]) => {
    if (!visible || OBJECTIVE_TYPES.includes(type)) return
    loadQuestionDocument(docId)
  }
)

watch(
  () => [questionVisible.value, questionForm.guideVersion],
  ([visible, version]) => {
    if (!visible) return
    loadQuestionGuide(version)
  }
)

function questionKey(q) { return q?.questionId || q?.id || '' }

function isExercisePublished(row) {
  const status = String(row?.status || '')
  return status === '已发布' || status.toUpperCase() === 'PUBLISHED'
}
function isExerciseDraft(row) {
  const status = String(row?.status || '')
  return !status || status === '草稿' || status.toUpperCase() === 'DRAFT'
}

// 编辑已发布任务时给出“影响学生”的提示；保存本身不改变发布状态
const editingPublished = computed(() => !!exerciseForm.id && isExercisePublished(exerciseForm))
const exerciseDialogTitle = computed(() => (exerciseForm.id ? '修改练习任务' : '新建练习任务'))

// 只允许选择当前发布班级的题目，避免跨班选题
const questionOptions = computed(() => {
  if (!exerciseForm.classId) return questions.value
  return questions.value.filter((q) => !q.classId || q.classId === exerciseForm.classId)
})

function standardFields(type) {
  return STANDARD_FIELDS[type] || []
}

function splitStandard(value) {
  return (value || '').split(/\r?\n/).map((v) => v.trim()).filter(Boolean)
}

function standardToText(standard, key) {
  const value = standard?.[key]
  if (Array.isArray(value)) return value.join('\n')
  return value == null ? '' : String(value)
}

// 后端题目实体里标准答案存 standardJson（字符串），mock 里是 standard 对象，两种都兼容
function parseStandard(row) {
  if (row?.standard && typeof row.standard === 'object') return row.standard
  const raw = row?.standardJson
  if (!raw) return {}
  if (typeof raw === 'object') return raw
  try {
    const parsed = JSON.parse(String(raw))
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch (e) { return {} }
}

function filledOptions() {
  return (questionForm.options || []).map((option) => (option || '').trim()).filter(Boolean)
}

function choiceTokens(value) {
  return String(value || '').split(/[,，;；、\s]+/).map((token) => token.trim()).filter(Boolean)
}

// 正确答案可写选项字母（A/B/C）、序号（1/2/3）或选项原文
function matchesOption(token, options) {
  const value = (token || '').trim()
  if (!value) return false
  if (/^[A-Za-z]$/.test(value)) {
    const index = value.toUpperCase().charCodeAt(0) - 65
    return index >= 0 && index < options.length
  }
  const prefixed = value.match(/^([A-Za-z])[.．、:：]/)
  if (prefixed) {
    const index = prefixed[1].toUpperCase().charCodeAt(0) - 65
    if (index >= 0 && index < options.length) return true
  }
  if (/^\d+$/.test(value)) {
    const index = Number(value)
    return index >= 1 && index <= options.length
  }
  const lower = value.toLowerCase()
  return options.some((option) => option.toLowerCase() === lower)
}

function buildStandard() {
  if (OBJECTIVE_TYPES.includes(questionForm.type)) {
    return { answer: (questionForm.answer || '').trim() }
  }
  const standard = {}
  for (const field of standardFields(questionForm.type)) {
    const values = splitStandard(questionForm[field.formKey])
    if (values.length) standard[field.key] = values
  }
  return standard
}

async function loadGuides() {
  const g = await guideApi.list().catch(() => ({ versions: [] }))
  guideVersions.value = g.versions || []
  return guideVersions.value
}

async function load() {
  const result = await run(async ({ silent }) => {
    const [e, q, c, p, docs] = await Promise.all([
      teacherApi.exercises(undefined, { silent }),
      teacherApi.questions(undefined, { silent }),
      teacherApi.classes({ silent }).catch(() => []),
      teacherApi.points({ page: 1, size: 200 }, { silent }).catch(() => ({ records: [] })),
      documentApi.list(undefined, { silent }).catch(() => ({ records: [] }))
    ])
    return {
      exercises: e.records || [],
      questions: q.records || [],
      classes: c || [],
      points: p.records || [],
      documents: docs.records || []
    }
  })
  // 指南版本是辅助数据：主列表成功后再补，失败不影响列表展示
  if (result.ok && !guideVersions.value.length) await loadGuides()
  return result
}

async function openExercise(row = null) {
  // 按钮 @click 可能把 MouseEvent 传进来，这里统一兜底为“新建”
  if (!row || typeof row !== 'object' || row instanceof Event) row = null
  if (!guideVersions.value.length) await loadGuides()
  const classId = row?.classId || classes.value[0]?.classId || ''
  Object.assign(exerciseForm, {
    id: row?.exerciseId || row?.id || '',
    name: row?.name || '',
    description: row?.description || '',
    deadline: row?.deadline ? String(row.deadline).replace('T', ' ').slice(0, 19) : '',
    allowRedo: row ? !!row.allowRedo : true,
    guideVersion: row?.guideVersion || '',
    classId,
    questionIds: (row?.questionIds || []).slice(),
    status: row?.status || '',
    mode: row?.mode || 'HOMEWORK',
    aiReviewEnabled: row ? row.aiReviewEnabled !== false : true,
    aiReviewTiming: row?.aiReviewTiming || 'AFTER_SUBMIT'
  })
  exerciseVisible.value = true
}

function onExerciseModeChange(mode) {
  if (exerciseForm.id) return
  exerciseForm.aiReviewEnabled = mode !== 'EXAM'
  exerciseForm.aiReviewTiming = mode === 'FREE_PRACTICE' ? 'ALWAYS'
    : mode === 'EXAM' ? 'AFTER_PUBLISH' : 'AFTER_SUBMIT'
}

// 切换发布班级时清空已选题目：原题目不属于新班级
function onExerciseClassChange() {
  if (exerciseForm.questionIds.length) {
    exerciseForm.questionIds = []
    ElMessage.info('已切换发布班级，题目选择已清空，请重新选择本班题目')
  }
}

function validateExercise(requireCompletable) {
  if (!exerciseForm.name || !exerciseForm.name.trim()) { ElMessage.warning('请填写任务名称'); return false }
  if (!exerciseForm.classId) { ElMessage.warning('请选择发布班级'); return false }
  if (!exerciseForm.guideVersion) { ElMessage.warning('请选择指南版本'); return false }
  if (requireCompletable) {
    if (!exerciseForm.deadline) { ElMessage.warning('请选择截止时间，截止时间不能为空'); return false }
    if (exerciseForm.questionIds.length === 0) { ElMessage.warning('请至少选择一道题目'); return false }
  }
  return true
}

// mode: publish=发布, draft=保存草稿, update=保存已发布任务的修改（不改发布状态）
async function onSaveExercise(mode = 'publish') {
  const publishing = mode === 'publish'
  if (!validateExercise(publishing || mode === 'update')) return
  const payload = {
    id: exerciseForm.id,
    name: exerciseForm.name.trim(),
    description: exerciseForm.description,
    deadline: exerciseForm.deadline,
    allowRedo: exerciseForm.allowRedo,
    guideVersion: exerciseForm.guideVersion,
    classId: exerciseForm.classId,
    questionIds: exerciseForm.questionIds,
    mode: exerciseForm.mode,
    aiReviewEnabled: exerciseForm.aiReviewEnabled,
    aiReviewTiming: exerciseForm.aiReviewTiming
  }
  // 已发布任务的修改不带 publish，避免 publish=false 把任务改回草稿
  if (mode !== 'update') payload.publish = publishing
  try {
    await teacherApi.saveExercise(payload)
    ElMessage.success(mode === 'update' ? '修改已保存，发布状态不变' : publishing ? '已发布' : '草稿已保存')
    exerciseVisible.value = false
    await load()
  } catch (e) { /* 拦截器已提示 */ }
}

// 发布/下架与保存分开：已发布任务可撤回/下架，下架后可重新发布
async function toggleExerciseStatus(row) {
  const published = isExercisePublished(row)
  const status = String(row.status || '')
  const withdrawn = status === '已下架' || status.toUpperCase() === 'OFFLINE'
  const label = published ? '撤回/下架' : withdrawn ? '重新发布' : '发布'
  try {
    await ElMessageBox.confirm(
      published
        ? '撤回后学生将无法再进入作答，已提交的作答记录会保留，可随时重新发布。是否撤回/下架该练习？'
        : '发布后本班学生可进入作答，截止时间按当前设置生效。是否发布该练习？',
      label,
      { type: 'warning', confirmButtonText: label, cancelButtonText: '取消' }
    )
  } catch (e) { return }
  const id = row.exerciseId || row.id
  // 未发布的草稿/下架任务：直接用现有的保存接口发布（publish=true 是允许的语义）
  if (!published) {
    try {
      await teacherApi.saveExercise({
        id,
        exerciseId: id,
        name: row.name,
        description: row.description,
        deadline: row.deadline,
        allowRedo: row.allowRedo,
        guideVersion: row.guideVersion,
        classId: row.classId,
        questionIds: row.questionIds || [],
        publish: true
      })
      ElMessage.success('已发布')
      await load()
    } catch (e) { /* 拦截器已提示 */ }
    return
  }
  // 已发布任务不能靠 publish=false 改状态，必须走独立的撤回/下架接口
  try {
    await teacherApi.exerciseStatus({ exerciseId: id })
    ElMessage.success('已撤回/下架')
    await load()
  } catch (e) {
    const message = String(e?.message || '')
    if (message.includes('接口不存在')) ElMessage.warning('当前后端暂不支持撤回/下架，请联系管理员')
    else ElMessage.error(message || '撤回/下架失败')
  }
}

async function toggleAnswers(row) {
  const published = !row.answersPublished
  try {
    await teacherApi.publishAnswers({ exerciseId: row.exerciseId || row.id, published })
    ElMessage.success(published ? '标准答案已发布' : '已取消发布标准答案')
    await load()
  } catch (e) { /* 拦截器已提示 */ }
}

// 题目引用统计：优先用后端 usage 接口，失败时按已加载的练习任务本地兜底。
function localUsage(id) {
  const used = exercises.value.filter((item) => (item.questionIds || []).includes(id))
  return {
    questionId: id,
    usageCount: used.length,
    exerciseNames: used.map((item) => item.name),
    message: used.length
      ? `该题目已被 ${used.length} 个练习任务使用（${used.slice(0, 3).map((item) => item.name).join('、')}${used.length > 3 ? ' 等' : ''}）`
      : '该题目暂未被任何练习任务使用'
  }
}

async function loadQuestionUsage(id) {
  if (!id) return null
  try {
    return await teacherApi.questionUsage(id)
  } catch (e) {
    return localUsage(id)
  }
}

function formatChoiceAnswerForInput(raw, type, options = []) {
  if (raw === null || raw === undefined || raw === '') return ''
  if (!CHOICE_TYPES.includes(type)) return String(raw)
  if (typeof raw === 'number' && Number.isInteger(raw) && raw >= 0 && raw < Math.max(options.length, 26)) {
    return String.fromCharCode(65 + raw)
  }
  const str = String(raw).trim()
  if (/^\d+$/.test(str)) {
    const idx = Number(str)
    if (Number.isInteger(idx) && idx >= 0 && idx < options.length) {
      return String.fromCharCode(65 + idx)
    }
  }
  return str
}

async function openQuestion(row = null) {
  if (!row || typeof row !== 'object' || row instanceof Event) row = null
  if (!guideVersions.value.length) await loadGuides()
  const id = row ? (row.questionId || row.id) : ''
  questionUsage.value = id ? localUsage(id) : null
  if (id) {
    questionUsageLoading.value = true
    loadQuestionUsage(id).then((usage) => {
      questionUsage.value = usage || localUsage(id)
    }).finally(() => { questionUsageLoading.value = false })
  }
  const standard = parseStandard(row)
  const pointIds = row ? (row.pointIds || row.points || []).slice() : []
  const rawOptions = row ? (row.options || []).slice(0, 6) : ['', '']
  const options = rawOptions.length >= 2 ? rawOptions : rawOptions.concat(['', '']).slice(0, 2)
  Object.assign(questionForm, {
    id,
    type: row?.type || '单选',
    stem: row?.stem || '',
    documentId: row?.documentId || '',
    guideVersion: row?.guideVersion || '',
    difficulty: row?.difficulty || '中',
    pointIds,
    options: options.length ? options : ['', ''],
    answer: formatChoiceAnswerForInput(
      row?.answer !== undefined && row?.answer !== null && row?.answer !== '' ? row.answer : standard.answer,
      row?.type || '单选',
      options
    ),
    standardCut: standardToText(standard, 'cut'),
    standardElement: standardToText(standard, 'element'),
    standardRelation: standardToText(standard, 'relation'),
    standardDiagram: standardToText(standard, 'diagram')
  })
  questionVisible.value = true
}

async function onSaveQuestion() {
  if (!questionForm.stem || !questionForm.stem.trim()) { ElMessage.warning('请填写题干'); return }
  if (!questionForm.guideVersion) { ElMessage.warning('请选择指南版本'); return }
  if (!OBJECTIVE_TYPES.includes(questionForm.type) && !questionForm.documentId) {
    ElMessage.warning('标注题必须关联一份裁判文书，学生才能看到原文和裁判理由')
    return
  }
  if (!questionForm.pointIds || questionForm.pointIds.length === 0) { ElMessage.warning('请至少关联一个知识点'); return }
  // 修改已被练习任务使用的题目时先确认：修改会生成新版本，影响已发布任务的作答判定。
  if (questionForm.id && (questionUsage.value?.usageCount || 0) > 0) {
    try {
      await ElMessageBox.confirm(
        `${questionUsage.value.message}。修改后会生成新版本，已发布任务继续使用原版本标准答案，新作答按新版本判定。是否继续保存？`,
        '修改题目',
        { type: 'warning', confirmButtonText: '继续保存', cancelButtonText: '取消' }
      )
    } catch (e) { return }
  }
  const answer = (questionForm.answer || '').trim()
  if (OBJECTIVE_TYPES.includes(questionForm.type)) {
    if (!answer) { ElMessage.warning('请填写正确答案'); return }
    if (CHOICE_TYPES.includes(questionForm.type)) {
      const options = filledOptions()
      if (options.length < 2) { ElMessage.warning('单选/多选题至少需要两个非空选项'); return }
      const seen = new Set()
      for (const option of options) {
        const key = option.toLowerCase()
        if (seen.has(key)) { ElMessage.warning('选项内容不能重复：' + option); return }
        seen.add(key)
      }
      const tokens = choiceTokens(answer)
      if (questionForm.type === '单选' && tokens.length > 1) { ElMessage.warning('单选题只能填写一个正确答案'); return }
      const invalid = tokens.filter((token) => !matchesOption(token, options))
      if (invalid.length) { ElMessage.warning('正确答案必须从选项中选择：' + invalid.join('、')); return }
      if (questionForm.type === '多选' && tokens.length < 2) {
        ElMessage.warning('多选题标准答案至少需要两个正确选项'); return
      }
    }
  } else {
    const missing = standardFields(questionForm.type).filter((field) => splitStandard(questionForm[field.formKey]).length === 0)
    if (missing.length) {
      ElMessage.warning('请填写' + missing.map((field) => field.label).join('、'))
      return
    }
  }
  const payload = {
    id: questionForm.id,
    type: questionForm.type,
    stem: questionForm.stem.trim(),
    documentId: questionForm.documentId || null,
    guideVersion: questionForm.guideVersion,
    difficulty: questionForm.difficulty,
    pointIds: questionForm.pointIds,
    options: OBJECTIVE_TYPES.includes(questionForm.type) ? filledOptions() : [],
    answer,
    standard: buildStandard()
  }
  try {
    await teacherApi.saveQuestion(payload)
    ElMessage.success(questionForm.id ? '题目已更新（生成新版本）' : '已保存')
    questionVisible.value = false
    await load()
  } catch (e) { /* 拦截器已提示，保持弹窗便于修改 */ }
}

async function onDeleteQuestion(row) {
  const id = questionKey(row)
  if (!id) return
  const usage = await loadQuestionUsage(id).catch(() => null)
  const usedText = usage?.usageCount
    ? `${usage.message}，删除后这些任务中将不再包含此题。`
    : ''
  try {
    await ElMessageBox.confirm(
      `${usedText}删除题目“${row.stem || id}”后不可恢复，是否继续？`,
      '删除题目',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  try {
    const result = await teacherApi.deleteQuestion({ id })
    ElMessage.success(result?.usageCount ? `题目已删除（原被 ${result.usageCount} 个任务使用）` : '题目已删除')
    await load()
  } catch (e) {
    const message = String(e?.message || '')
    if (message.includes('接口不存在')) ElMessage.warning('当前后端暂不支持删除题目，请联系管理员')
    else ElMessage.error(message || '删除题目失败')
  }
}

onMounted(load)
</script>

<template>
  <el-card v-if="!questionVisible" shadow="never" v-loading="loading">
    <LoadError
      v-if="loadError"
      :message="loadError"
      :retrying="loading"
      @retry="load"
    />
    <LoadError
      v-else-if="refreshWarning"
      variant="warning"
      :message="refreshWarning"
      :retrying="loading"
      retry-text="重新加载"
      @retry="load"
    />
    <el-tabs v-if="!loadError" v-model="activeTab">
      <el-tab-pane label="练习任务" name="exercises">
        <div class="mb"><el-button type="primary" @click="openExercise()">新建练习任务</el-button></div>
        <el-table :data="exercises" empty-text="暂无练习任务">
          <el-table-column prop="name" label="任务名称" min-width="150" show-overflow-tooltip />
          <el-table-column label="班级" width="94">
            <template #default="{ row }">{{ (classes.find((c) => c.classId === row.classId) || {}).name || row.classId || '—' }}</template>
          </el-table-column>
          <el-table-column prop="guideVersion" label="指南" width="64" />
          <el-table-column label="截止时间" width="132">
            <template #default="{ row }">{{ formatTime(row.deadline) }}</template>
          </el-table-column>
          <el-table-column label="题数" width="60" align="center" class-name="col-question-count">
            <template #default="{ row }">{{ (row.questionIds || []).length }}</template>
          </el-table-column>
          <el-table-column label="状态 / 答案" width="112">
            <template #default="{ row }">
              <div class="state-stack">
                <el-tag :type="exerciseStatus(row).tag" size="small">{{ exerciseStatus(row).label }}</el-tag>
                <span class="answer-state">{{ row.answersPublished ? '答案已发布' : '答案未发布' }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="176" fixed="right">
            <template #default="{ row }">
              <div class="op-btns">
                <el-button link type="primary" size="small" @click="openExercise(row)">修改</el-button>
                <el-button v-if="isExercisePublished(row)" link type="warning" size="small" @click="toggleExerciseStatus(row)">撤回</el-button>
                <el-button v-else link type="success" size="small" @click="toggleExerciseStatus(row)">
                  {{ /已下架|已撤回/.test(String(row.status || '')) ? '重新发布' : '发布' }}
                </el-button>
                <el-button v-if="isExercisePublished(row) || row.answersPublished" link type="primary" size="small" @click="toggleAnswers(row)">
                  {{ row.answersPublished ? '取消答案' : '发布答案' }}
                </el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="题目池" name="questions">
        <div class="mb"><el-button type="primary" @click="openQuestion()">新建题目</el-button></div>
        <el-table :data="questions" empty-text="暂无题目">
          <el-table-column label="题干" min-width="220">
            <template #default="{ row }">{{ row.stem }}</template>
          </el-table-column>
          <el-table-column label="文书" min-width="130">
            <template #default="{ row }">
              {{ (documents.find((doc) => (doc.id || doc.documentId) === row.documentId) || {}).title || (row.documentId ? '已关联' : '未关联') }}
            </template>
          </el-table-column>
          <el-table-column label="题型" width="90">
            <template #default="{ row }">{{ (QUESTION_TYPES.find((t) => t.code === row.type) || {}).name || row.type }}</template>
          </el-table-column>
          <el-table-column label="知识点" min-width="130">
            <template #default="{ row }">
              {{ ((row.pointIds || row.points || []).map((id) => (points.find((p) => p.pointId === id) || {}).name || id).join('、')) || '—' }}
            </template>
          </el-table-column>
          <el-table-column prop="difficulty" label="难度" width="66" />
          <el-table-column label="版本" width="66">
            <template #default="{ row }">{{ row.version ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="120">
            <template #default="{ row }">
              <el-button link type="primary" @click="openQuestion(row)">修改</el-button>
              <el-button link type="danger" @click="onDeleteQuestion(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </el-card>

  <el-dialog v-model="exerciseVisible" :title="exerciseDialogTitle" width="min(580px, 94vw)">
    <el-alert
      v-if="editingPublished"
      class="impact-tip"
      type="warning"
      show-icon
      :closable="false"
      title="该任务已发布，修改会直接影响本班学生看到的作答内容"
      description="保存只更新任务内容，不会改变发布状态；如需停止作答，请使用列表中的“撤回/下架”。已提交的作答记录会保留。"
    />
    <el-form label-width="90px" @submit.prevent>
      <el-form-item label="任务名称"><el-input v-model="exerciseForm.name" /></el-form-item>
      <el-form-item label="任务说明"><el-input v-model="exerciseForm.description" type="textarea" /></el-form-item>
      <el-form-item label="发布班级">
        <el-select v-model="exerciseForm.classId" style="width: 100%;" placeholder="请选择班级" @change="onExerciseClassChange">
          <el-option v-for="c in classes" :key="c.classId" :label="c.name || c.classCode" :value="c.classId" />
        </el-select>
      </el-form-item>
      <el-form-item label="指南版本" required>
        <el-select v-model="exerciseForm.guideVersion" style="width: 100%;" placeholder="请选择指南版本">
          <el-option v-for="g in guideVersions" :key="g.version"
            :label="g.version + (g.scope ? `（${g.scope}）` : '')" :value="g.version" />
        </el-select>
      </el-form-item>
      <el-form-item label="截止时间" required>
        <el-date-picker v-model="exerciseForm.deadline" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="请选择截止时间" style="width: 100%;" />
      </el-form-item>
      <el-form-item label="允许重做"><el-switch v-model="exerciseForm.allowRedo" /></el-form-item>
      <el-form-item label="练习模式">
        <el-radio-group v-model="exerciseForm.mode" @change="onExerciseModeChange">
          <el-radio value="HOMEWORK">作业</el-radio>
          <el-radio value="EXAM">考试</el-radio>
          <el-radio value="FREE_PRACTICE">自由练习</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="AI 点评">
        <div class="ai-policy">
          <el-switch v-model="exerciseForm.aiReviewEnabled" active-text="允许 AI 点评" />
          <el-select v-model="exerciseForm.aiReviewTiming" size="small" style="width: 190px;" :disabled="!exerciseForm.aiReviewEnabled">
            <el-option label="随时可用" value="ALWAYS" />
            <el-option label="提交后可用" value="AFTER_SUBMIT" />
            <el-option label="发布答案后可用" value="AFTER_PUBLISH" />
          </el-select>
        </div>
        <div class="hint">默认：自由练习随时、作业提交后、考试默认关闭；可在这里按本任务调整。</div>
      </el-form-item>
      <el-form-item label="选择题目">
        <el-select v-model="exerciseForm.questionIds" multiple collapse-tags style="width: 100%;" :disabled="!exerciseForm.classId" placeholder="仅可选择本班题目">
          <el-option
            v-for="q in questionOptions"
            :key="questionKey(q)"
            :label="q.stem + (q.documentTitle ? `（${q.documentTitle}）` : '')"
            :value="questionKey(q)"
          />
        </el-select>
        <div v-if="!exerciseForm.classId" class="hint">请先选择发布班级，题目将按班级过滤</div>
        <div v-else-if="questionOptions.length === 0" class="hint">该班暂无题目，请先到“题目池”添加题目</div>
        <div v-else class="hint">仅显示当前班级的题目，切换班级会清空已选题目</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="exerciseVisible = false">取消</el-button>
      <template v-if="editingPublished">
        <el-button type="primary" @click="onSaveExercise('update')">保存修改</el-button>
      </template>
      <template v-else>
        <el-button @click="onSaveExercise('draft')">保存草稿</el-button>
        <el-button type="primary" @click="onSaveExercise('publish')">发布</el-button>
      </template>
    </template>
  </el-dialog>

  <!-- 移植「最终确认」布局的教师出题工作台（点击新建题目/修改后切入，保存/返回后回到题目池） -->
  <div v-if="questionVisible" class="final-page">
    <div class="final-scroll">
      <div class="final-head">
        <div class="head-main">
          <div class="final-title">{{ questionForm.id ? '修改题目' : '新建题目' }}</div>
          <div class="head-meta">
            <el-tag size="small" type="warning">{{ questionForm.id ? '编辑中（保存生成新版本）' : '草拟标准答案' }}</el-tag>
            <el-tag size="small" type="info">{{ questionForm.type }}</el-tag>
            <span v-if="questionDocTitle">关联文书：{{ questionDocTitle }}</span>
            <span v-if="questionForm.guideVersion">指南：{{ questionForm.guideVersion }}</span>
          </div>
        </div>
        <div v-if="!OBJECTIVE_TYPES.includes(questionForm.type)" class="head-stats">
          <span class="stat-chip">切分 <b>{{ questionEditorStats.cutCount }}</b> 段</span>
          <span class="stat-chip">要素 <b>{{ questionEditorStats.elementCount }}</b></span>
          <span class="stat-chip">关系 <b>{{ questionEditorStats.relationCount }}</b></span>
          <span class="stat-chip">图示节点 <b>{{ questionEditorStats.diagramNodeCount }}</b></span>
        </div>
      </div>

      <el-alert
        v-if="questionForm.id"
        class="impact-tip"
        :type="(questionUsage?.usageCount || 0) > 0 ? 'warning' : 'info'"
        show-icon
        :closable="false"
        :title="questionUsageLoading ? '正在统计题目引用…' : (questionUsage?.message || '该题目暂未被任何练习任务使用')"
        :description="(questionUsage?.usageCount || 0) > 0
          ? '保存会生成新版本：已发布任务继续使用原版本标准答案，新作答按新版本判定。'
          : '修改会生成新版本，历史作答仍可追溯原标准答案。'"
      />

      <!-- 题目元信息设置栏 -->
      <el-form class="teacher-meta-card" label-position="top" @submit.prevent>
        <el-form-item label="题型" required>
          <el-select v-model="questionForm.type" style="width: 100%;">
            <el-option v-for="t in QUESTION_TYPES" :key="t.code" :label="t.name" :value="t.code" />
          </el-select>
        </el-form-item>

        <el-form-item label="关联文书" :required="!OBJECTIVE_TYPES.includes(questionForm.type)">
          <el-select v-model="questionForm.documentId" filterable clearable style="width: 100%" placeholder="标注题请选择裁判文书">
            <el-option
              v-for="doc in documents"
              :key="doc.id || doc.documentId"
              :label="(doc.title || '未命名文书') + (doc.caseNo ? `（${doc.caseNo}）` : '')"
              :value="doc.id || doc.documentId"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="指南版本" required>
          <el-select v-model="questionForm.guideVersion" style="width: 100%;" placeholder="与练习任务的指南版本一致">
            <el-option
              v-for="g in guideVersions"
              :key="g.version"
              :label="g.version + (g.scope ? `（${g.scope}）` : '')"
              :value="g.version"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="知识点" required>
          <el-select v-model="questionForm.pointIds" multiple filterable collapse-tags placeholder="至少选择一个知识点" style="width: 100%;">
            <el-option v-for="p in points" :key="p.pointId" :label="p.name" :value="p.pointId" />
          </el-select>
        </el-form-item>

        <el-form-item label="难度">
          <el-radio-group v-model="questionForm.difficulty">
            <el-radio value="易">易</el-radio><el-radio value="中">中</el-radio><el-radio value="难">难</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="题干" required class="meta-span-full">
          <el-input v-model="questionForm.stem" type="textarea" :rows="2" placeholder="请填写题目描述 / 作答要求" />
        </el-form-item>
      </el-form>

      <!-- 客观题标准答案卡片 -->
      <div v-if="OBJECTIVE_TYPES.includes(questionForm.type)" class="final-main objective-card">
        <el-form label-width="90px" @submit.prevent>
          <el-form-item v-if="['单选', '多选'].includes(questionForm.type)" label="选项">
            <div class="opts">
              <div v-for="(o, i) in questionForm.options" :key="i" class="opt-row">
                <span class="opt-letter">{{ String.fromCharCode(65 + i) }}</span>
                <el-input v-model="questionForm.options[i]" size="small" class="opt" :placeholder="'选项 ' + (i + 1)" />
                <el-button v-if="questionForm.options.length > 2" link type="danger" size="small" @click="questionForm.options.splice(i, 1)">删除</el-button>
              </div>
              <el-button v-if="questionForm.options.length < 6" size="small" plain @click="questionForm.options.push('')">+ 添加选项</el-button>
              <div class="hint">支持 2-6 个选项；删除或新增选项时，其余选项内容保持不变</div>
            </div>
          </el-form-item>
          <el-form-item label="正确答案" required>
            <el-input v-model="questionForm.answer" :placeholder="questionForm.type === '判断' ? '填写“正确”或“错误”' : '可填 A/B/C，多选多个答案用逗号分隔'" />
          </el-form-item>
        </el-form>
      </div>

      <!-- 标注题标准答案工作台（左书卷原文 + 右 Tabs：切分与要素 / 关系 / 论证图示 / 底层文本） -->
      <div v-else v-loading="questionDocLoading">
        <AnnotationAnswerEditor
          :key="(questionForm.id || 'new') + '-' + (questionForm.documentId || 'nodoc')"
          :question-type="questionForm.type"
          :source-text="questionDocText"
          :document-title="questionDocTitle"
          :case-no="questionDocCaseNo"
          :guide-content="questionGuideContent"
          :allow-auto-cut="true"
          v-model:cut="questionForm.standardCut"
          v-model:element="questionForm.standardElement"
          v-model:relation="questionForm.standardRelation"
          v-model:diagram="questionForm.standardDiagram"
          @stats="onQuestionEditorStats"
        />
      </div>
    </div>

    <!-- 底部固定停靠操作栏 -->
    <div class="final-footer">
      <div class="footer-inner">
        <div class="footer-tip">
          {{ OBJECTIVE_TYPES.includes(questionForm.type)
            ? '填好题干、选项与正确答案后点击保存'
            : '左侧点选原文切分，右侧页签完成要素、关系标注及图示预览后保存为标准答案' }}
        </div>
        <div class="footer-btns">
          <el-button @click="questionVisible = false">返回题目池</el-button>
          <el-button type="primary" @click="onSaveQuestion">保存题目（设为标准答案）</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.mb { margin-bottom: 12px; }
.state-stack { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; }
.answer-state { color: var(--faint); font-size: 12px; }
.op-btns { display: flex; flex-wrap: wrap; gap: 2px 10px; }
.op-btns :deep(.el-button) { margin-left: 0; padding: 2px 0; }
.opts { width: 100%; }
.opt-row { display: flex; align-items: center; gap: 6px; margin-bottom: 6px; width: 100%; }
.opt-letter { width: 18px; color: var(--faint); font-size: 13px; }
.opt { margin-bottom: 6px; }
.hint { color: var(--faint); font-size: 12px; line-height: 1.6; margin-top: 4px; }
.impact-tip { margin-bottom: 12px; }
.ai-policy { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
:deep(.col-question-count .cell) { white-space: nowrap; }

/* 移植 FinalView 全页工作台样式 */
.final-page {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 20px 26px 0;
  box-sizing: border-box;
  overflow: hidden;
}
.final-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 0 4px 18px 0;
}
:global(.main:has(.final-page)) {
  overflow: hidden;
  padding: 0;
}
.final-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 12px 16px;
  margin-bottom: 12px;
}
.head-main { min-width: 0; }
.final-title { font-family: var(--font-display); font-size: 18px; font-weight: 700; color: var(--ink); }
.head-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; color: var(--muted); font-size: 12px; margin-top: 6px; }
.head-stats { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.stat-chip { font-size: 12px; color: var(--muted); background: #faf8f3; border: 1px solid var(--line); border-radius: 6px; padding: 4px 8px; }
.stat-chip b { color: var(--ink); font-size: 14px; }

.teacher-meta-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 14px 16px 4px;
  margin-bottom: 12px;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 0 14px;
}
.meta-span-full { grid-column: 1 / -1; }

.final-main.objective-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 18px 22px;
}
.final-footer {
  flex: none;
  position: relative;
  z-index: 6;
  margin: 0 -26px;
  padding: 12px 26px 14px;
  background: var(--paper);
  border-top: 1px solid var(--line);
}
.footer-inner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  /* 右侧预留安全区，避免被右下角“问答与讨论”悬浮按钮遮挡保存按钮 */
  padding: 10px 184px 10px 14px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
}
.footer-tip { font-size: 12px; color: var(--muted); }
.footer-btns { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
@media (max-width: 700px) {
  .final-page { padding: 12px 12px 0; }
  .final-footer { margin: 0 -12px; padding: 10px 12px 0; }
  .footer-inner { padding: 8px 10px 82px; }
}
</style>
