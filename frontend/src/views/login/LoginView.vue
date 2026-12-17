<script setup>
import { ref, reactive, computed, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { authApi } from '@/api'
import { SYSTEMS, IDENTITIES, IDENTITY_SYSTEM } from '@/utils/dict'
import { canAccessPath } from '@/utils/nav'
import {
  loadLoginHistory,
  saveLoginRecord,
  removeLoginRecord,
  clearLoginHistory
} from '@/utils/loginHistory'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const form = reactive({ account: '', password: '' })
const loading = ref(false)
const mobileLoginOpen = ref(false)
const showPassword = ref(false)
const rememberPassword = ref(false)
const passwordInputRef = ref(null)
const accountInputRef = ref(null)

// ====== 历史登录账号（并入账号输入框） ======
const historyRecords = ref([])
const historyOpen = ref(false)
const historyFilterActive = ref(false)
const historyRef = ref(null)
const selectedHistoryItem = computed(() =>
  historyRecords.value.find((item) => item.account === form.account.trim()) || null
)
const filteredHistoryRecords = computed(() => {
  const keyword = historyFilterActive.value ? form.account.trim().toLowerCase() : ''
  if (!keyword) return historyRecords.value
  return historyRecords.value.filter((item) =>
    String(item.account || '').toLowerCase().includes(keyword)
    || String(item.meta || '').toLowerCase().includes(keyword)
  )
})

function closeHistoryMenu() {
  historyOpen.value = false
  historyFilterActive.value = false
}

function openHistoryMenu() {
  if (!historyRecords.value.length) {
    closeHistoryMenu()
    return
  }
  historyFilterActive.value = false
  historyOpen.value = true
  nextTick(() => accountInputRef.value?.focus())
}

function toggleHistoryMenu() {
  if (historyOpen.value) closeHistoryMenu()
  else openHistoryMenu()
}

function onAccountInput() {
  if (!historyOpen.value) return
  historyFilterActive.value = true
}

function selectHistoryItem(item) {
  form.account = item.account
  if (item.savedPwd && item.password) {
    form.password = item.password
    rememberPassword.value = true
  } else {
    form.password = ''
    rememberPassword.value = false
    nextTick(() => passwordInputRef.value?.focus())
  }
  closeHistoryMenu()
}

function onDeleteHistory(account, event) {
  event.stopPropagation()
  historyRecords.value = removeLoginRecord(account)
  ElMessage.success(`已移除记录 ${account}`)
  if (!historyRecords.value.length) closeHistoryMenu()
}

function onClearHistory() {
  if (!historyRecords.value.length) return
  historyRecords.value = clearLoginHistory()
  ElMessage.success('已清空历史登录记录')
  closeHistoryMenu()
}

function handleDocumentClick(event) {
  if (historyRef.value && !historyRef.value.contains(event.target)) {
    closeHistoryMenu()
  }
}

// ====== 随机法律名言（排法一：左栏中部） ======
const LEGAL_QUOTES = [
  { text: '法律的理性，即法律的灵魂。', author: '普通法格言' },
  { text: '法律是善良与公正的艺术。', author: '塞尔苏斯' },
  { text: '法律的生命从来不是逻辑，而是经验。', author: '霍姆斯' },
  { text: '正义不仅应当实现，而且应当以看得见的方式实现。', author: '休厄特' },
  { text: '法者，天下之程式也，万事之仪表也。', author: '《管子》' },
  { text: '一次不公正的审判，其恶果甚至超过十次犯罪。', author: '培根' }
]
const quoteIndex = ref(Math.floor(Math.random() * LEGAL_QUOTES.length))
const currentQuote = computed(() => LEGAL_QUOTES[quoteIndex.value])

function pickRandomQuote() {
  if (LEGAL_QUOTES.length <= 1) return
  let next = Math.floor(Math.random() * LEGAL_QUOTES.length)
  if (next === quoteIndex.value) {
    next = (quoteIndex.value + 1) % LEGAL_QUOTES.length
  }
  quoteIndex.value = next
}

function openLoginPanel() {
  pickRandomQuote()
  closeHistoryMenu()
  mobileLoginOpen.value = true
}

function closeLoginPanel() {
  closeHistoryMenu()
  mobileLoginOpen.value = false
}

async function onLogin() {
  const account = form.account.trim()
  if (!account || !form.password) {
    ElMessage.warning('请输入账号和密码')
    return
  }
  loading.value = true
  try {
    const data = await auth.login(account, form.password)
    const identityLabel = data?.identityName
      || (data?.identity ? IDENTITIES[data.identity] : '')
      || (data?.single === false ? '多身份账号' : '')
    const meta = [data?.name, identityLabel].filter(Boolean).join(' · ')
    historyRecords.value = saveLoginRecord({
      account,
      meta,
      password: form.password,
      rememberPassword: rememberPassword.value
    })

    const rawRedirect = typeof route.query.redirect === 'string'
      && route.query.redirect.startsWith('/')
      && !route.query.redirect.startsWith('//')
      ? route.query.redirect
      : ''
    if (data.single) {
      // 旧页面留下的 redirect 可能属于另一个身份；单身份账号无权访问时回工作台
      const target = rawRedirect && canAccessPath(data.identity, rawRedirect) ? rawRedirect : '/'
      router.push(target)
    } else {
      // 多身份账号先到选择页，由选择具体身份后再校验 redirect
      router.push({ path: '/select', query: rawRedirect ? { redirect: rawRedirect } : {} })
    }
  } catch (e) {
    // 错误信息已由拦截器提示
  } finally {
    loading.value = false
  }
}

// ====== 克制微光封面：低幅视差 + Canvas 彩色粒子 ======
const stageRef = ref(null)
const canvasRef = ref(null)
const parallaxOffset = reactive({ nx: 0, ny: 0 })

function parallaxStyle(depth) {
  return {
    transform: `translate3d(${(-parallaxOffset.nx * depth).toFixed(2)}px, ${(-parallaxOffset.ny * depth).toFixed(2)}px, 0)`
  }
}

const PARTICLE_PALETTE = [
  '230, 195, 161',
  '146, 203, 169',
  '162, 178, 224',
  '224, 169, 155',
  '247, 244, 237'
]
let particles = []
let ambientDust = []
let canvasWidth = 0
let canvasHeight = 0
let rafId = 0
let lastMouse = { x: -999, y: -999, hasMoved: false }

function initAmbientDust() {
  ambientDust = Array.from({ length: 14 }, () => ({
    x: Math.random() * canvasWidth,
    y: Math.random() * canvasHeight,
    r: 0.9 + Math.random() * 1.4,
    vx: (Math.random() - 0.5) * 0.16,
    vy: -0.08 - Math.random() * 0.14,
    color: PARTICLE_PALETTE[Math.floor(Math.random() * PARTICLE_PALETTE.length)],
    phase: Math.random() * Math.PI * 2
  }))
}

function resizeCanvas() {
  const canvas = canvasRef.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  canvasWidth = window.innerWidth
  canvasHeight = window.innerHeight
  canvas.width = canvasWidth * dpr
  canvas.height = canvasHeight * dpr
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  initAmbientDust()
}

function spawnParticle(x, y, speedX, speedY, burst = false) {
  if (particles.length >= 42) particles.shift()
  const angle = Math.random() * Math.PI * 2
  const spread = burst ? (0.8 + Math.random() * 1.4) : (0.15 + Math.random() * 0.55)
  particles.push({
    x: x + (Math.random() - 0.5) * 8,
    y: y + (Math.random() - 0.5) * 8,
    vx: Math.cos(angle) * spread + speedX * 0.08,
    vy: Math.sin(angle) * spread + speedY * 0.08 - 0.25,
    r: burst ? (1.6 + Math.random() * 1.8) : (1.3 + Math.random() * 1.9),
    life: 0,
    maxLife: burst ? (46 + Math.random() * 24) : (40 + Math.random() * 28),
    alpha: 0.58 * (0.65 + Math.random() * 0.35),
    color: PARTICLE_PALETTE[Math.floor(Math.random() * PARTICLE_PALETTE.length)],
    isSpark: Math.random() < 0.25
  })
}

function drawStar(ctx, x, y, r, rgba) {
  ctx.save()
  ctx.translate(x, y)
  ctx.fillStyle = rgba
  ctx.beginPath()
  const s = r * 1.5
  ctx.moveTo(0, -s)
  ctx.quadraticCurveTo(0, 0, s, 0)
  ctx.quadraticCurveTo(0, 0, 0, s)
  ctx.quadraticCurveTo(0, 0, -s, 0)
  ctx.quadraticCurveTo(0, 0, 0, -s)
  ctx.fill()
  ctx.restore()
}

function tickParticles(now) {
  const canvas = canvasRef.value
  const ctx = canvas?.getContext('2d')
  if (!ctx) return

  ctx.clearRect(0, 0, canvasWidth, canvasHeight)

  for (const d of ambientDust) {
    d.x += d.vx
    d.y += d.vy
    if (d.y < -10) d.y = canvasHeight + 10
    if (d.x < -10) d.x = canvasWidth + 10
    if (d.x > canvasWidth + 10) d.x = -10
    const pulse = 0.16 + 0.14 * Math.sin(now * 0.0015 + d.phase)
    ctx.beginPath()
    ctx.arc(d.x, d.y, d.r, 0, Math.PI * 2)
    ctx.fillStyle = `rgba(${d.color}, ${pulse.toFixed(3)})`
    ctx.fill()
  }

  for (let i = particles.length - 1; i >= 0; i--) {
    const p = particles[i]
    p.life += 1
    if (p.life >= p.maxLife) {
      particles.splice(i, 1)
      continue
    }
    p.x += p.vx
    p.y += p.vy
    p.vx *= 0.97
    p.vy *= 0.97

    const progress = p.life / p.maxLife
    const fade = progress < 0.15 ? progress / 0.15 : Math.pow(1 - (progress - 0.15) / 0.85, 1.4)
    const a = p.alpha * fade

    const glow = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, p.r * 3.2)
    glow.addColorStop(0, `rgba(${p.color}, ${(a * 0.42).toFixed(3)})`)
    glow.addColorStop(1, `rgba(${p.color}, 0)`)
    ctx.fillStyle = glow
    ctx.beginPath()
    ctx.arc(p.x, p.y, p.r * 3.2, 0, Math.PI * 2)
    ctx.fill()

    if (p.isSpark) {
      drawStar(ctx, p.x, p.y, p.r, `rgba(${p.color}, ${a.toFixed(3)})`)
    } else {
      ctx.beginPath()
      ctx.arc(p.x, p.y, p.r * 0.72, 0, Math.PI * 2)
      ctx.fillStyle = `rgba(${p.color}, ${a.toFixed(3)})`
      ctx.fill()
    }
  }

  rafId = requestAnimationFrame(tickParticles)
}

