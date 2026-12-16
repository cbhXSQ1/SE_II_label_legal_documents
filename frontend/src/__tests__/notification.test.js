import { describe, expect, it } from 'vitest'
import {
  notificationTypeMeta,
  resolveNotificationTarget
} from '@/utils/notification'
import { navFor } from '@/utils/nav'

describe('notification resolver', () => {
  it('保留审批与无参数任务通知的兼容映射', () => {
    expect(resolveNotificationTarget({ type: '审批', content: '等待审批' }, 'ADMIN')).toEqual({
      path: '/admin/apply',
      label: '去审批'
    })
    expect(resolveNotificationTarget({ type: 'APPLICATION_PENDING', content: '等待审批' }, 'UNIT_ADMIN')).toEqual({
      path: '/unit-admin/applications',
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

  it('任务类通知按角色映射到可达页面并保留参数', () => {
    const content = '任务《合同标注》已发布。定位：/task/progress?taskId=T1&documentId=D1'
    expect(resolveNotificationTarget({ type: 'TASK_PUBLISHED', content }, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '去标注'
    })
    expect(resolveNotificationTarget({ type: 'TASK_PUBLISHED', content }, 'ARBITER')).toEqual({
      path: '/arbiter/decide',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '去裁定'
    })
    expect(resolveNotificationTarget({ type: 'TASK_PUBLISHED', content }, 'TASK_MANAGER')).toEqual({
      path: '/task/list',
      query: { taskId: 'T1' },
      label: '查看任务'
    })

    // 只有 taskId 时：标注员可进入标注页由页面自动补文书；仲裁员返回裁定入口
    const taskOnly = '任务已重开。定位：/task/progress?taskId=T1'
    expect(resolveNotificationTarget({ type: 'TASK_REOPENED', content: taskOnly }, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      query: { taskId: 'T1' },
      label: '继续标注'
    })
    expect(resolveNotificationTarget({ type: 'TASK_REOPENED', content: taskOnly }, 'ARBITER')).toEqual({
      path: '/arbiter/decide',
      label: '去裁定'
    })

    const returnedContent = '提交被退回修改。定位：/annotate?taskId=T1&documentId=D1'
    expect(resolveNotificationTarget({ type: 'TASK_RETURNED', content: returnedContent }, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '修改并重新提交'
    })
    expect(resolveNotificationTarget({ type: 'SUBMISSION_RETURNED', content: returnedContent }, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '修改并重新提交'
    })
    expect(resolveNotificationTarget({ type: 'DIAGRAM_RETURNED', content: returnedContent }, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '修改图示'
    })
    expect(resolveNotificationTarget({ type: 'DIAGRAM_RETURNED', content: returnedContent }, 'ARBITER')).toEqual({
      path: '/arbiter/review',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '去图示审查'
    })
  })

  it('最终确认通知按角色跳转', () => {
    const content = '任务《合同标注》已最终确认。定位：/task/progress?taskId=T1&documentId=D1'
    const item = { type: 'TASK_CONFIRMED', content }
    expect(resolveNotificationTarget(item, 'ARBITER')).toEqual({
      path: '/arbiter/final',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '查看最终版本'
    })
    expect(resolveNotificationTarget(item, 'ANNOTATOR')).toEqual({
      path: '/annotate',
      query: { taskId: 'T1', documentId: 'D1' },
      label: '查看最终版本'
    })
    expect(resolveNotificationTarget(item, 'TASK_MANAGER')).toEqual({
      path: '/task/list',
      query: { taskId: 'T1' },
      label: '查看任务'
    })
  })

  it('专家回复通知仅仲裁员可达，其他身份回到通知中心', () => {
    const content = '专家已回复问题。定位：/arbiter/decide?taskId=T1&documentId=D1&round=STRUCTURED'
    expect(resolveNotificationTarget({ type: 'EXPERT_REPLY', content }, 'ARBITER')).toEqual({
      path: '/arbiter/decide',
      query: { taskId: 'T1', documentId: 'D1', round: 'STRUCTURED' },
      label: '去裁定'
    })
    expect(resolveNotificationTarget({ type: 'EXPERT_REPLY', content }, 'ANNOTATOR')).toEqual({
      path: '/notifications',
      label: '查看通知'
    })
  })

  it('教学类通知按学生/教师映射', () => {
    expect(resolveNotificationTarget({ type: 'TEACHER_FEEDBACK', content: '教师反馈' }, 'STUDENT')).toEqual({
      path: '/student/records',
      label: '查看反馈'
    })
    expect(resolveNotificationTarget({ type: 'TEACHER_FEEDBACK', content: '学生反馈' }, 'TEACHER')).toEqual({
      path: '/teacher/feedback',
      label: '查看反馈'
    })
    expect(resolveNotificationTarget({ type: 'AUTO_COMPARE_FAILED', content: '自动比较失败' }, 'TEACHER')).toEqual({
      path: '/teacher/feedback',
      label: '去批改'
    })
  })

  it('通用兜底只允许当前身份模块前缀内的原始路径，否则回通知中心', () => {
    expect(resolveNotificationTarget({
      type: 'SYSTEM_NOTICE',
      content: '查看详情。定位：/teacher/feedback?tab=1'
    }, 'TEACHER')).toEqual({
      path: '/teacher/feedback',
      query: { tab: '1' },
      label: '查看详情'
    })
    expect(resolveNotificationTarget({
      type: 'SYSTEM_NOTICE',
      content: '查看详情。定位：/task/progress?taskId=T1'
    }, 'TEACHER')).toEqual({
      path: '/notifications',
      label: '查看通知'
    })
    expect(resolveNotificationTarget({ type: 'SYSTEM_NOTICE', content: '没有定位链接' }, 'TEACHER')).toBeNull()
  })

  it('补全通知类型元数据', () => {
    expect(notificationTypeMeta('TASK_REOPENED').label).toBe('任务重开')
    expect(notificationTypeMeta('DIAGRAM_RETURNED').label).toBe('图示退回')
    expect(notificationTypeMeta('TASK_RETURNED').label).toBe('退回修改')
    expect(notificationTypeMeta('SUBMISSION_RETURNED').label).toBe('提交退回')
    expect(notificationTypeMeta('TASK_CONFIRMED').label).toBe('最终确认')
  })
})

describe('导航信息架构', () => {
  const roles = ['ADMIN', 'UNIT_ADMIN', 'TEACHING_ADMIN', 'TASK_MANAGER', 'ANNOTATOR', 'ARBITER', 'EXPERT', 'TEACHER', 'STUDENT']

  it('所有角色首项为工作台并包含我的通知与统一公共资源', () => {
    for (const role of roles) {
      const items = navFor(role)
      expect(items[0]).toEqual({ path: '/', title: '工作台' })
      expect(items.some((item) => item.path === '/notifications' && item.title === '我的通知')).toBe(true)
      expect(items.some((item) => item.title === '资料阅读')).toBe(true)
      expect(items.some((item) => item.title === '疑难问题文档')).toBe(true)
      expect(items.some((item) => item.title === 'AI对话记录')).toBe(true)
      expect(items.some((item) => item.title === 'AI供应商')).toBe(role === 'ADMIN')
    }
  })

  it('任务管理/标注员/仲裁员导航无重复入口', () => {
    const manager = navFor('TASK_MANAGER')
    expect(manager.find((item) => item.path === '/task/list')?.title).toBe('全部任务')
    expect(manager.some((item) => item.path === '/task/progress')).toBe(false)

    const annotator = navFor('ANNOTATOR')
    expect(annotator.find((item) => item.path === '/annotate')?.title).toBe('标注任务')
    expect(annotator.filter((item) => item.path === '/' || item.path === '/annotate').length).toBe(2)

    const arbiter = navFor('ARBITER')
    expect(arbiter.find((item) => item.path === '/arbiter/decide')?.title).toBe('裁定任务')
    expect(arbiter.some((item) => item.path === '/arbiter/review' && item.title === '图示审查')).toBe(true)
    expect(arbiter.some((item) => item.path === '/arbiter/final' && item.title === '最终确认')).toBe(true)
  })
})
