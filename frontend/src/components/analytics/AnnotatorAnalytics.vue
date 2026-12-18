<script setup>
// 标注员视角：分析中心 / 我的标注反馈。
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { analyticsApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { describeLoadError, REFRESH_ERROR_TEXT } from '@/composables/useLoadState'
import { fmtDateTime } from '@/utils/format'
import LoadError from '@/components/LoadError.vue'
import MetricCards from '@/components/analytics/MetricCards.vue'
import BarChart from '@/components/charts/BarChart.vue'
import DonutChart from '@/components/charts/DonutChart.vue'
import StackedBar from '@/components/charts/StackedBar.vue'
import {
  buildActionBars,
  buildAdoptionActionRows,
  buildAdoptionComposition,
  buildRelationItems,
  createEmptyAnnotatorAnalytics,
  formatPercent,
  hintMeta,
  isAnnotatorAnalyticsEmpty,
  normalizeAnnotatorAnalytics
} from '@/utils/analytics'

const auth = useAuthStore()

const data = ref(createEmptyAnnotatorAnalytics())
const loading = ref(false)
const loadError = ref('')
const refreshWarning = ref('')
let loadedOnce = false

const isEmpty = computed(() => isAnnotatorAnalyticsEmpty(data.value))
const displayName = computed(() => data.value.name || auth.name || '标注员')
const overviewCards = computed(() => {
  const overview = data.value.overview
  return [
    { key: 'tasks', label: '任务数', value: overview.taskCount, unit: '个', tone: 'primary' },
    { key: 'documents', label: '文书数', value: overview.documentCount, unit: '份', tone: 'primary' },
    { key: 'submissions', label: '提交数', value: overview.submissionCount, unit: '份', tone: 'accent' },
    { key: 'ai', label: 'AI 调用次数', value: overview.aiActionCount, unit: '次', tone: 'accent' },
    { key: 'relations', label: '关系数', value: overview.relationCount, unit: '条', tone: 'success' },
    { key: 'diagrams', label: '图示数', value: overview.diagramCount, unit: '个', tone: 'warning' }
  ]
})
const aiBars = computed(() => buildActionBars(data.value.aiByAction))
const relationItems = computed(() => buildRelationItems(data.value.relationTypes))
const adoption = computed(() => data.value.aiUsage.adoption)
const adoptionComposition = computed(() => buildAdoptionComposition(adoption.value))
const adoptionActionRows = computed(() => buildAdoptionActionRows(adoption.value))
const adoptionMetrics = computed(() => {
  const info = adoption.value
  if (!info.available || info.activeCount <= 0) return []
  return [
    { key: 'utilization', label: '利用率', value: formatPercent(info.utilizationRate), hint: '含修改后采纳' },
    { key: 'strict', label: '严格采纳率', value: formatPercent(info.strictAdoptionRate), hint: `${info.adoptedCount} / ${info.activeCount} 条` },
    { key: 'modified', label: '修改后采纳率', value: formatPercent(info.modifiedAdoptionRate), hint: `${info.modifiedCount} / ${info.activeCount} 条` },
    { key: 'discard', label: '未采纳率', value: formatPercent(info.discardRate), hint: `${info.discardedCount} / ${info.activeCount} 条` }
  ]
})

async function load({ manual = false } = {}) {
  loading.value = true
  try {
    const raw = await analyticsApi.annotationMe({ silent: true })
    data.value = normalizeAnnotatorAnalytics(raw)
    loadError.value = ''
    refreshWarning.value = ''
    loadedOnce = true
    if (manual) ElMessage.success('标注反馈已刷新')
    return true
  } catch (e) {
    if (loadedOnce) {
      refreshWarning.value = REFRESH_ERROR_TEXT
    } else {
      loadError.value = describeLoadError(e, '个人标注反馈加载失败，请重试')
      refreshWarning.value = ''
      data.value = createEmptyAnnotatorAnalytics()
    }
    return false
  } finally {
    loading.value = false
  }
}

function refresh() {
  load({ manual: true })
}

onMounted(load)
</script>

<template>
  <div class="analytics-panel" v-loading="loading">
    <el-card shadow="never" class="header-card mb">
      <div class="page-head">
        <div class="head-main">
          <h2 class="page-title">分析中心 <span class="slash">/</span> 我的标注反馈</h2>
          <div class="page-sub">{{ displayName }} 的标注工作统计、AI 使用情况与改进建议</div>
        </div>
        <div class="head-actions">
          <el-button :loading="loading" @click="refresh">刷新</el-button>
        </div>
      </div>
    </el-card>

    <LoadError v-if="loadError" :message="loadError" :retrying="loading" @retry="load" />
    <LoadError
      v-else-if="refreshWarning"
      variant="warning"
      :message="refreshWarning"
      :retrying="loading"
      retry-text="重新加载"
      @retry="refresh"
    />

    <template v-if="!loadError">
      <el-card v-if="isEmpty" shadow="never">
        <el-empty description="暂无标注反馈数据" :image-size="80">
          <div class="empty-tip">完成并提交标注任务后，这里会展示你的工作量、AI 使用分布、关系类型与改进建议。</div>
        </el-empty>
      </el-card>

      <template v-else>
        <MetricCards :items="overviewCards" class="mb" />

        <el-card shadow="never" class="adoption-card mb">
          <template #header>
            <div class="card-head">
              <span class="card-title">AI 建议采纳摘要</span>
              <span v-if="adoption.available && adoption.activeCount > 0" class="card-hint">
                有效建议 {{ adoption.activeCount }} 条 · 生成 {{ adoption.generatedCount }} 条
              </span>
            </div>
          </template>
          <div v-if="!adoption.available" class="hint-text">暂无 AI 建议采纳记录（在新版标注工作台应用 AI 建议并提交后生成）</div>
          <el-alert
            v-else-if="adoption.activeCount === 0"
            type="info"
            :closable="false"
            show-icon
            :title="`已生成 ${adoption.generatedCount} 条 AI 建议（草稿/待提交），提交后才会计算采纳情况`"
          />
          <div v-else class="me-adoption">
            <div class="me-adoption-metrics">
              <div v-for="item in adoptionMetrics" :key="item.key" class="me-adoption-metric">
                <div class="mini-label">{{ item.label }}</div>
                <div class="mini-value">{{ item.value }}</div>
                <div class="mini-hint">{{ item.hint }}</div>
              </div>
            </div>
            <div class="me-adoption-detail">
              <StackedBar :items="adoptionComposition" />
              <div v-if="adoptionActionRows.length" class="me-adoption-actions">
                <span
                  v-for="row in adoptionActionRows"
                  :key="row.action"
                  class="me-adoption-chip"
                  :title="row.title"
                >{{ row.label }} · 利用率 {{ formatPercent(row.utilizationRate) }}</span>
              </div>
              <div class="me-adoption-note">
                采纳需有应用记录（APPLIED）；未应用但内容一致仅记巧合一致，不计采纳。
              </div>
            </div>
          </div>
        </el-card>

        <div class="chart-grid">
          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">AI 使用分布</span>
                <span class="card-hint">按操作类型统计调用次数</span>
              </div>
            </template>
            <BarChart :items="aiBars" orientation="horizontal" />
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">关系类型分布</span>
                <span class="card-hint">你提交的关系类型构成</span>
              </div>
            </template>
            <DonutChart :items="relationItems" center-label="关系总数" />
          </el-card>

          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">反馈建议</span>
                <span class="card-hint">结合你的标注记录生成的改进提示</span>
              </div>
            </template>
            <div v-if="!data.feedbackHints.length" class="hint-text">暂无反馈建议</div>
            <div v-else class="hint-list">
              <div
                v-for="(hint, index) in data.feedbackHints"
                :key="index"
                class="feedback-hint"
                :class="'level-' + hint.level"
              >
                <div class="hint-head">
                  <el-tag size="small" :type="hintMeta(hint.level).tag">{{ hintMeta(hint.level).label }}</el-tag>
                  <span class="hint-title">{{ hint.title }}</span>
                </div>
                <div v-if="hint.description" class="hint-desc">{{ hint.description }}</div>
              </div>
            </div>
          </el-card>

          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">最近提交</span>
                <span class="card-hint">最近提交的标注与图示记录</span>
              </div>
            </template>
            <el-table :data="data.recentSubmissions" empty-text="暂无提交记录">
              <el-table-column label="任务" min-width="200">
                <template #default="{ row }">
                  <div class="cell-main">{{ row.taskName || row.taskId || '—' }}</div>
                  <div v-if="row.taskName && row.taskId" class="cell-sub">{{ row.taskId }}</div>
                </template>
              </el-table-column>
              <el-table-column label="文书" min-width="220">
                <template #default="{ row }">
                  <div class="cell-main">{{ row.documentTitle || row.documentId || '—' }}</div>
                </template>
              </el-table-column>
              <el-table-column label="轮次" width="130">
                <template #default="{ row }">
                  <el-tag v-if="row.roundLabel" size="small" type="info">{{ row.roundLabel }}</el-tag>
                  <span v-else class="muted">—</span>
                </template>
              </el-table-column>
              <el-table-column label="提交时间" width="170">
                <template #default="{ row }">{{ fmtDateTime(row.submittedAt) || '—' }}</template>
              </el-table-column>
              <el-table-column label="关系数" width="90">
                <template #default="{ row }">{{ row.relationCount }}</template>
              </el-table-column>
            </el-table>
          </el-card>
        </div>
      </template>
    </template>
  </div>
</template>

<style scoped>
.analytics-panel { min-width: 0; }
.mb { margin-bottom: 14px; }
.header-card :deep(.el-card__body) { padding-bottom: 18px; }
.page-head { display: flex; flex-wrap: wrap; align-items: flex-start; justify-content: space-between; gap: 12px; }
.head-main { min-width: 0; }
.page-title { margin: 0; font-size: 23px; line-height: 1.3; font-weight: 600; }
.slash { color: var(--faint); font-weight: 400; margin: 0 2px; }
.page-sub { margin-top: 5px; color: var(--muted); font-size: 13px; line-height: 1.6; }
.head-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.empty-tip { max-width: 460px; color: var(--faint); font-size: 13px; line-height: 1.7; text-align: center; }

.chart-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; align-items: stretch; }
.chart-card { min-width: 0; }
.span-2 { grid-column: 1 / -1; }
.card-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; }
.card-title { font-weight: 600; }
.card-hint { color: var(--faint); font-size: 12px; font-weight: 400; }

