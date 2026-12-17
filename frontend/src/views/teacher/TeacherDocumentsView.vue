<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { documentApi, fileApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import {
  DOCUMENT_ACCEPT,
  DOCUMENT_EXTENSIONS,
  DOCUMENT_UNSUPPORTED,
  deriveDocumentTitleFromFileName,
  validateUploadFile
} from '@/utils/uploadRules'

const {
  loading,
  data: docs,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState([])
const uploadVisible = ref(false)
const uploadForm = reactive({ title: '', caseNo: '', type: '原始判决书' })
const uploadFileList = ref([])
const uploadFile = ref(null)
const uploading = ref(false)
const removingId = ref('')
let lastAutoFilledTitle = ''

// 加载失败时保留旧列表并置页面内错误/警告，不把失败当“暂无文书”
function load() {
  return run(async ({ silent }) => {
    const result = await documentApi.list(undefined, { silent })
    return result.records || []
  })
}

function openUpload() {
  Object.assign(uploadForm, { title: '', caseNo: '', type: '原始判决书' })
  lastAutoFilledTitle = ''
  uploadFileList.value = []
  uploadFile.value = null
  uploadVisible.value = true
}

function onFileChange(file, files) {
  const raw = file.raw || null
  const error = validateUploadFile(raw, DOCUMENT_EXTENSIONS, DOCUMENT_UNSUPPORTED)
  if (error) {
    ElMessage.error(error)
    uploadFile.value = null
    uploadFileList.value = []
    return
  }
  uploadFile.value = raw
  uploadFileList.value = files.slice(-1)
  const currentTitle = (uploadForm.title || '').trim()
  const derived = deriveDocumentTitleFromFileName(raw?.name)
  if (derived && (!currentTitle || currentTitle === lastAutoFilledTitle)) {
    uploadForm.title = derived
    lastAutoFilledTitle = derived
  }
}

function onFileRemove() {
  uploadFile.value = null
  uploadFileList.value = []
  if ((uploadForm.title || '').trim() === lastAutoFilledTitle) {
    uploadForm.title = ''
  }
  lastAutoFilledTitle = ''
}

function onFileExceed() {
  ElMessage.warning('一次只能上传一份文书，请先移除已选文件')
}

async function onUpload() {
  if (!uploadFile.value) { ElMessage.warning('请选择文书文件'); return }
  const invalid = validateUploadFile(uploadFile.value, DOCUMENT_EXTENSIONS, DOCUMENT_UNSUPPORTED)
  if (invalid) { ElMessage.error(invalid); return }
  const title = (uploadForm.title || '').trim()
  if (!title) { ElMessage.warning('请填写文书标题'); return }
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', uploadFile.value)
    formData.append('type', 'DOCUMENT')
    const uploaded = await fileApi.upload(formData)
    const payload = { fileId: uploaded.fileId, type: uploadForm.type, title }
    if (uploadForm.caseNo && uploadForm.caseNo.trim()) payload.caseNo = uploadForm.caseNo.trim()
    await documentApi.upload(payload)
    ElMessage.success('文书已保存')
    uploadVisible.value = false
    // 刷新失败只提示页面内 warning，不覆盖“文书已保存”
    await load()
  } catch (e) { /* 拦截器已提示 */ } finally { uploading.value = false }
}
async function onRemoveDocument(row) {
  if (removingId.value) return
  try {
    await ElMessageBox.confirm(
      row.taskId
        ? `文书「${row.title}」已被引用，删除后将保留历史记录并从列表隐藏。确认继续？`
        : `确认删除文书「${row.title}」？删除后不可恢复。`,
      '删除文书',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  removingId.value = row.id
  try {
    await documentApi.remove(row.id, { reason: '教师删除文书' })
    ElMessage.success('文书已删除')
    await load()
  } catch (e) { /* 拦截器已提示 */ } finally {
    removingId.value = ''
  }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head"><span class="title">教学系统文书</span><el-button type="primary" @click="openUpload">上传文书</el-button></div>
    </template>
    <el-alert
      class="scope-tip"
      type="info"
      :closable="false"
      show-icon
      title="本页只用于文书存档与教学题目引用"
      description="这里的文书供新建教学题目与练习时引用，不会直接进入学生练习列表；出题与发布练习请到“练习题目”操作。"
    />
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
    <el-table v-if="!loadError" :data="docs" empty-text="暂无文书">
      <el-table-column prop="title" label="文书标题" min-width="220" />
      <el-table-column prop="caseNo" label="案号 / 名称" min-width="160" />
      <el-table-column prop="type" label="文书类型" width="120" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button link type="danger" :loading="removingId === row.id" @click="onRemoveDocument(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="uploadVisible" title="上传文书" width="520px">
    <el-form label-width="90px">
      <el-form-item label="文书类型">
        <el-radio-group v-model="uploadForm.type">
          <el-radio-button value="原始判决书">原始判决书</el-radio-button>
          <el-radio-button value="指导性案例">指导性案例</el-radio-button>
          <el-radio-button value="参考案例">参考案例</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="文书文件">
        <el-upload
          v-model:file-list="uploadFileList"
          drag
          action="#"
          :auto-upload="false"
          :limit="1"
          :accept="DOCUMENT_ACCEPT"
          :on-change="onFileChange"
          :on-remove="onFileRemove"
          :on-exceed="onFileExceed"
          style="width: 100%;"
        >
          <el-icon><UploadFilled /></el-icon>
          <div class="el-upload__text">将文书文件拖到此处，或<em>点击上传</em></div>
          <template #tip><div class="el-upload__tip">仅支持 Word / PDF / 纯文本（.doc/.docx/.pdf/.txt/.md/.csv）；选择后先上传取得 fileId，再保存文书</div></template>
        </el-upload>
        <div v-if="uploadFile" class="file-name">已选择：{{ uploadFile.name }}</div>
      </el-form-item>
      <el-form-item label="文书标题" required><el-input v-model="uploadForm.title" placeholder="请填写文书标题（选文件后可自动带出文件名）" /></el-form-item>
      <el-form-item label="案号"><el-input v-model="uploadForm.caseNo" placeholder="可留空" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="uploadVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="onUpload">保存文书</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; } .head { display: flex; justify-content: space-between; align-items: center; } .file-name { margin-top: 6px; color: var(--muted); font-size: 13px; } .scope-tip { margin-bottom: 12px; } .disabled-action { margin-right: 8px; }</style>
