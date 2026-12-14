<script setup>
import { computed, onMounted } from 'vue'
import { teacherApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { answerStatus, exerciseStatus, remainingText } from '@/utils/teachingPresentation'

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({
  classes: [],
  exercises: [],
  answers: []
})

const classes = computed(() => data.value.classes || [])
const exercises = computed(() => data.value.exercises || [])
const answers = computed(() => data.value.answers || [])

const pendingAnswers = computed(() => answers.value.filter((row) => {
  const code = answerStatus(row).code
  return code === 'SUBMITTED' || code === 'PENDING_REVIEW'
}))
const draftExercises = computed(() => exercises.value.filter((row) => exerciseStatus(row).code === 'DRAFT'))
const activeExercises = computed(() => exercises.value.filter((row) => exerciseStatus(row).code === 'PUBLISHED'))
const upcomingExercises = computed(() => [...activeExercises.value]
  .sort((a, b) => String(a.deadline || '').localeCompare(String(b.deadline || '')))
  .slice(0, 5))

const stats = computed(() => [
  { key: 'review', label: '待批改', value: pendingAnswers.value.length, hint: '已提交待教师评分', tone: 'warning', to: '/teacher/feedback' },
  { key: 'draft', label: '待发布练习', value: draftExercises.value.length, hint: '草稿学生不可见', tone: 'primary', to: '/teacher/exercises' },
  { key: 'active', label: '进行中练习', value: activeExercises.value.length, hint: '已发布且未截止', tone: 'success', to: '/teacher/exercises' },
  { key: 'classes', label: '我的班级', value: classes.value.length, hint: '查看班级学习情况', tone: 'default', to: '/teacher/class-learning' }
])

function classNameOf(row) {
  const id = row?.classId || row?.class?.id
  const found = classes.value.find((item) => item.classId === id || item.id === id)
  return found?.name || row?.className || id || '—'
}

const allTodos = computed(() => {
  const list = []
  for (const row of pendingAnswers.value) {
    list.push({
      key: 'answer-' + (row.answerId || row.id),
      title: `批改：${row.student || '学生'} 的《${row.task || '练习'}》`,
      meta: `提交于 ${String(row.submittedAt || '').replace('T', ' ').slice(0, 16) || '—'} · 当前得分 ${row.score ?? '—'}`,
      tag: { text: answerStatus(row).label, type: answerStatus(row).tag },
      actionLabel: '去批改',
      to: '/teacher/feedback',
      tone: 'primary'
    })
  }
  for (const row of draftExercises.value) {
    list.push({
      key: 'exercise-' + (row.id || row.exerciseId),
      title: '发布练习：' + (row.name || '未命名练习'),
      meta: `班级 ${classNameOf(row)} · 截止 ${String(row.deadline || '').replace('T', ' ').slice(0, 16) || '未设置'} · ${remainingText(row)}`,
      tag: { text: '草稿', type: 'info' },
      actionLabel: '去发布',
      to: '/teacher/exercises'
    })
  }
  return list
})
const todos = computed(() => allTodos.value.slice(0, 6))
const todoMoreText = computed(() => {
  const hidden = allTodos.value.length - todos.value.length
  return hidden > 0 ? `还有 ${hidden} 条待办，去批改/练习列表处理` : ''
})

async function fetchAllAnswers(silent) {
  const records = []
  let page = 1
  let total = Infinity
  while (records.length < total && page <= 50) {
    const result = await teacherApi.answers({ page, size: 100 }, { silent })
    const rows = result?.records || result?.answers || []
    total = Number(result?.total ?? rows.length)
    if (!rows.length) break
    records.push(...rows)
    page += 1
  }
  return records
}

function load() {
  return run(async ({ silent }) => {
    const [classesResult, exercisesResult, answersResult] = await Promise.allSettled([
      teacherApi.classes({ silent }),
      teacherApi.exercises({ page: 1, size: 100 }, { silent }),
      fetchAllAnswers(silent)
    ])
    const failed = [classesResult, exercisesResult, answersResult].find((item) => item.status === 'rejected')
    if (failed) throw failed.reason
    const normalizeList = (result, key) => {
      if (result.status !== 'fulfilled') return []
      const payload = result.value
      if (Array.isArray(payload)) return payload
      return payload?.[key] || payload?.records || []
    }
    return {
      classes: normalizeList(classesResult, 'classes'),
      exercises: normalizeList(exercisesResult, 'records'),
      answers: normalizeList(answersResult, 'records')
    }
  })
}

onMounted(load)
</script>

<template>
  <div class="workbench">
    <LoadError v-if="loadError" :message="loadError" :retrying="loading" @retry="load" />
    <LoadError v-else-if="refreshWarning" variant="warning" :message="refreshWarning" :retrying="loading" retry-text="重新加载" @retry="load" />
    <template v-else>
      <WorkbenchStats :items="stats" />

      <WorkbenchPanel
        title="待我处理"
        action-text="全部练习"
        action-to="/teacher/exercises"
        :more-text="todoMoreText"
        :loading="loading"
        :empty="todos.length === 0"
        empty-text="当前没有待批改或待发布的练习"
        empty-action-text="新建练习"
        empty-action-to="/teacher/exercises"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <div class="two-col stagger">
        <WorkbenchPanel
          title="临近截止的练习"
          action-text="全部练习"
          action-to="/teacher/exercises"
          :loading="loading"
          :empty="upcomingExercises.length === 0"
          empty-text="没有进行中的练习"
          empty-action-text="新建练习"
          empty-action-to="/teacher/exercises"
        >
          <WorkItemList
            :items="upcomingExercises.map((row) => ({
              key: row.id || row.exerciseId,
              title: row.name || '未命名练习',
              meta: `班级 ${classNameOf(row)} · 截止 ${String(row.deadline || '').replace('T', ' ').slice(0, 16) || '未设置'} · ${remainingText(row)}`,
              tag: { text: row.overdue ? '已截止' : '进行中', type: row.overdue ? 'danger' : 'success' },
              actionLabel: '查看',
              to: '/teacher/exercises'
            }))"
          />
        </WorkbenchPanel>

        <WorkbenchPanel title="快捷操作">
          <div class="quick-actions">
            <el-button type="primary" @click="$router.push('/teacher/exercises')">新建练习</el-button>
            <el-button @click="$router.push('/teacher/materials')">学习材料</el-button>
            <el-button @click="$router.push('/teacher/class-learning')">班级学习情况</el-button>
            <el-button @click="$router.push('/teacher/feedback')">批改与反馈</el-button>
          </div>
        </WorkbenchPanel>
      </div>
    </template>
  </div>
</template>

<style scoped>
.workbench { display: flex; flex-direction: column; gap: 14px; }
.two-col { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 14px; }
.quick-actions { display: flex; flex-wrap: wrap; gap: 10px; }
</style>
