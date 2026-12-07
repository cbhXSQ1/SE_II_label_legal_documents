<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { studentApi } from '@/api'

const loading = ref(false)
const list = ref([])
const detailVisible = ref(false)
const current = ref(null)
function openMaterial(row) { current.value = row; detailVisible.value = true }

async function load() {
  loading.value = true
  try { list.value = (await studentApi.materials()).materials || [] } catch (e) { /* ignore */ } finally { loading.value = false }
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">学习材料（本班已发布）</span></template>
    <el-table :data="list" empty-text="暂无学习材料">
      <el-table-column label="标题" min-width="200"><template #default="{ row }">{{ row.material?.title }}</template></el-table-column>
      <el-table-column label="类型" width="100"><template #default="{ row }">{{ row.material?.type }}</template></el-table-column>
      <el-table-column label="指南版本" width="100"><template #default="{ row }">{{ row.material?.guideVersion }}</template></el-table-column>
      <el-table-column label="发布时间" width="170"><template #default="{ row }">{{ row.material?.publishedAt }}</template></el-table-column>
      <el-table-column prop="completionStatus" label="完成状态" width="100" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="openMaterial(row)">打开学习</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="detailVisible" title="学习材料" width="480px">
    <template v-if="current">
      <p><b>标题：</b>{{ current.material?.title }}</p>
      <p><b>类型：</b>{{ current.material?.type }}</p>
      <p><b>指南版本：</b>{{ current.material?.guideVersion }}</p>
    </template>
    <template #footer>
      <el-button type="primary" @click="detailVisible = false; ElMessage.success('已确认理解')">我已阅读并理解</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; }</style>
