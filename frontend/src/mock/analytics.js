// 分析中心 Mock 数据构造：基于现有种子数据（班级、学生、知识点、题目、任务、文书、账号）派生。
// 使用稳定的字符串哈希生成可视化指标，同一范围多次请求结果保持一致，便于演示与单测断言。

const POINT_TREND_BIASES = [3, -3, 0.2, 2.4, -2.4, 0.4, 0]
const ROUND_LABELS = ['第一次理解确认练习', '第二次练习：命题要素', '第三次练习：关系标注', '第四次综合练习', '第五次图示判读练习']
const QUESTION_TYPE_DEFS = [
  { type: '单选', label: '单选题', delta: 5 },
  { type: '切割', label: '切割题', delta: -4 },
  { type: '要素标注', label: '要素标注题', delta: -2 },
  { type: '关系标注', label: '关系标注题', delta: -8 },
  { type: '综合标注', label: '综合标注题', delta: -13 }
]
const RECOMMEND_TEMPLATES = [
  '请结合判决理由，判断下列表述属于哪一类论证要素，并说明判断依据。',
  '请对下列裁判理由片段进行切分，并标注各命题的要素类型。',
  '请识别下列命题之间的关系类型与方向，并写出规范的关系表达式。',
  '请根据给定的要素与关系补全论证图示，并检查是否存在孤立节点。',
  '请指出下列论证中支持关系与反对关系的使用是否恰当，并说明理由。'
]
const ERROR_LABELS = ['要素类型误判', '切分边界偏差', '关系方向错误', '支持与反对混淆', '图示结构缺失']

const AI_ACTIONS = [
  { action: 'CUTTING_ANNOTATE', label: '切分 AI 标注', weight: 0.36 },
  { action: 'ELEMENT_ANNOTATE', label: '要素 AI 标注', weight: 0.38 },
  { action: 'RELATION_ANNOTATE', label: '关系 AI 标注', weight: 0.26 }
]
const REL_ORDER = ['S', 'A', 'J', 'M', 'I']
const REL_LABELS = { S: '支持关系', A: '反对关系', J: '组合关系', M: '匹配关系', I: '同一关系' }
const REL_WEIGHTS = [0.50, 0.12, 0.22, 0.10, 0.06]
const CONFLICT_TYPE_DEFS = [
  { type: 'ELEMENT_TYPE', label: '要素类型分歧', weight: 0.30 },
  { type: 'BOUNDARY', label: '切分边界分歧', weight: 0.22 },
  { type: 'RELATION_TYPE', label: '关系类型分歧', weight: 0.20 },
  { type: 'RELATION_DIRECTION', label: '关系方向分歧', weight: 0.16 },
  { type: 'DIAGRAM_STRUCTURE', label: '图示结构分歧', weight: 0.12 }
]
const RECENT_TIMES = [
  '2026-12-16 16:40',
  '2026-12-15 10:25',
  '2026-12-14 15:10',
  '2026-12-12 09:35',
  '2026-12-10 14:05',
  '2026-12-08 11:20',
  '2026-12-05 09:50',
  '2026-12-03 16:15'
]

// —— 稳定伪随机与通用工具 ——

function hashStr(text) {
  let hash = 2166136261
  const value = String(text ?? '')
  for (let i = 0; i < value.length; i += 1) {
    hash ^= value.charCodeAt(i)
    hash = Math.imul(hash, 16777619)
  }
  // 终雪崩混合：避免相近字符串（如 kp1/kp2）的 FNV 高位过于接近
  hash ^= hash >>> 16
  hash = Math.imul(hash, 0x7feb352d)
  hash ^= hash >>> 15
  hash = Math.imul(hash, 0x846ca68b)
  hash ^= hash >>> 16
  return hash >>> 0
}

function rand(key) {
  return hashStr(key) / 4294967296
}

function span(key, min, max) {
  return min + rand(key) * (max - min)
}

function round1(value) {
  return Math.round(value * 10) / 10
}

function round2(value) {
  return Math.round(value * 100) / 100
}

function clamp(value, min, max) {
  return Math.min(max, Math.max(min, value))
}

function average(values) {
  const list = (values || []).filter((value) => typeof value === 'number' && Number.isFinite(value))
  if (!list.length) return null
  return list.reduce((sum, value) => sum + value, 0) / list.length
}

// 按权重把整数总量分配到各项，total >= 项数时保证每项至少 1，结果合计严格等于 total。
function allocate(total, weights) {
  const count = weights.length
  if (!count) return []
  const safeTotal = Math.max(0, Math.round(Number(total) || 0))
  if (safeTotal === 0) return weights.map(() => 0)
  const sumWeights = weights.reduce((sum, weight) => sum + Math.max(0, weight), 0) || 1
  const minEach = safeTotal >= count ? 1 : 0
  const remaining = safeTotal - minEach * count
  const raw = weights.map((weight) => (Math.max(0, weight) / sumWeights) * remaining)
  const floors = raw.map((value) => Math.floor(value))
  const rest = remaining - floors.reduce((sum, value) => sum + value, 0)
  const order = raw
    .map((value, index) => ({ index, fraction: value - floors[index] }))
    .sort((left, right) => right.fraction - left.fraction)
  const result = floors.map((value) => value + minEach)
  for (let i = 0; i < rest; i += 1) {
    result[order[i % count].index] += 1
  }
  return result
}

