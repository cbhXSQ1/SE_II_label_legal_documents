<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { documentApi, fileApi } from '@/api'
import { fmtDateTimeSeconds } from '@/utils/format'
import {
  DOCUMENT_ACCEPT,
  DOCUMENT_EXTENSIONS,
  DOCUMENT_UNSUPPORTED,
  deriveDocumentTitleFromFileName,
  validateUploadFile
} from '@/utils/uploadRules'

const loading = ref(false)
const docs = ref([])
const keyword = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)

const uploadVisible = ref(false)
const uploadForm = reactive({ title: '', caseNo: '', type: '原始判决书' })
const uploadFileList = ref([])
const uploadFile = ref(null)
const uploading = ref(false)
const detailVisible = ref(false)
let lastAutoFilledTitle = ''
const detail = ref(null)
const removingId = ref('')

// 后端优先返回 filledByName；旧后端只给内部账号 ID 时不直接暴露给用户
const filledByText = computed(() => {
  const name = String(detail.value?.filledByName || '').trim()
  if (name) return name
  const raw = String(detail.value?.filledBy || '').trim()
  if (!raw) return ''
  if (/^[A-Za-z0-9_-]+$/.test(raw) && !/[\u4e00-\u9fa5]/.test(raw)) return ''
  return raw
})
const filledAtText = computed(() => fmtDateTimeSeconds(detail.value?.filledAt))

const caseEditVisible = ref(false)
const caseSaving = ref(false)
const caseForm = reactive({})
const caseErrors = reactive({})
const reasonEditVisible = ref(false)
const reasonSaving = ref(false)
const reasonForm = reactive({ text: '' })
const CASE_FIELDS = [
  { key: 'caseNo', label: '案号', required: true },
  { key: 'court', label: '法院', required: true },
  { key: 'level', label: '法院层级' },
  { key: 'trial', label: '审理程序' },
  { key: 'date', label: '裁判日期', required: true },
  { key: 'nature', label: '案件性质' },
  { key: 'cause', label: '案由', required: true },
  { key: 'resultType', label: '结果类型', required: true },
  { key: 'caseType', label: '案例类型' },
  { key: 'caseName', label: '案例名称' },
  { key: 'publishDate', label: '发布日期' },
  { key: 'storageNo', label: '入库编号' },
  { key: 'relatedLaws', label: '相关法条', textarea: true },
  { key: 'judgePoints', label: '裁判要点', textarea: true },
  { key: 'judgeGist', label: '裁判要旨', textarea: true }
]
for (const f of CASE_FIELDS) caseForm[f.key] = ''

