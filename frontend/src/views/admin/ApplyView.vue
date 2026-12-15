<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi } from '@/api'
import { IDENTITIES, SYSTEMS, APPLICATION_STATUS, APPLICATION_STATUS_TAG } from '@/utils/dict'
import { describeLoadError } from '@/composables/useLoadState'

const loading = ref(false)
const loadError = ref('')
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
const APPROVAL_ACTION = {
  APPROVE: '通过',
  APPROVED: '通过',
  REJECT: '拒绝',
  REJECTED: '拒绝',
  RETURN: '退回',
  RETURNED: '退回',
  SUBMIT: '提交申请',
  SUBMITTED: '提交申请'
}
function approvalActionText(value) {
  return APPROVAL_ACTION[String(value || '').toUpperCase()] || value || '—'
}

async function load() {
  loading.value = true
  try {
    const data = await adminApi.applications({ status: statusFilter.value, page: page.value, size: PAGE_SIZE })
    loadError.value = ''
    list.value = data.records || []
    total.value = Number(data.total || 0)
  } catch (e) {
    loadError.value = describeLoadError(e, '账号申请加载失败，请重试')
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
    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb">
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <div class="table-hint">表格较宽，可左右滑动查看申请时间、状态与操作</div>
    <el-table v-if="!loadError" :data="list" empty-text="暂无账号申请">
      <el-table-column type="expand" width="44">
        <template #default="{ row }">
          <div class="approval-history">
            <div class="history-title">审批记录</div>
            <el-table v-if="row.approvals?.length" :data="row.approvals" size="small">
              <el-table-column label="动作" width="140">
                <template #default="{ row }">{{ approvalActionText(row.action) }}</template>
              </el-table-column>
              <el-table-column prop="operator" label="审批人" width="120" />
              <el-table-column prop="time" label="时间" width="170" />
              <el-table-column prop="note" label="说明" min-width="220" />
            </el-table>
            <span v-else class="muted">暂无审批记录</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="申请人" min-width="150">
        <template #default="{ row }">
          <div class="primary">{{ row.name }}</div>
          <div class="sub">{{ row.unit || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="账号 / 系统 / 身份" min-width="190">
        <template #default="{ row }">
          <div class="primary">{{ row.account || '—' }}</div>
          <div class="sub">{{ SYSTEMS[row.system] || row.system || '—' }} · {{ IDENTITIES[row.identity] || row.identity || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="submittedAt" label="申请时间" width="140" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="APPLICATION_STATUS_TAG[row.status] || 'info'" size="small">
            {{ APPLICATION_STATUS[row.status] || row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="note" label="说明 / 审批原因" min-width="140" show-overflow-tooltip />
      <el-table-column label="操作" width="200">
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
      v-if="!loadError && total > PAGE_SIZE"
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
      <el-descriptions :column="1" size="small" border class="review-info">
        <el-descriptions-item label="申请人">{{ current.name }}（{{ IDENTITIES[current.identity] || current.identity }}）</el-descriptions-item>
        <el-descriptions-item label="登录账号">{{ current.account || '—' }}</el-descriptions-item>
        <el-descriptions-item label="单位">{{ current.unit || '—' }}</el-descriptions-item>
        <el-descriptions-item label="申请系统 / 身份">{{ SYSTEMS[current.system] || current.system || '—' }} · {{ IDENTITIES[current.identity] || current.identity || '—' }}</el-descriptions-item>
        <el-descriptions-item v-if="current.identity === 'STUDENT'" label="学号">{{ current.studentNo || '—' }}</el-descriptions-item>
        <el-descriptions-item v-if="current.identity === 'TEACHER'" label="工号">{{ current.teacherNo || '—' }}</el-descriptions-item>
        <el-descriptions-item label="申请时间">{{ current.submittedAt || '—' }}</el-descriptions-item>
        <el-descriptions-item label="申请人说明">{{ current.note || '—' }}</el-descriptions-item>
      </el-descriptions>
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
.primary { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 2px; }
.op-btns .el-button { margin-left: 0; }
.op-btns .el-button + .el-button { margin-left: 8px; }
.pager { margin-top: 14px; justify-content: flex-end; }
.table-hint { color: var(--faint); font-size: 12px; margin-bottom: 8px; }
.mb { margin-bottom: 12px; }
.approval-history { padding: 8px 20px 12px 48px; background: #faf8f3; }
.review-info { margin-bottom: 12px; }
.history-title { font-weight: 600; margin-bottom: 6px; }
.done { color: var(--faint); font-size: 13px; }
.hint-line { color: var(--faint); font-size: 12px; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
</style>
