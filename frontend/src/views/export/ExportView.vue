<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { exportApi, fileApi } from '@/api'
import { describeLoadError } from '@/composables/useLoadState'
import { validateUploadFile } from '@/utils/uploadRules'

const router = useRouter()
const loading = ref(false)
const loadError = ref('')
const tasks = ref([])
const taskKeyword = ref('')
const page = ref(1)
const size = ref(10)
const filteredTasks = computed(() => {
  const q = taskKeyword.value.trim()
  if (!q) return tasks.value
  return tasks.value.filter((t) => String(t.name || '').includes(q) || String(t.guideVersion || '').includes(q))
})
const pagedTasks = computed(() => {
  const start = (page.value - 1) * size.value
  return filteredTasks.value.slice(start, start + size.value)
})

const exportVisible = ref(false)
const exportForm = reactive({ taskId: '', content: '标注数据', dataFormat: 'Excel', diagramFormat: 'PNG', fileName: '' })
const exporting = ref(false)

const importVisible = ref(false)
const importFileList = ref([])
const importFile = ref(null)
const importing = ref(false)
const importResult = ref(null)
const importError = ref('')

async function load() {
  loading.value = true
  try {
    const r = await exportApi.tasks()
    loadError.value = ''
    tasks.value = r.tasks || []
  } catch (e) {
    loadError.value = describeLoadError(e, '可导出任务加载失败，请重试')
  } finally { loading.value = false }
}

const importWarnings = computed(() => importResult.value?.preview?.warnings || [])
// 实际创建的任务名默认带“（导入）”后缀；后端返回 taskName 时优先使用，Mock/旧后端本地兜底。
const importTaskName = computed(() => {
  const r = importResult.value
  if (!r) return '—'
  if (r.taskName) return r.taskName
  const source = r.preview?.taskName
  if (!source) return '—'
  return String(source).endsWith('（导入）') ? source : `${source}（导入）`
})
// 后端按“不是 ZIP / 缺 manifest / manifest 格式错误 / 不是本系统导出包”分级返回原因，
// 这里补一句可操作提示，帮助用户判断该换文件还是换工具。
const importErrorHint = computed(() => {
  const message = String(importError.value || '')
  if (!message) return ''
  if (message.includes('仅支持 ZIP')) return '请上传本系统导出的 .zip 文件，不要上传 Excel、JSON 或已解压的目录。'
  if (message.includes('缺少 manifest.json')) return '该 ZIP 内没有 manifest.json，可能不是导出包或已被改动。'
  if (message.includes('manifest.json 格式错误')) return 'manifest.json 无法解析，可能文件损坏，请重新导出后再试。'
  if (message.includes('不是本系统的导出包')) return '该 ZIP 来自其他系统或不是本系统的导出格式，请使用本系统导出的 ZIP。'
  if (message.includes('已经导入过')) return '同一导出包只能导入一次，如需再次导入请重新导出。'
  return ''
})
const importFailedRows = computed(() => {
  const r = importResult.value
  const rows = r?.failedRows || r?.preview?.failedRows || []
  return rows.map((item) => (typeof item === 'string'
    ? { row: '', reason: item }
    : { row: item.row ?? '', reason: item.reason || item.message || '' }))
})

function pad2(value) {
  return String(value).padStart(2, '0')
}

function timestampText(date = new Date()) {
  return `${date.getFullYear()}${pad2(date.getMonth() + 1)}${pad2(date.getDate())}_${pad2(date.getHours())}${pad2(date.getMinutes())}${pad2(date.getSeconds())}`
}

