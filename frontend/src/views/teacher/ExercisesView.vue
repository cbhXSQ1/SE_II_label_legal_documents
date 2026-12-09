<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi, guideApi } from '@/api'
import { QUESTION_TYPES } from '@/utils/dict'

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
    { key: 'element', formKey: 'standardElement', label: '标准要素', placeholder: '每行一个要素，如：e1' },
    { key: 'relation', formKey: 'standardRelation', label: '标准关系', placeholder: '每行一个关系，如：S(P1,P2)' },
    { key: 'diagram', formKey: 'standardDiagram', label: '标准图示', placeholder: '每行一个图示结构，如：S(P1,P2)' }
  ]
}

const loading = ref(false)
const exercises = ref([])
const questions = ref([])
const activeTab = ref('exercises')

const exerciseVisible = ref(false)
const classes = ref([])
const points = ref([])
const exerciseForm = reactive({ id: '', name: '', description: '', deadline: '', allowRedo: true, guideVersion: '', classId: '', questionIds: [] })

const questionVisible = ref(false)
const questionForm = reactive({
  id: '', type: '单选', stem: '', guideVersion: 'v1.2', difficulty: '中', pointIds: [], options: ['', ''], answer: '',
  standardCut: '', standardElement: '', standardRelation: '', standardDiagram: ''
})

function standardFields(type) {
  return STANDARD_FIELDS[type] || []
}

