import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { analyticsApi } from '@/api'
import {
  analyticsRoleMode,
  buildAgreementBars,
  buildAiActionBars,
  buildAnnotatorTop,
  buildKnowledgeBars,
  buildQuestionTypeBars,
  buildStructureRatios,
  buildTrendChips,
  buildTrendSeries,
  completionText,
  formatDelta,
  formatPercent,
  formatScore,
  heatColor,
  hintMeta,
  masteryLevel,
  normalizeAgreement,
  normalizeAnnotationAnalytics,
  normalizeAnnotatorAnalytics,
  normalizeHeatmap,
  normalizeTeachingAnalytics,
  riskInfo,
  trendInfo
} from '@/utils/analytics'
import { canAccessPath, modulePrefixes, navFor } from '@/utils/nav'
import BarChart from '@/components/charts/BarChart.vue'
import LineChart from '@/components/charts/LineChart.vue'
import DonutChart from '@/components/charts/DonutChart.vue'
import HeatmapChart from '@/components/charts/HeatmapChart.vue'
import StackedBar from '@/components/charts/StackedBar.vue'

describe('分析中心纯函数与数据整理', () => {
  it('API 封装提供三个分析接口', () => {
    expect(typeof analyticsApi.teaching).toBe('function')
    expect(typeof analyticsApi.annotation).toBe('function')
    expect(typeof analyticsApi.annotationMe).toBe('function')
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

  function call(method, url, { params = {}, session } = {}) {
    db.session = { ...session, credential: 't' }
    const handler = handlers.matchRoute(method, url)
    if (!handler) throw new Error('route not found: ' + method + ' ' + url)
    return handler({ db, headers: { Authorization: 't' }, body: {}, params, query: params })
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
