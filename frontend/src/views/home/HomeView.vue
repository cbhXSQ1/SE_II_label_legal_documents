<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import { taskApi } from '@/api'
import { navFor } from '@/utils/nav'
import { TASK_STATUS, TASK_STATUS_TAG } from '@/utils/dict'
import { normalizeWorkflow } from '@/utils/workflow'

const auth = useAuthStore()
const router = useRouter()

const isTaskRole = ['ANNOTATOR', 'ARBITER', 'TASK_MANAGER'].includes(auth.identity)
const tasks = ref([])
const loading = ref(false)
const quickLinks = computed(() => navFor(auth.identity).filter((n) => n.path !== '/'))

// —— 截止时间 ——
function parseTime(value) {
  if (value == null || value === '') return null
  if (typeof value === 'number') return Number.isFinite(value) ? value : null
  const text = String(value).trim()
  if (!text) return null
  const parsed = new Date(text.replace(' ', 'T'))
  if (!Number.isNaN(parsed.getTime())) return parsed.getTime()
  const fallback = new Date(text)
  return Number.isNaN(fallback.getTime()) ? null : fallback.getTime()
}
function deadlineOf(row) {
  return row?.deadline || row?.due || ''
}
function isOverdue(row) {
  const at = parseTime(deadlineOf(row))
  return at != null && Date.now() > at
}
function remainingText(row) {
  const at = parseTime(deadlineOf(row))
  if (at == null) return '未设置截止时间'
  const diff = at - Date.now()
  const totalMinutes = Math.max(0, Math.floor(Math.abs(diff) / 60000))
  const days = Math.floor(totalMinutes / 1440)
  const hours = Math.floor((totalMinutes % 1440) / 60)
  const minutes = totalMinutes % 60
  const span = days > 0 ? `${days} 天 ${hours} 小时` : (hours > 0 ? `${hours} 小时 ${minutes} 分` : `${minutes} 分`)
  return diff >= 0 ? `剩余 ${span}` : `已逾期 ${span}`
}

