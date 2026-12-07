<script setup>
import { ref, reactive, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teacherApi, guideApi, fileApi } from '@/api'
import {
  MATERIAL_ACCEPT,
  MATERIAL_EXTENSIONS,
  MATERIAL_UNSUPPORTED,
  validateUploadFile
} from '@/utils/uploadRules'

const TYPES = ['指南讲解', '标准样例', '讲义', '微课']
const loading = ref(false)
const list = ref([])
const dialogVisible = ref(false)
const form = reactive({ id: '', title: '', type: '指南讲解', guideVersion: '', pointIds: [], classId: '', content: '', publish: false })
const guides = ref([])
const points = ref([])
const classes = ref([])
const classOptions = ref([])
const fileList = ref([])
const selectedFile = ref(null)
const uploading = ref(false)

const hasFile = computed(() => !!selectedFile.value)

async function load() {
  loading.value = true
  try {
    const [materials, classList] = await Promise.all([
      teacherApi.materials(),
      teacherApi.classes().catch(() => [])
    ])
    list.value = materials.records || []
    classes.value = classList || []
    const ids = classes.value.map((c) => c.classId).filter(Boolean)
    classOptions.value = [...new Set([...ids, ...list.value.map((m) => m.classId).filter(Boolean)])]
  } catch (e) { /* ignore */ } finally { loading.value = false }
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
    guideVersion: guides.value[0]?.version || '',
    pointIds: [],
    classId: classOptions.value[0] || '',
    content: '',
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
    pointIds: row.pointIds || [],
    classId: row.classId || '',
    content: row.content || '',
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
  if (!selectedFile.value) return ''
  const formData = new FormData()
  formData.append('file', selectedFile.value)
  formData.append('type', 'MATERIAL')
  const uploaded = await fileApi.upload(formData)
  return uploaded.fileId
}

async function onSave() {
  const title = (form.title || '').trim()
  if (!title || !form.guideVersion) { ElMessage.warning('请填写标题并选择指南版本'); return }
  if (!form.classId) { ElMessage.warning('请选择班级（暂无班级列表时可手动输入班级 ID）'); return }
  const fileError = selectedFile.value
    ? validateUploadFile(selectedFile.value, MATERIAL_EXTENSIONS, MATERIAL_UNSUPPORTED)
    : ''
  if (fileError) { ElMessage.error(fileError); return }
  if (form.publish && !form.content.trim() && !hasFile.value) {
    ElMessage.warning('发布材料需要填写正文内容或上传文件'); return
  }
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
    await teacherApi.saveMaterial({ ...form, title, fileId })
    ElMessage.success('已保存')
    dialogVisible.value = false
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { uploading.value = false }
}

function className(classId) {
  return classes.value.find((item) => item.classId === classId)?.name || classId
}
function isPublished(row) {
  return row.status === '已发布' || row.status === 'PUBLISHED'
}
function statusText(row) {
  if (isPublished(row)) return '已发布'
  if (row.status === 'DRAFT' || row.status === '草稿') return '草稿'
  return row.status || '草稿'
}

async function onStatus(row, status) {
  await teacherApi.materialStatus({ id: row.materialId || row.id, status })
  ElMessage.success(status === '已下架' ? '已下架' : '已发布')
  load()
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head"><span class="title">学习材料</span><el-button type="primary" @click="openCreate">新建学习材料</el-button></div>
    </template>
    <el-table :data="list" empty-text="暂无学习材料">
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column prop="type" label="类型" width="100" />
      <el-table-column prop="guideVersion" label="指南版本" width="100" />
      <el-table-column label="班级" width="120">
        <template #default="{ row }">{{ className(row.classId) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">{{ statusText(row) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="180">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">修改</el-button>
          <el-button v-if="!isPublished(row)" link type="success" @click="onStatus(row, '已发布')">发布</el-button>
          <el-button v-if="isPublished(row)" link type="warning" @click="onStatus(row, '已下架')">下架</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="dialogVisible" :title="form.id ? '修改学习材料' : '新建学习材料'" width="560px">
    <el-form label-width="90px">
      <el-form-item label="标题"><el-input v-model="form.title" /></el-form-item>
      <el-form-item label="材料类型">
        <el-select v-model="form.type" style="width: 100%;">
          <el-option v-for="t in TYPES" :key="t" :label="t" :value="t" />
        </el-select>
      </el-form-item>
      <el-form-item label="指南版本">
        <el-select v-model="form.guideVersion" style="width: 100%;">
          <el-option v-for="g in guides" :key="g.version" :label="g.version" :value="g.version" />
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
        <el-input v-model="form.content" type="textarea" :rows="4" placeholder="填写材料正文（与上传文件至少提供一项）" />
      </el-form-item>
      <el-form-item label="材料文件">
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
          <el-button>选择文件</el-button>
          <template #tip><div class="el-upload__tip">可选，支持 Word / PDF / 文本 / ZIP / 图片（.doc/.docx/.pdf/.txt/.md/.zip/.png/.jpg/.jpeg/.svg）；保存时上传并关联 fileId</div></template>
        </el-upload>
      </el-form-item>
      <el-form-item label="发布"><el-switch v-model="form.publish" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="onSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; } .head { display: flex; justify-content: space-between; align-items: center; }</style>
