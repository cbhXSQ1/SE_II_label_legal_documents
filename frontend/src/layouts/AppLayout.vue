<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { useAiStore } from '@/store/ai'
import { useChatStore } from '@/store/chat'
import { authApi } from '@/api'
import { navFor } from '@/utils/nav'
import NotificationBell from '@/components/NotificationBell.vue'
import AiAssistantDrawer from '@/components/AiAssistantDrawer.vue'

const auth = useAuthStore()
const ai = useAiStore()
const chat = useChatStore()
const router = useRouter()
const route = useRoute()
// 每次进入主框架（登录或切换身份后）默认回到“网站介绍与法律咨询”上下文
ai.resetForLayout()
// 账号/身份变化时同步清空任务讨论与 AI 会话，避免沿用上一个身份的对话
watch(
  () => [auth.accountId, auth.identity],
  (next, prev) => {
    if (!prev) return
    if (next[0] !== prev[0] || next[1] !== prev[1]) {
      chat.reset()
      ai.resetForLayout()
    }
  }
)

const SIDEBAR_KEY = 'seii.sidebarCollapsed'
const storedSidebar = localStorage.getItem(SIDEBAR_KEY)
const collapsed = ref(storedSidebar == null ? window.innerWidth <= 1100 : storedSidebar === '1')
let narrowViewport = window.innerWidth <= 900

const nav = computed(() => navFor(auth.identity))
const activePath = computed(() => (route.path === '/' ? '/' : route.path))
const avatarText = computed(() => String(auth.name || auth.identityName || '·').slice(0, 1))

