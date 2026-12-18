<script setup>
// 教师视角：分析中心 / 学情分析（含错题推荐）。
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { analyticsApi, teacherApi } from '@/api'
import { describeLoadError, REFRESH_ERROR_TEXT } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'
import MetricCards from '@/components/analytics/MetricCards.vue'
import BarChart from '@/components/charts/BarChart.vue'
import LineChart from '@/components/charts/LineChart.vue'
import DonutChart from '@/components/charts/DonutChart.vue'
import HeatmapChart from '@/components/charts/HeatmapChart.vue'
import StudyEffectChart from '@/components/charts/StudyEffectChart.vue'
import {
  buildErrorItems,
  buildKnowledgeBars,
  buildMasteryLegend,
  buildQuestionTypeBars,
  buildStudyEffectPoints,
  buildTrendChips,
  buildTrendSeries,
  completionText,
  createEmptyTeachingAnalytics,
  difficultyTag,
  formatCount,
  formatLearningDuration,
  formatPercent,
  formatScore,
  formatStudyMinutes,
  normalizeTeachingAnalytics
} from '@/utils/analytics'

const router = useRouter()

const classes = ref([])
const classesLoading = ref(false)
const classLoadError = ref('')

const loading = ref(false)
const loadError = ref('')
const refreshWarning = ref('')

const filters = reactive({ classId: '', studentId: '' })
const activeTab = ref('learning')
const trendPointId = ref('')
const data = ref(createEmptyTeachingAnalytics())
const studentOptions = ref([])

let requestSeq = 0
let loadedForClass = ''

const hasClass = computed(() => classes.value.length > 0 && !!filters.classId)
const threshold = computed(() => data.value.threshold)
const currentClassName = computed(() => {
  if (data.value.className) return data.value.className
  const current = classes.value.find((item) => (item.classId || item.id) === filters.classId)
  return current ? (current.name || current.classCode || current.code || '') : ''
})
const selectedStudent = computed(() => {
  if (!filters.studentId) return null
  return studentOptions.value.find((item) => item.studentId === filters.studentId)
    || data.value.students.find((item) => item.studentId === filters.studentId)
    || null
})
const selectedStudentId = computed(() => filters.studentId || data.value.selectedStudentId || '')
const targetLabel = computed(() => (selectedStudent.value ? selectedStudent.value.name : (currentClassName.value || '全班')))

const overviewCards = computed(() => {
  const overview = data.value.overview
  return [
    { key: 'students', label: '学生数', value: overview.studentCount, unit: '人', tone: 'primary' },
    { key: 'exercises', label: '练习数', value: overview.exerciseCount, unit: '次', tone: 'primary' },
    { key: 'submitted', label: '提交数', value: overview.submittedCount, unit: '份', tone: 'primary' },
    { key: 'completion', label: '完成率', value: formatPercent(overview.completionRate), tone: 'success' },
    {
      key: 'average',
      label: '平均分',
      value: formatScore(overview.averageScore),
      unit: overview.averageScore === null ? '' : '分',
      tone: 'accent'
    },
    {
      key: 'weak-points',
      label: '薄弱知识点',
      value: overview.weakPointCount,
      unit: '个',
      hint: `掌握度低于 ${threshold.value}%`,
      tone: 'danger'
    },
    {
      key: 'weak-students',
      label: '薄弱学生',
      value: overview.weakStudentCount,
      unit: '人',
      hint: '至少有一个薄弱知识点',
      tone: 'warning'
    }
  ]
})

const questionBars = computed(() => buildQuestionTypeBars(data.value.byQuestionType))
const knowledgeBars = computed(() => buildKnowledgeBars(data.value.byKnowledgePoint, threshold.value))
const knowledgeLegend = computed(() => buildMasteryLegend(threshold.value))
const trendChips = computed(() => buildTrendChips(data.value.byKnowledgePoint, threshold.value))
const trendOptions = computed(() => data.value.trends.map((trend) => ({
  pointId: trend.pointId,
  pointName: trend.pointName
})))
const trendSeries = computed(() => buildTrendSeries(data.value.trends, trendPointId.value))
const errorItems = computed(() => buildErrorItems(data.value.errorDistribution))
const studyModel = computed(() => buildStudyEffectPoints(data.value.students, threshold.value))

