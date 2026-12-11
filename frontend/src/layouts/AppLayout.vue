<script setup>
import { computed } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import { navFor } from '@/utils/nav'
import NotificationBell from '@/components/NotificationBell.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const mockMode = import.meta.env.VITE_USE_MOCK !== 'false'

const nav = computed(() => navFor(auth.identity))
const activePath = computed(() => (route.path === '/' ? '/' : route.path))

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
</script>

<template>
  <el-container class="h-100">
    <el-aside width="232px" class="aside">
      <div class="logo">法律论证标注<br />与教学支持系统</div>
      <el-menu :default-active="activePath" router class="menu">
        <el-menu-item v-for="item in nav" :key="item.path" :index="item.path">
          <el-icon><component :is="iconFor(item)" /></el-icon>
          <span>{{ item.title }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <div class="sys-name">
          <el-tag size="small" type="primary" effect="dark">{{ auth.systemName }}</el-tag>
          <span class="id-name">{{ auth.identityName }}</span>
          <el-tag v-if="mockMode" size="small" type="warning" effect="plain">Mock 演示数据</el-tag>
        </div>
        <div class="header-actions">
          <NotificationBell />
          <el-dropdown trigger="click">
            <span class="user-name">
              <el-icon><UserFilled /></el-icon><span class="user-text">{{ auth.name }}</span>
              <el-icon><ArrowDown /></el-icon>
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
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.aside { background: linear-gradient(180deg, #1e2b3c 0%, #17202e 100%); color: #fff; }
.logo { color: #fff; font-size: 16px; font-weight: 700; padding: 20px 18px; line-height: 1.45; letter-spacing: .5px; border-bottom: 1px solid rgba(255,255,255,.08); }
.menu { border-right: none; background: transparent; }
.menu :deep(.el-menu-item) { color: #b8c0cc; height: 48px; line-height: 48px; }
.menu :deep(.el-menu-item:hover) { background: rgba(255,255,255,.06); color: #fff; }
.menu :deep(.el-menu-item.is-active) { color: #fff; background: linear-gradient(90deg, #409eff, #2f7fd8); }
.header { display: flex; align-items: center; justify-content: space-between; gap: 8px; background: #fff; border-bottom: 1px solid #ebeef5; box-shadow: 0 1px 4px rgba(0,21,41,.04); }
.sys-name { display: flex; align-items: center; gap: 8px; font-size: 14px; min-width: 0; }
.id-name { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.header-actions { display: flex; align-items: center; gap: 6px; flex: none; }
.user-name { display: inline-flex; align-items: center; gap: 4px; cursor: pointer; color: #303133; max-width: 180px; }
.user-text { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.main { background: #f0f2f5; padding: 16px; overflow: auto; }

@media (max-width: 768px) {
  .aside { width: 68px !important; }
  .logo { display: none; }
  .menu :deep(.el-menu-item) { padding: 0 !important; justify-content: center; }
  .menu :deep(.el-menu-item span) { display: none; }
  .header { padding: 0 10px; }
  .sys-name .el-tag { display: none; }
  .id-name { font-size: 13px; }
  .main { padding: 10px; }
}
@media (max-width: 480px) {
  .id-name, .user-text { display: none; }
  .user-name { max-width: none; }
}
</style>