function toggleSidebar() {
  collapsed.value = !collapsed.value
  localStorage.setItem(SIDEBAR_KEY, collapsed.value ? '1' : '0')
}
function onResize() {
  const nextNarrow = window.innerWidth <= 900
  if (nextNarrow !== narrowViewport) {
    narrowViewport = nextNarrow
    collapsed.value = nextNarrow
    localStorage.setItem(SIDEBAR_KEY, nextNarrow ? '1' : '0')
  }
}
function onMenuSelect() {
  if (window.innerWidth <= 900 && !collapsed.value) {
    collapsed.value = true
    localStorage.setItem(SIDEBAR_KEY, '1')
  }
}
let sessionChannel = null
function onSessionBroadcast(event) {
  const payload = event?.data || {}
  if (payload.type !== 'login' || !payload.accountId) return
  if (payload.accountId === auth.accountId && payload.credential && payload.credential !== auth.credential) {
    auth.logoutLocal()
    router.replace({ path: '/login', query: { replaced: '1' } })
  }
}
function validateSessionOnFocus() {
  if (!auth.credential || document.visibilityState === 'hidden') return
  authApi.options({ silent: true }).catch(() => {})
}
onMounted(() => {
  window.addEventListener('resize', onResize)
  window.addEventListener('focus', validateSessionOnFocus)
  if (typeof BroadcastChannel !== 'undefined') {
    try {
      sessionChannel = new BroadcastChannel('seii.session.single')
      sessionChannel.addEventListener('message', onSessionBroadcast)
    } catch (e) {
      sessionChannel = null
    }
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  window.removeEventListener('focus', validateSessionOnFocus)
  if (sessionChannel) {
    try { sessionChannel.close() } catch (e) { /* ignore */ }
    sessionChannel = null
  }
})

const ICONS = {
  工作台: 'HomeFilled', 我的通知: 'Bell',
  账号申请: 'UserFilled', 账号审批: 'UserFilled', 新单位申请: 'OfficeBuilding', 新单位审批: 'OfficeBuilding',
  单位管理: 'OfficeBuilding', 单位成员: 'User', 账号列表: 'User', 账号管理: 'Management',
  标注指南: 'Document', 总体情况: 'DataAnalysis', 分析中心: 'DataAnalysis',
  任务总览: 'DataBoard', 文书列表: 'Files', 全部任务: 'List', 任务列表: 'List', 任务进度: 'TrendCharts', 导出: 'Download',
  我的任务: 'List', 标注任务: 'EditPen', 标注工作台: 'EditPen',
  裁定任务: 'ScaleToOriginal', 比对与裁定: 'ScaleToOriginal',
  图示审查: 'Picture', 最终版本: 'CircleCheck', 最终确认: 'CircleCheck', 专家问题: 'QuestionFilled', 待回复问题: 'QuestionFilled',
  上传文书: 'Upload', 知识点: 'Collection', 学习材料: 'Reading', 练习任务: 'Tickets',
  班级学习情况: 'PieChart', 针对性练习: 'Aim', 教师反馈: 'ChatDotRound',
  作答记录: 'DocumentChecked', 学习情况: 'PieChart',
  导入班级名单: 'UploadFilled', 班级管理: 'School',
  资料阅读: 'Reading', 疑难问题文档: 'Notebook', AI供应商: 'Cpu', AI对话记录: 'ChatDotRound'
}
function iconFor(item) {
  return ICONS[item.title] || 'Document'
}

function onReSelect() {
  ai.clearScope()
  chat.reset()
  router.push('/select')
}
async function onLogout() {
  ai.clearScope()
  chat.reset()
  await router.replace('/login')
  await auth.logout()
}
async function copyLink() {
  try {
    await navigator.clipboard.writeText(window.location.href)
    ElMessage.success('当前页链接已复制')
  } catch (e) {
    ElMessage.warning('复制失败，请手动复制地址栏')
  }
}
</script>

<template>
  <el-container class="h-100 shell">
    <div v-if="!collapsed" class="sidebar-backdrop" @click="toggleSidebar" />
    <el-aside :width="collapsed ? '76px' : '248px'" class="aside" :class="{ collapsed }">
      <div class="aside-inner">
        <div class="brand">
          <button class="brand-mark" type="button" :title="collapsed ? '展开侧栏' : '收起侧栏'" :aria-label="collapsed ? '展开侧栏' : '收起侧栏'" @click="toggleSidebar">法</button>
          <div v-if="!collapsed" class="brand-text">
            <div class="brand-title">法律论证</div>
            <div class="brand-sub">标注与教学支持系统</div>
          </div>
          <el-button v-if="!collapsed" text circle class="collapse-btn" title="收起侧栏" @click="toggleSidebar">
            <el-icon><Fold /></el-icon>
          </el-button>
        </div>

        <div v-if="!collapsed" class="menu-label">导航</div>
        <el-menu :default-active="activePath" router class="menu" @select="onMenuSelect">
          <el-tooltip
            v-for="item in nav"
            :key="item.path"
            :content="item.title"
            placement="right"
            :disabled="!collapsed"
            :show-after="150"
          >
            <el-menu-item :index="item.path" :title="item.title" :aria-label="item.title">
              <el-icon><component :is="iconFor(item)" /></el-icon>
              <span>{{ item.title }}</span>
            </el-menu-item>
          </el-tooltip>
        </el-menu>

        <el-tooltip :content="`${auth.systemName} · ${auth.identityName}`" placement="right" :disabled="!collapsed">
          <div class="aside-foot">
            <span class="foot-dot" />
            <div v-if="!collapsed" class="foot-text">
              <div class="foot-label">{{ auth.systemName }}</div>
              <div class="foot-role">{{ auth.identityName }}</div>
            </div>
          </div>
        </el-tooltip>
      </div>
    </el-aside>

    <el-container class="content">
      <el-header class="header">
        <div class="head-left">
          <el-tooltip :content="collapsed ? '展开侧栏' : '收起侧栏'" placement="bottom">
            <el-button text circle class="sidebar-toggle" :aria-label="collapsed ? '展开侧栏' : '收起侧栏'" @click="toggleSidebar">
              <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
            </el-button>
          </el-tooltip>
          <transition name="title" mode="out-in">
            <span class="page-title" :key="route.path">{{ route.meta.title || '工作台' }}</span>
          </transition>
          <span class="crumb">{{ auth.systemName }} · {{ auth.identityName }}</span>
        </div>
        <div class="header-actions">
          <el-tooltip content="复制当前页链接" placement="bottom">
            <el-button text circle class="link-btn" aria-label="复制当前页链接" @click="copyLink">
              <el-icon><Link /></el-icon>
            </el-button>
          </el-tooltip>
          <NotificationBell />
          <el-dropdown trigger="click">
            <span class="user-chip">
              <span class="avatar">{{ avatarText }}</span>
              <span class="user-text">{{ auth.name }}</span>
              <el-icon class="chev"><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="router.push('/profile')">个人资料</el-dropdown-item>
                <el-dropdown-item @click="onReSelect">重新选择身份</el-dropdown-item>
                <el-dropdown-item divided @click="onLogout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="main">
        <router-view v-slot="{ Component }">
          <transition name="page" mode="out-in">
            <component :is="Component" :key="route.path" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
    <AiAssistantDrawer />
  </el-container>
</template>

<style scoped>
.shell { background: var(--paper); height: 100vh; overflow: hidden; }

.aside { height: 100%; min-height: 0; background: #151412; color: #fff; position: relative; overflow: hidden; flex: none; transition: width var(--dur-slow) var(--ease-out); }
.sidebar-backdrop { display: none; }
.aside::before {
  content: "";
  position: absolute;
  inset: -20% -40% auto auto;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle, rgba(255, 255, 255, .07), transparent 68%);
  pointer-events: none;
}
.aside-inner { position: relative; height: 100%; min-height: 0; display: flex; flex-direction: column; }

.brand { display: flex; align-items: center; gap: 12px; padding: 22px 18px 20px; }
.brand-mark {
  width: 38px;
  height: 38px;
  flex: none;
  display: grid;
  place-items: center;
  border: 0;
  padding: 0;
  cursor: pointer;
  border-radius: 11px;
  background: #f4f2ec;
  color: #151412;
  font-family: var(--font-display);
  font-size: 21px;
  font-weight: 600;
  line-height: 1;
  box-shadow: 0 2px 10px rgba(0, 0, 0, .25);
  transition: transform var(--dur) var(--ease-spring);
}
.brand:hover .brand-mark { transform: rotate(-4deg) scale(1.04); }
.brand-text { min-width: 0; }
.brand-title { font-family: var(--font-display); font-size: 17px; font-weight: 600; letter-spacing: .08em; color: #f7f4ed; }
.brand-sub { margin-top: 2px; font-size: 11px; color: #8d887f; letter-spacing: .04em; white-space: nowrap; }
.collapse-btn { margin-left: auto; color: #8d887f; width: 28px; height: 28px; transition: color var(--dur) ease, background var(--dur) ease; }
.collapse-btn:hover { color: #fff; background: rgba(255, 255, 255, .08); }

.menu-label { padding: 6px 26px 8px; font-size: 10px; letter-spacing: .18em; color: #6f6a62; }

.menu {
  border-right: none;
  background: transparent;
  padding: 0 10px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  overscroll-behavior-y: contain;
}
.menu :deep(.el-menu-item) {
  height: 44px;
  line-height: 44px;
  margin: 2px 0;
  padding: 0 14px !important;
  border-radius: 10px;
  color: #b5b0a7;
  font-size: 13.5px;
  transition: background var(--dur) ease, color var(--dur) ease, transform var(--dur) var(--ease-out);
}
.menu :deep(.el-menu-item .el-icon) { font-size: 17px; transition: transform var(--dur) var(--ease-out); }
.menu :deep(.el-menu-item:hover) { background: rgba(255, 255, 255, .06); color: #fff; }
.menu :deep(.el-menu-item:hover .el-icon) { transform: translateX(1px); }
.menu :deep(.el-menu-item.is-active) {
  background: #f7f4ed;
  color: #151412;
  font-weight: 600;
  box-shadow: 0 4px 14px rgba(0, 0, 0, .22);
}
.menu :deep(.el-menu-item.is-active .el-icon) { color: #151412; }

.aside-foot {
  margin-top: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 18px 22px 22px;
  border-top: 1px solid rgba(255, 255, 255, .07);
}
.foot-dot { width: 8px; height: 8px; border-radius: 50%; background: #7fae8b; box-shadow: 0 0 0 4px rgba(127, 174, 139, .12); flex: none; }
.foot-text { min-width: 0; }
.foot-label { font-size: 11px; color: #8d887f; }
.foot-role { font-size: 13px; color: #f0ede6; font-weight: 500; }

.aside.collapsed .brand { justify-content: center; padding: 20px 10px; }
.aside.collapsed .brand-text,
.aside.collapsed .menu-label,
.aside.collapsed .collapse-btn { display: none; }
.aside.collapsed .menu { padding: 0 8px; }
.aside.collapsed .menu :deep(.el-menu-item) { justify-content: center; padding: 0 !important; }
.aside.collapsed .menu :deep(.el-menu-item span) { display: none; }
.aside.collapsed .menu :deep(.el-menu-item .el-icon) { margin: 0; }
.aside.collapsed .aside-foot { justify-content: center; padding: 18px 8px 22px; }

.content { min-width: 0; height: 100%; min-height: 0; overflow: hidden; display: flex; flex-direction: column; }

.header {
  height: 64px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 28px;
  background: rgba(244, 242, 236, .86);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--line);
  position: sticky;
  top: 0;
  z-index: 20;
}
.head-left { display: flex; align-items: baseline; gap: 12px; min-width: 0; }
.sidebar-toggle { color: var(--muted); width: 32px; height: 32px; margin-right: 2px; transition: color var(--dur) ease, background var(--dur) ease, transform var(--dur) var(--ease-out); }
.sidebar-toggle:hover { color: var(--ink); background: #efe9df; transform: translateX(-1px); }
.page-title { font-family: var(--font-display); font-size: 20px; font-weight: 600; letter-spacing: .03em; color: var(--ink); white-space: nowrap; }
.crumb { font-size: 12px; color: var(--faint); letter-spacing: .03em; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.header-actions { display: flex; align-items: center; gap: 8px; flex: none; }
.link-btn { color: var(--muted); width: 32px; height: 32px; transition: color var(--dur) ease, background var(--dur) ease, transform var(--dur) var(--ease-out); }
.link-btn:hover { color: var(--ink); background: #efe9df; transform: translateY(-1px); }
.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  padding: 5px 10px 5px 5px;
  border-radius: 999px;
  border: 1px solid transparent;
  transition: background var(--dur) ease, border-color var(--dur) ease;
  max-width: 190px;
}
.user-chip:hover { background: #fffdfa; border-color: var(--line); }
.avatar {
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: var(--ink);
  color: #fffdfa;
  font-size: 13px;
  font-weight: 600;
}
.user-text { font-size: 13.5px; color: var(--ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.chev { color: var(--faint); font-size: 12px; transition: transform var(--dur) var(--ease-out); }
.user-chip:hover .chev { transform: translateY(1px); }

.main {
  background: var(--paper);
  padding: 26px 30px 40px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  overscroll-behavior-y: contain;
  scrollbar-gutter: stable;
}

@media (max-width: 1200px) {
  .header { padding: 0 18px; }
  .crumb { display: none; }
  .main { padding: 20px 18px 32px; }
}
@media (max-width: 900px) {
  .aside:not(.collapsed) { position: fixed; left: 0; top: 0; bottom: 0; z-index: 50; box-shadow: 0 24px 60px rgba(0, 0, 0, .36); }
  .sidebar-backdrop { display: block; position: fixed; inset: 0; z-index: 45; background: rgba(21, 20, 18, .38); backdrop-filter: blur(2px); animation: fade-in var(--dur) ease both; }
}
@media (max-width: 560px) {
  .page-title { font-size: 17px; }
  .user-text, .chev { display: none; }
  .user-chip { padding: 4px; }
}
</style>
