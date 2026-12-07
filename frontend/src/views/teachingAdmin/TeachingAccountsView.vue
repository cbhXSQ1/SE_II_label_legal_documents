<script setup>
import { ref, onMounted } from 'vue'
import { teachingAdminApi } from '@/api'
import { IDENTITIES } from '@/utils/dict'

const PAGE_SIZE = 20

const loading = ref(false)
const list = ref([])
const page = ref(1)
const total = ref(0)

async function load() {
  loading.value = true
  try {
    const data = await teachingAdminApi.accounts({ page: page.value, size: PAGE_SIZE })
    list.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function onPageChange(p) {
  page.value = p
  load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">教学系统账号</span></template>
    <el-table :data="list" empty-text="暂无账号">
      <el-table-column prop="account" label="账号" width="150" show-overflow-tooltip />
      <el-table-column prop="name" label="姓名" width="120" show-overflow-tooltip />
      <el-table-column label="身份" width="120">
        <template #default="{ row }">{{ IDENTITIES[row.identity] }}</template>
      </el-table-column>
      <el-table-column prop="className" label="班级" min-width="160" show-overflow-tooltip />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'danger'" size="small">{{ row.status === 'ENABLED' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="total > PAGE_SIZE" class="pager">
      <el-pagination
        background
        layout="prev, pager, next, total"
        :current-page="page"
        :page-size="PAGE_SIZE"
        :total="total"
        @current-change="onPageChange"
      />
    </div>
  </el-card>
</template>

<style scoped>
.title { font-weight: 600; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }
</style>
