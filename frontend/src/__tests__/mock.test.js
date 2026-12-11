import { beforeEach, describe, expect, it, vi } from 'vitest'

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
})
