<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { authApi } from '@/api'
import { SYSTEMS, IDENTITIES, IDENTITY_SYSTEM } from '@/utils/dict'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const form = reactive({ account: '', password: '' })
const loading = ref(false)
const mobileLoginOpen = ref(false)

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
const unitOptions = ref([])
const unitsLoading = ref(false)
const emptyApplyForm = () => ({
  name: '', unitId: '', unitMode: 'EXISTING', newUnitName: '', system: '', identity: '',
  studentNo: '', teacherNo: '', note: ''
})
const applyForm = reactive(emptyApplyForm())
const availableIdentities = computed(() => Object.keys(IDENTITY_SYSTEM)
  .filter((id) => id !== 'ADMIN' && id !== 'TEACHING_ADMIN' && id !== 'UNIT_ADMIN'))
const applying = ref(false)
const appliedApplicationId = ref('')
const appliedName = ref('')
const appliedRouteHint = ref('')
const appliedVisible = ref(false)
const queryVisible = ref(false)
const queryLoading = ref(false)
const queryForm = reactive({ applicationId: '', name: '' })
const queryResult = ref(null)
const STATUS_TEXT = { PENDING: '待审批', APPROVED: '已通过', REJECTED: '已拒绝', RETURNED: '已退回补充' }

function statusText(status) {
  return STATUS_TEXT[status] || status || '—'
}

// 登录方式：审批通过后用申请账号从登录页进入；后端未返回时兜底提示。
function loginWay(result) {
  if (!result) return '—'
  const url = result.loginUrl || '/login'
  const account = result.generatedAccount || result.account || '（审批通过后由系统生成）'
  if (result.status === 'APPROVED') {
    return `使用账号 ${account} 在本系统登录页登录（${url}）`
  }
  return `审批通过后使用系统生成的账号在登录页登录（${url}）`
}

function systemIdentityText(result) {
  if (!result) return '—'
  const systemName = result.systemName || SYSTEMS[result.system] || result.system || '—'
  const identityName = result.identityName || IDENTITIES[result.identity] || result.identity || '—'
  return `${systemName} · ${identityName}`
}

async function copyText(text, label = '内容') {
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
    ElMessage.success(`${label}已复制`)
  } catch (e) {
    ElMessage.warning('复制失败，请手动复制：' + value)
  }
}

async function onQueryApplication() {
  const applicationId = queryForm.applicationId.trim()
  const name = queryForm.name.trim()
  if (!applicationId || !name) {
    ElMessage.warning('请输入申请编号和姓名')
    return
  }
  queryLoading.value = true
  queryResult.value = null
  try {
    queryResult.value = await authApi.applicationStatus({ applicationId, name })
  } catch (e) { /* 拦截器已提示 */ } finally {
    queryLoading.value = false
  }
}
onMounted(() => {
  // 登录页固定为视口大小，禁止外层页面随滚轮/触控板滚动或回弹
  document.body.classList.add('login-lock')
  loadUnits()
  if (route.query.expired) {
    ElMessage.error('登录已失效，请重新登录')
    // 提示一次后清掉 expired 参数，避免刷新页面时重复弹出
    const { expired, ...rest } = route.query
    router.replace({ path: route.path, query: rest })
  }
})
onBeforeUnmount(() => {
  document.body.classList.remove('login-lock')
})

async function loadUnits() {
  if (unitsLoading.value) return
  unitsLoading.value = true
  try {
    const list = await authApi.units()
    unitOptions.value = Array.isArray(list) ? list : []
  } catch (e) {
    unitOptions.value = []
  } finally {
    unitsLoading.value = false
  }
}

function openApply() {
  Object.assign(applyForm, emptyApplyForm())
  applyVisible.value = true
  loadUnits()
}

function onApplyUnitChange(value) {
  if (value === '__OTHER__') {
    applyForm.unitMode = 'NEW'
    applyForm.unitId = '__OTHER__'
  } else {
    applyForm.unitMode = 'EXISTING'
    applyForm.newUnitName = ''
  }
}

