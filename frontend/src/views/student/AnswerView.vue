<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { studentApi } from '@/api'

const route = useRoute()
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

const SECTION_LABELS = { cut: '切分', element: '要素', relation: '关系', diagram: '图示' }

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
function isObjective(q) { return questionType(q) !== 'other' }
function optionLetter(index) { return String.fromCharCode(65 + index) }

function answerContent(q) {
  const key = questionKey(q)
  if (isAnnotation(q)) {
    const value = annotationAnswers[key] || {}
    const payload = {}
    let filled = false
    for (const section of annotationSections(q)) {
      const tokens = String(value[section] || '')
        .split(/[\n,，;；]+/).map((item) => item.trim()).filter(Boolean)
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
          annotationAnswers[questionKey(q)][section] = Array.isArray(value)
            ? value.join('\n') : String(value || '')
        }
      } catch (e) { /* 草稿不是结构化内容时忽略 */ }
    } else {
      answers[questionKey(q)] = item.content
    }
  }
  if (draft?.savedAt) savedAt.value = String(draft.savedAt).replace('T', ' ').slice(0, 19)
}

async function load() {
  if (!exerciseId.value) return
  loading.value = true
  try {
    exercise.value = await studentApi.exerciseDetail(exerciseId.value)
    for (const q of exercise.value.questions || []) initAnnotation(q)
    const draft = await studentApi.answerDraft(exerciseId.value).catch(() => null)
    if (draft) hydrateDraft(draft)
    startedAt.value = localDateTime()
    startedAtMs.value = Date.now()
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}

async function onSaveDraft() {
  if (!exerciseId.value) return
  savingDraft.value = true
  try {
    const r = await studentApi.answerDraftSave({ exerciseId: exerciseId.value, answers: buildAnswers() })
    savedAt.value = r?.savedAt ? String(r.savedAt).replace('T', ' ').slice(0, 19) : new Date().toLocaleString()
    ElMessage.success('草稿已保存')
  } catch (e) { /* 拦截器已提示 */ } finally { savingDraft.value = false }
}

async function onSubmit() {
  const questions = exercise.value?.questions || []
  const unanswered = questions.filter((q) => !answerContent(q))
  if (unanswered.length > 0) {
    try {
      await ElMessageBox.confirm(
        '以下题目还没有作答：' + unanswered.map((q, index) => index + 1).join('、') + '。仍要提交吗？未作答题目按 0 分。',
        '存在未作答题目',
        { type: 'warning', confirmButtonText: '仍然提交', cancelButtonText: '继续作答' }
      )
    } catch (e) { return }
  }
  submitting.value = true
  try {
    const durationSeconds = Math.max(0, Math.round((Date.now() - startedAtMs.value) / 1000))
    const payload = {
      exerciseId: exerciseId.value,
      answers: buildAnswers(),
      requestId: 'req-' + Date.now(),
      startedAt: startedAt.value,
      durationSeconds
    }
    const r = await studentApi.answerSubmit(payload)
    ElMessage.success('提交成功，得分 ' + r.score)
    if (r.systemFeedback) ElMessage.info(r.systemFeedback)
    await load()
  } catch (e) { /* 拦截器已提示 */ } finally { submitting.value = false }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">作答：{{ exercise?.name || '' }}</span></template>
    <el-empty v-if="!exercise" description="请从练习任务进入作答" />
    <div v-else>
      <div v-for="(q, qi) in exercise.questions" :key="questionKey(q)" class="q">
        <div class="stem">{{ qi + 1 }}. {{ q.stem }}</div>
        <el-radio-group v-if="questionType(q) === 'single'" v-model="answers[questionKey(q)]">
          <el-radio v-for="(o, i) in q.options || []" :key="i" :value="optionLetter(i)">{{ optionLetter(i) }}. {{ o }}</el-radio>
        </el-radio-group>
        <el-checkbox-group v-else-if="questionType(q) === 'multiple'" v-model="answers[questionKey(q)]">
          <el-checkbox v-for="(o, i) in q.options || []" :key="i" :value="optionLetter(i)">{{ optionLetter(i) }}. {{ o }}</el-checkbox>
        </el-checkbox-group>
        <el-radio-group v-else-if="questionType(q) === 'judgement'" v-model="answers[questionKey(q)]">
          <el-radio value="正确">正确</el-radio>
          <el-radio value="错误">错误</el-radio>
        </el-radio-group>
        <div v-else-if="isAnnotation(q)" class="anno-q">
          <el-tag type="primary" size="small">{{ q.type }}（标注题）</el-tag>
          <div v-for="section in annotationSections(q)" :key="section" class="anno-section">
            <div class="anno-label">{{ SECTION_LABELS[section] }}</div>
            <el-input
              v-model="annotationAnswers[questionKey(q)][section]"
              type="textarea"
              :rows="2"
              :placeholder="'每行一个' + SECTION_LABELS[section] + '结果'"
            />
          </div>
        </div>
        <el-input v-else v-model="answers[questionKey(q)]" type="textarea" :rows="3" placeholder="填写作答内容" />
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
        <el-button :loading="savingDraft" @click="onSaveDraft">保存草稿</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">提交</el-button>
        <span v-if="savedAt" class="saved-at">草稿保存于 {{ savedAt }}</span>
      </div>
    </div>
  </el-card>
</template>

<style scoped>.title { font-weight: 600; } .q { padding: 12px 0; border-bottom: 1px dashed #f0f0f0; } .stem { font-weight: 600; margin-bottom: 8px; }
.actions { display: flex; align-items: center; gap: 12px; }
.saved-at { color: #909399; font-size: 12px; }
.anno-q { display: flex; flex-direction: column; gap: 8px; }
.anno-section { display: flex; gap: 10px; align-items: flex-start; }
.anno-label { width: 48px; color: #606266; font-size: 13px; line-height: 32px; }
.standard { margin-top: 8px; }</style>
