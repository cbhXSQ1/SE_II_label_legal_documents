<script setup>
import { computed } from 'vue'
import { useAuthStore } from '@/store/auth'
import AdminWorkbench from './workbench/AdminWorkbench.vue'
import TeachingAdminWorkbench from './workbench/TeachingAdminWorkbench.vue'
import TaskManagerWorkbench from './workbench/TaskManagerWorkbench.vue'
import AnnotatorWorkbench from './workbench/AnnotatorWorkbench.vue'
import ArbiterWorkbench from './workbench/ArbiterWorkbench.vue'
import ExpertWorkbench from './workbench/ExpertWorkbench.vue'
import TeacherWorkbench from './workbench/TeacherWorkbench.vue'
import StudentWorkbench from './workbench/StudentWorkbench.vue'

const auth = useAuthStore()

// 每个身份进入首页看到的是自己的待办工作台，而不是同一套快捷入口。
const WORKBENCHES = {
  ADMIN: AdminWorkbench,
  TEACHING_ADMIN: TeachingAdminWorkbench,
  TASK_MANAGER: TaskManagerWorkbench,
  ANNOTATOR: AnnotatorWorkbench,
  ARBITER: ArbiterWorkbench,
  EXPERT: ExpertWorkbench,
  TEACHER: TeacherWorkbench,
  STUDENT: StudentWorkbench
}

const Workbench = computed(() => WORKBENCHES[auth.identity] || null)
const today = computed(() => {
  const now = new Date()
  const week = ['日', '一', '二', '三', '四', '五', '六'][now.getDay()]
  return `${now.getFullYear()} 年 ${now.getMonth() + 1} 月 ${now.getDate()} 日 · 周${week}`
})
</script>

<template>
  <div>
    <section class="welcome reveal">
      <div class="welcome-main">
        <div class="eyebrow">WORKBENCH · {{ auth.identityName }}</div>
        <div class="hello">{{ auth.name }}，你好</div>
        <div class="sub">{{ auth.systemName }} · 先处理待办，再进入完整列表</div>
      </div>
      <div class="welcome-side">
        <div class="side-label">工作台</div>
        <div class="side-date">{{ today }}</div>
      </div>
    </section>

    <component :is="Workbench" v-if="Workbench" />
    <el-empty v-else description="当前身份暂无可用工作台" />
  </div>
</template>

<style scoped>
.welcome {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  padding: 26px 30px;
  margin-bottom: 18px;
  overflow: hidden;
  box-shadow: var(--shadow-sm);
}
.welcome::after {
  content: "";
  position: absolute;
  right: -80px;
  top: -110px;
  width: 300px;
  height: 300px;
  background: radial-gradient(circle, rgba(138, 90, 59, .10), transparent 66%);
  pointer-events: none;
}
.welcome-main { position: relative; z-index: 1; }
.eyebrow { font-size: 10px; letter-spacing: .18em; color: var(--accent); font-weight: 600; }
.hello { margin-top: 8px; font-family: var(--font-display); font-size: 30px; line-height: 1.2; font-weight: 600; letter-spacing: .02em; color: var(--ink); }
.sub { margin-top: 8px; font-size: 13px; color: var(--muted); letter-spacing: .02em; }
.welcome-side { position: relative; z-index: 1; text-align: right; flex: none; white-space: nowrap; }
.side-label { font-size: 11px; letter-spacing: .18em; color: var(--faint); }
.side-date { margin-top: 6px; font-family: var(--font-display); font-size: 15px; color: var(--ink-2); letter-spacing: .03em; }

@media (max-width: 560px) {
  .welcome { padding: 20px; }
  .hello { font-size: 24px; }
  .welcome-side { text-align: left; }
}
</style>
