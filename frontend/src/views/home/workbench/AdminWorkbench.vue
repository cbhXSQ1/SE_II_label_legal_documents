<script setup>
import { computed, onMounted } from 'vue'
import { adminApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'
import { IDENTITIES, SYSTEMS } from '@/utils/dict'

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({
  applications: { records: [], total: 0 },
  accountTotal: 0,
  guide: { versions: [], currentVersion: '' }
})

const applications = computed(() => data.value.applications.records || [])
const pendingTotal = computed(() => Number(data.value.applications.total ?? applications.value.length) || 0)
const guide = computed(() => data.value.guide || {})

const stats = computed(() => [
  { key: 'apply', label: '待审批申请', value: pendingTotal.value, hint: '批准后自动创建账号', tone: 'warning', to: '/admin/apply' },
  { key: 'accounts', label: '账号总数', value: data.value.accountTotal, hint: '含各系统身份', tone: 'primary', to: '/admin/accounts' },
  { key: 'guide', label: '指南版本', value: (guide.value.versions || []).length, hint: guide.value.currentVersion ? '当前 ' + guide.value.currentVersion : '尚未导入', tone: 'success', to: '/admin/guide' },
  { key: 'current', label: '当前指南', value: guide.value.currentVersion || '—', hint: '标注端使用的版本', tone: 'default', to: '/admin/guide' }
])

const todos = computed(() => {
  const list = applications.value.slice(0, 6).map((row) => ({
    key: 'apply-' + row.id,
    title: `${row.name || '申请人'} 申请 ${SYSTEMS[row.system] || row.system} · ${IDENTITIES[row.identity] || row.identity}`,
    meta: `${row.unit || '—'} · 账号 ${row.account || '—'} · ${String(row.submittedAt || '').replace('T', ' ').slice(0, 16) || '—'}`,
    tag: { text: '待审批', type: 'warning' },
    actionLabel: '去审批',
    to: '/admin/apply',
    tone: 'primary'
  }))
  if (!guide.value.currentVersion) {
    list.unshift({
      key: 'guide-missing',
      title: '还没有生效的标注指南',
      meta: '上传并解析指南 docx，导入后标注端才会使用',
      tag: { text: '指南', type: 'info' },
      actionLabel: '去导入',
      to: '/admin/guide'
    })
  }
  return list
})

const versions = computed(() => (guide.value.versions || []).slice(-5).reverse())

function load() {
  return run(async ({ silent }) => {
    const [applicationsResult, accountsResult, guideResult] = await Promise.allSettled([
      adminApi.applications({ status: 'PENDING', page: 1, size: 20 }, { silent }),
      adminApi.accounts({ page: 1, size: 1 }, { silent }),
      adminApi.guide()
    ])
    if (applicationsResult.status !== 'fulfilled' && accountsResult.status !== 'fulfilled' && guideResult.status !== 'fulfilled') {
      throw applicationsResult.reason
    }
    const appPayload = applicationsResult.status === 'fulfilled' ? (applicationsResult.value || {}) : {}
    return {
      applications: {
        records: appPayload.records || [],
        total: Number(appPayload.total ?? appPayload.records?.length ?? 0) || 0
      },
      accountTotal: accountsResult.status === 'fulfilled' ? Number(accountsResult.value?.total || 0) : 0,
      guide: guideResult.status === 'fulfilled'
        ? {
            versions: guideResult.value?.versions || [],
            currentVersion: guideResult.value?.currentVersion || guideResult.value?.latest || ''
          }
        : { versions: [], currentVersion: '' }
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
        action-to="/admin/apply"
        :loading="loading"
        :empty="todos.length === 0"
        empty-text="没有待审批申请，指南也已就绪"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <div class="two-col stagger">
        <WorkbenchPanel
          title="指南版本"
          action-text="管理指南"
          action-to="/admin/guide"
          :loading="loading"
          :empty="versions.length === 0"
          empty-text="还没有导入指南版本"
          empty-action-text="去导入"
          empty-action-to="/admin/guide"
        >
          <WorkItemList
            :items="versions.map((item) => ({
              key: item.version || item,
              title: typeof item === 'string' ? item : (item.version || '未命名版本'),
              meta: typeof item === 'string' ? '' : [item.scope, item.importedAt || item.createdAt].filter(Boolean).join(' · '),
              tag: { text: (typeof item === 'string' ? item : item.version) === guide.currentVersion ? '当前生效' : '历史版本', type: (typeof item === 'string' ? item : item.version) === guide.currentVersion ? 'success' : 'info' },
              actionLabel: '查看',
              to: '/admin/guide',
              plain: true
            }))"
          />
        </WorkbenchPanel>

        <WorkbenchPanel title="快捷操作">
          <div class="quick-actions">
            <el-button type="primary" @click="$router.push('/admin/apply')">审批账号申请</el-button>
            <el-button @click="$router.push('/admin/accounts')">账号列表</el-button>
            <el-button @click="$router.push('/admin/guide')">导入 / 管理指南</el-button>
            <el-button @click="$router.push('/admin/overview')">总体情况</el-button>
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
