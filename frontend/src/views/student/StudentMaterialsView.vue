<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { studentApi } from '@/api'

const loading = ref(false)
const list = ref([])
const detailVisible = ref(false)
const current = ref(null)
const openedAt = ref(0)

function openMaterial(row) {
  current.value = row
  detailVisible.value = true
  openedAt.value = Date.now()
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

async function load() {
  loading.value = true
  try { list.value = (await studentApi.materials()).materials || [] } catch (e) { /* ignore */ } finally { loading.value = false }
}

async function confirmRead() {
  if (!current.value) return
  const durationSeconds = openedAt.value
    ? Math.max(0, Math.round((Date.now() - openedAt.value) / 1000))
    : 0
  await studentApi.confirmMaterialRead({ materialId: current.value.id, durationSeconds })
  ElMessage.success('已确认理解')
  detailVisible.value = false
  load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">学习材料（本班已发布）</span></template>
    <el-table :data="list" empty-text="暂无学习材料">
      <el-table-column prop="title" label="标题" min-width="200" />
      <el-table-column prop="type" label="类型" width="100" />
      <el-table-column prop="guideVersion" label="指南版本" width="100" />
      <el-table-column prop="status" label="发布状态" width="100" />
      <el-table-column label="发布时间" width="170">
        <template #default="{ row }">{{ formatTime(row.publishedAt) }}</template>
      </el-table-column>
      <el-table-column prop="completionStatus" label="完成状态" width="100" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openMaterial(row)">打开学习</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="学习材料" width="520px">
    <template v-if="current">
      <p><b>标题：</b>{{ current.title }}</p>
      <p><b>类型：</b>{{ current.type }}</p>
      <p><b>指南版本：</b>{{ current.guideVersion }}</p>
      <p><b>发布时间：</b>{{ formatTime(current.publishedAt) }}</p>
      <p v-if="current.content"><b>正文：</b>{{ current.content }}</p>
      <p v-if="current.points?.length"><b>知识点：</b>{{ current.points.join('、') }}</p>
    </template>
    <template #footer>
      <el-button type="primary" @click="confirmRead">我已阅读并理解</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; }</style>
