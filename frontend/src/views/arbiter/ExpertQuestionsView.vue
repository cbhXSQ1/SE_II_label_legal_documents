<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { adjudicationApi } from '@/api'
import { fmtDateTime } from '@/utils/format'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'

const loading = ref(false)
const replying = ref(false)
const questions = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const status = ref('PENDING')
const loadError = ref('')

const replyVisible = ref(false)
const current = ref(null)
const replyForm = ref({ conclusion: '', reason: '', kind: '结论' })
const replyDiagram = ref([])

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
const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待回复' },
  { value: 'REPLIED', label: '已回复' },
  { value: 'NEED_MORE', label: '需要补充信息' },
  { value: 'UNANSWERABLE', label: '无法判断' }
]
function statusText(row) {
  return row?.statusLabel || STATUS_LABEL[row?.status] || row?.status || '-'
}
function statusTag(row) {
  return STATUS_TAG[row?.status] || 'info'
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
function rangeText(row) {
  if (row?.start == null || row?.end == null) return '—'
  return `[${row.start}, ${row.end})`
}
function taskText(row) {
  return row?.taskName || row?.taskId || '—'
}
function documentText(row) {
  return row?.documentTitle || row?.documentId || '—'
}
const emptyText = computed(() => (status.value === 'PENDING' ? '暂无待回复问题' : '暂无符合条件的专家问题'))

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const params = { page: page.value, size: size.value }
    if (status.value) params.status = status.value
    const data = await adjudicationApi.expertQuestions(params)
    const payload = Array.isArray(data) ? { records: data, total: data.length } : (data || {})
    questions.value = payload.records || []
    total.value = Number(payload.total)
    if (!Number.isFinite(total.value)) total.value = questions.value.length
  } catch (e) {
    questions.value = []
    total.value = 0
    loadError.value = e?.message || '问题列表加载失败'
  } finally {
    loading.value = false
  }
}

function onFilterChange() {
  page.value = 1
  load()
}

function onPageChange(next) {
  page.value = next
  load()
}

function openReply(row) {
  if (row.status !== 'PENDING') {
    ElMessage.info('该问题已经回复')
    return
  }
  current.value = row
  replyForm.value = { conclusion: '', reason: '', kind: '结论' }
  try {
    replyDiagram.value = row?.diagramJson ? JSON.parse(row.diagramJson) : []
  } catch (e) {
    replyDiagram.value = []
  }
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
      unanswerable: kind === '无法判断',
      diagram: replyDiagram.value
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
    <template #header>
      <div class="head">
        <span class="title">专家问题</span>
        <div class="head-actions">
          <el-select v-model="status" size="small" style="width: 140px;" @change="onFilterChange">
            <el-option v-for="item in STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
        </div>
      </div>
    </template>
    <el-alert
      v-if="loadError"
      type="error"
      :closable="false"
      show-icon
      :title="loadError"
      class="mb"
    />
    <el-table :data="questions" :empty-text="emptyText">
      <el-table-column label="任务" min-width="140">
        <template #default="{ row }">
          <div class="primary">{{ taskText(row) }}</div>
          <div class="sub">{{ row.taskId || '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="文书" min-width="140">
        <template #default="{ row }">
          <div class="primary">{{ documentText(row) }}</div>
          <div class="sub">{{ row.documentId || '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="区间" width="110">
        <template #default="{ row }">
          <span class="mono">{{ rangeText(row) }}</span>
          <div class="sub">{{ row.conflictLabel || row.conflictId || '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="原文" min-width="180">
        <template #default="{ row }">
          <span :class="{ muted: !row.conflictText }">{{ row.conflictText || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="指南条款" min-width="130">
        <template #default="{ row }">
          <span :class="{ muted: !row.guideClause }">{{ row.guideClause || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="标注结果" min-width="170">
        <template #default="{ row }">
          <span :class="{ muted: !row.annotatorResults }">{{ row.annotatorResults || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="回复内容" min-width="180">
        <template #default="{ row }">
          <span :class="{ muted: replyText(row) === '—' }">{{ replyText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="时间" width="150">
        <template #default="{ row }">
          <div class="sub">提问 {{ fmtDateTime(row.askedAt) || '—' }}</div>
          <div class="sub">回复 {{ fmtDateTime(row.repliedAt) || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="statusTag(row)" size="small">{{ statusText(row) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="100">
        <template #default="{ row }">
          <el-button v-if="row.status === 'PENDING'" type="primary" size="small" @click="openReply(row)">回复</el-button>
          <span v-else class="muted">已处理</span>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="total > size" class="pager">
      <el-pagination
        background
        layout="prev, pager, next, total"
        :current-page="page"
        :page-size="size"
        :total="total"
        @current-change="onPageChange"
      />
    </div>
  </el-card>

  <el-dialog v-model="replyVisible" title="回复问题" width="560px">
    <template v-if="current">
      <p><b>任务：</b>{{ taskText(current) }}</p>
      <p><b>文书：</b>{{ documentText(current) }}</p>
      <p><b>区间：</b>{{ rangeText(current) }}　<b>冲突：</b>{{ current.conflictLabel || current.conflictId || '-' }}</p>
      <p><b>原文：</b>{{ current.conflictText || '-' }}</p>
      <div v-if="replyDiagram.length" class="diagram-block">
        <div class="diagram-title">仲裁员提交的裁定图示</div>
        <ArgumentDiagram :diagrams="replyDiagram" :segments="[]" :rules="{}" />
      </div>
      <el-empty v-else description="该问题没有附图" :image-size="50" />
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
.diagram-block { margin: 10px 0 14px; padding: 10px; background: #faf8f3; border: 1px solid var(--line); border-radius: 8px; }
.diagram-title { font-weight: 600; margin-bottom: 8px; color: var(--ink-2); }
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.head-actions { display: flex; align-items: center; gap: 8px; }
.primary { font-weight: 600; word-break: break-all; }
.sub { color: var(--faint); font-size: 12px; word-break: break-all; }
.mono { font-family: Consolas, Monaco, monospace; }
.mb { margin-bottom: 12px; }
.muted { color: var(--faint); }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; overflow-x: auto; }
</style>