function mergeStudents(list) {
  const map = new Map(studentOptions.value.map((item) => [item.studentId, item]))
  for (const student of list || []) {
    if (!student || !student.studentId) continue
    if (!map.has(student.studentId)) map.set(student.studentId, { studentId: student.studentId, name: student.name })
  }
  studentOptions.value = [...map.values()]
}

async function loadClasses() {
  classesLoading.value = true
  classLoadError.value = ''
  try {
    const list = await teacherApi.classes({ silent: true })
    classes.value = Array.isArray(list) ? list : []
    if (classes.value.length) {
      const exists = classes.value.some((item) => (item.classId || item.id) === filters.classId)
      if (!exists) {
        filters.classId = classes.value[0].classId || classes.value[0].id || ''
        filters.studentId = ''
        studentOptions.value = []
        trendPointId.value = ''
      }
    } else {
      filters.classId = ''
      filters.studentId = ''
      data.value = createEmptyTeachingAnalytics()
    }
  } catch (e) {
    classes.value = []
    filters.classId = ''
    classLoadError.value = describeLoadError(e, '班级列表加载失败，请重试')
  } finally {
    classesLoading.value = false
  }
}

async function load({ manual = false } = {}) {
  if (!filters.classId) return false
  const token = ++requestSeq
  const classId = filters.classId
  const params = { classId }
  if (filters.studentId) params.studentId = filters.studentId
  loading.value = true
  try {
    const raw = await analyticsApi.teaching(params, { silent: true })
    if (token !== requestSeq) return false
    const normalized = normalizeTeachingAnalytics(raw)
    if (!normalized.className) {
      const current = classes.value.find((item) => (item.classId || item.id) === classId)
      normalized.className = current ? (current.name || current.classCode || current.code || '') : ''
    }
    // 后端可能只返回选中学生；补全已有学生下拉选项
    mergeStudents(normalized.students)
    if (filters.studentId && !studentOptions.value.some((item) => item.studentId === filters.studentId)) {
      const found = normalized.students.find((student) => student.studentId === filters.studentId)
      studentOptions.value.push({ studentId: filters.studentId, name: found ? found.name : filters.studentId })
    }
    data.value = normalized
    if (trendPointId.value && !normalized.trends.some((trend) => trend.pointId === trendPointId.value)) {
      trendPointId.value = ''
    }
    loadedForClass = classId
    loadError.value = ''
    refreshWarning.value = ''
    if (manual) ElMessage.success('分析数据已刷新')
    return true
  } catch (e) {
    if (token !== requestSeq) return false
    if (loadedForClass === classId) {
      refreshWarning.value = REFRESH_ERROR_TEXT
    } else {
      loadError.value = describeLoadError(e, '学情分析加载失败，请重试')
      refreshWarning.value = ''
      data.value = createEmptyTeachingAnalytics()
    }
    return false
  } finally {
    if (token === requestSeq) loading.value = false
  }
}

async function retryClasses() {
  await loadClasses()
  if (filters.classId) await load()
}

async function refresh() {
  if (!hasClass.value) {
    await retryClasses()
    return
  }
  await load({ manual: true })
}

function onClassChange() {
  filters.studentId = ''
  studentOptions.value = []
  trendPointId.value = ''
  data.value = createEmptyTeachingAnalytics()
  loadError.value = ''
  refreshWarning.value = ''
  loadedForClass = ''
  load()
}

function onStudentChange() {
  load()
}

function selectStudent(studentId) {
  if (!studentId || !hasClass.value) return
  if (filters.studentId === studentId) return
  filters.studentId = studentId
  load()
}

function resetToClass() {
  if (!filters.studentId) return
  filters.studentId = ''
  load()
}

function onStudentRowClick(row) {
  if (row && row.studentId) selectStudent(row.studentId)
}

function studentRowClass({ row }) {
  return row && row.studentId === selectedStudentId.value ? 'selected-row' : ''
}

