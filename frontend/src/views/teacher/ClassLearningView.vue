<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi } from '@/api'
import { describeLoadError, useLoadState } from '@/composables/useLoadState'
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
const classesLoading = ref(false)
const classLoadError = ref('')
const hasClass = computed(() => classes.value.length > 0 && !!filters.classId)

const selectedExercise = computed(() =>
  exerciseOptions.value.find((item) => (item.exerciseId || item.id) === filters.exerciseId) || null)
const selectedExerciseStatus = computed(() =>
  selectedExercise.value ? exerciseStatus(selectedExercise.value) : null)

async function loadClasses() {
  classesLoading.value = true
  classLoadError.value = ''
  try {
    classes.value = (await teacherApi.classes({ silent: true })) || []
    if (classes.value.length) {
      const exists = classes.value.some((c) => c.classId === filters.classId)
      if (!exists) filters.classId = classes.value[0].classId
    } else {
      filters.classId = ''
    }
  } catch (e) {
    classes.value = []
    filters.classId = ''
    classLoadError.value = describeLoadError(e, '班级列表加载失败，请重试')
  } finally {
    classesLoading.value = false
  }
}
async function loadOptions() {
  try {
    const [points, exercises] = await Promise.all([
      teacherApi.points({ page: 1, size: 200 }, { silent: true }).catch(() => ({ records: [] })),
      teacherApi.exercises(undefined, { silent: true }).catch(() => ({ records: [] }))
    ])
    pointOptions.value = points.records || []
    exerciseOptions.value = exercises.records || []
  } catch (e) { /* 辅助筛选项失败不影响主列表 */ }
}
async function retryClasses() {
  await loadClasses()
  await loadOptions()
  if (filters.classId) await load()
}
async function load() {
  // 未选班级（或账号暂无班级）时不请求，避免把“请选择班级”展示成系统错误
  if (!filters.classId) {
    data.value = { students: [], threshold: 60 }
    loadError.value = ''
    refreshWarning.value = ''
    return { ok: true, data: data.value }
  }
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
  if (!filters.classId) { ElMessage.warning('请先选择班级'); return }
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
  await loadOptions()
  if (filters.classId) await load()
})
</script>

<template>
  <div v-loading="loading || classesLoading">
    <el-card shadow="never" class="mb">
      <template #header><span class="title">班级学习情况</span></template>
      <el-form inline>
        <el-form-item label="班级">
          <el-select v-model="filters.classId" placeholder="请选择班级" style="width: 180px;" :disabled="!classes.length" @change="load">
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
        v-if="classLoadError"
        :message="classLoadError"
        :retrying="classesLoading"
        @retry="retryClasses"
      />
      <el-empty v-else-if="!hasClass" description="暂无班级" :image-size="72">
        <div class="empty-tip">请先由教学管理员创建班级并分配学生，分班后即可查看班级学习情况。</div>
      </el-empty>
      <template v-else>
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
        <el-table-column prop="name" label="姓名" width="90" fixed="left" />
        <el-table-column label="完成情况" min-width="150">
          <template #default="{ row }">
            <div class="stack-line">{{ row.materialsCompleted }} / {{ row.materialsTotal }} 材料</div>
            <div class="stack-line">{{ row.exercisesCompleted }} / {{ row.exercisesTotal }} 练习</div>
            <div class="stack-line">练习 {{ row.practiceCount ?? 0 }} 次 · 提交 {{ row.submittedCount ?? 0 }} 次</div>
          </template>
        </el-table-column>
        <el-table-column label="分数（最高 / 最近 / 平均）" min-width="170">
          <template #default="{ row }">
            <div class="stack-line">{{ scoreText(row.bestScore) }} / {{ scoreText(row.recentScore) }} / {{ scoreText(row.averageScore) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="用时（作答 / 材料 / 总）" min-width="170">
          <template #default="{ row }">
            <div class="stack-line">作答 {{ durationText(row.answerDurationSeconds) }}</div>
            <div class="stack-line">材料 {{ durationText(row.materialDurationSeconds) }}</div>
            <div class="stack-line">总计 {{ durationText(row.totalLearningSeconds) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="完成状态" width="120">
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
      </template>
    </el-card>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 14px; }
.bar { display: flex; align-items: center; gap: 12px; }
.mr { margin-right: 6px; }
.stack-line { color: var(--ink-2); font-size: 12px; line-height: 1.65; white-space: nowrap; }
.closed-tip { margin-top: 12px; }
.metric-note { margin-top: 12px; color: var(--faint); font-size: 12px; line-height: 1.8; }
.empty-tip { max-width: 420px; color: var(--faint); font-size: 13px; line-height: 1.7; text-align: center; }
</style>
