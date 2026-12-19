<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter, onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { studentApi, guideApi, aiApi } from '@/api'
import { useAiStore } from '@/store/ai'
import { normalizeGuideContent } from '@/utils/guide'
import GuideDiagramRulesPanel from '@/components/GuideDiagramRulesPanel.vue'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'
import AnnotationAnswerEditor from '@/components/AnnotationAnswerEditor.vue'
import InlineAnswerReview from '@/components/InlineAnswerReview.vue'
import { compareAnnotationAnswers, parseRelationTokens } from '@/utils/annotationAnswer'
import {
  answerStatus,
  answerText,
  differencesOf,
  durationText,
  scoreText
} from '@/utils/teachingPresentation'

const route = useRoute()
const router = useRouter()
const ai = useAiStore()
const exerciseId = computed(() => route.query.exerciseId || '')
const routeAnswerId = computed(() => route.query.answerId || '')
const reviewMode = computed(() => route.query.mode === 'review' || !!routeAnswerId.value)
const loading = ref(false)
const exercise = ref(null)
const activeQuestionIndex = ref(0)
const reviewActiveTab = ref('segEl')
const reviewSummary = ref(null)
const editorStats = ref({ cutCount: 0, elementCount: 0, relationCount: 0, diagramNodeCount: 0 })
const answers = reactive({})
const annotationAnswers = reactive({})
const submitting = ref(false)
const savingDraft = ref(false)
const savedAt = ref('')
const startedAt = ref('')
const startedAtMs = ref(Date.now())
const submittedResult = ref(null)
const guideVisible = ref(false)
const guideContent = ref(normalizeGuideContent(null))
const guideScope = ref('')
const guideLoadError = ref('')
const guideVersion = computed(() => exercise.value?.guideVersion || '')
// 每秒刷新一次，用于截止倒计时
const nowMs = ref(Date.now())
// 记录一次“干净”作答快照：与当前作答不同即视为未保存修改
const cleanSnapshot = ref(JSON.stringify({ answers: {}, annotationAnswers: {} }))

const SECTION_LABELS = { cut: '切分', element: '要素', relation: '关系', diagram: '图示' }
const SECTION_PLACEHOLDERS = {
  cut: '每行一个切分点，例如 10 表示在第 10 个字符后切分',
  element: '每行一个要素结果，例如 e1；具体编码以教师示例为准',
  relation: '每行一个关系，例如 S(P1,P2)',
  diagram: '每行一个图示关系，例如 S(P1,P2)'
}
function sectionPlaceholder(section) {
  return SECTION_PLACEHOLDERS[section] || ('每行一个' + (SECTION_LABELS[section] || '结果'))
}

function localDateTime(date = new Date()) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function questionKey(q) { return q.questionId || q.id }
function questionType(q) {
  const type = String(q.type || '')
  if (type.includes('多选')) return 'multiple'
  if (type.includes('判断')) return 'judgement'
  if (type.includes('单选')) return 'single'
  return 'other'
}
function annotationSections(q) {
  const type = String(q.type || '')
  if (type.includes('综合')) return ['cut', 'element', 'relation', 'diagram']
  if (type.includes('关系')) return ['cut', 'element', 'relation']
  if (type.includes('要素')) return ['cut', 'element']
  if (type.includes('切割') || type.includes('切分')) return ['cut']
  return []
}
function isAnnotation(q) { return annotationSections(q).length > 0 }
function optionLetter(index) { return String.fromCharCode(65 + index) }

// 提交时沿用“按逗号/分号/换行切分”的评阅口径；草稿则保存原始输入，二者互不污染
function annotationTokens(raw, section = '') {
  if (section === 'relation' || section === 'diagram') {
    return parseRelationTokens(raw)
  }
  return String(raw || '').split(/[\n,，;；]+/).map((item) => item.trim()).filter(Boolean)
}
function answerContent(q) {
  const key = questionKey(q)
  if (isAnnotation(q)) {
    const value = annotationAnswers[key] || {}
    const payload = {}
    let filled = false
    for (const section of annotationSections(q)) {
      const tokens = annotationTokens(value[section], section)
      payload[section] = tokens
      if (tokens.length) filled = true
    }
    return filled ? JSON.stringify(payload) : ''
  }
  const value = answers[key]
  return Array.isArray(value) ? value.join(',') : String(value ?? '')
}

function buildAnswers() {
  return (exercise.value?.questions || []).map((q) => ({
    questionId: questionKey(q),
    content: answerContent(q)
  }))
}

// 标注题草稿保留用户原始文本（不切成数组再拼回），避免逗号/换行被改写
function buildDraftAnswers() {
  return (exercise.value?.questions || []).map((q) => {
    if (!isAnnotation(q)) {
      return { questionId: questionKey(q), content: answerContent(q) }
    }
    const value = annotationAnswers[questionKey(q)] || {}
    const payload = {}
    let filled = false
    for (const section of annotationSections(q)) {
      const raw = String(value[section] || '')
      payload[section] = raw
      if (raw.trim()) filled = true
    }
    return { questionId: questionKey(q), content: filled ? JSON.stringify(payload) : '' }
  })
}

function initAnnotation(q) {
  if (!isAnnotation(q)) return
  const key = questionKey(q)
  if (!annotationAnswers[key]) {
    annotationAnswers[key] = { cut: '', element: '', relation: '', diagram: '' }
  }
}

function hydrateDraft(draft) {
  for (const item of draft?.answers || []) {
    const q = (exercise.value?.questions || []).find((question) => questionKey(question) === item.questionId)
    if (!q) continue
    if (isAnnotation(q)) {
      try {
        const parsed = JSON.parse(item.content || '{}')
        for (const section of annotationSections(q)) {
          const value = parsed[section]
          // 旧草稿存的是数组，只能按行还原；新草稿直接保存原始文本
          annotationAnswers[questionKey(q)][section] = Array.isArray(value)
            ? value.join('\n') : String(value || '')
        }
      } catch (e) { /* 草稿不是结构化内容时忽略 */ }
    } else if (questionType(q) === 'multiple') {
      // 多选题草稿按数组还原（后端可能存 "A,B"、["A","B"] 或 ["A","B"] 的 JSON 字符串）
      answers[questionKey(q)] = toChoiceArray(item.content)
    } else {
      answers[questionKey(q)] = item.content
    }
  }
  if (draft?.savedAt) savedAt.value = String(draft.savedAt).replace('T', ' ').slice(0, 19)
}

