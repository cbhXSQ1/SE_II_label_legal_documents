<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { authApi, guideApi } from '@/api'
import { SYSTEMS, IDENTITIES, IDENTITY_SYSTEM } from '@/utils/dict'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const form = reactive({ account: '', password: '' })
const loading = ref(false)

async function onLogin() {
  if (!form.account || !form.password) {
    ElMessage.warning('请输入账号和密码')
    return
  }
  loading.value = true
  try {
    const data = await auth.login(form.account, form.password)
    if (data.single) {
      router.push(route.query.redirect || '/')
    } else {
      router.push({ path: '/select', query: route.query.redirect ? { redirect: route.query.redirect } : {} })
    }
  } catch (e) {
    // 错误信息已由拦截器提示
  } finally {
    loading.value = false
  }
}

const applyVisible = ref(false)
const emptyApplyForm = () => ({ name: '', unit: '', account: '', system: '', identity: '', studentNo: '', teacherNo: '', note: '' })
const applyForm = reactive(emptyApplyForm())
const availableIdentities = computed(() => Object.keys(IDENTITY_SYSTEM).filter((id) => !applyForm.system || IDENTITY_SYSTEM[id] === applyForm.system))
const applying = ref(false)
const appliedApplicationId = ref('')
const appliedVisible = ref(false)
const queryVisible = ref(false)
const queryLoading = ref(false)
const queryForm = reactive({ applicationId: '', account: '' })
const queryResult = ref(null)
const STATUS_TEXT = { PENDING: '待审批', APPROVED: '已通过', REJECTED: '已拒绝', RETURNED: '已退回补充' }

function statusText(status) {
  return STATUS_TEXT[status] || status || '—'
}

// 登录方式：审批通过后用申请账号从登录页进入；后端未返回时兜底提示。
function loginWay(result) {
  if (!result) return '—'
  const url = result.loginUrl || '/login'
  if (result.status === 'APPROVED') {
    return `使用账号 ${result.account || '（见申请）'} 在本系统登录页登录（${url}）`
  }
  return `审批通过后使用账号 ${result.account || '（见申请）'} 在登录页登录（${url}）`
}

function systemIdentityText(result) {
  if (!result) return '—'
  const systemName = result.systemName || SYSTEMS[result.system] || result.system || '—'
  const identityName = result.identityName || IDENTITIES[result.identity] || result.identity || '—'
  return `${systemName} · ${identityName}`
}

async function copyText(text) {
  const value = String(text || '')
  if (!value) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(value)
    } else {
      const input = document.createElement('textarea')
      input.value = value
      document.body.appendChild(input)
      input.select()
      document.execCommand('copy')
      input.remove()
    }
    ElMessage.success('申请编号已复制')
  } catch (e) {
    ElMessage.warning('复制失败，请手动复制：' + value)
  }
}

async function onQueryApplication() {
  if (!queryForm.applicationId.trim() && !queryForm.account.trim()) {
    ElMessage.warning('请输入申请编号或登录账号')
    return
  }
  queryLoading.value = true
  queryResult.value = null
  try {
    queryResult.value = await authApi.applicationStatus({
      applicationId: queryForm.applicationId.trim() || undefined,
      account: queryForm.account.trim() || undefined
    })
  } catch (e) { /* 拦截器已提示 */ } finally {
    queryLoading.value = false
  }
}
onMounted(() => {
  if (route.query.expired) {
    ElMessage.error('登录已失效，请重新登录')
  }
  loadCurrentGuide()
})

// 当前指南版本：登录前即可读取；失败只提示“暂不可用”，不阻塞登录
const guideVersion = ref('')
const guideState = ref('loading')
async function loadCurrentGuide() {
  try {
    const current = await guideApi.current()
    if (current && current.version) {
      guideVersion.value = current.version
      guideState.value = 'ready'
    } else {
      guideState.value = 'unavailable'
    }
  } catch (e) {
    guideState.value = 'unavailable'
  }
}
const guideSubtitle = computed(() => {
  if (guideState.value === 'ready') return `当前指南版本 ${guideVersion.value}`
  if (guideState.value === 'loading') return '正在读取指南版本…'
  return '指南版本信息暂不可用'
})

function openApply() {
  Object.assign(applyForm, emptyApplyForm())
  applyVisible.value = true
}

function onApplySystemChange() {
  applyForm.identity = ''
  applyForm.studentNo = ''
  applyForm.teacherNo = ''
}

