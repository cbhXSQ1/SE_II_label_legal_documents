import { beforeEach, describe, expect, it, vi } from 'vitest'

let db
let handlers

const SESSIONS = {
  admin: { accountId: 'u1', identity: 'ADMIN', name: '李管理' },
  teachingAdmin: { accountId: 'u1', identity: 'TEACHING_ADMIN', name: '李管理' },
  teacher: { accountId: 'u2', identity: 'TEACHER', name: '赵老师' },
  annotator: { accountId: 'u3', identity: 'ANNOTATOR', name: '刘标注' },
  student: { accountId: 'u5', identity: 'STUDENT', name: '张三' },
  arbiter: { accountId: 'u6', identity: 'ARBITER', name: '王仲裁' },
  expert: { accountId: 'u7', identity: 'EXPERT', name: '孙专家' },
  manager: { accountId: 'u8', identity: 'TASK_MANAGER', name: '钱任务' }
}

async function loadMock() {
  vi.resetModules()
  const dbModule = await import('@/mock/db')
  const handlerModule = await import('@/mock/handlers')
  db = dbModule.getDb()
  handlers = handlerModule
}

function call(method, url, {
  body = {},
  params = {},
  query = {},
  session = SESSIONS.annotator,
  headers = undefined
} = {}) {
  if (session === null) {
    db.session = null
  } else {
    db.session = { ...session, credential: 't' }
  }
  // 真实 adapter 对 GET 会把 axios params 同时放进 params/query；单测保持同一口径。
  const resolvedParams = Object.keys(params).length ? params : query
  const handler = handlers.matchRoute(method, url)
  if (!handler) throw new Error('route not found: ' + method + ' ' + url)
  return handler({
    db,
    headers: headers === undefined ? (session === null ? {} : { Authorization: 't' }) : headers,
    body,
    params: resolvedParams,
    query: resolvedParams
  })
}

beforeEach(async () => {
  await loadMock()
})

describe('SEC-01/05 申请查询与审批账号', () => {
  it('申请状态只返回掩码后的安全视图，不泄露单位/说明/密码', () => {
    const result = call('get', '/auth/application', { query: { applicationId: 'ap1' } })
    expect(result.success).toBe(true)
    const view = result.data
    expect(view.applicationId).toBe('ap1')
    expect(view.account).toBe('zh***or')
    expect(view.name).toBe('周**')
    expect(view.system).toBe('ANNOTATION')
    expect(view.systemName).toBeTruthy()
    expect(view.identity).toBe('ANNOTATOR')
    expect(view.identityName).toBeTruthy()
    expect(view.status).toBe('PENDING')
    expect(view.submittedAt).toBeTruthy()
    expect(view.loginUrl).toBe('/login')
    expect(view.unit).toBeUndefined()
    expect(view.note).toBeUndefined()
    expect(view.reason).toBeUndefined()
    expect(view.password).toBeUndefined()
  })

  it('提交申请返回申请编号，按编号可查询到掩码记录', () => {
    const created = call('post', '/auth/apply', {
      session: null,
      body: {
        name: '新同学',
        unit: '法学院',
        account: 'newstu01',
        studentNo: '20250099',
        system: 'TEACHING',
        identity: 'STUDENT',
        note: '申请加入'
      }
    })
    expect(created.success).toBe(true)
    expect(created.data.applicationId).toBeTruthy()

    const lookup = call('get', '/auth/application', {
      query: { applicationId: created.data.applicationId }
    })
    expect(lookup.success).toBe(true)
    expect(lookup.data.name).toBe('新**')
    expect(lookup.data.account).toBe('ne***01')
    expect(lookup.data.status).toBe('PENDING')
  })

  it('管理员审批通过返回一次性临时密码，账号列表不包含密码', () => {
    const reviewed = call('post', '/admin/applications/review', {
      session: SESSIONS.admin,
      body: { applicationId: 'ap1', action: 'APPROVE' }
    })
    expect(reviewed.success).toBe(true)
    expect(reviewed.data.account).toBe('zhou_annotator')
    expect(reviewed.data.accountId).toBeTruthy()
    expect(reviewed.data.mustChangePassword).toBe(true)
    expect(reviewed.data.temporaryPassword).toMatch(/^[0-9a-f]{12}$/)
    expect(reviewed.data.temporaryPassword).not.toBe('123456')

    const accounts = call('get', '/admin/accounts', {
      session: SESSIONS.admin,
      query: { page: 1, size: 100 }
    })
    expect(accounts.success).toBe(true)
    const created = accounts.data.records.find((row) => row.account === 'zhou_annotator')
    expect(created).toBeTruthy()
    for (const row of accounts.data.records) {
      expect(row.password).toBeUndefined()
      expect(row.temporaryPassword).toBeUndefined()
    }
  })
})

