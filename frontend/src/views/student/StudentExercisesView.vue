<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { studentApi } from '@/api'

const router = useRouter()
const loading = ref(false)
const list = ref([])

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function isOverdue(row) {
  if (typeof row.overdue === 'boolean') return row.overdue
  const raw = row.deadline
  if (!raw) return false
  const date = new Date(String(raw).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return false
  return date.getTime() <= Date.now()
}

// 学习状态：超时优先显示已截止；草稿态显示学习中；已提交/批改显示已完成
function learningState(row) {
  if (isOverdue(row)) return { text: '已截止', type: 'danger' }
  const completion = String(row.completionStatus || '')
  if (/草稿|学习中|进行中|DRAFT|PROGRESS/i.test(completion)) return { text: '学习中', type: 'warning' }
  if (/已提交|已批改|已完成|SUBMITTED|GRADED|COMPLETED/i.test(completion)) return { text: '已完成', type: 'success' }
  if (completion) return { text: completion, type: 'info' }
  return { text: '未开始', type: 'info' }
}

function remainingText(row) {
  if (isOverdue(row)) return '已截止'
  const raw = row.remainingSeconds
  if (raw === undefined || raw === null || raw === '') return '—'
  const total = Math.max(0, Math.floor(Number(raw) || 0))
  if (total <= 0) return '已截止'
  const days = Math.floor(total / 86400)
  const hours = Math.floor((total % 86400) / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  if (days > 0) return `${days} 天 ${hours} 小时`
  if (hours > 0) return `${hours} 小时 ${minutes} 分`
  return `${minutes} 分`
}

async function load() {
  loading.value = true
  try { list.value = (await studentApi.exercises()).exercises || [] } catch (e) { /* ignore */ } finally { loading.value = false }
}
function enter(row) {
  router.push({ path: '/student/answer', query: { exerciseId: row.id } })
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">练习任务（本班已发布）</span></template>
    <el-table :data="list" empty-text="暂无练习任务">
      <el-table-column prop="name" label="任务名称" min-width="200" />
      <el-table-column label="截止时间" width="170">
        <template #default="{ row }">{{ formatTime(row.deadline) }}</template>
      </el-table-column>
      <el-table-column label="剩余时间" width="130">
        <template #default="{ row }">
          <span :class="{ 'text-danger': isOverdue(row) }">{{ remainingText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="允许重做" width="90">
        <template #default="{ row }">{{ row.allowRedo ? '是' : '否' }}</template>
      </el-table-column>
      <el-table-column label="学习状态" width="110">
        <template #default="{ row }">
          <el-tag :type="learningState(row).type" size="small">{{ learningState(row).text }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="enter(row)">{{ isOverdue(row) ? '查看' : '进入作答' }}</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<style scoped>
.title { font-weight: 600; }
.text-danger { color: #f56c6c; }
</style>
