import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { aiApi, analyticsApi } from '@/api'
import {
  analyticsRoleMode,
  buildAdoptionActionRows,
  buildAdoptionComposition,
  buildAgreementBars,
  buildAiActionBars,
  buildAnnotatorTop,
  buildDecisionMethodItems,
  buildDecisionOutcomeItems,
  buildKnowledgeBars,
  buildQuestionTypeBars,
  buildStructureRatios,
  buildStudyEffectPoints,
  buildTrendChips,
  buildTrendSeries,
  completionText,
  formatDelta,
  formatInteger,
  formatLearningDuration,
  formatPercent,
  formatScore,
  formatStudyMinutes,
  heatColor,
  hintMeta,
  masteryLevel,
  normalizeAgreement,
  normalizeAiAdoption,
  normalizeAiUsage,
  normalizeAnnotationAnalytics,
  normalizeAnnotatorAnalytics,
  normalizeDecisionStats,
  normalizeHeatmap,
  normalizeQualityMetrics,
  normalizeTeachingAnalytics,
  riskInfo,
  trendInfo
} from '@/utils/analytics'
import {
  buildSuggestionContent,
  mapSuggestionsByClientKey
} from '@/utils/aiTracking'
import { canAccessPath, modulePrefixes, navFor } from '@/utils/nav'
import BarChart from '@/components/charts/BarChart.vue'
import LineChart from '@/components/charts/LineChart.vue'
import DonutChart from '@/components/charts/DonutChart.vue'
import HeatmapChart from '@/components/charts/HeatmapChart.vue'
import StackedBar from '@/components/charts/StackedBar.vue'
import StudyEffectChart from '@/components/charts/StudyEffectChart.vue'