function onApplyIdentityChange() {
  if (applyForm.identity !== 'STUDENT') applyForm.studentNo = ''
  if (applyForm.identity !== 'TEACHER') applyForm.teacherNo = ''
}

const ACCOUNT_PATTERN = /^[A-Za-z0-9_.-]{3,64}$/

function validateApply() {
  const name = (applyForm.name || '').trim()
  const unit = (applyForm.unit || '').trim()
  const account = (applyForm.account || '').trim()
  const studentNo = (applyForm.studentNo || '').trim()
  const teacherNo = (applyForm.teacherNo || '').trim()
  const note = (applyForm.note || '').trim()
  if (!name) return '请填写姓名'
  if (name.length > 50) return '姓名不能超过 50 个字符'
  if (!unit) return '请填写单位'
  if (unit.length > 100) return '单位不能超过 100 个字符'
  if (note.length > 500) return '说明不能超过 500 个字符'
  if (!applyForm.system) return '请选择申请系统'
  if (!applyForm.identity) return '请选择申请身份'
  if (IDENTITY_SYSTEM[applyForm.identity] !== applyForm.system) return '所选身份不属于申请的系统'
  if (account && !ACCOUNT_PATTERN.test(account)) return '登录账号需为 3-64 位字母、数字、下划线、点或短横线'
  if (studentNo && !/^[A-Za-z0-9_-]{1,64}$/.test(studentNo)) return '学号格式不正确'
  if (teacherNo && !/^[A-Za-z0-9_-]{1,64}$/.test(teacherNo)) return '工号格式不正确'
  if (!account) {
    if (applyForm.identity === 'STUDENT' && !studentNo) return '请填写学号或登录账号'
    if (applyForm.identity === 'TEACHER' && !teacherNo) return '请填写工号或登录账号'
    if (applyForm.identity !== 'STUDENT' && applyForm.identity !== 'TEACHER') return '请填写登录账号'
  }
  return ''
}

