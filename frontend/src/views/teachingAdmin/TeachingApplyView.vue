<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teachingAdminApi } from '@/api'
import { IDENTITIES } from '@/utils/dict'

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
    /* 错误提示已由请求层统一处理 */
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
  if (!current.value || submitting.value) return
  if (action.value === 'RETURN' && !note.value.trim()) {
    ElMessage.warning('退回补充时请填写退回原因')
    return
  }
  submitting.value = true
  try {
    await teachingAdminApi.review({
      applicationId: current.value.applicationId || current.value.id,
      action: action.value,
      identity: current.value.identity,
      note: note.value.trim()
    })
    reviewVisible.value = false
    ElMessage.success('已处理')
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
    <template #header><span class="title">教学系统账号申请</span></template>
    <el-table :data="list" empty-text="暂无待审批申请">
      <el-table-column prop="name" label="姓名" width="120" show-overflow-tooltip />
      <el-table-column prop="unit" label="单位" width="140" show-overflow-tooltip />
      <el-table-column label="申请身份" min-width="200">
        <template #default="{ row }">{{ IDENTITIES[row.identity] }}</template>
      </el-table-column>
      <el-table-column label="申请时间" width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ applyTime(row) || '-' }}</template>
      </el-table-column>
      <el-table-column prop="reason" label="说明" min-width="180" show-overflow-tooltip />
      <el-table-column label="操作" width="220">
        <template #default="{ row }">
          <el-button type="success" size="small" :disabled="submitting" @click="openReview(row, 'APPROVE')">批准</el-button>
          <el-button type="warning" size="small" :disabled="submitting" @click="openReview(row, 'RETURN')">退回</el-button>
          <el-button type="danger" size="small" :disabled="submitting" @click="openReview(row, 'REJECT')">拒绝</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="reviewVisible" :title="action === 'APPROVE' ? '批准申请' : action === 'REJECT' ? '拒绝申请' : '退回补充'" width="440px">
    <template v-if="current">
      <p>确认处理 <b>{{ current.name }}</b> 的 {{ IDENTITIES[current.identity] }} 申请？</p>
      <el-input v-model="note" type="textarea" maxlength="500" show-word-limit :rows="3" placeholder="审批说明（退回补充时必填）" />
    </template>
    <template #footer>
      <el-button :disabled="submitting" @click="reviewVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="onReview">确认</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; }</style>
