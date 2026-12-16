<script setup>
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { annotationApi } from '@/api'
import { normalizeGuideContent } from '@/utils/guide'
import GuideDiagramRulesPanel from '@/components/GuideDiagramRulesPanel.vue'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  taskId: { type: String, default: '' },
  confirmable: { type: Boolean, default: false },
  confirmed: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue', 'update:confirmed', 'confirm'])

const loading = ref(false)
const error = ref('')
const info = ref({ version: '', scope: '' })
const content = ref(normalizeGuideContent(null))
const readChecked = ref(false)
const confirming = ref(false)

async function load() {
  if (!props.taskId) {
    error.value = '缺少任务编号，无法读取指南'
    return
  }
  loading.value = true
  error.value = ''
  try {
    const data = await annotationApi.guide(props.taskId, { silent: true })
    info.value = { version: data?.version || '', scope: data?.scope || '' }
    content.value = normalizeGuideContent(data)
  } catch (e) {
    error.value = e?.message || '指南加载失败'
  } finally {
    loading.value = false
  }
}

function close() {
  emit('update:modelValue', false)
}

async function onConfirm() {
  if (confirming.value) return
  if (!readChecked.value) {
    ElMessage.warning('请先勾选“我已阅读并理解”')
    return
  }
  confirming.value = true
  try {
    await annotationApi.confirmGuide({ taskId: props.taskId, confirmed: true })
    emit('update:confirmed', true)
    emit('confirm')
    emit('update:modelValue', false)
  } catch (e) {
    // 拦截器已提示错误，保留弹窗供重试
  } finally {
    confirming.value = false
  }
}

watch(() => props.modelValue, (visible) => {
  if (visible) {
    readChecked.value = !!props.confirmed
    load()
  }
})
watch(() => props.taskId, () => {
  if (props.modelValue) load()
})
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="`标注指南${info.version ? `（${info.version}）` : ''}`"
    width="min(1360px, 96vw)"
    top="4vh"
    class="guide-dialog"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" class="mb" />
    <template v-else>
      <div class="guide-head-info">
        <span><b>适用范围：</b>{{ info.scope || '—' }}</span>
        <span v-if="confirmable">
          <b>阅读确认：</b>
          <el-tag size="small" :type="confirmed ? 'success' : 'warning'">{{ confirmed ? '已确认' : '未确认' }}</el-tag>
        </span>
      </div>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb"
        title="先看“说明”和“关系方向”再判断；指南未写清的，提交后可请仲裁员裁定。"
      />
      <el-tabs class="guide-tabs">
        <el-tab-pane label="完整指南" lazy>
          <div class="guide-scroll guide-doc-wrap">
            <GuideDocumentPreview :version="info.version" fill />
          </div>
        </el-tab-pane>
        <el-tab-pane :label="`非命题要素（${content.nonProps.length}）`">
          <div class="guide-table-wrap">
            <el-table :data="content.nonProps" size="small" height="100%">
              <el-table-column prop="code" label="代码" width="100" />
              <el-table-column prop="name" label="名称" width="140" />
              <el-table-column prop="group" label="分组" width="120" />
              <el-table-column prop="description" label="说明" min-width="420" />
            </el-table>
          </div>
        </el-tab-pane>
        <el-tab-pane :label="`命题要素（${content.props.length}）`">
          <div class="guide-table-wrap">
            <el-table :data="content.props" size="small" height="100%">
              <el-table-column prop="code" label="代码" width="100" />
              <el-table-column prop="name" label="名称" width="160" />
              <el-table-column prop="group" label="分组" width="120" />
              <el-table-column prop="description" label="说明" min-width="420" />
            </el-table>
          </div>
        </el-tab-pane>
        <el-tab-pane :label="`关系（${content.relations.length}）`">
          <div class="guide-table-wrap">
            <el-table :data="content.relations" size="small" height="100%">
              <el-table-column prop="code" label="代码" width="90" />
              <el-table-column prop="name" label="名称" width="120" />
              <el-table-column prop="formal" label="形式" width="170" />
              <el-table-column label="方向 / 说明" min-width="420">
                <template #default="{ row }">{{ row.description }}（{{ row.arrow ? '箭头指向被作用命题' : '无箭头' }}）</template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>
        <el-tab-pane label="图示规则">
          <div class="guide-scroll guide-rules-wrap">
            <GuideDiagramRulesPanel :rules="content.diagramRules" />
          </div>
        </el-tab-pane>
      </el-tabs>
    </template>
    <template #footer>
      <div v-if="confirmable" class="guide-confirm-footer">
        <el-checkbox v-model="readChecked" :disabled="confirmed">我已阅读并理解</el-checkbox>
        <div class="guide-footer-actions">
          <el-button :disabled="confirming" @click="close">取消</el-button>
          <el-button type="primary" :loading="confirming" :disabled="!readChecked || confirming" @click="onConfirm">确认理解</el-button>
        </div>
      </div>
      <el-button v-else type="primary" @click="close">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.mb { flex: none; margin-bottom: 12px; }
.guide-head-info {
  flex: none;
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 8px;
  font-size: 13px;
  color: var(--muted);
}
.guide-head-info b { color: var(--ink-2); }
.guide-tabs { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.guide-tabs :deep(.el-tabs__content) { flex: 1; min-height: 0; }
.guide-tabs :deep(.el-tab-pane) { height: 100%; min-height: 0; display: flex; flex-direction: column; }
.guide-scroll {
  flex: 1;
  min-height: 520px;
  height: calc(92vh - 210px);
  overflow: auto;
  overscroll-behavior: contain;
}
.guide-doc-wrap { overflow: hidden; display: flex; flex-direction: column; }
.guide-rules-wrap { padding-right: 4px; }
.guide-table-wrap {
  flex: 1;
  min-height: 420px;
  height: calc(92vh - 280px);
  min-width: 0;
}
.guide-confirm-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.guide-footer-actions { display: flex; align-items: center; gap: 8px; margin-left: auto; }
:global(.guide-dialog) {
  height: 92vh;
  max-height: 92vh;
  margin-bottom: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border-radius: 12px;
}
:global(.guide-dialog .el-dialog__header) {
  flex: none;
  padding: 14px 20px 10px;
  margin-right: 0;
  border-bottom: 1px solid var(--line);
}
:global(.guide-dialog .el-dialog__headerbtn) { top: 10px; }
:global(.guide-dialog .el-dialog__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 12px 20px;
}
:global(.guide-dialog .el-dialog__footer) {
  flex: none;
  padding: 10px 20px 14px;
  border-top: 1px solid var(--line);
}
@media (max-width: 900px) {
  .guide-scroll { min-height: 360px; height: calc(92vh - 230px); }
  .guide-table-wrap { min-height: 360px; height: calc(92vh - 300px); }
}
</style>
