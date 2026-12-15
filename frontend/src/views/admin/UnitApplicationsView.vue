<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { governanceApi } from '@/api'
import { IDENTITIES, APPLICATION_STATUS, APPLICATION_STATUS_TAG } from '@/utils/dict'

const loading = ref(false)
const list = ref([])
const statusFilter = ref('PENDING')
const page = ref(1)
const total = ref(0)
const PAGE_SIZE = 20
const submitting = ref(false)
const reviewVisible = ref(false)
const current = ref(null)
const action = ref('APPROVE')
const note = ref('')
const unitName = ref('')
const resultVisible = ref(false)
const resultMessage = ref('')

const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待审批' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'REJECTED', label: '已拒绝' },
  { value: 'ALL', label: '全部' }
]

async function load() {
  loading.value = true
  try {
    const data = await governanceApi.newUnitApplications({
      status: statusFilter.value, page: page.value, size: PAGE_SIZE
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

function openReview(row, act) {
  if (submitting.value) return
  current.value = row
  action.value = act
  note.value = ''
  unitName.value = row.requestedUnitName || row.unitName || ''
  reviewVisible.value = true
}

async function onReview() {
  if (submitting.value || !current.value) return
  if (action.value === 'APPROVE' && !unitName.value.trim()) {
    ElMessage.warning('请填写要创建的单位名称')
    return
  }
  if (action.value === 'REJECT' && !note.value.trim()) {
    ElMessage.warning('拒绝申请时请填写原因')
    return
  }
  submitting.value = true
  try {
    const res = await governanceApi.reviewNewUnitApplication(current.value.applicationId, {
      action: action.value,
      note: note.value.trim(),
      unitName: action.value === 'APPROVE' ? unitName.value.trim() : null
    })
    reviewVisible.value = false
    resultMessage.value = res?.message || (action.value === 'APPROVE' ? '已创建单位并生成账号' : '已拒绝该申请')
    resultVisible.value = true
    await load()
  } catch (e) {
    // 拦截器已提示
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
        <div>
          <div class="title">新单位申请审批（其他）</div>
          <div class="sub">选择“其他”的账号申请由总管理员审批：通过时将创建新单位并任命首位申请人为该单位管理员</div>
        </div>
        <div class="tools">
          <el-select v-model="statusFilter" size="small" style="width: 120px;" @change="onFilterChange">
            <el-option v-for="item in STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button size="small" @click="load">刷新</el-button>
        </div>
      </div>
    </template>
    <el-table :data="list" empty-text="暂无新单位申请">
      <el-table-column type="expand" width="44">
        <template #default="{ row }">
          <div class="approval-history">
            <div class="history-title">审批记录</div>
            <el-table v-if="row.approvals?.length" :data="row.approvals" size="small">
              <el-table-column prop="action" label="动作" width="140" />
              <el-table-column prop="operator" label="审批人" width="140" />
              <el-table-column prop="time" label="时间" width="180" />
              <el-table-column prop="note" label="说明" min-width="200" />
            </el-table>
            <span v-else class="muted">暂无审批记录</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="申请人" min-width="140">
        <template #default="{ row }">
          <div class="primary">{{ row.name }}</div>
          <div class="sub">{{ row.identityName || IDENTITIES[row.identity] || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="拟创建单位" min-width="170">
        <template #default="{ row }">
          <div class="primary">{{ row.requestedUnitName || row.unitName || '—' }}</div>
          <div class="sub">{{ row.unitMode === 'NEW' ? '新单位（其他）' : '已有单位' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="学号 / 工号" min-width="120">
        <template #default="{ row }">{{ row.studentNo || row.teacherNo || '—' }}</template>
      </el-table-column>
      <el-table-column prop="submittedAt" label="申请时间" width="170" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="APPLICATION_STATUS_TAG[row.status] || 'info'" size="small">
            {{ APPLICATION_STATUS[row.status] || row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="note" label="申请说明 / 审批原因" min-width="150" show-overflow-tooltip />
      <el-table-column label="操作" width="190">
        <template #default="{ row }">
          <div v-if="row.status === 'PENDING'" class="op-btns">
            <el-button type="success" size="small" :disabled="submitting" @click="openReview(row, 'APPROVE')">通过并创建单位</el-button>
            <el-button type="danger" size="small" :disabled="submitting" @click="openReview(row, 'REJECT')">拒绝</el-button>
          </div>
          <span v-else class="done">已处理</span>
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

  <el-dialog v-model="reviewVisible" :title="action === 'APPROVE' ? '通过并创建新单位' : '拒绝新单位申请'" width="min(500px, 94vw)" :close-on-click-modal="!submitting">
    <template v-if="current">
      <el-descriptions :column="1" size="small" border class="review-info">
        <el-descriptions-item label="申请人">{{ current.name }}</el-descriptions-item>
        <el-descriptions-item label="申请身份">{{ current.identityName || current.identity }}</el-descriptions-item>
        <el-descriptions-item v-if="current.studentNo" label="学号">{{ current.studentNo }}</el-descriptions-item>
        <el-descriptions-item v-if="current.teacherNo" label="工号">{{ current.teacherNo }}</el-descriptions-item>
        <el-descriptions-item label="拟创建单位">{{ current.requestedUnitName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="申请说明">{{ current.note || '—' }}</el-descriptions-item>
      </el-descriptions>
      <template v-if="action === 'APPROVE'">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="批准后将创建该单位并任命首位申请人为单位管理员，同时由后端统一生成登录账号；申请人可在登录页「查询申请结果」查看账号与初始密码。"
          class="mb"
        />
        <div class="field-label">单位名称（必填，不能与已有单位重名）</div>
        <el-input v-model="unitName" maxlength="100" show-word-limit placeholder="请确认或修改要创建的单位名称" />
        <div class="field-label" style="margin-top: 12px;">审批说明（可选）</div>
        <el-input v-model="note" type="textarea" maxlength="500" show-word-limit :rows="3" />
      </template>
      <template v-else>
        <el-input v-model="note" type="textarea" maxlength="500" show-word-limit :rows="3" placeholder="请填写拒绝原因（必填）" />
      </template>
    </template>
    <template #footer>
      <div class="dialog-actions">
        <el-button :disabled="submitting" @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onReview">确认</el-button>
      </div>
    </template>
  </el-dialog>

  <el-dialog v-model="resultVisible" title="处理完成" width="min(460px, 94vw)">
    <el-alert type="success" :closable="false" show-icon :title="resultMessage" />
    <template #footer>
      <el-button type="primary" @click="resultVisible = false">知道了</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.header { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.title { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 3px; }
.tools { display: flex; align-items: center; gap: 8px; }
.primary { font-weight: 600; }
.sub-line { color: var(--faint); font-size: 12px; margin-top: 2px; }
.op-btns { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.op-btns .el-button + .el-button { margin-left: 0; }
.pager { margin-top: 14px; justify-content: flex-end; }
.mb { margin-bottom: 12px; }
.field-label { font-size: 13px; color: var(--muted); margin-bottom: 6px; }
.approval-history { padding: 8px 20px 12px 48px; background: #faf8f3; }
.review-info { margin-bottom: 12px; }
.history-title { font-weight: 600; margin-bottom: 6px; }
.done, .muted { color: var(--faint); font-size: 13px; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
</style>
