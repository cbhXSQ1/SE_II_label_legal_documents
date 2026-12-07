<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi, fileApi } from '@/api'

const loading = ref(false)
const versions = ref([])
const latest = ref('')

const importVisible = ref(false)
const form = reactive({ version: '', scope: '' })
const parsed = ref(null)
const parseAttempted = ref(false)
const fileId = ref('')
const fileName = ref('')
const editable = reactive({ nonProps: '', props: '', relations: '', diagramRules: '' })
const parsing = ref(false)
const saving = ref(false)

function resetEditable() {
  editable.nonProps = ''
  editable.props = ''
  editable.relations = ''
  editable.diagramRules = ''
}

async function load() {
  loading.value = true
  try {
    const r = await adminApi.guide()
    versions.value = r.versions || []
    latest.value = r.latest || ''
  } catch (e) { /* ignore */ } finally { loading.value = false }
}

function openImport() {
  Object.assign(form, { version: '', scope: '' })
  parsed.value = null
  parseAttempted.value = false
  fileId.value = ''
  fileName.value = ''
  resetEditable()
  importVisible.value = true
}

function uploadFile(options) {
  const formData = new FormData()
  formData.append('file', options.file)
  formData.append('type', 'docx')
  fileApi.upload(formData).then((r) => {
    fileId.value = r.fileId
    fileName.value = r.fileName
    parsed.value = null
    parseAttempted.value = false
    resetEditable()
    options.onSuccess(r)
  }).catch(() => options.onError(new Error('上传失败')))
}

function onExceed() {
  ElMessage.warning('一次只能上传一个指南文件，请先移除已上传文件')
}

function onRemove() {
  fileId.value = ''
  fileName.value = ''
  parsed.value = null
  parseAttempted.value = false
  resetEditable()
}

async function onParse() {
  if (!fileId.value) { ElMessage.warning('请先上传指南文件'); return }
  if (parsing.value) return
  parsing.value = true
  parseAttempted.value = true
  try {
    const r = await adminApi.parseGuide({ fileId: fileId.value })
    parsed.value = r.content || {}
    const c = r.content || {}
    editable.nonProps = (c.nonProps || []).join('\n')
    editable.props = (c.props || []).join('\n')
    editable.relations = (c.relations || []).join('\n')
    editable.diagramRules = (c.diagramRules || []).join('\n')
    if (!form.version) form.version = latest.value || 'v1.2'
  } catch (e) {
    // 解析失败时保留可手工填写/修改的编辑区，错误提示已由请求层统一处理
    parsed.value = null
    resetEditable()
  } finally {
    parsing.value = false
  }
}

async function onSave() {
  if (!form.version || !form.scope) { ElMessage.warning('请填写版本号和适用范围'); return }
  if (saving.value) return
  saving.value = true
  try {
    const content = {
      nonProps: editable.nonProps.split('\n').filter(Boolean),
      props: editable.props.split('\n').filter(Boolean),
      relations: editable.relations.split('\n').filter(Boolean),
      diagramRules: editable.diagramRules.split('\n').filter(Boolean)
    }
    await adminApi.importGuide({ fileId: fileId.value, version: form.version, scope: form.scope, content })
    ElMessage.success('指南版本已保存')
    importVisible.value = false
    load()
  } catch (e) { /* ignore */ } finally { saving.value = false }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head"><span class="title">标注指南</span><el-button type="primary" @click="openImport">导入指南</el-button></div>
    </template>
    <el-table :data="versions" empty-text="暂无指南版本">
      <el-table-column prop="version" label="版本号" width="100" />
      <el-table-column prop="scope" label="适用范围" min-width="160" />
      <el-table-column prop="operator" label="操作人" width="100" />
      <el-table-column prop="importedAt" label="导入时间" width="170" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">{{ row.status === 'ACTIVE' ? '可用' : row.status }}</template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="importVisible" title="导入指南" width="680px">
    <el-form label-width="100px">
      <el-form-item label="版本号"><el-input v-model="form.version" placeholder="如 v1.3" /></el-form-item>
      <el-form-item label="适用范围"><el-input v-model="form.scope" placeholder="如：全部任务 / 仅教学" /></el-form-item>
      <el-form-item label="指南文件">
        <el-upload :http-request="uploadFile" :limit="1" accept=".docx"
          :on-exceed="onExceed" :on-remove="onRemove">
          <el-button>{{ fileName || '选择指南文件' }}</el-button>
        </el-upload>
      </el-form-item>
      <el-form-item label=" ">
        <el-button type="primary" :loading="parsing" :disabled="!fileId" @click="onParse">解析指南文件</el-button>
      </el-form-item>
    </el-form>
    <template v-if="parsed || parseAttempted">
      <el-divider content-position="left">{{ parsed ? '读出的内容（可修改）' : '未能自动解析，可手工填写内容' }}</el-divider>
      <el-form label-width="100px">
        <el-form-item label="非命题要素"><el-input v-model="editable.nonProps" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="命题要素"><el-input v-model="editable.props" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="关系类型"><el-input v-model="editable.relations" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="图示规则"><el-input v-model="editable.diagramRules" type="textarea" :rows="2" /></el-form-item>
      </el-form>
    </template>
    <template #footer>
      <el-button :disabled="saving" @click="importVisible = false">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="parsing" @click="onSave">保存版本</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; } .head { display: flex; justify-content: space-between; align-items: center; }</style>
