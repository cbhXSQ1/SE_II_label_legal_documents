<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { studentApi } from '@/api'

const route = useRoute()
const exerciseId = computed(() => route.query.exerciseId || '')
const loading = ref(false)
const exercise = ref(null)
const answers = reactive({})
const submitting = ref(false)
const savingDraft = ref(false)
const savedAt = ref('')

const OBJ = ['单选', '多选', '判断']
function isObjective(q) { return OBJ.includes(q.type) }

function buildAnswers() {
  return (exercise.value?.questions || []).map((q) => ({
    questionId: q.id,
    content: Array.isArray(answers[q.id]) ? answers[q.id].join(',') : String(answers[q.id] ?? '')
  }))
}

async function load() {
  if (!exerciseId.value) return
  loading.value = true
  try { exercise.value = await studentApi.exerciseDetail(exerciseId.value) } catch (e) { /* ignore */ } finally { loading.value = false }
}
async function onSaveDraft() {
  if (!exerciseId.value) return
  savingDraft.value = true
  try {
    const r = await studentApi.answerDraft({ exerciseId: exerciseId.value, answers: buildAnswers() })
    savedAt.value = r?.savedAt || new Date().toLocaleString()
    ElMessage.success('草稿已保存')
  } catch (e) { /* ignore */ } finally { savingDraft.value = false }
}
async function onSubmit() {
  const unanswered = (exercise.value?.questions || []).filter((q) => isObjective(q) && (answers[q.id] == null || answers[q.id] === ''))
  if (unanswered.length > 0) { ElMessage.warning('还有未作答题目，请继续作答'); return }
  submitting.value = true
  try {
    const payload = {
      exerciseId: exerciseId.value,
      answers: buildAnswers(),
      requestId: 'req-' + Date.now()
    }
    const r = await studentApi.answerSubmit(payload)
    ElMessage.success('提交成功，得分 ' + r.score)
  } catch (e) { /* ignore */ } finally { submitting.value = false }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">作答：{{ exercise?.name || '' }}</span></template>
    <el-empty v-if="!exercise" description="请从练习任务进入作答" />
    <div v-else>
      <div v-for="q in exercise.questions" :key="q.id" class="q">
        <div class="stem">{{ q.id }}. {{ q.stem }}</div>
        <el-radio-group v-if="q.type === '单选'" v-model="answers[q.id]">
          <el-radio v-for="(o, i) in q.options" :key="i" :value="String(i)">{{ o }}</el-radio>
        </el-radio-group>
        <el-checkbox-group v-else-if="q.type === '多选'" v-model="answers[q.id]">
          <el-checkbox v-for="(o, i) in q.options" :key="i" :value="String(i)">{{ o }}</el-checkbox>
        </el-checkbox-group>
        <el-radio-group v-else-if="q.type === '判断'" v-model="answers[q.id]">
          <el-radio value="正确">正确</el-radio>
          <el-radio value="错误">错误</el-radio>
        </el-radio-group>
        <div v-else class="anno-q">
          <el-tag type="primary" size="small">标注题（切割/要素/关系/图示）</el-tag>
          <el-checkbox :model-value="answers[q.id] === '已标注'" @change="(v) => { answers[q.id] = v ? '已标注' : '' }">已完成标注</el-checkbox>
        </div>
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
.saved-at { color: #909399; font-size: 12px; }</style>