function goTargeted() {
  const query = filters.classId ? { classId: filters.classId } : {}
  router.push({ path: '/teacher/targeted', query })
}

onMounted(async () => {
  await loadClasses()
  if (filters.classId) await load()
})
</script>

<template>
  <div class="analytics-panel" v-loading="loading || classesLoading">
    <el-card shadow="never" class="header-card mb">
      <div class="page-head">
        <div class="head-main">
          <h2 class="page-title">分析中心 <span class="slash">/</span> 学情分析</h2>
          <div class="page-sub">
            按班级查看题型得分、知识点掌握、薄弱趋势与错题推荐<template v-if="currentClassName"> · {{ currentClassName }}</template>
          </div>
        </div>
        <div class="head-actions">
          <el-button :loading="loading" @click="refresh">刷新</el-button>
        </div>
      </div>
      <div class="toolbar">
        <div class="toolbar-item">
          <span class="toolbar-label">班级</span>
          <el-select
            v-model="filters.classId"
            placeholder="请选择班级"
            style="width: 180px;"
            :disabled="!classes.length || classesLoading"
            @change="onClassChange"
          >
            <el-option
              v-for="item in classes"
              :key="item.classId || item.id"
              :label="item.name || item.classCode || item.code || item.classId"
              :value="item.classId || item.id"
            />
          </el-select>
        </div>
        <div class="toolbar-item">
          <span class="toolbar-label">学生</span>
          <el-select
            v-model="filters.studentId"
            placeholder="全班"
            style="width: 160px;"
            :disabled="!hasClass"
            @change="onStudentChange"
          >
            <el-option label="全班" value="" />
            <el-option
              v-for="student in studentOptions"
              :key="student.studentId"
              :label="student.name"
              :value="student.studentId"
            />
          </el-select>
        </div>
        <el-tag v-if="hasClass" type="info" size="small">薄弱阈值 {{ threshold }}%</el-tag>
        <span v-if="selectedStudent" class="toolbar-hint">已选中 {{ selectedStudent.name }}：热力图高亮该生，错题推荐按该生生成</span>
      </div>
    </el-card>

    <LoadError
      v-if="classLoadError"
      :message="classLoadError"
      :retrying="classesLoading"
      @retry="retryClasses"
    />
    <el-card v-else-if="!hasClass && !classesLoading" shadow="never">
      <el-empty description="暂无班级" :image-size="76">
        <div class="empty-tip">请先由教学管理员创建班级并分配学生，分班后即可查看学情分析与错题推荐。</div>
      </el-empty>
    </el-card>
    <template v-else-if="hasClass">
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
        <el-tabs v-model="activeTab" class="analytics-tabs">
          <el-tab-pane label="学情分析" name="learning">
            <MetricCards :items="overviewCards" class="mb" />
            <div class="chart-grid">
              <el-card shadow="never" class="chart-card">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">按题型得分率</span>
                    <span class="card-hint">得分率 / 平均分 / 作答次数</span>
                  </div>
                </template>
                <BarChart :items="questionBars" orientation="vertical" :max="100" :height="190" />
              </el-card>

              <el-card shadow="never" class="chart-card">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">知识点掌握度</span>
                    <span class="card-hint">按掌握度从低到高排列</span>
                  </div>
                </template>
                <BarChart
                  :items="knowledgeBars"
                  orientation="horizontal"
                  :max="100"
                  :legend="knowledgeLegend"
                />
              </el-card>

              <el-card shadow="never" class="chart-card span-2">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">学生 × 知识点掌握度</span>
                    <span class="card-hint">颜色越深掌握度越高，点击学生可选中并刷新推荐</span>
                  </div>
                </template>
                <HeatmapChart
                  :points="data.heatmap.points"
                  :students="data.heatmap.students"
                  :selected-student-id="selectedStudentId"
                  :threshold="threshold"
                  @select-student="selectStudent"
                />
              </el-card>

              <el-card shadow="never" class="chart-card">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">薄弱知识点趋势</span>
                    <el-select
                      v-model="trendPointId"
                      size="small"
                      style="width: 168px;"
                      :disabled="!trendOptions.length"
                    >
                      <el-option label="全部知识点" value="" />
                      <el-option
                        v-for="option in trendOptions"
                        :key="option.pointId"
                        :label="option.pointName"
                        :value="option.pointId"
                      />
                    </el-select>
                  </div>
                </template>
                <LineChart :series="trendSeries" :max="100" unit="%" />
                <div v-if="trendChips.length" class="trend-chips">
                  <span
                    v-for="chip in trendChips"
                    :key="chip.key"
                    class="trend-chip"
                    :class="'tone-' + chip.trendTone"
                    :title="'班级掌握度 ' + chip.masteryLabel"
                  >
                    <span class="trend-chip-name">{{ chip.pointName }}</span>
                    <span class="trend-chip-label">{{ chip.trendLabel }}<template v-if="chip.deltaText"> {{ chip.deltaText }}</template></span>
                  </span>
                </div>
              </el-card>

              <el-card shadow="never" class="chart-card">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">错误类型分布</span>
                    <span class="card-hint">按作答差异统计</span>
                  </div>
                </template>
                <DonutChart :items="errorItems" center-label="错误总数" />
              </el-card>

              <el-card shadow="never" class="chart-card span-2">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">学习投入与效果</span>
                    <span class="card-hint">横轴为总学习时长（分钟），纵轴为平均分；每个点代表一名学生</span>
                  </div>
                </template>
                <div class="study-layout">
                  <div class="study-chart-panel">
                    <StudyEffectChart :students="data.students" :threshold="threshold" />
                  </div>
                  <div class="study-side">
                    <div class="study-stat">
                      <div class="study-stat-label">有效学生</div>
                      <div class="study-stat-value">{{ studyModel.points.length }}<span>人</span></div>
                    </div>
                    <div class="study-stat">
                      <div class="study-stat-label">人均学习时长</div>
                      <div class="study-stat-value small">
                        {{ studyModel.averageMinutes === null ? '—' : formatStudyMinutes(studyModel.averageMinutes * 60) }}
                      </div>
                    </div>
                    <div class="study-stat">
                      <div class="study-stat-label">人均平均分</div>
                      <div class="study-stat-value">
                        {{ formatScore(studyModel.averageScore) }}<span v-if="studyModel.averageScore !== null">分</span>
                      </div>
                    </div>
                    <div class="study-side-note">
                      学习时长 = 作答用时 + 材料学习用时；无学习时长或尚无成绩的学生不显示在图中。
                    </div>
                  </div>
                </div>
              </el-card>

              <el-card shadow="never" class="chart-card span-2">
                <template #header>
                  <div class="card-head">
                    <span class="card-title">学生列表</span>
                    <span class="card-hint">点击学生行可选中，并在“错题推荐”中查看该生推荐</span>
                  </div>
                </template>
                <el-table
                  :data="data.students"
                  empty-text="暂无学生数据"
                  class="clickable-table"
                  :row-class-name="studentRowClass"
                  @row-click="onStudentRowClick"
                >
                  <el-table-column prop="name" label="姓名" width="110" />
                  <el-table-column label="平均分" width="100">
                    <template #default="{ row }">{{ formatScore(row.averageScore) }}</template>
                  </el-table-column>
                  <el-table-column label="完成情况" min-width="110">
                    <template #default="{ row }">{{ completionText(row.completion) }}</template>
                  </el-table-column>
                  <el-table-column label="学习时长" width="130">
                    <template #default="{ row }">
                      <span :title="'作答 ' + formatLearningDuration(row.answerDurationSeconds) + ' · 材料 ' + formatLearningDuration(row.materialDurationSeconds)">
                        {{ formatLearningDuration(row.totalLearningSeconds) }}
                      </span>
                    </template>
                  </el-table-column>
                  <el-table-column label="材料完成" width="100">
                    <template #default="{ row }">{{ formatCount(row.materialsCompleted) }} / {{ formatCount(row.materialsTotal) }}</template>
                  </el-table-column>
                  <el-table-column label="薄弱知识点" min-width="240">
                    <template #default="{ row }">
                      <template v-if="row.weakPointNames && row.weakPointNames.length">
                        <el-tag
                          v-for="name in row.weakPointNames"
                          :key="name"
                          size="small"
                          type="danger"
                          class="tag-gap"
                        >{{ name }}</el-tag>
                      </template>
                      <span v-else class="muted">暂无薄弱知识点</span>
                    </template>
                  </el-table-column>
                </el-table>
              </el-card>
            </div>
          </el-tab-pane>

          <el-tab-pane label="错题推荐" name="recommend">
            <div class="recommend-head">
              <div class="recommend-target">
                <span class="target-label">当前推荐对象</span>
                <el-tag type="primary" size="large">{{ targetLabel }}</el-tag>
                <span class="target-meta">班级：{{ currentClassName || '—' }} · 薄弱阈值：{{ threshold }}%</span>
                <el-button v-if="filters.studentId" link type="primary" @click="resetToClass">查看全班推荐</el-button>
              </div>
              <el-button type="primary" @click="goTargeted">去发布针对性练习</el-button>
            </div>

            <el-card v-if="!data.recommendations.length" shadow="never">
              <el-empty
                :description="filters.studentId ? '该生暂无推荐题目' : '暂无推荐题目'"
                :image-size="76"
              >
                <div class="empty-tip">
                  {{ filters.studentId
                    ? '该生当前没有低于薄弱线的知识点，或题库中暂无可推荐的巩固题目。'
                    : '当前班级没有薄弱知识点，或题库中暂无可推荐题目。可先在“学情分析”中查看整体掌握情况。' }}
                </div>
              </el-empty>
            </el-card>

            <div v-else class="recommend-list">
              <el-card
                v-for="(rec, index) in data.recommendations"
                :key="rec.questionId || index"
                shadow="never"
                class="recommend-card"
              >
                <div class="rec-head">
                  <span class="rec-index">{{ index + 1 }}</span>
                  <div class="rec-tags">
                    <el-tag v-if="rec.type" size="small" type="primary">{{ rec.type }}</el-tag>
                    <el-tag v-if="rec.difficulty" size="small" :type="difficultyTag(rec.difficulty)">
                      难度：{{ rec.difficulty }}
                    </el-tag>
                    <el-tag
                      v-for="name in rec.pointNames"
                      :key="name"
                      size="small"
                      type="warning"
                    >{{ name }}</el-tag>
                  </div>
                  <span v-if="rec.mastery !== null" class="rec-mastery">
                    掌握度 <b>{{ formatPercent(rec.mastery) }}</b>
                  </span>
                </div>
                <div class="rec-stem">{{ rec.stem || '（暂无题干）' }}</div>
                <div v-if="rec.reason" class="rec-reason">
                  <span class="rec-reason-label">推荐理由</span>{{ rec.reason }}
                </div>
              </el-card>
            </div>
          </el-tab-pane>
        </el-tabs>
      </template>
    </template>
  </div>
