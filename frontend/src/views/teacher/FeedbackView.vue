<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi } from '@/api'

const loading = ref(false)
const list = ref([])
const dialogVisible = ref(false)
const current = ref(null)
const detail = ref(null)
const detailLoading = ref(false)
const feedback = ref('')
const score = ref(null)
const saving = ref(false)

const SECTION_LABELS = { cut: '切分', element: '要素', relation: '关系', diagram: '图示' }
function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}
function formatDuration(seconds) {
  const total = Number(seconds) || 0
  const minutes = Math.floor(total / 60)
  return minutes > 0 ? `${minutes} 分 ${total % 60} 秒` : `${total} 秒`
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
  loading.value = true
  try {
    const page = await teacherApi.answers()
    list.value = page.records || page.answers || []
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}
async function openFeedback(row) {
  current.value = row
  feedback.value = ''
  // 已有得分时回填，未评分（0）时留空，要求教师显式录入。
  const existingScore = Number(row.score)
  score.value = Number.isFinite(existingScore) && existingScore > 0 ? existingScore : null
  detail.value = null
  saving.value = false
  dialogVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await teacherApi.answerDetail(row.answerId || row.id)
  } catch (e) { /* 拦截器已提示 */ } finally { detailLoading.value = false }
}
async function onSave() {
  if (saving.value) return
  if (score.value === null || score.value === undefined || score.value === '') {
    ElMessage.warning('请录入得分')
    return
  }
  const numericScore = Number(score.value)
  if (!Number.isFinite(numericScore) || numericScore < 0 || numericScore > 100) {
    ElMessage.warning('得分应在 0-100 之间')
    return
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
    score: Number(numericScore.toFixed(1)),
    feedback: feedback.value.trim()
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
      detail.value.teacherFeedback = {
        answerId,
        teacherId: detail.value.teacherFeedback?.teacherId,
        content: payload.feedback,
        createdAt: new Date().toISOString()
      }
    }
    ElMessage.success('已保存反馈')
    dialogVisible.value = false
    await load()
  } catch (e) {
    // 保存失败时保持弹窗打开，方便教师修改后重试；错误提示由拦截器统一给出。
  } finally {
    saving.value = false
  }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">教师反馈（本班作答记录）</span></template>
    <el-table :data="list" empty-text="暂无作答记录">
      <el-table-column prop="student" label="学生" width="100" />
      <el-table-column prop="task" label="任务" min-width="180" />
      <el-table-column label="提交时间" width="170">
        <template #default="{ row }">{{ formatTime(row.submittedAt) }}</template>
      </el-table-column>
      <el-table-column prop="score" label="得分" width="80" />
      <el-table-column prop="status" label="状态" width="100" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openFeedback(row)">批改/反馈</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog
    v-model="dialogVisible"
    :title="'反馈：' + (current?.student || '')"
    width="min(920px, 94vw)"
    :show-close="!saving"
    :close-on-click-modal="!saving"
    :close-on-press-escape="!saving"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <p><b>系统反馈：</b>{{ detail.systemFeedback || '—' }}</p>
        <p v-if="detail.timing"><b>用时：</b>{{ formatDuration(detail.timing.durationSeconds) }}</p>
        <el-table
          :data="detail.items || []"
          size="small"
          class="mb"
          max-height="45vh"
        >
          <el-table-column prop="stem" label="题目" min-width="160" />
          <el-table-column prop="type" label="题型" width="90" />
          <el-table-column label="作答" width="140">
            <template #default="{ row }">{{ formatAnswer(row.answer) }}</template>
          </el-table-column>
          <el-table-column prop="score" label="得分" width="70" />
          <el-table-column prop="questionVersion" label="题目版本" width="90" />
          <el-table-column label="差异" min-width="180">
            <template #default="{ row }">
              <div v-for="(d, i) in row.differences || []" :key="i">{{ d.type }}：{{ d.object }}（标准 {{ d.valueA }} / 学生 {{ d.valueB }}）</div>
              <span v-if="!(row.differences || []).length">无</span>
            </template>
          </el-table-column>
          <el-table-column label="标准答案" min-width="120">
            <template #default="{ row }">{{ formatAnswer(row.standardAnswer) }}</template>
          </el-table-column>
        </el-table>
      </template>
    </div>
    <div class="feedback-form">
      <div class="score-row">
        <span class="label">得分</span>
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

<style scoped>.title { font-weight: 600; } .mb { margin-bottom: 12px; }</style>
<style>
.feedback-form { display: flex; flex-direction: column; gap: 12px; }
.feedback-form .score-row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.feedback-form .score-row .label { font-weight: 600; }
.feedback-form .score-row .hint { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
