<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter, onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { studentApi, guideApi, aiApi } from '@/api'
import { useAiStore } from '@/store/ai'
import { normalizeGuideContent } from '@/utils/guide'
import GuideDiagramRulesPanel from '@/components/GuideDiagramRulesPanel.vue'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'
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
const loading = ref(false)
const exercise = ref(null)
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
function annotationTokens(raw) {
  return String(raw || '').split(/[\n,，;；]+/).map((item) => item.trim()).filter(Boolean)
}
function answerContent(q) {
  const key = questionKey(q)
  if (isAnnotation(q)) {
    const value = annotationAnswers[key] || {}
    const payload = {}
    let filled = false
    for (const section of annotationSections(q)) {
      const tokens = annotationTokens(value[section])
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

function clearAnswers() {
  Object.keys(answers).forEach((key) => delete answers[key])
  Object.keys(annotationAnswers).forEach((key) => delete annotationAnswers[key])
  for (const q of exercise.value?.questions || []) initAnnotation(q)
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
  ai.openDrawer()
  await ai.send({
    action: 'STUDENT_CUT_REVIEW',
    targetId: key,
    pageContext: {
      exerciseId: exerciseId.value,
      exerciseName: exercise.value.name,
      mode: exercise.value.mode,
      question: q,
      section,
      studentAnswer: annotationAnswers[key]?.[section] || '',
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
  try {
    exercise.value = await studentApi.exerciseDetail(exerciseId.value)
    ai.setScope('EXERCISE', exerciseId.value, exercise.value?.name || '')
    await loadGuideContent()
    clearAnswers()
    const history = await studentApi.answers({ exerciseId: exerciseId.value }, { silent: true }).catch(() => null)
    const latest = pickLatestSubmitted(history?.answers)
    if (latest) {
      const answerId = latest.answerId || latest.id || ''
      const status = answerStatus(latest)
      submittedResult.value = {
        answerId,
        score: latest.score,
        statusCode: status.code,
        statusLabel: status.label,
        systemFeedback: '',
        items: [],
        differences: [],
        teacherFeedback: null,
        answerDurationSeconds: latest.answerDurationSeconds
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
    if (route.query.redo === '1' && submittedResult.value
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
  clearAnswers()
  savedAt.value = ''
  startedAt.value = localDateTime()
  startedAtMs.value = Date.now()
  markClean()
  ElMessage.info('已开始新的作答')
}

function goExercises() {
  router.push('/student/exercises')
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
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <div>
          <span class="title">{{ pageTitle }}</span>
          <div v-if="exercise?.description" class="task-desc">{{ exercise.description }}</div>
        </div>
        <el-tag
          v-if="exercise && !submitted && remainingMs !== null"
          size="small"
          :type="overdue ? 'danger' : closingSoon ? 'warning' : 'info'"
        >
          {{ overdue ? '已截止' : '距截止 ' + countdownText }}
        </el-tag>
      </div>
    </template>
    <el-empty v-if="!exercise" :description="emptyDescription">
      <el-button type="primary" @click="router.push('/student/exercises')">去练习任务列表</el-button>
    </el-empty>
    <div v-else-if="submitted">
      <el-result icon="success" title="已提交" :sub-title="`${submittedResult.statusCode === 'GRADED' ? '教师评分' : '得分'} ${scoreText(submittedResult.score)} · ${submittedResult.statusLabel}`">
        <template #extra>
          <el-button v-if="aiReviewAllowed" type="primary" plain @click="askAiReview({ id: 'submitted', type: '综合标注' }, 'cut')">AI点评本次作答</el-button>
          <el-button v-if="exercise.allowRedo && !overdue" type="primary" @click="startRedo">再次作答</el-button>
          <el-button @click="goExercises">返回练习列表</el-button>
        </template>
      </el-result>
      <div class="submit-summary">
        <span><b>系统反馈：</b>{{ submittedResult.systemFeedback || '—' }}</span>
        <span><b>教师反馈：</b>{{ submittedResult.teacherFeedback?.content || submittedResult.teacherFeedback?.text || '教师还没有填写反馈' }}</span>
        <span><b>本次用时：</b>{{ durationText(submittedResult.answerDurationSeconds) }}</span>
        <span v-if="submittedResult.statusCode === 'GRADED'" class="score-note">逐题分数为自动比对结果，最终得分以教师评分为准。</span>
      </div>
      <div v-for="(item, index) in submittedResult.items || []" :key="item.questionId || index" class="question-block">
        <div class="question-head">
          <span class="question-title">{{ index + 1 }}. {{ item.stem || item.questionId || '题目' }}</span>
          <el-tag v-if="item.type" size="small" type="info">{{ item.type }}</el-tag>
          <span class="question-score">自动比对：{{ item.standardAnswer ? scoreText(item.score) + (item.score == null ? '' : ' 分') : '标准答案未发布，暂不可比对' }}</span>
        </div>
        <div class="question-line"><b>本次作答：</b>{{ answerText(item.answer) }}</div>
        <div class="question-line">
          <b>标准答案：</b>{{ item.standardAnswer ? answerText(item.standardAnswer) : standardHint }}
        </div>
        <el-table
          v-if="differencesOf(item.differences).length"
          :data="differencesOf(item.differences)"
          size="small"
          border
          class="diff-table"
        >
          <el-table-column prop="type" label="类型" width="100" />
          <el-table-column prop="object" label="对象" width="120" />
          <el-table-column prop="standard" label="标准" min-width="140" />
          <el-table-column prop="student" label="学生" min-width="140" />
          <el-table-column prop="note" label="说明" min-width="160" />
        </el-table>
        <div v-else class="no-diff">{{ item.standardAnswer ? '无差异' : standardHint }}</div>
      </div>
    </div>
    <div v-else>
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
      <div v-for="(q, qi) in exercise.questions" :key="questionKey(q)" class="q">
        <div class="stem">{{ qi + 1 }}. {{ q.stem }}</div>
        <el-radio-group v-if="questionType(q) === 'single'" v-model="answers[questionKey(q)]" :disabled="formDisabled">
          <el-radio v-for="(o, i) in q.options || []" :key="i" :value="optionLetter(i)">{{ optionLetter(i) }}. {{ o }}</el-radio>
        </el-radio-group>
        <el-checkbox-group v-else-if="questionType(q) === 'multiple'" v-model="answers[questionKey(q)]" :disabled="formDisabled">
          <el-checkbox v-for="(o, i) in q.options || []" :key="i" :value="optionLetter(i)">{{ optionLetter(i) }}. {{ o }}</el-checkbox>
        </el-checkbox-group>
        <el-radio-group v-else-if="questionType(q) === 'judgement'" v-model="answers[questionKey(q)]" :disabled="formDisabled">
          <el-radio value="正确">正确</el-radio>
          <el-radio value="错误">错误</el-radio>
        </el-radio-group>
        <div v-else-if="isAnnotation(q)" class="anno-q">
          <div class="anno-head">
            <el-tag type="primary" size="small">{{ q.type }}（标注题）</el-tag>
            <span class="guide-version">指南 {{ guideVersion || '未绑定' }}</span>
        <el-tag size="small" type="info">{{ exerciseModeLabel }}</el-tag>
            <el-button link type="primary" size="small" @click="guideVisible = true">查看要素类型说明</el-button>
          </div>
          <div class="anno-layout">
            <div class="doc-panel">
              <div class="doc-title">{{ q.documentTitle || '裁判文书原文' }}</div>
              <div class="doc-text">{{ q.documentText || '未关联文书原文，请联系教师补充。' }}</div>
              <div v-if="q.documentReasonText" class="doc-reason">
                <b>裁判理由：</b>{{ q.documentReasonText }}
              </div>
            </div>
            <div class="anno-sections">
              <div v-for="section in annotationSections(q)" :key="section" class="anno-section">
                <div class="anno-label">
                  {{ SECTION_LABELS[section] }}
                  <div v-if="section === 'cut'" class="ai-review-link">
                    <el-button v-if="aiReviewAllowed" link type="primary" size="small" @click="askAiReview(q, section)">AI点评</el-button>
                    <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                      <span class="ai-review-disabled">AI点评</span>
                    </el-tooltip>
                  </div>
                </div>
                <el-input
                  v-model="annotationAnswers[questionKey(q)][section]"
                  type="textarea"
                  :rows="2"
                  :disabled="formDisabled"
                  :placeholder="sectionPlaceholder(section)"
                />
              </div>
            </div>
          </div>
        </div>
        <el-input
          v-else
          v-model="answers[questionKey(q)]"
          type="textarea"
          :rows="3"
          :disabled="formDisabled"
          placeholder="填写作答内容"
        />
        <el-alert
          v-if="q.standardAnswer"
          class="standard"
          type="success"
          :closable="false"
          :title="'标准答案：' + q.standardAnswer"
        />
      </div>
      <el-divider />
      <div class="actions">
        <el-button :loading="savingDraft" :disabled="formDisabled" @click="onSaveDraft">保存草稿</el-button>
        <el-button type="primary" :loading="submitting" :disabled="formDisabled" @click="onSubmit">提交</el-button>
        <span v-if="overdue" class="saved-at">练习已截止，提交与修改已禁用</span>
        <span v-else-if="savedAt" class="saved-at">草稿保存于 {{ savedAt }}</span>
      </div>
    </div>
  </el-card>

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
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.task-desc { color: var(--muted); font-size: 12px; line-height: 1.6; margin-top: 4px; max-width: 620px; }
.q { padding: 12px 0; border-bottom: 1px dashed #f0f0f0; }
.stem { font-weight: 600; margin-bottom: 8px; }
.actions { display: flex; align-items: center; gap: 12px; }
.saved-at { color: var(--faint); font-size: 12px; }
.anno-q { display: flex; flex-direction: column; gap: 8px; }
.anno-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.guide-version { color: var(--faint); font-size: 12px; }
.guide-scope { color: var(--muted); font-size: 13px; margin: 0 0 10px; }
.mb { margin-bottom: 12px; }
.anno-layout { display: flex; gap: 12px; align-items: stretch; }
.doc-panel {
  flex: 1 1 46%;
  min-width: 240px;
  max-height: 320px;
  overflow: auto;
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  background: #fafafa;
}
.doc-title { font-weight: 600; margin-bottom: 6px; }
.doc-text { white-space: pre-wrap; word-break: break-word; color: var(--ink-2); font-size: 13px; line-height: 1.7; }
.doc-reason { margin-top: 8px; color: var(--muted); font-size: 13px; white-space: pre-wrap; }
.anno-sections { flex: 1 1 54%; display: flex; flex-direction: column; gap: 8px; }
.anno-section { display: flex; gap: 10px; align-items: flex-start; }
.anno-label { width: 58px; color: var(--muted); font-size: 13px; line-height: 32px; }
.ai-review-link { margin-top: -2px; }
.ai-review-disabled { color: var(--faint); font-size: 11px; cursor: help; }
.standard { margin-top: 8px; }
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
  .anno-layout { flex-direction: column; }
  .doc-panel { max-height: 220px; }
}
</style>