function splitStandard(value) {
  return (value || '').split(/\r?\n/).map((v) => v.trim()).filter(Boolean)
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

async function load() {
  loading.value = true
  try {
    const [e, q, c, p] = await Promise.all([
      teacherApi.exercises(),
      teacherApi.questions(),
      teacherApi.classes().catch(() => []),
      teacherApi.points({ page: 1, size: 200 }).catch(() => ({ records: [] }))
    ])
    exercises.value = e.records || []
    questions.value = q.records || []
    classes.value = c || []
    points.value = p.records || []
  } catch (err) { /* ignore */ } finally { loading.value = false }
}

async function openExercise(row = null) {
  // 按钮 @click 可能把 MouseEvent 传进来，这里统一兜底为“新建”
  if (!row || typeof row !== 'object' || row instanceof Event) row = null
  const g = await guideApi.list().catch(() => ({ versions: [] }))
  Object.assign(exerciseForm, {
    id: row?.exerciseId || row?.id || '',
    name: row?.name || '',
    description: row?.description || '',
    deadline: row?.deadline ? String(row.deadline).replace('T', ' ').slice(0, 19) : '',
    allowRedo: row ? !!row.allowRedo : true,
    guideVersion: row?.guideVersion || g.versions[0]?.version || '',
    classId: row?.classId || classes.value[0]?.classId || '',
    questionIds: row?.questionIds || []
  })
  exerciseVisible.value = true
}
async function onSaveExercise(publish = true) {
  if (!exerciseForm.name) { ElMessage.warning('请填写任务名称'); return }
  if (!exerciseForm.classId) { ElMessage.warning('请选择发布班级'); return }
  if (publish) {
    if (!exerciseForm.deadline) { ElMessage.warning('请选择截止时间，截止时间不能为空'); return }
    if (exerciseForm.questionIds.length === 0) { ElMessage.warning('请至少选择一道题目'); return }
  }
  await teacherApi.saveExercise({ ...exerciseForm, publish })
  ElMessage.success(publish ? '已发布' : '草稿已保存')
  exerciseVisible.value = false
  load()
}

async function toggleAnswers(row) {
  const published = !row.answersPublished
  await teacherApi.publishAnswers({ exerciseId: row.exerciseId, published })
  ElMessage.success(published ? '标准答案已发布' : '已取消发布标准答案')
  load()
}

function openQuestion() {
  Object.assign(questionForm, {
    id: '', type: '单选', stem: '', guideVersion: 'v1.2', difficulty: '中', pointIds: [], options: ['', ''], answer: '',
    standardCut: '', standardElement: '', standardRelation: '', standardDiagram: ''
  })
  questionVisible.value = true
}
async function onSaveQuestion() {
  if (!questionForm.stem || !questionForm.stem.trim()) { ElMessage.warning('请填写题干'); return }
  if (!questionForm.pointIds || questionForm.pointIds.length === 0) { ElMessage.warning('请至少关联一个知识点'); return }
  const answer = (questionForm.answer || '').trim()
  if (OBJECTIVE_TYPES.includes(questionForm.type)) {
    if (!answer) { ElMessage.warning('请填写正确答案'); return }
    if (CHOICE_TYPES.includes(questionForm.type)) {
      const options = filledOptions()
      if (options.length < 2) { ElMessage.warning('单选/多选题至少需要两个非空选项'); return }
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
    guideVersion: questionForm.guideVersion,
    difficulty: questionForm.difficulty,
    pointIds: questionForm.pointIds,
    options: OBJECTIVE_TYPES.includes(questionForm.type) ? filledOptions() : [],
    answer,
    standard: buildStandard()
  }
  await teacherApi.saveQuestion(payload)
  ElMessage.success('已保存')
  questionVisible.value = false
  load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <el-tabs v-model="activeTab">
      <el-tab-pane label="练习任务" name="exercises">
        <div class="mb"><el-button type="primary" @click="openExercise()">新建练习任务</el-button></div>
        <el-table :data="exercises" empty-text="暂无练习任务">
          <el-table-column prop="name" label="任务名称" min-width="180" />
          <el-table-column prop="guideVersion" label="指南版本" width="100" />
          <el-table-column label="截止时间" width="160">
            <template #default="{ row }">{{ formatTime(row.deadline) }}</template>
          </el-table-column>
          <el-table-column label="题目数" width="90">
            <template #default="{ row }">{{ (row.questionIds || []).length }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="90" />
          <el-table-column label="答案状态" width="100">
            <template #default="{ row }">{{ row.answersPublished ? '已发布' : '未发布' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="220">
            <template #default="{ row }">
              <el-button link type="primary" @click="openExercise(row)">修改</el-button>
              <el-button link type="primary" @click="toggleAnswers(row)">
                {{ row.answersPublished ? '取消发布答案' : '发布答案' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="题目池" name="questions">
        <div class="mb"><el-button type="primary" @click="openQuestion">新建题目</el-button></div>
        <el-table :data="questions" empty-text="暂无题目">
          <el-table-column prop="stem" label="题干" min-width="260" />
          <el-table-column label="题型" width="100">
            <template #default="{ row }">{{ (QUESTION_TYPES.find((t) => t.code === row.type) || {}).name || row.type }}</template>
          </el-table-column>
          <el-table-column prop="difficulty" label="难度" width="70" />
          <el-table-column prop="version" label="版本" width="70" />
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </el-card>

  <el-dialog v-model="exerciseVisible" :title="exerciseForm.id ? '修改练习任务' : '新建练习任务'" width="560px">
    <el-form label-width="90px">
      <el-form-item label="任务名称"><el-input v-model="exerciseForm.name" /></el-form-item>
      <el-form-item label="任务说明"><el-input v-model="exerciseForm.description" type="textarea" /></el-form-item>
      <el-form-item label="发布班级">
        <el-select v-model="exerciseForm.classId" style="width: 100%;" placeholder="请选择班级">
          <el-option v-for="c in classes" :key="c.classId" :label="c.name || c.classCode" :value="c.classId" />
        </el-select>
      </el-form-item>
      <el-form-item label="截止时间" required>
        <el-date-picker v-model="exerciseForm.deadline" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="请选择截止时间" style="width: 100%;" />
      </el-form-item>
      <el-form-item label="允许重做"><el-switch v-model="exerciseForm.allowRedo" /></el-form-item>
      <el-form-item label="选择题目">
        <el-select v-model="exerciseForm.questionIds" multiple collapse-tags style="width: 100%;">
          <el-option v-for="q in questions" :key="q.questionId || q.id" :label="(q.questionId || q.id) + ' ' + q.stem" :value="q.questionId || q.id" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="exerciseVisible = false">取消</el-button>
      <el-button @click="onSaveExercise(false)">保存草稿</el-button>
      <el-button type="primary" @click="onSaveExercise(true)">发布</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="questionVisible" :title="questionForm.id ? '修改题目' : '新建题目'" width="560px">
    <el-form label-width="90px">
      <el-form-item label="题型">
        <el-select v-model="questionForm.type" style="width: 100%;">
          <el-option v-for="t in QUESTION_TYPES" :key="t.code" :label="t.name" :value="t.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="题干"><el-input v-model="questionForm.stem" type="textarea" :rows="3" /></el-form-item>
      <el-form-item label="难度">
        <el-radio-group v-model="questionForm.difficulty">
          <el-radio value="易">易</el-radio><el-radio value="中">中</el-radio><el-radio value="难">难</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="知识点">
        <el-select v-model="questionForm.pointIds" multiple filterable collapse-tags placeholder="至少选择一个知识点" style="width: 100%;">
          <el-option v-for="p in points" :key="p.pointId" :label="p.name" :value="p.pointId" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="['单选', '多选'].includes(questionForm.type)" label="选项">
        <div class="opts">
          <div v-for="(o, i) in questionForm.options" :key="i" style="display: flex; align-items: center; gap: 6px; margin-bottom: 6px; width: 100%;">
            <el-input v-model="questionForm.options[i]" size="small" class="opt" :placeholder="'选项 ' + (i + 1)" />
            <el-button v-if="questionForm.options.length > 2" link type="danger" size="small" @click="questionForm.options.splice(i, 1)">删除</el-button>
          </div>
          <el-button v-if="questionForm.options.length < 6" size="small" plain @click="questionForm.options.push('')">+ 添加选项</el-button>
        </div>
      </el-form-item>
      <el-form-item v-if="OBJECTIVE_TYPES.includes(questionForm.type)" label="正确答案">
        <el-input v-model="questionForm.answer" :placeholder="questionForm.type === '判断' ? '填写“正确”或“错误”' : '多选多个答案用逗号分隔'" />
      </el-form-item>
      <el-form-item
        v-for="field in standardFields(questionForm.type)"
        :key="field.key"
        :label="field.label"
        required
      >
        <el-input v-model="questionForm[field.formKey]" type="textarea" :rows="2" :placeholder="field.placeholder" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="questionVisible = false">取消</el-button>
      <el-button type="primary" @click="onSaveQuestion">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.mb { margin-bottom: 12px; } .opts { width: 100%; } .opt { margin-bottom: 6px; }</style>
