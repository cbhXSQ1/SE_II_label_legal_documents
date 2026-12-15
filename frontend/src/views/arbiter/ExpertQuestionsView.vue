<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { annotationApi, adjudicationApi } from '@/api'
import { normalizeGuideContent } from '@/utils/guide'
import { fmtDateTime } from '@/utils/format'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import SourceDocumentPanel from '@/components/SourceDocumentPanel.vue'
import GuideReferenceDialog from '@/components/GuideReferenceDialog.vue'

const loading = ref(false)
const replying = ref(false)
const questions = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const status = ref('PENDING')
const loadError = ref('')

const replyVisible = ref(false)
const detailVisible = ref(false)
const current = ref(null)
const replyForm = ref({ conclusion: '', reason: '', kind: '结论' })
const replyDiagram = ref([])
const replySegments = ref([])
const guideContent = ref(normalizeGuideContent(null))
const guideInfo = ref({ version: '', scope: '' })
const guideVisible = ref(false)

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
  return row?.taskName || '—'
}
function documentText(row) {
  return row?.documentTitle || '—'
}
function contentPart(content, label) {
  const text = String(content || '')
  if (!text) return ''
  const lines = text.split(/\n|[；;]/)
  for (const line of lines) {
    const value = line.trim()
    if (value.startsWith(label + '：') || value.startsWith(label + ':')) {
      return value.slice(label.length + 1).trim()
    }
  }
  return ''
}
function reasonText(row) {
  return contentPart(row?.content, '裁定理由') || row?.content || '—'
}
function questionSummary(row) {
  const reason = contentPart(row?.content, '裁定理由')
  const results = contentPart(row?.content, '标注结果')
  return reason || results || row?.content || '—'
}
function guideText(row) {
  return row?.guideClause || contentPart(row?.content, '指南条款') || '—'
}
function resultText(row) {
  return row?.annotatorResults || contentPart(row?.content, '标注结果') || '—'
}
const emptyText = computed(() => (status.value === 'PENDING' ? '暂无待回复问题' : '暂无符合条件的专家问题'))
const currentFocusId = computed(() => {
  const row = current.value
  if (!row?.documentText || row.start == null || row.end == null) return ''
  return `conflict-${row.questionId || row.id || row.conflictId || ''}`
})
const currentHighlights = computed(() => {
  const row = current.value
  if (!currentFocusId.value) return []
  const start = Number(row.start)
  const end = Number(row.end)
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return []
  return [{
    id: currentFocusId.value,
    start,
    end,
    label: `${row.conflictLabel || '冲突区间'} [${start}, ${end})`
  }]
})
const currentSourceText = computed(() => current.value?.documentText || current.value?.conflictText || '')

function openDetail(row) {
  current.value = row
  detailVisible.value = true
  replyDiagram.value = []
  replySegments.value = []
  try {
    replyDiagram.value = row?.diagramJson ? JSON.parse(row.diagramJson) : []
  } catch (e) {
    replyDiagram.value = []
  }
  loadDiagramContext(row)
}

async function loadTaskGuide(row) {
  if (!row?.taskId) {
    guideContent.value = normalizeGuideContent(null)
    guideInfo.value = { version: '', scope: '' }
    return
  }
  try {
    const data = await annotationApi.guide(row.taskId, { silent: true })
    guideContent.value = normalizeGuideContent(data)
    guideInfo.value = { version: data?.version || '', scope: data?.scope || '' }
  } catch (e) {
    guideContent.value = normalizeGuideContent(null)
    guideInfo.value = { version: '', scope: '' }
  }
}

async function loadDiagramContext(row) {
  await loadTaskGuide(row)
  if (!row?.taskId || !row?.documentId) return
  try {
    const data = await adjudicationApi.reviewDiagram({
      taskId: row.taskId,
      documentId: row.documentId
    }, { silent: true })
    const segments = data?.segments || data?.data?.segments || []
    if (Array.isArray(segments) && segments.length) replySegments.value = segments
    if (!replyDiagram.value.length) {
      const diagram = data?.diagram || data?.data?.diagram || []
      if (Array.isArray(diagram)) replyDiagram.value = diagram
    }
  } catch (e) {
    // 图示只是辅助信息，读取失败仍允许回复/查看
  }
}

