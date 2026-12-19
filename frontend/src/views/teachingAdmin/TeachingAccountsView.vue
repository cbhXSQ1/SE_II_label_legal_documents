<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teachingAdminApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { IDENTITIES } from '@/utils/dict'

const PAGE_SIZE = 20

const {
  loading,
  data: pageData,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState({ records: [], total: 0 })
// 失败时保留上次成功的数据，不清空成“暂无账号”
const list = computed(() => pageData.value?.records || [])
const total = computed(() => pageData.value?.total || 0)
const page = ref(1)

const resettingId = ref('')
const passwordVisible = ref(false)
const passwordInfo = ref({ accountId: '', name: '', account: '', password: '' })
const copied = ref(false)

function load() {
  return run(async ({ silent }) => {
    const data = await teachingAdminApi.accounts({ page: page.value, size: PAGE_SIZE }, { silent })
    return { records: data.records || [], total: data.total || 0 }
  })
}

function onPageChange(p) {
  page.value = p
  load()
}

async function onResetPassword(row) {
  if (resettingId.value) return
  try {
    await ElMessageBox.confirm(
      `确认重置「${row.name}（${row.account}）」的密码？重置后旧密码立即失效，临时密码只展示一次。`,
      '重置密码',
      { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  resettingId.value = row.id
  try {
    const result = await teachingAdminApi.resetPassword({ accountId: row.id })
    const password = result?.temporaryPassword || result?.initialPassword || result?.password
      || (typeof result === 'string' ? result : '')
    copied.value = false
    if (!password) {
      ElMessage.warning('密码已重置，但后端未返回临时密码，请联系账号本人通过找回流程处理')
      return
    }
    passwordInfo.value = { accountId: row.id, name: row.name, account: row.account, password }
    passwordVisible.value = true
    ElMessage.success('密码已重置，请立即转交临时密码')
  } catch (e) { /* 拦截器已提示 */ } finally {
    resettingId.value = ''
  }
}

async function copyPassword() {
  const text = passwordInfo.value.password
  if (!text) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const input = document.createElement('textarea')
      input.value = text
      document.body.appendChild(input)
      input.select()
      document.execCommand('copy')
      input.remove()
    }
    copied.value = true
    ElMessage.success('临时密码已复制')
  } catch (e) {
    ElMessage.warning('复制失败，请手动选择密码文本复制')
  }
}

function clearPassword() {
  passwordInfo.value = { accountId: '', name: '', account: '', password: '' }
  copied.value = false
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">教学系统账号</span></template>
    <LoadError
      v-if="loadError"
      :message="loadError"
      :retrying="loading"
      @retry="load"
    />
    <LoadError
      v-else-if="refreshWarning"
      variant="warning"
      :message="refreshWarning"
      :retrying="loading"
      retry-text="重新加载"
      @retry="load"
    />
    <template v-if="!loadError">
    <el-table :data="list" empty-text="暂无账号">
      <el-table-column prop="account" label="账号" width="128" show-overflow-tooltip />
      <el-table-column prop="name" label="姓名" width="96" show-overflow-tooltip />
      <el-table-column label="身份" width="110">
        <template #default="{ row }">{{ IDENTITIES[row.identity] || row.identity }}</template>
      </el-table-column>
      <el-table-column prop="className" label="班级" min-width="136" show-overflow-tooltip />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'danger'" size="small">{{ row.status === 'ENABLED' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="104" fixed="right">
        <template #default="{ row }">
          <el-button
            link
            type="primary"
            size="small"
            :loading="resettingId === row.id"
            :disabled="!!resettingId && resettingId !== row.id"
            @click="onResetPassword(row)"
          >重置密码</el-button>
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
    </template>
  </el-card>

  <el-dialog
    v-model="passwordVisible"
    title="临时密码（仅显示一次）"
    width="min(520px, 94vw)"
    :close-on-click-modal="false"
    @closed="clearPassword"
  >
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      title="临时密码只在本窗口展示一次，关闭后无法再次查看，请立即转交账号本人并提醒其登录后修改密码。"
      class="mb"
    />
    <el-descriptions :column="1" border>
      <el-descriptions-item label="账号">{{ passwordInfo.account || '—' }}</el-descriptions-item>
      <el-descriptions-item label="姓名">{{ passwordInfo.name || '—' }}</el-descriptions-item>
      <el-descriptions-item label="临时密码">
        <span class="password-text">{{ passwordInfo.password }}</span>
      </el-descriptions-item>
    </el-descriptions>
    <template #footer>
      <el-button @click="copyPassword">{{ copied ? '已复制' : '复制密码' }}</el-button>
      <el-button type="primary" @click="passwordVisible = false">我已记录，关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }
.mb { margin-bottom: 12px; }
.password-text { font-family: Consolas, Monaco, monospace; font-size: 18px; letter-spacing: 1px; font-weight: 600; }
</style>