describe('SEC-11 人员列表按会话角色限制', () => {
  it('学生/教师调用返回业务失败', () => {
    const student = call('get', '/user/list', {
      session: SESSIONS.student,
      query: { identity: 'ANNOTATOR' }
    })
    expect(student.success).toBe(false)
    expect(student.message).toContain('不能查询人员列表')

    const teacher = call('get', '/user/list', {
      session: SESSIONS.teacher,
      query: { identity: 'STUDENT' }
    })
    expect(teacher.success).toBe(false)
    expect(teacher.message).toContain('不能查询人员列表')
  })

  it('仲裁员只能查专家，任务管理者只能查标注/仲裁/专家', () => {
    const arbiterExperts = call('get', '/user/list', {
      session: SESSIONS.arbiter,
      query: { identity: 'EXPERT' }
    })
    expect(arbiterExperts.success).toBe(true)
    expect(arbiterExperts.data.users.some((user) => user.name === '孙专家')).toBe(true)

    const arbiterAnnotators = call('get', '/user/list', {
      session: SESSIONS.arbiter,
      query: { identity: 'ANNOTATOR' }
    })
    expect(arbiterAnnotators.success).toBe(false)

    const managerAll = call('get', '/user/list', {
      session: SESSIONS.manager,
      query: {}
    })
    expect(managerAll.success).toBe(false)
    expect(managerAll.message).toContain('请选择')

    const managerAnnotators = call('get', '/user/list', {
      session: SESSIONS.manager,
      query: { identity: 'ANNOTATOR' }
    })
    expect(managerAnnotators.success).toBe(true)
    expect(managerAnnotators.data.users.every((user) => user.identity === 'ANNOTATOR')).toBe(true)
  })
})

describe('K1 任务生命周期与读模型', () => {
  it('task/my 与 task/:id 返回 documents、当前轮次和我的提交状态', () => {
    const mine = call('get', '/task/my', {
      session: SESSIONS.annotator,
      query: { page: 1, size: 20 }
    })
    expect(mine.success).toBe(true)
    const task = mine.data.tasks.find((row) => row.id === 'T1')
    expect(task).toBeTruthy()
    expect(task.documents.map((doc) => doc.id)).toEqual(['D1', 'D2', 'D3'])
    expect(task.currentRoundType).toBe('CUTTING')
    expect(task.currentRoundSequence).toBe(1)
    expect(task.currentRoundId).toBeTruthy()
    expect(task.mySubmissionStatus).toBe('未提交')
    expect(task.mySubmissionAt).toBeNull()

    const detail = call('get', '/task/T1', { session: SESSIONS.manager })
    expect(detail.success).toBe(true)
    expect(detail.data.documents).toHaveLength(3)
    expect(detail.data.currentRoundType).toBe('CUTTING')
    expect(detail.data.currentRoundSequence).toBe(1)
    expect(detail.data.currentRoundId).toBeTruthy()
    const allowed = Array.isArray(detail.allowedActions) ? detail.allowedActions : []
    expect(allowed).toContain('修改任务')
    expect(allowed).toContain('撤回任务')
  })

  it('progress 返回标注员/文书/提交/冲突统计与当前轮次', () => {
    const progress = call('get', '/task/T1/progress', { session: SESSIONS.manager })
    expect(progress.success).toBe(true)
    expect(progress.data.annotatorCount).toBe(2)
    expect(progress.data.documentCount).toBe(3)
    expect(progress.data.submissionCount).toBe(0)
    expect(progress.data.confirmedDocumentCount).toBe(0)
    expect(progress.data.pendingConflicts).toBe(0)
    expect(progress.data.adjudicatedConflicts).toBe(0)
    expect(progress.data.currentRoundType).toBe('CUTTING')
    expect(progress.data.documents).toHaveLength(3)

    const confirmed = call('get', '/task/T3/progress', { session: SESSIONS.manager })
    expect(confirmed.success).toBe(true)
    expect(confirmed.data.documentCount).toBe(4)
    expect(confirmed.data.confirmedDocumentCount).toBe(4)
    expect(confirmed.data.currentRoundType).toBe('STRUCTURED')
  })

  it('撤回后可重新发布并开启新轮，重开推进当前轮次序号', () => {
    const withdrawn = call('post', '/task/T1/withdraw', {
      session: SESSIONS.manager,
      body: { reason: '调整任务' }
    })
    expect(withdrawn.success).toBe(true)
    expect(withdrawn.allowedActions).toContain('重新发布')

    const withdrawnDetail = call('get', '/task/T1', { session: SESSIONS.manager })
    expect(withdrawnDetail.data.status).toBe('WITHDRAWN')
    expect(withdrawnDetail.allowedActions).toContain('重新发布')

    const republished = call('post', '/task/T1/publish', { session: SESSIONS.manager })
    expect(republished.success).toBe(true)
    const republishedDetail = call('get', '/task/T1', { session: SESSIONS.manager })
    expect(republishedDetail.data.status).toBe('PUBLISHED')
    expect(republishedDetail.data.currentRoundType).toBe('CUTTING')
    expect(republishedDetail.data.currentRoundSequence).toBe(2)

    const reopened = call('post', '/task/T2/reopen', {
      session: SESSIONS.manager,
      body: { documentId: 'D4', reason: '重新标注' }
    })
    expect(reopened.success).toBe(true)
    const reopenedDetail = call('get', '/task/T2', { session: SESSIONS.manager })
    expect(reopenedDetail.data.status).toBe('REOPENED')
    expect(reopenedDetail.data.currentRoundType).toBe('STRUCTURED')
    expect(reopenedDetail.data.currentRoundSequence).toBe(2)
  })
})