function onStageMouseMove(e) {
  const stage = stageRef.value
  if (!stage) return
  const rect = stage.getBoundingClientRect()
  const x = e.clientX - rect.left
  const y = e.clientY - rect.top
  parallaxOffset.nx = (x / rect.width - 0.5) * 2
  parallaxOffset.ny = (y / rect.height - 0.5) * 2

  if (!lastMouse.hasMoved) {
    lastMouse = { x, y, hasMoved: true }
    return
  }
  const dx = x - lastMouse.x
  const dy = y - lastMouse.y
  const dist = Math.hypot(dx, dy)
  if (dist >= 16) {
    const count = dist > 55 ? 2 : 1
    for (let i = 0; i < count; i++) {
      spawnParticle(x, y, Math.max(-8, Math.min(8, dx * 0.25)), Math.max(-8, Math.min(8, dy * 0.25)))
    }
    lastMouse.x = x
    lastMouse.y = y
  }
}

function onStageMouseLeave() {
  lastMouse.hasMoved = false
  parallaxOffset.nx = 0
  parallaxOffset.ny = 0
}

function onStageMouseDown(e) {
  if (e.target.closest('.auth-card, .el-dialog')) return
  const stage = stageRef.value
  if (!stage) return
  const rect = stage.getBoundingClientRect()
  const x = e.clientX - rect.left
  const y = e.clientY - rect.top
  for (let i = 0; i < 6; i++) {
    spawnParticle(x, y, 0, 0, true)
  }
}