async function onSubmitApply() {
  if (applying.value) return
  const error = validateApply()
  if (error) {
    ElMessage.warning(error)
    return
  }
  applying.value = true
  try {
    Object.assign(applyForm, {
      name: applyForm.name.trim(),
      unit: applyForm.unit.trim(),
      account: (applyForm.account || '').trim(),
      studentNo: (applyForm.studentNo || '').trim(),
      teacherNo: (applyForm.teacherNo || '').trim(),
      note: (applyForm.note || '').trim()
    })
    const created = await authApi.apply({ ...applyForm })
    ElMessage.success('申请已提交，等待审批')
    applyVisible.value = false
    Object.assign(applyForm, emptyApplyForm())
    if (created?.applicationId) {
      appliedApplicationId.value = created.applicationId
      appliedVisible.value = true
    }
  } catch (e) {
    // 拦截器已提示，保留弹窗便于修改后重新提交
  } finally {
    applying.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <el-card class="login-card">
      <div class="title">法律论证标注与教学支持系统</div>
      <div class="subtitle">{{ guideSubtitle }}</div>
      <el-form label-position="top" @keyup.enter="onLogin">
        <el-form-item label="账号">
          <el-input v-model="form.account" placeholder="请输入账号" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" />
        </el-form-item>
        <el-button type="primary" class="w-full" :loading="loading" @click="onLogin">登录</el-button>
      </el-form>
      <div class="foot">
        <el-link type="primary" underline="never" @click="openApply">申请账号</el-link>
        <el-link type="primary" underline="never" @click="queryVisible = true">查询申请结果</el-link>
        <span class="hint">请使用系统分配的账号登录</span>
      </div>
    </el-card>

    <el-dialog v-model="applyVisible" title="申请账号" width="min(460px, 94vw)" :close-on-click-modal="!applying">
      <el-form label-width="90px">
        <el-form-item label="姓名"><el-input v-model="applyForm.name" maxlength="50" show-word-limit /></el-form-item>
        <el-form-item label="单位"><el-input v-model="applyForm.unit" maxlength="100" show-word-limit /></el-form-item>
        <el-form-item label="登录账号">
          <el-input v-model="applyForm.account" maxlength="64" show-word-limit placeholder="可选，留空则按学号/工号生成" />
        </el-form-item>
        <el-form-item label="申请系统">
          <el-select v-model="applyForm.system" style="width: 100%;" @change="onApplySystemChange">
            <el-option v-for="(name, key) in SYSTEMS" :key="key" :label="name" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="申请身份">
          <el-select v-model="applyForm.identity" style="width: 100%;" placeholder="选择身份" @change="onApplyIdentityChange">
            <el-option v-for="id in availableIdentities" :key="id" :label="IDENTITIES[id]" :value="id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="applyForm.identity === 'STUDENT'" label="学号">
          <el-input v-model="applyForm.studentNo" maxlength="64" placeholder="学号或登录账号至少填写一项" />
        </el-form-item>
        <el-form-item v-if="applyForm.identity === 'TEACHER'" label="工号">
          <el-input v-model="applyForm.teacherNo" maxlength="64" placeholder="工号或登录账号至少填写一项" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="applyForm.note" type="textarea" maxlength="500" show-word-limit :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-actions">
          <el-button :disabled="applying" @click="applyVisible = false">取消</el-button>
          <el-button type="primary" :loading="applying" @click="onSubmitApply">提交</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="appliedVisible" title="申请已提交" width="min(460px, 94vw)">
      <el-alert type="success" :closable="false" show-icon title="请保存申请编号，用于查询审批结果" />
      <div class="apply-id">
        <span class="apply-id-label">申请编号</span>
        <el-input :model-value="appliedApplicationId" readonly />
        <el-button type="primary" plain @click="copyText(appliedApplicationId)">复制</el-button>
      </div>
      <div class="hint-line">审批进度可在登录页“查询申请结果”中用申请编号或登录账号查询。</div>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="appliedVisible = false">关闭</el-button>
          <el-button type="primary" @click="queryForm.applicationId = appliedApplicationId; queryForm.account = ''; appliedVisible = false; queryVisible = true">
            去查询
          </el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="queryVisible" title="查询申请结果" width="min(460px, 94vw)">
      <el-form label-width="90px">
        <el-form-item label="申请编号">
          <el-input v-model="queryForm.applicationId" placeholder="申请时返回的编号" />
        </el-form-item>
        <el-form-item label="登录账号">
          <el-input v-model="queryForm.account" placeholder="或填写申请时使用的登录账号" />
        </el-form-item>
      </el-form>
      <el-alert
        v-if="queryResult"
        type="success"
        :closable="false"
        show-icon
        :title="'申请状态：' + statusText(queryResult.status)"
      >
        <div class="result-line">申请编号：{{ queryResult.applicationId || queryResult.id || '—' }}</div>
        <div class="result-line">申请账号：{{ queryResult.account || '—' }}</div>
        <div class="result-line">申请人：{{ queryResult.name || '—' }}</div>
        <div class="result-line">申请系统与身份：{{ systemIdentityText(queryResult) }}</div>
        <div class="result-line">申请时间：{{ queryResult.submittedAt || queryResult.appliedAt || '—' }}</div>
        <div class="result-line">审批说明：{{ queryResult.reason || '暂无审批说明' }}</div>
        <div class="result-line">登录方式：{{ loginWay(queryResult) }}</div>
      </el-alert>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="queryVisible = false">关闭</el-button>
          <el-button type="primary" :loading="queryLoading" @click="onQueryApplication">查询</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.login-page { height: 100%; display: flex; align-items: center; justify-content: center;
  background: radial-gradient(1100px 600px at 18% 8%, #2b4a72 0%, transparent 55%),
              radial-gradient(900px 500px at 85% 90%, #1e4b8f 0%, transparent 55%),
              linear-gradient(135deg, #16202e 0%, #1f4f8a 55%, #409eff 100%); }
.login-card { width: 400px; border-radius: 14px; padding: 20px 16px; box-shadow: 0 18px 44px rgba(0, 21, 41, .30); }
.title { font-size: 20px; font-weight: 700; text-align: center; color: #1f2d3d; }
.subtitle { text-align: center; color: #909399; font-size: 13px; margin: 8px 0 22px; }
.w-full { width: 100%; }
.foot { margin-top: 14px; display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 6px 12px; }
.foot :deep(.el-link) { white-space: nowrap; }
.hint { flex: 1 1 100%; font-size: 12px; color: #c0c4cc; }
.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
.apply-id { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.apply-id-label { flex: none; color: #606266; font-size: 13px; }
.hint-line { margin-top: 8px; color: #909399; font-size: 12px; }
.result-line { line-height: 1.9; word-break: break-all; }
</style>
