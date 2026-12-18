<script setup>
// 分析中心入口：按当前身份分发到教师学情分析、标注质量分析或标注员个人反馈。
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import { analyticsRoleMode } from '@/utils/analytics'
import TeacherAnalytics from '@/components/analytics/TeacherAnalytics.vue'
import AnnotationAnalytics from '@/components/analytics/AnnotationAnalytics.vue'
import AnnotatorAnalytics from '@/components/analytics/AnnotatorAnalytics.vue'

const router = useRouter()
const auth = useAuthStore()
const mode = computed(() => analyticsRoleMode(auth.identity))

function goHome() {
  router.push('/')
}
</script>

<template>
  <div class="analytics-view">
    <TeacherAnalytics v-if="mode === 'teacher'" />
    <AnnotationAnalytics v-else-if="mode === 'annotation'" />
    <AnnotatorAnalytics v-else-if="mode === 'annotator'" />
    <el-card v-else shadow="never" class="no-access-card">
      <el-empty description="当前身份暂无分析中心访问权限" :image-size="84">
        <div class="no-access-tip">
          分析中心面向教师、标注员、仲裁员、任务管理者与总管理员开放。如需查看，请切换到相应身份后再进入。
        </div>
        <el-button type="primary" @click="goHome">返回工作台</el-button>
      </el-empty>
    </el-card>
  </div>
</template>

<style scoped>
.analytics-view { min-width: 0; }
.no-access-card :deep(.el-card__body) { padding: 40px 20px; }
.no-access-tip {
  max-width: 440px;
  margin: 0 auto 16px;
  color: var(--faint);
  font-size: 13px;
  line-height: 1.7;
  text-align: center;
}
</style>