function toChoiceArray(content) {
  if (Array.isArray(content)) return content.map((item) => String(item))
  const text = String(content == null ? '' : content).trim()
  if (!text) return []
  if (text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text)
      if (Array.isArray(parsed)) return parsed.map((item) => String(item))
    } catch (e) { /* 不是合法 JSON 时按分隔符切分 */ }
  }
  return text.split(/[,，;；\s]+/).map((item) => item.trim()).filter(Boolean)
}

function clearAnswers(questionsList = exercise.value?.questions || []) {
  Object.keys(answers).forEach((key) => delete answers[key])
  Object.keys(annotationAnswers).forEach((key) => delete annotationAnswers[key])
  for (const q of questionsList) initAnnotation(q)
}

function snapshot() {
  return JSON.stringify({ answers, annotationAnswers })
}
function markClean() {
  cleanSnapshot.value = snapshot()
}
const isDirty = computed(() => snapshot() !== cleanSnapshot.value)

const submitted = computed(() => !!submittedResult.value)
const formDisabled = computed(() => submitted.value || overdue.value)
const exerciseModeLabel = computed(() => ({
  EXAM: '考试',
  HOMEWORK: '作业',
  FREE_PRACTICE: '自由练习'
}[String(exercise.value?.mode || 'HOMEWORK').toUpperCase()] || '作业'))
const aiReviewAllowed = computed(() => {
  if (!exercise.value?.aiReviewEnabled) return false
  const timing = String(exercise.value?.aiReviewTiming || 'AFTER_SUBMIT').toUpperCase()
  if (timing === 'ALWAYS') return true
  if (timing === 'AFTER_PUBLISH') return !!exercise.value?.answersPublished
  return submitted.value || !!exercise.value?.submitted
})
const aiReviewBlockedText = computed(() => {
  if (!exercise.value?.aiReviewEnabled) return '本练习未开启 AI 点评'
  const timing = String(exercise.value?.aiReviewTiming || 'AFTER_SUBMIT').toUpperCase()
  if (timing === 'AFTER_PUBLISH' && !exercise.value?.answersPublished) return '教师发布标准答案后才能使用 AI 点评'
  return '提交作答后才能使用 AI 点评'
})

async function askAiReview(q, section = 'cut') {
  if (!exercise.value) return
  const key = questionKey(q)
  const qIndex = questionList.value.findIndex((item) => questionKey(item) === key)
  const displayNo = qIndex >= 0 ? qIndex + 1 : activeQuestionIndex.value + 1
  const submittedItem = submitted.value ? submittedItemOf(q, qIndex >= 0 ? qIndex : activeQuestionIndex.value) : null
  const scopedText = section === 'objective'
    ? `请只解析第 ${displayNo} 题的客观题作答（不要展开其他题目）。`
    : `请只针对第 ${displayNo} 题的「${SECTION_LABELS[section] || section}」部分生成解析，不要展开其他部分。`
  ai.openDrawer()
  await ai.send({
    action: 'STUDENT_CUT_REVIEW',
    targetId: key,
    message: scopedText,
    pageContext: {
      exerciseId: exerciseId.value,
      exerciseName: exercise.value.name,
      mode: exercise.value.mode,
      question: q,
      section,
      sectionLabel: SECTION_LABELS[section] || section,
      published: !!submittedItem?.standardAnswer,
      studentAnswer: submittedItem ? submittedItem.answer : (annotationAnswers[key]?.[section] || ''),
      standardAnswer: submittedItem?.standardAnswer || null,
      submittedResult: submittedResult.value
    }
  })
}
const deadlineDate = computed(() => {
  const raw = exercise.value?.deadline
  if (!raw) return null
  const date = new Date(String(raw).replace(' ', 'T'))
  return Number.isNaN(date.getTime()) ? null : date
})
// 剩余毫秒：以截止时间为准本地实时倒计时，没有截止时间时退回接口返回的剩余秒数
const remainingMs = computed(() => {
  if (deadlineDate.value) return deadlineDate.value.getTime() - nowMs.value
  const seconds = exercise.value?.remainingSeconds
  if (typeof seconds === 'number') return Math.max(0, seconds) * 1000
  return null
})
const overdue = computed(() => {
  if (!exercise.value) return false
  if (remainingMs.value !== null) return remainingMs.value <= 0
  return typeof exercise.value.overdue === 'boolean' ? exercise.value.overdue : false
})
const countdownText = computed(() => {
  if (remainingMs.value === null) return ''
  const total = Math.max(0, Math.floor(remainingMs.value / 1000))
  const pad = (value) => String(value).padStart(2, '0')
  const days = Math.floor(total / 86400)
  const hours = Math.floor((total % 86400) / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = total % 60
  return days > 0
    ? `${days} 天 ${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
    : `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
})
const closingSoon = computed(() => remainingMs.value !== null && remainingMs.value > 0 && remainingMs.value <= 10 * 60 * 1000)
const pageTitle = computed(() => (exercise.value?.name ? `作答：${exercise.value.name}` : '作答'))
const questionList = computed(() => exercise.value?.questions || [])
const currentQuestion = computed(() => questionList.value[activeQuestionIndex.value] || questionList.value[0] || null)
const answeredCount = computed(() => questionList.value.filter((q) => answerContent(q).trim() !== '').length)
function isQuestionFilled(q) {
  return answerContent(q).trim() !== ''
}
function onEditorStats(stats) {
  if (stats) editorStats.value = stats
}
function onReviewSummary(summary) {
  reviewSummary.value = summary
}
function submittedItemOf(q, idx = 0) {
  const items = submittedResult.value?.items || []
  if (!q) return items[idx] || null
  const key = questionKey(q)
  return items.find((item) => item.questionId === key) || items[idx] || null
}
const currentSubmittedItem = computed(() => submittedItemOf(currentQuestion.value, activeQuestionIndex.value))
const reviewSourceText = computed(() => {
  const item = currentSubmittedItem.value
  const q = currentQuestion.value
  return item?.documentReasonText || item?.documentText || q?.documentReasonText || q?.documentText || ''
})
const reviewFullDocText = computed(() => {
  const item = currentSubmittedItem.value
  const q = currentQuestion.value
  return item?.documentText || q?.documentText || ''
})
const reviewDocTitle = computed(() => currentSubmittedItem.value?.documentTitle || currentQuestion.value?.documentTitle || '')
const reviewHasStandard = computed(() => Boolean(currentSubmittedItem.value?.standardAnswer))
const teacherFeedbackText = computed(() => (
  submittedResult.value?.teacherFeedback?.content || submittedResult.value?.teacherFeedback?.text || ''
))
const reviewDimChips = computed(() => {
  const s = reviewSummary.value
  if (!s) return []
  const dims = s.dimensions || {}
  const chips = []
  if (s.hasSource || !dims.relation) {
    chips.push({
      tab: 'segEl',
      label: !s.hasStandard ? `切分：${s.segCount} 段` : (s.cutDiffCount ? `切分：${s.cutDiffCount} 处不同` : '切分：全部一致'),
      cls: !s.hasStandard ? 'pending' : (s.cutDiffCount ? 'diff' : 'match')
    })
  }
  if (dims.element) {
    chips.push({
      tab: 'segEl',
      label: !s.hasStandard ? `要素：${s.segCount} 段` : (s.elDiffCount ? `要素：${s.elDiffCount} 处不同` : '要素：全部一致'),
      cls: !s.hasStandard ? 'pending' : (s.elDiffCount ? 'diff' : 'match')
    })
  }
  if (dims.relation) {
    chips.push({
      tab: 'relation',
      label: !s.hasStandard ? `关系：${s.relCount} 条` : (s.relDiffCount ? `关系：${s.relDiffCount} 处差异` : '关系：全部一致'),
      cls: !s.hasStandard ? 'pending' : (s.relDiffCount ? 'diff' : 'match')
    })
  }
  if (dims.diagram) {
    chips.push({
      tab: 'diagram',
      label: !s.hasStandard ? (s.diagramNodeCount ? '图示：已生成' : '图示：未生成') : (s.hasDiagramDiff ? '图示：结构不同' : '图示：一致'),
      cls: !s.hasStandard ? 'pending' : (s.hasDiagramDiff ? 'diff' : 'match')
    })
  }
  return chips
})
function isQuestionItemWrong(q, idx) {
  const item = submittedItemOf(q, idx)
  if (!item || !item.standardAnswer) return false
  if (isAnnotation(q)) {
    const diff = compareAnnotationAnswers({
      sourceText: item.documentReasonText || item.documentText || q?.documentReasonText || q?.documentText || '',
      studentAnswer: item.answer ?? '',
      standardAnswer: item.standardAnswer ?? '',
      questionType: q?.type || item.type || ''
    })
    return !!diff.summary?.hasAnyDiff
  }
  return differencesOf(item.differences).length > 0
}
function objectiveOptionReview(q, idx) {
  const item = currentSubmittedItem.value
  const letters = toChoiceArray(item?.answer)
  const stdLetters = item?.standardAnswer ? toChoiceArray(item.standardAnswer) : []
  const letter = optionLetter(idx)
  const mine = letters.includes(letter)
  const std = stdLetters.includes(letter)
  if (!item?.standardAnswer) {
    return { cls: mine ? 'selected' : '', tag: mine ? '我的选择' : '', tagCls: 'st-neutral' }
  }
  if (std) return { cls: 'correct', tag: mine ? '✓ 标准答案 · 我的选择' : '✓ 标准答案', tagCls: 'st-ok' }
  if (mine) return { cls: 'wrong', tag: '✗ 我的作答', tagCls: 'st-err' }
  return { cls: '', tag: '', tagCls: '' }
}
function formatSubmitTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}
const standardHint = computed(() => {
  if (exercise.value?.answersPublished) return ''
  if (submittedResult.value?.statusCode === 'GRADED') {
    return '教师尚未发布标准答案；发布后可查看标准答案与差异。'
  }
  return '教师评分并发布答案后可查看标准答案与差异。'
})
const emptyDescription = computed(() => (exerciseId.value
  ? '练习任务不存在或加载失败，请从练习任务列表重新进入'
  : '请选择练习任务'))

