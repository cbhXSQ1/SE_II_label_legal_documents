<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { taskApi, adjudicationApi } from '@/api'
import { fmtDateTime } from '@/utils/format'
import { TASK_STATUS } from '@/utils/dict'
import { actionableTasks, matchesDocument } from '@/utils/tasks'

const route = useRoute()
const router = useRouter()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const needsPicker = computed(() => !taskId.value && !documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)

const pickerTasks = ref([])
const loading = ref(false)
const confirming = ref(false)
const final = ref(null)
const taskInfo = ref(null)
const loadError = ref('')

const readOnly = computed(() => final.value?.status === 'CONFIRMED' || taskInfo.value?.status === 'CONFIRMED')

function invalid(message) {
  loadError.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  final.value = null
}

function goPicker() {
  router.push({ path: '/arbiter/final' })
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
  try {
    const task = await taskApi.detail(taskId.value)
    if (!task || task.id !== taskId.value || !matchesDocument(task, documentId.value)) {
      invalid('任务/文书不存在或缺少参数')
      return
    }
    taskInfo.value = task
    // 尚无最终版本是正常空状态，静默请求避免弹出误导性的红色错误提示。
    final.value = await adjudicationApi
      .final({ taskId: taskId.value, documentId: documentId.value }, { silent: true })
      .catch(() => null)
  } catch (e) {
    invalid('任务/文书不存在或缺少参数')
  } finally {
    loading.value = false
  }
}

async function onConfirm() {
  if (confirming.value || readOnly.value) return
  try {
    await ElMessageBox.confirm('确认最终版本后保持只读，是否继续？', '确认最终版本', { type: 'warning' })
  } catch (e) {
    return
  }
  confirming.value = true
  try {
    await adjudicationApi.finalConfirm({ taskId: taskId.value, documentId: documentId.value })
    ElMessage.success('已确认最终版本')
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    confirming.value = false
  }
}

onMounted(load)
watch([taskId, documentId], load)
</script>

<template>
  <el-card v-if="needsPicker" shadow="never" v-loading="loading">
    <template #header><span class="title">选择任务确认最终版本</span></template>
    <el-table :data="pickerTasks" empty-text="暂无可确认任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">{{ TASK_STATUS[row.status] || row.status }}</template>
      </el-table-column>
      <el-table-column label="操作" width="140">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="router.push({ path: '/arbiter/final', query: { taskId: row.id, documentId: row.documentId } })">查看最终版本</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法查看最终版本" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <el-card v-else shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">确认最终标注版本</span>
        <el-button type="success" :disabled="!final || readOnly || confirming" :loading="confirming" @click="onConfirm">
          {{ readOnly ? '已确认（只读）' : '确认最终版本' }}
        </el-button>
      </div>
    </template>
    <template v-if="final">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="任务">{{ taskInfo?.name || taskId }}</el-descriptions-item>
        <el-descriptions-item label="文书">{{ documentId }}</el-descriptions-item>
        <el-descriptions-item label="指南版本">{{ final.guideVersion }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ final.status === 'CONFIRMED' ? '已确认' : '待确认' }}</el-descriptions-item>
        <el-descriptions-item label="确认人">{{ final.confirmedBy || '—' }}</el-descriptions-item>
        <el-descriptions-item label="确认时间">{{ fmtDateTime(final.confirmedAt) || '—' }}</el-descriptions-item>
      </el-descriptions>
      <p class="hint">确认前请确保：所有冲突已裁定、图示审查已通过、统一切分版本已确认。</p>
    </template>
    <el-empty v-else description="该任务尚无最终版本（请先完成切分/结构化轮裁定与图示审查）" />
  </el-card>
</template>

<style scoped>
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; }
.hint { color: #909399; font-size: 12px; margin-top: 12px; }
</style>
