<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { aiApi } from '@/api'
import request from '@/api/request'
import { fmtDateTime } from '@/utils/format'
import { IDENTITIES, identityName } from '@/utils/dict'
import { readableErrorMessage, toolLabel } from '@/utils/ai'

const loading = ref(false)
const loadError = ref('')
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const filters = ref({ identity: '' })
const detailVisible = ref(false)
const detail = ref(null)
const detailLoading = ref(false)

const identityOptions = computed(() => [
  { value: '', label: '全部身份' },
  ...Object.entries(IDENTITIES).map(([value, label]) => ({ value, label }))
])

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await aiApi.conversations({
      identity: filters.value.identity || '',
      page: page.value,
      size: size.value
    })
    rows.value = data?.records || []
    total.value = Number(data?.total || 0)
  } catch (e) {
    rows.value = []
    total.value = 0
    loadError.value = readableErrorMessage(e, '对话记录加载失败，请重试')
  } finally {
    loading.value = false
  }
}

async function openDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await aiApi.conversation(row.conversationId)
  } catch (e) {
    ElMessage.error(e?.message || '对话加载失败')
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

async function download(row) {
  try {
    const blob = await aiApi.exportConversation(row.conversationId)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `ai-conversation-${row.conversationId}.json`
    document.body.appendChild(link)
    link.click()
    link.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (e) {
    ElMessage.error(e?.message || '下载失败')
  }
}

// 预留后端 DELETE /app/ai/conversations/{id}；后端尚未上线时给出可读提示而不是原始 404
async function removeConversation(row) {
  if (!row?.conversationId) return
  const title = row.title || '未命名对话'
  try {
    await ElMessageBox.confirm(`删除对话“${title}”？删除后无法恢复。`, '删除对话', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  try {
    await request.delete(`/ai/conversations/${encodeURIComponent(row.conversationId)}`, { silent: true })
    ElMessage.success('对话已删除')
    if (detail.value?.summary?.conversationId === row.conversationId) {
      detailVisible.value = false
      detail.value = null
    }
    await load()
  } catch (e) {
    const status = e?.response?.status
    if (status === 404 || /404|not found/i.test(String(e?.message || ''))) {
      ElMessage.warning('当前后端暂不支持删除对话，请稍后再试')
    } else {
      ElMessage.error(readableErrorMessage(e, '删除失败'))
    }
  }
}

function scopeLabel(row) {
  const type = String(row?.scopeType || '').toUpperCase()
  if (type === 'SITE') return '网站介绍与法律咨询'
  if (type === 'EXERCISE') return `练习 · ${row.scopeName || row.scopeId}`
  return `任务 · ${row.scopeName || row.scopeId}`
}

function displayIdentity(value) {
  const raw = String(value || '')
  return identityName(raw) || raw || '—'
}

function onPageChange(next) {
  page.value = next
  load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <div>
          <div class="title">AI 对话记录</div>
          <div class="subtitle">当前账号的所有 AI 对话，可按身份筛选；列表只加载摘要，下载时再读取完整 JSON。</div>
        </div>
        <div class="actions">
          <el-select v-model="filters.identity" size="small" style="width: 150px;" @change="page = 1; load()">
            <el-option v-for="item in identityOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button size="small" @click="load">刷新</el-button>
        </div>
      </div>
    </template>

    <el-alert v-if="loadError" type="error" :closable="false" show-icon class="load-error" :title="loadError">
      <el-button link type="primary" size="small" @click="load">重试</el-button>
    </el-alert>

    <el-table :data="rows" table-layout="fixed" class="ai-table" empty-text="暂无 AI 对话">
      <el-table-column label="标题" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">{{ row.title || '未命名对话' }}</template>
      </el-table-column>
      <el-table-column label="上下文" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">{{ scopeLabel(row) }}</template>
      </el-table-column>
      <el-table-column label="身份" width="100" show-overflow-tooltip>
        <template #default="{ row }">{{ displayIdentity(row.identity) }}</template>
      </el-table-column>
      <el-table-column prop="messageCount" label="消息数" width="80" />
      <el-table-column label="最后摘要" min-width="180" show-overflow-tooltip>
        <template #default="{ row }"><span class="preview">{{ row.lastPreview || '—' }}</span></template>
      </el-table-column>
      <el-table-column label="更新时间" width="160" show-overflow-tooltip>
        <template #default="{ row }">{{ fmtDateTime(row.updatedAt) || row.updatedAt || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="190">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button link type="primary" size="small" @click="openDetail(row)">查看</el-button>
            <el-button link type="primary" size="small" @click="download(row)">下载 JSON</el-button>
            <el-button link type="danger" size="small" @click="removeConversation(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination background layout="total, prev, pager, next" :total="total" :page-size="size"
                     :current-page="page" @current-change="onPageChange" />
    </div>
  </el-card>

  <el-dialog v-model="detailVisible" title="AI 对话详情" width="min(760px, 94vw)">
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="标题">{{ detail.summary.title }}</el-descriptions-item>
          <el-descriptions-item label="身份">{{ displayIdentity(detail.summary.identity) }}</el-descriptions-item>
          <el-descriptions-item label="上下文">{{ scopeLabel(detail.summary) }}</el-descriptions-item>
          <el-descriptions-item label="消息数">{{ detail.summary.messageCount }}</el-descriptions-item>
        </el-descriptions>
        <div class="message-list">
          <div v-for="message in detail.messages" :key="message.messageId" class="message" :class="message.role">
            <div class="role">{{ message.role === 'user' ? '用户' : message.role === 'assistant' ? 'AI' : '工具' }}</div>
            <div class="body">{{ message.content || (message.toolCalls?.length ? '工具调用：' + message.toolCalls.map(x => toolLabel(x.name)).join('、') : '') }}</div>
          </div>
        </div>
      </template>
    </div>
    <template #footer>
      <el-button v-if="detail" @click="download(detail.summary)">下载 JSON</el-button>
      <el-button type="primary" @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap; align-items: flex-start; }
.title { font-family: var(--font-display); font-weight: 600; font-size: 17px; }
.subtitle { margin-top: 4px; color: var(--muted); font-size: 12.5px; line-height: 1.6; }
.actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.preview { color: var(--muted); }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.message-list { margin-top: 14px; max-height: 420px; overflow: auto; display: flex; flex-direction: column; gap: 10px; }
.message { border: 1px solid var(--line); border-radius: 8px; padding: 8px 10px; background: #fff; }
.message.user { background: #f0f5ff; }
.message.tool { background: #f7f7f7; }
.role { font-size: 11px; color: var(--faint); margin-bottom: 4px; }
.body { white-space: pre-wrap; line-height: 1.7; color: var(--ink); font-size: 13px; }
.ai-table { width: 100%; }
.ai-table :deep(.el-table__cell) { vertical-align: middle; }
.row-actions { display: flex; align-items: center; flex-wrap: nowrap; gap: 2px; white-space: nowrap; }
.row-actions :deep(.el-button + .el-button) { margin-left: 0; }
.load-error { margin-bottom: 10px; }
@media (max-width: 700px) {
  .actions { width: 100%; }
  .actions :deep(.el-select) { flex: 1; min-width: 120px; }
}
</style>