</template>

<style scoped>
.analytics-panel { min-width: 0; }
.mb { margin-bottom: 14px; }
.header-card :deep(.el-card__body) { padding-bottom: 16px; }
.page-head { display: flex; flex-wrap: wrap; align-items: flex-start; justify-content: space-between; gap: 12px; }
.head-main { min-width: 0; }
.page-title { margin: 0; font-size: 23px; line-height: 1.3; font-weight: 600; }
.slash { color: var(--faint); font-weight: 400; margin: 0 2px; }
.page-sub { margin-top: 5px; color: var(--muted); font-size: 13px; line-height: 1.6; }
.head-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 12px 18px; margin-top: 14px; padding-top: 14px; border-top: 1px solid var(--line); }
.toolbar-item { display: inline-flex; align-items: center; gap: 8px; }
.toolbar-label { color: var(--muted); font-size: 13px; white-space: nowrap; }
.toolbar-hint { color: var(--faint); font-size: 12px; line-height: 1.5; }
.empty-tip { max-width: 460px; color: var(--faint); font-size: 13px; line-height: 1.7; text-align: center; }

.analytics-tabs :deep(.el-tabs__header) { margin-bottom: 14px; }
.analytics-tabs :deep(.el-tabs__nav-wrap::after) { height: 1px; background: var(--line); }
.analytics-tabs :deep(.el-tabs__item) { font-size: 14px; font-weight: 500; color: var(--muted); }
.analytics-tabs :deep(.el-tabs__item.is-active) { color: var(--ink); font-weight: 600; }
.analytics-tabs :deep(.el-tabs__active-bar) { background: var(--ink); }

