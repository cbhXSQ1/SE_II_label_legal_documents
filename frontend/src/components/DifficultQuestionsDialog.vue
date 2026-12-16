<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { collabApi } from '@/api'
import { fmtDateTime } from '@/utils/format'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  taskId: { type: String, default: '' },
  documents: { type: Array, default: () => [] },
  defaultDocumentId: { type: String, default: '' },
  defaultSourceText: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue'])

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value)
})
const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const loadError = ref('')
const formVisible = ref(false)
const editingId = ref('')
const form = reactive({
  documentId: '',
  start: null,
  end: null,
  sourceText: '',
  description: '',
  handlingMethod: ''
})

const docOptions = computed(() => {
  const list = (props.documents || []).map((item) => ({
    id: String(item?.id || item?.documentId || ''),
    title: String(item?.title || item?.name || item?.id || item?.documentId || '')
  })).filter((item) => item.id)
  if (list.length) return list
  return props.defaultDocumentId ? [{ id: props.defaultDocumentId, title: props.defaultDocumentId }] : []
})

function resetForm() {
  editingId.value = ''
  form.documentId = props.defaultDocumentId || docOptions.value[0]?.id || ''
  form.start = null
  form.end = null
  form.sourceText = props.defaultSourceText || ''
  form.description = ''
  form.handlingMethod = ''
}

function openCreate() {
  resetForm()
  formVisible.value = true
}

function openEdit(row) {
  editingId.value = row.questionId
  form.documentId = row.documentId || props.defaultDocumentId || ''
  form.start = row.start ?? null
  form.end = row.end ?? null
  form.sourceText = row.sourceText || ''
  form.description = row.description || ''
  form.handlingMethod = row.handlingMethod || ''
  formVisible.value = true
}

function cancelForm() {
  formVisible.value = false
  editingId.value = ''
}

async function load() {
  if (!props.taskId) {
    rows.value = []
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    const list = await collabApi.difficultQuestions({ taskId: props.taskId }, { silent: true })
    rows.value = Array.isArray(list) ? list : []
  } catch (e) {
    rows.value = []
    loadError.value = e?.message || '疑难问题加载失败'
  } finally {
    loading.value = false
  }
}

async function save() {
  if (saving.value) return
  if (!form.documentId) {
    ElMessage.warning('请选择对应文书')
    return
  }
  if (!String(form.sourceText || '').trim()) {
    ElMessage.warning('请填写原文段')
    return
  }
  if (!String(form.description || '').trim()) {
    ElMessage.warning('请填写问题描述')
    return
  }
  saving.value = true
  try {
    const payload = {
      taskId: props.taskId,
      documentId: form.documentId,
      start: Number.isFinite(Number(form.start)) ? Number(form.start) : null,
      end: Number.isFinite(Number(form.end)) ? Number(form.end) : null,
      sourceText: form.sourceText,
      description: form.description,
      handlingMethod: form.handlingMethod
    }
    if (editingId.value) {
      await collabApi.updateDifficultQuestion(editingId.value, payload)
      ElMessage.success('疑难问题已更新')
    } else {
      await collabApi.createDifficultQuestion(payload)
      ElMessage.success('疑难问题已保存')
    }
    formVisible.value = false
    editingId.value = ''
    await load()
  } catch (e) {
    // 拦截器提示
  } finally {
    saving.value = false
  }
}

