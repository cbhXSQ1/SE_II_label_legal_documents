<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import {
  completionStatus,
  durationText,
  exerciseStatus,
  scoreText
} from '@/utils/teachingPresentation'

const {
  loading,
  data,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState({ students: [] })
const students = computed(() => data.value.students)
// 阈值可编辑，成功后回填；加载失败时保留当前值
const threshold = ref(60)
const classes = ref([])
const pointOptions = ref([])
const exerciseOptions = ref([])
const filters = reactive({ classId: '', studentId: '', pointId: '', exerciseId: '' })

const selectedExercise = computed(() =>
  exerciseOptions.value.find((item) => (item.exerciseId || item.id) === filters.exerciseId) || null)
const selectedExerciseStatus = computed(() =>
  selectedExercise.value ? exerciseStatus(selectedExercise.value) : null)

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
  const params = {}
  if (filters.classId) params.classId = filters.classId
  if (filters.studentId) params.studentId = filters.studentId
  if (filters.pointId) params.pointId = filters.pointId
  if (filters.exerciseId) params.exerciseId = filters.exerciseId
  const result = await run(async ({ silent }) => {
    const r = await teacherApi.classLearning(params, { silent })
    return { students: r.students || [], threshold: r.threshold || 60 }
  })
  if (result.ok) threshold.value = result.data.threshold
  return result
}
async function onSaveThreshold() {
  try {
    await teacherApi.saveThreshold({ classId: filters.classId, threshold: threshold.value })
    ElMessage.success('薄弱阈值已保存')
  } catch (e) { /* 拦截器已提示 */ }
}
function resetFilters() {
  filters.studentId = ''
  filters.pointId = ''
  filters.exerciseId = ''
  load()
}
function weakPointNames(row) {
  const details = row.weakPointDetails || []
  if (details.length) return details.map((item) => item.pointName || item.pointId)
  return (row.weakPoints || []).map((item) => (typeof item === 'string' ? item : item.pointName || item.pointId))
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
          <el-select v-model="filters.exerciseId" clearable placeholder="全部任务" style="width: 220px;">
            <el-option
              v-for="e in exerciseOptions"
              :key="e.exerciseId || e.id"
              :label="e.name + '（' + exerciseStatus(e).label + '）'"
              :value="e.exerciseId || e.id"
            />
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
      <el-alert
        v-if="selectedExerciseStatus && selectedExerciseStatus.code === 'CLOSED'"
        class="closed-tip"
        type="warning"
        show-icon
        :closable="false"
        :title="'所选练习已截止（' + selectedExercise.deadline?.replace('T', ' ').slice(0, 16) + '）'"
        description="截止后学生不能再提交，统计仍按已提交的作答计算。"
      />
      <div class="metric-note">
        口径说明：共 <b>{{ students.length }}</b> 名学生；提交数=已提交/已批改的作答次数；平均分只统计已有确定分数的作答，无作答显示“—”；
        作答用时来自作答计时，材料用时来自学习记录，总用时=作答用时+材料用时。
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">学生列表</span></template>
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
      <el-table v-if="!loadError" :data="students" empty-text="暂无学生">
        <el-table-column prop="name" label="姓名" width="100" />
        <el-table-column label="材料完成" width="100">
          <template #default="{ row }">{{ row.materialsCompleted }} / {{ row.materialsTotal }}</template>
        </el-table-column>
        <el-table-column label="练习完成" width="100">
          <template #default="{ row }">{{ row.exercisesCompleted }} / {{ row.exercisesTotal }}</template>
        </el-table-column>
        <el-table-column prop="practiceCount" label="练习次数" width="90" />
        <el-table-column label="提交数" width="80">
          <template #default="{ row }">{{ row.submittedCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="最好成绩" width="90">
          <template #default="{ row }">{{ scoreText(row.bestScore) }}</template>
        </el-table-column>
        <el-table-column label="最近成绩" width="90">
          <template #default="{ row }">{{ scoreText(row.recentScore) }}</template>
        </el-table-column>
        <el-table-column label="平均分" width="90">
          <template #default="{ row }">{{ scoreText(row.averageScore) }}</template>
        </el-table-column>
        <el-table-column label="作答用时" width="110">
          <template #default="{ row }">{{ durationText(row.answerDurationSeconds) }}</template>
        </el-table-column>
        <el-table-column label="材料用时" width="110">
          <template #default="{ row }">{{ durationText(row.materialDurationSeconds) }}</template>
        </el-table-column>
        <el-table-column label="总用时" width="110">
          <template #default="{ row }">{{ durationText(row.totalLearningSeconds) }}</template>
        </el-table-column>
        <el-table-column label="完成状态（含截止）" width="140">
          <template #default="{ row }">
            <el-tag :type="completionStatus({
              completionCode: row.completionCode,
              completionLabel: row.completion,
              completionStatus: row.completion
            }).tag" size="small">
              {{ completionStatus({
                completionCode: row.completionCode,
                completionLabel: row.completion,
                completionStatus: row.completion
              }).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="薄弱知识点" min-width="180">
          <template #default="{ row }">
            <el-tag
              v-for="w in weakPointNames(row)"
              :key="w"
              size="small"
              type="danger"
              class="mr"
            >{{ w }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 14px; }
.bar { display: flex; align-items: center; gap: 12px; }
.mr { margin-right: 6px; }
.closed-tip { margin-top: 12px; }
.metric-note { margin-top: 12px; color: var(--faint); font-size: 12px; line-height: 1.8; }
</style>