// 默认文件名带时间戳，避免同名导出被后端判为“文件名已经存在”
function defaultExportName(task) {
  const base = String(task?.name || task?.id || '标注导出')
    .replace(/[\\/:*?"<>|\s]+/g, '_')
    .slice(0, 60)
  return `${base}_${timestampText()}.zip`
}

function validateExportForm() {
  if (!exportForm.taskId) return '请选择要导出的任务'
  if (!['标注数据', '论证图示', '两者'].includes(exportForm.content)) return '请选择导出内容'
  if (exportForm.content !== '论证图示' && !['Excel', 'JSON', '两者'].includes(exportForm.dataFormat)) {
    return '请选择数据格式'
  }
  if (exportForm.content !== '标注数据' && !['PNG', 'JPG', 'SVG'].includes(exportForm.diagramFormat)) {
    return '请选择图示格式'
  }
  if (!exportForm.fileName.trim()) return '请填写文件名'
  return ''
}

function onSearchTasks() {
  page.value = 1
}

function onResetSearch() {
  taskKeyword.value = ''
  page.value = 1
}

function openExport(t) {
  Object.assign(exportForm, {
    taskId: t.id,
    content: '标注数据',
    dataFormat: 'Excel',
    diagramFormat: 'PNG',
    fileName: defaultExportName(t)
  })
  exportVisible.value = true
}

function downloadFile(url, fileName) {
  if (!url) return
  const link = document.createElement('a')
  link.href = url
  link.download = fileName || ''
  document.body.appendChild(link)
  link.click()
  link.remove()
}

function fileIdFromDownloadUrl(url) {
  const match = String(url || '').match(/\/app\/file\/([^/?#]+)/)
  return match ? decodeURIComponent(match[1]) : ''
}

// /app/file 已要求登录并做归属校验，不能再直接用 <a href> 匿名跳转；
// 这里改用带 Authorization 的 blob 下载。
async function downloadExport(url, fileName) {
  const fileId = fileIdFromDownloadUrl(url)
  if (!fileId) {
    downloadFile(url, fileName)
    return
  }
  const blob = await fileApi.download(fileId)
  const objectUrl = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = objectUrl
  link.download = fileName || ''
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(objectUrl), 2000)
}

async function onCreate() {
  const invalid = validateExportForm()
  if (invalid) { ElMessage.warning(invalid); return }
  exporting.value = true
  try {
    const fileName = exportForm.fileName.trim()
    const r = await exportApi.create({ ...exportForm, fileName, requestId: 'req-' + Date.now() })
    const savedName = r.fileName || fileName
    ElMessage.success('导出成功：' + savedName)
    await downloadExport(r.downloadUrl, savedName)
    exportVisible.value = false
  } catch (e) { /* 拦截器已提示 */ } finally { exporting.value = false }
}

function resetImport() {
  importFileList.value = []
  importFile.value = null
  importResult.value = null
  importError.value = ''
}

function openImport() {
  resetImport()
  importVisible.value = true
}

function onImportFileChange(file, files) {
  const raw = file.raw || null
  const error = validateUploadFile(raw, ['zip'], '仅支持 ZIP（.zip）文件')
  importError.value = ''
  if (error) {
    importError.value = error
    importFile.value = null
    importFileList.value = []
    return
  }
  importFile.value = raw
  importFileList.value = files.slice(-1)
}

function onImportFileRemove() {
  importFile.value = null
  importFileList.value = []
  importError.value = ''
}

function onImportFileExceed() {
  ElMessage.warning('一次只能导入一个 ZIP 文件，请先移除已选文件')
}

function failureText(e) {
  return e?.response?.data?.message || e?.message || '导入失败，请检查文件内容'
}

// 功能层 EXP-03 在解析通过后直接生成任务草稿，没有单独的“预览/确认”接口，
// 因此这里先让用户确认，再调用导入接口，把返回的 preview 作为预览结果展示。
async function onImport() {
  if (!importFile.value) { ElMessage.warning('请选择要再导入的 ZIP 文件'); return }
  try {
    await ElMessageBox.confirm(
      '将解析 ZIP 文件，校验通过后直接创建新的任务草稿（失败时不会部分导入）。确认继续？',
      'ZIP 再导入',
      { type: 'warning', confirmButtonText: '确认导入', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  importing.value = true
  importError.value = ''
  try {
    const formData = new FormData()
    formData.append('file', importFile.value)
    formData.append('type', 'EXPORT_IMPORT')
    // 失败信息用弹窗内联提示展示，避免同时再弹出全局 toast（D14）
    const uploaded = await fileApi.upload(formData, { silent: true })
    importResult.value = await exportApi.import({ fileId: uploaded.fileId }, { silent: true })
    ElMessage.success('导入完成，已生成任务草稿')
    load()
  } catch (e) {
    importError.value = failureText(e)
  } finally {
    importing.value = false
  }
}

function toTaskList() {
  importVisible.value = false
  router.push({ path: '/task/list' })
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">导出（仅显示已确认最终版本的任务）</span>
        <el-button @click="openImport">ZIP 再导入</el-button>
      </div>
    </template>
    <div class="toolbar">
      <el-input
        v-model="taskKeyword"
        placeholder="按任务名称/指南版本搜索"
        clearable
        style="width: 260px;"
        @keyup.enter="onSearchTasks"
        @clear="onResetSearch"
      />
      <el-button type="primary" @click="onSearchTasks">查询</el-button>
      <el-button @click="onResetSearch">重置</el-button>
    </div>
    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb">
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <el-table v-if="!loadError" :data="pagedTasks" empty-text="没有可导出的任务（需先确认最终版本）">
      <el-table-column label="任务 / 指南" min-width="200">
        <template #default="{ row }">
          <div class="primary">{{ row.name }}</div>
          <div class="sub">指南 {{ row.guideVersion || '—' }} · 标注员 {{ row.annotatorCount }} 人</div>
        </template>
      </el-table-column>
      <el-table-column prop="confirmedAt" label="确认时间" width="150" />
      <el-table-column label="文书 / 数据量" min-width="240">
        <template #default="{ row }">
          <div class="primary">{{ row.documentCount || 0 }} 份文书</div>
          <div class="sub" :title="row.documentTitles || ''">{{ row.documentTitles || '—' }}</div>
          <div class="sub">切分 {{ row.cutCount || 0 }} · 要素 {{ row.elementCount || 0 }} · 关系 {{ row.relationCount || 0 }} · 提交 {{ row.submissionCount || 0 }}</div>
        </template>
      </el-table-column>
      <el-table-column label="导出状态" width="150">
        <template #default="{ row }">
          <el-tag :type="row.exported ? 'success' : 'info'" size="small">{{ row.exported ? '已导出' : '未导出' }}</el-tag>
          <div v-if="row.lastExportedAt" class="sub">最近 {{ row.lastExportedAt }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openExport(row)">导出</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="!loadError" class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="filteredTasks.length"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @size-change="onSearchTasks"
      />
    </div>
  </el-card>

  <el-dialog v-model="exportVisible" title="导出标注数据与图示" width="520px">
    <el-form label-width="100px">
      <el-form-item label="导出内容">
        <el-radio-group v-model="exportForm.content">
          <el-radio value="标注数据">标注数据</el-radio>
          <el-radio value="论证图示">论证图示</el-radio>
          <el-radio value="两者">两者</el-radio>
        </el-radio-group>
        <div class="form-tip">标注数据导出切割/要素/关系等内容；论证图示导出图示结构与图片；两者同时导出</div>
      </el-form-item>
      <el-form-item v-if="exportForm.content !== '论证图示'" label="数据格式">
        <el-radio-group v-model="exportForm.dataFormat">
          <el-radio value="Excel">Excel</el-radio>
          <el-radio value="JSON">JSON</el-radio>
          <el-radio value="两者">两者</el-radio>
        </el-radio-group>
        <div class="form-tip">Excel 生成 annotations.xlsx/tsv；JSON 生成 annotations.json；两者都生成</div>
      </el-form-item>
      <el-form-item v-if="exportForm.content !== '标注数据'" label="图示格式">
        <el-radio-group v-model="exportForm.diagramFormat">
          <el-radio value="PNG">PNG</el-radio>
          <el-radio value="JPG">JPG</el-radio>
          <el-radio value="SVG">SVG</el-radio>
        </el-radio-group>
        <div class="form-tip">导出的图示固定包含 JSON 结构，并按所选格式生成 PNG/JPG/SVG 图片</div>
      </el-form-item>
      <el-form-item label="文件名">
        <el-input v-model="exportForm.fileName" placeholder="例如：任务1_标注导出_20261210_153000" />
        <div class="form-tip">已默认带时间戳避免重名；导出包会自动补全 .zip 后缀，重名时后端会提示“文件名已经存在”</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="exportVisible = false">取消</el-button>
      <el-button type="primary" :loading="exporting" @click="onCreate">导出</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="importVisible" title="ZIP 再导入" width="640px" @closed="resetImport">
    <template v-if="!importResult">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="上传此前导出的 ZIP 文件，系统会解析并校验后生成新的任务草稿；校验失败时不会做部分导入。同一导出包只能导入一次。"
        class="mb"
      />
      <el-upload
        v-model:file-list="importFileList"
        drag
        action="#"
        accept=".zip,application/zip"
        :auto-upload="false"
        :limit="1"
        :on-change="onImportFileChange"
        :on-remove="onImportFileRemove"
        :on-exceed="onImportFileExceed"
      >
        <el-icon><UploadFilled /></el-icon>
        <div class="el-upload__text">将 ZIP 文件拖到此处，或<em>点击上传</em></div>
        <template #tip><div class="el-upload__tip">仅支持 .zip 导出文件</div></template>
      </el-upload>
      <el-alert v-if="importError" type="error" :closable="false" show-icon :title="importError" class="mt">
        <div v-if="importErrorHint">{{ importErrorHint }}</div>
      </el-alert>
    </template>

    <template v-else>
      <el-alert
        :type="importWarnings.length ? 'warning' : 'success'"
        :closable="false"
        show-icon
        :title="importWarnings.length ? '导入完成，已生成任务草稿（请查看警告）' : '导入完成，已生成任务草稿'"
        class="mb"
      />
      <el-descriptions :column="2" border>
        <el-descriptions-item label="任务名称" :span="2">{{ importTaskName }}</el-descriptions-item>
        <el-descriptions-item v-if="importResult.preview?.taskName && importResult.preview.taskName !== importTaskName" label="源任务名称" :span="2">
          {{ importResult.preview.taskName }}
        </el-descriptions-item>
        <el-descriptions-item label="指南版本校验">
          <el-tag :type="importResult.preview?.guideVersionMatch ? 'success' : 'warning'" size="small">
            {{ importResult.preview?.guideVersionMatch ? '通过' : '不一致' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="导出指南版本">{{ importResult.preview?.guideVersion || '—' }}</el-descriptions-item>
        <el-descriptions-item label="当前指南版本">{{ importResult.preview?.currentGuideVersion || '—' }}</el-descriptions-item>
        <el-descriptions-item label="文书" :span="2">
          {{ importResult.preview?.documentTitle || '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="文书数">{{ importResult.preview?.documentCount ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="提交数">{{ importResult.preview?.submissionCount ?? '—' }}</el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-if="importResult.preview && !importResult.preview.guideVersionMatch"
        type="warning"
        :closable="false"
        show-icon
        title="导出文件的指南版本与当前版本不一致，请核对后再修改/发布任务"
        class="mt"
      />
      <el-alert v-if="importWarnings.length" type="warning" :closable="false" show-icon class="mt">
        <div v-for="(warning, i) in importWarnings" :key="i">{{ warning }}</div>
      </el-alert>
      <el-alert v-if="importResult.preview?.errors?.length" type="error" :closable="false" show-icon class="mt">
        <div v-for="(err, i) in importResult.preview.errors" :key="i">{{ err }}</div>
      </el-alert>
      <el-table v-if="importFailedRows.length" :data="importFailedRows" class="mt" empty-text="没有失败行">
        <el-table-column prop="row" label="行号" width="90" />
        <el-table-column prop="reason" label="失败原因" />
      </el-table>
      <el-alert v-if="importResult.errors?.length" type="error" :closable="false" show-icon class="mt">
        <div v-for="(err, i) in importResult.errors" :key="i">{{ typeof err === 'string' ? err : (err.reason || err.message || '导入失败') }}</div>
      </el-alert>
      <div class="import-guide">可前往任务列表修改任务信息后再发布，或继续导入其他文件。</div>
    </template>

    <template #footer>
      <template v-if="!importResult">
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="onImport">解析并导入</el-button>
      </template>
      <template v-else>
        <el-button @click="resetImport">继续导入</el-button>
        <el-button @click="importVisible = false">关闭</el-button>
        <el-button type="primary" @click="toTaskList">前往任务列表</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: center; }
.title { font-weight: 600; }
.primary { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.mb { margin-bottom: 16px; }
.mt { margin-top: 16px; }
.form-tip { color: var(--faint); font-size: 12px; line-height: 18px; }
.import-guide { margin-top: 12px; color: var(--faint); font-size: 13px; }
</style>