async function load() {
  loading.value = true
  try {
    const r = await documentApi.list({
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value
    })
    docs.value = r.records || []
    total.value = r.total ?? docs.value.length
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}

function onSearch() {
  page.value = 1
  load()
}

function onResetSearch() {
  keyword.value = ''
  page.value = 1
  load()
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
    const payload = { fileId: uploaded.fileId, type: uploadForm.type }
    // 后端 DOC-01 以 fileId+type 为主，标题/案号仅在填写时作为兜底传入
    payload.title = title
    if (uploadForm.caseNo) payload.caseNo = uploadForm.caseNo
    const r = await documentApi.upload(payload)
    if (r.duplicated) {
      ElMessage.warning(`该文书已存在：${r.title || r.documentId}`)
    } else {
      ElMessage.success('文书已保存：' + (r.title || uploadForm.title || '未命名文书'))
    }
    uploadVisible.value = false
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { uploading.value = false }
}

async function openDetail(row) {
  detail.value = await documentApi.detail(row.id)
  detailVisible.value = true
}

// 统一为“删除”：未引用文书物理删除；已被任务引用的文书由后端归档并隐藏，保留历史
async function onRemoveDocument(row) {
  if (removingId.value) return
  try {
    await ElMessageBox.confirm(
      row.taskId
        ? `文书「${row.title}」已被任务引用，删除后将保留历史标注并从列表隐藏。确认继续？`
        : `确认删除文书「${row.title}」？删除后不可恢复。`,
      '删除文书',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  removingId.value = row.id
  try {
    await documentApi.remove(row.id, { reason: '任务管理者删除文书' })
    ElMessage.success('文书已删除')
    if (docs.value.length === 1 && page.value > 1) page.value -= 1
    load()
  } catch (e) { /* 拦截器已提示 */ } finally {
    removingId.value = ''
  }
}

function openCaseEdit() {
  const info = detail.value?.caseInfo || {}
  for (const f of CASE_FIELDS) {
    caseForm[f.key] = info[f.key] || ''
    caseErrors[f.key] = ''
  }
  caseEditVisible.value = true
}

async function onSaveCaseInfo() {
  if (!detail.value) return
  const errors = {}
  for (const f of CASE_FIELDS) {
    if (f.required && !String(caseForm[f.key] || '').trim()) {
      errors[f.key] = `${f.label}不能为空`
    }
  }
  for (const f of CASE_FIELDS) {
    caseErrors[f.key] = errors[f.key] || ''
  }
  if (Object.keys(errors).length) {
    ElMessage.warning(Object.values(errors).join('、'))
    return
  }
  caseSaving.value = true
  try {
    await documentApi.saveCaseInfo(detail.value.id, { caseInfo: { ...caseForm } })
    ElMessage.success('案件信息已保存')
    caseEditVisible.value = false
    detail.value = await documentApi.detail(detail.value.id)
  } catch (e) { /* 拦截器已提示 */ } finally { caseSaving.value = false }
}

function openReasonEdit() {
  if (!detail.value) return
  reasonForm.text = detail.value.reasonText || ''
  reasonEditVisible.value = true
}

async function onSaveReasonText() {
  if (!detail.value || reasonSaving.value) return
  if (!String(reasonForm.text || '').trim()) {
    ElMessage.warning('请填写裁判理由原文')
    return
  }
  reasonSaving.value = true
  try {
    await documentApi.updateReasonText(detail.value.id, { reasonText: reasonForm.text })
    ElMessage.success('裁判理由原文已保存')
    reasonEditVisible.value = false
    detail.value = await documentApi.detail(detail.value.id)
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { reasonSaving.value = false }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">文书列表</span>
        <el-button type="primary" @click="openUpload">上传文书</el-button>
      </div>
    </template>
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="按标题/案号搜索"
        clearable
        style="width: 260px;"
        @keyup.enter="onSearch"
        @clear="onSearch"
      />
      <el-button type="primary" @click="onSearch">查询</el-button>
      <el-button @click="onResetSearch">重置</el-button>
    </div>
    <div class="mobile-hint">表格较宽，左右滑动可查看完整内容与操作按钮</div>
    <el-table :data="docs" empty-text="暂无文书">
      <el-table-column prop="title" label="文书标题" min-width="260" />
      <el-table-column prop="caseNo" label="案号 / 名称" min-width="180" />
      <el-table-column prop="type" label="文书类型" width="120" />
      <el-table-column label="操作" width="170">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">查看</el-button>
          <el-button
            link
            type="danger"
            size="small"
            :loading="removingId === row.id"
            @click="onRemoveDocument(row)"
          >删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @current-change="load"
        @size-change="onSearch"
      />
    </div>
  </el-card>

  <el-dialog v-model="uploadVisible" title="上传文书" width="min(520px, 94vw)">
    <el-form label-width="90px">
      <el-form-item label="文书类型">
        <el-radio-group v-model="uploadForm.type">
          <el-radio-button value="原始判决书">原始判决书</el-radio-button>
          <el-radio-button value="指导性案例">指导性案例</el-radio-button>
          <el-radio-button value="参考案例">参考案例</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="文书标题" required><el-input v-model="uploadForm.title" placeholder="请填写文书标题（选文件后可自动带出文件名）" /></el-form-item>
      <el-form-item label="案号"><el-input v-model="uploadForm.caseNo" placeholder="如：(2023)苏0106民初18909号，可留空" /></el-form-item>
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
          <template #tip><div class="el-upload__tip">仅支持 Word / PDF / 纯文本（.doc/.docx/.pdf/.txt/.md/.csv）；文件上传后会解析裁判理由与案件信息</div></template>
        </el-upload>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="uploadVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="onUpload">保存文书</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="detailVisible" title="文书详情" width="min(760px, 94vw)">
    <template v-if="detail">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="标题" :span="2">{{ detail.title }}</el-descriptions-item>
        <el-descriptions-item label="案号">{{ detail.caseNo || '—' }}</el-descriptions-item>
        <el-descriptions-item label="类型">{{ detail.type }}</el-descriptions-item>
      </el-descriptions>

      <el-divider content-position="left">
        案件信息
        <el-button link type="primary" size="small" class="divider-btn" @click="openCaseEdit">
          {{ detail.caseInfo ? '编辑案件信息' : '补录案件信息' }}
        </el-button>
      </el-divider>
      <el-descriptions v-if="detail.caseInfo" :column="2" border>
        <el-descriptions-item
          v-for="f in CASE_FIELDS"
          :key="f.key"
          :label="f.label"
          :span="f.textarea ? 2 : 1"
        >
          <div :class="{ 'pre-text': f.textarea }">{{ detail.caseInfo[f.key] || '—' }}</div>
        </el-descriptions-item>
        <el-descriptions-item v-if="filledByText" label="填写人">{{ filledByText }}</el-descriptions-item>
        <el-descriptions-item v-if="filledAtText" label="填写时间">{{ filledAtText }}</el-descriptions-item>
      </el-descriptions>
      <el-empty v-else description="暂无案件信息，可点击“补录案件信息”添加" :image-size="60" />

      <el-divider content-position="left">
        裁判理由原文
        <el-button link type="primary" size="small" class="divider-btn" @click="openReasonEdit">编辑原文</el-button>
      </el-divider>
      <div class="reason-text">{{ detail.reasonText || '（空）' }}</div>
    </template>
    <template #footer>
      <el-button @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="reasonEditVisible" title="编辑裁判理由原文" width="min(780px, 94vw)" :close-on-click-modal="!reasonSaving">
    <div class="reason-edit-tip">
      自动提取可能因“判决如下 / 裁定如下”等标记或文件格式产生截断，可在此手动补全或修正；保存后标注、裁定和教学将统一使用修正后的原文。
    </div>
    <el-input
      v-model="reasonForm.text"
      type="textarea"
      :rows="16"
      maxlength="200000"
      show-word-limit
      resize="vertical"
      placeholder="请输入完整的裁判理由原文"
    />
    <template #footer>
      <el-button :disabled="reasonSaving" @click="reasonEditVisible = false">取消</el-button>
      <el-button type="primary" :loading="reasonSaving" @click="onSaveReasonText">保存原文</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="caseEditVisible" title="编辑案件信息" width="min(720px, 94vw)">
    <el-form label-width="100px">
      <el-form-item
        v-for="f in CASE_FIELDS"
        :key="f.key"
        :label="f.label"
        :required="f.required"
        :error="caseErrors[f.key]"
      >
        <el-input
          v-model="caseForm[f.key]"
          :type="f.textarea ? 'textarea' : 'text'"
          :rows="f.textarea ? 3 : undefined"
          :placeholder="f.label"
          @input="caseErrors[f.key] = ''"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="caseEditVisible = false">取消</el-button>
      <el-button type="primary" :loading="caseSaving" @click="onSaveCaseInfo">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: center; }
.title { font-weight: 600; }
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.mobile-hint { display: none; }
.reason-text { white-space: pre-wrap; line-height: 1.7; max-height: 280px; overflow: auto; }
.reason-edit-tip { margin: -2px 0 12px; padding: 10px 12px; border-radius: 8px; background: #f6f3ec; color: #7a7468; font-size: 12.5px; line-height: 1.65; }
.pre-text { white-space: pre-wrap; line-height: 1.6; }
.divider-btn { margin-left: 8px; }
@media (max-width: 600px) {
  .toolbar { flex-wrap: wrap; }
  .mobile-hint { display: block; margin-bottom: 8px; color: var(--faint); font-size: 12px; }
  .pager { justify-content: center; }
}
</style>