.adoption-card :deep(.el-card__body) { padding-top: 16px; padding-bottom: 16px; }
.me-adoption { display: grid; grid-template-columns: minmax(0, 1.1fr) minmax(0, 1fr); gap: 20px 24px; align-items: start; }
.me-adoption-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
.me-adoption-metric { background: #faf8f3; border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 10px 12px; min-width: 0; }
.mini-label { font-size: 12px; color: var(--muted); line-height: 1.5; }
.mini-value { margin-top: 4px; font-family: var(--font-display); font-size: 20px; font-weight: 600; color: var(--ink); line-height: 1.2; font-variant-numeric: tabular-nums; }
.mini-hint { margin-top: 2px; font-size: 11px; color: var(--faint); line-height: 1.45; }
.me-adoption-detail { min-width: 0; display: flex; flex-direction: column; gap: 10px; }
.me-adoption-actions { display: flex; flex-wrap: wrap; gap: 6px 8px; }
.me-adoption-chip { display: inline-flex; align-items: center; padding: 2px 9px; border-radius: 999px; background: #f0ede6; color: var(--info); font-size: 12px; line-height: 1.7; }
.me-adoption-note { font-size: 12px; color: var(--faint); line-height: 1.6; }

.hint-list { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 12px; }
.feedback-hint { border: 1px solid var(--line); border-left: 4px solid var(--info); border-radius: var(--radius-sm); padding: 12px 14px; background: #f7f5f1; min-width: 0; }
.feedback-hint.level-success { border-left-color: var(--success); background: #f3f7f3; }
.feedback-hint.level-warning { border-left-color: var(--warning); background: #fbf6ee; }
.feedback-hint.level-info { border-left-color: var(--info); background: #f7f5f1; }
.hint-head { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.hint-title { font-size: 14px; font-weight: 600; color: var(--ink); line-height: 1.5; }
.hint-desc { margin-top: 6px; color: var(--ink-2); font-size: 13px; line-height: 1.7; word-break: break-word; }
.hint-text { color: var(--faint); font-size: 13px; }

.cell-main { color: var(--ink); font-weight: 500; line-height: 1.5; word-break: break-word; }
.cell-sub { color: var(--faint); font-size: 12px; line-height: 1.5; }
.muted { color: var(--faint); font-size: 12px; }

@media (max-width: 960px) {
  .chart-grid { grid-template-columns: minmax(0, 1fr); }
  .span-2 { grid-column: auto; }
  .me-adoption { grid-template-columns: minmax(0, 1fr); }
  .me-adoption-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
