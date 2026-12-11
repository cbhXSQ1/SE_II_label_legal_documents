<script setup>
import { computed, onMounted, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import { taskApi, studentApi, notificationApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import { navFor } from '@/utils/nav'
import { presentTasks } from '@/utils/taskPresentation'
import { completionStatus, exerciseStatus, scoreText } from '@/utils/teachingPresentation'
import { normalizeNotificationPage } from '@/utils/notification'

const auth = useAuthStore()
const router = useRouter()

const isTaskRole = ['ANNOTATOR', 'ARBITER', 'TASK_MANAGER'].includes(auth.identity)
const isStudent = computed(() => auth.identity === 'STUDENT')
const {
  loading,
  data: taskData,
  error: loadError,
  warning: refreshWarning,
  run: runTasks
} = useLoadState({ tasks: [] })
// 首页任务卡片：加载失败时保留上次列表，不显示“暂无任务”
const tasks = computed(() => taskData.value.tasks)
const quickLinks = computed(() => navFor(auth.identity).filter((n) => n.path !== '/'))
// 状态、轮次、我的提交、允许动作统一由 presenter 推导
const rows = computed(() => presentTasks(tasks.value, { identity: auth.identity }))

// 学生首页摘要：待做练习、最近成绩、未读教师反馈/通知。
// 三项各自独立请求，任一失败只把该卡片显示为“—”，不影响其他卡片。
const studentSummary = reactive({
  loading: false,
  allExercises: [],
  pending: [],
  recentScores: [],
  unreadCount: 0,
  unreadItems: [],
  failed: { exercises: false, answers: false, notifications: false }
})

function exerciseName(id) {
  const found = studentSummary.allExercises.find((item) => item.id === id)
  return found?.name || id || '—'
}

async function loadStudentSummary() {
  studentSummary.loading = true
  const [exercisesResult, answersResult, notificationsResult] = await Promise.allSettled([
    studentApi.exercises({ silent: true }),
    studentApi.answers({}, { silent: true }),
    notificationApi.list({ read: false, page: 1, size: 5 }, { silent: true })
  ])

  if (exercisesResult.status === 'fulfilled') {
    const list = exercisesResult.value?.exercises || exercisesResult.value?.records || []
    studentSummary.allExercises = list
    studentSummary.pending = list
      .filter((item) => {
        const completion = completionStatus(item).code
        const status = exerciseStatus(item).code
        return status !== 'CLOSED' && !['SUBMITTED', 'PENDING_REVIEW', 'GRADED', 'CLOSED'].includes(completion)
      })
      .sort((a, b) => String(a.deadline || '').localeCompare(String(b.deadline || '')))
      .slice(0, 5)
    studentSummary.failed.exercises = false
  } else {
    studentSummary.failed.exercises = true
  }

  if (answersResult.status === 'fulfilled') {
    const list = answersResult.value?.answers || answersResult.value?.records || []
    studentSummary.recentScores = list
      .filter((item) => item.score !== null && item.score !== undefined)
      .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))
      .slice(0, 5)
    studentSummary.failed.answers = false
  } else {
    studentSummary.failed.answers = true
  }

  if (notificationsResult.status === 'fulfilled') {
    const page = normalizeNotificationPage(notificationsResult.value)
    const unread = page.records.filter((item) => !item.read)
    studentSummary.unreadItems = unread.slice(0, 5)
    studentSummary.unreadCount = unread.length || page.total || 0
    studentSummary.failed.notifications = false
  } else {
    studentSummary.failed.notifications = true
  }

  studentSummary.loading = false
}

function openTask(row) {
  if (!row.entry?.path) return
  router.push({ path: row.entry.path, query: row.entry.query })
}

function loadTasks() {
  return runTasks(async ({ silent }) => {
    const r = await taskApi.myTasks(undefined, { silent })
    return { tasks: r.tasks || [] }
  })
}

onMounted(async () => {
  if (isTaskRole) await loadTasks()
  if (isStudent.value) {
    await loadStudentSummary()
  }
})
</script>