// —— 轮次 / 我的提交状态 ——
function workflowOf(row) {
  return normalizeWorkflow(row?.workflow)
}
// DIRECT_STRUCTURED 任务没有切分轮，CUTTING_CONFIRMED 不能显示成“切分已确认”
function statusText(row) {
  const status = row?.status
  const wf = workflowOf(row)
  if (!wf.cuttingRequired && (status === 'CUTTING_CONFIRMED' || status === 'CUTTING_PENDING')) {
    return '结构化标注中'
  }
  return TASK_STATUS[status] || status || '—'
}
function statusTag(row) {
  const status = row?.status
  const wf = workflowOf(row)
  if (!wf.cuttingRequired && (status === 'CUTTING_CONFIRMED' || status === 'CUTTING_PENDING')) {
    return 'warning'
  }
  return TASK_STATUS_TAG[status] || 'info'
}
function currentRound(row) {
  const explicit = row?.currentRound || row?.round || row?.roundType || row?.myRound || row?.myRoundType
  const text = String(explicit || '').toUpperCase()
  if (text.includes('STRUCTURED')) return '结构化轮'
  if (text.includes('CUTTING') || text === 'CUT') return '切分轮'
  const wf = workflowOf(row)
  const status = row?.status
  if (!wf.cuttingRequired) return '结构化轮'
  if (['CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'CONFIRMED'].includes(status)) return '结构化轮'
  if (status === 'PUBLISHED') return '切分轮'
  if (status === 'REOPENED' && row?.reopenRound != null) return `重开第 ${row.reopenRound} 轮`
  return '—'
}
const MY_STATUS_LABEL = {
  DRAFT: '草稿',
  NOT_SUBMITTED: '未提交',
  PENDING: '未提交',
  SUBMITTED: '已提交',
  REOPENED: '待重新提交',
  RETURNED: '已退回',
  LOCKED: '已锁定'
}
const MY_STATUS_TAG = {
  DRAFT: 'info',
  NOT_SUBMITTED: 'info',
  PENDING: 'info',
  SUBMITTED: 'success',
  REOPENED: 'warning',
  RETURNED: 'warning',
  LOCKED: 'success'
}
function myStatusRaw(row) {
  return row?.mySubmissionStatus ?? row?.submissionStatus ?? row?.myStatus
    ?? row?.mySubmitStatus ?? row?.annotatorStatus ?? row?.submitted
}
function myStatusOf(row) {
  const raw = myStatusRaw(row)
  if (raw == null || raw === '') return '—'
  if (typeof raw === 'boolean') return raw ? '已提交' : '未提交'
  const text = String(raw)
  return MY_STATUS_LABEL[text.toUpperCase()] || text
}
function myStatusTag(row) {
  const raw = myStatusRaw(row)
  if (raw == null || raw === '') return 'info'
  if (typeof raw === 'boolean') return raw ? 'success' : 'info'
  return MY_STATUS_TAG[String(raw).toUpperCase()] || 'info'
}

// —— 入口 ——
function documentOf(task) {
  if (task?.documentId) return task.documentId
  if (Array.isArray(task?.documentIds) && task.documentIds.length) return task.documentIds[0]
  const docs = Array.isArray(task?.documents) ? task.documents : []
  const first = docs[0]
  if (!first) return ''
  return typeof first === 'string' ? first : (first.id || first.documentId || '')
}
function actionText(row) {
  const done = ['CONFIRMED', 'WITHDRAWN'].includes(row?.status) || isOverdue(row)
  if (done) return '查看'
  if (auth.identity === 'ANNOTATOR') return row?.status === 'REOPENED' ? '继续标注' : '进入标注'
  if (auth.identity === 'ARBITER') return '进入裁定'
  return '查看进度'
}
function openTask(task) {
  const query = { taskId: task.id, ...(documentOf(task) ? { documentId: documentOf(task) } : {}) }
  if (auth.identity === 'ANNOTATOR') {
    router.push({ path: '/annotate', query })
  } else if (auth.identity === 'ARBITER') {
    router.push({ path: '/arbiter/decide', query })
  } else {
    router.push({ path: '/task/progress', query: { taskId: task.id } })
  }
}

onMounted(async () => {
  if (isTaskRole) {
    loading.value = true
    try { tasks.value = (await taskApi.myTasks()).tasks } catch (e) { /* 拦截器已提示 */ }
    finally { loading.value = false }
  }
})
</script>

<template>
  <div>
    <div class="welcome">
      <div>
        <div class="hello">{{ auth.name }}，你好</div>
        <div class="sub">当前身份：{{ auth.systemName }} · {{ auth.identityName }}</div>
      </div>
    </div>

    <!-- 任务类角色：展示任务列表 -->
    <el-card v-if="isTaskRole" shadow="never" v-loading="loading">
      <template #header>
        <span style="font-weight:600">
          {{ auth.identity === 'ARBITER' ? '分配给我的任务' : auth.identity === 'TASK_MANAGER' ? '我创建的任务' : '分配给我的任务' }}
        </span>
      </template>
      <el-table :data="tasks" empty-text="暂无任务">
        <el-table-column prop="name" label="任务名称" min-width="180" />
        <el-table-column prop="guide" label="指南版本" width="90" />
        <el-table-column label="截止时间" width="190">
          <template #default="{ row }">
            <div>{{ deadlineOf(row) || '—' }}</div>
            <div v-if="deadlineOf(row)" class="due-extra" :class="{ overdue: isOverdue(row) }">
              {{ remainingText(row) }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="当前轮次" width="110">
          <template #default="{ row }">{{ currentRound(row) }}</template>
        </el-table-column>
        <el-table-column v-if="auth.identity === 'ANNOTATOR'" label="我的提交" width="110">
          <template #default="{ row }">
            <el-tag :type="myStatusTag(row)" size="small">{{ myStatusOf(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标注员" min-width="120">
          <template #default="{ row }">{{ (row.annotators || []).join('、') || '—' }}</template>
        </el-table-column>
        <el-table-column prop="arbiter" label="仲裁员" width="90" />
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="statusTag(row)" size="small">{{ statusText(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button type="primary" size="small" :plain="actionText(row) === '查看'" @click="openTask(row)">
              {{ actionText(row) }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 其他角色：快捷入口 -->
    <div v-else class="quick-grid">
      <el-card v-for="n in quickLinks" :key="n.path" shadow="hover" class="quick-card" @click="router.push(n.path)">
        <div class="quick-title">{{ n.title }}</div>
      </el-card>
      <el-empty v-if="quickLinks.length === 0" description="暂无可用功能入口" />
    </div>
  </div>
</template>

<style scoped>
.welcome { background: #fff; border-radius: 8px; padding: 20px; margin-bottom: 16px; }
.hello { font-size: 20px; font-weight: 700; }
.sub { color: #909399; margin-top: 4px; }
.due-extra { color: #909399; font-size: 12px; margin-top: 2px; }
.due-extra.overdue { color: #f56c6c; }
.quick-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 14px; }
.quick-card { cursor: pointer; }
.quick-title { font-weight: 600; font-size: 15px; }
</style>
