// 站内通知的展示辅助：兼容后端实体（notificationId/sentAt）
// 与接口文档 / Mock（id/time）两种字段命名。
import { modulePrefixes } from './nav'

export const NOTIFICATION_TYPES = {
  APPROVAL_RESULT: { label: '审批结果', tag: 'success' },
  APPLICATION_APPROVED: { label: '申请通过', tag: 'success' },
  APPLICATION_REJECTED: { label: '申请未通过', tag: 'danger' },
  APPLICATION_PENDING: { label: '待审批', tag: 'warning' },
  审批: { label: '待审批', tag: 'warning' },
  AUTO_COMPARE_FAILED: { label: '待批改', tag: 'warning' },
  TASK_PUBLISHED: { label: '任务发布', tag: 'primary' },
  TASK_REOPENED: { label: '任务重开', tag: 'warning' },
  TASK_RETURNED: { label: '退回修改', tag: 'warning' },
  SUBMISSION_RETURNED: { label: '提交退回', tag: 'warning' },
  DIAGRAM_RETURNED: { label: '图示退回', tag: 'warning' },
  TASK_CONFIRMED: { label: '最终确认', tag: 'success' },
  TEACHER_FEEDBACK: { label: '教师反馈', tag: 'primary' },
  EXPERT_REPLY: { label: '专家回复', tag: 'info' }
}

export const NOTIFICATION_LINK_PATTERN = /定位：(\/[^\s]+)/

const TASK_NOTICE_TYPES = new Set([
  'TASK_PUBLISHED',
  'TASK_REOPENED',
  'TASK_RETURNED',
  'SUBMISSION_RETURNED',
  'DIAGRAM_RETURNED'
])

function parseNotificationLink(content) {
  const matched = NOTIFICATION_LINK_PATTERN.exec(String(content || ''))
  if (!matched) return null
  let raw = matched[1].replace(/[。，；,;]+$/, '')
  const hashIndex = raw.indexOf('#')
  if (hashIndex >= 0) raw = raw.slice(0, hashIndex)
  const queryIndex = raw.indexOf('?')
  const pathPart = queryIndex >= 0 ? raw.slice(0, queryIndex) : raw
  const queryPart = queryIndex >= 0 ? raw.slice(queryIndex + 1) : ''
  let path = pathPart
  try {
    path = decodeURI(pathPart)
  } catch (e) {
    path = pathPart
  }
  const query = {}
  if (queryPart) {
    new URLSearchParams(queryPart).forEach((value, key) => {
      if (value !== '' && query[key] === undefined) query[key] = value
    })
  }
  return { path, query }
}

function buildTarget(path, query, label) {
  const target = { path, label }
  const entries = Object.entries(query || {}).filter(([, value]) => value != null && value !== '')
  if (entries.length) {
    target.query = Object.fromEntries(entries.map(([key, value]) => [key, String(value)]))
  }
  return target
}

function isPathAllowed(identity, path) {
  if (!path) return false
  if (['/', '/notifications', '/profile'].includes(path)) return true
  return modulePrefixes(identity).some((prefix) => path === prefix || path.startsWith(prefix))
}

function fallbackToRaw(identity, rawPath, query, fallbackLabel = '查看通知') {
  if (rawPath && isPathAllowed(identity, rawPath)) {
    return buildTarget(rawPath, query, '查看详情')
  }
  if (rawPath) return { path: '/notifications', label: fallbackLabel }
  return null
}

function annotatorTarget(taskId, documentId, label) {
  if (!taskId) return { path: '/annotate', label }
  const query = { taskId }
  if (documentId) query.documentId = documentId
  return buildTarget('/annotate', query, label)
}

function taskLabelFor(identity, type) {
  if (identity === 'ANNOTATOR') {
    if (type === 'TASK_PUBLISHED') return '去标注'
    if (type === 'TASK_REOPENED') return '继续标注'
    if (type === 'TASK_RETURNED' || type === 'SUBMISSION_RETURNED') return '修改并重新提交'
    if (type === 'DIAGRAM_RETURNED') return '修改图示'
    return '去标注'
  }
  if (identity === 'ARBITER') {
    if (type === 'DIAGRAM_RETURNED') return '去图示审查'
    return '去裁定'
  }
  if (identity === 'TASK_MANAGER') return '查看任务'
  return '查看通知'
}

/**
 * 角色感知的通知跳转目标：不直接跳原始深链，按身份与类型映射到
 * 当前角色可访问且导航可达的页面，返回 { path, query?, label } 或 null。
 */
