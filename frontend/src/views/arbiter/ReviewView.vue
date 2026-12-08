<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, annotationApi, adjudicationApi } from '@/api'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import { normalizeGuideContent } from '@/utils/guide'
import { actionableTasks, matchesDocument } from '@/utils/tasks'
import { TASK_STATUS } from '@/utils/dict'

const route = useRoute()
const router = useRouter()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const needsPicker = computed(() => !taskId.value && !documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)

const pickerTasks = ref([])
const loading = ref(false)
const relations = ref([])
const diagram = ref([])
const taskInfo = ref(null)
const guideContent = ref(normalizeGuideContent(null))
const loadError = ref('')
const errorVisible = ref(false)
const errors = ref('')
const submitting = ref(false)

// 优先使用后端返回的图示编号；兼容 mock 中的 id / diagramId 两种字段。
const diagramId = computed(() => {
  const first = diagram.value?.[0]
  if (!first) return ''
  return first.id || first.diagramId || ''
})
const readOnly = computed(() => taskInfo.value?.status === 'CONFIRMED')
const canReview = computed(() => !!diagramId.value && !readOnly.value && !loadError.value)

function invalid(message) {
  loadError.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  relations.value = []
  diagram.value = []
}

function goPicker() {
  router.push({ path: '/arbiter/review' })
}

async function load() {
  loadError.value = ''
  if (needsPicker.value) {
    loading.value = true
    try { pickerTasks.value = actionableTasks((await taskApi.myTasks()).tasks) } catch (e) { pickerTasks.value = [] } finally { loading.value = false }
    return
  }
  if (hasPartialParams.value) {
    invalid('任务/文书不存在或缺少参数')
    return
  }

  loading.value = true
  let task = null
  try {
    task = await taskApi.detail(taskId.value)
  } catch (e) {
    invalid('任务/文书不存在或缺少参数')
    loading.value = false
    return
  }
  if (!task || task.id !== taskId.value || !matchesDocument(task, documentId.value)) {
    invalid('任务/文书不存在或缺少参数')
    loading.value = false
    return
  }
  taskInfo.value = task
  const guideRes = await annotationApi
    .guide(taskId.value, { silentError: true })
    .catch(() => null)
  if (guideRes) guideContent.value = normalizeGuideContent(guideRes)
  try {
    const ann = await annotationApi.load(taskId.value, documentId.value)
    const content = ann?.content || {}
    relations.value = content.relations || []
    const typeMap = Object.fromEntries((content.segments || []).map((s) => [s.id, s.type || '']))
    // 兼容后端返回的图示缺少某些字段的情况，避免 ArgumentDiagram 渲染时报错。
    diagram.value = (content.diagram || []).filter(Boolean).map((item) => ({
      ...item,
      nodes: (item.nodes || []).map((node) => ({ ...node, type: node.type || typeMap[node.id] || '' })),
      relNodes: item.relNodes || [],
      edges: item.edges || []
    }))
  } catch (e) {
    invalid(e?.message ? `无法加载标注数据：${e.message}` : '无法加载标注数据，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function onPass() {
  if (submitting.value) return
  if (!canReview.value) {
    ElMessage.warning(diagramId.value ? '当前不可审查图示' : '暂无可审查的图示')
    return
  }
  submitting.value = true
  try {
    await adjudicationApi.diagramReview({
      taskId: taskId.value,
      documentId: documentId.value,
      diagramId: diagramId.value,
      passed: true,
      errors: []
    })
    ElMessage.success('已通过审查')
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

function openReturn() {
  if (!canReview.value) {
    ElMessage.warning(diagramId.value ? '当前不可审查图示' : '暂无可审查的图示')
    return
  }
  errors.value = ''
  errorVisible.value = true
}

async function onReturn() {
  if (submitting.value) return
  if (!canReview.value) {
    ElMessage.warning(diagramId.value ? '当前不可审查图示' : '暂无可审查的图示')
    return
  }
  submitting.value = true
  try {
    await adjudicationApi.diagramReview({
      taskId: taskId.value,
      documentId: documentId.value,
      diagramId: diagramId.value,
      passed: false,
      errors: [{ position: '', type: '', note: errors.value.trim() }]
    })
    errorVisible.value = false
    ElMessage.success('已退回修改')
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

onMounted(load)
watch([taskId, documentId], load)
</script>

<template>
  <el-card v-if="needsPicker" shadow="never" v-loading="loading">
    <template #header><span class="title">选择任务审查图示</span></template>
    <el-table :data="pickerTasks" empty-text="暂无可审查任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">{{ TASK_STATUS[row.status] || row.status }}</template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="router.push({ path: '/arbiter/review', query: { taskId: row.id, documentId: row.documentId } })">审查</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法打开图示审查" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="head">
          <span class="title">图示审查</span>
          <span>
            <el-button type="danger" :disabled="!canReview || submitting" @click="openReturn">退回修改</el-button>
            <el-button type="success" :disabled="!canReview || submitting" :loading="submitting" @click="onPass">通过</el-button>
          </span>
        </div>
      </template>
      <el-alert
        v-if="readOnly"
        type="info"
        :closable="false"
        show-icon
        title="任务已确认，当前为只读状态，不能继续审查图示"
        class="mb"
      />
      <el-alert
        v-else-if="!diagramId"
        type="warning"
        :closable="false"
        show-icon
        title="该文书尚未生成可审查的图示，通过/退回操作已禁用"
        class="mb"
      />
      <p class="hint">对照关系区检查命题节点、关系节点、箭头方向、符号与嵌套层级是否一致。</p>
    </el-card>

    <el-card shadow="never" class="mb">
      <template #header>
        <span class="title">论证图示<template v-if="diagramId">（{{ diagramId }}）</template></span>
      </template>
      <ArgumentDiagram :diagrams="diagram" :rules="guideContent.diagramRules" />
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">关系区（{{ relations.length }} 条）</span></template>
      <div v-for="r in relations" :key="r.id" class="rel"><span class="rid">{{ r.id }}</span><code>{{ r.formal }}</code></div>
      <el-empty v-if="relations.length === 0" description="暂无关系" />
    </el-card>

    <el-dialog v-model="errorVisible" title="退回修改" width="460px">
      <el-input v-model="errors" type="textarea" :rows="4" placeholder="填写错误位置与说明" />
      <template #footer>
        <el-button :disabled="submitting" @click="errorVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="onReturn">退回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 14px; }
.head { display: flex; justify-content: space-between; align-items: center; }
.hint { color: #909399; font-size: 12px; }
.rel { padding: 4px 0; border-bottom: 1px dashed #f0f0f0; }
.rid { font-weight: 700; color: #e6a23c; margin-right: 8px; }
</style>