function pickLatestSubmitted(list) {
  if (!Array.isArray(list)) return null
  return list
    .filter((item) => item && answerStatus(item).code !== 'IN_PROGRESS'
      && (!item.exerciseId || item.exerciseId === exerciseId.value))
    .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))[0] || null
}

// 把作答详情（逐题明细、系统/教师反馈）合并进提交结果，页面不必再跳作答记录。
function applyDetail(result, detail) {
  if (!detail) return result
  const statusCode = detail.statusCode || answerStatus(detail.answer || {}).code
  return {
    ...result,
    // 待教师批改时后端库存的是占位 0，页面按“未评分”显示“—”。
    score: statusCode === 'PENDING_REVIEW' ? null : (detail.answer?.score ?? result.score),
    statusCode,
    statusLabel: detail.statusLabel || answerStatus(detail.answer || {}).label,
    submittedAt: detail.answer?.submittedAt || result.submittedAt || '',
    systemFeedback: detail.systemFeedback || result.systemFeedback || '',
    items: detail.items || result.items || [],
    differences: detail.differences || result.differences || [],
    teacherFeedback: detail.teacherFeedback || null,
    answerDurationSeconds: detail.answerDurationSeconds ?? detail.timing?.durationSeconds ?? result.answerDurationSeconds
  }
}

async function loadGuideContent() {
  const version = guideVersion.value
  guideScope.value = ''
  guideLoadError.value = ''
  if (!version) {
    guideContent.value = normalizeGuideContent(null)
    guideLoadError.value = '该练习未绑定指南版本，以下为通用说明，请联系教师确认。'
    return
  }
  try {
    const data = await guideApi.content(version, { silent: true })
    guideContent.value = normalizeGuideContent(data)
    guideScope.value = data?.scope || ''
  } catch (e) {
    guideContent.value = normalizeGuideContent(null)
    guideLoadError.value = '指南版本内容加载失败，以下为通用说明；请稍后重试或联系教师。'
  }
}

