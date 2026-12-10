<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { teachingAdminApi, fileApi } from '@/api'
import { validateUploadFile } from '@/utils/uploadRules'

const XLSX_MIME = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'

const importing = ref(false)
const previewing = ref(false)
const fileId = ref('')
const preview = ref(null)
const result = ref(null)

function uploadFile(options) {
  const error = validateUploadFile(options.file, ['xlsx'], '仅支持 Excel（.xlsx）文件')
  if (error) {
    ElMessage.error(error)
    options.onError(new Error(error))
    return
  }
  const formData = new FormData()
  formData.append('file', options.file)
  formData.append('type', 'xlsx')
  fileApi.upload(formData).then((r) => {
    fileId.value = r.fileId
    preview.value = null
    result.value = null
    options.onSuccess(r)
  }).catch(() => options.onError(new Error('上传失败')))
}

function onExceed() {
  ElMessage.warning('一次只能上传一个名单文件，请先移除已上传文件')
}

function onRemove() {
  fileId.value = ''
  preview.value = null
  result.value = null
}

function base64ToBlob(base64) {
  const binary = atob(base64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  return new Blob([bytes], { type: XLSX_MIME })
}

function saveBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

async function downloadTemplate() {
  try {
    const response = await teachingAdminApi.template()
    if (response instanceof Blob) {
      saveBlob(response, '班级学生导入模板.xlsx')
    } else {
      saveBlob(base64ToBlob(response.contentBase64), response.fileName || '班级学生导入模板.xlsx')
    }
  } catch (e) { /* interceptor 已提示 */ }
}

async function onPreview() {
  if (!fileId.value) { ElMessage.warning('请先上传名单文件'); return }
  previewing.value = true
  try {
    preview.value = await teachingAdminApi.preview({ fileId: fileId.value })
    result.value = null
  } catch (e) {
    preview.value = null
  } finally {
    previewing.value = false
  }
}

async function onImport() {
  if (!fileId.value) { ElMessage.warning('请先上传名单文件'); return }
  if (!preview.value) { ElMessage.warning('请先预览并确认名单'); return }
  importing.value = true
  try {
    result.value = await teachingAdminApi.import({ fileId: fileId.value })
    ElMessage.success('导入完成')
  } catch (e) { /* interceptor 已提示 */ } finally { importing.value = false }
}

function reasonOf(row) {
  return row.reason || '可导入'
}
</script>

<template>
  <el-card shadow="never">
    <template #header><span class="title">导入班级和学生名单</span></template>
    <el-alert type="info" :closable="false" show-icon class="mb">
      <template #title>
        请先<a class="template-link" @click="downloadTemplate">下载模板</a>，填写班级编号、班级名称、学期、负责教师工号、学生学号、学生姓名后上传。
      </template>
    </el-alert>
    <el-upload drag :http-request="uploadFile" :limit="1" accept=".xlsx" class="mb"
      :on-exceed="onExceed" :on-remove="onRemove">
      <el-icon><UploadFilled /></el-icon>
      <div class="el-upload__text">将填好的 Excel 拖到此处，或<em>点击上传</em></div>
      <template #tip><div class="el-upload__tip">仅支持 .xlsx 格式，每行一名学生；同一班级可重复填写班级编号。</div></template>
    </el-upload>
    <div class="actions">
      <el-button link type="primary" @click="downloadTemplate">下载模板</el-button>
      <el-button :loading="previewing" :disabled="!fileId" @click="onPreview">预览</el-button>
      <el-button type="primary" :loading="importing" :disabled="!preview || !preview.studentCount" @click="onImport">开始导入</el-button>
    </div>

    <template v-if="preview">
      <el-divider content-position="left">预览结果</el-divider>
      <div class="summary">
        <el-tag type="info">班级 {{ preview.classCount }}</el-tag>
        <el-tag type="success">可导入学生 {{ preview.studentCount }}</el-tag>
        <el-tag :type="preview.failedRowCount ? 'danger' : 'info'">跳过行 {{ preview.failedRowCount }}</el-tag>
        <el-tag v-if="preview.duplicateStudentNos.length" type="warning">
          重复学号：{{ preview.duplicateStudentNos.join('、') }}
        </el-tag>
        <el-tag v-if="preview.unmatchedTeachers.length" type="warning">
          未匹配教师：{{ preview.unmatchedTeachers.join('、') }}
        </el-tag>
      </div>
      <el-alert v-if="preview.unmatchedTeacherRows && preview.unmatchedTeacherRows.length" type="warning"
        :closable="false" show-icon class="mb"
        :title="preview.unmatchedTeacherRows.map((item) => `第${item.row}行 ${item.reason}`).join('；')" />
      <el-table :data="preview.rows" empty-text="没有可预览的数据" max-height="420" class="mb">
        <el-table-column prop="row" label="行号" width="70" />
        <el-table-column prop="classNo" label="班级编号" width="120" />
        <el-table-column prop="className" label="班级名称" min-width="140" />
        <el-table-column prop="term" label="学期" width="130" />
        <el-table-column prop="teacherNo" label="教师工号" width="110" />
        <el-table-column prop="studentNo" label="学号" width="120" />
        <el-table-column prop="name" label="姓名" width="100" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.valid ? 'success' : 'danger'">{{ row.valid ? '可导入' : '跳过' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="原因" min-width="180">
          <template #default="{ row }">{{ row.valid ? '' : reasonOf(row) }}</template>
        </el-table-column>
      </el-table>
    </template>

    <template v-if="result">
      <el-divider content-position="left">导入结果</el-divider>
      <el-descriptions :column="3" border class="mb">
        <el-descriptions-item label="班级数">{{ result.classCount }}</el-descriptions-item>
        <el-descriptions-item label="学生数">{{ result.studentCount }}</el-descriptions-item>
        <el-descriptions-item label="跳过行">{{ result.missingRows.length + result.duplicateStudentNos.length }}</el-descriptions-item>
      </el-descriptions>
      <el-alert v-if="result.createdStudents && result.createdStudents.length" type="success" :closable="false" show-icon class="mb"
        title="新建学生账号的初始密码只在本次导入结果中展示一次，请及时转交学生" />
      <el-table v-if="result.createdStudents && result.createdStudents.length" :data="result.createdStudents" class="mb">
        <el-table-column prop="studentNo" label="学号" width="150" />
        <el-table-column prop="name" label="姓名" width="150" />
        <el-table-column prop="initialPassword" label="初始密码（仅显示一次）" />
      </el-table>
      <el-alert v-if="result.duplicateStudentNos.length" type="warning" :closable="false" show-icon class="mb"
        :title="`重复学号未导入：${result.duplicateStudentNos.join('、')}`" />
      <el-alert v-if="result.unmatchedTeachers.length" type="warning" :closable="false" show-icon class="mb"
        :title="`未匹配教师工号：${result.unmatchedTeachers.join('、')}`" />
      <el-table v-if="result.missingRows.length" :data="result.missingRows" empty-text="没有失败行">
        <el-table-column prop="row" label="行号" width="80" />
        <el-table-column prop="reason" label="失败原因" />
      </el-table>
    </template>
  </el-card>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 16px; }
.actions { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; }
.summary { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; }
.template-link { color: var(--el-color-primary); cursor: pointer; text-decoration: underline; }
</style>
