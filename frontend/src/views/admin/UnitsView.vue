<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { governanceApi } from '@/api'

const loading = ref(false)
const list = ref([])
const keyword = ref('')
const statusFilter = ref('')
const page = ref(1)
const total = ref(0)
const PAGE_SIZE = 20
const transferVisible = ref(false)
const current = ref(null)
const targetLogin = ref('')
const submitting = ref(false)

const STATUS_TEXT = { ACTIVE: '正常', SUSPENDED: '已停用', ARCHIVED: '已归档' }
const STATUS_TAG = { ACTIVE: 'success', SUSPENDED: 'warning', ARCHIVED: 'info' }

async function load() {
  loading.value = true
  try {
    const data = await governanceApi.units({
      keyword: keyword.value.trim() || undefined,
      status: statusFilter.value || undefined,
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

function onFilterChange() {
  page.value = 1
  load()
}

async function toggleStatus(row) {
  const next = row.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE'
  try {
    await ElMessageBox.confirm(
      next === 'SUSPENDED'
        ? `停用后「${row.name}」将不再出现在账号申请单位选项中，是否继续？`
        : `确认恢复启用单位「${row.name}」？`,
      '单位状态',
      { type: 'warning' }
    )
  } catch (e) { return }
  try {
    await governanceApi.updateUnitStatus(row.unitId, next)
    ElMessage.success(next === 'SUSPENDED' ? '单位已停用' : '单位已启用')
    await load()
  } catch (e) { /* 拦截器已提示 */ }
}

function openTransfer(row) {
  current.value = row
  targetLogin.value = ''
  transferVisible.value = true
}

async function onTransfer() {
  if (submitting.value || !current.value) return
  if (!targetLogin.value.trim()) {
    ElMessage.warning('请填写新单位管理员的登录账号')
    return
  }
  submitting.value = true
  try {
    await governanceApi.transferUnitAdmin(current.value.unitId, { accountLogin: targetLogin.value.trim() })
    transferVisible.value = false
    ElMessage.success('单位管理员已更换')
    await load()
  } catch (e) { /* 拦截器已提示 */ } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <div>
          <div class="title">单位管理</div>
          <div class="sub">总管理员维护单位目录、单位状态并任命或更换单位管理员</div>
        </div>
        <div class="tools">
          <el-input v-model="keyword" size="small" clearable placeholder="搜索单位名称 / 编码" style="width: 200px;" @keyup.enter="onFilterChange" />
          <el-select v-model="statusFilter" size="small" clearable placeholder="全部状态" style="width: 110px;" @change="onFilterChange">
            <el-option label="正常" value="ACTIVE" />
            <el-option label="已停用" value="SUSPENDED" />
            <el-option label="已归档" value="ARCHIVED" />
          </el-select>
          <el-button size="small" @click="onFilterChange">查询</el-button>
        </div>
      </div>
    </template>
    <el-table :data="list" empty-text="暂无单位">
      <el-table-column prop="name" label="单位名称" min-width="170" />
      <el-table-column prop="code" label="单位编码" width="150" />
      <el-table-column label="单位管理员" min-width="160">
        <template #default="{ row }">
          <template v-if="row.adminAccountId">
            <div class="primary">{{ row.adminName || '—' }}</div>
            <div class="sub">{{ row.adminLogin || '—' }}</div>
          </template>
          <span v-else class="muted">未任命</span>
        </template>
      </el-table-column>
      <el-table-column prop="memberCount" label="成员数" width="90" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="STATUS_TAG[row.status] || 'info'" size="small">{{ STATUS_TEXT[row.status] || row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="创建时间" width="170" />
      <el-table-column label="操作" width="230">
        <template #default="{ row }">
          <div class="op-btns">
            <el-button size="small" @click="openTransfer(row)">更换管理员</el-button>
            <el-button v-if="row.status === 'ACTIVE'" size="small" type="warning" plain @click="toggleStatus(row)">停用</el-button>
            <el-button v-else-if="row.status === 'SUSPENDED'" size="small" type="success" plain @click="toggleStatus(row)">启用</el-button>
          </div>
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

  <el-dialog v-model="transferVisible" title="更换单位管理员" width="min(440px, 94vw)" :close-on-click-modal="!submitting">
    <template v-if="current">
      <p>将单位「<b>{{ current.name }}</b>」的单位管理员更换为：</p>
      <el-input v-model="targetLogin" maxlength="64" placeholder="请输入该单位成员的登录账号" />
      <div class="hint-line">目标账号必须属于该单位且状态正常；原管理员仍保留其业务身份，但不再拥有单位管理权限。</div>
    </template>
    <template #footer>
      <div class="dialog-actions">
        <el-button :disabled="submitting" @click="transferVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onTransfer">确认更换</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.header { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.title { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 3px; }
.tools { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.primary { font-weight: 600; }
.sub, .muted { color: var(--faint); font-size: 12px; margin-top: 2px; }
.op-btns { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.op-btns .el-button + .el-button { margin-left: 0; }
.pager { margin-top: 14px; justify-content: flex-end; }
.hint-line { margin-top: 8px; color: var(--faint); font-size: 12px; line-height: 1.6; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
</style>