describe('K3 专家问题上下文与状态', () => {
  it('任务专家问题返回任务/文书/区间/指南条款/状态文案', () => {
    const result = call('get', '/adjudication/task-expert-questions', {
      session: SESSIONS.arbiter,
      query: { taskId: 'T1' }
    })
    expect(result.success).toBe(true)
    const question = result.data.find((row) => row.questionId === 'q1')
    expect(question).toBeTruthy()
    expect(question.taskName).toContain('劳务合同')
    expect(question.documentTitle).toContain('余某')
    expect(typeof question.start).toBe('number')
    expect(typeof question.end).toBe('number')
    expect(question.conflictText).toBeTruthy()
    expect(question.guideClause).toBeTruthy()
    expect(question.statusLabel).toBe('待回复')
    expect(question.replyId).toBeNull()
  })

  it('专家收件箱默认只看 PENDING，支持 status/page/size', () => {
    const pending = call('get', '/adjudication/expert-questions', {
      session: SESSIONS.expert,
      query: { page: 1, size: 10 }
    })
    expect(pending.success).toBe(true)
    expect(pending.data.total).toBe(1)
    expect(pending.data.records.every((row) => row.status === 'PENDING')).toBe(true)

    const replied = call('get', '/adjudication/expert-questions', {
      session: SESSIONS.expert,
      query: { status: 'REPLIED' }
    })
    expect(replied.success).toBe(true)
    expect(replied.data.total).toBe(0)

    const invalid = call('get', '/adjudication/expert-questions', {
      session: SESSIONS.expert,
      query: { status: 'WRONG' }
    })
    expect(invalid.success).toBe(false)
  })

  it('askExpert 幂等、reply 返回 replyId 并带任务/文书/区间通知', () => {
    const before = db.expertQuestions.length
    const first = call('post', '/adjudication/expert-question', {
      session: SESSIONS.arbiter,
      body: {
        taskId: 'T1',
        documentId: 'D1',
        round: 'CUTTING',
        conflictId: 'd1',
        conflictStart: 2,
        conflictEnd: 20,
        conflictText: '当事人应当按照约定',
        guideClause: '指南 8.2.4',
        conflictLabel: '标签选择',
        annotatorResults: '甲：SM；乙：SF',
        expertId: 'u7'
      }
    })
    expect(first.success).toBe(true)
    expect(db.expertQuestions.length).toBe(before + 1)
    const questionId = first.data.questionId

    const second = call('post', '/adjudication/expert-question', {
      session: SESSIONS.arbiter,
      body: {
        taskId: 'T1',
        documentId: 'D1',
        round: 'CUTTING',
        conflictId: 'd1',
        guideClause: '指南 8.2.4',
        expertId: 'u7'
      }
    })
    expect(second.success).toBe(true)
    expect(second.data.questionId).toBe(questionId)
    expect(db.expertQuestions.length).toBe(before + 1)

    const interval = call('get', '/adjudication/interval-conflicts', {
      session: SESSIONS.arbiter,
      query: { taskId: 'T1', documentId: 'D1', round: 'CUTTING' }
    })
    expect(interval.success).toBe(true)
    const waiting = interval.data.conflicts.find((row) => row.conflictId === 'd1')
    expect(waiting.expertStatus).toBe('WAITING_EXPERT')
    expect(waiting.expertQuestionId).toBe(questionId)

    const replied = call('post', '/adjudication/expert-reply', {
      session: SESSIONS.expert,
      body: { questionId, conclusion: '应认定为 SM', reason: '规范判断标志' }
    })
    expect(replied.success).toBe(true)
    expect(typeof replied.data).toBe('string')
    expect(replied.data).toBeTruthy()

    const asked = call('get', '/adjudication/task-expert-questions', {
      session: SESSIONS.arbiter,
      query: { taskId: 'T1' }
    })
    const answered = asked.data.find((row) => row.questionId === questionId)
    expect(answered.statusLabel).toBe('已回复')
    expect(answered.replyId).toBe(replied.data)
    expect(answered.replyContent).toContain('SM')

    const notification = db.notifications.find((item) =>
      item.receiverId === 'u6' && item.type === 'EXPERT_REPLY')
    expect(notification).toBeTruthy()
    expect(notification.content).toContain('劳务合同')
    expect(notification.content).toContain('余某')
    expect(notification.content).toContain(replied.data)
  })
})