async function load() {
  ai.cancelSend(false)
  if (!exerciseId.value) {
    await ai.resetToSite()
    exercise.value = null
    submittedResult.value = null
    loading.value = false
    return
  }
  loading.value = true
  submittedResult.value = null
  activeQuestionIndex.value = 0
  try {
    const detail = await studentApi.exerciseDetail(exerciseId.value)
    // 必须先于赋值 exercise.value（或同步紧接）初始化 annotationAnswers，避免 await loadGuideContent() 期间渲染读到 undefined
    clearAnswers(detail?.questions || [])
    exercise.value = detail
    ai.setScope('EXERCISE', exerciseId.value, exercise.value?.name || '')
    await loadGuideContent()
    const history = await studentApi.answers({ exerciseId: exerciseId.value }, { silent: true }).catch(() => null)
    const target = routeAnswerId.value
      ? ((history?.answers || []).find((a) => (a.answerId || a.id) === routeAnswerId.value)
        || { answerId: routeAnswerId.value, id: routeAnswerId.value })
      : pickLatestSubmitted(history?.answers)
    if (target) {
      const answerId = target.answerId || target.id || ''
      const status = answerStatus(target)
      submittedResult.value = {
        answerId,
        score: target.score,
        statusCode: status.code,
        statusLabel: status.label,
        submittedAt: target.submittedAt || '',
        systemFeedback: '',
        items: [],
        differences: [],
        teacherFeedback: null,
        answerDurationSeconds: target.answerDurationSeconds
      }
      if (answerId) {
        const detail = await studentApi.answerDetail(answerId).catch(() => null)
        if (detail) submittedResult.value = applyDetail(submittedResult.value, detail)
      }
      savedAt.value = ''
    } else {
      const draft = await studentApi.answerDraft(exerciseId.value).catch(() => null)
      if (draft) hydrateDraft(draft)
    }
    if (route.query.redo === '1' && !reviewMode.value && submittedResult.value
        && exercise.value?.allowRedo && !overdue.value) {
      startRedo()
    }
    startedAt.value = localDateTime()
    startedAtMs.value = Date.now()
    markClean()
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}

async function persistDraft(silent = false) {
  if (!exerciseId.value || submitted.value || overdue.value || savingDraft.value) return
  const signature = snapshot()
  const answersPayload = buildDraftAnswers()
  savingDraft.value = true
  try {
    const r = await studentApi.answerDraftSave({ exerciseId: exerciseId.value, answers: answersPayload })
    savedAt.value = r?.savedAt ? String(r.savedAt).replace('T', ' ').slice(0, 19) : new Date().toLocaleString()
    // 只把请求发出时的内容标记为已保存，请求期间的新输入仍视为未保存
    cleanSnapshot.value = signature
    if (!silent) ElMessage.success('草稿已保存')
  } catch (e) {
    if (!silent) { /* 拦截器已提示 */ }
  } finally { savingDraft.value = false }
}
function onSaveDraft() { return persistDraft(false) }

async function onSubmit() {
  if (submitting.value || submitted.value) return
  if (overdue.value) {
    ElMessage.warning('该练习已截止，不能提交作答')
    return
  }
  // 从点击开始即加锁，避免确认弹窗期间重复点击造成重复提交
  submitting.value = true
  try {
    const questions = exercise.value?.questions || []
    // 用题目在任务里的真实序号提示，而不是“未答题的第几个”
    const unansweredNumbers = questions
      .map((q, index) => (answerContent(q) ? -1 : index + 1))
      .filter((position) => position > 0)
    if (unansweredNumbers.length > 0) {
      try {
        await ElMessageBox.confirm(
          '第 ' + unansweredNumbers.join('、') + ' 题还没有作答。仍要提交吗？未作答题目按 0 分。',
          '存在未作答题目',
          { type: 'warning', confirmButtonText: '仍然提交', cancelButtonText: '继续作答' }
        )
      } catch (e) { return }
    }
    if (submitted.value) return
    if (overdue.value) { ElMessage.warning('该练习已截止，不能提交作答'); return }
    const durationSeconds = Math.max(0, Math.round((Date.now() - startedAtMs.value) / 1000))
    const payload = {
      exerciseId: exerciseId.value,
      answers: buildAnswers(),
      requestId: 'req-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8),
      startedAt: startedAt.value,
      durationSeconds
    }
    const r = await studentApi.answerSubmit(payload)
    submittedResult.value = {
      answerId: r?.answerId || '',
      score: r?.score,
      statusCode: r?.statusCode,
      statusLabel: r?.statusLabel || r?.status || '已提交',
      submittedAt: r?.timing?.submittedAt || localDateTime(),
      systemFeedback: r?.systemFeedback || '',
      items: r?.items || [],
      differences: r?.differences || [],
      teacherFeedback: null,
      answerDurationSeconds: r?.answerDurationSeconds
    }
    if (r?.answerId) {
      const detail = await studentApi.answerDetail(r.answerId).catch(() => null)
      if (detail) submittedResult.value = applyDetail(submittedResult.value, detail)
    }
    clearAnswers()
    savedAt.value = ''
    markClean()
    ElMessage.success('提交成功，得分 ' + scoreText(submittedResult.value.score))
    if (submittedResult.value.systemFeedback) ElMessage.info(submittedResult.value.systemFeedback)
  } catch (e) { /* 拦截器已提示 */ } finally { submitting.value = false }
}

function startRedo() {
  submittedResult.value = null
  reviewSummary.value = null
  clearAnswers()
  savedAt.value = ''
  startedAt.value = localDateTime()
  startedAtMs.value = Date.now()
  markClean()
  if (route.query.answerId || route.query.mode) {
    router.replace({ path: '/student/answer', query: { exerciseId: exerciseId.value } })
  }
  ElMessage.info('已开始新的作答')
}

function goExercises() {
  router.push('/student/exercises')
}
function goRecords() {
  router.push('/student/records')
}

function answerPageContext() {
  if (ai.scope.type !== 'EXERCISE' || !exerciseId.value || ai.scope.id !== exerciseId.value) return null
  const questions = exercise.value?.questions || []
  const summaries = questions.slice(0, 20).map((q, index) => {
    const key = questionKey(q)
    let answer
    if (isAnnotation(q)) {
      const value = annotationAnswers[key] || {}
      answer = {}
      for (const section of annotationSections(q)) {
        const raw = String(value[section] || '')
        if (raw.trim()) answer[section] = raw.slice(0, 300)
      }
      if (!Object.keys(answer).length) answer = ''
    } else {
      const value = answers[key]
      answer = (Array.isArray(value) ? value.join(',') : String(value ?? '')).slice(0, 300)
    }
    return {
      questionId: key,
      index: index + 1,
      type: q.type || '',
      filled: answerContent(q).trim() !== '',
      answer
    }
  })
  const answeredCount = questions.filter((q) => answerContent(q).trim() !== '').length
  return {
    page: 'answer',
    exerciseId: exerciseId.value,
    exerciseName: exercise.value?.name || '',
    mode: exercise.value?.mode || '',
    guideVersion: guideVersion.value,
    submitted: submitted.value,
    overdue: overdue.value,
    questionCount: questions.length,
    answeredCount,
    questions: summaries,
    submittedResult: submittedResult.value
      ? {
          statusCode: submittedResult.value.statusCode || '',
          statusLabel: submittedResult.value.statusLabel || '',
          score: submittedResult.value.score ?? null
        }
      : undefined
  }
}

function onBeforeUnload(event) {
  if (!isDirty.value || submitted.value || overdue.value) return
  event.preventDefault()
  event.returnValue = ''
  return ''
}

// 站内路由离开提醒：未保存的作答先提示，确认后自动保存草稿再离开
onBeforeRouteLeave(async (to, from, next) => {
  if (!isDirty.value || submitted.value || overdue.value) return next()
  try {
    await ElMessageBox.confirm(
      '当前作答还有未保存的修改，离开本页可能丢失。是否先保存草稿再离开？',
      '离开作答页',
      { type: 'warning', confirmButtonText: '保存并离开', cancelButtonText: '留在本页' }
    )
  } catch (e) {
    return next(false)
  }
  await persistDraft(true)
  next()
})

let autoSaveTimer = null
let tickTimer = null
watch(activeQuestionIndex, () => {
  reviewActiveTab.value = 'segEl'
  reviewSummary.value = null
})
watch([exerciseId, routeAnswerId], ([nextEx, nextAns], [prevEx, prevAns]) => {
  if (nextEx !== prevEx || (nextAns && nextAns !== prevAns)) {
    load()
  }
})
onMounted(() => {
  ai.registerPageContextProvider('answer', answerPageContext)
  load()
  window.addEventListener('beforeunload', onBeforeUnload)
  autoSaveTimer = setInterval(() => {
    if (isDirty.value) persistDraft(true)
  }, 30000)
  tickTimer = setInterval(() => { nowMs.value = Date.now() }, 1000)
})
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', onBeforeUnload)
  if (autoSaveTimer) clearInterval(autoSaveTimer)
  if (tickTimer) clearInterval(tickTimer)
  autoSaveTimer = null
  tickTimer = null
  // 离开页面时兜底自动保存一次，避免 30 秒自动保存间隔内丢失作答
  if (isDirty.value && !submitted.value && !overdue.value) persistDraft(true)
  ai.removePageContextProvider('answer')
  ai.resetToSite()
})
</script>

