<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi } from '@/api'
import { IDENTITIES, SYSTEMS, APPLICATION_STATUS, APPLICATION_STATUS_TAG } from '@/utils/dict'

const loading = ref(false)
const list = ref([])
const statusFilter = ref('PENDING')
const page = ref(1)
const total = ref(0)
const PAGE_SIZE = 20
const reviewVisible = ref(false)
const current = ref(null)
const action = ref('APPROVE')
const note = ref('')
const submitting = ref(false)
const provisioned = ref(null)
const credentialVisible = ref(false)

const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待审批' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'RETURNED', label: '已退回' },
  { value: 'REJECTED', label: '已拒绝' },
  { value: 'ALL', label: '全部' }
]

async function load() {
  loading.value = true
  try {
    const data = await adminApi.applications({ status: statusFilter.value, page: page.value, size: PAGE_SIZE })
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

function openReview(row, act) {
  if (submitting.value) return
  current.value = row
  action.value = act
  note.value = ''
  reviewVisible.value = true
}

async function onReview() {
  if (submitting.value || !current.value) return
  if (action.value === 'RETURN' && !note.value.trim()) {
    ElMessage.warning('退回补充时请填写退回原因')
    return
  }
  submitting.value = true
  try {
    const result = await adminApi.review({
      applicationId: current.value.id,
      action: action.value,
      note: note.value.trim()
    })
    reviewVisible.value = false
    if (action.value === 'APPROVE' && result?.temporaryPassword) {
      // 临时密码只在审批响应里返回一次，不进入申请查询或账号列表。
      provisioned.value = result
      credentialVisible.value = true
    } else {
      ElMessage.success('已处理')
    }
    await load()
  } catch (e) {
    // 错误已由拦截器提示，保留弹窗方便修改后重试
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <span class="title">账号申请</span>
        <div class="tools">
          <el-select v-model="statusFilter" size="small" style="width: 120px;" @change="onFilterChange">
            <el-option v-for="item in STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button size="small" @click="load">刷新</el-button>
        </div>
      </div>
    </template>
    <el-table :data="list" empty-text="暂无账号申请">
      <el-table-column prop="name" label="姓名" width="100" />
      <el-table-column prop="unit" label="单位" width="120" />
      <el-table-column prop="account" label="申请账号" width="150" />
      <el-table-column label="申请的系统 / 身份" min-width="180">
        <template #default="{ row }">{{ SYSTEMS[row.system] }} · {{ IDENTITIES[row.identity] }}</template>
      </el-table-column>
      <el-table-column prop="submittedAt" label="申请时间" width="160" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="APPLICATION_STATUS_TAG[row.status] || 'info'" size="small">
            {{ APPLICATION_STATUS[row.status] || row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="note" label="说明 / 审批原因" min-width="160" show-overflow-tooltip />
      <el-table-column label="操作" width="250" fixed="right">
        <template #default="{ row }">
          <div class="op-btns">
            <template v-if="row.status === 'PENDING'">
              <el-button type="success" size="small" :disabled="submitting" @click="openReview(row, 'APPROVE')">批准</el-button>
              <el-button type="warning" size="small" :disabled="submitting" @click="openReview(row, 'RETURN')">退回补充</el-button>
              <el-button type="danger" size="small" :disabled="submitting" @click="openReview(row, 'REJECT')">拒绝</el-button>
            </template>
            <span v-else class="done">已处理</span>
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

  <el-dialog v-model="reviewVisible" :title="action === 'APPROVE' ? '批准申请' : action === 'REJECT' ? '拒绝申请' : '退回补充'" width="min(460px, 94vw)" :close-on-click-modal="!submitting">
    <template v-if="current">
      <p><b>申请人：</b>{{ current.name }}（{{ IDENTITIES[current.identity] }}）</p>
      <p><b>申请账号：</b>{{ current.account || '—' }}</p>
      <p><b>申请人说明：</b>{{ current.note || '—' }}</p>
      <el-input v-model="note" type="textarea" maxlength="500" show-word-limit :rows="3" placeholder="审批说明（拒绝或退回时建议填写原因）" />
    </template>
    <template #footer>
      <div class="dialog-actions">
        <el-button :disabled="submitting" @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onReview">确认</el-button>
      </div>
    </template>
  </el-dialog>

  <el-dialog v-model="credentialVisible" title="账号已创建" width="min(480px, 94vw)">
    <template v-if="provisioned">
      <el-alert type="warning" :closable="false" show-icon
        title="临时密码仅显示这一次，请立即转交申请人，并提醒首次登录后修改密码。" />
      <p><b>登录账号：</b>{{ provisioned.account }}</p>
      <p><b>临时密码：</b><code>{{ provisioned.temporaryPassword }}</code></p>
      <p v-if="provisioned.mustChangePassword" class="hint-line">首次登录后请立即修改密码。</p>
    </template>
    <template #footer>
      <el-button type="primary" @click="credentialVisible = false">我已记录</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.tools { display: flex; align-items: center; gap: 8px; }
.op-btns { display: flex; flex-wrap: nowrap; }
.op-btns .el-button { margin-left: 0; }
.op-btns .el-button + .el-button { margin-left: 8px; }
.pager { margin-top: 14px; justify-content: flex-end; }
.done { color: var(--faint); font-size: 13px; }
.hint-line { color: var(--faint); font-size: 12px; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
</style>
