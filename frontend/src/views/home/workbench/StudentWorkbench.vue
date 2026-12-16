<script setup>
import { computed, onMounted, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { studentApi, notificationApi } from '@/api'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import { completionStatus, exerciseStatus, scoreText } from '@/utils/teachingPresentation'
import { normalizeNotificationPage } from '@/utils/notification'
import { isNotInClassMessage } from '@/utils/classEnrollment'

const router = useRouter()
const state = reactive({
  loading: false,
  allExercises: [],
  pending: [],
  recentScores: [],
  unreadCount: 0,
  unreadItems: [],
  failed: { exercises: false, answers: false, notifications: false },
  notInClass: { exercises: false, answers: false, notifications: false }
})

const pendingCount = computed(() => state.pending.length)
const gradedCount = computed(() => state.recentScores.length)
const hasInProgress = computed(() => state.pending.some((item) => completionStatus(item).code === 'IN_PROGRESS'))

function exerciseName(id) {
  const found = state.allExercises.find((item) => (item.id || item.exerciseId) === id)
  return found?.name || id || '—'
}

async function load() {
  state.loading = true
  state.failed = { exercises: false, answers: false, notifications: false }
  state.notInClass = { exercises: false, answers: false, notifications: false }
  const [exercisesResult, answersResult, notificationsResult] = await Promise.allSettled([
    studentApi.exercises({ silent: true }),
    studentApi.answers({}, { silent: true }),
    notificationApi.list({ read: false, page: 1, size: 5 }, { silent: true })
  ])

  if (exercisesResult.status === 'fulfilled') {
    const list = exercisesResult.value?.exercises || exercisesResult.value?.records || []
    state.allExercises = list
    state.pending = list
      .filter((item) => {
        const completion = completionStatus(item).code
        const status = exerciseStatus(item).code
        return status !== 'CLOSED' && ['NOT_STARTED', 'IN_PROGRESS'].includes(completion)
      })
      .sort((a, b) => String(a.deadline || '').localeCompare(String(b.deadline || '')))
      .slice(0, 5)
    state.failed.exercises = false
  } else if (isNotInClassMessage(exercisesResult.reason)) {
    state.notInClass.exercises = true
    state.failed.exercises = false
  } else {
    state.failed.exercises = true
  }

  if (answersResult.status === 'fulfilled') {
    const list = answersResult.value?.answers || answersResult.value?.records || []
    state.recentScores = list
      .filter((item) => item.score !== null && item.score !== undefined)
      .sort((a, b) => String(b.submittedAt || '').localeCompare(String(a.submittedAt || '')))
      .slice(0, 5)
    state.failed.answers = false
  } else if (isNotInClassMessage(answersResult.reason)) {
    state.notInClass.answers = true
    state.failed.answers = false
  } else {
    state.failed.answers = true
  }

  if (notificationsResult.status === 'fulfilled') {
    const page = normalizeNotificationPage(notificationsResult.value)
    const unread = page.records.filter((item) => !item.read)
    state.unreadItems = unread.slice(0, 5)
    state.unreadCount = unread.length || page.total || 0
    state.failed.notifications = false
  } else if (isNotInClassMessage(notificationsResult.reason)) {
    state.notInClass.notifications = true
    state.failed.notifications = false
  } else {
    state.failed.notifications = true
  }

  state.loading = false
}

onMounted(load)
</script>

<template>
  <div class="student-grid stagger" v-loading="state.loading">
    <WorkbenchPanel
      title="待做练习"
      action-text="去练习"
      action-to="/student/exercises"
      :empty="!state.notInClass.exercises && !state.failed.exercises && state.pending.length === 0"
      empty-text="暂无待做练习"
      empty-action-text="查看全部练习"
      empty-action-to="/student/exercises"
    >
      <div v-if="state.notInClass.exercises" class="enrollment-note">
        <div class="note-title">尚未加入班级</div>
        <div>等待教学管理员完成分班后即可查看练习；如有疑问请联系任课教师或管理员。</div>
      </div>
      <div v-else-if="state.failed.exercises" class="failed">
        加载失败
        <el-button link type="primary" size="small" @click="load">重试</el-button>
      </div>
      <div v-else>
        <ul class="summary-list">
          <li v-for="item in state.pending" :key="item.id || item.exerciseId">
            <span class="item-name">{{ item.name }}</span>
            <span class="item-meta">
              {{ completionStatus(item).label }}
              <template v-if="item.deadline"> · 截止 {{ String(item.deadline).replace('T', ' ').slice(0, 16) }}</template>
            </span>
          </li>
        </ul>
        <div class="panel-foot">
          <span class="muted">共 {{ pendingCount }} 项待完成</span>
          <el-button type="primary" size="small" @click="router.push('/student/exercises')">{{ hasInProgress ? '继续作答' : '开始作答' }}</el-button>
        </div>
      </div>
    </WorkbenchPanel>

    <WorkbenchPanel
      title="最近成绩"
      action-text="查看记录"
      action-to="/student/records"
      :empty="!state.notInClass.answers && !state.failed.answers && state.recentScores.length === 0"
      empty-text="暂无已出分记录"
      empty-action-text="去作答"
      empty-action-to="/student/exercises"
    >
      <div v-if="state.notInClass.answers" class="enrollment-note">
        <div class="note-title">尚未加入班级</div>
        <div>等待教学管理员完成分班后即可查看成绩与作答记录。</div>
      </div>
      <div v-else-if="state.failed.answers" class="failed">
        加载失败
        <el-button link type="primary" size="small" @click="load">重试</el-button>
      </div>
      <template v-else>
        <ul class="summary-list">
          <li v-for="item in state.recentScores" :key="item.answerId || item.id">
            <span class="item-name">{{ exerciseName(item.exerciseId) }}</span>
            <span class="item-meta">
              {{ scoreText(item.score) }} 分
              <template v-if="item.submittedAt"> · {{ String(item.submittedAt).replace('T', ' ').slice(0, 16) }}</template>
            </span>
          </li>
        </ul>
        <div class="panel-foot">
          <span class="muted">已出分 {{ gradedCount }} 次</span>
          <el-button size="small" @click="router.push('/student/records')">查看反馈</el-button>
        </div>
      </template>
    </WorkbenchPanel>

    <WorkbenchPanel
      title="未读教师反馈 / 通知"
      action-text="全部通知"
      action-to="/notifications"
      :empty="!state.notInClass.notifications && !state.failed.notifications && state.unreadItems.length === 0"
      empty-text="没有未读反馈或通知"
    >
      <div v-if="state.notInClass.notifications" class="enrollment-note">
        <div class="note-title">尚未加入班级</div>
        <div>等待教学管理员完成分班后即可查看教师反馈与通知。</div>
      </div>
      <div v-else-if="state.failed.notifications" class="failed">
        加载失败
        <el-button link type="primary" size="small" @click="load">重试</el-button>
      </div>
      <template v-else>
        <div class="unread-count">未读 {{ state.unreadCount }} 条</div>
        <ul class="summary-list">
          <li v-for="item in state.unreadItems" :key="item.id">
            <span class="item-name">{{ item.content }}</span>
            <span class="item-meta">{{ item.time }}</span>
          </li>
        </ul>
      </template>
    </WorkbenchPanel>
  </div>
</template>

<style scoped>
.student-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(280px, 1fr)); gap: 14px; align-items: start; }
.summary-list { list-style: none; padding: 0; margin: 0; display: flex; flex-direction: column; gap: 8px; }
.summary-list li { display: flex; flex-direction: column; gap: 2px; }
.item-name { font-size: 14px; color: var(--ink-2); }
.item-meta { font-size: 12px; color: var(--faint); }
.panel-foot { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: 12px; padding-top: 10px; border-top: 1px solid #f2f3f5; }
.muted { color: var(--faint); font-size: 12px; }
.unread-count { color: var(--muted); font-size: 13px; margin-bottom: 8px; }
.failed { color: var(--faint); font-size: 13px; }
.enrollment-note { padding: 10px 12px; border-radius: 8px; background: #f7f4ee; color: var(--muted); font-size: 12.5px; line-height: 1.65; }
.note-title { margin-bottom: 4px; font-size: 13px; font-weight: 600; color: var(--ink-2); }
</style>
