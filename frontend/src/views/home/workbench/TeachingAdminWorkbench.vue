<script setup>
import { computed, onMounted } from 'vue'
import { teachingAdminApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { IDENTITIES } from '@/utils/dict'

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({
  applications: { records: [], total: 0 },
  classes: [],
  accountTotal: 0
})

const applications = computed(() => data.value.applications.records || [])
const pendingTotal = computed(() => Number(data.value.applications.total ?? applications.value.length) || 0)
const classes = computed(() => data.value.classes || [])

const stats = computed(() => [
  { key: 'apply', label: '待审批申请', value: pendingTotal.value, hint: '教师 / 学生账号申请', tone: 'warning', to: '/teaching-admin/apply' },
  { key: 'classes', label: '班级', value: classes.value.length, hint: '查看班级与成员', tone: 'primary', to: '/teaching-admin/classes' },
  { key: 'accounts', label: '教学账号', value: data.value.accountTotal, hint: '教师与学生账号', tone: 'success', to: '/teaching-admin/accounts' }
])

const todos = computed(() => {
  const list = applications.value.slice(0, 6).map((row) => ({
    key: 'apply-' + row.id,
    title: `${row.name || '申请人'} 申请${IDENTITIES[row.identity] || row.identity || '教学账号'}`,
    meta: `${row.unit || '—'} · 账号 ${row.account || '—'} · ${String(row.submittedAt || '').replace('T', ' ').slice(0, 16) || '—'}`,
    tag: { text: '待审批', type: 'warning' },
    actionLabel: '去审批',
    to: '/teaching-admin/apply',
    tone: 'primary'
  }))
  if (classes.value.length === 0) {
    list.unshift({
      key: 'classes-missing',
      title: '还没有导入班级和学生名单',
      meta: '先导入班级名单，教师才能发布练习、学生才能作答',
      tag: { text: '准备工作', type: 'info' },
      actionLabel: '去导入',
      to: '/teaching-admin/import'
    })
  }
  return list
})

function load() {
  return run(async ({ silent }) => {
    const [applicationsResult, classesResult, accountsResult] = await Promise.allSettled([
      teachingAdminApi.applications({ status: 'PENDING', page: 1, size: 20 }),
      teachingAdminApi.classes({ page: 1, size: 100 }),
      teachingAdminApi.accounts({ page: 1, size: 1 }, { silent })
    ])
    if (applicationsResult.status !== 'fulfilled' && classesResult.status !== 'fulfilled' && accountsResult.status !== 'fulfilled') {
      throw applicationsResult.reason
    }
    const appPayload = applicationsResult.status === 'fulfilled' ? (applicationsResult.value || {}) : {}
    const classPayload = classesResult.status === 'fulfilled' ? (classesResult.value || {}) : {}
    return {
      applications: {
        records: appPayload.records || [],
        total: Number(appPayload.total ?? appPayload.records?.length ?? 0) || 0
      },
      classes: Array.isArray(classPayload) ? classPayload : (classPayload.records || []),
      accountTotal: accountsResult.status === 'fulfilled' ? Number(accountsResult.value?.total || 0) : 0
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
        action-text="全部申请"
        action-to="/teaching-admin/apply"
        :loading="loading"
        :empty="todos.length === 0"
        empty-text="没有待审批申请，班级名单也已就绪"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <div class="two-col stagger">
        <WorkbenchPanel
          title="班级概览"
          action-text="班级管理"
          action-to="/teaching-admin/classes"
          :loading="loading"
          :empty="classes.length === 0"
          empty-text="还没有班级"
          empty-action-text="导入班级名单"
          empty-action-to="/teaching-admin/import"
        >
          <WorkItemList
            :items="classes.slice(0, 6).map((row) => ({
              key: row.id || row.classId,
              title: row.name || row.className || '未命名班级',
              meta: [row.grade, row.teacherName || row.teacher, row.memberCount ? row.memberCount + ' 名学生' : ''].filter(Boolean).join(' · '),
              tag: { text: '班级', type: 'info' },
              actionLabel: '查看成员',
              to: '/teaching-admin/classes',
              plain: true
            }))"
          />
        </WorkbenchPanel>

        <WorkbenchPanel title="快捷操作">
          <div class="quick-actions">
            <el-button type="primary" @click="$router.push('/teaching-admin/apply')">审批账号申请</el-button>
            <el-button @click="$router.push('/teaching-admin/import')">导入班级名单</el-button>
            <el-button @click="$router.push('/teaching-admin/classes')">班级管理</el-button>
            <el-button @click="$router.push('/teaching-admin/accounts')">账号管理</el-button>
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
