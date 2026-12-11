<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { documentApi, fileApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import {
  DOCUMENT_ACCEPT,
  DOCUMENT_EXTENSIONS,
  DOCUMENT_UNSUPPORTED,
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

// 加载失败时保留旧列表并置页面内错误/警告，不把失败当“暂无文书”
function load() {
  return run(async ({ silent }) => {
    const result = await documentApi.list(undefined, { silent })
    return result.records || []
  })
}

function openUpload() {
  Object.assign(uploadForm, { title: '', caseNo: '', type: '原始判决书' })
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
}

function onFileRemove() {
  uploadFile.value = null
  uploadFileList.value = []
}

function onFileExceed() {
  ElMessage.warning('一次只能上传一份文书，请先移除已选文件')
}

async function onUpload() {
  if (!uploadFile.value) { ElMessage.warning('请选择文书文件'); return }
  const invalid = validateUploadFile(uploadFile.value, DOCUMENT_EXTENSIONS, DOCUMENT_UNSUPPORTED)
  if (invalid) { ElMessage.error(invalid); return }
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', uploadFile.value)
    formData.append('type', 'DOCUMENT')
    const uploaded = await fileApi.upload(formData)
    const payload = { fileId: uploaded.fileId, type: uploadForm.type }
    if (uploadForm.title) payload.title = uploadForm.title
    if (uploadForm.caseNo) payload.caseNo = uploadForm.caseNo
    await documentApi.upload(payload)
    ElMessage.success('文书已保存')
    uploadVisible.value = false
    // 刷新失败只提示页面内 warning，不覆盖“文书已保存”
    await load()
  } catch (e) { /* 拦截器已提示 */ } finally { uploading.value = false }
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
      title="本页只用于文书存档与引用"
      description="这里的文书供新建标注任务时引用，不会直接进入批注流程；任务分发、标注与裁定请到“任务管理”操作。"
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
      <el-table-column label="操作" width="170">
        <template #default>
          <!-- 后端尚未提供文书删除/作废接口：先禁用并说明，避免给出无效入口 -->
          <el-tooltip content="后端暂未提供文书删除/作废接口，暂不支持" placement="top">
            <span class="disabled-action"><el-button link type="danger" disabled>删除</el-button></span>
          </el-tooltip>
          <el-tooltip content="后端暂未提供文书删除/作废接口，暂不支持" placement="top">
            <span class="disabled-action"><el-button link type="warning" disabled>作废</el-button></span>
          </el-tooltip>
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
      <el-form-item label="文书标题"><el-input v-model="uploadForm.title" placeholder="可留空，保存后按文件自动填充" /></el-form-item>
      <el-form-item label="案号"><el-input v-model="uploadForm.caseNo" placeholder="可留空" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="uploadVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="onUpload">保存文书</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; } .head { display: flex; justify-content: space-between; align-items: center; } .file-name { margin-top: 6px; color: var(--muted); font-size: 13px; } .scope-tip { margin-bottom: 12px; } .disabled-action { margin-right: 8px; }</style>
