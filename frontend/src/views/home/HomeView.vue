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
</script>

<template>
  <div>
    <div class="welcome">
      <div>
        <div class="hello">{{ auth.name }}，你好</div>
        <div class="sub">当前身份：{{ auth.systemName }} · {{ auth.identityName }}</div>
      </div>
      <div class="today">
        <span class="today-label">工作台</span>
        <span class="today-hint">先处理待办，再进入完整列表</span>
      </div>
    </div>

    <component :is="Workbench" v-if="Workbench" />
    <el-empty v-else description="当前身份暂无可用工作台" />
  </div>
</template>

<style scoped>
.welcome { display: flex; align-items: center; justify-content: space-between; gap: 12px; background: #fff; border-radius: 8px; padding: 20px; margin-bottom: 16px; flex-wrap: wrap; }
.hello { font-size: 20px; font-weight: 700; }
.sub { color: #909399; margin-top: 4px; }
.today { display: flex; flex-direction: column; align-items: flex-end; gap: 2px; }
.today-label { font-size: 13px; font-weight: 600; color: #409eff; }
.today-hint { font-size: 12px; color: #909399; }
</style>