function formatNow() {
  const date = new Date()
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function emptyTeachingResult(classId = '', className = '', selectedStudentId = '') {
  return {
    classId,
    className,
    threshold: 60,
    selectedStudentId,
    overview: {
      studentCount: 0,
      exerciseCount: 0,
      submittedCount: 0,
      completionRate: 0,
      averageScore: 0,
      weakPointCount: 0,
      weakStudentCount: 0
    },
    byQuestionType: [],
    byKnowledgePoint: [],
    heatmap: { points: [], students: [] },
    trends: [],
    students: [],
    recommendations: [],
    errorDistribution: []
  }
}

// —— 教师：学情分析 + 错题推荐 ——

export function buildTeachingAnalytics(db, params = {}, session = {}) {
  const accountId = session.accountId || ''
  const classes = (db.classes || []).filter((cls) => cls && (!cls.teacherId || cls.teacherId === accountId))
  const requestedId = String(params.classId || '')
  const cls = requestedId
    ? classes.find((item) => (item.classId || item.id) === requestedId)
    : classes[0]
  if (!cls) return emptyTeachingResult(requestedId, '', '')

  const classId = String(cls.classId || cls.id)
  const className = String(cls.name || cls.classCode || cls.code || classId)

  const memberIds = [...new Set((db.classMembers || [])
    .filter((member) => member && member.classId === classId
      && (!member.status || member.status === '在班' || member.status === 'ACTIVE'))
    .map((member) => member.studentId)
    .filter(Boolean))]
  const students = memberIds.map((studentId) => {
    const account = (db.accounts || []).find((item) => item.id === studentId)
    return { studentId, name: account ? account.name : studentId }
  })

  const points = (db.knowledgePoints || [])
    .filter((point) => point && (!point.teacherId || point.teacherId === accountId))
    .slice(0, 8)
    .map((point, index) => ({
      pointId: String(point.id || point.pointId || `kp${index + 1}`),
      pointName: String(point.name || point.pointName || `知识点 ${index + 1}`)
    }))

  if (!students.length || !points.length) {
    return emptyTeachingResult(classId, className, '')
  }

  // 练习轮次：优先使用本班真实练习名称，不足 5 次时用阶段练习补齐
  const existingNames = [...new Set((db.exercises || [])
    .filter((exercise) => exercise && exercise.classId === classId && exercise.name)
    .map((exercise) => String(exercise.name)))]
  const rounds = existingNames.slice(0, 5)
  for (const label of ROUND_LABELS) {
    if (rounds.length >= 5) break
    if (!rounds.includes(label)) rounds.push(label)
  }
  const roundCount = rounds.length

  const rawThreshold = Number((db.teacherThresholds || {})[classId] ?? 60)
  const threshold = Number.isFinite(rawThreshold) ? rawThreshold : 60
  const selectedStudentId = students.some((student) => student.studentId === params.studentId)
    ? String(params.studentId)
    : ''

  const classBase = span('class-base-v2:' + classId, 67, 74)
  const insufficientIndex = points.length >= 3 ? points.length - 1 : -1
  const studentMastery = new Map()
  const studentAttempts = new Map()
  const studentCompletion = new Map()
  const heatStudents = []
  // pointRoundValues[pointIndex][roundIndex] = 本轮该知识点全班掌握度样本
  const pointRoundValues = points.map(() => rounds.map(() => []))

  students.forEach((student, studentIndex) => {
    const ability = span('stu-ability:' + classId + ':' + student.studentId, -7, 9)
    const attemptOffset = (studentIndex + (hashStr(classId) % 3)) % 3
    const attempted = Math.max(1, roundCount - attemptOffset)
    const completion = Math.round((attempted / roundCount) * 100)
    studentAttempts.set(student.studentId, attempted)
    studentCompletion.set(student.studentId, Math.min(100, completion))

    const masteries = points.map((point, pointIndex) => {
      const difficulty = span('pt-diff-v2:' + point.pointId, 0, 34)
      const insufficient = pointIndex === insufficientIndex
      const bias = insufficient ? 0 : POINT_TREND_BIASES[pointIndex % POINT_TREND_BIASES.length]
      const values = []
      rounds.forEach((round, roundIndex) => {
        if (insufficient && roundIndex !== roundCount - 1) return
        const noise = (rand('m:' + classId + ':' + student.studentId + ':' + point.pointId + ':' + roundIndex) - 0.5) * 7
        const drift = bias * (roundIndex - (roundCount - 1) / 2) * 0.9
        const value = clamp(round1(classBase + ability - difficulty + drift + noise), 15, 98)
        values.push(value)
        pointRoundValues[pointIndex][roundIndex].push(value)
      })
      const mastery = round1(average(values) ?? 0)
      studentMastery.set(student.studentId + ':' + point.pointId, mastery)
      return {
        pointId: point.pointId,
        mastery,
        attemptCount: insufficient ? 1 : attempted
      }
    })
    heatStudents.push({ studentId: student.studentId, name: student.name, masteries })
  })

  const byKnowledgePoint = points.map((point, pointIndex) => {
    const insufficient = pointIndex === insufficientIndex
    const series = []
    rounds.forEach((label, roundIndex) => {
      const values = pointRoundValues[pointIndex][roundIndex]
      if (!values.length) return
      series.push({ label, mastery: round1(average(values) ?? 0) })
    })
    const studentValues = students
      .map((student) => studentMastery.get(student.studentId + ':' + point.pointId))
      .filter((value) => typeof value === 'number')
    const classMastery = studentValues.length ? round1(average(studentValues)) : 0
    let trend = 'insufficient'
    let trendDelta = 0
    if (!insufficient && series.length >= 2) {
      const half = Math.max(1, Math.floor(series.length / 2))
      const firstAvg = average(series.slice(0, half).map((item) => item.mastery)) ?? 0
      const lastAvg = average(series.slice(series.length - half).map((item) => item.mastery)) ?? 0
      trendDelta = round1(lastAvg - firstAvg)
      if (trendDelta > 3) trend = 'up'
      else if (trendDelta < -3) trend = 'down'
      else trend = 'stable'
    }
    const weakStudentCount = students.filter((student) =>
      (studentMastery.get(student.studentId + ':' + point.pointId) ?? 100) < threshold).length
    const attemptCount = students.reduce((sum, student) =>
      sum + (insufficient ? 1 : (studentAttempts.get(student.studentId) || 0)), 0)
    return {
      pointId: point.pointId,
      pointName: point.pointName,
      classMastery,
      attemptCount,
      weakStudentCount,
      trend,
      trendDelta,
      series
    }
  })

  const trends = byKnowledgePoint.map((point) => ({
    pointId: point.pointId,
    pointName: point.pointName,
    series: point.series
  }))

  const materialsTotalForClass = 3 + (hashStr('mat-total:' + classId) % 2)
  const studentRows = students.map((student) => {
    const masteries = points
      .map((point) => studentMastery.get(student.studentId + ':' + point.pointId))
      .filter((value) => typeof value === 'number')
    const weakPoints = byKnowledgePoint.filter((point) =>
      (studentMastery.get(student.studentId + ':' + point.pointId) ?? 100) < threshold)
    const completion = studentCompletion.get(student.studentId) ?? 0
    const attempted = studentAttempts.get(student.studentId) ?? 1
    const materialsCompleted = Math.max(1, Math.min(
      materialsTotalForClass,
      Math.round(materialsTotalForClass * (0.42 + 0.58 * (completion / 100)) * span('mat-done:' + classId + ':' + student.studentId, 0.86, 1.04))
    ))
    const answerDurationSeconds = Math.max(60, Math.round(attempted * span('ans-dur:' + classId + ':' + student.studentId, 360, 840)))
    const materialDurationSeconds = Math.max(0, Math.round(materialsCompleted * span('mat-dur:' + classId + ':' + student.studentId, 300, 660)))
    const totalLearningSeconds = answerDurationSeconds + materialDurationSeconds
    return {
      studentId: student.studentId,
      name: student.name,
      averageScore: masteries.length ? round1(average(masteries)) : null,
      completion,
      weakPointIds: weakPoints.map((point) => point.pointId),
      weakPointNames: weakPoints.map((point) => point.pointName),
      answerDurationSeconds,
      materialDurationSeconds,
      totalLearningSeconds,
      materialsCompleted,
      materialsTotal: materialsTotalForClass
    }
  })

  const byQuestionType = QUESTION_TYPE_DEFS.map((def) => {
    const scoreRate = clamp(round1(classBase + def.delta + span('qt:' + classId + ':' + def.type, -6, 6)), 38, 96)
    const averageScore = clamp(round1(scoreRate + span('qt-avg:' + classId + ':' + def.type, -2, 2)), 0, 100)
    const answerCount = Math.max(1, Math.round(students.length * roundCount * span('qt-cnt:' + classId + ':' + def.type, 0.4, 0.85)))
    return { type: def.type, label: def.label, answerCount, averageScore, scoreRate }
  })

  const errorDistribution = ERROR_LABELS.map((label, index) => ({
    label,
    count: Math.max(1, Math.round(span('err:' + classId + ':' + label, 2, 7) + Math.max(0, 70 - classBase) * 0.4 + (index === 0 ? 2 : 0)))
  }))

  // 错题推荐：按班级薄弱知识点或选中学生的薄弱知识点生成
  const weakTargets = selectedStudentId
    ? points
      .map((point) => ({
        pointId: point.pointId,
        pointName: point.pointName,
        mastery: studentMastery.get(selectedStudentId + ':' + point.pointId),
        weak: (studentMastery.get(selectedStudentId + ':' + point.pointId) ?? 100) < threshold
      }))
      .filter((item) => item.weak)
    : byKnowledgePoint
      .filter((point) => point.classMastery < threshold)
      .map((point) => ({
        pointId: point.pointId,
        pointName: point.pointName,
        mastery: point.classMastery,
        weak: true
      }))

  const recommendations = [...weakTargets]
    .sort((left, right) => (left.mastery ?? 100) - (right.mastery ?? 100))
    .slice(0, 5)
    .map((target, index) => {
      const pointIndex = points.findIndex((point) => point.pointId === target.pointId)
      const existing = (db.questions || []).find((question) => question
        && question.status !== 'DELETED'
        && (question.pointIds || question.points || []).includes(target.pointId))
      const template = RECOMMEND_TEMPLATES[(pointIndex + hashStr(target.pointId)) % RECOMMEND_TEMPLATES.length]
      const inferredType = /切割/.test(target.pointName)
        ? '切割'
        : (/关系/.test(target.pointName) ? '关系标注' : (/图示/.test(target.pointName) ? '综合标注' : '要素标注'))
      const point = byKnowledgePoint.find((item) => item.pointId === target.pointId)
      const masteryNumber = target.mastery === null || target.mastery === undefined ? '' : `${round1(target.mastery)}%`
      const reason = selectedStudentId
        ? `该生“${target.pointName}”掌握度为 ${masteryNumber}，低于薄弱线 ${threshold}%，建议安排针对性巩固练习。`
        : `本班“${target.pointName}”掌握度为 ${masteryNumber}，低于薄弱线 ${threshold}%${point && point.weakStudentCount > 0 ? `，有 ${point.weakStudentCount} 名学生未达标` : ''}，建议优先巩固。`
      const reasonCodes = [selectedStudentId ? 'STUDENT_BELOW_THRESHOLD' : 'CLASS_BELOW_THRESHOLD']
      if (target.mastery !== null && target.mastery !== undefined && target.mastery < 50) reasonCodes.push('LOW_MASTERY')
      return {
        questionId: existing ? String(existing.questionId || existing.id) : `rec-${classId}-${target.pointId}`,
        stem: existing ? String(existing.stem || '') : `【${target.pointName}】${template}`,
        type: existing ? String(existing.type || '') : inferredType,
        difficulty: existing ? String(existing.difficulty || '') : (target.mastery !== null && target.mastery < 48 ? '难' : '中'),
        pointIds: [target.pointId],
        pointNames: [target.pointName],
        reason,
        reasonCodes,
        mastery: target.mastery === null || target.mastery === undefined ? null : round1(target.mastery),
        order: index
      }
    })
    .map(({ order, ...rest }) => rest)

  const totalAttempts = students.reduce((sum, student) => sum + (studentAttempts.get(student.studentId) || 0), 0)
  const averageScore = average(studentRows.map((student) => student.averageScore))
  const completionRate = average(studentRows.map((student) => student.completion))

  return {
    classId,
    className,
    threshold,
    selectedStudentId,
    overview: {
      studentCount: students.length,
      exerciseCount: roundCount,
      submittedCount: totalAttempts,
      completionRate: round1(completionRate ?? 0),
      averageScore: round1(averageScore ?? 0),
      weakPointCount: byKnowledgePoint.filter((point) => point.classMastery < threshold).length,
      weakStudentCount: studentRows.filter((student) => student.weakPointIds.length > 0).length
    },
    byQuestionType,
    byKnowledgePoint: byKnowledgePoint.map(({ series, ...point }) => point),
    heatmap: {
      points: points.map((point) => ({ pointId: point.pointId, pointName: point.pointName })),
      students: heatStudents
    },
    trends,
    students: studentRows,
    recommendations,
    errorDistribution
  }
}

// —— 标注质量分析（仲裁员 / 任务管理者 / 总管理员） ——

function taskDocs(db, task) {
  const docs = (db.documents || []).filter((doc) => doc && doc.taskId === task.id)
  if (docs.length) return docs
  if (task.documentId) {
    const matched = (db.documents || []).find((doc) => doc && doc.id === task.documentId)
    return [{ id: task.documentId, title: matched ? matched.title : (task.name || task.documentId) }]
  }
  return []
}

function annotatorAccounts(db) {
  return (db.accounts || [])
    .filter((account) => account && Array.isArray(account.roles) && account.roles.includes('ANNOTATOR') && account.status !== 'DISABLED')
    .map((account) => ({ annotatorId: account.id, name: account.name }))
}

function accountNameOf(db, accountId, fallback = '') {
  const account = (db.accounts || []).find((item) => item.id === accountId)
  return account ? account.name : (fallback || String(accountId || ''))
}

function tasksForRole(db, identity, accountId, taskId) {
  let list = (db.tasks || []).filter((task) => task
    && !task.teaching
    && task.status !== 'DRAFT'
    && task.status !== 'WITHDRAWN')
  if (identity === 'ARBITER') list = list.filter((task) => task.arbiterId === accountId)
  else if (identity === 'TASK_MANAGER') list = list.filter((task) => task.managerId === accountId)
  if (taskId) list = list.filter((task) => task.id === taskId)
  return list
}

function submissionRateOfStatus(status) {
  if (status === 'PUBLISHED') return 0.65
  if (status === 'CUTTING_PENDING') return 0.8
  if (status === 'STRUCTURED_PENDING') return 0.85
  return 1
}

const MODEL_DEFS = [
  { model: 'gpt-4o-mini', providerId: 'p1', weight: 0.5 },
  { model: 'deepseek-chat', providerId: 'p2', weight: 0.32 },
  { model: 'qwen-plus', providerId: 'p3', weight: 0.18 }
]

function roundRate(count, total) {
  if (!total || total <= 0) return null
  return round1((count / total) * 100)
}

function emptyAdoptionMock() {
  return {
    available: false,
    source: 'NONE',
    generatedBatches: 0,
    generatedCount: 0,
    draftCount: 0,
    activeCount: 0,
    appliedCount: 0,
    adoptedCount: 0,
    modifiedCount: 0,
    discardedCount: 0,
    coincidentalMatchCount: 0,
    strictAdoptionRate: null,
    modifiedAdoptionRate: null,
    utilizationRate: null,
    discardRate: null,
    modificationRatio: null,
    byAction: [],
    note: ''
  }
}

function emptyQualityMetricsMock() {
  return {
    diagramReviewCount: 0,
    diagramReturnedCount: 0,
    expertQuestionCount: 0,
    pendingExpertQuestionCount: 0,
    finalVersionCount: 0,
    diagramCount: 0
  }
}

// AI 建议采纳口径（v1.2）：严格采纳 + 修改后采纳 + 未采纳 = 有效建议数；已应用 = 严格采纳 + 修改后采纳
function buildAiAdoptionMock(scopeKey, scale = 1) {
  const generatedBatches = Math.max(1, Math.round(span('adopt-batches:' + scopeKey, 3, 7) * scale))
  const generatedCount = Math.max(6, Math.round(span('adopt-gen:' + scopeKey, 18, 42) * scale))
  const draftCount = Math.max(1, Math.min(
    Math.max(1, generatedCount - 4),
    Math.round(generatedCount * span('adopt-draft:' + scopeKey, 0.08, 0.16))
  ))
  const activeTotal = generatedCount - draftCount
  const actionDefs = [
    { action: 'CUTTING_ANNOTATE', label: '切分 AI 标注', weight: 0.36 },
    { action: 'ELEMENT_ANNOTATE', label: '要素 AI 标注', weight: 0.38 },
    { action: 'RELATION_ANNOTATE', label: '关系 AI 标注', weight: 0.26 }
  ]
  const activeAlloc = allocate(
    activeTotal,
    actionDefs.map((def) => Math.max(0.05, def.weight + span('adopt-active-w:' + scopeKey + ':' + def.action, -0.05, 0.05)))
  )
  // 各环节生成数 = 有效数 + 待提交/被覆盖的额外数量，保证每环节 generatedCount >= activeCount
  const extraAlloc = allocate(
    Math.max(0, generatedCount - activeTotal),
    actionDefs.map((def) => Math.max(0.05, def.weight + span('adopt-gen-w:' + scopeKey + ':' + def.action, -0.05, 0.05)))
  )
  const genAlloc = activeAlloc.map((value, index) => value + (extraAlloc[index] || 0))
  const byAction = actionDefs.map((def, index) => {
    const generated = genAlloc[index] || 0
    const active = activeAlloc[index] || 0
    const discarded = active > 0
      ? Math.min(active, Math.max(0, Math.round(active * span('adopt-discard-share:' + scopeKey + ':' + def.action, 0.2, 0.42))))
      : 0
    const applied = active - discarded
    const modified = applied > 0
      ? Math.min(applied, Math.max(0, Math.round(applied * span('adopt-mod-share:' + scopeKey + ':' + def.action, 0.22, 0.48))))
      : 0
    const adopted = applied - modified
    return {
      action: def.action,
      label: def.label,
      generatedCount: generated,
      activeCount: active,
      appliedCount: applied,
      adoptedCount: adopted,
      modifiedCount: modified,
      discardedCount: discarded,
      strictAdoptionRate: roundRate(adopted, active),
      modifiedAdoptionRate: roundRate(modified, active),
      utilizationRate: roundRate(applied, active),
      discardRate: roundRate(discarded, active)
    }
  })
  const activeCount = byAction.reduce((sum, item) => sum + item.activeCount, 0)
  const appliedCount = byAction.reduce((sum, item) => sum + item.appliedCount, 0)
  const adoptedCount = byAction.reduce((sum, item) => sum + item.adoptedCount, 0)
  const modifiedCount = byAction.reduce((sum, item) => sum + item.modifiedCount, 0)
  const discardedCount = byAction.reduce((sum, item) => sum + item.discardedCount, 0)
  const coincidentalMatchCount = Math.min(
    discardedCount,
    Math.max(0, Math.round(discardedCount * span('adopt-coinc:' + scopeKey, 0.15, 0.5)))
  )
  return {
    available: true,
    source: 'EVENT',
    generatedBatches,
    generatedCount,
    draftCount,
    activeCount,
    appliedCount,
    adoptedCount,
    modifiedCount,
    discardedCount,
    coincidentalMatchCount,
    strictAdoptionRate: roundRate(adoptedCount, activeCount),
    modifiedAdoptionRate: roundRate(modifiedCount, activeCount),
    utilizationRate: roundRate(appliedCount, activeCount),
    discardRate: roundRate(discardedCount, activeCount),
    modificationRatio: adoptedCount + modifiedCount > 0
      ? roundRate(modifiedCount, adoptedCount + modifiedCount)
      : null,
    byAction,
    note: '采纳/修改后采纳需存在 APPLIED 且未移除；未应用但内容一致记为巧合一致，不计采纳；草稿与未提交批次不计入最终分母'
  }
}

function buildModelUsageMock(scopeKey, totalActions, enabledCount = 3) {
  const total = Math.max(0, Math.round(Number(totalActions) || 0))
  if (!total) return []
  const defs = MODEL_DEFS.slice(0, Math.min(MODEL_DEFS.length, Math.max(1, enabledCount)))
  const counts = allocate(
    total,
    defs.map((def) => Math.max(0.05, def.weight + span('model-w:' + scopeKey + ':' + def.model, -0.05, 0.05)))
  )
  return defs.map((def, index) => {
    const count = counts[index] || 0
    const promptTokens = count > 0 ? Math.round(count * span('model-prompt:' + scopeKey + ':' + def.model, 620, 1180)) : 0
    const completionTokens = count > 0 ? Math.round(count * span('model-comp:' + scopeKey + ':' + def.model, 160, 420)) : 0
    return {
      model: def.model,
      providerId: def.providerId,
      count,
      promptTokens,
      completionTokens,
      totalTokens: promptTokens + completionTokens
    }
  })
}

function buildDecisionStatsMock(scopeKey, factor = 1) {
  const decidedCount = Math.max(1, Math.round(span('decided:' + scopeKey, 14, 34) * factor))
  const methodDefs = [
    { label: '采用标注员意见', weight: 0.54 },
    { label: '综合多方意见裁定', weight: 0.31 },
    { label: '参考专家意见', weight: 0.15 }
  ]
  const outcomeDefs = [
    { label: '维持一致结论', weight: 0.48 },
    { label: '修改后确认', weight: 0.34 },
    { label: '退回重新标注', weight: 0.18 }
  ]
  const methodCounts = allocate(
    decidedCount,
    methodDefs.map((def) => Math.max(0.05, def.weight + span('dec-m:' + scopeKey + ':' + def.label, -0.05, 0.05)))
  )
  const outcomeCounts = allocate(
    decidedCount,
    outcomeDefs.map((def) => Math.max(0.05, def.weight + span('dec-o:' + scopeKey + ':' + def.label, -0.05, 0.05)))
  )
  return {
    decidedCount,
    methodDistribution: methodDefs.map((def, index) => ({ label: def.label, count: methodCounts[index] || 0 })),
    outcomeDistribution: outcomeDefs.map((def, index) => ({ label: def.label, count: outcomeCounts[index] || 0 }))
  }
}

function buildQualityMetricsMock(scopeKey, documentCount, factor = 1) {
  const reviewCount = Math.max(0, Math.round(span('qm-review:' + scopeKey, 3, 9) * factor))
  const returnedCount = Math.min(reviewCount, Math.round(reviewCount * span('qm-returned:' + scopeKey, 0.2, 0.45)))
  const expertCount = Math.max(0, Math.round(span('qm-expert:' + scopeKey, 1, 6) * factor))
  const pendingExpert = Math.min(expertCount, Math.round(expertCount * span('qm-pending:' + scopeKey, 0.2, 0.6)))
  const finalVersionCount = Math.max(0, Math.round(documentCount * span('qm-final:' + scopeKey, 0.45, 0.8)))
  const diagramCount = Math.min(
    documentCount,
    Math.max(finalVersionCount, Math.round(documentCount * span('qm-diagram:' + scopeKey, 0.6, 0.95)))
  )
  return {
    diagramReviewCount: reviewCount,
    diagramReturnedCount: returnedCount,
    expertQuestionCount: expertCount,
    pendingExpertQuestionCount: pendingExpert,
    finalVersionCount,
    diagramCount
  }
}

function emptyAnnotationResult() {
  return {
    generatedAt: formatNow(),
    overview: {
      taskCount: 0,
      documentCount: 0,
      annotatorCount: 0,
      submissionCount: 0,
      aiActionCount: 0,
      conflictCount: 0,
      resolvedConflictCount: 0,
      reviewPriorityCount: 0
    },
    aiUsage: {
      available: false,
      totalActions: 0,
      byAction: [],
      byAnnotator: [],
      workspaceDraftCount: 0,
      byModel: [],
      adoption: emptyAdoptionMock(),
      note: ''
    },
    agreement: { averageAgreement: null, byStage: [] },
    conflictTypes: [],
    relationTypes: [],
    graphMetrics: {
      submissionCount: 0,
      avgNodes: 0,
      avgRelations: 0,
      avgEdges: 0,
      isolatedNodes: 0,
      maxChainDepth: 0,
      density: 0,
      supportRatio: 0,
      attackRatio: 0,
      combinationRatio: 0,
      otherRatio: 0
    },
    reviewPriorities: [],
    annotators: [],
    decisionStats: { decidedCount: 0, methodDistribution: [], outcomeDistribution: [] },
    qualityMetrics: emptyQualityMetricsMock()
  }
}

export function buildAnnotationAnalytics(db, params = {}, session = {}) {
  const identity = String(session.identity || '').toUpperCase()
  const accountId = session.accountId || ''
  const taskId = String(params.taskId || '')
  const tasks = tasksForRole(db, identity, accountId, taskId)
  if (!tasks.length) return emptyAnnotationResult()

  const scopeKey = taskId || 'ALL'
  const docsByTask = new Map(tasks.map((task) => [task.id, taskDocs(db, task)]))
  const allDocs = tasks.flatMap((task) => docsByTask.get(task.id) || [])
  const documentCount = allDocs.length

  let annotatorList
  if (taskId) {
    const ids = [...new Set(tasks.flatMap((task) => task.annotatorIds || []).filter(Boolean))]
    annotatorList = ids.map((id) => ({ annotatorId: id, name: accountNameOf(db, id) }))
  } else {
    annotatorList = annotatorAccounts(db)
  }

  // 提交数：按任务状态估算应提交量并折算提交比例
  let submissionCount = 0
  for (const task of tasks) {
    const docs = docsByTask.get(task.id) || []
    const annotators = (task.annotatorIds || []).filter(Boolean)
    const due = docs.length * Math.max(1, annotators.length)
    submissionCount += Math.round(due * submissionRateOfStatus(task.status))
  }
  if (tasks.length) submissionCount = Math.max(1, submissionCount)

  // AI 标注使用记录
  const aiByAnnotator = annotatorList.map((annotator) => ({
    ...annotator,
    count: Math.max(1, Math.round(span('ai-me:' + scopeKey + ':' + annotator.annotatorId, 6, 20) * (taskId ? 0.6 : 1)))
  })).sort((left, right) => right.count - left.count)
  const totalActions = aiByAnnotator.reduce((sum, item) => sum + item.count, 0)
  const actionCounts = allocate(
    totalActions,
    AI_ACTIONS.map((action) => action.weight + span('ai-action:' + scopeKey + ':' + action.action, -0.04, 0.04))
  )
  const byAction = AI_ACTIONS.map((action, index) => ({
    action: action.action,
    label: action.label,
    count: actionCounts[index],
    annotatorCount: actionCounts[index] > 0 && annotatorList.length
      ? Math.max(1, Math.min(annotatorList.length, 1 + Math.floor(span('ai-ann-cnt:' + scopeKey + ':' + action.action, 0, annotatorList.length))))
      : 0
  }))
  const aiUsage = {
    available: true,
    totalActions,
    byAction,
    byAnnotator: aiByAnnotator,
    workspaceDraftCount: Math.max(0, Math.round(span('ws-draft:' + scopeKey, 1, 4))),
    byModel: buildModelUsageMock(scopeKey, totalActions, tasks.length >= 3 ? 3 : 2),
    adoption: buildAiAdoptionMock(scopeKey, taskId ? 0.55 : 1),
    note: '统计标注员在切分、要素、关系三个环节使用 AI 建议的次数，仅供参考，不计入最终标注结论。'
  }

  // 冲突总数、已裁定数与冲突类型分布
  let conflictCount = 0
  const conflictBase = span('conf-base:' + scopeKey, 1.2, 2.4)
  for (const doc of allDocs) {
    conflictCount += Math.max(1, Math.round(conflictBase + span('conf:' + scopeKey + ':' + doc.id + ':' + doc.taskId, -0.6, 0.9)))
  }
  conflictCount = Math.max(1, conflictCount)
  const resolvedConflictCount = Math.min(conflictCount, Math.round(conflictCount * span('resolved:' + scopeKey, 0.45, 0.7)))
  const conflictCounts = allocate(
    conflictCount,
    CONFLICT_TYPE_DEFS.map((item) => item.weight + span('conf-w:' + scopeKey + ':' + item.type, -0.035, 0.035))
  )
  const conflictTypes = CONFLICT_TYPE_DEFS.map((item, index) => ({
    type: item.type,
    label: item.label,
    count: conflictCounts[index]
  }))

  // 关系类型分布
  const avgRelations = round1(clamp(span('avg-rel:' + scopeKey, 4.6, 6.8), 0, 20))
  const totalRelations = Math.max(1, Math.round(submissionCount * avgRelations))
  const relationCounts = allocate(
    totalRelations,
    REL_ORDER.map((code, index) => REL_WEIGHTS[index] + span('rel-w:' + scopeKey + ':' + code, -0.03, 0.03))
  )
  const relationTypes = REL_ORDER.map((code, index) => ({
    type: code,
    label: REL_LABELS[code],
    count: relationCounts[index]
  }))

  // 三阶段一致度（要素 / 关系 / 图示）
  const stageBase = span('agree-base:' + scopeKey, 79, 90)
  const stageDefs = [
    { stage: 'ELEMENT', label: '要素标注', offset: 3 },
    { stage: 'RELATION', label: '关系标注', offset: -3 },
    { stage: 'DIAGRAM', label: '图示构建', offset: -8 }
  ]
  const stageValues = stageDefs.map((stage) => clamp(
    round1(stageBase + stage.offset + span('stage:' + scopeKey + ':' + stage.stage, -2.5, 2.5)), 55, 98
  ))
  const stageConflicts = allocate(
    conflictCount,
    stageDefs.map((stage) => (stage.stage === 'ELEMENT' ? 0.45 : (stage.stage === 'RELATION' ? 0.35 : 0.2))
      + span('stage-c:' + scopeKey + ':' + stage.stage, -0.04, 0.04))
  )
  const averageAgreement = round1(average(stageValues) ?? 0)
  const agreement = {
    averageAgreement,
    byStage: stageDefs.map((stage, index) => ({
      stage: stage.stage,
      label: stage.label,
      agreement: stageValues[index],
      conflictCount: stageConflicts[index]
    }))
  }

  // 论证结构指标
  const avgNodes = round1(span('g-nodes:' + scopeKey, 6.8, 10.2))
  const graphAvgRelations = round1(span('g-rels:' + scopeKey, 4.8, 6.6))
  const avgEdges = round1(graphAvgRelations * 2 + span('g-edges:' + scopeKey, 0.4, 1.6))
  const isolatedNodes = Math.round(span('g-isolated:' + scopeKey, 0, 4.4))
  const maxChainDepth = Math.max(2, Math.round(span('g-depth:' + scopeKey, 3.2, 6.4)))
  const density = round2(span('g-density:' + scopeKey, 0.26, 0.5))
  const supportRatio = round2(span('g-sup:' + scopeKey, 0.46, 0.58))
  const attackRatio = round2(span('g-atk:' + scopeKey, 0.09, 0.15))
  const combinationRatio = round2(span('g-comb:' + scopeKey, 0.19, 0.26))
  const otherRatio = round2(Math.max(0.02, 1 - supportRatio - attackRatio - combinationRatio))
  const graphMetrics = {
    submissionCount,
    avgNodes,
    avgRelations: graphAvgRelations,
    avgEdges,
    isolatedNodes,
    maxChainDepth,
    density,
    supportRatio,
    attackRatio,
    combinationRatio,
    otherRatio
  }

  // 优先复核任务
  const riskRank = { HIGH: 0, MEDIUM: 1, LOW: 2 }
  const priorities = []
  for (const task of tasks) {
    for (const doc of docsByTask.get(task.id) || []) {
      const pendingRoll = rand('pc:' + scopeKey + ':' + task.id + ':' + doc.id)
      const pendingConflicts = pendingRoll < 0.48 ? 0 : (pendingRoll < 0.74 ? 1 : (pendingRoll < 0.9 ? 2 : 3))
      const docAgreement = round1(clamp(
        stageBase + span('da:' + task.id + ':' + doc.id, -4, 8) - pendingConflicts * 2.2, 58, 98
      ))
      let riskLevel = 'LOW'
      if (pendingConflicts >= 3 || (pendingConflicts >= 2 && docAgreement < 76)) riskLevel = 'HIGH'
      else if (pendingConflicts >= 1 || docAgreement < 84 || task.status === 'REOPENED') riskLevel = 'MEDIUM'
      const reasons = []
      if (pendingConflicts > 0) reasons.push(`待处理冲突 ${pendingConflicts} 项`)
      if (docAgreement < 80) reasons.push(`平均一致度 ${docAgreement}%，低于 80%`)
      if (riskLevel === 'HIGH') reasons.push('图示结构分歧相对集中')
      if (!reasons.length) reasons.push('一致度良好，按常规流程复核')
      priorities.push({
        taskId: task.id,
        taskName: task.name,
        documentId: doc.id,
        documentTitle: doc.title || doc.id,
        riskLevel,
        pendingConflicts,
        averageAgreement: docAgreement,
        reasons
      })
    }
  }
  priorities.sort((left, right) =>
    riskRank[left.riskLevel] - riskRank[right.riskLevel]
    || right.pendingConflicts - left.pendingConflicts
    || left.averageAgreement - right.averageAgreement)
  // 全部文书按风险等级排序返回，页面表格可直接呈现高/中/低风险层次
  const reviewPriorities = priorities
  const reviewPriorityCount = priorities.filter((item) => item.riskLevel !== 'LOW').length

  // 标注员画像：提交数、AI 调用、关系数与一致度
  const annotatorWeights = annotatorList.map((annotator) =>
    1 + span('sub-w:' + scopeKey + ':' + annotator.annotatorId, 0.2, 1.4))
  const annotatorSubs = allocate(submissionCount, annotatorWeights)
  const annotatorRelWeights = annotatorList.map((annotator, index) =>
    annotatorWeights[index] + (annotatorSubs[index] || 0) * 0.15 + span('rel-prof:' + scopeKey + ':' + annotator.annotatorId, 0, 0.4))
  const annotatorRels = allocate(totalRelations, annotatorRelWeights)
  const aiCountMap = new Map(aiByAnnotator.map((item) => [item.annotatorId, item.count]))
  const annotators = annotatorList.map((annotator, index) => ({
    annotatorId: annotator.annotatorId,
    name: annotator.name,
    submissionCount: annotatorSubs[index] || 0,
    aiActionCount: aiCountMap.get(annotator.annotatorId) || 0,
    relationCount: annotatorRels[index] || 0,
    averageAgreement: round1(clamp(stageBase + span('ann-agree:' + scopeKey + ':' + annotator.annotatorId, -8, 7), 58, 98))
  })).sort((left, right) => right.submissionCount - left.submissionCount || right.aiActionCount - left.aiActionCount)

  const decisionStats = buildDecisionStatsMock(scopeKey, taskId ? 0.45 : 1)
  const qualityMetrics = buildQualityMetricsMock(scopeKey, documentCount, taskId ? 0.5 : 1)

  return {
    generatedAt: formatNow(),
    overview: {
      taskCount: tasks.length,
      documentCount,
      annotatorCount: annotatorList.length,
      submissionCount,
      aiActionCount: totalActions,
      conflictCount,
      resolvedConflictCount,
      reviewPriorityCount
    },
    aiUsage,
    agreement,
    conflictTypes,
    relationTypes,
    graphMetrics,
    reviewPriorities,
    annotators,
    decisionStats,
    qualityMetrics
  }
}

// —— 标注员个人反馈 ——

function roundLabelOfTask(task) {
  if (['CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'CONFIRMED'].includes(task.status)) return '结构化标注轮'
  if (task.workflow && task.workflow.cuttingRequired === false) return '结构化标注轮'
  return '切分轮'
}

function buildRecentSubmissions(db, accountId, tasks, docsByTask) {
  const candidates = []
  for (const task of tasks) {
    for (const doc of docsByTask.get(task.id) || []) {
      candidates.push({
        task,
        doc,
        publishedAt: String(task.publishedAt || '')
      })
    }
  }
  candidates.sort((left, right) =>
    right.publishedAt.localeCompare(left.publishedAt) || String(left.doc.id).localeCompare(String(right.doc.id)))
  return candidates.slice(0, 6).map((item, index) => {
    const roundLabel = roundLabelOfTask(item.task)
    const stored = (db.annotations || {})[`${accountId}:${item.task.id}:${item.doc.id}`]
    const submittedAt = stored && stored.submittedAt
      ? String(stored.submittedAt)
      : RECENT_TIMES[index % RECENT_TIMES.length]
    const relationCount = roundLabel === '切分轮'
      ? 0
      : Math.round(span('me-rel-sub:' + accountId + ':' + item.task.id + ':' + item.doc.id, 4, 12))
    return {
      taskId: item.task.id,
      taskName: item.task.name,
      documentId: item.doc.id,
      documentTitle: item.doc.title || item.doc.id,
      roundLabel,
      submittedAt,
      relationCount
    }
  }).sort((left, right) => String(right.submittedAt).localeCompare(String(left.submittedAt)))
}

function buildPersonalHints(accountId, stats) {
  const supportRatio = stats.relationTypes.find((item) => item.type === 'S')
  const supportShare = supportRatio && stats.relationCount > 0
    ? Math.round((supportRatio.count / stats.relationCount) * 100)
    : 0
  const warningVariants = [
    {
      title: '关注反对关系方向',
      description: '反对关系 A(po, pc) 的方向在近期提交中出现偏差，建议提交前对照指南复核论证方向与指向。'
    },
    {
      title: '留意切分边界划分',
      description: '部分复合句的切分边界与参考版本不一致，建议先判断命题完整性再切分，避免把同一命题拆散。'
    },
    {
      title: '检查图示中的孤立节点',
      description: '近期图示中存在未连线的要素节点，建议提交前检查每个要素是否都通过关系节点接入论证结构。'
    }
  ]
  const warning = warningVariants[hashStr('hint-warning:' + accountId) % warningVariants.length]
  return [
    {
      title: '支持关系判定稳定',
      description: `近期提交中支持关系约占 ${supportShare}%，与最终版本的一致度较高，可继续保持。`,
      level: 'success'
    },
    { ...warning, level: 'warning' },
    {
      title: '合理使用 AI 建议',
      description: `你已累计参考 AI 建议 ${stats.aiActionCount} 次，建议在切分与关系环节先看建议，再人工确认边界与关系方向。`,
      level: 'info'
    }
  ]
}

export function buildAnnotatorAnalytics(db, session = {}) {
  const accountId = String(session.accountId || '')
  const account = (db.accounts || []).find((item) => item.id === accountId)
  const name = String(session.name || (account && account.name) || '')
  const tasks = (db.tasks || []).filter((task) => task
    && Array.isArray(task.annotatorIds)
    && task.annotatorIds.includes(accountId)
    && task.status !== 'DRAFT'
    && task.status !== 'WITHDRAWN')
  const docsByTask = new Map(tasks.map((task) => [task.id, taskDocs(db, task)]))
  const allDocs = tasks.flatMap((task) => docsByTask.get(task.id) || [])
  const documentCount = allDocs.length
  const taskCount = tasks.length

  if (!taskCount) {
    return {
      annotatorId: accountId,
      name,
      overview: {
        taskCount: 0,
        documentCount: 0,
        submissionCount: 0,
        aiActionCount: 0,
        relationCount: 0,
        diagramCount: 0
      },
      aiByAction: [],
      aiUsage: {
        available: false,
        totalActions: 0,
        byAction: [],
        byAnnotator: [],
        workspaceDraftCount: 0,
        byModel: [],
        adoption: emptyAdoptionMock(),
        note: ''
      },
      relationTypes: [],
      feedbackHints: [{
        title: '暂无标注记录',
        description: '完成并提交标注任务后，这里会展示你的标注反馈与改进建议。',
        level: 'info'
      }],
      recentSubmissions: []
    }
  }

  const submissionCount = documentCount
  const aiActionCount = Math.max(1, Math.round(documentCount * span('me-ai-per-doc:' + accountId, 1.3, 2.6)))
  const relationCount = Math.max(1, Math.round(documentCount * span('me-rel-per-doc:' + accountId, 4.2, 7.2)))
  const diagramCount = Math.max(0, Math.round(documentCount * span('me-diag:' + accountId, 0.65, 0.95)))

  const aiCounts = allocate(
    aiActionCount,
    AI_ACTIONS.map((action) => action.weight + span('me-ai-w:' + accountId + ':' + action.action, -0.04, 0.04))
  )
  const aiByAction = AI_ACTIONS.map((action, index) => ({
    action: action.action,
    label: action.label,
    count: aiCounts[index]
  }))

  const relationCounts = allocate(
    relationCount,
    REL_ORDER.map((code, index) => REL_WEIGHTS[index] + span('me-rel-w:' + accountId + ':' + code, -0.03, 0.03))
  )
  const relationTypes = REL_ORDER.map((code, index) => ({
    type: code,
    label: REL_LABELS[code],
    count: relationCounts[index]
  }))

  const meScopeKey = 'ME:' + accountId
  const aiUsage = {
    available: true,
    totalActions: aiActionCount,
    byAction: aiByAction.map((item) => ({ ...item, annotatorCount: 1 })),
    byAnnotator: [{ annotatorId: accountId, name, count: aiActionCount }],
    workspaceDraftCount: Math.max(0, Math.round(span('ws-draft:' + meScopeKey, 1, 3))),
    byModel: buildModelUsageMock(meScopeKey, aiActionCount, 2),
    adoption: buildAiAdoptionMock(meScopeKey, 0.42),
    note: '统计你在切分、要素、关系环节使用 AI 建议的情况；采纳率按已提交轮次的最终有效批次统计。'
  }

  return {
    annotatorId: accountId,
    name,
    overview: {
      taskCount,
      documentCount,
      submissionCount,
      aiActionCount,
      relationCount,
      diagramCount
    },
    aiByAction,
    aiUsage,
    relationTypes,
    feedbackHints: buildPersonalHints(accountId, { aiActionCount, relationCount, relationTypes }),
    recentSubmissions: buildRecentSubmissions(db, accountId, tasks, docsByTask)
  }
}