.chart-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; align-items: stretch; }
.chart-card { min-width: 0; }
.span-2 { grid-column: 1 / -1; }
.card-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; }
.card-title { font-weight: 600; }
.card-hint { color: var(--faint); font-size: 12px; font-weight: 400; }

.study-layout { display: grid; grid-template-columns: minmax(0, 1fr) 220px; gap: 20px; align-items: start; }
.study-chart-panel { min-width: 0; }
.study-side { display: flex; flex-direction: column; gap: 10px; min-width: 0; }
.study-stat { background: #faf8f3; border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 10px 12px; }
.study-stat-label { font-size: 12px; color: var(--muted); line-height: 1.5; }
.study-stat-value { margin-top: 4px; font-family: var(--font-display); font-size: 22px; font-weight: 600; color: var(--ink); line-height: 1.2; font-variant-numeric: tabular-nums; }
.study-stat-value.small { font-size: 18px; }
.study-stat-value span { margin-left: 3px; font-family: var(--font-sans); font-size: 12px; font-weight: 400; color: var(--muted); }
.study-side-note { color: var(--faint); font-size: 12px; line-height: 1.65; }

.trend-chips { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.trend-chip { display: inline-flex; align-items: center; gap: 6px; padding: 3px 10px; border-radius: 999px; font-size: 12px; line-height: 1.6; background: #f0ede6; color: var(--info); }
.trend-chip.tone-success { background: #e9f0ea; color: var(--success); }
.trend-chip.tone-danger { background: #f4e7e5; color: var(--danger); }
.trend-chip.tone-info { background: #f0ede6; color: var(--info); }
.trend-chip-name { font-weight: 600; }
.trend-chip-label { font-variant-numeric: tabular-nums; }

.clickable-table :deep(.el-table__row) { cursor: pointer; }
.clickable-table :deep(.el-table__row.selected-row) { --el-table-tr-bg-color: #f7f1e7; }
.clickable-table :deep(.el-table__row.selected-row td:first-child) { font-weight: 600; color: var(--ink); }
.tag-gap { margin: 2px 6px 2px 0; }
.muted { color: var(--faint); font-size: 12px; }

.recommend-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 14px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-lg); padding: 14px 18px; }
.recommend-target { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; min-width: 0; }
.target-label { color: var(--muted); font-size: 13px; }
.target-meta { color: var(--faint); font-size: 12px; }
.recommend-list { display: flex; flex-direction: column; gap: 12px; }
.recommend-card :deep(.el-card__body) { padding: 16px 20px; }
.rec-head { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.rec-index { width: 24px; height: 24px; border-radius: 50%; background: var(--ink); color: #fffdfa; font-size: 12px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; flex: none; }
.rec-tags { display: flex; flex-wrap: wrap; gap: 6px; }
.rec-mastery { margin-left: auto; color: var(--muted); font-size: 12px; white-space: nowrap; }
.rec-mastery b { color: var(--danger); font-size: 13px; }
.rec-stem { margin-top: 10px; font-size: 14.5px; line-height: 1.75; color: var(--ink); word-break: break-word; }
.rec-reason { margin-top: 10px; padding: 8px 12px; border-left: 3px solid var(--accent); border-radius: 0 8px 8px 0; background: #faf7f1; color: var(--ink-2); font-size: 13px; line-height: 1.7; word-break: break-word; }
.rec-reason-label { font-weight: 600; color: var(--accent); margin-right: 8px; }

@media (max-width: 960px) {
  .chart-grid { grid-template-columns: minmax(0, 1fr); }
  .span-2 { grid-column: auto; }
  .study-layout { grid-template-columns: minmax(0, 1fr); }
  .study-side { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .study-side-note { grid-column: 1 / -1; }
}
</style>
