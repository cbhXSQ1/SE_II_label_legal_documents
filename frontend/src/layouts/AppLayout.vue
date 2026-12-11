<script setup>
import { computed } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { navFor } from '@/utils/nav'
import NotificationBell from '@/components/NotificationBell.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const nav = computed(() => navFor(auth.identity))
const activePath = computed(() => (route.path === '/' ? '/' : route.path))
const avatarText = computed(() => String(auth.name || auth.identityName || '·').slice(0, 1))

const ICONS = {
  账号申请: 'UserFilled', 账号列表: 'User', 标注指南: 'Document', 总体情况: 'DataAnalysis',
  任务总览: 'DataBoard', 文书列表: 'Files', 任务列表: 'List', 任务进度: 'TrendCharts', 导出: 'Download',
  我的任务: 'List', 标注工作台: 'EditPen', 比对与裁定: 'ScaleToOriginal',
  图示审查: 'Picture', 最终版本: 'CircleCheck', 最终确认: 'CircleCheck', 待回复问题: 'QuestionFilled',
  上传文书: 'Upload', 知识点: 'Collection', 学习材料: 'Reading', 练习任务: 'Tickets',
  班级学习情况: 'PieChart', 针对性练习: 'Aim', 教师反馈: 'ChatDotRound',
  作答记录: 'DocumentChecked', 学习情况: 'PieChart',
  导入班级名单: 'UploadFilled', 班级管理: 'School', 账号管理: 'Management'
}
function iconFor(item) {
  return ICONS[item.title] || 'Document'
}

function onReSelect() {
  router.push('/select')
}
async function onLogout() {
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
    <el-aside width="248px" class="aside">
      <div class="aside-inner">
        <div class="brand">
          <div class="brand-mark">法</div>
          <div class="brand-text">
            <div class="brand-title">法律论证</div>
            <div class="brand-sub">标注与教学支持系统</div>
          </div>
        </div>

        <div class="menu-label">导航</div>
        <el-menu :default-active="activePath" router class="menu">
          <el-menu-item v-for="item in nav" :key="item.path" :index="item.path" :title="item.title" :aria-label="item.title">
            <el-icon><component :is="iconFor(item)" /></el-icon>
            <span>{{ item.title }}</span>
          </el-menu-item>
        </el-menu>

        <div class="aside-foot">
          <span class="foot-dot" />
          <div class="foot-text">
            <div class="foot-label">{{ auth.systemName }}</div>
            <div class="foot-role">{{ auth.identityName }}</div>
          </div>
        </div>
      </div>
    </el-aside>

    <el-container class="content">
      <el-header class="header">
        <div class="head-left">
          <transition name="title" mode="out-in">
            <span class="page-title" :key="route.path">{{ route.meta.title || '工作台' }}</span>
          </transition>
          <span class="crumb">{{ auth.systemName }} · {{ auth.identityName }}</span>
        </div>
        <div class="header-actions">
          <el-tooltip content="复制当前页链接" placement="bottom">
            <el-button text circle class="link-btn" @click="copyLink">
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
  </el-container>
</template>

<style scoped>
.shell { background: var(--paper); }

.aside { background: #151412; color: #fff; position: relative; overflow: hidden; }
.aside::before {
  content: "";
  position: absolute;
  inset: -20% -40% auto auto;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle, rgba(255, 255, 255, .07), transparent 68%);
  pointer-events: none;
}
.aside-inner { position: relative; height: 100%; display: flex; flex-direction: column; }

.brand { display: flex; align-items: center; gap: 12px; padding: 22px 18px 20px; }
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
  line-height: 1;
  box-shadow: 0 2px 10px rgba(0, 0, 0, .25);
  transition: transform var(--dur) var(--ease-spring);
}
.brand:hover .brand-mark { transform: rotate(-4deg) scale(1.04); }
.brand-text { min-width: 0; }
.brand-title { font-family: var(--font-display); font-size: 17px; font-weight: 600; letter-spacing: .08em; color: #f7f4ed; }
.brand-sub { margin-top: 2px; font-size: 11px; color: #8d887f; letter-spacing: .04em; white-space: nowrap; }

.menu-label { padding: 6px 26px 8px; font-size: 10px; letter-spacing: .18em; color: #6f6a62; }

.menu { border-right: none; background: transparent; padding: 0 10px; }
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

.content { min-width: 0; }

.header {
  height: 64px;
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

.main { background: var(--paper); padding: 26px 30px 40px; overflow: auto; }

@media (max-width: 1200px) {
  .aside { width: 76px !important; }
  .brand { justify-content: center; padding: 20px 10px; }
  .brand-mark { width: 36px; height: 36px; font-size: 20px; }
  .brand-text, .menu-label, .aside-foot { display: none; }
  .menu { padding: 0 8px; }
  .menu :deep(.el-menu-item) { justify-content: center; padding: 0 !important; }
  .menu :deep(.el-menu-item span) { display: none; }
  .menu :deep(.el-menu-item .el-icon) { margin: 0; }
  .header { padding: 0 18px; }
  .crumb { display: none; }
  .main { padding: 20px 18px 32px; }
}
@media (max-width: 560px) {
  .page-title { font-size: 17px; }
  .user-text, .chev { display: none; }
  .user-chip { padding: 4px; }
}
</style>