describe('分析中心纯函数与数据整理', () => {
  it('API 封装提供三个分析接口与 AI 埋点接口', () => {
    expect(typeof analyticsApi.teaching).toBe('function')
    expect(typeof analyticsApi.annotation).toBe('function')
    expect(typeof analyticsApi.annotationMe).toBe('function')
    expect(typeof aiApi.saveAnnotationBatch).toBe('function')
    expect(typeof aiApi.logAnnotationEvent).toBe('function')
    // 原有 AI 接口保持不变
    expect(typeof aiApi.workspace).toBe('function')
    expect(typeof aiApi.saveWorkspace).toBe('function')
    expect(typeof aiApi.chat).toBe('function')
  })

  it('身份映射到对应分析视图', () => {
    expect(analyticsRoleMode('TEACHER')).toBe('teacher')
    expect(analyticsRoleMode('ARBITER')).toBe('annotation')
    expect(analyticsRoleMode('TASK_MANAGER')).toBe('annotation')
    expect(analyticsRoleMode('ADMIN')).toBe('annotation')
    expect(analyticsRoleMode('ANNOTATOR')).toBe('annotator')
    expect(analyticsRoleMode('STUDENT')).toBe('none')
    expect(analyticsRoleMode('TEACHING_ADMIN')).toBe('none')
    expect(analyticsRoleMode('')).toBe('none')
  })

  it('百分比、分数、趋势与状态文案', () => {
    expect(formatPercent(0)).toBe('0%')
    expect(formatPercent(80)).toBe('80%')
    expect(formatPercent(68.53)).toBe('68.5%')
    expect(formatPercent(null)).toBe('—')
    expect(formatPercent('abc')).toBe('—')
    expect(formatScore(70.04)).toBe('70')
    expect(formatScore(null)).toBe('—')
    expect(formatDelta(3.2)).toBe('+3.2')
    expect(formatDelta(-1.5)).toBe('-1.5')
    expect(formatDelta(0)).toBe('0')
    expect(formatDelta(null)).toBe('')
    expect(trendInfo('up').label).toBe('上升')
    expect(trendInfo('STABLE').label).toBe('稳定')
    expect(trendInfo('down').label).toBe('下降')
    expect(trendInfo('insufficient').label).toBe('数据不足')
    expect(trendInfo('unknown').label).toBe('数据不足')
    expect(normalizeAgreement(0.8)).toBe(80)
    expect(normalizeAgreement(82.4)).toBe(82.4)
    expect(normalizeAgreement(null)).toBeNull()
    expect(masteryLevel(55, 60)).toBe('low')
    expect(masteryLevel(65, 60)).toBe('fair')
    expect(masteryLevel(85, 60)).toBe('good')
    expect(masteryLevel(92, 60)).toBe('high')
    expect(masteryLevel(null, 60)).toBe('none')
    expect(heatColor(null)).not.toBe(heatColor(95))
    expect(riskInfo('HIGH').tag).toBe('danger')
    expect(riskInfo('MEDIUM').tag).toBe('warning')
    expect(riskInfo('LOW').tag).toBe('info')
    expect(hintMeta('warning').tag).toBe('warning')
    expect(completionText(80)).toBe('80%')
    expect(completionText(0.8)).toBe('80%')
    expect(completionText('已完成')).toBe('已完成')
    expect(completionText(null)).toBe('—')
  })

  it('0–1 比例口径统一换算为百分数', () => {
    const ratio = normalizeTeachingAnalytics({
      overview: { completionRate: 0.8 },
      byQuestionType: [{ type: '单选', scoreRate: 0.725 }],
      byKnowledgePoint: [{ pointId: 'kp1', classMastery: 0.55 }],
      heatmap: {
        points: [{ pointId: 'kp1', pointName: '命题要素' }],
        students: [{ studentId: 's1', name: '甲', masteries: [{ pointId: 'kp1', mastery: 0.6 }] }]
      },
      recommendations: [{ questionId: 'q1', mastery: 0.45 }]
    })
    expect(ratio.overview.completionRate).toBe(80)
    expect(ratio.byQuestionType[0].scoreRate).toBe(72.5)
    expect(ratio.byKnowledgePoint[0].classMastery).toBe(55)
    expect(ratio.heatmap.students[0].masteries[0].mastery).toBe(60)
    expect(ratio.recommendations[0].mastery).toBe(45)
    // 大于 1 的数值按百分数原样保留
    const percent = normalizeTeachingAnalytics({
      overview: { completionRate: 83.3 },
      byQuestionType: [{ type: '单选', scoreRate: 68.5 }]
    })
    expect(percent.overview.completionRate).toBe(83.3)
    expect(percent.byQuestionType[0].scoreRate).toBe(68.5)
  })

  it('教学分析接口字段缺失时安全兜底', () => {
    const empty = normalizeTeachingAnalytics(null)
    expect(empty.classId).toBe('')
    expect(empty.overview.studentCount).toBe(0)
    expect(empty.overview.completionRate).toBeNull()
    expect(empty.byKnowledgePoint).toEqual([])
    expect(empty.heatmap).toEqual({ points: [], students: [] })
    expect(empty.threshold).toBe(60)

    const data = normalizeTeachingAnalytics({
      classId: 'c1',
      threshold: 65,
      overview: { studentCount: 3 },
      byKnowledgePoint: [{ pointId: 'kp1', pointName: '命题要素', classMastery: 55, trend: 'DOWN', trendDelta: -4 }],
      students: [{ studentId: 's1', name: '甲', weakPointIds: ['kp1'], averageScore: 58, completion: 80 }],
      recommendations: [{ questionId: 'q1', stem: '题干', pointIds: ['kp1'], mastery: 55 }],
      errorDistribution: [{ label: '类型', count: 2 }]
    })
    expect(data.overview.studentCount).toBe(3)
    expect(data.overview.exerciseCount).toBe(0)
    expect(data.overview.completionRate).toBeNull()
    expect(data.byKnowledgePoint[0].trend).toBe('down')
    expect(data.students[0].weakPointNames).toEqual(['命题要素'])
    expect(data.recommendations[0].reason).toBe('')
    expect(data.errorDistribution[0]).toEqual({ label: '类型', count: 2 })
  })

  it('题型柱状图与知识点掌握度整理', () => {
    const questionBars = buildQuestionTypeBars([
      { type: '单选', answerCount: 12, averageScore: 72, scoreRate: 70.5 },
      { type: '切割', label: '切割题', answerCount: 5, averageScore: 60, scoreRate: 62 }
    ])
    expect(questionBars[0].label).toBe('单选题')
    expect(questionBars[0].display).toBe('70.5%')
    expect(questionBars[0].extra).toContain('平均分 72')
    expect(questionBars[0].extra).toContain('作答 12 次')

    const byPoint = [
      { pointId: 'kp1', pointName: '命题要素', classMastery: 72, attemptCount: 12, weakStudentCount: 1, trend: 'up', trendDelta: 6.2 },
      { pointId: 'kp2', pointName: '支持关系', classMastery: 48, attemptCount: 10, weakStudentCount: 3, trend: 'down', trendDelta: -5.1 },
      { pointId: 'kp3', pointName: '论证图示', classMastery: 91, attemptCount: 8, weakStudentCount: 0, trend: 'stable', trendDelta: 0.4 },
      { pointId: 'kp4', pointName: '新知识点', classMastery: 55, attemptCount: 2, weakStudentCount: 2, trend: 'insufficient', trendDelta: 0 }
    ]
    const bars = buildKnowledgeBars(byPoint, 60)
    expect(bars.map((bar) => bar.label)).toEqual(['支持关系', '新知识点', '命题要素', '论证图示'])
    expect(bars[0].color).toBe('var(--danger)')
    expect(bars[2].color).toBe('var(--warning)')
    expect(bars[3].color).toBe('var(--success)')
    expect(bars[0].extra).toContain('趋势：下降')
    expect(bars[3].extra).toContain('趋势：稳定')
    expect(bars[1].extra).toContain('数据不足')

    const chips = buildTrendChips(byPoint, 60)
    expect(chips.map((chip) => chip.trendLabel)).toEqual(['上升', '下降', '稳定', '数据不足'])
    expect(chips[0].deltaText).toBe('+6.2')
    expect(chips[1].deltaText).toBe('-5.1')
    expect(chips[3].deltaText).toBe('')
  })

  it('趋势折线数据按知识点筛选并忽略无效系列', () => {
    const trends = [
      { pointId: 'kp1', pointName: '命题要素', series: [{ label: '第一次', mastery: 60 }, { label: '第二次', mastery: 66 }] },
      { pointId: 'kp2', pointName: '支持关系', series: [{ label: '第一次', mastery: null }] }
    ]
    const all = buildTrendSeries(trends)
    expect(all).toHaveLength(1)
    expect(all[0].name).toBe('命题要素')
    expect(all[0].points).toEqual([{ label: '第一次', value: 60 }, { label: '第二次', value: 66 }])
    expect(buildTrendSeries(trends, 'kp2')).toEqual([])
    expect(buildTrendSeries(trends, 'kp1')).toHaveLength(1)
  })

  it('热力图标准化按知识点顺序对齐并补空', () => {
    const heatmap = normalizeHeatmap({
      points: [{ pointId: 'kp1', pointName: '命题要素' }, { pointId: 'kp2', pointName: '支持关系' }],
      students: [{
        studentId: 's1',
        name: '甲',
        masteries: [{ pointId: 'kp2', mastery: 75, attemptCount: 2 }]
      }]
    })
    expect(heatmap.students[0].masteries).toEqual([
      { pointId: 'kp1', mastery: null, attemptCount: 0 },
      { pointId: 'kp2', mastery: 75, attemptCount: 2 }
    ])
    const derived = normalizeHeatmap({
      students: [{ studentId: 's2', name: '乙', masteries: [{ pointId: 'kp9', pointName: '自定义', mastery: 80, attemptCount: 1 }] }]
    })
    expect(derived.points).toEqual([{ pointId: 'kp9', pointName: '自定义' }])
  })

  it('标注质量分析标准化：一致度、分布与缺失字段', () => {
    const empty = normalizeAnnotationAnalytics(undefined)
    expect(empty.overview.taskCount).toBe(0)
    expect(empty.aiUsage.available).toBe(false)
    expect(empty.aiUsage.byAction).toEqual([])
    expect(empty.agreement.byStage).toEqual([])
    expect(empty.reviewPriorities).toEqual([])
    expect(empty.annotators).toEqual([])

    const data = normalizeAnnotationAnalytics({
      overview: { taskCount: 2, conflictCount: 5, resolvedConflictCount: 3 },
      aiUsage: { byAction: [{ action: 'CUT_SUGGEST', count: 4, annotatorCount: 2 }] },
      agreement: {
        byStage: [
          { stage: 'ELEMENT', agreement: 0.9, conflictCount: 1 },
          { stage: 'DIAGRAM', label: '图示构建', agreement: 80, conflictCount: 2 }
        ]
      },
      conflictTypes: [{ type: 'ELEMENT_TYPE', count: 3 }],
      relationTypes: [{ type: 'S', count: 9 }],
      graphMetrics: {
        avgNodes: 7.5,
        density: 0.42,
        supportRatio: 0.5,
        attackRatio: 0.1,
        combinationRatio: 0.2,
        otherRatio: 0.2
      },
      reviewPriorities: [{
        taskId: 'T1',
        taskName: '任务一',
        riskLevel: 'high',
        pendingConflicts: 2,
        averageAgreement: 0.78,
        reasons: ['待处理冲突']
      }],
      annotators: [{ annotatorId: 'u3', name: '刘标注', submissionCount: 3, averageAgreement: 85 }]
    })
    expect(data.overview.taskCount).toBe(2)
    expect(data.overview.documentCount).toBe(0)
    expect(data.aiUsage.available).toBe(true)
    expect(data.aiUsage.totalActions).toBe(4)
    expect(data.aiUsage.byAction[0].label).toBe('切分建议')
    expect(data.agreement.averageAgreement).toBe(85)
    expect(data.agreement.byStage[0].label).toBe('要素标注')
    expect(data.agreement.byStage[1].label).toBe('图示构建')
    expect(data.conflictTypes[0].label).toBe('ELEMENT_TYPE')
    expect(data.relationTypes[0].label).toBe('支持关系')
    expect(data.reviewPriorities[0].riskLevel).toBe('HIGH')
    expect(data.reviewPriorities[0].averageAgreement).toBe(78)
    expect(data.annotators[0].averageAgreement).toBe(85)

    const agreementBars = buildAgreementBars(data.agreement)
    expect(agreementBars.map((bar) => bar.label)).toEqual(['要素标注', '图示构建'])
    expect(agreementBars[0].display).toBe('90%')
    expect(agreementBars[0].extra).toContain('冲突 1 处')

    const aiBars = buildAiActionBars({ byAction: [{ action: 'CUT_SUGGEST', count: 6, annotatorCount: 2 }] })
    expect(aiBars[0]).toMatchObject({ label: '切分建议', value: 6, display: '6 次', extra: '2 人使用' })

    const top = buildAnnotatorTop([
      { name: '甲', count: 5 },
      { name: '乙', count: 10 },
      { name: '丙', count: 5 }
    ], 2)
    expect(top.map((item) => item.name)).toEqual(['乙', '甲'])
    expect(top[0].share).toBe(100)
    expect(top[1].share).toBe(50)

    const ratios = buildStructureRatios({ supportRatio: 0.5, attackRatio: 0.1, combinationRatio: 0.2, otherRatio: 0.2 })
    expect(ratios.map((item) => item.label)).toEqual(['支持关系', '反对关系', '组合关系', '其他关系'])
    expect(buildStructureRatios(null)).toEqual([])
  })

  it('标注员个人反馈标准化', () => {
    const empty = normalizeAnnotatorAnalytics(null)
    expect(empty.overview.taskCount).toBe(0)
    expect(empty.feedbackHints).toEqual([])
    expect(empty.recentSubmissions).toEqual([])

    const data = normalizeAnnotatorAnalytics({
      name: '刘标注',
      overview: { taskCount: 2, diagramCount: 3 },
      aiByAction: [{ action: 'CUT_SUGGEST', count: 3 }],
      relationTypes: [{ type: 'S', count: 4 }],
      feedbackHints: [{ title: '提示', description: '说明', level: 'WARNING' }],
      recentSubmissions: [{ taskId: 'T1', documentId: 'D1', relationCount: 5 }]
    })
    expect(data.name).toBe('刘标注')
    expect(data.overview.taskCount).toBe(2)
    expect(data.overview.diagramCount).toBe(3)
    expect(data.overview.submissionCount).toBe(0)
    expect(data.feedbackHints[0].level).toBe('warning')
    expect(data.aiByAction[0].label).toBe('切分建议')
    expect(data.relationTypes[0].label).toBe('支持关系')
    expect(data.recentSubmissions[0].relationCount).toBe(5)
    expect(data.aiUsage.adoption.available).toBe(false)
    expect(data.aiUsage.byModel).toEqual([])
  })

  it('学习投入字段保留、时长与散点数据整理', () => {
    const defaults = normalizeTeachingAnalytics({
      students: [{ studentId: 's1', name: '甲', averageScore: 70 }]
    })
    expect(defaults.students[0]).toMatchObject({
      answerDurationSeconds: 0,
      materialDurationSeconds: 0,
      totalLearningSeconds: 0,
      materialsCompleted: 0,
      materialsTotal: 0
    })
    const data = normalizeTeachingAnalytics({
      students: [
        { studentId: 's1', name: '甲', averageScore: 58, totalLearningSeconds: 600, materialsCompleted: 2, materialsTotal: 3 },
        { studentId: 's2', name: '乙', averageScore: 88, answerDurationSeconds: 300, materialDurationSeconds: 300, materialsCompleted: 3, materialsTotal: 3 },
        { studentId: 's3', name: '丙', averageScore: 78, totalLearningSeconds: 0 },
        { studentId: 's4', name: '丁', averageScore: null, totalLearningSeconds: 1200 }
      ]
    })
    expect(data.students[1].totalLearningSeconds).toBe(600)
    expect(data.students[1].materialsCompleted).toBe(3)
    expect(data.students[1].materialsTotal).toBe(3)

    // 无时长或无成绩的学生不进入散点；乙由作答+材料时长求和得到 10 分钟
    const model = buildStudyEffectPoints(data.students, 60)
    expect(model.points.map((point) => point.name)).toEqual(['甲', '乙'])
    expect(model.points[0]).toMatchObject({ minutes: 10, score: 58, level: 'low', color: 'var(--danger)' })
    expect(model.points[1]).toMatchObject({ minutes: 10, score: 88, level: 'good', color: 'var(--success)' })
    expect(model.points[1].materialsCompleted).toBe(3)
    expect(model.averageMinutes).toBe(10)
    expect(model.averageScore).toBe(73)
    expect(buildStudyEffectPoints([{ studentId: 's', name: '无时长', averageScore: 90, totalLearningSeconds: 0 }]).points).toEqual([])
    expect(buildStudyEffectPoints(null).points).toEqual([])

    expect(formatLearningDuration(45)).toBe('45 秒')
    expect(formatLearningDuration(125)).toBe('2 分 5 秒')
    expect(formatLearningDuration(3600)).toBe('1 小时')
    expect(formatLearningDuration(3900)).toBe('1 小时 5 分钟')
    expect(formatLearningDuration(null)).toBe('—')
    expect(formatStudyMinutes(600)).toBe('10 分钟')
    expect(formatStudyMinutes(5400)).toBe('1.5 小时')
    expect(formatStudyMinutes(null)).toBe('—')
  })

  it('AI 建议采纳口径标准化：缺失/无事件/草稿/有效批次', () => {
    const none = normalizeAiAdoption(null)
    expect(none).toMatchObject({
      available: false,
      source: 'NONE',
      generatedCount: 0,
      activeCount: 0,
      adoptedCount: 0,
      modifiedCount: 0,
      discardedCount: 0,
      strictAdoptionRate: null,
      modifiedAdoptionRate: null,
      utilizationRate: null,
      discardRate: null,
      modificationRatio: null,
      byAction: []
    })
    // 显式不可用时不伪造 0% 采纳率
    const unavailable = normalizeAiAdoption({
      available: false,
      source: 'NONE',
      generatedCount: 12,
      activeCount: 9,
      adoptedCount: 4,
      utilizationRate: 44.4,
      byAction: [{ action: 'CUTTING_ANNOTATE', activeCount: 3, adoptedCount: 1 }]
    })
    expect(unavailable.available).toBe(false)
    expect(unavailable.activeCount).toBe(0)
    expect(unavailable.adoptedCount).toBe(0)
    expect(unavailable.utilizationRate).toBeNull()
    expect(unavailable.byAction).toEqual([])

    const draft = normalizeAiAdoption({
      available: true,
      source: 'EVENT',
      generatedBatches: 2,
      generatedCount: 8,
      draftCount: 8,
      activeCount: 0,
      adoptedCount: 0,
      strictAdoptionRate: 0,
      utilizationRate: 0
    })
    expect(draft.available).toBe(true)
    expect(draft.activeCount).toBe(0)
    expect(draft.generatedCount).toBe(8)
    expect(draft.draftCount).toBe(8)
    expect(draft.strictAdoptionRate).toBeNull()
    expect(draft.utilizationRate).toBeNull()
    expect(buildAdoptionComposition(draft)).toEqual([])
    expect(buildAdoptionActionRows(draft)).toEqual([])

    const active = normalizeAiAdoption({
      available: true,
      source: 'event',
      generatedBatches: 3,
      generatedCount: 20,
      draftCount: 2,
      activeCount: 9,
      adoptedCount: 4,
      modifiedCount: 2,
      discardedCount: 3,
      coincidentalMatchCount: 1,
      strictAdoptionRate: 0.444,
      modifiedAdoptionRate: 0.222,
      utilizationRate: 0.667,
      discardRate: 0.333,
      modificationRatio: 0.333,
      byAction: [
        {
          action: 'CUTTING_ANNOTATE',
          activeCount: 4,
          appliedCount: 3,
          adoptedCount: 2,
          modifiedCount: 1,
          discardedCount: 1,
          generatedCount: 7,
          strictAdoptionRate: 50,
          modifiedAdoptionRate: 25,
          utilizationRate: 75,
          discardRate: 25
        },
        { action: 'UNKNOWN_ACTION', activeCount: 0, adoptedCount: 0, strictAdoptionRate: 0, utilizationRate: 0 }
      ]
    })
    expect(active.available).toBe(true)
    expect(active.source).toBe('EVENT')
    expect(active.strictAdoptionRate).toBe(44.4)
    expect(active.modifiedAdoptionRate).toBe(22.2)
    expect(active.utilizationRate).toBe(66.7)
    expect(active.discardRate).toBe(33.3)
    expect(active.modificationRatio).toBe(33.3)
    expect(active.appliedCount).toBe(6)
    expect(active.byAction[0]).toMatchObject({
      label: '切分 AI 标注',
      activeCount: 4,
      generatedCount: 7,
      utilizationRate: 75
    })
    // activeCount=0 的环节不显示 0% 而是 null
    expect(active.byAction[1].strictAdoptionRate).toBeNull()
    expect(active.byAction[1].utilizationRate).toBeNull()
    expect(active.byAction[1].label).toBeTruthy()

    // 分母为 0 时修改比例为 null，不显示 0%
    const noApplied = normalizeAiAdoption({
      available: true,
      activeCount: 3,
      adoptedCount: 0,
      modifiedCount: 0,
      discardedCount: 3,
      strictAdoptionRate: 0,
      utilizationRate: 0,
      modificationRatio: 0
    })
    expect(noApplied.strictAdoptionRate).toBe(0)
    expect(noApplied.utilizationRate).toBe(0)
    expect(noApplied.modificationRatio).toBeNull()

    const composition = buildAdoptionComposition(active)
    expect(composition.map((item) => [item.label, item.value])).toEqual([
      ['严格采纳', 4],
      ['修改后采纳', 2],
      ['未采纳', 3]
    ])
    const rows = buildAdoptionActionRows(active)
    expect(rows).toHaveLength(2)
    expect(rows[0].label).toBe('切分 AI 标注')
    expect(rows[0].segments.reduce((sum, seg) => sum + seg.value, 0)).toBe(4)
    expect(rows[0].segments.reduce((sum, seg) => sum + seg.share, 0)).toBeCloseTo(100, 5)
    expect(rows[0].metaText).toContain('有效 4 条')
  })

  it('AI 使用、裁定统计与流程质量标准化', () => {
    const usage = normalizeAiUsage({
      available: true,
      totalActions: 12,
      workspaceDraftCount: 2,
      byAction: [{ action: 'CUTTING_ANNOTATE', count: 5, annotatorCount: 2 }],
      byModel: [
        { model: 'gpt-4o-mini', providerId: 'p1', count: 8, promptTokens: 800, completionTokens: 200 },
        { name: 'deepseek-chat', count: 4, promptTokens: 400, completionTokens: 100, totalTokens: 510 }
      ],
      adoption: { available: true, activeCount: 3, adoptedCount: 2, discardedCount: 1, utilizationRate: 66.7 }
    })
    expect(usage.workspaceDraftCount).toBe(2)
    expect(usage.byAction[0].label).toBe('切分 AI 标注')
    expect(usage.byModel[0]).toMatchObject({ totalTokens: 1000, promptTokens: 800, completionTokens: 200 })
    expect(usage.byModel[1]).toMatchObject({ model: 'deepseek-chat', totalTokens: 510 })
    expect(usage.adoption.activeCount).toBe(3)
    expect(usage.adoption.appliedCount).toBe(2)
    expect(normalizeAiUsage(null).adoption.available).toBe(false)

    const decision = normalizeDecisionStats({
      decidedCount: 5,
      methodDistribution: [{ label: '采用标注员意见', count: 3 }, { name: '综合裁定', count: 2 }],
      outcomeDistribution: [{ label: '维持一致结论', count: 4 }, { count: 1 }]
    })
    expect(decision.decidedCount).toBe(5)
    expect(decision.methodDistribution).toEqual([
      { label: '采用标注员意见', count: 3 },
      { label: '综合裁定', count: 2 }
    ])
    expect(decision.outcomeDistribution[1]).toEqual({ label: '类型 2', count: 1 })
    expect(buildDecisionMethodItems(decision.methodDistribution)[0]).toMatchObject({ label: '采用标注员意见', value: 3 })
    expect(buildDecisionOutcomeItems(decision.outcomeDistribution)).toHaveLength(2)
    expect(normalizeDecisionStats(null)).toEqual({ decidedCount: 0, methodDistribution: [], outcomeDistribution: [] })

    const quality = normalizeQualityMetrics({
      diagramReviewCount: 4,
      diagramReturnedCount: 1,
      expertQuestionCount: 2,
      pendingExpertQuestionCount: 1,
      finalVersionCount: 9,
      diagramCount: 11
    })
    expect(quality).toEqual({
      diagramReviewCount: 4,
      diagramReturnedCount: 1,
      expertQuestionCount: 2,
      pendingExpertQuestionCount: 1,
      finalVersionCount: 9,
      diagramCount: 11
    })
    expect(normalizeQualityMetrics(undefined).diagramReviewCount).toBe(0)

    // 标注分析标准化保留新字段；缺失时安全兜底
    const annotation = normalizeAnnotationAnalytics({
      overview: { taskCount: 1 },
      aiUsage: { available: true, totalActions: 3, workspaceDraftCount: 1, byModel: [{ model: 'm', count: 3, totalTokens: 300 }] },
      decisionStats: { decidedCount: 2, methodDistribution: [{ label: '方法', count: 2 }], outcomeDistribution: [] },
      qualityMetrics: { diagramReviewCount: 1 }
    })
    expect(annotation.aiUsage.workspaceDraftCount).toBe(1)
    expect(annotation.aiUsage.byModel[0].totalTokens).toBe(300)
    expect(annotation.decisionStats.decidedCount).toBe(2)
    expect(annotation.qualityMetrics.diagramReviewCount).toBe(1)
    expect(annotation.qualityMetrics.diagramCount).toBe(0)
    expect(normalizeAnnotationAnalytics(null).decisionStats.methodDistribution).toEqual([])
    expect(normalizeAnnotationAnalytics(null).qualityMetrics.finalVersionCount).toBe(0)

    // 标注员个人：aiUsage 可回退 aiByAction
    const me = normalizeAnnotatorAnalytics({
      aiUsage: {
        available: true,
        totalActions: 4,
        byAction: [{ action: 'CUTTING_ANNOTATE', count: 4 }],
        adoption: { available: true, activeCount: 2, adoptedCount: 1, discardedCount: 1, utilizationRate: 50 }
      }
    })
    expect(me.aiByAction[0]).toMatchObject({ action: 'CUTTING_ANNOTATE', label: '切分 AI 标注', count: 4 })
    expect(me.aiUsage.adoption.utilizationRate).toBe(50)
    expect(me.aiUsage.byModel).toEqual([])

    expect(formatInteger(12345)).toBe('12,345')
    expect(formatInteger(0)).toBe('0')
    expect(formatInteger(null)).toBe('0')
  })

  it('AI 建议埋点内容构造与 clientKey 映射', () => {
    expect(buildSuggestionContent('CUTTING_ANNOTATE', { start: 10, end: 25, text: '片段', cutReason: '理由', extra: '忽略' }))
      .toEqual({ start: 10, end: 25, text: '片段', cutReason: '理由' })
    expect(buildSuggestionContent('STRUCTURED_ANNOTATE', { segmentId: 'P2', type: 'SM', subtype: 'SM-C', reason: '理由' }, { segment: { start: 30, end: 42 } }))
      .toEqual({ segmentId: 'P2', type: 'SM', subtype: 'SM-C', reason: '理由', anchorStart: 30, anchorEnd: 42 })
    // 锚点取不到时省略
    expect(buildSuggestionContent('ELEMENT_ANNOTATE', { segmentId: 'P9', type: 'SF', reason: '理由' }, { segment: null }))
      .toEqual({ segmentId: 'P9', type: 'SF', subtype: '', reason: '理由' })
    expect(buildSuggestionContent('RELATION_ANNOTATE', { type: 's', members: ['P2', 'P1'], formal: 'S(P2, P1)' }))
      .toEqual({ type: 'S', members: ['P2', 'P1'] })
    expect(buildSuggestionContent('RELATION_ANNOTATE', { formal: 'a(P3, P1)', reason: '反对' }))
      .toEqual({ type: 'A', members: ['P3', 'P1'], reason: '反对' })

    const map = mapSuggestionsByClientKey([
      { suggestionId: 's1', clientKey: 'k1', ordinal: 0 },
      null,
      { suggestionId: 's2', clientKey: '', ordinal: 1 },
      { suggestionId: 's3', clientKey: 'k3', ordinal: 2 }
    ])
    expect(map.size).toBe(2)
    expect(map.get('k1').suggestionId).toBe('s1')
    expect(map.get('k3').suggestionId).toBe('s3')
  })
})