function onApplyIdentityChange() {
  // 身份决定所属系统，申请时不再让用户重复选择系统
  applyForm.system = IDENTITY_SYSTEM[applyForm.identity] || ''
  if (applyForm.identity !== 'STUDENT') applyForm.studentNo = ''
  if (applyForm.identity !== 'TEACHER') applyForm.teacherNo = ''
}

function validateApply() {
  const name = (applyForm.name || '').trim()
  const isNewUnit = applyForm.unitId === '__OTHER__'
  const newUnitName = (applyForm.newUnitName || '').trim()
  const studentNo = (applyForm.studentNo || '').trim()
  const teacherNo = (applyForm.teacherNo || '').trim()
  const note = (applyForm.note || '').trim()
  if (!name) return '请填写姓名'
  if (name.length > 50) return '姓名不能超过 50 个字符'
  if (isNewUnit) {
    if (!newUnitName) return '请填写新单位名称'
    if (newUnitName.length > 100) return '单位名称不能超过 100 个字符'
  } else if (!applyForm.unitId) {
    return '请选择单位'
  }
  if (note.length > 500) return '说明不能超过 500 个字符'
  if (!applyForm.identity) return '请选择申请身份'
  applyForm.system = IDENTITY_SYSTEM[applyForm.identity] || ''
  if (!applyForm.system) return '请选择申请身份'
  if (studentNo && !/^[A-Za-z0-9_-]{1,64}$/.test(studentNo)) return '学号格式不正确'
  if (teacherNo && !/^[A-Za-z0-9_-]{1,64}$/.test(teacherNo)) return '工号格式不正确'
  if (applyForm.identity === 'STUDENT' && !studentNo) return '请填写学号'
  if (applyForm.identity === 'TEACHER' && !teacherNo) return '请填写工号'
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
    const isNewUnit = applyForm.unitId === '__OTHER__'
    const selectedUnit = unitOptions.value.find((unit) => unit.unitId === applyForm.unitId)
    const newUnitName = (applyForm.newUnitName || '').trim()
    const payload = {
      name: applyForm.name.trim(),
      unit: isNewUnit ? newUnitName : (selectedUnit?.name || ''),
      unitMode: isNewUnit ? 'NEW' : 'EXISTING',
      unitId: isNewUnit ? null : applyForm.unitId,
      newUnitName: isNewUnit ? newUnitName : null,
      system: IDENTITY_SYSTEM[applyForm.identity] || '',
      identity: applyForm.identity,
      studentNo: (applyForm.studentNo || '').trim() || null,
      teacherNo: (applyForm.teacherNo || '').trim() || null,
      note: (applyForm.note || '').trim() || null
    }
    const created = await authApi.apply(payload)
    ElMessage.success('申请已提交，等待审批')
    applyVisible.value = false
    Object.assign(applyForm, emptyApplyForm())
    if (created?.applicationId) {
      appliedApplicationId.value = created.applicationId
      appliedName.value = payload.name
      appliedRouteHint.value = created.approverHint || ''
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
    <aside class="brand-panel">
      <div class="orb orb-a"></div>
      <div class="orb orb-b"></div>

      <div class="brand-top">
        <div class="brand-mark">法</div>
        <div class="brand-name">法律论证标注与教学支持系统</div>
      </div>

      <div class="brand-copy">
        <div class="brand-eyebrow reveal" style="--i: 1">LEGAL ARGUMENTATION</div>
        <h1 class="brand-title reveal" style="--i: 2">把裁判理由<br />拆成可验证的论证</h1>
        <p class="brand-desc reveal" style="--i: 3">
          切分 · 要素 · 关系 · 图示<br />
          一条从文书标注到教学反馈的完整链路。
        </p>
      </div>

      <div class="brand-foot reveal" style="--i: 4">
        <span>多版本指南 · 按任务选择版本</span>
        <span>标注 / 裁定 / 教学</span>
      </div>
    </aside>

    <main class="form-panel" :class="{ 'mobile-login-open': mobileLoginOpen }">
      <div class="mobile-entry">
        <div class="mobile-actions">
          <el-button type="primary" size="large" class="mobile-action-btn mobile-login-btn" @click="mobileLoginOpen = true">登录</el-button>
          <el-button size="large" class="mobile-action-btn mobile-register-btn" @click="openApply">申请账号</el-button>
        </div>
        <div class="mobile-query">
          <el-link underline="never" @click="queryVisible = true">查询申请结果</el-link>
        </div>
      </div>
      <div class="form-wrap reveal" style="--i: 1">
        <div class="form-head">
          <el-link class="mobile-back" type="primary" underline="never" @click="mobileLoginOpen = false">← 返回</el-link>
          <div class="form-title">登录</div>
          <div class="form-sub">使用系统分配的账号进入工作台</div>
        </div>
        <el-form label-position="top" @keyup.enter="onLogin">
          <el-form-item label="账号">
            <el-input v-model="form.account" size="large" placeholder="请输入账号" />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="form.password" size="large" type="password" show-password placeholder="请输入密码" />
          </el-form-item>
          <el-button type="primary" size="large" class="w-full login-btn" :loading="loading" @click="onLogin">登录</el-button>
        </el-form>
        <div class="foot">
          <span class="hint">请使用系统分配的账号登录</span>
          <div class="form-query">
            <el-link underline="never" @click="queryVisible = true">查询申请结果</el-link>
          </div>
        </div>
      </div>
    </main>

    <el-dialog v-model="applyVisible" title="申请账号" width="min(460px, 94vw)" :close-on-click-modal="!applying">
      <div class="apply-tip">
        提交后由对应管理员审批：已有单位由该单位管理员审批；选择“其他”时由总管理员审批并决定是否创建新单位。<br />
        登录账号由系统在审批通过时统一生成，可在「查询申请结果」中查看。
      </div>
      <el-form label-width="96px">
        <el-form-item label="姓名"><el-input v-model="applyForm.name" maxlength="50" show-word-limit /></el-form-item>
        <el-form-item label="单位">
          <el-select
            v-model="applyForm.unitId"
            filterable
            :loading="unitsLoading"
            style="width: 100%;"
            placeholder="请选择单位"
            @change="onApplyUnitChange"
          >
            <el-option v-for="unit in unitOptions" :key="unit.unitId" :label="unit.name" :value="unit.unitId" />
            <el-option label="其他（申请创建新单位）" value="__OTHER__" />
          </el-select>
          <div class="field-hint">单位必填；若目录中没有您所在单位，请选择“其他”并填写新单位名称</div>
        </el-form-item>
        <el-form-item v-if="applyForm.unitId === '__OTHER__'" label="新单位名称">
          <el-input v-model="applyForm.newUnitName" maxlength="100" show-word-limit placeholder="请填写拟申请创建的新单位名称" />
        </el-form-item>
        <el-form-item label="申请身份">
          <el-select v-model="applyForm.identity" style="width: 100%;" placeholder="请选择身份" @change="onApplyIdentityChange">
            <el-option
              v-for="id in availableIdentities"
              :key="id"
              :label="IDENTITIES[id] + '（' + SYSTEMS[IDENTITY_SYSTEM[id]] + '）'"
              :value="id"
            />
          </el-select>
          <div class="field-hint">身份对应所属系统（普通标注系统 / 教学系统），无需另行选择</div>
        </el-form-item>
        <el-form-item v-if="applyForm.identity === 'STUDENT'" label="学号">
          <el-input v-model="applyForm.studentNo" maxlength="64" placeholder="请填写学号" />
        </el-form-item>
        <el-form-item v-if="applyForm.identity === 'TEACHER'" label="工号">
          <el-input v-model="applyForm.teacherNo" maxlength="64" placeholder="请填写工号" />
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

    <el-dialog v-model="appliedVisible" title="申请已提交" width="min(480px, 94vw)">
      <el-alert type="success" :closable="false" show-icon title="请保存申请编号，用于查询审批结果与获取账号" />
      <div class="apply-id">
        <span class="apply-id-label">申请编号</span>
        <el-input :model-value="appliedApplicationId" readonly />
        <el-button type="primary" plain @click="copyText(appliedApplicationId, '申请编号')">复制</el-button>
      </div>
      <div v-if="appliedRouteHint" class="hint-line">审批路径：{{ appliedRouteHint }}</div>
      <div class="hint-line">
        审批通过后，请在登录页「查询申请结果」中使用<strong>申请编号和姓名</strong>查询，查看系统生成的登录账号与初始密码。
      </div>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="appliedVisible = false">关闭</el-button>
          <el-button
            type="primary"
            @click="queryForm.applicationId = appliedApplicationId; queryForm.name = appliedName; appliedVisible = false; queryVisible = true"
          >
            去查询
          </el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="queryVisible" title="查询申请结果" width="min(500px, 94vw)">
      <el-form label-width="90px">
        <el-form-item label="申请编号">
          <el-input v-model="queryForm.applicationId" placeholder="申请时返回的申请编号" />
        </el-form-item>
        <el-form-item label="姓名">
          <el-input v-model="queryForm.name" placeholder="申请时填写的姓名（用于核对身份并获取账号）" />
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
        <div class="result-line">申请人：{{ queryResult.name || '—' }}</div>
        <div v-if="queryResult.unitName" class="result-line">申请单位：{{ queryResult.unitName }}</div>
        <div class="result-line">申请系统与身份：{{ systemIdentityText(queryResult) }}</div>
        <div class="result-line">申请时间：{{ queryResult.submittedAt || queryResult.appliedAt || '—' }}</div>
        <div v-if="queryResult.reviewNote" class="result-line">审批说明：{{ queryResult.reviewNote }}</div>

        <div
          v-if="queryResult.status === 'APPROVED' && queryResult.generatedAccount"
          class="credential-card"
        >
          <div class="credential-title">审批已通过，账号已生成</div>
          <div class="credential-row">
            <span class="credential-label">登录账号</span>
            <code class="credential-value">{{ queryResult.generatedAccount }}</code>
            <el-button link type="primary" size="small" @click="copyText(queryResult.generatedAccount, '登录账号')">复制</el-button>
          </div>
          <div v-if="queryResult.initialPassword" class="credential-row">
            <span class="credential-label">初始密码</span>
            <code class="credential-value">{{ queryResult.initialPassword }}</code>
            <el-button link type="primary" size="small" @click="copyText(queryResult.initialPassword, '初始密码')">复制</el-button>
          </div>
          <div class="hint-line">请使用上方账号和初始密码登录；建议登录后及时修改密码。如已修改密码，初始密码将不再显示。</div>
        </div>
        <div v-else-if="queryResult.status === 'APPROVED' && !queryResult.generatedAccount" class="hint-line">
          账号已生成，请使用申请时获得的登录账号登录；如忘记账号请联系审批管理员。
        </div>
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
.login-page {
  height: 100%;
  height: 100dvh;
  min-height: 0;
  display: grid;
  grid-template-columns: 1.05fr .95fr;
  background: var(--paper);
  overflow: hidden;
  overscroll-behavior: none;
}

.brand-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 44px 52px 36px;
  background: #151412;
  color: #f7f4ed;
  overflow: hidden;
}
.orb { position: absolute; border-radius: 50%; filter: blur(70px); pointer-events: none; opacity: .55; }
.orb-a { width: 420px; height: 420px; right: -120px; top: -80px; background: #6d4430; animation: float-a 14s ease-in-out infinite; }
.orb-b { width: 340px; height: 340px; left: -120px; bottom: -120px; background: #3f5a48; animation: float-b 18s ease-in-out infinite; }
@keyframes float-a { 0%, 100% { transform: translate3d(0, 0, 0); } 50% { transform: translate3d(-24px, 30px, 0); } }
@keyframes float-b { 0%, 100% { transform: translate3d(0, 0, 0); } 50% { transform: translate3d(26px, -22px, 0); } }

.brand-top { position: relative; z-index: 1; display: flex; align-items: center; gap: 12px; }
.brand-mark {
  width: 38px; height: 38px; flex: none; display: grid; place-items: center;
  border-radius: 11px; background: #f4f2ec; color: #151412;
  font-family: var(--font-display); font-size: 21px; font-weight: 600;
}
.brand-name { font-size: 13px; letter-spacing: .08em; color: #cfc9bf; }

.brand-copy { position: relative; z-index: 1; margin: auto 0; padding: 56px 0; max-width: 620px; }
.brand-eyebrow { font-size: 10px; letter-spacing: .28em; color: #b28a67; font-weight: 600; }
.brand-title {
  margin: 18px 0 20px;
  font-family: var(--font-display);
  font-size: clamp(34px, 4.2vw, 56px);
  line-height: 1.16;
  font-weight: 600;
  letter-spacing: .02em;
  color: #faf8f2;
}
.brand-desc { margin: 0; font-size: 14px; line-height: 1.95; color: #a49e94; letter-spacing: .03em; }

.brand-foot {
  position: relative; z-index: 1;
  display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap;
  padding-top: 18px; border-top: 1px solid rgba(255, 255, 255, .08);
  font-size: 11.5px; color: #8d887f; letter-spacing: .04em;
}

.form-panel { display: flex; align-items: center; justify-content: center; padding: 40px; background: var(--paper); overflow-y: auto; overscroll-behavior: contain; }
.form-wrap { width: min(380px, 100%); }
.mobile-entry { display: none; }
.mobile-actions { display: none; }
.mobile-back { display: none; }
.w-full { width: 100%; }
.form-title { font-family: var(--font-display); font-size: 32px; font-weight: 600; letter-spacing: .04em; color: var(--ink); }
.form-sub { margin: 8px 0 28px; font-size: 13px; color: var(--muted); }
.login-btn { width: 100%; margin-top: 4px; height: 46px; font-size: 15px; letter-spacing: .08em; }
.foot { margin-top: 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; }
.foot :deep(.el-link) { white-space: nowrap; }
.hint { font-size: 12px; color: var(--faint); }
.form-query :deep(.el-link) { font-size: 12px; font-weight: 400; letter-spacing: .04em; color: var(--faint); }
.form-query :deep(.el-link:hover) { color: #8a5a3b; }

.apply-tip { margin: -4px 0 16px; padding: 10px 12px; border-radius: 8px; background: #f6f3ec; color: #7a7468; font-size: 12.5px; line-height: 1.6; }
.field-hint { width: 100%; margin-top: 4px; font-size: 12px; line-height: 1.5; color: var(--faint); }

.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
.apply-id { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.apply-id-label { flex: none; color: var(--muted); font-size: 13px; }
.hint-line { margin-top: 8px; color: var(--faint); font-size: 12px; }
.result-line { line-height: 1.9; word-break: break-all; }
.credential-card { margin: 10px 0 8px; padding: 12px; border-radius: 10px; background: #fff; border: 1px solid #d6e6d4; }
.credential-title { font-weight: 600; color: #2f6b3f; margin-bottom: 6px; }
.credential-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 6px 0; border-bottom: 1px dashed #e7e0d4; }
.credential-row:last-of-type { border-bottom: none; }
.credential-label { color: var(--muted); font-size: 13px; flex: none; }
.credential-value { font-family: ui-monospace, Consolas, monospace; font-size: 14px; color: var(--ink); background: #f5f1e8; padding: 3px 8px; border-radius: 6px; word-break: break-all; }

@media (max-width: 900px) {
  .login-page { position: fixed; inset: 0; display: block; height: 100dvh; min-height: 0; overflow: hidden; overscroll-behavior: none; background: #151412; }

  .brand-panel { position: absolute; inset: 0; height: 100%; padding: 24px; justify-content: center; overscroll-behavior: none; }
  .brand-top { position: absolute; top: 24px; left: 24px; right: 24px; }
  .brand-copy {
    margin: 0;
    padding: 0;
    max-width: none;
    text-align: center;
    display: flex;
    flex-direction: column;
    align-items: center;
  }
  .brand-title { font-size: clamp(30px, 6.4vw, 42px); margin: 16px 0 18px; }
  .brand-desc { font-size: 13px; line-height: 1.8; }
  .brand-foot { display: none; }

  .form-panel {
    position: absolute;
    inset: 0;
    z-index: 2;
    background: transparent;
    padding: 24px 24px clamp(64px, 13vh, 112px);
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: flex-end;
    overflow: hidden;
    overscroll-behavior: none;
  }
  .form-panel.mobile-login-open {
    justify-content: flex-start;
    overflow-y: auto;
    overscroll-behavior: contain;
    background: #151412;
    padding-bottom: 24px;
  }
  .form-panel:not(.mobile-login-open) .form-wrap { display: none; }
  .form-panel.mobile-login-open .form-wrap { margin: auto; }
  .form-panel.mobile-login-open .mobile-entry { display: none; }
  .form-panel.mobile-login-open .form-query { display: none; }

  .mobile-entry {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 14px;
    width: min(360px, 100%);
    margin: 0 auto;
  }
  .mobile-actions {
    display: flex;
    flex-direction: row;
    align-items: center;
    gap: 12px;
    width: 100%;
  }
  .mobile-query :deep(.el-link) { font-size: 12px; font-weight: 400; letter-spacing: .06em; color: #8d887f; }
  .mobile-query :deep(.el-link:hover) { color: #d6b08c; }
  .mobile-action-btn { flex: 1; width: auto; height: 46px; margin: 0 !important; font-size: 15px; letter-spacing: .12em; }
  .mobile-login-btn { background: #f4f2ec; border-color: #f4f2ec; color: #151412; }
  .mobile-login-btn:hover, .mobile-login-btn:focus { background: #fff; border-color: #fff; color: #151412; }
  .mobile-register-btn { background: transparent; border-color: rgba(255, 255, 255, .28); color: #f4f2ec; }
  .mobile-register-btn:hover, .mobile-register-btn:focus { background: rgba(255, 255, 255, .08); border-color: rgba(255, 255, 255, .45); color: #fff; }

  .mobile-back { display: inline-flex; margin-bottom: 10px; font-size: 13px; color: #d6b08c; }
  .form-wrap { width: min(380px, 100%); margin: 0 auto; }
  .login-btn { background: #f4f2ec; border-color: #f4f2ec; color: #151412; }
  .login-btn:hover, .login-btn:focus { background: #fff; border-color: #fff; color: #151412; }
  .form-title { color: #faf8f2; font-size: 28px; }
  .form-sub { color: #a49e94; margin-bottom: 22px; }
  .form-panel :deep(.el-form-item__label) { color: #cfc9bf; }
  .foot :deep(.el-link) { color: #d6b08c; }
  .hint { color: #8d887f; }

  .orb-a { width: 280px; height: 280px; }
  .orb-b { width: 240px; height: 240px; }
}

@media (max-width: 900px) and (max-height: 600px) {
  .brand-title { font-size: 26px; margin: 10px 0 12px; }
  .brand-desc { line-height: 1.65; }
}
</style>
