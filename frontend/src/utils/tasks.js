// 仲裁员相关页面的任务状态辅助，保证比对/裁定/审查/最终版本使用同一套轮次规则。

// 进入结构化轮之后的状态（与后端 roundOrder 的推导保持一致）
export const STRUCTURED_STATUSES = ['CUTTING_CONFIRMED', 'STRUCTURED_PENDING', 'CONFIRMED']

// 仲裁员可以处理（比对、裁定、审查、确认最终版本）的状态；
// 草稿、已发布但尚未开始标注、已撤回的任务不出现在任务选择列表中。
export const ARBITER_ACTIONABLE_STATUSES = [
  'CUTTING_PENDING',
  'CUTTING_CONFIRMED',
  'STRUCTURED_PENDING',
  'CONFIRMED',
  'REOPENED'
]

// 已经进入或完成裁定阶段的状态；草稿/已发布/已撤回不再请求冲突列表，避免无效轮次的错误提示。
export const CONFLICT_STAGE_STATUSES = [
  'CUTTING_PENDING',
  'CUTTING_CONFIRMED',
  'STRUCTURED_PENDING',
  'REOPENED',
  'CONFIRMED'
]

export function defaultRound(status) {
  return STRUCTURED_STATUSES.includes(status) ? 'STRUCTURED' : 'CUTTING'
}

export function isActionableTask(task) {
  return !!task && ARBITER_ACTIONABLE_STATUSES.includes(task.status)
}

export function actionableTasks(tasks) {
  return (Array.isArray(tasks) ? tasks : []).filter(isActionableTask)
}

// 任务详情/列表中的 documentId 必须与深链参数一致，避免把 A 文书的图示/裁定挂到 B 文书。
export function matchesDocument(task, documentId) {
  if (!task) return false
  if (!task.documentId) return true
  return task.documentId === documentId
}
