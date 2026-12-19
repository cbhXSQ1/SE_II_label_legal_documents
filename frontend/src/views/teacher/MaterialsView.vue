<script setup>
import { ref, reactive, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teacherApi, guideApi, fileApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { attachmentOf, materialStatus } from '@/utils/teachingPresentation'
import {
  MATERIAL_ACCEPT,
  MATERIAL_EXTENSIONS,
  MATERIAL_UNSUPPORTED,
  validateUploadFile
} from '@/utils/uploadRules'

const TYPES = ['指南讲解', '标准样例', '讲义', '微课']
const {
  loading,
  data,
  error: loadError,
  warning: refreshWarning,
  run,
  reloadAfter
} = useLoadState({ materials: [], classes: [] })
// 模板沿用 list/classes/classOptions，加载失败时保留上一次成功的数据
const list = computed(() => data.value.materials)
const classes = computed(() => data.value.classes)
const classOptions = computed(() => {
  const ids = classes.value.map((c) => c.classId).filter(Boolean)
  return [...new Set([...ids, ...list.value.map((m) => m.classId).filter(Boolean)])]
})
const dialogVisible = ref(false)
// fileId 保存“已有附件”，编辑时未重新选择文件就原样回传，避免保存后附件丢失
const form = reactive({ id: '', title: '', type: '指南讲解', guideVersion: '', pointIds: [], classId: '', content: '', fileId: '', fileName: '', publish: false })
const guides = ref([])
const points = ref([])
const fileList = ref([])
const selectedFile = ref(null)
const uploading = ref(false)

const hasFile = computed(() => !!selectedFile.value)
const hasAttachment = computed(() => hasFile.value || !!form.fileId)
const attachmentName = computed(() => form.fileName || form.fileId || '')

function load() {
  return run(async ({ silent }) => {
    const [materials, classList] = await Promise.all([
      teacherApi.materials(undefined, { silent }),
      teacherApi.classes({ silent }).catch(() => [])
    ])
    return {
      materials: materials.records || [],
      classes: classList || []
    }
  })
}

async function loadPoints() {
  try {
    points.value = (await teacherApi.points({ page: 1, size: 200 })).records || []
  } catch (e) { /* ignore */ }
}

async function openCreate() {
  const [g] = await Promise.all([
    guideApi.list().catch(() => ({ versions: [] })),
    loadPoints()
  ])
  guides.value = g.versions || []
  Object.assign(form, {
    id: '',
    title: '',
    type: '指南讲解',
    guideVersion: '',
    pointIds: [],
    classId: classOptions.value[0] || '',
    content: '',
    fileId: '',
    fileName: '',
    publish: false
  })
  fileList.value = []
  selectedFile.value = null
  dialogVisible.value = true
}

async function openEdit(row) {
  const g = await guideApi.list().catch(() => ({ versions: [] }))
  guides.value = g.versions || []
  await loadPoints()
  Object.assign(form, {
    id: row.materialId || row.id,
    title: row.title || '',
    type: row.type || '指南讲解',
    guideVersion: row.guideVersion || '',
    // 兼容 pointIds / points 两种字段，编辑时不丢知识点
    pointIds: (row.pointIds || row.points || []).slice(),
    classId: row.classId || '',
    content: row.content == null ? '' : row.content,
    fileId: row.fileId || '',
    fileName: row.fileName || row.attachmentName || '',
    // 保存时原样回传当前发布状态，避免“保存修改”把已发布材料改回草稿
    publish: isPublished(row)
  })
  fileList.value = []
  selectedFile.value = null
  dialogVisible.value = true
}

function onFileChange(file, files) {
  const raw = file.raw || null
  const error = validateUploadFile(raw, MATERIAL_EXTENSIONS, MATERIAL_UNSUPPORTED)
  if (error) {
    ElMessage.error(error)
    selectedFile.value = null
    fileList.value = []
    return
  }
  selectedFile.value = raw
  // 清掉预览用的 fileList 上多余的文件名，避免和旧附件混淆
  fileList.value = files.slice(-1)
}

function onFileRemove() {
  selectedFile.value = null
  fileList.value = []
}

function onFileExceed() {
  ElMessage.warning('一次只能上传一个材料文件，请先移除已选文件')
}

async function uploadSelectedFile() {
  // 没有选择新文件时沿用已有 fileId（只改正文也能保存）
  if (!selectedFile.value) return form.fileId || ''
  const formData = new FormData()
  formData.append('file', selectedFile.value)
  formData.append('type', 'MATERIAL')
  const uploaded = await fileApi.upload(formData)
  return uploaded.fileId
}

function attachmentFileName() {
  return form.fileName || form.fileId || '附件'
}

function triggerBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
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
  if (!form.fileId) { ElMessage.warning('该材料还没有附件'); return }
  try {
    triggerBlob(await fileApi.download(form.fileId), attachmentFileName())
  } catch (e) { ElMessage.error(attachmentErrorMessage(e)) }
}

