<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { IDENTITIES } from '@/utils/dict'
import { roleCombinationError, roleDisabled } from '@/utils/roles'
import { getSession } from '@/utils/session'

const saving = ref(false)
const {
  loading,
  data: pageData,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState({ records: [], total: 0 })
// 模板继续用 list/total；失败时保留上一次成功的数据
const list = computed(() => pageData.value?.records || [])
const total = computed(() => pageData.value?.total || 0)
const page = ref(1)
const size = ref(10)
const keyword = ref('')
const statusFilter = ref('')
const roleVisible = ref(false)
const form = reactive({ accountId: '', name: '', roles: [], status: 'ENABLED' })
const formRow = ref(null)
const originalRoles = ref([])
const ALL_ROLES = Object.keys(IDENTITIES)

const roleError = computed(() => roleCombinationError(form.roles))
const currentAccountId = computed(() => getSession()?.accountId || '')
const isSelf = computed(() => !!form.accountId && form.accountId === currentAccountId.value)

function classNamesOf(row) {
  const raw = row?.classNames || row?.classes || row?.className
  if (!raw) return []
  if (Array.isArray(raw)) {
    return raw.map((item) => (typeof item === 'string' ? item : (item?.name || item?.className || ''))).filter(Boolean)
  }
  return [String(raw)]
}

// 教师/学生角色被移除或账号停用时，可能影响班级负责关系与成员名单，保存前提示
const classImpactText = computed(() => {
  const hadTeachingRole = originalRoles.value.includes('TEACHER') || originalRoles.value.includes('STUDENT')
  if (!hadTeachingRole) return ''
  const keepsTeachingRole = form.roles.includes('TEACHER') || form.roles.includes('STUDENT')
  const disabled = form.status === 'DISABLED'
  if (!disabled && keepsTeachingRole) return ''
  const names = classNamesOf(formRow.value)
  const scope = names.length ? `该账号关联班级：${names.join('、')}。` : '该账号已关联教学班级或成员关系。'
  const reason = disabled ? '停用账号后' : '移除教师/学生角色后'
  return `${scope}${reason}，班级负责教师或成员名单可能受影响，请先确认班级已交接。`
})

function load() {
  return run(async ({ silent }) => {
    const data = await adminApi.accounts({
      keyword: keyword.value.trim(),
      status: statusFilter.value,
      page: page.value,
      size: size.value
    }, { silent })
    return { records: data.records || [], total: data.total || 0 }
  })
}

function onSearch() {
  page.value = 1
  load()
}

function onStatusChange() {
  page.value = 1
  load()
}

function onSizeChange(value) {
  size.value = value
  page.value = 1
  load()
}

function openRole(row) {
  if (saving.value) return
  Object.assign(form, { accountId: row.id, name: row.name, roles: [...(row.roles || [])], status: row.status })
  formRow.value = row
  originalRoles.value = [...(row.roles || [])]
  roleVisible.value = true
}

function isRoleDisabled(role) {
  return roleDisabled(role, form.roles)
}

async function onSave() {
  if (saving.value) return
  if (form.roles.length === 0) {
    ElMessage.warning('账号至少要有一个角色')
    return
  }
  if (roleError.value) {
    ElMessage.warning(roleError.value)
    return
  }
  if (classImpactText.value) {
    try {
      await ElMessageBox.confirm(classImpactText.value, '角色变更可能影响班级', {
        type: 'warning',
        confirmButtonText: '仍要保存',
        cancelButtonText: '取消'
      })
    } catch (e) { return }
  }
  saving.value = true
  try {
    await adminApi.updateRoles({
      accountId: form.accountId,
      roles: form.roles,
      status: form.status,
      reason: '手动调整'
    })
    roleVisible.value = false
    ElMessage.success('已保存')
    page.value = 1
    await load()
  } catch (e) {
    // 错误已由拦截器提示，保留弹窗方便修改后重试
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <span class="title">账号列表</span>
        <div class="tools">
          <el-input
            v-model="keyword"
            size="small"
            clearable
            placeholder="账号 / 姓名"
            style="width: 170px;"
            @keyup.enter="onSearch"
            @clear="onSearch"
          />
          <el-select v-model="statusFilter" size="small" style="width: 110px;" @change="onStatusChange">
            <el-option label="全部状态" value="" />
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
          <el-button size="small" @click="onSearch">搜索</el-button>
          <el-button size="small" @click="load">刷新</el-button>
        </div>
      </div>
    </template>
    <div class="mobile-hint">表格较宽，左右滑动可查看完整内容与操作按钮</div>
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
      <el-table-column prop="account" label="账号" width="140" />
      <el-table-column prop="name" label="姓名" width="100" />
      <el-table-column prop="unit" label="单位" width="120" />
      <el-table-column label="角色" min-width="200">
        <template #default="{ row }">
          <el-tag v-for="r in row.roles" :key="r" size="small" class="mr">{{ IDENTITIES[r] || r }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'danger'" size="small">{{ row.status === 'ENABLED' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="130">
        <template #default="{ row }">
          <el-button link type="primary" size="small" :disabled="saving" @click="openRole(row)">角色设置</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="load"
        @size-change="onSizeChange"
      />
    </div>
    </template>
  </el-card>

  <el-dialog
    v-model="roleVisible"
    :title="'角色和状态：' + form.name"
    width="min(480px, 94vw)"
    :close-on-click-modal="!saving"
  >
    <el-form label-width="90px">
      <el-form-item label="角色">
        <el-checkbox-group v-model="form.roles">
          <el-checkbox v-for="r in ALL_ROLES" :key="r" :value="r" :disabled="isRoleDisabled(r)">
            {{ IDENTITIES[r] }}
          </el-checkbox>
        </el-checkbox-group>
        <el-alert v-if="roleError" :title="roleError" type="warning" :closable="false" show-icon class="role-alert" />
        <el-alert v-if="classImpactText" :title="classImpactText" type="error" :closable="false" show-icon class="role-alert" />
      </el-form-item>
      <el-form-item label="状态">
        <el-radio-group v-model="form.status">
          <el-radio value="ENABLED">启用</el-radio>
          <el-radio value="DISABLED">停用</el-radio>
        </el-radio-group>
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="dialog-actions">
        <el-button :disabled="saving" @click="roleVisible = false">取消</el-button>
        <el-tooltip v-if="isSelf" content="自己的角色由其他管理员修改" placement="top">
          <span><el-button type="primary" disabled>保存</el-button></span>
        </el-tooltip>
        <el-button v-else type="primary" :loading="saving" @click="onSave">保存</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.header { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.tools { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mr { margin-right: 6px; }
.role-alert { margin-top: 8px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; overflow-x: auto; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
.mobile-hint { display: none; }
@media (max-width: 600px) { .mobile-hint { display: block; margin-bottom: 8px; color: var(--faint); font-size: 12px; } }
</style>
