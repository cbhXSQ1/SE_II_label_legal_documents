<script setup>
import { computed, onMounted } from 'vue'
import { adjudicationApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import WorkbenchStats from '@/components/workbench/WorkbenchStats.vue'
import WorkbenchPanel from '@/components/workbench/WorkbenchPanel.vue'
import WorkItemList from '@/components/workbench/WorkItemList.vue'

const { loading, data, error: loadError, warning: refreshWarning, run } = useLoadState({
  pending: { records: [], total: 0 },
  replied: { records: [], total: 0 }
})

function normalize(payload) {
  const source = Array.isArray(payload) ? { records: payload, total: payload.length } : (payload || {})
  return {
    records: source.records || [],
    total: Number(source.total ?? source.records?.length ?? 0) || 0
  }
}

const stats = computed(() => [
  { key: 'pending', label: '待回复问题', value: data.value.pending.total, hint: '专家回复后仲裁员才能继续裁定', tone: 'warning', to: '/expert/questions', query: { status: 'PENDING' } },
  { key: 'replied', label: '已回复', value: data.value.replied.total, hint: '可在问题列表按状态查看', tone: 'success', to: '/expert/questions', query: { status: 'REPLIED' } }
])

function summary(text, max = 60) {
  const value = String(text || '').replace(/\s+/g, ' ').trim()
  return value.length > max ? value.slice(0, max) + '…' : (value || '（无问题描述）')
}

function rangeOf(row) {
  if (row?.start == null || row?.end == null) return ''
  return `[${row.start}, ${row.end})`
}

const todos = computed(() => data.value.pending.records.slice(0, 6).map((row) => ({
  key: row.questionId || row.id,
  title: summary(row.content || row.annotatorResults || row.guideClause || row.note),
  meta: [row.taskName, row.documentTitle, rangeOf(row)].filter(Boolean).join(' · '),
  tag: { text: '待回复', type: 'warning' },
  actionLabel: '去回复',
  to: '/expert/questions',
  query: { status: 'PENDING' },
  tone: 'primary'
})))
const todoMoreText = computed(() => {
  const hidden = Number(data.value.pending.total || 0) - todos.value.length
  return hidden > 0 ? `还有 ${hidden} 条待回复问题` : ''
})

const replied = computed(() => data.value.replied.records.slice(0, 6).map((row) => ({
  key: row.questionId || row.id,
  title: summary(row.content || row.annotatorResults || row.guideClause || row.note),
  meta: [row.taskName, row.documentTitle, row.repliedAt ? '回复于 ' + String(row.repliedAt).replace('T', ' ').slice(0, 16) : ''].filter(Boolean).join(' · '),
  tag: { text: '已回复', type: 'success' },
  actionLabel: '查看',
  to: '/expert/questions',
  query: { status: 'REPLIED' },
  plain: true
})))
const repliedMoreText = computed(() => {
  const hidden = Number(data.value.replied.total || 0) - replied.value.length
  return hidden > 0 ? `还有 ${hidden} 条已回复问题` : ''
})

function load() {
  return run(async ({ silent }) => {
    const [pending, repliedResult] = await Promise.allSettled([
      adjudicationApi.expertQuestions({ status: 'PENDING', page: 1, size: 6 }),
      adjudicationApi.expertQuestions({ status: 'REPLIED', page: 1, size: 6 })
    ])
    if (pending.status !== 'fulfilled') throw pending.reason
    return {
      pending: normalize(pending.value),
      replied: repliedResult.status === 'fulfilled' ? normalize(repliedResult.value) : { records: [], total: 0 }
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
        title="待回复问题"
        action-text="打开问题列表"
        action-to="/expert/questions"
        :action-query="{ status: 'PENDING' }"
        :more-text="todoMoreText"
        :loading="loading"
        :empty="todos.length === 0"
        empty-text="当前没有待回复的问题"
      >
        <WorkItemList :items="todos" />
      </WorkbenchPanel>

      <WorkbenchPanel
        title="最近回复"
        action-text="全部问题"
        action-to="/expert/questions"
        :action-query="{ status: 'REPLIED' }"
        :more-text="repliedMoreText"
        :loading="loading"
        :empty="replied.length === 0"
        empty-text="还没有回复记录"
      >
        <WorkItemList :items="replied" />
      </WorkbenchPanel>
    </template>
  </div>
</template>

<style scoped>
.workbench { display: flex; flex-direction: column; gap: 14px; }
</style>
