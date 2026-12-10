<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi } from '@/api'

const loading = ref(false)
const students = ref([])
const threshold = ref(60)
const classes = ref([])
const pointOptions = ref([])
const exerciseOptions = ref([])
const filters = reactive({ classId: '', studentId: '', pointId: '', exerciseId: '' })

async function loadClasses() {
  try {
    classes.value = (await teacherApi.classes()) || []
    if (!filters.classId && classes.value.length) filters.classId = classes.value[0].classId
  } catch (e) { /* 拦截器已提示 */ }
}
async function loadOptions() {
  try {
    pointOptions.value = (await teacherApi.points({ page: 1, size: 200 })).records || []
    exerciseOptions.value = (await teacherApi.exercises()).records || []
  } catch (e) { /* 拦截器已提示 */ }
}
async function load() {
  loading.value = true
  try {
    const params = {}
    if (filters.classId) params.classId = filters.classId
    if (filters.studentId) params.studentId = filters.studentId
    if (filters.pointId) params.pointId = filters.pointId
    if (filters.exerciseId) params.exerciseId = filters.exerciseId
    const r = await teacherApi.classLearning(params)
    students.value = r.students || []
    threshold.value = r.threshold || 60
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}
async function onSaveThreshold() {
  await teacherApi.saveThreshold({ classId: filters.classId, threshold: threshold.value })
  ElMessage.success('薄弱阈值已保存')
}
function resetFilters() {
  filters.studentId = ''
  filters.pointId = ''
  filters.exerciseId = ''
  load()
}

// 后端字段可能叫 submitCount / submittedCount / submissions，也可能嵌在 scores/exercises 里，逐层兜底
function pickValue(row, keys) {
  const sources = [row, row.scores, row.exercises, row.stats, row.stat, row.summary]
  for (const key of keys) {
    for (const source of sources) {
      if (source && source[key] !== undefined && source[key] !== null && source[key] !== '') return source[key]
    }
  }
  return undefined
}
function submitCount(row) {
  const value = pickValue(row, ['submitCount', 'submittedCount', 'submissions', 'answeredCount',
    'submitTimes', 'submitNum', 'submissionCount', 'totalSubmissions'])
  return value === undefined ? '—' : value
}
function averageScore(row) {
  const value = pickValue(row, ['averageScore', 'avgScore', 'meanScore'])
  if (value === undefined) return '—'
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric.toFixed(1) : String(value)
}
function formatDuration(value) {
  if (value === undefined || value === null || value === '') return '—'
  if (typeof value === 'string' && !/^\d+(\.\d+)?$/.test(value)) return value
  const total = Math.max(0, Math.round(Number(value) || 0))
  const hours = Math.floor(total / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = total % 60
  if (hours > 0) return `${hours} 时 ${minutes} 分`
  return minutes > 0 ? `${minutes} 分 ${seconds} 秒` : `${seconds} 秒`
}
// 用时：优先取平均用时，其次总用时 / 学习时长
function durationText(row) {
  const value = pickValue(row, ['averageDurationSeconds', 'avgDurationSeconds', 'durationSeconds',
    'totalDurationSeconds', 'studyDurationSeconds', 'duration', 'avgDuration',
    'averageTimeSeconds', 'usedSeconds', 'timeSpentSeconds', 'averageSeconds', 'totalSeconds'])
  return formatDuration(value)
}
onMounted(async () => {
  await loadClasses()
  await Promise.all([loadOptions(), load()])
})
</script>

<template>
  <div v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header><span class="title">班级学习情况</span></template>
      <el-form inline>
        <el-form-item label="班级">
          <el-select v-model="filters.classId" style="width: 180px;" @change="load">
            <el-option v-for="c in classes" :key="c.classId" :label="c.name || c.classCode" :value="c.classId" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点">
          <el-select v-model="filters.pointId" clearable placeholder="全部知识点" style="width: 160px;">
            <el-option v-for="p in pointOptions" :key="p.pointId" :label="p.name" :value="p.pointId" />
          </el-select>
        </el-form-item>
        <el-form-item label="练习任务">
          <el-select v-model="filters.exerciseId" clearable placeholder="全部任务" style="width: 200px;">
            <el-option v-for="e in exerciseOptions" :key="e.exerciseId" :label="e.name" :value="e.exerciseId" />
          </el-select>
        </el-form-item>
        <el-form-item label="学生ID">
          <el-input v-model="filters.studentId" placeholder="可选" style="width: 140px;" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="load">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="bar">
        <span>薄弱阈值（%）</span>
        <el-input-number v-model="threshold" :min="0" :max="100" />
        <el-button type="primary" @click="onSaveThreshold">保存</el-button>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">学生列表</span></template>
      <el-table :data="students" empty-text="暂无学生">
        <el-table-column prop="name" label="姓名" width="100" />
        <el-table-column label="材料完成" width="100">
          <template #default="{ row }">{{ row.materialsCompleted }} / {{ row.materialsTotal }}</template>
        </el-table-column>
        <el-table-column label="练习完成" width="100">
          <template #default="{ row }">{{ row.exercisesCompleted }} / {{ row.exercisesTotal }}</template>
        </el-table-column>
        <el-table-column prop="practiceCount" label="练习次数" width="90" />
        <el-table-column label="提交数" width="90">
          <template #default="{ row }">{{ submitCount(row) }}</template>
        </el-table-column>
        <el-table-column prop="bestScore" label="最好成绩" width="90" />
        <el-table-column prop="recentScore" label="最近成绩" width="90" />
        <el-table-column label="平均分" width="90">
          <template #default="{ row }">{{ averageScore(row) }}</template>
        </el-table-column>
        <el-table-column label="用时" width="110">
          <template #default="{ row }">{{ durationText(row) }}</template>
        </el-table-column>
        <el-table-column prop="completion" label="完成状态" width="110" />
        <el-table-column label="薄弱知识点" min-width="160">
          <template #default="{ row }"><el-tag v-for="w in row.weakPoints || []" :key="w" size="small" type="danger" class="mr">{{ w }}</el-tag></template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>.title { font-weight: 600; } .mb { margin-bottom: 14px; } .bar { display: flex; align-items: center; gap: 12px; } .mr { margin-right: 6px; }</style>