export function resolveNotificationTarget(item, identity = '') {
  const type = String(item?.type || '')
  const parsed = parseNotificationLink(item?.content)
  const rawPath = parsed?.path || ''
  const parsedQuery = { ...(parsed?.query || {}) }
  for (const key of ['taskId', 'documentId', 'round']) {
    const value = item?.[key]
    if (value != null && value !== '' && parsedQuery[key] == null) parsedQuery[key] = String(value)
  }
  const taskId = parsedQuery.taskId || ''
  const documentId = parsedQuery.documentId || ''
  const round = parsedQuery.round || ''

  if (TASK_NOTICE_TYPES.has(type)) {
    if (identity === 'ANNOTATOR') {
      return annotatorTarget(taskId, documentId, taskLabelFor(identity, type))
    }
    if (identity === 'ARBITER') {
      const completeQuery = taskId && documentId ? { taskId, documentId } : {}
      if (type === 'DIAGRAM_RETURNED') {
        if (taskId && documentId) return buildTarget('/arbiter/review', completeQuery, '去图示审查')
        return buildTarget('/arbiter/decide', {}, '去裁定')
      }
      return buildTarget('/arbiter/decide', completeQuery, '去裁定')
    }
    if (identity === 'TASK_MANAGER') {
      return buildTarget('/task/list', taskId ? { taskId } : {}, '查看任务')
    }
    return fallbackToRaw(identity, rawPath, parsedQuery) || { path: '/notifications', label: '查看通知' }
  }

  if (type === 'EXPERT_REPLY') {
    if (identity === 'ARBITER') {
      const query = {}
      if (taskId) query.taskId = taskId
      if (documentId) query.documentId = documentId
      if (round) query.round = round
      return buildTarget('/arbiter/decide', query, '去裁定')
    }
    return { path: '/notifications', label: '查看通知' }
  }

  if (type === 'TASK_CONFIRMED') {
    if (identity === 'ARBITER') {
      const query = {}
      if (taskId) query.taskId = taskId
      if (documentId) query.documentId = documentId
      return buildTarget('/arbiter/final', query, '查看最终版本')
    }
    if (identity === 'ANNOTATOR') {
      return annotatorTarget(taskId, documentId, '查看最终版本')
    }
    if (identity === 'TASK_MANAGER') {
      return buildTarget('/task/list', taskId ? { taskId } : {}, '查看任务')
    }
    return fallbackToRaw(identity, rawPath, parsedQuery) || { path: '/notifications', label: '查看通知' }
  }

  if (type === 'TEACHER_FEEDBACK') {
    if (identity === 'STUDENT') return { path: '/student/records', label: '查看反馈' }
    if (identity === 'TEACHER') return { path: '/teacher/feedback', label: '查看反馈' }
    return fallbackToRaw(identity, rawPath, parsedQuery)
  }

  if (type === 'AUTO_COMPARE_FAILED') {
    if (!identity || identity === 'TEACHER') return { path: '/teacher/feedback', label: '去批改' }
    return fallbackToRaw(identity, rawPath, parsedQuery)
  }

  if (type === 'APPLICATION_PENDING' || type === '审批') {
    if (identity === 'ADMIN') return { path: '/admin/apply', label: '去审批' }
    if (identity === 'UNIT_ADMIN') return { path: '/unit-admin/applications', label: '去审批' }
    if (identity === 'TEACHING_ADMIN') return { path: '/teaching-admin/apply', label: '去审批' }
    return fallbackToRaw(identity, rawPath, parsedQuery)
  }

  if (rawPath) return fallbackToRaw(identity, rawPath, parsedQuery)
  return null
}

export function notificationTypeMeta(type) {
  if (!type) return { label: '通知', tag: 'info' }
  return NOTIFICATION_TYPES[type] || { label: type, tag: 'info' }
}

export function formatNotificationTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').replace(/\.\d+$/, '').slice(0, 16)
}

export function normalizeNotification(raw) {
  const n = raw || {}
  return {
    id: n.notificationId ?? n.id ?? '',
    content: n.content || '',
    type: n.type || '',
    time: formatNotificationTime(n.sentAt ?? n.time ?? n.createdAt),
    read: Boolean(n.read)
  }
}

export function normalizeNotificationPage(data) {
  if (Array.isArray(data)) {
    const records = data.map(normalizeNotification)
    return { records, total: records.length, page: 1, size: records.length }
  }
  const raw = data || {}
  const records = (raw.records || raw.list || []).map(normalizeNotification)
  const total = Number(raw.total)
  return {
    records,
    total: Number.isFinite(total) ? total : records.length,
    page: Number(raw.page) || 1,
    size: Number(raw.size) || records.length || 10
  }
}

// 未读数量：优先使用后端 total；若返回记录已覆盖 total（Mock 忽略 read 过滤），则按记录统计。
export async function fetchUnreadCount(api) {
  const data = await api.list({ read: false, page: 1, size: 100 }, { silent: true })
  const page = normalizeNotificationPage(data)
  return page.records.length === page.total
    ? page.records.filter((n) => !n.read).length
    : page.total
}

// 后端没有批量已读接口：循环拉取未读列表并逐条标记。
// 每次只取第 1 页，标完后重新拉取，避免分页偏移。
export async function markAllNotificationsRead(api, { maxRounds = 5, pageSize = 100 } = {}) {
  let marked = 0
  for (let round = 0; round < maxRounds; round += 1) {
    const data = await api.list({ read: false, page: 1, size: pageSize }, { silent: true })
    const page = normalizeNotificationPage(data)
    const unread = page.records.filter((n) => !n.read && n.id)
    if (!unread.length) break
    const results = await Promise.allSettled(
      unread.map((n) => api.read(n.id, { silent: true }))
    )
    marked += results.filter((r) => r.status === 'fulfilled').length
    // 不足一页说明已经处理完；满页则继续拉取下一批
    if (unread.length < pageSize) break
  }
  return marked
}
