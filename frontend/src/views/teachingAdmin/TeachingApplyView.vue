<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teachingAdminApi } from '@/api'
import { IDENTITIES } from '@/utils/dict'

const loading = ref(false)
const submitting = ref(false)
const provisioned = ref(null)
const credentialVisible = ref(false)
const list = ref([])
const reviewVisible = ref(false)
const current = ref(null)
const action = ref('APPROVE')
const note = ref('')
// 待审批 / 全部 / 已处理：默认只看待审批，处理后可切换到历史继续查看
const filter = ref('PENDING')

const STATUS_TEXT = {
  PENDING: '待审批',
  APPROVED: '已通过',
  REJECTED: '已拒绝',
  RETURNED: '已退回补充'
}
const STATUS_TAG = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  RETURNED: 'info'
}

function statusText(row) {
  return STATUS_TEXT[row?.status] || row?.status || '—'
}
function statusTag(row) {
  return STATUS_TAG[row?.status] || 'info'
}
function isPending(row) {
  return !row?.status || row.status === 'PENDING'
}

async function load() {
  loading.value = true
  try {
    const result = await teachingAdminApi.applications({ status: filter.value, page: 1, size: 200 })
    list.value = result.records || []
  } catch (e) {
    /* 错误提示已由请求层统一处理 */
  } finally {
    loading.value = false
  }
}

function onFilterChange() {
  load()
}

function openReview(row, act) {
  if (submitting.value || !isPending(row)) return
  current.value = row
  action.value = act
  note.value = ''
  reviewVisible.value = true
}

async function onReview() {
  if (!current.value || submitting.value) return
  if (action.value === 'RETURN' && !note.value.trim()) {
    ElMessage.warning('退回补充时请填写退回原因')
    return
  }
  submitting.value = true
  try {
    const result = await teachingAdminApi.review({
      applicationId: current.value.applicationId || current.value.id,
      action: action.value,
      identity: current.value.identity,
      note: note.value.trim()
    })
    reviewVisible.value = false
    if (action.value === 'APPROVE' && result?.temporaryPassword) {
      // 临时密码只在审批响应里返回一次。
      provisioned.value = result
      credentialVisible.value = true
    } else {
      ElMessage.success('已处理，可在“已处理”中查看历史')
    }
    await load()
  } catch (e) {
    /* 错误提示已由请求层统一处理 */
  } finally {
    submitting.value = false
  }
}

function applyTime(row) {
  return row.submittedAt || row.appliedAt || ''
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">教学系统账号申请</span>
        <el-radio-group v-model="filter" size="small" @change="onFilterChange">
          <el-radio-button value="PENDING">待审批</el-radio-button>
          <el-radio-button value="ALL">全部</el-radio-button>
          <el-radio-button value="PROCESSED">已处理</el-radio-button>
        </el-radio-group>
      </div>
    </template>
    <el-table :data="list" :empty-text="filter === 'PENDING' ? '暂无待审批申请' : '暂无申请记录'">
      <el-table-column prop="name" label="姓名" width="96" show-overflow-tooltip />
      <el-table-column prop="account" label="登录账号" width="118" show-overflow-tooltip>
        <template #default="{ row }">{{ row.account || '—' }}</template>
      </el-table-column>
      <el-table-column prop="unit" label="单位" width="104" show-overflow-tooltip />
      <el-table-column label="申请身份" width="104">
        <template #default="{ row }">{{ row.identityName || IDENTITIES[row.identity] || row.identity || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="88">
        <template #default="{ row }">
          <el-tag :type="statusTag(row)" size="small">{{ statusText(row) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="申请时间" width="144" show-overflow-tooltip>
        <template #default="{ row }">{{ applyTime(row) || '—' }}</template>
      </el-table-column>
      <el-table-column prop="reason" label="说明" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">{{ row.reason || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="196" fixed="right">
        <template #default="{ row }">
          <template v-if="isPending(row)">
            <el-button type="success" size="small" :disabled="submitting" @click="openReview(row, 'APPROVE')">批准</el-button>
            <el-button type="warning" size="small" :disabled="submitting" @click="openReview(row, 'RETURN')">退回</el-button>
            <el-button type="danger" size="small" :disabled="submitting" @click="openReview(row, 'REJECT')">拒绝</el-button>
          </template>
          <span v-else class="done">已处理</span>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="reviewVisible" :title="action === 'APPROVE' ? '批准申请' : action === 'REJECT' ? '拒绝申请' : '退回补充'" width="440px" append-to-body>
    <template v-if="current">
      <p>确认处理 <b>{{ current.name }}</b>（{{ current.account || '未填账号' }}）的
        {{ current.identityName || IDENTITIES[current.identity] || current.identity }} 申请？</p>
      <el-input v-model="note" type="textarea" maxlength="500" show-word-limit :rows="3" placeholder="审批说明（退回补充时必填）" />
    </template>
    <template #footer>
      <el-button :disabled="submitting" @click="reviewVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="onReview">确认</el-button>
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
.head { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; }
.done { color: var(--faint); font-size: 12px; }
.hint-line { color: var(--faint); font-size: 12px; }
</style>