<template>
  <div v-if="!exercise" class="answer-fallback" v-loading="loading">
    <el-card shadow="never">
      <template #header>
        <div class="head">
          <div>
            <span class="title">{{ pageTitle }}</span>
          </div>
        </div>
      </template>
      <el-skeleton v-if="loading" :rows="6" animated />
      <el-empty v-else :description="emptyDescription">
        <el-button type="primary" @click="router.push('/student/exercises')">去练习任务列表</el-button>
      </el-empty>
    </el-card>
  </div>

  <!-- 工作台布局：作答中与提交后只读复盘共用同一页，不再跳出纯文本页 -->
  <div v-else v-loading="loading" class="final-page">
    <div class="final-scroll">
      <div class="final-head">
        <div class="head-top-row">
          <div class="head-main">
            <div class="final-title">{{ pageTitle }}</div>
            <div v-if="exercise?.description" class="task-desc">{{ exercise.description }}</div>
            <div class="head-meta">
              <template v-if="submitted">
                <el-tag
                  size="small"
                  :type="submittedResult.statusCode === 'PENDING_REVIEW' ? 'warning' : 'success'"
                >
                  {{ submittedResult.statusLabel || '已提交' }}
                </el-tag>
                <span class="score-pill">
                  得分 {{ submittedResult.statusCode === 'PENDING_REVIEW' ? '—' : scoreText(submittedResult.score) }}
                </span>
                <span class="lock-pill">只读查看</span>
                <span>用时：{{ durationText(submittedResult.answerDurationSeconds) }}</span>
                <span v-if="submittedResult.submittedAt">提交：{{ formatSubmitTime(submittedResult.submittedAt) }}</span>
              </template>
              <template v-else>
                <el-tag size="small" :type="overdue ? 'danger' : 'warning'">
                  {{ overdue ? '已截止，只读' : '作答中' }}
                </el-tag>
                <el-tag size="small" :type="String(exercise?.mode || '').toUpperCase() === 'EXAM' ? 'warning' : 'info'">{{ exerciseModeLabel }}</el-tag>
                <span v-if="remainingMs !== null" :class="{ 'text-danger': overdue || closingSoon }">
                  {{ overdue ? '已截止' : '距截止 ' + countdownText }}
                </span>
              </template>
              <span>指南：{{ guideVersion || '未绑定' }}</span>
              <el-button link type="primary" size="small" @click="guideVisible = true">查看要素类型说明</el-button>
            </div>
          </div>

          <div class="head-stats">
            <template v-if="submitted">
              <template v-if="currentQuestion && isAnnotation(currentQuestion) && reviewDimChips.length">
                <button
                  v-for="(chip, ci) in reviewDimChips"
                  :key="ci"
                  type="button"
                  class="dim-chip"
                  :class="chip.cls"
                  @click="reviewActiveTab = chip.tab"
                >
                  {{ chip.label }}
                </button>
              </template>
            </template>
            <template v-else>
              <template v-if="currentQuestion && isAnnotation(currentQuestion)">
                <span class="stat-chip">切分 <b>{{ editorStats.cutCount }}</b> 段</span>
                <span class="stat-chip">要素 <b>{{ editorStats.elementCount }}</b></span>
                <span class="stat-chip">关系 <b>{{ editorStats.relationCount }}</b></span>
                <span class="stat-chip">图示节点 <b>{{ editorStats.diagramNodeCount }}</b></span>
              </template>
              <span class="stat-chip">进度 <b>{{ answeredCount }} / {{ questionList.length }}</b></span>
            </template>
          </div>
        </div>

        <div v-if="submitted && (teacherFeedbackText || submittedResult.statusCode === 'GRADED')" class="feedback-strips">
          <div class="fb-strip fb-teacher">
            <span class="fb-tag">教师反馈</span>
            <span>{{ teacherFeedbackText || '教师还没有填写文字反馈' }}</span>
          </div>
        </div>
        <div v-if="submitted && currentQuestion && !reviewHasStandard" class="unpublished-note">
          {{ standardHint }}
        </div>
      </div>

      <template v-if="!submitted">
        <el-alert
          v-if="overdue"
          class="overdue-tip"
          type="warning"
          show-icon
          :closable="false"
          title="该练习已截止，不能再作答或提交"
          description="如需补交，请联系任课教师重新开放练习任务。已填写的作答不会提交，可联系教师处理。"
        />
        <el-alert
          v-else-if="closingSoon"
          class="overdue-tip"
          type="warning"
          show-icon
          :closable="false"
          :title="'距离截止仅剩 ' + countdownText"
          description="请及时保存草稿并提交，截止后将无法提交作答。"
        />
      </template>

      <!-- 多题切换条 -->
      <div v-if="questionList.length" class="q-switcher">
        <div class="q-pills">
          <span class="q-switcher-label">题目：</span>
          <button
            v-for="(q, idx) in questionList"
            :key="questionKey(q)"
            type="button"
            class="q-pill"
            :class="{ active: activeQuestionIndex === idx }"
            @click="activeQuestionIndex = idx"
          >
            <span v-if="!submitted && isQuestionFilled(q)" class="q-dot-done" />
            <span>{{ idx + 1 }}. {{ q.type || '题目' }}</span>
            <span v-if="submitted && isQuestionItemWrong(q, idx)" class="q-badge-err">有差异</span>
          </button>
        </div>
        <div class="q-actions">
          <template v-if="submitted">
            <el-button size="small" @click="goRecords">返回作答记录</el-button>
            <el-button size="small" @click="goExercises">返回练习列表</el-button>
            <el-button v-if="exercise.allowRedo && !overdue" size="small" type="primary" @click="startRedo">再次作答</el-button>
          </template>
          <el-button v-else size="small" @click="goExercises">返回练习列表</el-button>
        </div>
      </div>

      <template v-if="currentQuestion">
        <!-- 当前题干条 -->
        <div class="stem-banner">
          <span class="stem-badge">第 {{ activeQuestionIndex + 1 }} 题 · {{ currentQuestion.type || '作答题' }}</span>
          <div class="stem-content">{{ currentQuestion.stem }}</div>
        </div>

        <!-- 提交后只读复盘模式 -->
        <template v-if="submitted">
          <InlineAnswerReview
            v-if="isAnnotation(currentQuestion)"
            :key="questionKey(currentQuestion)"
            v-model:active-tab="reviewActiveTab"
            :question-type="currentQuestion.type || ''"
            :source-text="reviewSourceText"
            :full-document-text="reviewFullDocText"
            :document-title="reviewDocTitle"
            :student-answer="currentSubmittedItem?.answer ?? ''"
            :standard-answer="currentSubmittedItem?.standardAnswer ?? null"
            :differences="differencesOf(currentSubmittedItem?.differences)"
            :guide-content="guideContent"
            :ai-review-allowed="aiReviewAllowed"
            :ai-review-blocked-text="aiReviewBlockedText"
            @ask-ai="(sec) => askAiReview(currentQuestion, sec)"
            @summary="onReviewSummary"
          />

          <div v-else class="final-main objective-review-panel">
            <div class="obj-review-head">
              <span
                class="status-pill"
                :class="!reviewHasStandard ? 'st-neutral' : (differencesOf(currentSubmittedItem?.differences).length ? 'st-err' : 'st-ok')"
              >
                {{ !reviewHasStandard ? '已作答' : (differencesOf(currentSubmittedItem?.differences).length ? `作答有误 · 标准答案 ${answerText(currentSubmittedItem?.standardAnswer)}` : '✓ 作答一致') }}
              </span>
              <button
                v-if="aiReviewAllowed"
                type="button"
                class="ai-sec-btn"
                @click="askAiReview(currentQuestion, 'objective')"
              >✨ AI 解析本题</button>
              <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                <button type="button" class="ai-sec-btn disabled" disabled>✨ AI 解析本题</button>
              </el-tooltip>
            </div>

            <div
              v-if="questionType(currentQuestion) === 'single' || questionType(currentQuestion) === 'multiple'"
              class="obj-review-list"
            >
              <div
                v-for="(o, oi) in currentQuestion.options || []"
                :key="oi"
                class="obj-review-row"
                :class="objectiveOptionReview(currentQuestion, oi).cls"
              >
                <div class="obj-review-left">
                  <span class="obj-radio" />
                  <span><b>{{ optionLetter(oi) }}.</b> {{ o }}</span>
                </div>
                <span
                  v-if="objectiveOptionReview(currentQuestion, oi).tag"
                  class="status-pill"
                  :class="objectiveOptionReview(currentQuestion, oi).tagCls"
                >
                  {{ objectiveOptionReview(currentQuestion, oi).tag }}
                </span>
              </div>
            </div>

            <div v-else class="obj-compare-grid">
              <div class="obj-box">
                <div class="obj-label">我的作答</div>
                <div class="obj-val">{{ answerText(currentSubmittedItem?.answer) || '未作答' }}</div>
              </div>
              <div v-if="reviewHasStandard" class="obj-box">
                <div class="obj-label">标准答案</div>
                <div class="obj-val">{{ answerText(currentSubmittedItem?.standardAnswer) }}</div>
              </div>
            </div>
          </div>
        </template>

        <!-- 作答模式 -->
        <template v-else>
          <!-- 标注题：左书卷原文 + 右 Tabs -->
          <div v-if="isAnnotation(currentQuestion)" class="anno-workbench-wrap">
            <el-collapse
              v-if="currentQuestion.documentText && currentQuestion.documentReasonText && currentQuestion.documentText !== currentQuestion.documentReasonText"
              class="full-doc-collapse"
            >
              <el-collapse-item :title="`查看完整文书原文：${currentQuestion.documentTitle || '裁判文书'}`" name="full">
                <div class="doc-text">{{ currentQuestion.documentText }}</div>
              </el-collapse-item>
            </el-collapse>

            <AnnotationAnswerEditor
              v-if="annotationAnswers[questionKey(currentQuestion)]"
              :key="questionKey(currentQuestion)"
              :question-type="currentQuestion.type"
              :source-text="currentQuestion.documentReasonText || currentQuestion.documentText || ''"
              :document-title="currentQuestion.documentTitle || ''"
              :guide-content="guideContent"
              :allow-auto-cut="String(exercise?.mode || 'HOMEWORK').toUpperCase() !== 'EXAM'"
              :show-raw-tab="false"
              :readonly="formDisabled"
              v-model:cut="annotationAnswers[questionKey(currentQuestion)].cut"
              v-model:element="annotationAnswers[questionKey(currentQuestion)].element"
              v-model:relation="annotationAnswers[questionKey(currentQuestion)].relation"
              v-model:diagram="annotationAnswers[questionKey(currentQuestion)].diagram"
              @stats="onEditorStats"
            >
              <template #cut-actions>
                <el-button v-if="aiReviewAllowed" link type="primary" size="small" @click="askAiReview(currentQuestion, 'cut')">AI点评</el-button>
                <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                  <span class="ai-review-disabled">AI点评</span>
                </el-tooltip>
              </template>
            </AnnotationAnswerEditor>
          </div>

          <!-- 客观题：置于暖纸居中卡片 -->
          <div v-else class="final-main objective-panel">
            <el-radio-group v-if="questionType(currentQuestion) === 'single'" v-model="answers[questionKey(currentQuestion)]" :disabled="formDisabled" class="obj-option-group">
              <el-radio v-for="(o, i) in currentQuestion.options || []" :key="i" :value="optionLetter(i)" class="obj-option-item">
                {{ optionLetter(i) }}. {{ o }}
              </el-radio>
            </el-radio-group>
            <el-checkbox-group v-else-if="questionType(currentQuestion) === 'multiple'" v-model="answers[questionKey(currentQuestion)]" :disabled="formDisabled" class="obj-option-group">
              <el-checkbox v-for="(o, i) in currentQuestion.options || []" :key="i" :value="optionLetter(i)" class="obj-option-item">
                {{ optionLetter(i) }}. {{ o }}
              </el-checkbox>
            </el-checkbox-group>
            <el-radio-group v-else-if="questionType(currentQuestion) === 'judgement'" v-model="answers[questionKey(currentQuestion)]" :disabled="formDisabled" class="obj-option-group">
              <el-radio value="正确" class="obj-option-item">正确</el-radio>
              <el-radio value="错误" class="obj-option-item">错误</el-radio>
            </el-radio-group>
            <el-input
              v-else
              v-model="answers[questionKey(currentQuestion)]"
              type="textarea"
              :rows="5"
              :disabled="formDisabled"
              placeholder="填写作答内容"
            />
          </div>

          <el-alert
            v-if="currentQuestion.standardAnswer"
            class="standard"
            type="success"
            :closable="false"
            :title="'标准答案：' + currentQuestion.standardAnswer"
          />
        </template>
      </template>
    </div>

    <!-- 底部固定停靠操作栏（仅作答中显示，只读复盘不留底栏） -->
    <div v-if="!submitted" class="final-footer">
      <div class="footer-inner">
        <div class="footer-status">
          <span v-if="overdue" class="saved-at">练习已截止，提交与修改已禁用</span>
          <span v-else-if="savedAt" class="saved-at">草稿保存于 {{ savedAt }}</span>
          <span v-else class="saved-at">共 {{ questionList.length }} 题 · 已作答 {{ answeredCount }} 题</span>
        </div>
        <div class="footer-btns">
          <el-button v-if="activeQuestionIndex > 0" @click="activeQuestionIndex -= 1">上一题</el-button>
          <el-button v-if="activeQuestionIndex < questionList.length - 1" @click="activeQuestionIndex += 1">下一题</el-button>
          <el-button :loading="savingDraft" :disabled="formDisabled" @click="onSaveDraft">保存草稿</el-button>
          <el-button type="primary" :loading="submitting" :disabled="formDisabled" @click="onSubmit">提交</el-button>
        </div>
      </div>
    </div>
  </div>

  <el-dialog v-model="guideVisible" :title="`要素类型说明${guideVersion ? `（${guideVersion}）` : ''}`" width="min(760px, 94vw)">
    <el-alert
      v-if="guideLoadError"
      type="warning"
      :closable="false"
      show-icon
      class="mb"
      :title="guideLoadError"
    />
    <p v-else class="guide-scope">
      <b>适用范围：</b>{{ guideScope || '—' }}
    </p>
    <el-tabs>
      <el-tab-pane label="完整指南" lazy>
        <div style="max-height: 360px; overflow: auto;">
          <GuideDocumentPreview :version="guideVersion" />
        </div>
      </el-tab-pane>
      <el-tab-pane :label="`非命题要素（${guideContent.nonProps.length}）`">
        <el-table :data="guideContent.nonProps" size="small" max-height="320">
          <el-table-column prop="code" label="代码" width="90" />
          <el-table-column prop="name" label="名称" width="130" />
          <el-table-column prop="description" label="说明" min-width="280" />
        </el-table>
      </el-tab-pane>
      <el-tab-pane :label="`命题要素（${guideContent.props.length}）`">
        <el-table :data="guideContent.props" size="small" max-height="320">
          <el-table-column prop="code" label="代码" width="90" />
          <el-table-column prop="name" label="名称" width="150" />
          <el-table-column prop="description" label="说明" min-width="280" />
        </el-table>
      </el-tab-pane>
      <el-tab-pane :label="`关系（${guideContent.relations.length}）`">
        <el-table :data="guideContent.relations" size="small" max-height="320">
          <el-table-column prop="code" label="代码" width="70" />
          <el-table-column prop="name" label="名称" width="110" />
          <el-table-column label="方向 / 说明" min-width="320">
            <template #default="{ row }">{{ row.description }}（{{ row.arrow ? '箭头指向被作用命题' : '无箭头' }}）</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="图示规则">
        <div style="max-height: 340px; overflow: auto;">
          <GuideDiagramRulesPanel :rules="guideContent.diagramRules" />
        </div>
      </el-tab-pane>
    </el-tabs>
    <template #footer>
      <el-button type="primary" @click="guideVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.answer-fallback { width: 100%; }
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.task-desc { color: var(--muted); font-size: 12px; line-height: 1.6; margin-top: 4px; max-width: 680px; }
.saved-at { color: var(--faint); font-size: 12px; }
.text-danger { color: #dc2626; font-weight: 600; }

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
.head-top-row {
  width: 100%;
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
}
.final-head {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 12px 16px;
  margin-bottom: 12px;
}
.score-pill {
  display: inline-flex;
  align-items: center;
  padding: 1px 9px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  background: #1f1d1a;
  color: #fff;
}
.lock-pill {
  display: inline-flex;
  align-items: center;
  padding: 1px 9px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  background: #f1ede4;
  color: #4b4438;
  border: 1px solid #dfd8ca;
}
.dim-chip {
  appearance: none;
  cursor: pointer;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  border: 1px solid transparent;
}
.dim-chip.diff { background: #fff5f5; color: #b91c1c; border-color: #fecaca; }
.dim-chip.match { background: #f1faf4; color: #15803d; border-color: #b7dfc4; }
.dim-chip.pending { background: #f1ede4; color: #57534e; border-color: #dfd8ca; }
.feedback-strips {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed var(--line);
}
.fb-strip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 12.5px;
}
.fb-teacher { background: #f1faf4; border: 1px solid #b7dfc4; color: #14532d; }
.fb-tag {
  flex: none;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 11.5px;
  background: #dcfce7;
  color: #166534;
}
.unpublished-note {
  margin-top: 10px;
  padding: 8px 12px;
  border-radius: 8px;
  background: #f8f6f0;
  border: 1px solid #e2dacb;
  font-size: 12.5px;
  color: var(--muted);
}
.q-actions { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.q-badge-err {
  font-size: 11px;
  padding: 0 6px;
  border-radius: 999px;
  background: #fee2e2;
  color: #991b1b;
}
.q-pill.active .q-badge-err { background: #ef4444; color: #fff; }
.final-main.objective-review-panel {
  max-width: 820px;
  margin: 0 auto;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 18px 20px;
}
.obj-review-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.obj-review-list { display: flex; flex-direction: column; gap: 10px; }
.obj-review-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 9px;
  border: 1px solid var(--line);
  background: #fff;
}
.obj-review-row.selected { background: #faf8f3; border-color: #c8bc9f; }
.obj-review-row.correct { background: #f1faf4; border-color: #b7dfc4; }
.obj-review-row.wrong { background: #fff5f5; border-color: #fecaca; }
.obj-review-left { display: flex; align-items: center; gap: 10px; }
.obj-radio {
  width: 16px;
  height: 16px;
  border-radius: 50%;
  border: 2px solid #a8a29e;
  display: inline-grid;
  place-items: center;
  flex: none;
}
.obj-review-row.selected .obj-radio { border-color: #1b1a17; }
.obj-review-row.selected .obj-radio::after { content: ""; width: 8px; height: 8px; border-radius: 50%; background: #1b1a17; }
.obj-review-row.correct .obj-radio { border-color: #15803d; }
.obj-review-row.correct .obj-radio::after { content: ""; width: 8px; height: 8px; border-radius: 50%; background: #15803d; }
.obj-review-row.wrong .obj-radio { border-color: #b91c1c; }
.obj-review-row.wrong .obj-radio::after { content: ""; width: 8px; height: 8px; border-radius: 50%; background: #b91c1c; }
.obj-compare-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 10px; }
.obj-box { border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; background: #faf8f3; }
.obj-label { font-size: 12px; font-weight: 600; color: var(--muted); margin-bottom: 4px; }
.obj-val { font-size: 13.5px; color: var(--ink); word-break: break-word; }
.ai-sec-btn {
  appearance: none;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 12px;
  border-radius: 8px;
  border: 1px solid #d7c3a8;
  background: #faf3e8;
  color: #6b4219;
  font-size: 12.5px;
  font-weight: 600;
}
.ai-sec-btn:hover:not(:disabled) { background: #f3e6d3; }
.ai-sec-btn.disabled { opacity: 0.55; cursor: not-allowed; }
.status-pill { display: inline-block; font-size: 11.5px; font-weight: 700; padding: 2px 8px; border-radius: 999px; white-space: nowrap; }
.st-ok { background: #dcfce7; color: #166534; }
.st-err { background: #fee2e2; color: #991b1b; }
.st-neutral { background: #f1ede4; color: #57534e; }
.head-main { min-width: 0; }
.final-title { font-family: var(--font-display); font-size: 18px; font-weight: 700; color: var(--ink); }
.head-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; color: var(--muted); font-size: 12px; margin-top: 6px; }
.head-stats { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.stat-chip { font-size: 12px; color: var(--muted); background: #faf8f3; border: 1px solid var(--line); border-radius: 6px; padding: 4px 8px; }
.stat-chip b { color: var(--ink); font-size: 14px; }

.q-switcher {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 14px;
  margin-bottom: 12px;
}
.q-pills { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.q-switcher-label { font-size: 12px; font-weight: 600; color: var(--muted); }
.q-pill {
  appearance: none;
  border: 1px solid var(--line-strong);
  background: #fff;
  color: var(--ink);
  padding: 5px 12px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.q-pill:hover { background: #faf8f3; border-color: var(--ink); }
.q-pill.active { background: var(--ink); color: #fff; border-color: var(--ink); }
.q-dot-done { width: 7px; height: 7px; border-radius: 50%; background: #22c55e; display: inline-block; }

.stem-banner {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 12px 16px;
  margin-bottom: 12px;
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}
.stem-badge {
  flex: none;
  font-size: 12px;
  font-weight: 700;
  color: var(--accent);
  background: #faf5ea;
  border: 1px solid #ead8b8;
  border-radius: 6px;
  padding: 2px 8px;
}
.stem-content { font-weight: 600; font-size: 14.5px; color: var(--ink); line-height: 1.6; }

.anno-workbench-wrap { display: flex; flex-direction: column; gap: 10px; }
.full-doc-collapse { border: 1px solid var(--line); border-radius: 10px; padding: 0 14px; background: #fff; }
.doc-text { white-space: pre-wrap; word-break: break-word; color: var(--ink-2); font-size: 13px; line-height: 1.7; }

.final-main.objective-panel {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 18px 22px;
}
.obj-option-group { display: flex; flex-direction: column; align-items: flex-start; gap: 10px; width: 100%; }
.obj-option-item {
  width: 100%;
  margin-right: 0;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #faf8f3;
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
  /* 右侧预留安全区，避免被右下角“问答与讨论”悬浮按钮遮挡提交按钮 */
  padding: 10px 184px 10px 14px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
}
.footer-btns { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }

.guide-scope { color: var(--muted); font-size: 13px; margin: 0 0 10px; }
.mb { margin-bottom: 12px; }
.ai-review-disabled { color: var(--faint); font-size: 11px; cursor: help; }
.standard { margin-top: 10px; }
.overdue-tip { margin-bottom: 12px; }
.submit-summary { display: flex; flex-direction: column; gap: 6px; max-width: 760px; margin: 0 auto 14px; color: var(--muted); text-align: left; }
.question-block { border: 1px solid #ebeef5; border-radius: 6px; padding: 12px; margin-bottom: 12px; }
.question-head { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 8px; }
.question-title { font-weight: 600; }
.question-score { margin-left: auto; color: var(--muted); }
.score-note { color: var(--faint); font-size: 12px; }
.question-line { margin-bottom: 6px; color: var(--ink-2); white-space: pre-wrap; word-break: break-word; }
.diff-table { margin-top: 6px; }
.no-diff { color: var(--faint); font-size: 12px; }
@media (max-width: 700px) {
  .final-page { padding: 12px 12px 0; }
  .final-footer { margin: 0 -12px; padding: 10px 12px 0; }
  .footer-inner { padding: 8px 10px 82px; }
}
</style>
