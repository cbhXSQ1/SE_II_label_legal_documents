<script setup>
import { ref, onMounted } from 'vue'
import { governanceApi } from '@/api'
import { IDENTITIES } from '@/utils/dict'

const loading = ref(false)
const list = ref([])
const keyword = ref('')
const page = ref(1)
const total = ref(0)
const PAGE_SIZE = 20

const ROLE_LABELS = { ...IDENTITIES, UNIT_ADMIN: '单位管理员' }

function roleText(roles) {
  if (!Array.isArray(roles) || !roles.length) return '—'
  return roles.map((code) => ROLE_LABELS[code] || code).join('、')
}

async function load() {
  loading.value = true
  try {
    const data = await governanceApi.unitMembers({
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: PAGE_SIZE
    })
    list.value = data.records || []
    total.value = Number(data.total || 0)
  } catch (e) {
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function onSearch() {
  page.value = 1
  load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <div>
          <div class="title">本单位成员</div>
          <div class="sub">单位管理员可查看本单位成员账号、业务身份与账号状态</div>
        </div>
        <div class="tools">
          <el-input v-model="keyword" size="small" clearable placeholder="搜索姓名 / 登录账号" style="width: 200px;" @keyup.enter="onSearch" />
          <el-button size="small" @click="onSearch">查询</el-button>
        </div>
      </div>
    </template>
    <el-table :data="list" empty-text="暂无成员">
      <el-table-column prop="name" label="姓名" width="140" />
      <el-table-column prop="account" label="登录账号" width="170" />
      <el-table-column label="业务身份" min-width="220">
        <template #default="{ row }">{{ roleText(row.roles) }}</template>
      </el-table-column>
      <el-table-column label="组织角色" width="130">
        <template #default="{ row }">
          <el-tag v-if="row.orgRole === 'UNIT_ADMIN'" size="small" type="warning">单位管理员</el-tag>
          <span v-else>成员</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'" size="small">
            {{ row.status === 'ENABLED' ? '正常' : '已停用' }}
          </el-tag>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-if="total > PAGE_SIZE"
      class="pager"
      layout="prev, pager, next, total"
      :total="total"
      :page-size="PAGE_SIZE"
      :current-page="page"
      @current-change="(value) => { page = value; load() }"
    />
  </el-card>
</template>

<style scoped>
.header { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.title { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 3px; }
.tools { display: flex; align-items: center; gap: 8px; }
.pager { margin-top: 14px; justify-content: flex-end; }
</style>
