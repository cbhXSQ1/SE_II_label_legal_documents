<script setup>
import { ref, reactive, onMounted } from 'vue'
import { studentApi } from '@/api'

const loading = ref(false)
const list = ref([])
const exerciseNames = ref({})
const exerciseOptions = ref([])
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
const SECTION_LABELS = { cut: '切分', element: '要素', relation: '关系', diagram: '图示' }
function formatAnswer(value) {
  if (value == null || value === '') return '—'
  const text = String(value)
  if (!text.startsWith('{') && !text.startsWith('[')) return text
  try {
    const parsed = JSON.parse(text)
    if (Array.isArray(parsed)) return parsed.join('、')
    if (parsed && typeof parsed === 'object' && Object.keys(parsed).length === 1 && 'answer' in parsed) {
      return String(parsed.answer)
    }
    const parts = Object.entries(parsed)
      .map(([key, item]) => `${SECTION_LABELS[key] || key}：${Array.isArray(item) ? item.join('、') : item}`)
    return parts.join('；')
  } catch (e) {
    return text
  }
}
function formatDuration(seconds) {
  if (seconds == null) return '—'
  const total = Number(seconds) || 0
  const minutes = Math.floor(total / 60)
  return minutes > 0 ? `${minutes} 分 ${total % 60} 秒` : `${total} 秒`
}

async function load() {
  loading.value = true
  try {
    const params = {}
    if (filters.exerciseId) params.exerciseId = filters.exerciseId
    const [answers, exercises] = await Promise.all([
      studentApi.answers(params),
      studentApi.exercises().catch(() => ({ exercises: [] }))
    ])
    list.value = answers.answers || []
    const names = {}
    for (const exercise of exercises.exercises || []) names[exercise.id] = exercise.name
    exerciseNames.value = names
    exerciseOptions.value = exercises.exercises || []
  } catch (e) { /* ignore */ } finally { loading.value = false }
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
    <el-table :data="list" empty-text="暂无作答记录">
      <el-table-column label="任务" min-width="160">
        <template #default="{ row }">{{ taskName(row) }}</template>
      </el-table-column>
      <el-table-column label="提交时间" width="170">
        <template #default="{ row }">{{ formatTime(row.submittedAt) }}</template>
      </el-table-column>
      <el-table-column prop="score" label="得分" width="80" />
      <el-table-column prop="status" label="状态" width="110" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openDetail(row)">查看差异</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="作答差异与反馈" width="min(920px, 94vw)" class="records-detail-dialog">
    <template v-if="detail">
      <p><b>系统反馈：</b>{{ detail.systemFeedback || '—' }}</p>
      <p><b>教师反馈：</b>{{ detail.teacherFeedback?.content || detail.teacherFeedback?.text || '教师还没有填写反馈' }}</p>
      <p v-if="detail.timing">
        <b>用时：</b>{{ formatDuration(detail.timing.durationSeconds) }}
        <span v-if="detail.timing.startedAt">（开始 {{ formatTime(detail.timing.startedAt) }}，完成 {{ formatTime(detail.timing.completedAt) }}）</span>
      </p>
      <el-table v-if="detail.items?.length" :data="detail.items" size="small" :max-height="360" border class="mb">
        <el-table-column prop="stem" label="题目" min-width="180" />
        <el-table-column prop="type" label="题型" width="90" />
        <el-table-column label="作答" min-width="180">
          <template #default="{ row }">
            <div class="answer-cell">{{ formatAnswer(row.answer) }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="score" label="得分" width="70" />
        <el-table-column prop="questionVersion" label="题目版本" width="90" />
        <el-table-column label="差异" min-width="200">
          <template #default="{ row }">
            <div class="answer-cell">
              <div v-for="(d, i) in row.differences || []" :key="i">
                {{ d.type }}：{{ d.object }}（标准 {{ d.valueA }} / 学生 {{ d.valueB }}）
              </div>
              <span v-if="!(row.differences || []).length">无</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="标准答案" min-width="180">
          <template #default="{ row }">
            <div class="answer-cell">{{ row.standardAnswer ? formatAnswer(row.standardAnswer) : '截止后显示' }}</div>
          </template>
        </el-table-column>
      </el-table>
      <template v-if="!detail.items?.length">
        <p><b>差异明细：</b></p>
        <div v-if="detail.differences?.length">
          <div v-for="(d, i) in detail.differences" :key="i" class="diff answer-cell">
            {{ d.type }}：{{ d.object }}（标准 {{ d.valueA }} / 学生 {{ d.valueB }}）{{ d.note }}
          </div>
        </div>
        <el-empty v-else description="无差异" />
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 12px; }
.filters { margin-bottom: 4px; }
.answer-cell {
  max-height: 104px;
  overflow: auto;
  word-break: break-word;
  white-space: pre-wrap;
}
</style>

<style>
/* 弹窗整体不超过视口，长内容在弹窗内滚动 */
.records-detail-dialog .el-dialog__body {
  max-height: 70vh;
  overflow: auto;
}
.mobile-hint { display: none; }
@media (max-width: 600px) { .mobile-hint { display: block; margin-bottom: 8px; color: #909399; font-size: 12px; } }
</style>
