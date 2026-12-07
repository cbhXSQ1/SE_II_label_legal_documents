<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teachingAdminApi } from '@/api'
import { IDENTITIES, APPLICATION_STATUS, APPLICATION_STATUS_TAG } from '@/utils/dict'

const loading = ref(false)
const submitting = ref(false)
const list = ref([])
const reviewVisible = ref(false)
const current = ref(null)
const action = ref('APPROVE')
const note = ref('')

async function load() {
  loading.value = true
  try {
    list.value = (await teachingAdminApi.applications()).records || []
  } catch (e) {
    list.value = []
  } finally {
    loading.value = false
  }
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
  submitting.value = true
  try {
    await teachingAdminApi.review({
      applicationId: current.value.id,
      action: action.value,
      identity: current.value.identity,
      note: note.value.trim()
    })
    ElMessage.success('已处理')
    reviewVisible.value = false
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
        <span class="title">教学系统账号申请</span>
        <el-button size="small" @click="load">刷新</el-button>
      </div>
    </template>
    <el-table :data="list" empty-text="暂无待审批申请">
      <el-table-column prop="name" label="姓名" width="100" />
      <el-table-column prop="unit" label="单位" width="120" />
      <el-table-column prop="account" label="申请账号" width="150" />
      <el-table-column label="申请身份" min-width="160">
        <template #default="{ row }">{{ IDENTITIES[row.identity] }}</template>
      </el-table-column>
      <el-table-column prop="submittedAt" label="申请时间" width="160" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="APPLICATION_STATUS_TAG[row.status] || 'info'" size="small">
            {{ APPLICATION_STATUS[row.status] || row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="200">
        <template #default="{ row }">
          <template v-if="row.status === 'PENDING'">
            <el-button type="success" size="small" :disabled="submitting" @click="openReview(row, 'APPROVE')">批准</el-button>
            <el-button type="warning" size="small" :disabled="submitting" @click="openReview(row, 'RETURN')">退回</el-button>
            <el-button type="danger" size="small" :disabled="submitting" @click="openReview(row, 'REJECT')">拒绝</el-button>
          </template>
          <span v-else class="done">已处理</span>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="reviewVisible" :title="action === 'APPROVE' ? '批准申请' : action === 'REJECT' ? '拒绝申请' : '退回补充'" width="min(420px, 94vw)" :close-on-click-modal="!submitting">
    <template v-if="current">
      <p>确认处理 <b>{{ current.name }}</b> 的 {{ IDENTITIES[current.identity] }} 申请？</p>
      <p><b>申请账号：</b>{{ current.account || '—' }}</p>
      <el-input v-model="note" type="textarea" maxlength="500" show-word-limit :rows="3" placeholder="审批说明（拒绝或退回时建议填写原因）" />
    </template>
    <template #footer>
      <div class="dialog-actions">
        <el-button :disabled="submitting" @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onReview">确认</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.done { color: #909399; font-size: 13px; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
</style>
