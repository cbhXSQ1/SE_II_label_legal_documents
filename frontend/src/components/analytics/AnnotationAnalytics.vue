<script setup>
// 仲裁员 / 任务管理者 / 总管理员视角：分析中心 / 标注质量分析。
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { analyticsApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { fetchAllMyTasks } from '@/utils/tasks'
import { describeLoadError, REFRESH_ERROR_TEXT } from '@/composables/useLoadState'
import { fmtDateTime } from '@/utils/format'
import LoadError from '@/components/LoadError.vue'
import MetricCards from '@/components/analytics/MetricCards.vue'
import BarChart from '@/components/charts/BarChart.vue'
import DonutChart from '@/components/charts/DonutChart.vue'
import StackedBar from '@/components/charts/StackedBar.vue'
import {
  agreementColor,
  buildAdoptionActionRows,
  buildAdoptionComposition,
  buildAgreementBars,
  buildAiActionBars,
  buildAnnotatorTop,
  buildConflictItems,
  buildDecisionMethodItems,
  buildDecisionOutcomeItems,
  buildRelationItems,
  buildStructureRatios,
  createEmptyAnnotationAnalytics,
  formatDensity,
  formatInteger,
  formatPercent,
  formatScore,
  isAnnotationAnalyticsEmpty,
  normalizeAnnotationAnalytics,
  riskInfo
} from '@/utils/analytics'

const auth = useAuthStore()

const data = ref(createEmptyAnnotationAnalytics())
const loading = ref(false)
const loadError = ref('')
const refreshWarning = ref('')

const taskId = ref('')
const taskOptions = ref([])
const tasksLoading = ref(false)

let requestSeq = 0
let loadedKey = null

const canFilterTasks = computed(() => ['TASK_MANAGER', 'ARBITER'].includes(String(auth.identity || '').toUpperCase()))

const isEmpty = computed(() => isAnnotationAnalyticsEmpty(data.value))

const overviewCards = computed(() => {
  const overview = data.value.overview
  return [
    { key: 'tasks', label: '任务数', value: overview.taskCount, unit: '个', tone: 'primary' },
    { key: 'documents', label: '文书数', value: overview.documentCount, unit: '份', tone: 'primary' },
    { key: 'annotators', label: '标注员数', value: overview.annotatorCount, unit: '人', tone: 'primary' },
    { key: 'submissions', label: '提交数', value: overview.submissionCount, unit: '份', tone: 'accent' },
    { key: 'ai', label: 'AI 标注调用', value: overview.aiActionCount, unit: '次', tone: 'accent' },
    {
      key: 'conflicts',
      label: '冲突数',
      value: overview.conflictCount,
      unit: '项',
      hint: `已裁定 ${overview.resolvedConflictCount} 项`,
      tone: 'warning'
    },
    {
      key: 'review',
      label: '优先复核',
      value: overview.reviewPriorityCount,
      unit: '项',
      hint: '高风险 / 中风险',
      tone: 'danger'
    }
  ]
})

const aiBars = computed(() => buildAiActionBars(data.value.aiUsage))
const aiTop = computed(() => buildAnnotatorTop(data.value.aiUsage.byAnnotator, 5))
const adoption = computed(() => data.value.aiUsage.adoption)
const adoptionComposition = computed(() => buildAdoptionComposition(adoption.value))
const adoptionActionRows = computed(() => buildAdoptionActionRows(adoption.value))
const adoptionMetrics = computed(() => {
  const info = adoption.value
  if (!info.available || info.activeCount <= 0) return []
  return [
    { key: 'strict', label: '严格采纳率', value: formatPercent(info.strictAdoptionRate), hint: `${info.adoptedCount} / ${info.activeCount} 条` },
    { key: 'modified', label: '修改后采纳率', value: formatPercent(info.modifiedAdoptionRate), hint: `${info.modifiedCount} / ${info.activeCount} 条` },
    { key: 'discard', label: '未采纳率', value: formatPercent(info.discardRate), hint: `${info.discardedCount} / ${info.activeCount} 条` },
    { key: 'modratio', label: '修改比例', value: formatPercent(info.modificationRatio), hint: '修改后采纳 / 已利用建议' }
  ]
})
const modelUsage = computed(() => data.value.aiUsage.byModel)
const qualityCards = computed(() => {
  const metrics = data.value.qualityMetrics
  return [
    { key: 'diagramReview', label: '图示审查', value: formatInteger(metrics.diagramReviewCount), unit: '次' },
    { key: 'diagramReturned', label: '图示退回', value: formatInteger(metrics.diagramReturnedCount), unit: '次' },
    { key: 'expertQuestion', label: '专家问题', value: formatInteger(metrics.expertQuestionCount), unit: '个' },
    { key: 'pendingExpert', label: '待回复专家问题', value: formatInteger(metrics.pendingExpertQuestionCount), unit: '个' },
    { key: 'finalVersion', label: '最终版本', value: formatInteger(metrics.finalVersionCount), unit: '份' },
    { key: 'diagram', label: '图示数', value: formatInteger(metrics.diagramCount), unit: '个' }
  ]
})
const decisionStats = computed(() => data.value.decisionStats)
const hasDecisionData = computed(() => {
  const stats = decisionStats.value
  return stats.decidedCount > 0 || stats.methodDistribution.length > 0 || stats.outcomeDistribution.length > 0
})
const decisionMethodItems = computed(() => buildDecisionMethodItems(decisionStats.value.methodDistribution))
const decisionOutcomeItems = computed(() => buildDecisionOutcomeItems(decisionStats.value.outcomeDistribution))
const agreementBars = computed(() => buildAgreementBars(data.value.agreement))
const relationItems = computed(() => buildRelationItems(data.value.relationTypes))
const conflictItems = computed(() => buildConflictItems(data.value.conflictTypes))
const structureRatios = computed(() => buildStructureRatios(data.value.graphMetrics))

const structureCards = computed(() => {
  const metrics = data.value.graphMetrics
  const unit = (value, suffix) => (value === null ? '' : suffix)
  return [
    { key: 'nodes', label: '平均节点数', value: formatScore(metrics.avgNodes), unit: unit(metrics.avgNodes, '个') },
    { key: 'relations', label: '平均关系数', value: formatScore(metrics.avgRelations), unit: unit(metrics.avgRelations, '条') },
    { key: 'edges', label: '平均边数', value: formatScore(metrics.avgEdges), unit: unit(metrics.avgEdges, '条') },
    { key: 'isolated', label: '孤立节点数', value: metrics.isolatedNodes, unit: '个' },
    { key: 'depth', label: '最长关系链', value: metrics.maxChainDepth, unit: '层' },
    { key: 'density', label: '图密度', value: formatDensity(metrics.density), unit: '' }
  ]
})

async function loadTaskOptions() {
  if (!canFilterTasks.value) return
  tasksLoading.value = true
  try {
    const result = await fetchAllMyTasks({ silent: true })
    taskOptions.value = (result.tasks || []).filter((task) =>
      task && !task.teaching && task.status !== 'DRAFT' && task.status !== 'WITHDRAWN')
  } catch (e) {
    taskOptions.value = []
  } finally {
    tasksLoading.value = false
  }
}

async function load({ manual = false } = {}) {
  const key = taskId.value || 'ALL'
  const token = ++requestSeq
  loading.value = true
  try {
    const params = taskId.value ? { taskId: taskId.value } : {}
    const raw = await analyticsApi.annotation(params, { silent: true })
    if (token !== requestSeq) return false
    data.value = normalizeAnnotationAnalytics(raw)
    loadError.value = ''
    refreshWarning.value = ''
    loadedKey = key
    if (manual) ElMessage.success('分析数据已刷新')
    return true
  } catch (e) {
    if (token !== requestSeq) return false
    if (loadedKey === key) {
      refreshWarning.value = REFRESH_ERROR_TEXT
    } else {
      loadError.value = describeLoadError(e, '标注质量分析加载失败，请重试')
      refreshWarning.value = ''
      data.value = createEmptyAnnotationAnalytics()
    }
    return false
  } finally {
    if (token === requestSeq) loading.value = false
  }
}

function onTaskChange() {
  taskId.value = taskId.value || ''
  data.value = createEmptyAnnotationAnalytics()
  loadError.value = ''
  refreshWarning.value = ''
  loadedKey = null
  load()
}

function refresh() {
  load({ manual: true })
}

onMounted(async () => {
  await Promise.all([loadTaskOptions(), load()])
})
</script>

<template>
  <div class="analytics-panel" v-loading="loading">
    <el-card shadow="never" class="header-card mb">
      <div class="page-head">
        <div class="head-main">
          <h2 class="page-title">分析中心 <span class="slash">/</span> 标注质量分析</h2>
          <div class="page-sub">
            查看 AI 使用与建议采纳、三阶段一致度、冲突分布、论证结构指标、审查流程质量与优先复核任务<template v-if="data.generatedAt"> · 生成于 {{ fmtDateTime(data.generatedAt) }}</template>
          </div>
        </div>
        <div class="head-actions">
          <div v-if="taskOptions.length" class="toolbar-item">
            <span class="toolbar-label">任务</span>
            <el-select
              v-model="taskId"
              clearable
              placeholder="全部任务"
              style="width: 240px;"
              :loading="tasksLoading"
              @change="onTaskChange"
            >
              <el-option label="全部任务" value="" />
              <el-option
                v-for="task in taskOptions"
                :key="task.id"
                :label="task.name || task.id"
                :value="task.id"
              />
            </el-select>
          </div>
          <span v-else class="scope-note">统计范围：全部任务</span>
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
        <el-empty description="暂无标注质量分析数据" :image-size="80">
          <div class="empty-tip">当前筛选范围内没有可统计的标注任务、提交或冲突记录，请切换任务或稍后刷新。</div>
        </el-empty>
      </el-card>

      <template v-else>
        <MetricCards :items="overviewCards" class="mb" />

        <div class="chart-grid">
          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">AI 标注使用记录</span>
                <span v-if="data.aiUsage.available" class="card-hint">
                  共 {{ data.aiUsage.totalActions }} 次调用<template v-if="data.aiUsage.workspaceDraftCount"> · 工作区草稿 {{ data.aiUsage.workspaceDraftCount }} 份</template>
                </span>
              </div>
            </template>
            <el-alert
              v-if="!data.aiUsage.available"
              type="info"
              :closable="false"
              show-icon
              title="暂无可用的 AI 标注使用记录"
              :description="data.aiUsage.note || '当前统计范围内尚未记录 AI 标注调用。'"
            />
            <div v-else class="ai-usage">
              <div class="ai-actions">
                <BarChart :items="aiBars" orientation="horizontal" />
                <div v-if="data.aiUsage.note" class="usage-note">{{ data.aiUsage.note }}</div>
              </div>
              <div class="ai-annotators">
                <div class="sub-title">按标注员统计（Top 5）</div>
                <div v-if="aiTop.length" class="rank-list">
                  <div v-for="(item, index) in aiTop" :key="item.annotatorId || item.name" class="rank-row">
                    <span class="rank-no">{{ index + 1 }}</span>
                    <span class="rank-name">{{ item.name }}</span>
                    <div class="rank-track"><div class="rank-fill" :style="{ width: item.share + '%' }" /></div>
                    <span class="rank-count">{{ item.count }} 次</span>
                  </div>
                </div>
                <div v-else class="hint-text">暂无按标注员统计的 AI 使用记录</div>
              </div>
            </div>
          </el-card>

          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">AI 建议采纳情况</span>
                <span class="card-hint">仅统计切分 / 要素 / 关系三类 AI 建议，采纳需有应用记录</span>
              </div>
            </template>
            <div v-if="!adoption.available" class="adoption-empty">
              <el-empty description="暂无 AI 建议采纳记录" :image-size="64">
                <div class="empty-tip">在新版标注工作台应用 AI 建议并提交后生成；未归因的旧数据不计算采纳率。</div>
              </el-empty>
            </div>
            <template v-else-if="adoption.activeCount === 0">
              <el-alert
                type="info"
                :closable="false"
                show-icon
                :title="`已生成 ${adoption.generatedCount} 条 AI 建议（草稿/待提交），提交后才会计算采纳情况`"
                description="草稿与未提交批次不计入最终采纳率分母；重新生成前的旧批次也不计入最终评估。"
              />
              <div class="adoption-counts">
                <span>生成批次 <b>{{ adoption.generatedBatches }}</b></span>
                <span>生成建议 <b>{{ adoption.generatedCount }}</b></span>
                <span>待提交建议 <b>{{ adoption.draftCount }}</b></span>
                <span v-if="data.aiUsage.workspaceDraftCount">工作区草稿 <b>{{ data.aiUsage.workspaceDraftCount }}</b></span>
              </div>
            </template>
            <template v-else>
              <div class="adoption-top">
                <div class="adoption-main">
                  <div class="adoption-main-value">{{ formatPercent(adoption.utilizationRate) }}</div>
                  <div class="adoption-main-label">AI 建议利用率（含修改后采纳）</div>
                  <div class="adoption-main-sub">有效建议 {{ adoption.activeCount }} 条 · 已应用 {{ adoption.appliedCount }} 条</div>
                </div>
                <div class="adoption-metrics">
                  <div v-for="item in adoptionMetrics" :key="item.key" class="adoption-metric">
                    <div class="adoption-metric-label">{{ item.label }}</div>
                    <div class="adoption-metric-value">{{ item.value }}</div>
                    <div class="adoption-metric-hint">{{ item.hint }}</div>
                  </div>
                </div>
              </div>
              <div class="adoption-counts">
                <span>生成批次 <b>{{ adoption.generatedBatches }}</b></span>
                <span>生成建议 <b>{{ adoption.generatedCount }}</b></span>
                <span>待提交建议 <b>{{ adoption.draftCount }}</b></span>
                <span>有效建议 <b>{{ adoption.activeCount }}</b></span>
                <span>已应用 <b>{{ adoption.appliedCount }}</b></span>
                <span>严格采纳 <b>{{ adoption.adoptedCount }}</b></span>
                <span>修改后采纳 <b>{{ adoption.modifiedCount }}</b></span>
                <span>未采纳 <b>{{ adoption.discardedCount }}</b></span>
                <span v-if="data.aiUsage.workspaceDraftCount">工作区草稿 <b>{{ data.aiUsage.workspaceDraftCount }}</b></span>
              </div>
              <div class="adoption-body">
                <div class="adoption-composition">
                  <div class="sub-title">有效建议构成（共 {{ adoption.activeCount }} 条）</div>
                  <StackedBar :items="adoptionComposition" />
                  <div class="adoption-audit">
                    <div class="audit-line">
                      <b>巧合一致 {{ adoption.coincidentalMatchCount }} 条</b>：未应用但内容相同，仅作审计，不计入采纳。
                    </div>
                    <div class="audit-note">
                      {{ adoption.note || '采纳/修改后采纳需存在 APPLIED 且未移除；未应用但内容一致仅记巧合一致，不计采纳；草稿与未提交批次不计入最终分母。' }}
                    </div>
                  </div>
                </div>
                <div class="adoption-actions">
                  <div class="sub-title">按环节采纳情况</div>
                  <div v-if="adoptionActionRows.length" class="adoption-action-list">
                    <div v-for="row in adoptionActionRows" :key="row.action" class="adoption-action-row">
                      <div class="adoption-action-head">
                        <span class="adoption-action-name">{{ row.label }}</span>
                        <span class="adoption-action-rates">
                          利用率 {{ formatPercent(row.utilizationRate) }} · 严格 {{ formatPercent(row.strictAdoptionRate) }} · 修改后 {{ formatPercent(row.modifiedAdoptionRate) }}
                        </span>
                      </div>
                      <div class="adoption-action-track" :title="row.title">
                        <div
                          v-for="seg in row.segments"
                          v-show="seg.share > 0"
                          :key="seg.key"
                          class="adoption-action-seg"
                          :style="{ width: seg.share + '%', background: seg.color }"
                        />
                      </div>
                      <div class="adoption-action-meta">{{ row.metaText }} · 未采纳率 {{ formatPercent(row.discardRate) }}</div>
                    </div>
                  </div>
                  <div v-else class="hint-text">暂无分环节采纳数据</div>
                </div>
              </div>
            </template>
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">AI 模型与 Token 使用</span>
                <span class="card-hint">按模型统计调用次数与 Token 用量</span>
              </div>
            </template>
            <el-table v-if="modelUsage.length" :data="modelUsage" empty-text="暂无模型 Token 使用记录">
              <el-table-column label="模型" min-width="140">
                <template #default="{ row }">
                  <div class="cell-main">{{ row.model }}</div>
                  <div v-if="row.providerId" class="cell-sub">供应商 {{ row.providerId }}</div>
                </template>
              </el-table-column>
              <el-table-column label="调用次数" width="90">
                <template #default="{ row }">{{ row.count }}</template>
              </el-table-column>
              <el-table-column label="总 Token" width="150">
                <template #default="{ row }">
                  <div class="cell-main">{{ formatInteger(row.totalTokens) }}</div>
                  <div class="cell-sub">输入 {{ formatInteger(row.promptTokens) }} · 输出 {{ formatInteger(row.completionTokens) }}</div>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-else description="暂无模型 Token 使用记录" :image-size="56" />
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">审查与流程质量</span>
                <span class="card-hint">图示审查、专家问题与最终版本产出</span>
              </div>
            </template>
            <div class="mini-metrics">
              <div v-for="item in qualityCards" :key="item.key" class="mini-metric">
                <div class="mini-label">{{ item.label }}</div>
                <div class="mini-value">{{ item.value }}<span class="mini-unit">{{ item.unit }}</span></div>
              </div>
            </div>
          </el-card>

          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">裁定统计</span>
                <span class="card-hint">裁定方法分布与裁定结果分布</span>
              </div>
            </template>
            <div v-if="!hasDecisionData" class="decision-empty">
              <el-empty description="暂无裁定统计数据" :image-size="64">
                <div class="empty-tip">产生冲突裁定记录后，这里会展示裁定方法与结果分布。</div>
              </el-empty>
            </div>
            <div v-else class="decision-wrap">
              <div class="decision-summary">
                <div class="agreement-number">
                  <div class="agreement-value">{{ formatInteger(decisionStats.decidedCount) }}</div>
                  <div class="agreement-label">已裁定总数（项）</div>
                </div>
                <div class="decision-summary-note">裁定方法与结果分布按已保存的裁定记录统计。</div>
              </div>
              <div class="decision-donut">
                <div class="sub-title">裁定方法分布</div>
                <DonutChart :items="decisionMethodItems" center-label="方法合计" />
              </div>
              <div class="decision-donut">
                <div class="sub-title">裁定结果分布</div>
                <DonutChart :items="decisionOutcomeItems" center-label="结果合计" />
              </div>
            </div>
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">三阶段一致度</span>
                <span class="card-hint">要素 / 关系 / 图示</span>
              </div>
            </template>
            <div class="agreement-wrap">
              <div class="agreement-number">
                <div class="agreement-value" :style="{ color: agreementColor(data.agreement.averageAgreement) }">
                  {{ formatPercent(data.agreement.averageAgreement) }}
                </div>
                <div class="agreement-label">平均一致度</div>
              </div>
              <div class="agreement-bars">
                <BarChart :items="agreementBars" orientation="horizontal" :max="100" />
              </div>
            </div>
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">论证结构指标</span>
                <span class="card-hint">基于已提交图示统计</span>
              </div>
            </template>
            <div class="mini-metrics">
              <div v-for="item in structureCards" :key="item.key" class="mini-metric">
                <div class="mini-label">{{ item.label }}</div>
                <div class="mini-value">{{ item.value }}<span v-if="item.unit" class="mini-unit">{{ item.unit }}</span></div>
              </div>
            </div>
            <div class="sub-title structure-sub">关系类型占比</div>
            <StackedBar :items="structureRatios" />
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">关系类型分布</span>
                <span class="card-hint">已标注关系类型构成</span>
              </div>
            </template>
            <DonutChart :items="relationItems" center-label="关系总数" />
          </el-card>

          <el-card shadow="never" class="chart-card">
            <template #header>
              <div class="card-head">
                <span class="card-title">冲突类型分布</span>
                <span class="card-hint">标注员之间的分歧类型</span>
              </div>
            </template>
            <DonutChart :items="conflictItems" center-label="冲突总数" />
          </el-card>

          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">优先复核任务</span>
                <span class="card-hint">按风险等级与待处理冲突排序</span>
              </div>
            </template>
            <el-table :data="data.reviewPriorities" empty-text="暂无优先复核任务">
              <el-table-column label="任务 / 文书" min-width="240">
                <template #default="{ row }">
                  <div class="cell-main">{{ row.taskName || row.taskId || '—' }}</div>
                  <div class="cell-sub">{{ row.documentTitle || row.documentId || '—' }}</div>
                </template>
              </el-table-column>
              <el-table-column label="风险等级" width="100">
                <template #default="{ row }">
                  <el-tag size="small" :type="riskInfo(row.riskLevel).tag">{{ riskInfo(row.riskLevel).label }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="待处理冲突" width="100">
                <template #default="{ row }">{{ row.pendingConflicts }}</template>
              </el-table-column>
              <el-table-column label="平均一致度" width="110">
                <template #default="{ row }">{{ formatPercent(row.averageAgreement) }}</template>
              </el-table-column>
              <el-table-column label="复核原因" min-width="240">
                <template #default="{ row }">
                  <template v-if="row.reasons.length">
                    <el-tag
                      v-for="(reason, index) in row.reasons"
                      :key="index"
                      size="small"
                      type="info"
                      class="tag-gap"
                    >{{ reason }}</el-tag>
                  </template>
                  <span v-else class="muted">—</span>
                </template>
              </el-table-column>
            </el-table>
          </el-card>

          <el-card shadow="never" class="chart-card span-2">
            <template #header>
              <div class="card-head">
                <span class="card-title">标注员画像</span>
                <span class="card-hint">提交、AI 使用、关系产出与一致度</span>
              </div>
            </template>
            <el-table :data="data.annotators" empty-text="暂无标注员数据">
              <el-table-column prop="name" label="姓名" min-width="120" />
              <el-table-column prop="submissionCount" label="提交数" width="100" />
              <el-table-column prop="aiActionCount" label="AI 调用次数" width="130" />
              <el-table-column prop="relationCount" label="关系数" width="100" />
              <el-table-column label="平均一致度" width="120">
                <template #default="{ row }">{{ formatPercent(row.averageAgreement) }}</template>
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
.toolbar-item { display: inline-flex; align-items: center; gap: 8px; }
.toolbar-label { color: var(--muted); font-size: 13px; white-space: nowrap; }
.scope-note { color: var(--faint); font-size: 12px; }
.empty-tip { max-width: 460px; color: var(--faint); font-size: 13px; line-height: 1.7; text-align: center; }

.chart-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; align-items: stretch; }
.chart-card { min-width: 0; }
.span-2 { grid-column: 1 / -1; }
.card-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; }
.card-title { font-weight: 600; }
.card-hint { color: var(--faint); font-size: 12px; font-weight: 400; }

