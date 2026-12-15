<script setup>
import { ref, watch } from 'vue'
import { annotationApi } from '@/api'
import { normalizeGuideContent } from '@/utils/guide'
import GuideDiagramRulesPanel from '@/components/GuideDiagramRulesPanel.vue'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  taskId: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue'])

const loading = ref(false)
const error = ref('')
const info = ref({ version: '', scope: '' })
const content = ref(normalizeGuideContent(null))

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

watch(() => props.modelValue, (visible) => {
  if (visible) load()
})
watch(() => props.taskId, () => {
  if (props.modelValue) load()
})
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="`标注指南${info.version ? `（${info.version}）` : ''}`"
    width="min(820px, 94vw)"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" class="mb" />
    <template v-else>
      <p><b>适用范围：</b>{{ info.scope || '—' }}</p>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb"
        title="先看“说明”和“关系方向”再判断；指南未写清的，提交后可请仲裁员裁定。"
      />
      <el-tabs>
        <el-tab-pane label="完整指南" lazy>
          <div style="max-height: 420px; overflow: auto;">
            <GuideDocumentPreview :version="info.version" />
          </div>
        </el-tab-pane>
        <el-tab-pane :label="`非命题要素（${content.nonProps.length}）`">
          <el-table :data="content.nonProps" size="small" max-height="340">
            <el-table-column prop="code" label="代码" width="90" />
            <el-table-column prop="name" label="名称" width="130" />
            <el-table-column prop="group" label="分组" width="110" />
            <el-table-column prop="description" label="说明" min-width="300" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane :label="`命题要素（${content.props.length}）`">
          <el-table :data="content.props" size="small" max-height="340">
            <el-table-column prop="code" label="代码" width="90" />
            <el-table-column prop="name" label="名称" width="150" />
            <el-table-column prop="group" label="分组" width="110" />
            <el-table-column prop="description" label="说明" min-width="300" />
          </el-table>
        </el-tab-pane>
        <el-tab-pane :label="`关系（${content.relations.length}）`">
          <el-table :data="content.relations" size="small" max-height="340">
            <el-table-column prop="code" label="代码" width="70" />
            <el-table-column prop="name" label="名称" width="110" />
            <el-table-column prop="formal" label="形式" width="150" />
            <el-table-column label="方向 / 说明" min-width="320">
              <template #default="{ row }">{{ row.description }}（{{ row.arrow ? '箭头指向被作用命题' : '无箭头' }}）</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="图示规则">
          <div style="max-height: 360px; overflow: auto;">
            <GuideDiagramRulesPanel :rules="content.diagramRules" />
          </div>
        </el-tab-pane>
      </el-tabs>
    </template>
    <template #footer>
      <el-button type="primary" @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.mb { margin-bottom: 12px; }
</style>
