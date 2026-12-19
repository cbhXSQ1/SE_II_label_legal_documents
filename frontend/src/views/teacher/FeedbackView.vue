<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi } from '@/api'
import { describeLoadError } from '@/composables/useLoadState'
import {
  answerStatus,
  differencesOf,
  durationText,
  scoreText
} from '@/utils/teachingPresentation'

const loading = ref(false)
const list = ref([])
const dialogVisible = ref(false)
const current = ref(null)
const detail = ref(null)
const detailLoading = ref(false)
const feedback = ref('')
const score = ref(null)
const itemScores = ref({})
const detailItems = computed(() => (detail.value?.items || []).filter((item) => item && item.questionId))
const computedAverage = computed(() => {
  const items = detailItems.value
  if (!items.length) return null
  const values = items.map((item) => Number(itemScores.value[item.questionId]))
  if (values.some((value) => !Number.isFinite(value))) return null
  return (values.reduce((sum, value) => sum + value, 0) / values.length).toFixed(1)
})
const saving = ref(false)
const page = ref(1)
const size = ref(20)
const total = ref(0)
const loadError = ref('')
const classes = ref([])
const exerciseOptions = ref([])
const students = ref([])
const filters = reactive({ classId: '', exerciseId: '', studentId: '', status: '' })
let loadSeq = 0

const SECTION_LABELS = { cut: '切分', element: '要素', relation: '关系', diagram: '图示' }
function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}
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
    return Object.entries(parsed)
      .map(([key, item]) => `${SECTION_LABELS[key] || key}：${Array.isArray(item) ? item.join('、') : item}`)
      .join('；')
  } catch (e) {
    return text
  }
}

