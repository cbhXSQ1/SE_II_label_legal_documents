import { beforeEach, describe, expect, it, vi } from 'vitest'
import { resolveNotificationTarget } from '@/utils/notification'

let db
let handlers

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
  session = { accountId: 'u3', identity: 'ANNOTATOR', name: '刘标注' },
  headers = { Authorization: 't' }
} = {}) {
  db.session = { ...session, credential: 't' }
  const handler = handlers.matchRoute(method, url)
  if (!handler) throw new Error('route not found: ' + method + ' ' + url)
  return handler({ db, headers, body, params, query })
}

beforeEach(async () => {
  await loadMock()
})

describe('mock 鉴权与新增契约', () => {
  it('申请结果查询按申请编号返回', () => {
    const result = call('get', '/auth/application', { query: { applicationId: 'ap1' } })
    expect(result.success).toBe(true)
    expect(result.data.applicationId).toBe('ap1')
    expect(result.data.status).toBe('PENDING')
  })

  it('申请结果查询按账号返回最新记录（姓名/账号脱敏）', () => {
    const result = call('get', '/auth/application', { query: { account: 'T002' } })
    expect(result.success).toBe(true)
    expect(result.data.name).toBe('吴**')
    expect(result.data.account).toBe('T***2')
    expect(result.data.unit).toBeUndefined()
    expect(result.data.reason).toBeUndefined()
  })

  it('教师班级返回 classId 供发布选择', () => {
    const result = call('get', '/teacher/classes', {
      session: { accountId: 'u2', identity: 'TEACHER', name: '赵老师' }
    })
    expect(result.success).toBe(true)
    expect(result.data[0].classId).toBeTruthy()
  })

  it('标注员不能读取非本人任务', () => {
    const result = call('get', '/annotation/load', {
      session: { accountId: 'u5', identity: 'ANNOTATOR', name: '张三' },
      params: { taskId: 'T1' },
      query: { taskId: 'T1', documentId: 'D1' }
    })
    expect(result.success).toBe(false)
    expect(result.message).toContain('标注员')
  })

  it('学生不能读取他人作答详情', () => {
    db.answers.push({ id: 'other-answer', studentId: 'u9', exerciseId: 'e1', differences: [], items: [] })
    const denied = call('get', '/student/answer/other-answer', {
      session: { accountId: 'u5', identity: 'STUDENT', name: '张三' },
      params: { id: 'other-answer' }
    })
    expect(denied.success).toBe(false)
    expect(denied.message).toContain('作答')
  })

  it('已引用文书删除后从列表隐藏', () => {
    const manager = { accountId: 'u8', identity: 'TASK_MANAGER', name: '钱任务' }
    const before = call('get', '/document/list', {
      session: manager,
      query: { page: 1, size: 50 }
    })
    expect(before.success).toBe(true)
    const target = before.data.records.find((doc) => doc.taskId)
    expect(target).toBeTruthy()

    const archived = call('post', `/document/${target.id}/delete`, {
      session: manager,
      params: { id: target.id },
      body: { reason: '测试作废' }
    })
    expect(archived.success).toBe(true)

    const after = call('get', '/document/list', {
      session: manager,
      query: { page: 1, size: 50 }
    })
    expect(after.data.records.some((doc) => doc.id === target.id)).toBe(false)
  })

  it('任务管理者与系统管理员可只读查看图示审查所需标注与审查记录', () => {
    const manager = { accountId: 'u8', identity: 'TASK_MANAGER', name: '钱任务' }
    const admin = { accountId: 'u1', identity: 'ADMIN', name: '李管理' }
    for (const session of [manager, admin]) {
      const loaded = call('get', '/annotation/load', {
        session,
        params: { taskId: 'T2', documentId: 'D4' },
        query: { taskId: 'T2', documentId: 'D4' }
      })
      expect(loaded.success).toBe(true)
      expect(loaded.data.diagramId).toBeTruthy()

      const reviews = call('get', '/adjudication/diagram-reviews', {
        session,
        query: { taskId: 'T2', documentId: 'D4' }
      })
      expect(reviews.success).toBe(true)
      expect(Array.isArray(reviews.data.records)).toBe(true)
    }
  })

  it('学生学习材料同时返回知识点名称，避免只展示原始 ID', () => {
    const student = { accountId: 'u5', identity: 'STUDENT', name: '张三' }
    const res = call('get', '/student/materials', { session: student })
    expect(res.success).toBe(true)
    expect(res.data.materials[0].points).toEqual(['kp1'])
    expect(res.data.materials[0].pointNames).toEqual(['命题要素'])
  })

  it('通知直达映射覆盖审批与任务通知类型', () => {
    expect(resolveNotificationTarget({ type: '审批', content: '等待审批' }, 'ADMIN')).toEqual({
      path: '/admin/apply',
      label: '去审批'
    })
    expect(resolveNotificationTarget({ type: 'APPLICATION_PENDING', content: '等待审批' }, 'TEACHING_ADMIN')).toEqual({
      path: '/teaching-admin/apply',
      label: '去审批'
    })
    expect(resolveNotificationTarget({ type: 'TASK_PUBLISHED', content: '新任务已发布' }, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      label: '去标注'
    })
  })

  it('仲裁员可查看提交图示、实时裁定图示并保存调整结果', () => {
    const arbiter = { accountId: 'u6', identity: 'ARBITER', name: '王仲裁' }
    const conflicts = call('get', '/adjudication/interval-conflicts', {
      session: arbiter,
      query: { taskId: 'T2', documentId: 'D4', round: 'STRUCTURED' }
    })
    expect(conflicts.success).toBe(true)
    expect(Array.isArray(conflicts.data.pairAgreements)).toBe(true)
    expect(conflicts.data.pairAgreements.length).toBe(1)

    const subs = call('get', '/adjudication/submission-diagrams', {
      session: arbiter,
      query: { taskId: 'T2', documentId: 'D4', round: 'STRUCTURED' }
    })
    expect(subs.success).toBe(true)
    expect(subs.data.length).toBeGreaterThanOrEqual(2)
    expect(subs.data[0].diagramJson).toBeTruthy()

    const resolved = call('get', '/adjudication/resolved-diagram', {
      session: arbiter,
      query: { taskId: 'T2', documentId: 'D4', round: 'STRUCTURED' }
    })
    expect(resolved.success).toBe(true)
    expect(resolved.data.diagram.length).toBeGreaterThan(0)

    const edited = JSON.parse(JSON.stringify(resolved.data.diagram))
    edited[0].title = '仲裁员调整后图示'
    const saved = call('post', '/adjudication/arbiter-diagram', {
      session: arbiter,
      body: { taskId: 'T2', documentId: 'D4', round: 'STRUCTURED', diagram: edited }
    })
    expect(saved.success).toBe(true)

    const reloaded = call('get', '/adjudication/resolved-diagram', {
      session: arbiter,
      query: { taskId: 'T2', documentId: 'D4', round: 'STRUCTURED' }
    })
    expect(reloaded.data.diagram[0].title).toBe('仲裁员调整后图示')
  })

  it('创建普通标注任务超过 1 份文书时被拦截', () => {
    const manager = { accountId: 'u8', identity: 'TASK_MANAGER', name: '钱任务' }
    const res = call('post', '/task/create', {
      session: manager,
      body: {
        name: '多文书测试',
        documentIds: ['D1', 'D2'],
        annotatorIds: ['u3', 'u4'],
        arbiterId: 'u6',
        deadline: '2027-06-30 23:59:00'
      }
    })
    expect(res.success).toBe(false)
    expect(res.message).toContain('1 份文书')
  })
})