function onReplyDiagramChange(value) {
  replyDiagram.value = value
}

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

async function openReply(row) {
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
  replySegments.value = []
  replyVisible.value = true
  loadDiagramContext(row)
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
      <el-table-column label="任务 / 文书" min-width="180">
        <template #default="{ row }">
          <div class="primary">{{ taskText(row) }}</div>
          <div class="sub">{{ documentText(row) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="区间 / 原文" min-width="150">
        <template #default="{ row }">
          <span class="mono">{{ rangeText(row) }}</span>
          <div class="sub">{{ row.conflictText || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="问题说明" min-width="200">
        <template #default="{ row }">
          <el-popover v-if="(row.content || '').length > 60" placement="top" :width="420" trigger="hover">
            <template #reference>
              <span class="clamp">{{ questionSummary(row) }}</span>
            </template>
            <div class="long-text">{{ row.content }}</div>
          </el-popover>
          <span v-else class="clamp">{{ questionSummary(row) }}</span>
          <div class="sub">指南：{{ guideText(row) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="标注结果" min-width="150">
        <template #default="{ row }">
          <span class="clamp-2">{{ resultText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态 / 时间" width="140">
        <template #default="{ row }">
          <el-tag :type="statusTag(row)" size="small">{{ statusText(row) }}</el-tag>
          <div class="sub">提问 {{ fmtDateTime(row.askedAt) || '—' }}</div>
          <div class="sub">回复 {{ fmtDateTime(row.repliedAt) || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="96" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === 'PENDING'" type="primary" size="small" @click="openReply(row)">回复</el-button>
          <el-button v-else link type="primary" size="small" @click="openDetail(row)">查看</el-button>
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

  <el-dialog v-model="replyVisible" title="回复问题" width="min(1120px, 96vw)" top="5vh" destroy-on-close>
    <div v-if="current" class="question-layout">
      <SourceDocumentPanel
        :text="currentSourceText"
        :title="current.documentTitle || '裁判文书'"
        subtitle="裁判理由原文"
        :highlights="currentHighlights"
        :active-id="currentFocusId"
      />
      <div class="question-main">
        <div class="meta-grid">
          <div class="meta-item"><span>任务</span><b>{{ taskText(current) }}</b></div>
          <div class="meta-item"><span>文书</span><b>{{ documentText(current) }}</b></div>
          <div class="meta-item"><span>冲突区间</span><b class="mono">{{ rangeText(current) }}</b></div>
          <div class="meta-item"><span>问题状态</span><el-tag :type="statusTag(current)" size="small">{{ statusText(current) }}</el-tag></div>
        </div>
        <div class="context-block">
          <div class="context-label">仲裁员的问题说明</div>
          <div class="context-text">{{ reasonText(current) }}</div>
        </div>
        <div class="context-block">
          <div class="context-label">各标注员结果</div>
          <div class="context-text">{{ resultText(current) }}</div>
        </div>
        <div class="context-block">
          <div class="context-label">指南条款</div>
          <div class="context-text">
            {{ guideText(current) }}
            <template v-if="guideInfo.version">
              <span class="guide-version">（本任务指南：{{ guideInfo.version }}）</span>
              <el-button link type="primary" size="small" @click="guideVisible = true">查看本任务指南</el-button>
            </template>
          </div>
        </div>
        <div v-if="replyDiagram.length" class="diagram-block">
          <div class="diagram-title">仲裁员提交的裁定图示（可拖动节点微调，随回复保存）</div>
          <ArgumentDiagram :diagrams="replyDiagram" :segments="replySegments" :rules="guideContent.diagramRules" @change="onReplyDiagramChange" />
        </div>
        <el-form label-width="88px" class="reply-form">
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
      </div>
    </div>
    <template #footer>
      <el-button :disabled="replying" @click="replyVisible = false">取消</el-button>
      <el-button type="primary" :loading="replying" @click="onReply">回复</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="detailVisible" title="问题与回复" width="min(1120px, 96vw)" top="5vh" destroy-on-close>
    <div v-if="current" class="question-layout">
      <SourceDocumentPanel
        :text="currentSourceText"
        :title="current.documentTitle || '裁判文书'"
        subtitle="裁判理由原文"
        :highlights="currentHighlights"
        :active-id="currentFocusId"
      />
      <div class="question-main">
        <div class="meta-grid">
          <div class="meta-item"><span>任务</span><b>{{ taskText(current) }}</b></div>
          <div class="meta-item"><span>文书</span><b>{{ documentText(current) }}</b></div>
          <div class="meta-item"><span>冲突区间</span><b class="mono">{{ rangeText(current) }}</b></div>
          <div class="meta-item"><span>问题状态</span><el-tag :type="statusTag(current)" size="small">{{ statusText(current) }}</el-tag></div>
        </div>
        <div class="context-block">
          <div class="context-label">仲裁员的问题说明</div>
          <div class="context-text">{{ reasonText(current) }}</div>
        </div>
        <div class="context-block">
          <div class="context-label">各标注员结果</div>
          <div class="context-text">{{ resultText(current) }}</div>
        </div>
        <div class="context-block">
          <div class="context-label">指南条款</div>
          <div class="context-text">
            {{ guideText(current) }}
            <template v-if="guideInfo.version">
              <span class="guide-version">（本任务指南：{{ guideInfo.version }}）</span>
              <el-button link type="primary" size="small" @click="guideVisible = true">查看本任务指南</el-button>
            </template>
          </div>
        </div>
        <div class="context-block answer-block">
          <div class="context-label">专家回复</div>
          <div class="context-text">{{ replyText(current) }}</div>
        </div>
        <div v-if="replyDiagram.length" class="diagram-block">
          <div class="diagram-title">裁定图示</div>
          <ArgumentDiagram :diagrams="replyDiagram" :segments="replySegments" :rules="guideContent.diagramRules" readonly />
        </div>
      </div>
    </div>
    <template #footer>
      <el-button type="primary" @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>
  <GuideReferenceDialog v-model="guideVisible" :task-id="current?.taskId || ''" />
</template>

<style scoped>
.question-layout { display: flex; gap: 14px; align-items: stretch; min-height: 460px; }
.question-layout :deep(.source-shell) { --source-expanded: clamp(300px, 34vw, 430px); height: min(66vh, 640px); min-height: 420px; }
.question-main { flex: 1; min-width: 0; max-height: min(66vh, 640px); overflow: auto; overscroll-behavior: contain; padding-right: 4px; }
.meta-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 14px; margin-bottom: 12px; }
.meta-item { display: flex; align-items: center; gap: 8px; min-width: 0; font-size: 13px; }
.meta-item > span { flex: none; color: var(--faint); }
.meta-item > b { font-weight: 500; color: var(--ink); word-break: break-word; }
.context-block { margin-bottom: 12px; padding: 10px 12px; border: 1px solid var(--line); border-radius: 8px; background: #fdfbf7; }
.context-label { font-size: 12px; color: var(--faint); margin-bottom: 5px; }
.context-text { font-size: 13.5px; line-height: 1.75; color: var(--ink); white-space: pre-wrap; word-break: break-word; }
.answer-block { background: #f4f9f1; border-color: #d5e7cc; }
.guide-version { color: var(--muted); font-size: 12px; }
.reply-form { margin-top: 6px; }
.diagram-block { margin: 10px 0 14px; padding: 10px; background: #faf8f3; border: 1px solid var(--line); border-radius: 8px; }
.diagram-title { font-weight: 600; margin-bottom: 8px; color: var(--ink-2); }
@media (max-width: 900px) {
  .question-layout { flex-direction: column; }
  .question-layout :deep(.source-shell) { width: 100%; height: 320px; min-height: 260px; }
  .question-main { max-height: none; overflow: visible; }
  .meta-grid { grid-template-columns: 1fr; }
}
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.head-actions { display: flex; align-items: center; gap: 8px; }
.primary { font-weight: 600; word-break: break-all; }
.sub { color: var(--faint); font-size: 12px; word-break: break-all; }
.mono { font-family: Consolas, Monaco, monospace; }
.clamp { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.clamp-2 { display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.long-text { white-space: pre-wrap; line-height: 1.6; word-break: break-word; }
.mb { margin-bottom: 12px; }
.muted { color: var(--faint); }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; overflow-x: auto; }
</style>
