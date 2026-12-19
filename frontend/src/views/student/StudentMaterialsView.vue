<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { studentApi, fileApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { isNotInClassMessage } from '@/utils/classEnrollment'

const {
  loading,
  data: list,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState([])
const notInClass = computed(() => isNotInClassMessage(loadError.value))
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

// 加载失败时保留旧列表并置页面内错误/警告，不把失败当“暂无学习材料”
function load() {
  return run(async ({ silent }) => {
    const result = await studentApi.materials({ silent })
    return result.materials || []
  })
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
    <LoadError
      v-if="loadError && !notInClass"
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
    <el-empty v-else-if="notInClass" description="尚未加入班级" :image-size="72">
      <div class="empty-tip">你的账号尚未加入班级，暂时没有可查看的学习材料。请等待教学管理员完成分班，或联系任课教师 / 管理员。</div>
    </el-empty>
    <el-table v-else-if="!loadError" :data="list" empty-text="暂无学习材料">
      <el-table-column label="材料" min-width="240">
        <template #default="{ row }">
          <div class="primary">{{ row.title }}</div>
          <div class="sub">
            {{ row.type || '材料' }}
            <template v-if="row.guideVersion"> · 指南 {{ row.guideVersion }}</template>
            <template v-if="row.fileId"> · {{ row.fileName || ('附件.' + (row.fileFormat || 'bin')) }}</template>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="发布状态" width="100" />
      <el-table-column label="发布时间" width="160">
        <template #default="{ row }">{{ formatTime(row.publishedAt) }}</template>
      </el-table-column>
      <el-table-column prop="completionStatus" label="完成状态" width="100" />
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openMaterial(row)">打开学习</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="学习材料" width="min(520px, 94vw)" append-to-body>
    <template v-if="current">
      <p><b>标题：</b>{{ current.title }}</p>
      <p><b>类型：</b>{{ current.type }}</p>
      <p><b>指南版本：</b>{{ current.guideVersion }}</p>
      <p><b>发布时间：</b>{{ formatTime(current.publishedAt) }}</p>
      <p v-if="current.content"><b>正文：</b>{{ current.content }}</p>
      <p v-if="(current.pointNames && current.pointNames.length) || (current.points && current.points.length)">
        <b>知识点：</b>{{ ((current.pointNames && current.pointNames.length) ? current.pointNames : current.points).join('、') }}
      </p>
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
.primary { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 2px; word-break: break-all; }
.attachment { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.attachment-actions { display: flex; align-items: center; gap: 4px; }
.empty-tip { max-width: 420px; color: var(--faint); font-size: 13px; line-height: 1.7; text-align: center; }
</style>