// SVG 等可携带脚本的格式不在浏览器内直接打开，只允许下载。
function previewSupported(name) {
  return /\.(pdf|png|jpe?g|gif|webp|txt|md|csv)$/i.test(String(name || ''))
    || /^(pdf|png|jpe?g|gif|webp|txt|md|csv)$/i.test(String(name || ''))
}

async function previewAttachment() {
  if (!form.fileId) { ElMessage.warning('该材料还没有附件'); return }
  if (!previewSupported(form.fileName || form.fileId)) {
    ElMessage.warning('该格式不支持在线预览，请使用“下载”')
    return
  }
  try {
    const blob = await fileApi.download(form.fileId)
    const url = URL.createObjectURL(blob)
    const win = window.open(url, '_blank')
    if (!win) ElMessage.warning('浏览器拦截了新窗口，请使用“下载附件”')
    setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (e) { ElMessage.error(attachmentErrorMessage(e)) }
}

// 列表行直接预览/下载附件，不必先打开编辑弹窗。
async function previewRow(row) {
  const attachment = attachmentOf(row)
  if (!attachment.fileId) { ElMessage.warning('该材料还没有附件'); return }
  if (!previewSupported(attachment.fileName || attachment.fileFormat)) {
    ElMessage.warning('该格式不支持在线预览，请使用“下载”')
    return
  }
  try {
    const blob = await fileApi.download(attachment.fileId)
    const url = URL.createObjectURL(blob)
    const win = window.open(url, '_blank')
    if (!win) ElMessage.warning('浏览器拦截了新窗口，请使用“下载”')
    setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (e) { ElMessage.error(attachmentErrorMessage(e)) }
}

async function downloadRow(row) {
  const attachment = attachmentOf(row)
  if (!attachment.fileId) { ElMessage.warning('该材料还没有附件'); return }
  try {
    triggerBlob(await fileApi.download(attachment.fileId), attachment.fileName || attachment.label || '附件')
  } catch (e) { ElMessage.error(attachmentErrorMessage(e)) }
}

async function onSave() {
  const title = (form.title || '').trim()
  if (!title || !form.guideVersion) { ElMessage.warning('请填写标题并选择指南版本'); return }
  if (!form.classId) { ElMessage.warning('请选择班级（暂无班级列表时可手动输入班级 ID）'); return }
  const fileError = selectedFile.value
    ? validateUploadFile(selectedFile.value, MATERIAL_EXTENSIONS, MATERIAL_UNSUPPORTED)
    : ''
  if (fileError) { ElMessage.error(fileError); return }
  const duplicate = list.value.find((item) => {
    const itemId = item.materialId || item.id
    return itemId !== form.id
      && (item.title || '').trim() === title
      && (item.classId || '') === form.classId
  })
  if (duplicate) {
    try {
      await ElMessageBox.confirm(
        `班级「${className(form.classId)}」下已存在同名材料「${title}」，是否仍要保存？`,
        '标题重复',
        { type: 'warning', confirmButtonText: '仍要保存', cancelButtonText: '返回修改' }
      )
    } catch (e) {
      return
    }
  }
  uploading.value = true
  try {
    const fileId = await uploadSelectedFile()
    const payload = {
      id: form.id,
      title,
      type: form.type,
      guideVersion: form.guideVersion,
      pointIds: form.pointIds,
      classId: form.classId,
      content: form.content,
      fileId,
      // 保持原有发布状态；发布/下架由列表按钮单独操作
      publish: form.publish
    }
    await teacherApi.saveMaterial(payload)
    ElMessage.success(form.id ? '修改已保存' : '已保存为草稿')
    dialogVisible.value = false
    await load()
  } catch (e) { /* 拦截器已提示 */ } finally { uploading.value = false }
}

function className(classId) {
  return classes.value.find((item) => item.classId === classId)?.name || classId
}
function isPublished(row) {
  return materialStatus(row).code === 'PUBLISHED'
}
function statusText(row) {
  return materialStatus(row).label
}
function statusTag(row) {
  return materialStatus(row).tag
}

// 发布与下架是两个独立动作，和“保存”分开调用
async function onStatus(row, status) {
  try {
    await reloadAfter(() => teacherApi.materialStatus({ id: row.materialId || row.id, status }))
  } catch (e) { return }
  ElMessage.success(status === '已下架' ? '已下架，本班学生不再看到该材料' : '已发布，本班学生可以查看')
}
function onRowCommand(command, row) {
  if (command === 'preview') return previewRow(row)
  if (command === 'download') return downloadRow(row)
  if (command === 'publish') return onStatus(row, '已发布')
  if (command === 'unpublish') return onStatus(row, '已下架')
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head"><span class="title">学习材料</span><el-button type="primary" @click="openCreate">新建学习材料</el-button></div>
    </template>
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
    <el-table v-if="!loadError" :data="list" empty-text="暂无学习材料">
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column prop="type" label="类型" width="100" />
      <el-table-column prop="guideVersion" label="指南版本" width="100" />
      <el-table-column label="班级" width="120">
        <template #default="{ row }">{{ className(row.classId) }}</template>
      </el-table-column>
      <el-table-column label="附件" min-width="200">
        <template #default="{ row }">
          <template v-if="attachmentOf(row).fileId">
            <div class="file-name">{{ attachmentOf(row).label }}</div>
            <div class="file-meta">
              {{ (attachmentOf(row).fileFormat || '未知格式').toUpperCase() }}
            </div>
          </template>
          <span v-else class="file-meta">无附件</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="statusTag(row)" size="small">{{ statusText(row) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button link type="primary" class="row-action-btn" @click="openEdit(row)">修改</el-button>
            <el-dropdown trigger="click" class="row-action-dropdown" @command="(command) => onRowCommand(command, row)">
              <el-button link type="primary" class="row-action-btn">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="attachmentOf(row).fileId" command="preview">预览</el-dropdown-item>
                  <el-dropdown-item v-if="attachmentOf(row).fileId" command="download">下载</el-dropdown-item>
                  <el-dropdown-item v-if="!isPublished(row)" command="publish">发布</el-dropdown-item>
                  <el-dropdown-item v-else command="unpublish">下架</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="dialogVisible" :title="form.id ? '修改学习材料' : '新建学习材料'" width="560px" append-to-body>
    <el-form label-width="90px">
      <el-form-item label="标题"><el-input v-model="form.title" /></el-form-item>
      <el-form-item label="材料类型">
        <el-select v-model="form.type" style="width: 100%;">
          <el-option v-for="t in TYPES" :key="t" :label="t" :value="t" />
        </el-select>
      </el-form-item>
      <el-form-item label="指南版本">
        <el-select v-model="form.guideVersion" style="width: 100%;">
          <el-option v-for="g in guides" :key="g.version"
            :label="g.version + (g.scope ? `（${g.scope}）` : '')"
            :value="g.version" />
        </el-select>
      </el-form-item>
      <el-form-item label="班级">
        <el-select
          v-model="form.classId"
          filterable
          allow-create
          default-first-option
          clearable
          placeholder="选择或输入班级 ID"
          style="width: 100%;"
        >
          <el-option
            v-for="c in classOptions"
            :key="c"
            :label="(classes.find((item) => item.classId === c)?.name || c)"
            :value="c"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="知识点">
        <el-select v-model="form.pointIds" multiple filterable collapse-tags placeholder="可多选知识点" style="width: 100%;">
          <el-option v-for="p in points" :key="p.pointId" :label="p.name" :value="p.pointId" />
        </el-select>
      </el-form-item>
      <el-form-item label="正文内容">
        <el-input v-model="form.content" type="textarea" :rows="4" placeholder="填写材料正文；与附件至少提供一项，仅上传附件也可以保存" />
      </el-form-item>
      <el-form-item label="材料附件">
        <div v-if="form.fileId" class="attachment">
          <span class="file-name">当前附件：{{ attachmentName }}</span>
          <div class="file-actions">
            <el-button link type="primary" size="small" @click="previewAttachment">预览</el-button>
            <el-button link type="primary" size="small" @click="downloadAttachment">下载</el-button>
            <el-button link type="warning" size="small" @click="form.fileId = ''">移除</el-button>
          </div>
        </div>
        <el-upload
          v-model:file-list="fileList"
          action="#"
          :auto-upload="false"
          :limit="1"
          :accept="MATERIAL_ACCEPT"
          :on-change="onFileChange"
          :on-remove="onFileRemove"
          :on-exceed="onFileExceed"
        >
          <el-button>选择文件{{ hasAttachment ? '（替换附件）' : '' }}</el-button>
          <template #tip><div class="el-upload__tip">可选，支持 Word / PDF / 文本 / ZIP / 图片（.doc/.docx/.pdf/.txt/.md/.zip/.png/.jpg/.jpeg）；保存时上传并关联 fileId，选择新文件会替换原附件</div></template>
        </el-upload>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="onSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; }
.attachment { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 8px; }
.file-name { color: var(--muted); font-size: 13px; word-break: break-all; }
.file-meta { color: var(--faint); font-size: 12px; }
.file-id { margin-left: 6px; }
.file-actions { display: flex; align-items: center; gap: 4px; }
.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  white-space: nowrap;
  vertical-align: middle;
}
.row-action-dropdown {
  display: inline-flex;
  align-items: center;
}
.row-action-btn {
  margin: 0 !important;
  padding: 2px 0;
  height: auto;
  line-height: 1.4;
}
</style>
