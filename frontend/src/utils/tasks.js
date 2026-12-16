// 仲裁员相关页面的任务状态辅助，保证比对/裁定/审查/最终版本使用同一套轮次规则。
import { taskApi } from '../api'

const TASK_PAGE_SIZE = 100

/**
 * 工作台/选择页需要完整任务集，不能只取后端默认第一页（20 条）。
 * 逐页拉取到 total，避免“已确认 0 条”这类统计失真。
 */
export async function fetchAllMyTasks(config = {}) {
  const first = await taskApi.myTasks({ page: 1, size: TASK_PAGE_SIZE }, config)
  const tasks = Array.isArray(first?.tasks) ? [...first.tasks] : []
  const total = Number(first?.total ?? tasks.length)
  let page = 1
  while (tasks.length < total) {
    page += 1
    const next = await taskApi.myTasks({ page, size: TASK_PAGE_SIZE }, config)
    const rows = Array.isArray(next?.tasks) ? next.tasks : []
    if (!rows.length) break
    tasks.push(...rows)
    if (page >= 100) break
  }
  return { tasks, total }
}

// 仲裁员与标注员列表/工作台兜底隐藏已撤回任务（后端查询已排除，兼容旧数据/Mock）。
export function isHiddenForRole(task, identity) {
  if (!task) return false
  if (!['ARBITER', 'ANNOTATOR'].includes(identity)) return false
  return task.status === 'WITHDRAWN'
}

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