describe('分析中心图表组件（纯 SVG/CSS）', () => {
  it('BarChart 空态与横向/纵向渲染', () => {
    const empty = mount(BarChart, { props: { items: [] } })
    expect(empty.text()).toContain('暂无数据')

    const horizontal = mount(BarChart, {
      props: {
        items: [{ label: '支持关系', value: 80, display: '80%', extra: '作答 3 次' }],
        max: 100,
        legend: [{ label: '薄弱', color: 'var(--danger)' }]
      }
    })
    expect(horizontal.text()).toContain('支持关系')
    expect(horizontal.text()).toContain('80%')
    expect(horizontal.text()).toContain('作答 3 次')
    expect(horizontal.text()).toContain('薄弱')
    expect(horizontal.html()).toContain('width: 80%')

    const vertical = mount(BarChart, {
      props: {
        items: [{ label: '单选题', value: 60, display: '60%' }],
        orientation: 'vertical',
        max: 100
      }
    })
    expect(vertical.find('.bars-vertical').exists()).toBe(true)
    expect(vertical.text()).toContain('单选题')
  })

  it('LineChart 空态、多系列、空值断点与单点显示', () => {
    const empty = mount(LineChart, { props: { series: [] } })
    expect(empty.text()).toContain('暂无数据')

    const chart = mount(LineChart, {
      props: {
        series: [
          {
            name: '命题要素',
            points: [
              { label: '第一次', value: 60 },
              { label: '第二次', value: null },
              { label: '第三次', value: 70 }
            ]
          },
          { name: '支持关系', points: [{ label: '第三次', value: 55 }] }
        ]
      }
    })
    const svg = chart.find('svg')
    expect(svg.exists()).toBe(true)
    expect(svg.attributes('viewBox')).toBe('0 0 640 260')
    expect(chart.findAll('circle')).toHaveLength(3)
    expect(chart.find('path').exists()).toBe(true)
    expect(chart.text()).toContain('命题要素')
    expect(chart.text()).toContain('支持关系')
  })

  it('DonutChart 空态、环形扇区与占比图例', () => {
    const empty = mount(DonutChart, { props: { items: [{ label: '零值', value: 0 }] } })
    expect(empty.text()).toContain('暂无数据')

    const donut = mount(DonutChart, {
      props: {
        items: [
          { label: '支持关系', value: 3 },
          { label: '反对关系', value: 1 }
        ],
        centerLabel: '关系总数'
      }
    })
    // 1 个底环 + 2 个数据扇区
    expect(donut.findAll('circle')).toHaveLength(3)
    expect(donut.text()).toContain('支持关系')
    expect(donut.text()).toContain('75%')
    expect(donut.text()).toContain('25%')
    expect(donut.find('.donut-value').text()).toBe('4')
    expect(donut.find('svg').attributes('viewBox')).toBe('0 0 120 120')
  })

  it('HeatmapChart 空态、色阶单元格、选中态与点击事件', async () => {
    const empty = mount(HeatmapChart, { props: {} })
    expect(empty.text()).toContain('暂无数据')

    const wrapper = mount(HeatmapChart, {
      props: {
        points: [
          { pointId: 'kp1', pointName: '命题要素' },
          { pointId: 'kp2', pointName: '支持关系' }
        ],
        students: [{
          studentId: 'u5',
          name: '张三',
          masteries: [
            { pointId: 'kp1', mastery: 55, attemptCount: 2 },
            { pointId: 'kp2', mastery: 88, attemptCount: 3 }
          ]
        }],
        selectedStudentId: 'u5',
        threshold: 60
      }
    })
    expect(wrapper.text()).toContain('张三')
    expect(wrapper.text()).toContain('命题要素')
    expect(wrapper.findAll('.hm-value')).toHaveLength(2)
    expect(wrapper.find('.hm-name').classes()).toContain('selected')
    expect(wrapper.findAll('.hm-value')[0].classes()).toContain('selected')
    expect(wrapper.findAll('.hm-value')[0].attributes('title')).toContain('作答 2 次')
    expect(wrapper.findAll('.hm-value')[0].attributes('title')).toContain('55%')
    await wrapper.find('.hm-name').trigger('click')
    expect(wrapper.emitted('select-student')[0]).toEqual(['u5'])
  })

  it('StackedBar 空态与占比分段', () => {
    const empty = mount(StackedBar, { props: { items: [] } })
    expect(empty.text()).toContain('暂无数据')

    const bar = mount(StackedBar, {
      props: {
        items: [
          { label: '支持关系', value: 0.5 },
          { label: '反对关系', value: 0.25 },
          { label: '组合关系', value: 0.25 }
        ]
      }
    })
    expect(bar.findAll('.stacked-seg')).toHaveLength(3)
    expect(bar.text()).toContain('50%')
    expect(bar.html()).toContain('width: 50%')
    expect(bar.findAll('.stacked-seg')[0].attributes('style')).toContain('width: 50%')
  })

  it('StudyEffectChart 空态与学习投入散点', () => {
    const empty = mount(StudyEffectChart, {
      props: {
        students: [{ studentId: 's1', name: '甲', averageScore: 80, totalLearningSeconds: 0 }]
      }
    })
    expect(empty.text()).toContain('暂无学习投入数据')
    expect(empty.find('svg').exists()).toBe(false)

    const chart = mount(StudyEffectChart, {
      props: {
        students: [
          { studentId: 's1', name: '甲', averageScore: 58, totalLearningSeconds: 600, materialsCompleted: 2, materialsTotal: 3 },
          { studentId: 's2', name: '乙', averageScore: 88, totalLearningSeconds: 1800, materialsCompleted: 3, materialsTotal: 3 }
        ],
        threshold: 60
      }
    })
    expect(chart.find('svg').attributes('viewBox')).toBe('0 0 640 300')
    expect(chart.findAll('.study-point')).toHaveLength(2)
    expect(chart.text()).toContain('甲')
    expect(chart.text()).toContain('乙')
    expect(chart.text()).toContain('学习投入（分钟）')
    expect(chart.text()).toContain('平均分')
    expect(chart.find('.study-point title').text()).toContain('学习投入')
    expect(chart.html()).toContain('低于 60 分')
  })
})

