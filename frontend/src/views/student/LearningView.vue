<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { studentApi } from '@/api'
import {
  answerStatus,
  durationText,
  exerciseStatus,
  scoreText
} from '@/utils/teachingPresentation'

const loading = ref(false)
const materials = ref([])
const answers = ref([])
const points = ref([])
const exerciseOptions = ref([])
// 筛选下拉的选项单独累积，避免按知识点/任务筛选后选项本身被筛掉
const pointOptions = ref([])
const filters = reactive({ pointId: '', exerciseId: '', from: '', to: '' })

const exerciseNames = computed(() => {
  const names = {}
  for (const exercise of exerciseOptions.value) names[exercise.id] = exercise.name
  return names
})

function taskName(row) {
  return exerciseNames.value[row.exerciseId] || row.exerciseId || '—'
}

function pointKey(point) {
  return point.pointId || point.id || ''
}
function pointLabel(point) {
  return point.pointName || point.name || pointKey(point)
}
function mergePointOptions(list) {
  const merged = new Map(pointOptions.value.map((item) => [pointKey(item), item]))
  for (const point of list || []) {
    const key = pointKey(point)
    if (key && !merged.has(key)) merged.set(key, point)
  }
  pointOptions.value = [...merged.values()].filter((item) => pointKey(item))
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function materialDuration(row) {
  return durationText(row.materialDurationSeconds ?? row.durationSeconds)
}

function validRange() {
  if (filters.from && filters.to && filters.from > filters.to) {
    ElMessage.warning('开始时间不能晚于结束时间，请调整筛选条件')
    return false
  }
  return true
}

async function load() {
  if (!validRange()) return
  loading.value = true
  try {
    const params = {}
    if (filters.pointId) params.pointId = filters.pointId
    if (filters.exerciseId) params.exerciseId = filters.exerciseId
    if (filters.from) params.from = filters.from
    if (filters.to) params.to = filters.to
    const [learning, exercises] = await Promise.all([
      studentApi.learning(params),
      studentApi.exercises().catch(() => ({ exercises: [] }))
    ])
    materials.value = learning.materials || []
    answers.value = learning.answers || []
    points.value = learning.points || []
    mergePointOptions(points.value)
    exerciseOptions.value = exercises.exercises || []
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}
function resetFilters() {
  filters.pointId = ''
  filters.exerciseId = ''
  filters.from = ''
  filters.to = ''
  load()
}
onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header><span class="title">筛选</span></template>
      <el-form inline>
        <el-form-item label="知识点">
          <el-select v-model="filters.pointId" clearable placeholder="全部知识点" style="width: 160px;">
            <el-option v-for="p in pointOptions" :key="pointKey(p)" :label="pointLabel(p)" :value="pointKey(p)" />
          </el-select>
        </el-form-item>
        <el-form-item label="练习任务">
          <el-select v-model="filters.exerciseId" clearable placeholder="全部任务" style="width: 220px;">
            <el-option
              v-for="e in exerciseOptions"
              :key="e.id"
              :label="e.name + '（' + exerciseStatus(e).label + '）'"
              :value="e.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker v-model="filters.from" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="不限" style="width: 180px;" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-date-picker v-model="filters.to" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="不限" style="width: 180px;" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="load">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="mb">
      <template #header><span class="title">各知识点掌握情况</span></template>
      <el-table :data="points" empty-text="还没有知识点练习记录">
        <el-table-column label="知识点" min-width="160">
          <template #default="{ row }">{{ pointLabel(row) }}</template>
        </el-table-column>
        <el-table-column prop="practiceCount" label="练习次数" width="100" />
        <el-table-column label="最好成绩" width="100">
          <template #default="{ row }">{{ scoreText(row.bestScore) }}</template>
        </el-table-column>
        <el-table-column label="最近成绩" width="100">
          <template #default="{ row }">{{ scoreText(row.latestScore) }}</template>
        </el-table-column>
        <el-table-column prop="completionStatus" label="完成状态" width="120" />
      </el-table>
    </el-card>

    <el-card shadow="never" class="mb">
      <template #header><span class="title">学习材料记录</span></template>
      <el-table :data="materials" empty-text="还没有学习材料记录">
        <el-table-column prop="title" label="材料" min-width="200" />
        <el-table-column prop="type" label="类型" width="100" />
        <el-table-column label="首次学习时间" width="170">
          <template #default="{ row }">{{ formatTime(row.firstReadAt) }}</template>
        </el-table-column>
        <el-table-column label="最后学习时间" width="170">
          <template #default="{ row }">{{ formatTime(row.readAt) }}</template>
        </el-table-column>
        <el-table-column label="材料学习用时" width="130">
          <template #default="{ row }">{{ materialDuration(row) }}</template>
        </el-table-column>
        <el-table-column prop="completionStatus" label="完成状态" width="110" />
      </el-table>
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">作答记录</span></template>
      <el-table :data="answers" empty-text="还没有作答记录">
        <el-table-column label="任务" min-width="160">
          <template #default="{ row }">{{ taskName(row) }}</template>
        </el-table-column>
        <el-table-column label="提交时间" width="170">
          <template #default="{ row }">{{ formatTime(row.submittedAt) }}</template>
        </el-table-column>
        <el-table-column label="得分" width="80">
          <template #default="{ row }">{{ scoreText(row.score) }}</template>
        </el-table-column>
        <el-table-column label="作答用时" width="110">
          <template #default="{ row }">{{ durationText(row.answerDurationSeconds) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="answerStatus(row).tag" size="small">{{ answerStatus(row).label }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>.title { font-weight: 600; } .mb { margin-bottom: 14px; }</style>