async function removeRow(row) {
  try {
    await ElMessageBox.confirm('删除该疑难问题记录后不可恢复，是否继续？', '删除疑难问题', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await collabApi.deleteDifficultQuestion(row.questionId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    // 拦截器提示
  }
}

watch(() => [visible.value, props.taskId], ([open]) => {
  if (open) {
    formVisible.value = false
    editingId.value = ''
    load()
  }
}, { immediate: true })
</script>

<template>
  <el-dialog
    v-model="visible"
    title="疑难问题"
    width="min(760px, 94vw)"
    top="7vh"
    destroy-on-close
    class="difficult-dialog"
  >
    <div v-loading="loading" class="difficult-body">
      <div class="dialog-toolbar">
        <span class="toolbar-hint">手工填写对应文书、原文段、问题描述与处理方法（可选）</span>
        <el-button type="primary" size="small" @click="openCreate">新增疑难问题</el-button>
      </div>

      <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb" />

      <div v-if="formVisible" class="difficult-form">
        <div class="form-title">{{ editingId ? '编辑疑难问题' : '新增疑难问题' }}</div>
        <el-form label-width="92px" size="small">
          <el-form-item label="对应文书" required>
            <el-select v-model="form.documentId" style="width: 100%;" placeholder="请选择文书">
              <el-option v-for="doc in docOptions" :key="doc.id" :label="doc.title" :value="doc.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="原文段" required>
            <el-input v-model="form.sourceText" type="textarea" :rows="3" maxlength="10000" show-word-limit placeholder="填写或粘贴对应的原文片段" />
          </el-form-item>
          <el-form-item label="问题描述" required>
            <el-input v-model="form.description" type="textarea" :rows="3" maxlength="5000" show-word-limit placeholder="描述需要讨论或澄清的问题" />
          </el-form-item>
          <el-form-item label="处理方法">
            <el-input v-model="form.handlingMethod" type="textarea" :rows="2" maxlength="5000" show-word-limit placeholder="可选，后续可补充" />
          </el-form-item>
        </el-form>
        <div class="form-actions">
          <el-button size="small" @click="cancelForm">取消</el-button>
          <el-button type="primary" size="small" :loading="saving" @click="save">保存</el-button>
        </div>
      </div>

      <el-empty v-if="!loading && !rows.length" description="暂无疑难问题记录" :image-size="64" />
      <div v-for="row in rows" :key="row.questionId" class="difficult-card">
        <div class="card-head">
          <div class="card-doc">{{ row.documentTitle || row.documentId || '未关联文书' }}</div>
          <div class="card-actions">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="removeRow(row)">删除</el-button>
          </div>
        </div>
        <div class="card-quote">{{ row.sourceText || '（无原文段）' }}</div>
        <div class="card-field"><span class="label">问题描述：</span>{{ row.description || '—' }}</div>
        <div class="card-field"><span class="label">处理方法：</span>{{ row.handlingMethod || '—' }}</div>
        <div class="card-meta">
          记录人：{{ row.createdByName || row.createdBy || '—' }} · {{ fmtDateTime(row.createdAt) || '—' }}
          <template v-if="row.updatedAt"> · 更新于 {{ fmtDateTime(row.updatedAt) }}</template>
        </div>
      </div>
    </div>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.difficult-body { max-height: 68vh; overflow: auto; overscroll-behavior: contain; padding-right: 2px; }
.dialog-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.toolbar-hint { color: var(--faint); font-size: 12px; }
.mb { margin-bottom: 10px; }
.difficult-form { border: 1px solid var(--line); border-radius: 8px; padding: 12px 14px 4px; margin-bottom: 14px; background: #fdfbf7; }
.form-title { font-weight: 600; margin-bottom: 10px; }
.form-actions { display: flex; justify-content: flex-end; gap: 8px; padding: 4px 0 10px; }
.difficult-card { border: 1px solid var(--line); border-radius: 8px; padding: 12px 14px; margin-bottom: 10px; background: #fff; }
.card-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.card-doc { font-weight: 600; color: var(--ink); }
.card-actions { display: flex; align-items: center; gap: 2px; }
.card-quote { margin: 8px 0; padding: 8px 10px; border-left: 3px solid #c9a46b; background: #faf5ea; border-radius: 4px; font-size: 13px; line-height: 1.7; white-space: pre-wrap; word-break: break-word; }
.card-field { font-size: 13px; line-height: 1.7; color: var(--ink-2); white-space: pre-wrap; word-break: break-word; margin-top: 4px; }
.card-field .label { color: var(--faint); }
.card-meta { color: var(--faint); font-size: 12px; margin-top: 8px; }
@media (max-width: 640px) {
  .difficult-body { max-height: 74vh; }
}
</style>
