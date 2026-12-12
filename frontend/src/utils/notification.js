// 站内通知的展示辅助：兼容后端实体（notificationId/sentAt）
// 与接口文档 / Mock（id/time）两种字段命名。

export const NOTIFICATION_TYPES = {
  APPROVAL_RESULT: { label: '审批结果', tag: 'success' },
  APPLICATION_APPROVED: { label: '申请通过', tag: 'success' },
  APPLICATION_REJECTED: { label: '申请未通过', tag: 'danger' },
  APPLICATION_PENDING: { label: '待审批', tag: 'warning' },
  审批: { label: '待审批', tag: 'warning' },
  AUTO_COMPARE_FAILED: { label: '待批改', tag: 'warning' },
  TASK_PUBLISHED: { label: '任务发布', tag: 'primary' },
  TASK_RETURNED: { label: '退回修改', tag: 'warning' },
  TEACHER_FEEDBACK: { label: '教师反馈', tag: 'primary' },
  EXPERT_REPLY: { label: '专家回复', tag: 'info' }
}

export const NOTIFICATION_LINK_PATTERN = /定位：(\/[^\s]+)/

export function resolveNotificationTarget(item, identity = '') {
  const matched = NOTIFICATION_LINK_PATTERN.exec(String(item?.content || ''))
  if (matched) return { path: matched[1], label: '去处理', inline: true }
  const type = item?.type || ''
  if (type === 'EXPERT_REPLY') return { path: '/arbiter/decide', label: '去裁定' }
  if (type === 'TEACHER_FEEDBACK') return { path: '/student/records', label: '查看反馈' }
  if (type === 'AUTO_COMPARE_FAILED') return { path: '/teacher/feedback', label: '去批改' }
  if (type === 'TASK_PUBLISHED' || type === 'TASK_RETURNED') {
    return identity === 'TASK_MANAGER'
      ? { path: '/task/list', label: '查看任务' }
      : { path: '/annotate', label: '去标注' }
  }
  if (type === 'APPLICATION_PENDING' || type === '审批') {
    if (identity === 'TEACHING_ADMIN') return { path: '/teaching-admin/apply', label: '去审批' }
    if (identity === 'ADMIN') return { path: '/admin/apply', label: '去审批' }
  }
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
