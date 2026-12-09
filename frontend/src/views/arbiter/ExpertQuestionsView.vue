<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { adjudicationApi } from '@/api'
import { fmtDateTime } from '@/utils/format'

const loading = ref(false)
const replying = ref(false)
const questions = ref([])
const loadError = ref('')

const replyVisible = ref(false)
const current = ref(null)
const replyForm = ref({ conclusion: '', reason: '', kind: '结论' })

const STATUS_LABEL = {
  PENDING: '待回复',
  REPLIED: '已回复',
  NEED_MORE: '需要补充信息',
  UNANSWERABLE: '无法判断'
}
const STATUS_TAG = {
  PENDING: 'warning',
  REPLIED: 'success',
  NEED_MORE: 'info',
  UNANSWERABLE: 'danger'
}
function statusText(status) {
  return STATUS_LABEL[status] || status || '-'
}
function statusTag(status) {
  return STATUS_TAG[status] || 'info'
}
function replyText(row) {
  if (!row) return '—'
  if (row.replyContent != null && String(row.replyContent).trim() !== '') {
    return String(row.replyContent).trim()
  }
  const merged = [row.conclusion, row.reason]
    .filter((value) => value != null && String(value).trim() !== '')
    .join('；')
  return merged || '—'
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    questions.value = (await adjudicationApi.expertQuestions()).records || []
  } catch (e) {
    questions.value = []
    loadError.value = e?.message || '问题列表加载失败'
  } finally {
    loading.value = false
  }
}

function openReply(row) {
  if (row.status !== 'PENDING') {
    ElMessage.info('该问题已经回复')
    return
  }
  current.value = row
  replyForm.value = { conclusion: '', reason: '', kind: '结论' }
  replyVisible.value = true
}

async function onReply() {
  if (replying.value) return
  const questionId = current.value?.questionId || current.value?.id
  if (!questionId) { ElMessage.warning('问题缺少编号，无法回复'); return }
  const { conclusion, reason, kind } = replyForm.value
  const trimmedConclusion = String(conclusion || '').trim()
  const trimmedReason = String(reason || '').trim()
  if (kind === '结论' && !trimmedConclusion) {
    ElMessage.warning('请填写结论')
    return
  }
  // 空回复没有意义，也避免生成一条只有状态没有内容的回复记录。
  if (!trimmedConclusion && !trimmedReason) {
    ElMessage.warning('请填写回复内容')
    return
  }
  replying.value = true
  try {
    await adjudicationApi.expertReply({
      questionId,
      conclusion: trimmedConclusion,
      reason: trimmedReason,
      needMore: kind === '补充',
      unanswerable: kind === '无法判断'
    })
    replyVisible.value = false
    ElMessage.success('已回复')
    await load()
  } catch (e) {
    // 拦截器已提示（如“该问题已回复，请勿重复提交”）
  } finally {
    replying.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">待回复问题</span></template>
    <el-alert
      v-if="loadError"
      type="error"
      :closable="false"
      show-icon
      :title="loadError"
      class="mb"
    />
    <el-table :data="questions" empty-text="暂无待回复问题">
      <el-table-column prop="taskId" label="任务" width="80" />
      <el-table-column label="冲突标签" width="110">
        <template #default="{ row }">{{ row.conflictLabel || row.conflictId || '-' }}</template>
      </el-table-column>
      <el-table-column label="问题内容" min-width="240">
        <template #default="{ row }">
          {{ row.content || [row.guideClause, row.annotatorResults].filter(Boolean).join('；') || '-' }}
        </template>
      </el-table-column>
      <el-table-column label="回复内容" min-width="220">
        <template #default="{ row }">
          <span :class="{ muted: replyText(row) === '—' }">{{ replyText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="回复时间" width="150">
        <template #default="{ row }">{{ fmtDateTime(row.repliedAt) || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="100">
        <template #default="{ row }">
          <el-button v-if="row.status === 'PENDING'" type="primary" size="small" @click="openReply(row)">回复</el-button>
          <span v-else class="muted">已处理</span>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="replyVisible" title="回复问题" width="520px">
    <template v-if="current">
      <p><b>冲突标签：</b>{{ current.conflictLabel || current.conflictId || '-' }}</p>
      <p><b>指南条款：</b>{{ current.guideClause || '-' }}</p>
      <p><b>各标注员结果：</b>{{ current.annotatorResults || current.content || '-' }}</p>
      <el-form label-width="90px">
        <el-form-item label="回复类型">
          <el-radio-group v-model="replyForm.kind">
            <el-radio value="结论">结论</el-radio>
            <el-radio value="补充">需要补充信息</el-radio>
            <el-radio value="无法判断">无法判断</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="replyForm.kind === '结论'" label="结论" required>
          <el-input v-model="replyForm.conclusion" placeholder="请填写明确结论" />
        </el-form-item>
        <el-form-item label="理由" :required="replyForm.kind !== '结论'">
          <el-input v-model="replyForm.reason" type="textarea" :rows="3" placeholder="请说明依据或需要补充的信息" />
        </el-form-item>
      </el-form>
    </template>
    <template #footer>
      <el-button :disabled="replying" @click="replyVisible = false">取消</el-button>
      <el-button type="primary" :loading="replying" @click="onReply">回复</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 12px; }
.muted { color: #909399; }
</style>
