<script setup>
import { computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { studentApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { isNotInClassMessage } from '@/utils/classEnrollment'
import {
  completionStatus,
  exerciseStatus,
  remainingText
} from '@/utils/teachingPresentation'

const router = useRouter()
const {
  loading,
  data: list,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState([])
const notInClass = computed(() => isNotInClassMessage(loadError.value))

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

// 加载失败时保留旧列表并置页面内错误/警告，不把失败当“暂无练习任务”
function load() {
  return run(async ({ silent }) => {
    const result = await studentApi.exercises({ silent })
    return result.exercises || []
  })
}
function enter(row) {
  const query = { exerciseId: row.id }
  // “重做”按钮直接进入作答区，而不是先落在上次结果页。
  if (actionLabel(row) === '重做') query.redo = '1'
  router.push({ path: '/student/answer', query })
}
// 按钮语义按“能不能继续做”区分，避免已批改/已截止还显示“进入作答”。
function actionLabel(row) {
  const completion = completionStatus(row).code
  const task = exerciseStatus(row).code
  if (task === 'CLOSED' || task === 'WITHDRAWN') return '查看'
  if (completion === 'GRADED') return row.allowRedo ? '重做' : '查看反馈'
  if (completion === 'SUBMITTED' || completion === 'PENDING_REVIEW') return '查看提交'
  if (completion === 'IN_PROGRESS') return '继续作答'
  return '开始作答'
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header><span class="title">练习任务（本班已发布）</span></template>
    <LoadError
      v-if="loadError && !notInClass"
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
    <el-empty v-else-if="notInClass" description="尚未加入班级" :image-size="72">
      <div class="empty-tip">你的账号尚未加入班级，暂时没有可查看的练习任务。请等待教学管理员完成分班，或联系任课教师 / 管理员。</div>
    </el-empty>
    <el-table v-else-if="!loadError" :data="list" empty-text="暂无练习任务">
      <el-table-column prop="name" label="任务名称" min-width="180" />
      <el-table-column label="截止 / 剩余" min-width="180">
        <template #default="{ row }">
          <div>{{ formatTime(row.deadline) }}</div>
          <div class="sub" :class="{ 'text-danger': exerciseStatus(row).code === 'CLOSED' }">{{ remainingText(row) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="任务状态" width="100">
        <template #default="{ row }">
          <el-tag :type="exerciseStatus(row).tag" size="small">{{ exerciseStatus(row).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="学习状态" width="120">
        <template #default="{ row }">
          <el-tag :type="completionStatus(row).tag" size="small">{{ completionStatus(row).label }}</el-tag>
          <div class="sub">重做：{{ row.allowRedo ? '允许' : '不允许' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <el-button size="small" :type="completionStatus(row).code === 'GRADED' ? 'default' : 'primary'" @click="enter(row)">
            {{ actionLabel(row) }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<style scoped>
.title { font-weight: 600; }
.sub { color: var(--faint); font-size: 12px; margin-top: 2px; }
.text-danger { color: #f56c6c; }
.empty-tip { max-width: 420px; color: var(--faint); font-size: 13px; line-height: 1.7; text-align: center; }
</style>