<template>
  <div>
    <div class="welcome">
      <div>
        <div class="hello">{{ auth.name }}，你好</div>
        <div class="sub">当前身份：{{ auth.systemName }} · {{ auth.identityName }}</div>
      </div>
    </div>

    <!-- 任务类角色：展示任务列表 -->
    <el-card v-if="isTaskRole" shadow="never" v-loading="loading">
      <template #header>
        <span style="font-weight:600">
          {{ auth.identity === 'ARBITER' ? '分配给我的任务' : auth.identity === 'TASK_MANAGER' ? '我创建的任务' : '分配给我的任务' }}
        </span>
      </template>
      <LoadError
        v-if="loadError"
        :message="loadError"
        :retrying="loading"
        @retry="loadTasks"
      />
      <LoadError
        v-else-if="refreshWarning"
        variant="warning"
        :message="refreshWarning"
        :retrying="loading"
        retry-text="重新加载"
        @retry="loadTasks"
      />
      <el-table v-if="!loadError" :data="rows" empty-text="暂无任务">
        <el-table-column prop="name" label="任务名称" min-width="180" />
        <el-table-column label="文书" min-width="180">
          <template #default="{ row }">
            <el-tooltip v-if="row.documentText.length > 18" :content="row.documentText" placement="top">
              <span class="ellipsis">{{ row.documentText }}</span>
            </el-tooltip>
            <span v-else>{{ row.documentText }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="guide" label="指南版本" width="90" />
        <el-table-column label="截止时间" width="190">
          <template #default="{ row }">
            <div>{{ row.deadline || '—' }}</div>
            <div v-if="row.showCountdown && row.deadline" class="due-extra" :class="{ overdue: row.overdue }">
              {{ row.remainingText }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="当前轮次" width="110">
          <template #default="{ row }">{{ row.currentRoundLabel }}</template>
        </el-table-column>
        <el-table-column v-if="auth.identity === 'ANNOTATOR'" label="我的提交" width="110">
          <template #default="{ row }">
            <el-tag :type="row.mySubmissionTag" size="small">{{ row.mySubmissionLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标注员" min-width="120">
          <template #default="{ row }">{{ (row.raw.annotators || []).join('、') || '—' }}</template>
        </el-table-column>
        <el-table-column label="仲裁员" width="90">
          <template #default="{ row }">{{ row.raw.arbiter || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" size="small">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.entry"
              type="primary"
              size="small"
              :plain="row.entry.label === '查看进度'"
              @click="openTask(row)"
            >
              {{ row.entry.label }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 学生首页：待做练习 / 最近成绩 / 未读教师反馈与通知 -->
    <div v-if="isStudent" class="student-grid" v-loading="studentSummary.loading">
      <el-card shadow="never" class="summary-card">
        <template #header>
          <div class="summary-head">
            <span class="summary-title">待做练习</span>
            <el-button link type="primary" @click="router.push('/student/exercises')">去练习</el-button>
          </div>
        </template>
        <div v-if="studentSummary.failed.exercises" class="summary-empty">
          加载失败
          <el-button link type="primary" size="small" @click="loadStudentSummary">重试</el-button>
        </div>
        <div v-else-if="studentSummary.pending.length === 0" class="summary-empty">暂无待做练习</div>
        <ul v-else class="summary-list">
          <li v-for="item in studentSummary.pending" :key="item.id || item.exerciseId">
            <span class="item-name">{{ item.name }}</span>
            <span class="item-meta">{{ completionStatus(item).label }}<template v-if="item.deadline"> · 截止 {{ String(item.deadline).replace('T', ' ').slice(0, 16) }}</template></span>
          </li>
        </ul>
      </el-card>

      <el-card shadow="never" class="summary-card">
        <template #header>
          <div class="summary-head">
            <span class="summary-title">最近成绩</span>
            <el-button link type="primary" @click="router.push('/student/records')">查看记录</el-button>
          </div>
        </template>
        <div v-if="studentSummary.failed.answers" class="summary-empty">
          加载失败
          <el-button link type="primary" size="small" @click="loadStudentSummary">重试</el-button>
        </div>
        <div v-else-if="studentSummary.recentScores.length === 0" class="summary-empty">暂无已出分记录</div>
        <ul v-else class="summary-list">
          <li v-for="item in studentSummary.recentScores" :key="item.answerId || item.id">
            <span class="item-name">{{ exerciseName(item.exerciseId) }}</span>
            <span class="item-meta">{{ scoreText(item.score) }} 分<template v-if="item.submittedAt"> · {{ String(item.submittedAt).replace('T', ' ').slice(0, 16) }}</template></span>
          </li>
        </ul>
      </el-card>

      <el-card shadow="never" class="summary-card">
        <template #header>
          <div class="summary-head">
            <span class="summary-title">未读教师反馈 / 通知</span>
            <el-button link type="primary" @click="router.push('/notifications')">全部通知</el-button>
          </div>
        </template>
        <div v-if="studentSummary.failed.notifications" class="summary-empty">
          加载失败
          <el-button link type="primary" size="small" @click="loadStudentSummary">重试</el-button>
        </div>
        <template v-else>
          <div class="summary-count">未读 {{ studentSummary.unreadCount }} 条</div>
          <ul v-if="studentSummary.unreadItems.length" class="summary-list">
            <li v-for="item in studentSummary.unreadItems" :key="item.id">
              <span class="item-name">{{ item.content }}</span>
              <span class="item-meta">{{ item.time }}</span>
            </li>
          </ul>
          <div v-else class="summary-empty">没有未读反馈或通知</div>
        </template>
      </el-card>
    </div>

    <!-- 其他角色：快捷入口 -->
    <div v-if="!isTaskRole && !isStudent" class="quick-grid">
      <el-card v-for="n in quickLinks" :key="n.path" shadow="hover" class="quick-card" @click="router.push(n.path)">
        <div class="quick-title">{{ n.title }}</div>
      </el-card>
      <el-empty v-if="quickLinks.length === 0" description="暂无可用功能入口" />
    </div>
  </div>
</template>

<style scoped>
.welcome { background: #fff; border-radius: 8px; padding: 20px; margin-bottom: 16px; }
.hello { font-size: 20px; font-weight: 700; }
.sub { color: #909399; margin-top: 4px; }
.due-extra { color: #909399; font-size: 12px; margin-top: 2px; }
.due-extra.overdue { color: #f56c6c; }
.ellipsis { display: inline-block; max-width: 170px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.quick-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 14px; }
.quick-card { cursor: pointer; }
.quick-title { font-weight: 600; font-size: 15px; }
.student-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 14px; }
.summary-card { min-height: 150px; }
.summary-head { display: flex; justify-content: space-between; align-items: center; }
.summary-title { font-weight: 600; }
.summary-count { color: #606266; font-size: 13px; margin-bottom: 6px; }
.summary-empty { color: #909399; font-size: 13px; }
.summary-list { list-style: none; padding: 0; margin: 0; display: flex; flex-direction: column; gap: 8px; }
.summary-list li { display: flex; flex-direction: column; gap: 2px; }
.item-name { font-size: 14px; color: #303133; }
.item-meta { font-size: 12px; color: #909399; }
</style>
