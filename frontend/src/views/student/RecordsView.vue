<script setup>
import { ref, onMounted } from 'vue'
import { studentApi } from '@/api'

const loading = ref(false)
const list = ref([])
const exerciseNames = ref({})
const detailVisible = ref(false)
const detail = ref(null)

function taskName(row) {
  return exerciseNames.value[row.exerciseId] || row.exerciseId
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

async function load() {
  loading.value = true
  try {
    const [answers, exercises] = await Promise.all([
      studentApi.answers(),
      studentApi.exercises().catch(() => ({ exercises: [] }))
    ])
    list.value = answers.answers || []
    const names = {}
    for (const exercise of exercises.exercises || []) names[exercise.id] = exercise.name
    exerciseNames.value = names
  } catch (e) { /* ignore */ } finally { loading.value = false }
}
async function openDetail(row) {
  const answerId = row.answerId || row.id
  if (!answerId) return
  try {
    detail.value = await studentApi.answerDetail(answerId)
    detailVisible.value = true
  } catch (e) { /* 拦截器已提示 */ }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">作答记录</span></template>
    <el-table :data="list" empty-text="暂无作答记录">
      <el-table-column label="任务" min-width="160">
        <template #default="{ row }">{{ taskName(row) }}</template>
      </el-table-column>
      <el-table-column label="提交时间" width="170">
        <template #default="{ row }">{{ formatTime(row.submittedAt) }}</template>
      </el-table-column>
      <el-table-column prop="score" label="得分" width="80" />
      <el-table-column prop="status" label="状态" width="110" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openDetail(row)">查看差异</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="作答差异与反馈" width="560px">
    <template v-if="detail">
      <p><b>系统反馈：</b>{{ detail.systemFeedback || '—' }}</p>
      <p><b>教师反馈：</b>{{ detail.teacherFeedback ? detail.teacherFeedback.text : '教师还没有填写反馈' }}</p>
      <p><b>差异明细：</b></p>
      <div v-if="detail.differences?.length">
        <div v-for="(d, i) in detail.differences" :key="i" class="diff">{{ d.dimension }}：{{ d.object }}（标准 {{ d.standard }} / 学生 {{ d.student }}）</div>
      </div>
      <el-empty v-else description="无差异" />
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; }</style>