describe('K5 教学读模型状态、分数与学习统计', () => {
  it('练习/作答返回 statusCode/statusLabel，截止后派生 CLOSED', () => {
    db.exercises.push({
      id: 'e_closed', teacherId: 'u2', name: '已截止练习', description: '',
      deadline: '2020-01-01 00:00:00', allowRedo: false, guideVersion: 'v1.2',
      classId: 'c1', questionIds: ['q1'], status: '已发布', publishedAt: '2019-12-01 10:00'
    })
    const list = call('get', '/student/exercises', { session: SESSIONS.student })
    expect(list.success).toBe(true)
    const closed = list.data.exercises.find((row) => row.id === 'e_closed')
    expect(closed.statusCode).toBe('CLOSED')
    expect(closed.statusLabel).toBe('已截止')
    expect(closed.completionCode).toBe('CLOSED')

    const published = list.data.exercises.find((row) => row.id === 'e1')
    expect(published.statusCode).toBe('PUBLISHED')
    expect(published.statusLabel).toBe('已发布')
    expect(published.completionCode).toBe('GRADED')

    const detail = call('get', '/student/exercise/e_closed', { session: SESSIONS.student })
    expect(detail.success).toBe(true)
    expect(detail.data.statusCode).toBe('CLOSED')
    expect(detail.data.statusLabel).toBe('已截止')
  })

  it('材料/题目/作答详情带附件与原文信息，差异结构化且反馈分离', () => {
    db.questions[0].documentId = 'D1'
    const materials = call('get', '/student/materials', { session: SESSIONS.student })
    expect(materials.success).toBe(true)
    const material = materials.data.materials.find((row) => row.id === 'm1')
    expect(material.fileId).toBe('f_m1')
    expect(material.fileName).toBe('指南讲解-命题要素.pdf')
    expect(material.fileFormat).toBe('pdf')
    expect(material.materialDurationSeconds).toBe(0)

    const exercise = call('get', '/student/exercise/e1', { session: SESSIONS.student })
    expect(exercise.success).toBe(true)
    const question = exercise.data.questions[0]
    expect(question.documentTitle).toContain('余某')
    expect(question.documentText).toBeTruthy()
    expect(question.documentReasonText).toBeTruthy()

    const detail = call('get', '/student/answer/a1', { session: SESSIONS.student })
    expect(detail.success).toBe(true)
    expect(detail.data.statusCode).toBe('GRADED')
    expect(detail.data.statusLabel).toBe('已批改')
    expect(detail.data.answerDurationSeconds).toBe(0)
    expect(detail.data.items[0].documentTitle).toContain('余某')
    expect(detail.data.differences[0].standardValue).toBe('SM')
    expect(detail.data.differences[0].studentValue).toBe('SF')
    expect(detail.data.teacherFeedback.content).toBeTruthy()
    expect(detail.data.systemFeedback).not.toBe(detail.data.teacherFeedback.content)
  })

  it('提交结果返回 items；含主观题时分数为 null 且待教师批改', () => {
    db.exercises[0].questionIds = ['q1', 'q2']
    const result = call('post', '/student/answer/submit', {
      session: SESSIONS.student,
      body: {
        exerciseId: 'e1',
        durationSeconds: 42,
        answers: [
          { questionId: 'q1', content: '1' },
          { questionId: 'q2', content: '切分结果' }
        ]
      }
    })
    expect(result.success).toBe(true)
    expect(result.data.score).toBeNull()
    expect(result.data.statusCode).toBe('PENDING_REVIEW')
    expect(result.data.statusLabel).toBe('待教师批改')
    expect(result.data.itemCount ?? result.data.items.length).toBe(2)
    expect(result.data.answerDurationSeconds).toBe(42)
    expect(Array.isArray(result.data.differences)).toBe(true)

    const records = call('get', '/student/answers', {
      session: SESSIONS.student,
      query: { exerciseId: 'e1' }
    })
    expect(records.success).toBe(true)
    const latest = records.data.answers.find((row) => row.answerId === result.data.answerId)
    expect(latest.statusCode).toBe('PENDING_REVIEW')
    expect(latest.score).toBeNull()
  })

  it('班级学习返回薄弱知识点明细与三类学习时长', () => {
    db.materialReadings['u5:m1'] = {
      studied: true,
      readAt: '2026-09-22 20:00',
      firstReadAt: '2026-09-22 19:00',
      durationSeconds: 50
    }
    db.answers.push({
      id: 'a2',
      answerId: 'a2',
      studentId: 'u5',
      exerciseId: 'e1',
      score: 20,
      status: '已提交',
      submittedAt: '2026-09-23 10:00',
      items: [{ questionId: 'q1', score: 20, differences: [] }],
      differences: [],
      timing: { durationSeconds: 40 },
      systemFeedback: '自动比对发现 1 项差异',
      teacherFeedback: null
    })
    const learning = call('get', '/teacher/class-learning', {
      session: SESSIONS.teacher,
      query: { classId: 'c1' }
    })
    expect(learning.success).toBe(true)
    const student = learning.data.students.find((row) => row.studentId === 'u5')
    expect(student).toBeTruthy()
    expect(student.weakPoints).toContain('命题要素')
    const weak = student.weakPointDetails.find((item) => item.pointId === 'kp1')
    expect(weak).toBeTruthy()
    expect(weak.pointName).toBe('命题要素')
    expect(weak.bestScore).toBe(20)
    expect(student.answerDurationSeconds).toBeGreaterThanOrEqual(40)
    expect(student.materialDurationSeconds).toBe(50)
    expect(student.totalLearningSeconds).toBeGreaterThanOrEqual(90)
    expect(student.submittedCount).toBeGreaterThanOrEqual(2)
  })

  it('教师材料/练习列表返回状态文案与附件字段', () => {
    const materials = call('get', '/teacher/materials', {
      session: SESSIONS.teacher,
      query: { page: 1, size: 20 }
    })
    expect(materials.success).toBe(true)
    const material = materials.data.records.find((row) => row.id === 'm1')
    expect(material.fileName).toBe('指南讲解-命题要素.pdf')
    expect(material.fileFormat).toBe('pdf')
    expect(material.statusCode).toBe('PUBLISHED')
    expect(material.statusLabel).toBe('已发布')

    const exercises = call('get', '/teacher/exercises', {
      session: SESSIONS.teacher,
      query: { page: 1, size: 20 }
    })
    expect(exercises.success).toBe(true)
    const exercise = exercises.data.records.find((row) => row.id === 'e1')
    expect(exercise.statusCode).toBe('PUBLISHED')
    expect(exercise.statusLabel).toBe('已发布')
    expect(exercise.answerPublished ?? exercise.answersPublished).toBe(false)
  })

  it('题目引用统计返回 usageCount/message，删除题目也回传引用信息', () => {
    const usage = call('get', '/teacher/questions/usage', {
      session: SESSIONS.teacher,
      query: { questionId: 'q1' }
    })
    expect(usage.success).toBe(true)
    expect(usage.data.questionId).toBe('q1')
    expect(usage.data.usageCount).toBe(1)
    expect(usage.data.exerciseIds).toContain('e1')
    expect(usage.data.message).toContain('1 个练习任务')

    const removed = call('post', '/teacher/questions/delete', {
      session: SESSIONS.teacher,
      body: { id: 'q1' }
    })
    expect(removed.success).toBe(true)
    expect(removed.data.usageCount).toBe(1)
  })
})

