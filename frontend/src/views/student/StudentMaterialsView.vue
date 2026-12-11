<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { studentApi, fileApi } from '@/api'

const loading = ref(false)
const list = ref([])
const loadError = ref('')
const detailVisible = ref(false)
const current = ref(null)
const openedAt = ref(0)
const confirming = ref(false)

function openMaterial(row) {
  current.value = row
  detailVisible.value = true
  openedAt.value = Date.now()
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

const attachmentFileId = computed(() => current.value?.fileId || '')
const attachmentName = computed(() => current.value?.fileName || '')
const canPreview = computed(() => {
  const name = String(current.value?.fileName || current.value?.fileFormat || current.value?.format || '').toLowerCase()
  // SVG 可携带脚本，只允许下载，不在浏览器中直接打开预览。
  return /\.(pdf|png|jpe?g|gif|webp|txt|md|csv)$/.test(name)
    || /^(pdf|png|jpe?g|gif|webp|txt|md|csv)$/.test(name)
})

function triggerBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName || '附件'
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 2000)
}

function attachmentErrorMessage(error) {
  const message = String(error?.message || '')
  return message.includes('接口不存在') ? '附件服务暂不可用，请联系管理员' : '附件下载失败，请重试'
}

async function downloadAttachment() {
  if (!attachmentFileId.value) { ElMessage.warning('该材料没有附件'); return }
  try {
    triggerBlob(await fileApi.download(attachmentFileId.value), attachmentName.value)
  } catch (e) { ElMessage.error(attachmentErrorMessage(e)) }
}

async function previewAttachment() {
  if (!attachmentFileId.value) { ElMessage.warning('该材料没有附件'); return }
  try {
    const blob = await fileApi.download(attachmentFileId.value)
    const url = URL.createObjectURL(blob)
    const win = window.open(url, '_blank')
    if (!win) ElMessage.warning('浏览器拦截了新窗口，请使用“下载附件”')
    setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (e) { ElMessage.error(attachmentErrorMessage(e)) }
}

// 业务错误统一用中文提示，避免把 Axios 的英文信息透出给用户
function chineseMessage(error, fallback) {
  const raw = error?.response?.data?.message || error?.message || ''
  return /[\u4e00-\u9fa5]/.test(raw) ? raw : fallback
}

const emptyText = computed(() => (loadError.value ? '学习材料加载失败，请重试' : '暂无学习材料'))

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    list.value = (await studentApi.materials()).materials || []
  } catch (e) {
    list.value = []
    loadError.value = chineseMessage(e, '学习材料加载失败，请重试')
  } finally { loading.value = false }
}

async function confirmRead() {
  if (!current.value || confirming.value) return
  const durationSeconds = openedAt.value
    ? Math.max(0, Math.round((Date.now() - openedAt.value) / 1000))
    : 0
  confirming.value = true
  try {
    await studentApi.confirmMaterialRead({ materialId: current.value.id, durationSeconds })
    ElMessage.success('已确认理解')
    detailVisible.value = false
    await load()
  } catch (e) {
    // 保持弹窗打开，便于用户重试；拦截器已弹出中文业务错误，这里兜底非中文信息
    const raw = e?.response?.data?.message || e?.message || ''
    if (!/[\u4e00-\u9fa5]/.test(raw)) ElMessage.error('确认学习失败，请重试')
  } finally { confirming.value = false }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">学习材料（本班已发布）</span></template>
    <el-alert v-if="loadError" type="error" :closable="false" class="load-error">
      <template #title>
        {{ loadError }}
        <el-button link type="primary" @click="load">重试</el-button>
      </template>
    </el-alert>
    <el-table :data="list" :empty-text="emptyText">
      <el-table-column prop="title" label="标题" min-width="200" />
      <el-table-column prop="type" label="类型" width="100" />
      <el-table-column prop="guideVersion" label="指南版本" width="100" />
      <el-table-column prop="status" label="发布状态" width="100" />
      <el-table-column label="发布时间" width="170">
        <template #default="{ row }">{{ formatTime(row.publishedAt) }}</template>
      </el-table-column>
      <el-table-column prop="completionStatus" label="完成状态" width="100" />
      <el-table-column label="附件" min-width="160">
        <template #default="{ row }">
          <span v-if="row.fileId">{{ row.fileName || ('附件.' + (row.fileFormat || 'bin')) }}</span>
          <span v-else>无</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openMaterial(row)">打开学习</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="学习材料" width="min(520px, 94vw)">
    <template v-if="current">
      <p><b>标题：</b>{{ current.title }}</p>
      <p><b>类型：</b>{{ current.type }}</p>
      <p><b>指南版本：</b>{{ current.guideVersion }}</p>
      <p><b>发布时间：</b>{{ formatTime(current.publishedAt) }}</p>
      <p v-if="current.content"><b>正文：</b>{{ current.content }}</p>
      <p v-if="current.points?.length"><b>知识点：</b>{{ current.points.join('、') }}</p>
      <div v-if="attachmentFileId" class="attachment">
        <span><b>附件：</b>{{ attachmentName || '已上传附件' }}</span>
        <div class="attachment-actions">
          <el-button v-if="canPreview" link type="primary" @click="previewAttachment">预览</el-button>
          <el-button link type="primary" @click="downloadAttachment">下载附件</el-button>
        </div>
      </div>
    </template>
    <template #footer>
      <el-button :disabled="confirming" @click="detailVisible = false">关闭</el-button>
      <el-button type="primary" :loading="confirming" @click="confirmRead">我已阅读并理解</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.load-error { margin-bottom: 12px; }
.attachment { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.attachment-actions { display: flex; align-items: center; gap: 4px; }
</style>