// ====== 账号申请与结果查询（保持原有逻辑） ======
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
  historyRecords.value = loadLoginHistory()
  document.addEventListener('click', handleDocumentClick)
  window.addEventListener('resize', resizeCanvas)
  resizeCanvas()
  rafId = requestAnimationFrame(tickParticles)

  loadUnits()
  if (route.query.replaced) {
    ElMessage.warning('该账号已在其他页面登录，当前页面已自动退出')
    const { replaced, ...rest } = route.query
    router.replace({ path: route.path, query: rest })
  } else if (route.query.expired) {
    ElMessage.error('登录已失效，请重新登录')
    // 提示一次后清掉 expired 参数，避免刷新页面时重复弹出
    const { expired, ...rest } = route.query
    router.replace({ path: route.path, query: rest })
  }
})

onBeforeUnmount(() => {
  document.body.classList.remove('login-lock')
  document.removeEventListener('click', handleDocumentClick)
  window.removeEventListener('resize', resizeCanvas)
  if (rafId) cancelAnimationFrame(rafId)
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
  <div
    ref="stageRef"
    class="login-page"
    :class="{ 'login-open': mobileLoginOpen }"
    @mousemove="onStageMouseMove"
    @mouseleave="onStageMouseLeave"
    @mousedown="onStageMouseDown"
  >
    <!-- 背景氛围与图谱舞台 -->
    <aside class="brand-panel">
      <div class="orb orb-a"></div>
      <div class="orb orb-b"></div>

      <div class="graph-stage" aria-hidden="true">
        <svg class="graph-svg" viewBox="0 0 1440 900" preserveAspectRatio="none">
          <defs>
            <path id="loginEdgeLeft" d="M 220 265 C 220 420, 250 480, 260 610" />
            <path id="loginEdgeRight" d="M 1200 260 C 1200 410, 1170 490, 1165 605" />
          </defs>
          <use href="#loginEdgeLeft" class="graph-edge" />
          <path class="graph-edge solid" d="M 300 245 C 460 280, 520 350, 620 410" />
          <use href="#loginEdgeRight" class="graph-edge" />
          <path class="graph-edge solid" d="M 1110 240 C 960 290, 900 360, 820 410" />
          <circle r="2.4" fill="#e6c3a1" opacity="0.58">
            <animateMotion dur="6.5s" repeatCount="indefinite">
              <mpath href="#loginEdgeLeft" />
            </animateMotion>
          </circle>
          <circle r="2.4" fill="#a8d5b8" opacity="0.55">
            <animateMotion dur="7.5s" repeatCount="indefinite" begin="1.5s">
              <mpath href="#loginEdgeRight" />
            </animateMotion>
          </circle>
        </svg>

        <div class="parallax-wrap wrap-node-1" :style="parallaxStyle(3.5)">
          <div class="arg-node">
            <div class="arg-node-tag tag-sf">P1 · SF 案件事实</div>
            <div class="arg-node-text">双方签订劳动合同，原告已依约履行全部劳务义务。</div>
          </div>
        </div>
        <div class="parallax-wrap wrap-node-2" :style="parallaxStyle(4.5)">
          <div class="arg-node">
            <div class="arg-node-tag tag-sm">P3 · SM 裁判结论</div>
            <div class="arg-node-text">被告未按期足额支付报酬，依法应承担违约责任。</div>
          </div>
        </div>
        <div class="parallax-wrap wrap-node-3" :style="parallaxStyle(3.8)">
          <div class="arg-node">
            <div class="arg-node-tag tag-gml">P2 · GM-L 法律规范</div>
            <div class="arg-node-text">《民法典》第577条：当事人不履行合同义务应承担继续履行等责任。</div>
          </div>
        </div>
        <div class="parallax-wrap wrap-node-4" :style="parallaxStyle(4.8)">
          <div class="arg-node">
            <div class="arg-node-tag tag-sm">P4 · 教学反馈</div>
            <div class="arg-node-text">双标一致性校验通过 · 支持关系链条完整。</div>
          </div>
        </div>

        <div class="parallax-wrap wrap-rel-left" :style="parallaxStyle(5.5)">
          <div class="rel-pill">
            <span class="rel-dot"></span>
            <span>S(P1, P3) 支持</span>
          </div>
        </div>
        <div class="parallax-wrap wrap-rel-right" :style="parallaxStyle(5.5)">
          <div class="rel-pill">
            <span class="rel-dot"></span>
            <span>A(P1+P2 → P3)</span>
          </div>
        </div>
      </div>

      <canvas ref="canvasRef" class="particle-canvas"></canvas>

      <div class="brand-top">
        <div class="brand-mark">法</div>
        <div class="brand-name">法律论证标注与教学支持系统</div>
      </div>
    </aside>

    <!-- 第一屏封面 -->
    <section class="cover-layer" aria-hidden="false">
      <div class="brand-copy">
        <div class="brand-eyebrow reveal" style="--i: 1">LEGAL ARGUMENTATION</div>
        <h1 class="brand-title reveal" style="--i: 2">把裁判理由<br />拆成可验证的论证</h1>
        <p class="brand-desc reveal" style="--i: 3">
          切分 · 要素 · 关系 · 图示<br />
          一条从文书标注到教学反馈的完整链路。
        </p>
        <div class="pipeline-pills reveal" style="--i: 4" aria-hidden="true">
          <span class="pill-item"><span class="pill-num">01</span> 句读切分</span>
          <span class="pill-arrow">→</span>
          <span class="pill-item"><span class="pill-num">02</span> 要素识别</span>
          <span class="pill-arrow">→</span>
          <span class="pill-item"><span class="pill-num">03</span> 论证关系</span>
          <span class="pill-arrow">→</span>
          <span class="pill-item"><span class="pill-num">04</span> 图示裁定</span>
        </div>
      </div>

      <div class="mobile-entry reveal" style="--i: 5">
        <div class="mobile-actions">
          <button type="button" class="action-btn action-primary" @click="openLoginPanel">登录</button>
          <button type="button" class="action-btn action-ghost" @click="openApply">申请账号</button>
        </div>
        <button type="button" class="query-link" @click="queryVisible = true">
          <span>查询申请结果</span>
          <span class="query-arrow">→</span>
        </button>
      </div>
    </section>

    <!-- 点击「登录」后：方案 C 横向双栏暗色磨砂卡片（排法一） -->
    <main class="auth-overlay">
      <div class="auth-card">
        <aside class="split-aside">
          <div class="split-head">
            <div class="split-kicker">LEGAL ARGUMENTATION</div>
            <div class="split-title">欢迎回到<br />论证工作台</div>
            <p class="split-desc">从句读切分到图示推演，让裁判理由的逻辑链条清晰可验。</p>
          </div>

          <div class="quote-box" @click="pickRandomQuote">
            <div class="quote-text">「{{ currentQuote.text }}」</div>
            <div class="quote-author">—— {{ currentQuote.author }}</div>
          </div>

          <div class="split-foot">
            <span>切分</span><span class="split-foot-dot">·</span>
            <span>标注</span><span class="split-foot-dot">·</span>
            <span>关系</span><span class="split-foot-dot">·</span>
            <span>裁定</span>
          </div>
        </aside>

        <section class="auth-main">
          <div class="card-top-row">
            <button type="button" class="back-link" @click="closeLoginPanel">← 返回首页</button>
            <span class="card-badge">账号认证</span>
          </div>

          <div class="form-title">登录</div>
          <div class="form-sub">使用系统分配的账号进入工作台</div>

          <form @submit.prevent="onLogin">
            <div
              ref="historyRef"
              class="field-group account-combo"
              :class="{ open: historyOpen, 'has-history': historyRecords.length > 0 }"
            >
              <div class="field-label-row">
                <label class="field-label" for="loginAccountInput">账号</label>
                <span v-if="selectedHistoryItem && selectedHistoryItem.meta" class="field-tip">{{ selectedHistoryItem.meta }}</span>
                <span v-else-if="historyRecords.length" class="field-tip">可从历史账号选择</span>
              </div>
              <div class="dark-input-wrap">
                <input
                  id="loginAccountInput"
                  ref="accountInputRef"
                  v-model="form.account"
                  class="dark-input account-input"
                  type="text"
                  placeholder="请输入账号"
                  autocomplete="username"
                  role="combobox"
                  :aria-expanded="historyOpen"
                  aria-autocomplete="list"
                  @input="onAccountInput"
                  @keydown.down.prevent="openHistoryMenu"
                  @keydown.esc="closeHistoryMenu"
                  @keydown.tab="closeHistoryMenu"
                />
                <button
                  v-if="historyRecords.length"
                  type="button"
                  class="account-history-toggle"
                  title="选择历史账号"
                  aria-label="选择历史账号"
                  :aria-expanded="historyOpen"
                  @mousedown.prevent
                  @click.stop="toggleHistoryMenu"
                >
                  <span class="history-chevron">▼</span>
                </button>
              </div>

              <div v-if="historyRecords.length" class="history-menu" role="listbox" aria-label="历史账号">
                <div
                  v-for="item in filteredHistoryRecords"
                  :key="item.account"
                  class="history-option"
                  role="option"
                  :aria-selected="selectedHistoryItem && selectedHistoryItem.account === item.account"
                  :class="{ selected: selectedHistoryItem && selectedHistoryItem.account === item.account }"
                  @click="selectHistoryItem(item)"
                >
                  <div class="history-opt-main">
                    <div class="history-avatar">{{ item.account.slice(0, 1).toUpperCase() }}</div>
                    <div class="history-info">
                      <div class="history-acc">{{ item.account }}</div>
                      <div v-if="item.meta" class="history-meta">{{ item.meta }}</div>
                    </div>
                  </div>
                  <div class="history-opt-right">
                    <span v-if="item.savedPwd" class="saved-tag">已记密码</span>
                    <span v-else class="account-only-tag">仅账号</span>
                    <button
                      type="button"
                      class="history-del"
                      title="删除此记录"
                      @click="onDeleteHistory(item.account, $event)"
                    >
                      ×
                    </button>
                  </div>
                </div>
                <div v-if="!filteredHistoryRecords.length" class="history-empty">
                  没有匹配的历史账号
                </div>
              </div>
            </div>

            <div class="field-group">
              <div class="field-label-row">
                <label class="field-label" for="loginPasswordInput">密码</label>
              </div>
              <div class="dark-input-wrap">
                <input
                  id="loginPasswordInput"
                  ref="passwordInputRef"
                  v-model="form.password"
                  class="dark-input dark-input-pwd"
                  :type="showPassword ? 'text' : 'password'"
                  placeholder="请输入密码"
                  autocomplete="current-password"
                />
                <button
                  type="button"
                  class="pwd-toggle"
                  @click="showPassword = !showPassword"
                >
                  {{ showPassword ? '隐藏' : '显示' }}
                </button>
              </div>
            </div>

            <div class="remember-row">
              <label class="checkbox-label">
                <input v-model="rememberPassword" type="checkbox" />
                <span>记住密码（下次选中自动填入）</span>
              </label>
              <button
                type="button"
                class="clear-records-btn"
                :disabled="!historyRecords.length"
                @click="onClearHistory"
              >
                清空记录
              </button>
            </div>

            <button type="submit" class="submit-btn" :disabled="loading">
              {{ loading ? '登录中...' : '登 录' }}
            </button>
          </form>

          <div class="card-foot">
            <button type="button" class="card-foot-link" @click="openApply">还没有账号？去申请</button>
            <button type="button" class="card-foot-link" @click="queryVisible = true">查询申请结果 →</button>
          </div>
        </section>
      </div>
    </main>

    <!-- 申请账号弹窗（保持原有业务流程） -->
    <el-dialog v-model="applyVisible" align-center class="warm-paper-dialog" title="申请账号" width="min(490px, 94vw)" :close-on-click-modal="!applying">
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

    <!-- 申请已提交提示弹窗 -->
    <el-dialog v-model="appliedVisible" align-center class="warm-paper-dialog" title="申请已提交" width="min(490px, 94vw)">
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

    <!-- 查询申请结果弹窗 -->
    <el-dialog v-model="queryVisible" align-center class="warm-paper-dialog" title="查询申请结果" width="min(500px, 94vw)">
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
  position: relative;
  width: 100%;
  height: 100%;
  height: 100dvh;
  min-height: 0;
  overflow: hidden;
  overscroll-behavior: none;
  background: radial-gradient(circle at 50% 42%, #191714 0%, #11100e 68%, #0c0b0a 100%);
  color: #faf8f2;
}

.brand-panel {
  position: absolute;
  inset: 0;
  color: #f7f4ed;
  overflow: hidden;
  overscroll-behavior: none;
}

.orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(82px);
  pointer-events: none;
  opacity: .58;
  z-index: 0;
}
.orb-a {
  width: clamp(280px, 40vw, 540px);
  height: clamp(280px, 40vw, 540px);
  right: -13%;
  top: -18%;
  background: #7a4c34;
  animation: float-a 18s ease-in-out infinite;
}
.orb-b {
  width: clamp(240px, 32vw, 440px);
  height: clamp(240px, 32vw, 440px);
  left: -11%;
  bottom: -20%;
  background: #3c5847;
  animation: float-b 22s ease-in-out infinite;
}
@keyframes float-a { 0%, 100% { transform: translate3d(0, 0, 0); } 50% { transform: translate3d(-12px, 14px, 0); } }
@keyframes float-b { 0%, 100% { transform: translate3d(0, 0, 0); } 50% { transform: translate3d(12px, -10px, 0); } }

.graph-stage {
  position: absolute;
  inset: 0;
  pointer-events: none;
  z-index: 1;
  transition: opacity .45s ease, filter .45s ease;
}
.login-open .graph-stage {
  opacity: .45;
  filter: blur(2.5px);
}

.graph-svg { width: 100%; height: 100%; display: block; }
.graph-edge {
  fill: none;
  stroke: rgba(178, 138, 103, .24);
  stroke-width: 1.3;
  stroke-dasharray: 5 5;
  animation: edge-flow 28s linear infinite;
}
.graph-edge.solid {
  stroke-dasharray: none;
  stroke: rgba(255, 255, 255, .11);
}
@keyframes edge-flow {
  from { stroke-dashoffset: 120; }
  to { stroke-dashoffset: 0; }
}

.parallax-wrap {
  position: absolute;
  transition: transform .5s cubic-bezier(.22, 1, .36, 1);
  will-change: transform;
}
.wrap-node-1 { left: 6%; top: 21%; }
.wrap-node-2 { left: 9%; bottom: 19%; }
.wrap-node-3 { right: 7%; top: 19%; }
.wrap-node-4 { right: 8%; bottom: 20%; }
.wrap-rel-left { left: 15.5%; top: 49%; }
.wrap-rel-right { right: 16.5%; top: 48%; }

.arg-node {
  width: 214px;
  padding: 12px 14px;
  border-radius: 12px;
  background: rgba(28, 26, 23, .56);
  border: 1px solid rgba(255, 255, 255, .08);
  backdrop-filter: blur(8px);
  color: rgba(250, 248, 242, .72);
  box-shadow: 0 12px 32px rgba(0, 0, 0, .25);
  animation: node-drift-a 12s ease-in-out infinite;
}
.wrap-node-2 .arg-node { animation: node-drift-b 13.5s ease-in-out infinite; }
.wrap-node-3 .arg-node { animation: node-drift-b 14s ease-in-out infinite; }
.wrap-node-4 .arg-node { animation: node-drift-a 13s ease-in-out infinite reverse; }

@keyframes node-drift-a { 0%, 100% { transform: translate3d(0, 0, 0); } 50% { transform: translate3d(1.5px, -3.5px, 0); } }
@keyframes node-drift-b { 0%, 100% { transform: translate3d(0, 0, 0); } 50% { transform: translate3d(-1.5px, 3px, 0); } }

.arg-node-tag {
  display: inline-flex;
  align-items: center;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: .08em;
  padding: 2px 7px;
  border-radius: 999px;
  margin-bottom: 7px;
}
.tag-sf { background: rgba(63, 90, 72, .35); color: #a8d5b8; border: 1px solid rgba(168, 213, 184, .22); }
.tag-gml { background: rgba(178, 138, 103, .24); color: #e6c3a1; border: 1px solid rgba(230, 195, 161, .22); }
.tag-sm { background: rgba(255, 255, 255, .1); color: #faf8f2; border: 1px solid rgba(255, 255, 255, .18); }
.arg-node-text { font-size: 12px; line-height: 1.55; color: rgba(207, 201, 191, .78); }

.rel-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4.5px 12px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 500;
  letter-spacing: .06em;
  color: rgba(226, 204, 178, .9);
  background: rgba(26, 23, 20, .68);
  border: 1px solid rgba(196, 156, 114, .3);
  box-shadow: 0 6px 18px rgba(0, 0, 0, .28);
  backdrop-filter: blur(8px);
  animation: rel-flow-left 10s ease-in-out infinite;
}
.wrap-rel-right .rel-pill { animation: rel-flow-right 11s ease-in-out infinite; }
.rel-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #dfc09d;
  animation: rel-pulse 3s ease-in-out infinite;
}
@keyframes rel-flow-left {
  0%, 100% { transform: translate3d(0, -3.5px, 0); opacity: .58; }
  50% { transform: translate3d(2px, 4px, 0); opacity: .8; }
}
@keyframes rel-flow-right {
  0%, 100% { transform: translate3d(0, 3.5px, 0); opacity: .58; }
  50% { transform: translate3d(-2px, -4px, 0); opacity: .8; }
}
@keyframes rel-pulse {
  0%, 100% { transform: scale(.92); opacity: .48; }
  50% { transform: scale(1.18); opacity: .88; }
}

.particle-canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  z-index: 2;
}

.brand-top {
  position: absolute;
  top: 26px;
  left: 32px;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 12px;
}
.brand-mark {
  width: 38px;
  height: 38px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 11px;
  background: #f4f2ec;
  color: #151412;
  font-family: var(--font-display);
  font-size: 21px;
  font-weight: 600;
}
.brand-name { font-size: 13px; letter-spacing: .08em; color: #cfc9bf; }

/* ====== 第一屏封面 ====== */
.cover-layer {
  position: absolute;
  inset: 0;
  z-index: 5;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 24px;
  transition: opacity .32s ease, transform .4s cubic-bezier(.22, 1, .36, 1), visibility .32s ease;
}
.login-open .cover-layer {
  opacity: 0;
  transform: scale(.97);
  pointer-events: none;
  visibility: hidden;
}

.brand-copy {
  max-width: 820px;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  margin-bottom: 50px;
}
.brand-eyebrow { font-size: 11px; letter-spacing: .28em; color: #b28a67; font-weight: 600; }
.brand-title {
  margin: 18px 0 20px;
  font-family: var(--font-display);
  font-size: clamp(34px, 5.6vw, 62px);
  line-height: 1.18;
  font-weight: 600;
  letter-spacing: .02em;
  color: #faf8f2;
}
.brand-desc { margin: 0; font-size: clamp(13px, 1.35vw, 15.5px); line-height: 1.9; color: #a49e94; letter-spacing: .03em; }

.pipeline-pills {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
  margin-top: 22px;
}
.pill-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 12px;
  border-radius: 999px;
  font-size: 12px;
  color: #d8d2c7;
  background: rgba(255, 255, 255, .045);
  border: 1px solid rgba(255, 255, 255, .1);
  backdrop-filter: blur(6px);
}
.pill-num { font-size: 10px; color: #b28a67; font-weight: 700; }
.pill-arrow { color: rgba(164, 158, 148, .45); font-size: 12px; }

.mobile-entry {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 18px;
  width: min(320px, 100%);
}
.mobile-actions {
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: 14px;
  width: 100%;
}
.action-btn {
  flex: 1;
  height: 44px;
  border-radius: 10px;
  font-size: 14.5px;
  font-weight: 600;
  letter-spacing: .08em;
  cursor: pointer;
  transition: transform .18s ease, box-shadow .2s ease, background .2s ease, border-color .2s ease;
}
.action-btn:active { transform: translateY(1px) scale(.985); }
.action-primary { border: none; background: #f4f2ec; color: #151412; }
.action-primary:hover { background: #fff; box-shadow: 0 8px 24px rgba(244, 242, 236, .18); transform: translateY(-1px); }
.action-ghost { background: rgba(255, 255, 255, .03); color: #f4f2ec; border: 1px solid rgba(255, 255, 255, .2); }
.action-ghost:hover { background: rgba(255, 255, 255, .08); border-color: rgba(178, 138, 103, .55); transform: translateY(-1px); }

.query-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 0 3px;
  border: none;
  border-bottom: 1px solid rgba(216, 181, 148, .42);
  background: transparent;
  font-size: 14px;
  font-weight: 500;
  letter-spacing: .05em;
  color: #d8b594;
  cursor: pointer;
  transition: color .2s ease, border-color .2s ease, transform .2s ease;
}
.query-link:hover { color: #f5dec6; border-bottom-color: #f5dec6; transform: translateY(-1px); }
.query-arrow { font-size: 13px; transition: transform .2s ease; }
.query-link:hover .query-arrow { transform: translateX(2px); }

/* ====== 点击「登录」后的方案 C 横向双栏卡片（低调低奢四层明度） ====== */
.auth-overlay {
  position: absolute;
  inset: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: radial-gradient(circle at 50% 50%, rgba(16, 14, 12, .25) 0%, rgba(10, 9, 8, .58) 100%);
  opacity: 0;
  visibility: hidden;
  pointer-events: none;
  overflow-y: auto;
  overscroll-behavior: contain;
  transition: opacity .32s ease, visibility .32s ease;
}
.login-open .auth-overlay {
  opacity: 1;
  visibility: visible;
  pointer-events: auto;
}

.auth-card {
  position: relative;
  width: min(780px, 94vw);
  display: grid;
  grid-template-columns: 296px 1fr;
  overflow: hidden;
  border-radius: 20px;
  border: 1px solid rgba(222, 192, 157, .28);
  box-shadow:
    0 32px 84px rgba(0, 0, 0, .72),
    0 0 42px rgba(184, 145, 106, .07),
    inset 0 1px 0 rgba(247, 232, 208, .16);
  backdrop-filter: blur(24px);
  transform: translateY(14px) scale(.98);
  transition: transform .38s cubic-bezier(.22, 1, .36, 1);
}
.login-open .auth-card { transform: translateY(0) scale(1); }

/* 排法一：左栏深胡桃黑檀色调 + 保留副文 + 纯净名言 + 清晰底脚 */
.split-aside {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 24px;
  padding: 32px 26px 28px;
  background:
    radial-gradient(circle at 12% 10%, rgba(216, 181, 148, .14), transparent 55%),
    radial-gradient(circle at 88% 92%, rgba(62, 92, 74, .18), transparent 55%),
    linear-gradient(165deg, rgba(35, 31, 27, .94) 0%, rgba(24, 21, 18, .96) 100%);
}
.split-aside::after {
  content: "";
  position: absolute;
  top: 22px;
  bottom: 22px;
  right: 0;
  width: 1px;
  background: linear-gradient(180deg, transparent, rgba(222, 192, 157, .26) 28%, rgba(222, 192, 157, .26) 72%, transparent);
}

.split-kicker { font-size: 10.5px; letter-spacing: .22em; color: #c7a078; font-weight: 600; }
.split-title {
  margin-top: 10px;
  font-family: var(--font-display);
  font-size: 24px;
  line-height: 1.32;
  color: #faf8f2;
}
.split-desc {
  margin: 12px 0 0;
  font-size: 12.5px;
  line-height: 1.72;
  color: #a9a196;
}

.quote-box {
  position: relative;
  padding: 8px 12px 8px 14px;
  border-radius: 0 10px 10px 0;
  border-left: 2px solid rgba(222, 192, 157, .62);
  background: linear-gradient(90deg, rgba(222, 192, 157, .06), transparent);
  cursor: pointer;
  user-select: none;
  transition: border-color .2s ease, background .2s ease;
}
.quote-box:hover {
  border-left-color: #f5dec6;
  background: linear-gradient(90deg, rgba(222, 192, 157, .1), transparent);
}
.quote-text {
  font-family: var(--font-display);
  font-size: 14.5px;
  line-height: 1.75;
  color: #f1ece3;
  letter-spacing: .02em;
}
.quote-author {
  margin-top: 8px;
  text-align: right;
  font-size: 12px;
  color: #d3b28e;
}

.split-foot {
  padding-top: 14px;
  border-top: 1px solid rgba(222, 192, 157, .14);
  font-size: 12.5px;
  font-weight: 500;
  letter-spacing: .14em;
  color: #dfd6c7;
  display: flex;
  align-items: center;
  gap: 6px;
}
.split-foot-dot { color: #dec09d; font-weight: 700; }

/* 右栏暖炭磨砂工作台 */
.auth-main {
  padding: 30px 34px 28px;
  background:
    radial-gradient(circle at 85% 12%, rgba(222, 192, 157, .08), transparent 48%),
    linear-gradient(180deg, rgba(45, 41, 36, .92) 0%, rgba(33, 30, 26, .94) 100%);
}
.card-top-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.back-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  color: #dec09d;
  background: transparent;
  border: none;
  cursor: pointer;
  padding: 4px 0;
  transition: color .2s ease, transform .2s ease;
}
.back-link:hover { color: #faf8f2; transform: translateX(-2px); }
.card-badge {
  font-size: 11px;
  color: #b6ae9f;
  letter-spacing: .06em;
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(255, 255, 255, .045);
  border: 1px solid rgba(255, 255, 255, .08);
}

.form-title {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: 600;
  letter-spacing: .04em;
  color: #faf8f2;
}
.form-sub { margin: 6px 0 20px; font-size: 12.5px; color: #aba499; }

.field-group { margin-bottom: 15px; position: relative; }
.field-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 7px;
}
.field-label { font-size: 12.5px; font-weight: 500; color: #e2dcd2; }
.field-tip { font-size: 11px; color: #9c9489; }

/* 历史账号已并入账号输入框 */
.account-combo .account-input { padding-right: 14px; }
.account-combo.has-history .account-input { padding-right: 40px; }
.account-combo.open .account-input {
  border-color: rgba(222, 192, 157, .72);
  background: rgba(14, 13, 11, .92);
  box-shadow: 0 0 0 3px rgba(222, 192, 157, .14);
}
.account-history-toggle {
  position: absolute;
  right: 6px;
  width: 28px;
  height: 28px;
  padding: 0;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: #b5ad9f;
  display: grid;
  place-items: center;
  cursor: pointer;
  transition: background .15s ease, color .15s ease;
}
.account-history-toggle:hover { background: rgba(222, 192, 157, .12); color: #ecd1b0; }
.account-combo.open .account-history-toggle { background: rgba(222, 192, 157, .12); color: #ecd1b0; }
.history-chevron {
  display: inline-block;
  font-size: 10px;
  line-height: 1;
  color: currentColor;
  transition: transform .2s ease;
}
.account-combo.open .history-chevron { transform: rotate(180deg); }

.history-menu {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  right: 0;
  z-index: 50;
  border-radius: 12px;
  background: #221f1b;
  border: 1px solid rgba(222, 192, 157, .28);
  box-shadow: 0 18px 40px rgba(0, 0, 0, .68);
  padding: 6px;
  display: none;
  max-height: 220px;
  overflow-y: auto;
}
.account-combo.open .history-menu { display: block; }

.history-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background .15s ease;
}
.history-option:hover { background: rgba(222, 192, 157, .12); }
.history-option.selected { background: rgba(222, 192, 157, .18); }

.history-opt-main { display: flex; align-items: center; gap: 9px; min-width: 0; }
.history-avatar {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  background: rgba(222, 192, 157, .2);
  color: #ecd1b0;
  font-size: 12px;
  font-weight: 600;
  display: grid;
  place-items: center;
  flex: none;
}
.history-info { display: flex; flex-direction: column; min-width: 0; }
.history-acc { font-size: 13px; color: #faf8f2; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.history-meta { font-size: 11px; color: #a39b90; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.history-opt-right { display: flex; align-items: center; gap: 6px; flex: none; }
.saved-tag { font-size: 10px; padding: 2px 6px; border-radius: 5px; background: rgba(103, 194, 58, .16); color: #a6de89; border: 1px solid rgba(103, 194, 58, .28); }
.account-only-tag { font-size: 10px; padding: 2px 6px; border-radius: 5px; background: rgba(255, 255, 255, .08); color: #aba397; }
.history-del {
  width: 20px;
  height: 20px;
  border-radius: 5px;
  border: none;
  background: transparent;
  color: #8c8478;
  font-size: 14px;
  line-height: 1;
  cursor: pointer;
  display: grid;
  place-items: center;
}
.history-del:hover { background: rgba(255, 100, 100, .16); color: #ff9c9c; }
.history-empty { padding: 14px 10px; text-align: center; font-size: 12px; color: #8b8479; }

/* 深色质感输入框 */
.dark-input-wrap { position: relative; display: flex; align-items: center; }
.dark-input {
  width: 100%;
  height: 42px;
  padding: 0 13px;
  border-radius: 10px;
  background: rgba(18, 17, 15, .72);
  border: 1px solid rgba(255, 255, 255, .14);
  color: #faf8f2;
  font-size: 14px;
  outline: none;
  transition: border-color .2s ease, box-shadow .2s ease, background .2s ease;
}
.dark-input-pwd { padding-right: 48px; }
.dark-input::placeholder { color: #787167; }
.dark-input:focus {
  border-color: rgba(222, 192, 157, .72);
  background: rgba(14, 13, 11, .92);
  box-shadow: 0 0 0 3px rgba(222, 192, 157, .14);
}

.pwd-toggle {
  position: absolute;
  right: 10px;
  background: transparent;
  border: none;
  color: #9e968a;
  font-size: 12px;
  cursor: pointer;
  padding: 4px;
}
.pwd-toggle:hover { color: #dec09d; }

.remember-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 4px 0 18px;
  font-size: 12.5px;
  color: #c0b9ad;
}
.checkbox-label { display: inline-flex; align-items: center; gap: 8px; cursor: pointer; user-select: none; }
.checkbox-label input { accent-color: #dec09d; width: 14px; height: 14px; cursor: pointer; }
.clear-records-btn {
  background: transparent;
  border: none;
  padding: 2px 0;
  color: #dec09d;
  font-size: 12.5px;
  font-weight: 500;
  text-decoration: none;
  cursor: pointer;
  transition: color .15s ease;
}
.clear-records-btn:hover:not(:disabled) { color: #f5dec6; }
.clear-records-btn:disabled { color: #6b655c; cursor: not-allowed; }

.submit-btn {
  width: 100%;
  height: 44px;
  border: none;
  border-radius: 10px;
  background: linear-gradient(180deg, #faf7f1 0%, #ede6da 100%);
  color: #171512;
  font-size: 14.5px;
  font-weight: 600;
  letter-spacing: .08em;
  cursor: pointer;
  box-shadow: 0 6px 20px rgba(0, 0, 0, .3), inset 0 1px 0 rgba(255, 255, 255, .9);
  transition: transform .18s ease, box-shadow .2s ease, background .2s ease;
}
.submit-btn:hover:not(:disabled) {
  background: linear-gradient(180deg, #ffffff 0%, #f5efe5 100%);
  box-shadow: 0 10px 26px rgba(222, 192, 157, .22);
  transform: translateY(-1px);
}
.submit-btn:disabled { opacity: .7; cursor: wait; }

.card-foot {
  margin-top: 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12.5px;
}
.card-foot-link {
  border: none;
  background: transparent;
  padding: 0 0 2px;
  color: #dec09d;
  font-size: 13px;
  font-weight: 500;
  border-bottom: 1px solid rgba(222, 192, 157, .42);
  cursor: pointer;
  transition: color .15s ease, border-color .15s ease;
}
.card-foot-link:hover { color: #f5dec6; border-bottom-color: #f5dec6; }

/* ====== 温润宣纸居中弹窗（申请账号 / 申请已提交 / 查询申请结果） ====== */
:deep(.el-overlay) {
  background-color: rgba(10, 9, 8, .62);
  backdrop-filter: blur(5px);
}
:deep(.warm-paper-dialog.el-dialog) {
  background: #f2ede2;
  border: 1px solid rgba(184, 145, 106, .38);
  border-radius: 16px;
  box-shadow: 0 28px 70px rgba(0, 0, 0, .62), inset 0 1px 0 rgba(255, 253, 248, .7);
  padding: 20px 24px;
}
:deep(.warm-paper-dialog .el-dialog__header) {
  padding: 0 0 14px;
  margin-right: 0;
  border-bottom: 1px solid rgba(138, 90, 59, .14);
}
:deep(.warm-paper-dialog .el-dialog__title) {
  font-family: var(--font-display);
  font-size: 18px;
  font-weight: 600;
  color: #1e1a15;
  letter-spacing: .03em;
}
:deep(.warm-paper-dialog .el-dialog__headerbtn .el-dialog__close) {
  color: #7c7366;
}
:deep(.warm-paper-dialog .el-dialog__headerbtn:hover .el-dialog__close) {
  color: #24201b;
}
:deep(.warm-paper-dialog .el-dialog__body) {
  padding: 16px 0 8px;
  color: #2c261f;
}
:deep(.warm-paper-dialog .el-dialog__footer) {
  padding: 14px 0 0;
  border-top: 1px solid rgba(138, 90, 59, .14);
}
:deep(.warm-paper-dialog .el-form-item__label) {
  color: #463f36;
  font-weight: 500;
}
:deep(.warm-paper-dialog .el-input__wrapper),
:deep(.warm-paper-dialog .el-select__wrapper),
:deep(.warm-paper-dialog .el-textarea__inner) {
  background-color: #fbf8f1;
  box-shadow: 0 0 0 1px #d4cab8 inset;
  color: #201c17;
}
:deep(.warm-paper-dialog .el-input__wrapper:hover),
:deep(.warm-paper-dialog .el-select__wrapper:hover),
:deep(.warm-paper-dialog .el-textarea__inner:hover) {
  box-shadow: 0 0 0 1px #b69b7f inset;
}
:deep(.warm-paper-dialog .el-input__wrapper.is-focus),
:deep(.warm-paper-dialog .el-select__wrapper.is-focused),
:deep(.warm-paper-dialog .el-textarea__inner:focus) {
  background-color: #fffdf8;
  box-shadow: 0 0 0 1px #8a5a3b inset, 0 0 0 3px rgba(138, 90, 59, .14);
}
:deep(.warm-paper-dialog .el-input__count),
:deep(.warm-paper-dialog .el-input__count-inner) {
  background: transparent;
  color: #8b8173;
}
:deep(.warm-paper-dialog .el-dialog__footer .el-button--default) {
  background: #e9e2d4;
  border-color: #cfc4b0;
  color: #4b4338;
}
:deep(.warm-paper-dialog .el-dialog__footer .el-button--default:hover) {
  background: #e1d8c7;
  color: #1f1b16;
}
:deep(.warm-paper-dialog .el-dialog__footer .el-button--primary) {
  background: #6c4630;
  border-color: #5d3b27;
  color: #faf7f1;
}
:deep(.warm-paper-dialog .el-dialog__footer .el-button--primary:hover) {
  background: #5a3926;
  border-color: #4f3120;
}

.apply-tip {
  margin: 0 0 16px;
  padding: 10px 13px;
  border-radius: 10px;
  background: #e7e0d2;
  border: 1px solid rgba(138, 90, 59, .14);
  color: #635a4e;
  font-size: 12.5px;
  line-height: 1.65;
}
.field-hint { width: 100%; margin-top: 4px; font-size: 12px; line-height: 1.5; color: #7d7365; }

.dialog-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.dialog-actions :deep(.el-button + .el-button) { margin-left: 0; }
.apply-id { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.apply-id-label { flex: none; color: #463f36; font-size: 13px; }
.hint-line { margin-top: 8px; color: #736a5d; font-size: 12px; line-height: 1.6; }
.result-line { line-height: 1.9; word-break: break-all; }
.credential-card { margin: 10px 0 8px; padding: 12px; border-radius: 10px; background: #fbf8f1; border: 1px solid #c9d7c5; }
.credential-title { font-weight: 600; color: #2f6b3f; margin-bottom: 6px; }
.credential-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 6px 0; border-bottom: 1px dashed #dfd6c7; }
.credential-row:last-of-type { border-bottom: none; }
.credential-label { color: #6c6356; font-size: 13px; flex: none; }
.credential-value { font-family: ui-monospace, Consolas, monospace; font-size: 14px; color: #201c17; background: #efe9dc; padding: 3px 8px; border-radius: 6px; word-break: break-all; }

@media (max-width: 1120px) {
  .arg-node, .rel-pill, .graph-svg { opacity: .35; }
}
@media (max-width: 820px) {
  .graph-stage { display: none; }
  .auth-card {
    grid-template-columns: 1fr;
    width: min(420px, 94vw);
  }
  .split-aside { display: none; }
}
@media (max-width: 640px) {
  .brand-top { top: 20px; left: 20px; }
  .brand-title { font-size: clamp(28px, 8.4vw, 40px); margin: 14px 0 16px; }
  .brand-desc { font-size: 13px; line-height: 1.8; }
  .auth-main { padding: 24px 22px 22px; }
}
@media (max-height: 620px) {
  .brand-title { font-size: clamp(26px, 5vw, 38px); margin: 10px 0 12px; }
  .brand-desc { line-height: 1.65; }
}
</style>