describe('分析中心 Mock 接口', () => {
  const TEACHER = { accountId: 'u2', identity: 'TEACHER', name: '赵老师' }
  const ARBITER = { accountId: 'u6', identity: 'ARBITER', name: '王仲裁' }
  const MANAGER = { accountId: 'u8', identity: 'TASK_MANAGER', name: '钱任务' }
  const ADMIN = { accountId: 'u1', identity: 'ADMIN', name: '李管理' }
  const ANNOTATOR = { accountId: 'u3', identity: 'ANNOTATOR', name: '刘标注' }

  let db
  let handlers

  async function loadMock() {
    vi.resetModules()
    const dbModule = await import('@/mock/db')
    const handlerModule = await import('@/mock/handlers')
    db = dbModule.getDb()
    handlers = handlerModule
  }

  function call(method, url, { params = {}, body = {}, session } = {}) {
    db.session = { ...session, credential: 't' }
    const handler = handlers.matchRoute(method, url)
    if (!handler) throw new Error('route not found: ' + method + ' ' + url)
    return handler({ db, headers: { Authorization: 't' }, body, params, query: params })
  }

  beforeEach(async () => {
    await loadMock()
  })

  it('教师学情分析返回完整结构，并按班级/学生筛选', () => {
    const res = call('get', '/analytics/teaching', { params: { classId: 'c1' }, session: TEACHER })
    expect(res.success).toBe(true)
    const data = res.data
    expect(data.classId).toBe('c1')
    expect(data.className).toBe('法学2501班')
    expect(data.overview.studentCount).toBe(4)
    expect(data.overview.exerciseCount).toBeGreaterThanOrEqual(3)
    expect(data.overview.submittedCount).toBeGreaterThan(0)
    expect(data.overview.weakPointCount).toBeGreaterThan(0)
    expect(data.overview.weakStudentCount).toBeGreaterThan(0)
    expect(data.byQuestionType.length).toBeGreaterThanOrEqual(3)
    expect(data.byKnowledgePoint.length).toBeGreaterThanOrEqual(3)
    expect(data.heatmap.students).toHaveLength(4)
    expect(data.heatmap.points.length).toBe(data.byKnowledgePoint.length)
    expect(data.trends.length).toBe(data.byKnowledgePoint.length)
    expect(data.students).toHaveLength(4)
    expect(data.recommendations.length).toBeGreaterThan(0)
    expect(data.errorDistribution.length).toBeGreaterThan(0)

    const trendKeys = data.byKnowledgePoint.map((point) => point.trend)
    for (const key of ['up', 'stable', 'down', 'insufficient']) {
      expect(trendKeys).toContain(key)
    }
    for (const point of data.byKnowledgePoint) {
      expect(point.classMastery).toBeGreaterThanOrEqual(0)
      expect(point.classMastery).toBeLessThanOrEqual(100)
    }
    for (const row of data.heatmap.students) {
      expect(row.masteries).toHaveLength(data.heatmap.points.length)
    }
    for (const student of data.students) {
      expect(student.totalLearningSeconds).toBeGreaterThan(0)
      expect(student.totalLearningSeconds).toBe(student.answerDurationSeconds + student.materialDurationSeconds)
      expect(student.materialsTotal).toBeGreaterThan(0)
      expect(student.materialsCompleted).toBeGreaterThan(0)
      expect(student.materialsCompleted).toBeLessThanOrEqual(student.materialsTotal)
    }
    expect(buildStudyEffectPoints(data.students, data.threshold).points).toHaveLength(4)
    for (const rec of data.recommendations) {
      expect(rec.questionId).toBeTruthy()
      expect(rec.stem).toBeTruthy()
      expect(rec.reason).toContain('本班')
      expect(Array.isArray(rec.pointNames)).toBe(true)
    }

    // 多个班级
    const c2 = call('get', '/analytics/teaching', { params: { classId: 'c2' }, session: TEACHER }).data
    expect(c2.classId).toBe('c2')
    expect(c2.className).toBe('法学2502班')
    expect(c2.students).toHaveLength(4)
    expect(c2.heatmap.students[0].studentId).not.toBe(data.heatmap.students[0].studentId)

    // 选中学生：推荐按该生薄弱知识点生成
    const weakStudent = data.students.find((student) => student.weakPointIds.length > 0)
    expect(weakStudent).toBeTruthy()
    const scoped = call('get', '/analytics/teaching', {
      params: { classId: 'c1', studentId: weakStudent.studentId },
      session: TEACHER
    }).data
    expect(scoped.selectedStudentId).toBe(weakStudent.studentId)
    expect(scoped.recommendations.length).toBeGreaterThan(0)
    expect(scoped.recommendations.every((rec) => rec.reason.includes('该生'))).toBe(true)
    const weakIds = new Set(weakStudent.weakPointIds)
    expect(scoped.recommendations.every((rec) => rec.pointIds.some((id) => weakIds.has(id)))).toBe(true)

    // 同一范围结果稳定
    const again = call('get', '/analytics/teaching', { params: { classId: 'c1' }, session: TEACHER }).data
    expect(again.byKnowledgePoint).toEqual(data.byKnowledgePoint)
    expect(again.overview).toEqual(data.overview)
  })

  it('教师学情分析按角色限制访问', () => {
    expect(call('get', '/analytics/teaching', { session: TEACHER }).success).toBe(true)
    const deniedStudent = call('get', '/analytics/teaching', {
      session: { accountId: 'u5', identity: 'STUDENT', name: '张三' }
    })
    expect(deniedStudent.success).toBe(false)
    expect(deniedStudent.message).toContain('无权')
    expect(call('get', '/analytics/teaching', { session: ANNOTATOR }).success).toBe(false)
  })

  it('标注质量分析三阶段一致度、AI 使用、结构指标与复核优先级', () => {
    for (const session of [ARBITER, MANAGER, ADMIN]) {
      const res = call('get', '/analytics/annotation', { session })
      expect(res.success).toBe(true)
      const data = res.data
      expect(data.generatedAt).toBeTruthy()
      expect(data.overview.taskCount).toBeGreaterThan(0)
      expect(data.overview.annotatorCount).toBeGreaterThanOrEqual(3)
      expect(data.overview.submissionCount).toBeGreaterThan(0)
      expect(data.overview.aiActionCount).toBe(data.aiUsage.totalActions)
      expect(data.overview.reviewPriorityCount).toBeGreaterThan(0)

      expect(data.aiUsage.available).toBe(true)
      expect(data.aiUsage.byAction.length).toBeGreaterThan(0)
      expect(data.aiUsage.byAnnotator.length).toBeGreaterThan(0)
      expect(data.aiUsage.byAction.reduce((sum, item) => sum + item.count, 0)).toBe(data.aiUsage.totalActions)
      expect(data.aiUsage.byAnnotator.reduce((sum, item) => sum + item.count, 0)).toBe(data.aiUsage.totalActions)

      expect(data.agreement.byStage.map((stage) => stage.stage)).toEqual(['ELEMENT', 'RELATION', 'DIAGRAM'])
      expect(data.agreement.byStage.reduce((sum, stage) => sum + stage.conflictCount, 0)).toBe(data.overview.conflictCount)
      expect(data.conflictTypes.reduce((sum, item) => sum + item.count, 0)).toBe(data.overview.conflictCount)
      expect(data.overview.resolvedConflictCount).toBeLessThanOrEqual(data.overview.conflictCount)
      expect(data.relationTypes.length).toBeGreaterThanOrEqual(4)

      const metrics = data.graphMetrics
      expect(metrics.avgNodes).toBeGreaterThan(0)
      expect(metrics.avgRelations).toBeGreaterThan(0)
      expect(metrics.avgEdges).toBeGreaterThan(0)
      const ratioSum = metrics.supportRatio + metrics.attackRatio + metrics.combinationRatio + metrics.otherRatio
      expect(ratioSum).toBeGreaterThan(0.95)
      expect(ratioSum).toBeLessThan(1.05)

      expect(data.reviewPriorities.length).toBeGreaterThan(0)
      const levels = data.reviewPriorities.map((row) => row.riskLevel)
      expect(levels).toContain('HIGH')
      expect(levels).toContain('MEDIUM')
      expect(levels).toContain('LOW')
      for (const row of data.reviewPriorities) {
        expect(row.taskId).toBeTruthy()
        expect(row.documentId).toBeTruthy()
        expect(Array.isArray(row.reasons)).toBe(true)
        expect(row.reasons.length).toBeGreaterThan(0)
      }

      expect(data.annotators.length).toBe(data.overview.annotatorCount)
      expect(data.annotators.reduce((sum, item) => sum + item.submissionCount, 0)).toBe(data.overview.submissionCount)
      for (const annotator of data.annotators) {
        expect(annotator.name).toBeTruthy()
        expect(annotator.averageAgreement).toBeGreaterThan(0)
      }
    }

    // 三个角色在全部任务范围看到同一份统计数据
    const arbiterData = call('get', '/analytics/annotation', { session: ARBITER }).data
    const adminData = call('get', '/analytics/annotation', { session: ADMIN }).data
    expect(adminData.overview).toEqual(arbiterData.overview)

    // 按任务筛选
    const scoped = call('get', '/analytics/annotation', { params: { taskId: 'T1' }, session: ARBITER })
    expect(scoped.success).toBe(true)
    expect(scoped.data.overview.taskCount).toBe(1)
    expect(scoped.data.overview.documentCount).toBe(3)
    expect(scoped.data.overview.submissionCount).toBeLessThan(arbiterData.overview.submissionCount)
    expect(scoped.data.reviewPriorities.every((row) => row.taskId === 'T1')).toBe(true)
    expect(scoped.data.annotators.every((row) => ['u3', 'u4'].includes(row.annotatorId))).toBe(true)

    const missing = call('get', '/analytics/annotation', { params: { taskId: 'NOT-EXIST' }, session: ARBITER })
    expect(missing.success).toBe(false)
    expect(missing.message).toContain('任务不存在')
  })

  it('标注质量分析按角色限制访问', () => {
    for (const session of [TEACHER, ANNOTATOR, { accountId: 'u5', identity: 'STUDENT', name: '张三' }]) {
      const denied = call('get', '/analytics/annotation', { session })
      expect(denied.success).toBe(false)
      expect(denied.message).toContain('无权')
    }
  })

  it('标注员个人反馈返回统计、建议与最近提交', () => {
    const res = call('get', '/analytics/annotation/me', { session: ANNOTATOR })
    expect(res.success).toBe(true)
    const data = res.data
    expect(data.annotatorId).toBe('u3')
    expect(data.name).toBe('刘标注')
    expect(data.overview.taskCount).toBeGreaterThan(0)
    expect(data.overview.documentCount).toBeGreaterThan(0)
    expect(data.overview.submissionCount).toBe(data.overview.documentCount)
    expect(data.overview.aiActionCount).toBe(data.aiByAction.reduce((sum, item) => sum + item.count, 0))
    expect(data.overview.relationCount).toBe(data.relationTypes.reduce((sum, item) => sum + item.count, 0))

    const levels = data.feedbackHints.map((hint) => hint.level)
    expect(levels).toContain('success')
    expect(levels).toContain('warning')
    expect(levels).toContain('info')
    for (const hint of data.feedbackHints) {
      expect(hint.title).toBeTruthy()
      expect(hint.description).toBeTruthy()
    }

    expect(data.recentSubmissions.length).toBeGreaterThan(0)
    expect(data.recentSubmissions.length).toBeLessThanOrEqual(6)
    for (const row of data.recentSubmissions) {
      expect(row.taskId).toBeTruthy()
      expect(row.documentId).toBeTruthy()
      expect(row.roundLabel).toBeTruthy()
      expect(row.submittedAt).toBeTruthy()
    }

    // 暂无任务的标注员也返回友好空态而非报错
    const idle = call('get', '/analytics/annotation/me', {
      session: { accountId: 'u21', identity: 'ANNOTATOR', name: '顾明' }
    })
    expect(idle.success).toBe(true)
    expect(idle.data.overview.taskCount).toBe(0)
    expect(idle.data.recentSubmissions).toEqual([])
    expect(idle.data.feedbackHints.length).toBeGreaterThan(0)

    // 仅标注员可访问
    expect(call('get', '/analytics/annotation/me', { session: TEACHER }).success).toBe(false)
    expect(call('get', '/analytics/annotation/me', { session: ARBITER }).success).toBe(false)
    expect(call('get', '/analytics/annotation/me', { session: MANAGER }).success).toBe(false)
  })

  it('标注质量分析返回 AI 采纳、模型 Token、裁定统计与流程质量', () => {
    const round1 = (value) => Math.round(value * 10) / 10
    const data = call('get', '/analytics/annotation', { session: ARBITER }).data
    const aiUsage = data.aiUsage
    expect(aiUsage.workspaceDraftCount).toBeGreaterThanOrEqual(0)
    expect(aiUsage.byModel.length).toBeGreaterThan(0)
    expect(aiUsage.byModel.reduce((sum, model) => sum + model.count, 0)).toBe(aiUsage.totalActions)
    for (const model of aiUsage.byModel) {
      expect(model.model).toBeTruthy()
      expect(model.providerId).toBeTruthy()
      expect(model.count).toBeGreaterThan(0)
      expect(model.totalTokens).toBe(model.promptTokens + model.completionTokens)
      expect(model.totalTokens).toBeGreaterThan(0)
    }

    const adoption = aiUsage.adoption
    expect(adoption.available).toBe(true)
    expect(adoption.source).toBe('EVENT')
    expect(adoption.generatedBatches).toBeGreaterThan(0)
    expect(adoption.generatedCount).toBeGreaterThan(0)
    expect(adoption.generatedCount).toBe(adoption.draftCount + adoption.activeCount)
    expect(adoption.activeCount).toBeGreaterThan(0)
    expect(adoption.activeCount).toBe(adoption.adoptedCount + adoption.modifiedCount + adoption.discardedCount)
    expect(adoption.appliedCount).toBe(adoption.adoptedCount + adoption.modifiedCount)
    expect(adoption.coincidentalMatchCount).toBeLessThanOrEqual(adoption.discardedCount)
    expect(adoption.strictAdoptionRate).toBe(round1((adoption.adoptedCount / adoption.activeCount) * 100))
    expect(adoption.modifiedAdoptionRate).toBe(round1((adoption.modifiedCount / adoption.activeCount) * 100))
    expect(adoption.utilizationRate).toBe(round1((adoption.appliedCount / adoption.activeCount) * 100))
    expect(adoption.discardRate).toBe(round1((adoption.discardedCount / adoption.activeCount) * 100))
    expect(adoption.modificationRatio).toBe(
      round1((adoption.modifiedCount / (adoption.adoptedCount + adoption.modifiedCount)) * 100)
    )
    expect(adoption.note).toContain('APPLIED')
    expect(adoption.byAction.map((row) => row.action)).toEqual([
      'CUTTING_ANNOTATE',
      'ELEMENT_ANNOTATE',
      'RELATION_ANNOTATE'
    ])
    for (const row of adoption.byAction) {
      expect(row.generatedCount).toBeGreaterThanOrEqual(row.activeCount)
      expect(row.activeCount).toBe(row.adoptedCount + row.modifiedCount + row.discardedCount)
      expect(row.appliedCount).toBe(row.adoptedCount + row.modifiedCount)
      if (row.activeCount > 0) {
        expect(row.utilizationRate).toBe(round1((row.appliedCount / row.activeCount) * 100))
        expect(row.strictAdoptionRate).toBe(round1((row.adoptedCount / row.activeCount) * 100))
        expect(row.modifiedAdoptionRate).toBe(round1((row.modifiedCount / row.activeCount) * 100))
        expect(row.discardRate).toBe(round1((row.discardedCount / row.activeCount) * 100))
      } else {
        expect(row.utilizationRate).toBeNull()
      }
    }
    expect(adoption.byAction.reduce((sum, row) => sum + row.activeCount, 0)).toBe(adoption.activeCount)
    expect(adoption.byAction.reduce((sum, row) => sum + row.generatedCount, 0)).toBe(adoption.generatedCount)
    expect(buildAdoptionComposition(adoption)).toHaveLength(3)
    expect(buildAdoptionActionRows(adoption)).toHaveLength(3)

    const decision = data.decisionStats
    expect(decision.decidedCount).toBeGreaterThan(0)
    expect(decision.methodDistribution.length).toBeGreaterThan(0)
    expect(decision.outcomeDistribution.length).toBeGreaterThan(0)
    expect(decision.methodDistribution.reduce((sum, item) => sum + item.count, 0)).toBe(decision.decidedCount)
    expect(decision.outcomeDistribution.reduce((sum, item) => sum + item.count, 0)).toBe(decision.decidedCount)
    expect(decision.methodDistribution.every((item) => item.label)).toBe(true)

    const quality = data.qualityMetrics
    for (const key of [
      'diagramReviewCount',
      'diagramReturnedCount',
      'expertQuestionCount',
      'pendingExpertQuestionCount',
      'finalVersionCount',
      'diagramCount'
    ]) {
      expect(quality[key]).toBeGreaterThanOrEqual(0)
    }
    expect(quality.diagramReturnedCount).toBeLessThanOrEqual(quality.diagramReviewCount)
    expect(quality.pendingExpertQuestionCount).toBeLessThanOrEqual(quality.expertQuestionCount)
    expect(quality.finalVersionCount).toBeLessThanOrEqual(data.overview.documentCount)
    expect(quality.diagramCount).toBeLessThanOrEqual(data.overview.documentCount)

    // 按任务筛选时新字段同样存在
    const scoped = call('get', '/analytics/annotation', { params: { taskId: 'T1' }, session: ARBITER }).data
    expect(scoped.aiUsage.adoption.available).toBe(true)
    expect(scoped.aiUsage.adoption.byAction).toHaveLength(3)
    expect(scoped.aiUsage.byModel.length).toBeGreaterThan(0)
    expect(scoped.decisionStats.decidedCount).toBeGreaterThan(0)
    expect(scoped.qualityMetrics.finalVersionCount).toBeLessThanOrEqual(scoped.overview.documentCount)
  })

  it('标注员个人反馈返回 AI 建议采纳摘要与模型数据', () => {
    const data = call('get', '/analytics/annotation/me', { session: ANNOTATOR }).data
    expect(data.aiUsage.available).toBe(true)
    expect(data.aiUsage.totalActions).toBe(data.overview.aiActionCount)
    const adoption = data.aiUsage.adoption
    expect(adoption.available).toBe(true)
    expect(adoption.activeCount).toBeGreaterThan(0)
    expect(adoption.generatedCount).toBe(adoption.draftCount + adoption.activeCount)
    expect(adoption.activeCount).toBe(adoption.adoptedCount + adoption.modifiedCount + adoption.discardedCount)
    expect(adoption.appliedCount).toBe(adoption.adoptedCount + adoption.modifiedCount)
    expect(adoption.byAction).toHaveLength(3)
    expect(adoption.byAction.reduce((sum, row) => sum + row.activeCount, 0)).toBe(adoption.activeCount)
    expect(data.aiUsage.byModel.length).toBe(2)
    expect(data.aiUsage.byModel.reduce((sum, model) => sum + model.count, 0)).toBe(data.overview.aiActionCount)
    expect(data.aiUsage.byModel.every((model) => model.totalTokens === model.promptTokens + model.completionTokens)).toBe(true)

    // 无任务标注员：明确不可用而不是伪造 0%
    const idle = call('get', '/analytics/annotation/me', {
      session: { accountId: 'u21', identity: 'ANNOTATOR', name: '顾明' }
    }).data
    expect(idle.aiUsage.available).toBe(false)
    expect(idle.aiUsage.adoption.available).toBe(false)
    expect(idle.aiUsage.adoption.source).toBe('NONE')
    expect(idle.aiUsage.adoption.utilizationRate).toBeNull()
    expect(idle.aiUsage.adoption.generatedCount).toBe(0)
  })

  it('AI 建议批次登记与应用事件：校验、coreKey 去重与重复事件识别', () => {
    const batch = call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: {
        taskId: 'T1',
        documentId: 'D1',
        roundType: 'CUTTING',
        action: 'CUTTING_ANNOTATE',
        items: [
          { clientKey: 'k1', content: { start: 0, end: 10, text: 'a', cutReason: 'r1' } },
          { clientKey: 'k2', content: { start: 0, end: 10, text: 'a', cutReason: 'r1' } },
          { clientKey: 'k3', content: { start: 10, end: 20, text: 'b', cutReason: 'r2' } }
        ]
      }
    })
    expect(batch.success).toBe(true)
    expect(batch.data.batchId).toBeTruthy()
    expect(batch.data.action).toBe('CUTTING_ANNOTATE')
    expect(batch.data.suggestions).toHaveLength(2)
    expect(batch.data.suggestions[0]).toMatchObject({ clientKey: 'k1', coreKey: 'CUT|0:10', ordinal: 0 })
    expect(batch.data.suggestions[1]).toMatchObject({ clientKey: 'k3', coreKey: 'CUT|10:20', ordinal: 1 })
    expect(batch.data.suggestions.every((item) => item.suggestionId)).toBe(true)

    const elementBatch = call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: {
        taskId: 'T2',
        documentId: 'D4',
        roundType: 'STRUCTURED',
        action: 'ELEMENT_ANNOTATE',
        items: [{
          clientKey: 'e1',
          content: { segmentId: 'P1', anchorStart: 0, anchorEnd: 12, type: 'SM', subtype: 'SM-C', reason: 'r' }
        }]
      }
    })
    expect(elementBatch.success).toBe(true)
    expect(elementBatch.data.suggestions[0].coreKey).toBe('ELEMENT|0:12|SM-C')

    const relationBatch = call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: {
        taskId: 'T1',
        documentId: 'D1',
        roundType: 'CUTTING',
        action: 'RELATION_ANNOTATE',
        items: [{ clientKey: 'r1', content: { type: 's', members: ['P2', 'P1'] } }]
      }
    })
    expect(relationBatch.success).toBe(true)
    expect(relationBatch.data.suggestions[0].coreKey).toBe('REL|S|P2,P1')

    // 参数校验
    expect(call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: { taskId: 'T1', documentId: 'D1', roundType: 'CUTTING', action: 'CUTTING_ANNOTATE', items: [] }
    }).success).toBe(false)
    expect(call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: { taskId: 'T1', documentId: 'D1', roundType: 'BAD', action: 'CUTTING_ANNOTATE', items: [{ clientKey: 'k', content: {} }] }
    }).success).toBe(false)
    expect(call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: { taskId: 'T1', documentId: 'D1', roundType: 'CUTTING', action: 'BAD', items: [{ clientKey: 'k', content: {} }] }
    }).success).toBe(false)
    expect(call('post', '/ai/annotation-batches', {
      session: ANNOTATOR,
      body: { taskId: 'T1', documentId: 'D1', roundType: 'CUTTING', action: 'CUTTING_ANNOTATE', items: [{ content: {} }] }
    }).success).toBe(false)
    expect(call('post', '/ai/annotation-batches', { session: TEACHER, body: {} }).success).toBe(false)

    // 事件登记 + 重复事件识别
    const suggestion = batch.data.suggestions[0]
    const eventBody = {
      batchId: batch.data.batchId,
      suggestionId: suggestion.suggestionId,
      eventType: 'APPLIED',
      metadata: { action: 'CUTTING_ANNOTATE' }
    }
    const event = call('post', '/ai/annotation-events', { session: ANNOTATOR, body: eventBody })
    expect(event.success).toBe(true)
    expect(event.data.eventId).toBeTruthy()
    expect(event.data.duplicate).toBe(false)
    const duplicate = call('post', '/ai/annotation-events', { session: ANNOTATOR, body: eventBody })
    expect(duplicate.success).toBe(true)
    expect(duplicate.data.duplicate).toBe(true)
    expect(duplicate.data.eventId).toBe(event.data.eventId)

    expect(call('post', '/ai/annotation-events', {
      session: ANNOTATOR,
      body: { batchId: 'b', suggestionId: 's', eventType: 'BAD' }
    }).success).toBe(false)
    expect(call('post', '/ai/annotation-events', {
      session: ANNOTATOR,
      body: { suggestionId: 's', eventType: 'APPLIED' }
    }).success).toBe(false)
    expect(call('post', '/ai/annotation-events', { session: TEACHER, body: eventBody }).success).toBe(false)
    expect(call('post', '/ai/annotation-events', { session: ARBITER, body: eventBody }).success).toBe(false)
  })
})

describe('分析中心导航与路由权限', () => {
  it('仅教师/仲裁员/任务管理者/总管理员/标注员可见入口并可访问', () => {
    const allowed = ['TEACHER', 'ARBITER', 'TASK_MANAGER', 'ADMIN', 'ANNOTATOR']
    const denied = ['STUDENT', 'TEACHING_ADMIN', 'UNIT_ADMIN', 'EXPERT']
    for (const role of allowed) {
      expect(navFor(role).some((item) => item.path === '/analytics' && item.title === '分析中心')).toBe(true)
      expect(modulePrefixes(role)).toContain('/analytics')
      expect(canAccessPath(role, '/analytics')).toBe(true)
    }
    for (const role of denied) {
      expect(navFor(role).some((item) => item.path === '/analytics')).toBe(false)
      expect(modulePrefixes(role)).not.toContain('/analytics')
      expect(canAccessPath(role, '/analytics')).toBe(false)
    }
  })
})
