<script setup>
import { ref, onMounted } from 'vue'
import { teachingAdminApi } from '@/api'

const loading = ref(false)
const list = ref([])

const membersVisible = ref(false)
const membersLoading = ref(false)
const members = ref([])
const currentClass = ref(null)
const memberCount = ref(0)

async function load() {
  loading.value = true
  try { list.value = (await teachingAdminApi.classes()).records || [] } catch (e) { /* ignore */ } finally { loading.value = false }
}

const MEMBER_STATUS = {
  ACTIVE: '在班',
  ENABLED: '在班',
  LEFT: '已退班',
  REMOVED: '已退班',
  DISABLED: '停用'
}

function memberStatusText(row) {
  if (!row) return '—'
  return row.statusLabel || MEMBER_STATUS[String(row.status || '').toUpperCase()] || row.status || '—'
}

function normalizeMembers(result) {
  const raw = Array.isArray(result)
    ? result
    : (result?.members || result?.records || result?.students || [])
  return (raw || []).map((item) => ({
    id: item.id || item.studentId || item.accountId || '',
    studentNo: item.studentNo || item.account || '',
    name: item.name || '',
    account: item.account || '',
    status: item.status || '',
    statusLabel: item.statusLabel || MEMBER_STATUS[String(item.status || '').toUpperCase()] || '',
    joinedAt: String(item.joinedAt || item.createdAt || '').replace('T', ' ').slice(0, 19)
  }))
}

async function openMembers(row) {
  currentClass.value = row
  members.value = []
  memberCount.value = 0
  membersVisible.value = true
  membersLoading.value = true
  try {
    const result = await teachingAdminApi.classMembers(row.id)
    members.value = normalizeMembers(result)
    memberCount.value = result?.studentCount ?? result?.total ?? members.value.length
  } catch (e) {
    memberCount.value = 0
  } finally {
    membersLoading.value = false
  }
}

function onMembersClosed() {
  currentClass.value = null
  members.value = []
  memberCount.value = 0
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">班级管理</span></template>
    <el-alert type="info" :closable="false" class="scope-tip">
      学生人数按班级成员名单统计；点击“查看成员”可核对具体学生，人数与成员列表不一致时以成员列表为准。
    </el-alert>
    <el-table :data="list" empty-text="暂无班级">
      <el-table-column prop="code" label="班级编号" width="120" />
      <el-table-column prop="name" label="班级名称" min-width="136" show-overflow-tooltip />
      <el-table-column prop="term" label="学期" width="124" />
      <el-table-column prop="teacher" label="负责教师" width="96" />
      <el-table-column label="人数" width="76" align="center">
        <template #header>
          <el-tooltip content="按班级成员名单统计，点击查看成员核对" placement="top">
            <span>人数</span>
          </el-tooltip>
        </template>
        <template #default="{ row }">{{ row.studentCount ?? 0 }}</template>
      </el-table-column>
      <el-table-column label="操作" width="96" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openMembers(row)">查看成员</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog
    v-model="membersVisible"
    :title="`班级成员${currentClass ? '：' + currentClass.name : ''}`"
    width="min(720px, 96vw)"
    append-to-body
    @closed="onMembersClosed"
  >
    <div v-loading="membersLoading">
      <el-descriptions :column="3" border class="mb">
        <el-descriptions-item label="班级编号">{{ currentClass?.code || '—' }}</el-descriptions-item>
        <el-descriptions-item label="学期">{{ currentClass?.term || '—' }}</el-descriptions-item>
        <el-descriptions-item label="成员人数">{{ memberCount }}</el-descriptions-item>
      </el-descriptions>
      <el-table :data="members" empty-text="暂无班级成员">
        <el-table-column prop="studentNo" label="学号" width="130" show-overflow-tooltip />
        <el-table-column prop="account" label="登录账号" min-width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.account || '—' }}</template>
        </el-table-column>
        <el-table-column prop="name" label="姓名" width="110" show-overflow-tooltip />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">{{ memberStatusText(row) }}</template>
        </el-table-column>
        <el-table-column label="加入时间" width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ row.joinedAt || '—' }}</template>
        </el-table-column>
      </el-table>
    </div>
    <template #footer><el-button @click="membersVisible = false">关闭</el-button></template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.scope-tip { margin-bottom: 12px; }
.mb { margin-bottom: 12px; }
</style>