describe('K4 指南解析与保存校验', () => {
  it('当前指南返回 current 标记，版本列表标记当前生效版本', () => {
    const current = call('get', '/guide/current', { session: null })
    expect(current.success).toBe(true)
    expect(current.data.current).toBe(true)
    expect(current.data.version).toBe('v1.2')
    expect(current.data.name).toContain('v1.2')

    const list = call('get', '/guide/list', { session: SESSIONS.annotator })
    expect(list.success).toBe(true)
    expect(list.data.currentVersion).toBe('v1.2')
    expect(list.data.versions.find((item) => item.version === 'v1.2').current).toBe(true)

    const adminList = call('get', '/admin/guide', { session: SESSIONS.admin })
    expect(adminList.success).toBe(true)
    expect(adminList.data.currentVersion).toBe('v1.2')
    expect(adminList.data.versions.find((item) => item.version === 'v1.2').current).toBe(true)
  })

  it('解析返回 parsedCount/errors/warnings/canSave；零标签时禁止保存', () => {
    const parsed = call('post', '/admin/guide/parse', {
      session: SESSIONS.admin,
      body: { fileId: 'f_guide' }
    })
    expect(parsed.success).toBe(true)
    expect(parsed.data.parsedCount).toBeGreaterThan(0)
    expect(parsed.data.canSave).toBe(true)
    expect(Array.isArray(parsed.data.errors)).toBe(true)
    expect(Array.isArray(parsed.data.warnings)).toBe(true)
    expect(parsed.data.content.nonProps.length).toBeGreaterThan(0)

    db.guide.parsedByVersion['v1.2'] = {
      nonProps: [], props: [], relations: [], diagramRules: { nodes: {}, edges: {}, legend: [] }
    }
    db.guide.parsed = {
      nonProps: [], props: [], relations: [], diagramRules: { nodes: {}, edges: {}, legend: [] }
    }
    const empty = call('post', '/admin/guide/parse', {
      session: SESSIONS.admin,
      body: { fileId: 'f_guide' }
    })
    expect(empty.success).toBe(true)
    expect(empty.data.parsedCount).toBe(0)
    expect(empty.data.canSave).toBe(false)
    expect(empty.data.errors.length).toBeGreaterThan(0)

    const rejected = call('post', '/admin/guide/import', {
      session: SESSIONS.admin,
      body: {
        version: 'v9.9',
        scope: '全部任务',
        content: { nonProps: [], props: [], relations: [], diagramRules: { nodes: {}, edges: {}, legend: [] } }
      }
    })
    expect(rejected.success).toBe(false)
    expect(rejected.message).toContain('没有可保存的指南标签')
  })
})

describe('安全与分页', () => {
  it('未登录访问 /file/:id 返回 401，登录后可获取文件流', () => {
    const denied = call('get', '/file/f1', { session: null })
    expect(denied.__mockRaw).toBe(true)
    expect(denied.status).toBe(401)

    db.uploadedFiles.f1 = {
      name: 'test.txt',
      bytes: new TextEncoder().encode('mock'),
      type: 'OTHER',
      uploadedAt: '2026-09-01 00:00:00'
    }
    const allowed = call('get', '/file/f1', { session: SESSIONS.annotator })
    expect(allowed.__mockRaw).toBe(true)
    expect(allowed.status).toBe(200)
  })

  it('分页 size 上限 100', () => {
    const accounts = call('get', '/admin/accounts', {
      session: SESSIONS.admin,
      query: { page: 1, size: 1000 }
    })
    expect(accounts.success).toBe(true)
    expect(accounts.data.size).toBe(100)

    const users = call('get', '/user/list', {
      session: SESSIONS.admin,
      query: { page: 1, size: 1000 }
    })
    expect(users.success).toBe(true)
    expect(users.data.size).toBe(100)
  })
})
