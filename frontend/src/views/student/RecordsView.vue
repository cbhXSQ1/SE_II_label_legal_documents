<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { studentApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import {
  answerStatus,
  answerText,
  differencesOf,
  durationText,
  scoreText
} from '@/utils/teachingPresentation'

const {
  loading,
  data,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState({ answers: [], exercises: [] })
// 模板沿用 list / exerciseNames / exerciseOptions，失败时保留上次数据
const list = computed(() => data.value.answers)
const exerciseOptions = computed(() => data.value.exercises)
const exerciseNames = computed(() => {
  const names = {}
  for (const exercise of data.value.exercises) names[exercise.id] = exercise.name
  return names
})
const detailVisible = ref(false)
const detail = ref(null)
// 筛选条件直接传给 /student/answers，避免前端只做本地过滤
const filters = reactive({ exerciseId: '' })

function taskName(row) {
  return exerciseNames.value[row.exerciseId] || row.exerciseId
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function detailDifferences() {
  if (!detail.value) return []
  if (detail.value.items?.length) return []
  return differencesOf(detail.value.differences)
}

// 加载失败时保留旧列表并置页面内错误/警告，不把失败当“暂无作答记录”
function load() {
  const params = {}
  if (filters.exerciseId) params.exerciseId = filters.exerciseId
  return run(async ({ silent }) => {
    const [answers, exercises] = await Promise.all([
      studentApi.answers(params, { silent }),
      studentApi.exercises({ silent }).catch(() => ({ exercises: [] }))
    ])
    return {
      answers: answers.answers || [],
      exercises: exercises.exercises || []
    }
  })
}
function resetFilters() {
  filters.exerciseId = ''
  load()
}
async function openDetail(row) {
  const answerId = row.answerId || row.id
  if (!answerId) return
  try {
    detail.value = await studentApi.answerDetail(answerId)
    detailVisible.value = true
  } catch (e) { /* 拦截器已提示 */ }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">作答记录</span></template>
    <el-form inline class="filters">
      <el-form-item label="练习任务">
        <el-select
          v-model="filters.exerciseId"
          clearable
          filterable
          placeholder="全部任务"
          style="width: 220px;"
          @change="load"
        >
          <el-option v-for="e in exerciseOptions" :key="e.id" :label="e.name" :value="e.id" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
    </el-form>
    <div class="mobile-hint">表格较宽，左右滑动可查看完整内容与操作按钮</div>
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
    <el-table v-if="!loadError" :data="list" empty-text="暂无作答记录">
      <el-table-column label="任务" min-width="160">
        <template #default="{ row }">{{ taskName(row) }}</template>
      </el-table-column>
      <el-table-column label="提交时间" width="170">
        <template #default="{ row }">{{ formatTime(row.submittedAt) }}</template>
      </el-table-column>
      <el-table-column label="得分" width="80">
        <template #default="{ row }">{{ scoreText(row.score) }}</template>
      </el-table-column>
      <el-table-column label="用时" width="110">
        <template #default="{ row }">{{ durationText(row.answerDurationSeconds) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="answerStatus(row).tag" size="small">{{ answerStatus(row).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">查看差异</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="作答明细与反馈" width="min(960px, 96vw)" class="records-detail-dialog">
    <template v-if="detail">
      <div class="summary">
        <el-tag :type="answerStatus({ statusCode: detail.statusCode, statusLabel: detail.statusLabel }).tag" size="small">
          {{ answerStatus({ statusCode: detail.statusCode, statusLabel: detail.statusLabel }).label }}
        </el-tag>
        <span><b>得分：</b>{{ scoreText(detail.statusCode === 'PENDING_REVIEW' ? null : detail.answer?.score) }}</span>
        <span><b>作答用时：</b>{{ durationText(detail.answerDurationSeconds ?? detail.timing?.durationSeconds) }}</span>
        <span v-if="detail.timing?.startedAt">
          <b>开始：</b>{{ formatTime(detail.timing.startedAt) }}
          <b>完成：</b>{{ formatTime(detail.timing.completedAt) }}
        </span>
      </div>
      <el-alert
        class="mb"
        type="info"
        :closable="false"
        show-icon
        :title="'系统反馈：' + (detail.systemFeedback || '—')"
        description="系统反馈由自动比对生成，教师反馈单独展示。"
      />
      <el-alert
        class="mb"
        type="success"
        :closable="false"
        show-icon
        :title="'教师反馈：' + (detail.teacherFeedback?.content || detail.teacherFeedback?.text || '教师还没有填写反馈')"
      />

      <template v-if="detail.items?.length">
        <div v-for="(item, index) in detail.items" :key="item.questionId || index" class="question-block">
          <div class="question-head">
            <span class="question-title">{{ index + 1 }}. {{ item.stem || item.questionId || '题目' }}</span>
            <el-tag v-if="item.type" size="small" type="info">{{ item.type }}</el-tag>
            <span class="question-score">自动比对：{{ item.standardAnswer ? scoreText(item.score) : '标准答案未发布' }}</span>
          </div>
          <div class="question-line"><b>作答：</b>{{ answerText(item.answer) }}</div>
          <div class="question-line">
            <b>标准答案：</b>{{ item.standardAnswer ? answerText(item.standardAnswer) : '教师尚未发布标准答案，可联系教师' }}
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
          <div v-else class="no-diff">{{ item.standardAnswer ? '无差异' : '标准答案未发布，暂无法比对差异' }}</div>
        </div>
      </template>

      <template v-else>
        <p class="section-title">差异明细</p>
        <el-table
          v-if="detailDifferences().length"
          :data="detailDifferences()"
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
        <el-empty v-else description="无差异" />
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 12px; }
.filters { margin-bottom: 4px; }
.summary { display: flex; flex-wrap: wrap; gap: 16px; align-items: center; margin-bottom: 12px; color: var(--muted); }
.question-block { border: 1px solid #ebeef5; border-radius: 6px; padding: 12px; margin-bottom: 12px; }
.question-head { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 8px; }
.question-title { font-weight: 600; }
.question-score { margin-left: auto; color: var(--muted); }
.question-line { margin-bottom: 6px; color: var(--ink-2); white-space: pre-wrap; word-break: break-word; }
.diff-table { margin-top: 6px; }
.no-diff { color: var(--faint); font-size: 12px; }
.section-title { font-weight: 600; margin: 8px 0; }
</style>

<style>
/* 弹窗整体不超过视口，长内容在弹窗内滚动 */
.records-detail-dialog .el-dialog__body {
  max-height: 70vh;
  overflow: auto;
}
.mobile-hint { display: none; }
@media (max-width: 600px) { .mobile-hint { display: block; margin-bottom: 8px; color: var(--faint); font-size: 12px; } }
</style>