.ai-usage { display: grid; grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr); gap: 24px; align-items: start; }
.ai-actions { min-width: 0; }
.usage-note { margin-top: 14px; padding: 8px 12px; border-radius: 8px; background: #faf8f3; color: var(--muted); font-size: 12px; line-height: 1.7; }
.ai-annotators { min-width: 0; }
.sub-title { font-size: 13px; font-weight: 600; color: var(--ink-2); margin-bottom: 10px; }
.rank-list { display: flex; flex-direction: column; gap: 10px; }
.rank-row { display: flex; align-items: center; gap: 10px; font-size: 13px; color: var(--ink-2); }
.rank-no { width: 20px; height: 20px; border-radius: 50%; background: #f0ede6; color: var(--muted); font-size: 11px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; flex: none; }
.rank-row:first-child .rank-no { background: var(--ink); color: #fffdfa; }
.rank-name { width: 64px; flex: none; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.rank-track { flex: 1; min-width: 0; height: 8px; border-radius: 999px; background: #efeae0; overflow: hidden; }
.rank-fill { height: 100%; border-radius: 999px; background: var(--accent); }
.rank-count { width: 46px; text-align: right; white-space: nowrap; font-weight: 600; color: var(--ink); font-variant-numeric: tabular-nums; }
.hint-text { color: var(--faint); font-size: 13px; padding: 8px 0; }

.agreement-wrap { display: flex; flex-wrap: wrap; align-items: center; gap: 18px 24px; }
.agreement-number { flex: none; min-width: 108px; padding: 12px 14px; border-radius: var(--radius); background: #faf8f3; border: 1px solid var(--line); text-align: center; }
.agreement-value { font-family: var(--font-display); font-size: 28px; font-weight: 600; line-height: 1.15; font-variant-numeric: tabular-nums; }
.agreement-label { margin-top: 4px; font-size: 12px; color: var(--muted); }
.agreement-bars { flex: 1 1 220px; min-width: 0; }

.adoption-empty { padding: 6px 0; }
.adoption-top { display: flex; flex-wrap: wrap; gap: 14px; align-items: stretch; }
.adoption-main { flex: 0 0 220px; padding: 14px 16px; border-radius: var(--radius); background: #faf8f3; border: 1px solid var(--line); text-align: center; }
.adoption-main-value { font-family: var(--font-display); font-size: 34px; font-weight: 600; color: var(--ink); line-height: 1.15; font-variant-numeric: tabular-nums; }
.adoption-main-label { margin-top: 4px; font-size: 12px; color: var(--muted); line-height: 1.5; }
.adoption-main-sub { margin-top: 4px; font-size: 12px; color: var(--faint); }
.adoption-metrics { flex: 1 1 420px; display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 10px; }
.adoption-metric { background: #faf8f3; border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 10px 12px; min-width: 0; }
.adoption-metric-label { font-size: 12px; color: var(--muted); line-height: 1.5; }
.adoption-metric-value { margin-top: 4px; font-family: var(--font-display); font-size: 22px; font-weight: 600; color: var(--ink); line-height: 1.2; font-variant-numeric: tabular-nums; }
.adoption-metric-hint { margin-top: 2px; font-size: 11px; color: var(--faint); line-height: 1.45; }
.adoption-counts { display: flex; flex-wrap: wrap; gap: 6px 18px; margin-top: 12px; font-size: 12px; color: var(--muted); line-height: 1.6; }
.adoption-counts b { color: var(--ink); font-weight: 600; }
.adoption-body { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20px 24px; margin-top: 16px; align-items: start; }
.adoption-composition, .adoption-actions { min-width: 0; }
.adoption-audit { margin-top: 12px; padding: 8px 12px; border-radius: 8px; background: #faf8f3; font-size: 12px; line-height: 1.7; color: var(--ink-2); }
.audit-line b { color: var(--warning); }
.audit-note { margin-top: 2px; color: var(--faint); }
.adoption-action-list { display: flex; flex-direction: column; gap: 12px; }
.adoption-action-row { min-width: 0; }
.adoption-action-head { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: baseline; gap: 4px 10px; }
.adoption-action-name { font-size: 13px; font-weight: 600; color: var(--ink-2); }
.adoption-action-rates { font-size: 12px; color: var(--muted); }
.adoption-action-track { display: flex; height: 9px; border-radius: 999px; overflow: hidden; background: #efeae0; margin-top: 6px; }
.adoption-action-seg { height: 100%; }
.adoption-action-meta { margin-top: 4px; font-size: 12px; color: var(--faint); line-height: 1.5; }

.decision-empty { padding: 4px 0; }
.decision-wrap { display: grid; grid-template-columns: 170px repeat(2, minmax(0, 1fr)); gap: 20px; align-items: start; }
.decision-summary { min-width: 0; }
.decision-summary-note { margin-top: 8px; color: var(--faint); font-size: 12px; line-height: 1.6; }
.decision-donut { min-width: 0; }

.mini-metrics { display: grid; grid-template-columns: repeat(auto-fit, minmax(108px, 1fr)); gap: 10px; }
.mini-metric { background: #faf8f3; border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 10px 12px; min-width: 0; }
.mini-label { font-size: 12px; color: var(--muted); line-height: 1.5; }
.mini-value { margin-top: 4px; font-family: var(--font-display); font-size: 20px; font-weight: 600; color: var(--ink); line-height: 1.2; font-variant-numeric: tabular-nums; }
.mini-unit { margin-left: 3px; font-family: var(--font-sans); font-size: 12px; font-weight: 400; color: var(--muted); }
.structure-sub { margin-top: 16px; }

.cell-main { color: var(--ink); font-weight: 500; line-height: 1.5; word-break: break-word; }
.cell-sub { color: var(--faint); font-size: 12px; line-height: 1.5; word-break: break-word; }
.tag-gap { margin: 2px 6px 2px 0; }
.muted { color: var(--faint); font-size: 12px; }

@media (max-width: 960px) {
  .chart-grid { grid-template-columns: minmax(0, 1fr); }
  .span-2 { grid-column: auto; }
  .ai-usage { grid-template-columns: minmax(0, 1fr); }
  .adoption-body { grid-template-columns: minmax(0, 1fr); }
  .decision-wrap { grid-template-columns: minmax(0, 1fr); }
  .adoption-main { flex-basis: 100%; }
}
</style>