async function load() {
  const seq = ++loadSeq
  loading.value = true
  try {
    const params = { page: page.value, size: size.value }
    if (filters.classId) params.classId = filters.classId
    if (filters.exerciseId) params.exerciseId = filters.exerciseId
    if (filters.studentId.trim()) params.studentId = filters.studentId.trim()
    if (filters.status) params.status = filters.status
    const result = await teacherApi.answers(params)
    if (seq !== loadSeq) return
    loadError.value = ''
    list.value = result.records || result.answers || []
    total.value = Number(result.total) || list.value.length
  } catch (e) {
    if (seq === loadSeq) {
      loadError.value = describeLoadError(e, '作答记录加载失败，请重试')
      list.value = []
      total.value = 0
    }
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}
async function loadOptions() {
  try {
    classes.value = (await teacherApi.classes()) || []
  } catch (e) { /* 拦截器已提示 */ }
  try {
    exerciseOptions.value = (await teacherApi.exercises({ page: 1, size: 200 })).records || []
  } catch (e) { /* 拦截器已提示 */ }
}
async function loadStudents(classId) {
  students.value = []
  if (!classId) return
  try {
    const result = await teacherApi.classLearning({ classId })
    students.value = (result?.students || []).map((row) => ({
      id: row.studentId || row.id || row.accountId || '',
      name: row.name || row.studentName || row.account || row.studentId || ''
    })).filter((row) => row.id)
  } catch (e) {
    students.value = []
  }
}
function onClassChange(classId) {
  filters.studentId = ''
  loadStudents(classId)
  applyFilters()
}
function applyFilters() {
  page.value = 1
  load()
}
function resetFilters() {
  filters.classId = ''
  filters.exerciseId = ''
  filters.studentId = ''
  filters.status = ''
  students.value = []
  applyFilters()
}
function onSizeChange() {
  page.value = 1
  load()
}
async function openFeedback(row) {
  current.value = row
  feedback.value = ''
  // 已有得分时回填，未评分（0）时留空，要求教师显式录入。
  const existingScore = Number(row.score)
  score.value = Number.isFinite(existingScore) && existingScore > 0 ? existingScore : null
  detail.value = null
  itemScores.value = {}
  saving.value = false
  dialogVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await teacherApi.answerDetail(row.answerId || row.id)
    // 回显已有教师反馈，避免重新打开弹窗时输入框为空误覆盖旧评语
    feedback.value = detail.value?.teacherFeedback?.content || detail.value?.teacherFeedback?.text || ''
    const filled = {}
    for (const item of detail.value?.items || []) {
      if (item && item.questionId) {
        filled[item.questionId] = Number(item.score) || 0
      }
    }
    itemScores.value = filled
  } catch (e) { /* 拦截器已提示 */ } finally { detailLoading.value = false }
}
async function onSave() {
  if (saving.value) return
  const items = detailItems.value
  let scoresPayload = []
  let numericScore = score.value
  if (items.length) {
    scoresPayload = items.map((item) => ({
      questionId: item.questionId,
      score: Number(itemScores.value[item.questionId])
    }))
    if (scoresPayload.some((item) => !Number.isFinite(item.score)
      || item.score < 0 || item.score > 100)) {
      ElMessage.warning('请为每道题录入 0-100 的得分')
      return
    }
    numericScore = scoresPayload.reduce((sum, item) => sum + item.score, 0) / scoresPayload.length
    score.value = Number(numericScore.toFixed(1))
  } else {
    if (score.value === null || score.value === undefined || score.value === '') {
      ElMessage.warning('请录入得分')
      return
    }
    numericScore = Number(score.value)
    if (!Number.isFinite(numericScore) || numericScore < 0 || numericScore > 100) {
      ElMessage.warning('得分应在 0-100 之间')
      return
    }
  }
  if (!feedback.value || !feedback.value.trim()) {
    ElMessage.warning('请填写反馈内容')
    return
  }
  const answerId = current.value?.answerId || current.value?.id
  if (!answerId) {
    ElMessage.warning('作答记录不存在')
    return
  }
  const payload = {
    answerId,
    score: Number(Number(numericScore).toFixed(1)),
    feedback: feedback.value.trim(),
    scores: scoresPayload
  }
  saving.value = true
  try {
    await teacherApi.feedback(payload)
    current.value.status = '已批改'
    current.value.score = payload.score
    if (detail.value) {
      if (detail.value.answer) {
        detail.value.answer.score = payload.score
        detail.value.answer.status = '已批改'
      }
      for (const item of detail.value.items || []) {
        if (item && item.questionId) {
          item.score = Number(itemScores.value[item.questionId])
        }
      }
      detail.value.teacherFeedback = {
        answerId,
        teacherId: detail.value.teacherFeedback?.teacherId,
        content: payload.feedback,
        createdAt: new Date().toISOString()
      }
    }
    ElMessage.success('已保存反馈')
    dialogVisible.value = false
    // 反馈后回到第一页，保证列表/状态刷新后可见
    page.value = 1
    await load()
  } catch (e) {
    // 保存失败时保持弹窗打开，方便教师修改后重试；错误提示由拦截器统一给出。
  } finally {
    saving.value = false
  }
}
onMounted(() => {
  loadOptions()
  load()
})
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">教师反馈（本班作答记录）</span></template>
    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb">
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <el-form inline class="filters">
      <el-form-item label="班级">
        <el-select
          v-model="filters.classId"
          clearable
          placeholder="全部班级"
          style="width: 170px;"
          @change="onClassChange"
        >
          <el-option
            v-for="c in classes"
            :key="c.classId || c.id"
            :label="c.name || c.classCode || c.code"
            :value="c.classId || c.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="练习任务">
        <el-select
          v-model="filters.exerciseId"
          clearable
          filterable
          placeholder="全部任务"
          style="width: 220px;"
          @change="applyFilters"
        >
          <el-option
            v-for="e in exerciseOptions"
            :key="e.exerciseId || e.id"
            :label="e.name"
            :value="e.exerciseId || e.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="批改状态">
        <el-select
          v-model="filters.status"
          clearable
          placeholder="全部状态"
          style="width: 150px;"
          @change="applyFilters"
        >
          <el-option label="待批改" value="SUBMITTED" />
          <el-option label="待复核" value="PENDING_REVIEW" />
          <el-option label="已批改" value="GRADED" />
        </el-select>
      </el-form-item>
      <el-form-item label="学生">
        <el-select
          v-model="filters.studentId"
          clearable
          filterable
          :disabled="!filters.classId"
          :placeholder="filters.classId ? '全部学生' : '先选择班级'"
          style="width: 170px;"
          @change="applyFilters"
        >
          <el-option v-for="s in students" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="applyFilters">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
    </el-form>
    <el-table v-if="!loadError" :data="list" empty-text="暂无作答记录">
      <el-table-column label="学生 / 班级" width="136">
        <template #default="{ row }">
          <div>{{ row.student }}</div>
          <div class="sub">{{ row.className || row.classId || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="task" label="任务" min-width="150" show-overflow-tooltip />
      <el-table-column label="提交时间" width="144">
        <template #default="{ row }">{{ formatTime(row.submittedAt) }}</template>
      </el-table-column>
      <el-table-column prop="score" label="得分" width="76">
        <template #default="{ row }">{{ scoreText(row.score) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="104">
        <template #default="{ row }">
          <el-tag :type="answerStatus(row).tag" size="small">{{ answerStatus(row).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="104" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openFeedback(row)">批改与反馈</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="!loadError" class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="total"
        :page-sizes="[20, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="load"
        @size-change="onSizeChange"
      />
    </div>
  </el-card>

  <el-dialog
    v-model="dialogVisible"
    :title="'反馈：' + (current?.student || '')"
    width="min(920px, 94vw)"
    append-to-body
    :show-close="!saving"
    :close-on-click-modal="!saving"
    :close-on-press-escape="!saving"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="mb"
          title="逐题分数是自动比对结果，仅作参考；最终得分以教师评分为准。"
        />
        <p><b>系统反馈：</b>{{ detail.systemFeedback || '—' }}</p>
        <p v-if="detail.teacherFeedback"><b>教师反馈：</b>{{ detail.teacherFeedback.content || detail.teacherFeedback.text || '—' }}</p>
        <p v-if="detail.timing"><b>作答用时：</b>{{ durationText(detail.answerDurationSeconds ?? detail.timing.durationSeconds) }}</p>
        <el-table
          :data="detail.items || []"
          size="small"
          class="mb"
          max-height="45vh"
        >
          <el-table-column prop="stem" label="题目" min-width="150" />
          <el-table-column prop="type" label="题型" width="80" />
          <el-table-column label="作答" width="130">
            <template #default="{ row }">{{ formatAnswer(row.answer) }}</template>
          </el-table-column>
          <el-table-column label="教师评分" width="130">
            <template #default="{ row }">
              <el-input-number
                v-if="row.questionId"
                v-model="itemScores[row.questionId]"
                :min="0"
                :max="100"
                :precision="1"
                size="small"
                controls-position="right"
                style="width: 110px;"
              />
              <span v-else>{{ scoreText(row.score) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="差异" min-width="260">
            <template #default="{ row }">
              <div v-if="differencesOf(row.differences).length" class="diff-list">
                <div v-for="(diff, index) in differencesOf(row.differences)" :key="index" class="diff-item">
                  <div class="diff-head">
                    <el-tag size="small" effect="plain">{{ diff.type || '差异' }}</el-tag>
                    <span class="diff-object">{{ diff.object || '—' }}</span>
                  </div>
                  <div class="diff-values">
                    <div><span class="diff-label">标准</span>{{ diff.standard || '—' }}</div>
                    <div><span class="diff-label">学生</span>{{ diff.student || '—' }}</div>
                  </div>
                  <div v-if="diff.note" class="diff-note">说明：{{ diff.note }}</div>
                </div>
              </div>
              <span v-else class="muted">无差异</span>
            </template>
          </el-table-column>
          <el-table-column label="标准答案" min-width="110">
            <template #default="{ row }">{{ row.standardAnswer != null && row.standardAnswer !== '' ? formatAnswer(row.standardAnswer) : '未发布' }}</template>
          </el-table-column>
        </el-table>
      </template>
    </div>
    <div class="feedback-form">
      <div class="score-row">
        <span class="label">教师评分</span>
        <template v-if="detailItems.length">
          <el-tag type="info" size="large">整卷分 {{ computedAverage ?? '—' }}</el-tag>
          <span class="hint">由逐题得分平均自动计算，修改上方逐题分即可</span>
        </template>
        <template v-else>
          <el-input-number
            v-model="score"
            :min="0"
            :max="100"
            :precision="1"
            :step="1"
            :disabled="saving"
            controls-position="right"
            placeholder="0-100"
          />
          <span class="hint">0-100，可保留一位小数</span>
        </template>
      </div>
      <el-input
        v-model="feedback"
        type="textarea"
        :rows="4"
        maxlength="500"
        show-word-limit
        :disabled="saving"
        placeholder="填写反馈内容"
      />
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="onSave">保存反馈</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 12px; }
.filters { margin-bottom: 4px; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; overflow-x: auto; }
.diff-list { display: flex; flex-direction: column; gap: 6px; }
.diff-item { padding: 6px 8px; background: #faf8f3; border: 1px solid var(--line); border-radius: 6px; font-size: 12px; line-height: 1.6; }
.diff-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.diff-object { color: var(--muted); }
.diff-values { display: flex; flex-wrap: wrap; gap: 4px 14px; margin-top: 3px; }
.diff-label { color: var(--faint); margin-right: 4px; }
.diff-note { margin-top: 3px; color: var(--muted); }
.muted { color: var(--faint); }
.sub { color: var(--faint); font-size: 12px; margin-top: 2px; }
@media (max-width: 600px) {
  .pager { justify-content: center; }
}
</style>
<style>
.feedback-form { display: flex; flex-direction: column; gap: 12px; }
.feedback-form .score-row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.feedback-form .score-row .label { font-weight: 600; }
.feedback-form .score-row .hint { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
