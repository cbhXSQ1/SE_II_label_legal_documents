import { MY_SUBMISSION } from '@/utils/taskPresentation'

export const ANNOTATOR_ANNOTATING_PHASES = ['CUTTING_ANNOTATING', 'STRUCTURED_ANNOTATING']
export const ANNOTATOR_SUBMITTED_WAITING_PHASES = [
  'CUTTING_ARBITRATING',
  'STRUCTURED_ARBITRATING',
  'DIAGRAM_REVIEW_PENDING',
  'FINAL_CONFIRM_PENDING'
]
export const MANAGER_ACTIVE_STATUSES = [
  'PUBLISHED',
  'CUTTING_PENDING',
  'CUTTING_CONFIRMED',
  'STRUCTURED_PENDING',
  'REOPENED'
]
const MANAGER_PENDING_STATUSES = ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED']

export function annotatorReturnedOf(row) {
  if (!row) return false
  if (row.mySubmissionStatus === MY_SUBMISSION.RETURNED) return true
  return row.returned && row.mySubmissionStatus !== MY_SUBMISSION.SUBMITTED
}

export function isAnnotatorTodoRow(row) {
  if (!row || !ANNOTATOR_ANNOTATING_PHASES.includes(row.phase)) return false
  return annotatorReturnedOf(row) || row.mySubmissionStatus !== MY_SUBMISSION.SUBMITTED
}

export function isAnnotatorSubmittedWaitingRow(row) {
  return !!row
    && row.mySubmissionStatus === MY_SUBMISSION.SUBMITTED
    && ANNOTATOR_SUBMITTED_WAITING_PHASES.includes(row.phase)
}

export function isAnnotatorOverdueRow(row) {
  if (!row) return false
  return !!row.overdue && row.phase !== 'CONFIRMED' && row.phase !== 'WITHDRAWN'
}

export function isConfirmedRow(row) {
  return !!row && (row.phase === 'CONFIRMED' || (!row.phase && row.status === 'CONFIRMED'))
}

export function isArbiterTodoRow(row) {
  if (!row) return false
  return row.pendingArbitration === true
    || row.pendingDiagramReview === true
    || row.pendingFinalConfirm === true
}

export function isArbiterWaitingRow(row) {
  if (!row) return false
  if (['CONFIRMED', 'WITHDRAWN', 'DRAFT'].includes(row.phase)) return false
  if (['CONFIRMED', 'WITHDRAWN', 'DRAFT'].includes(row.status)) return false
  return !isArbiterTodoRow(row)
}

// 任务归属判定：/task/my 对仲裁员返回“仲裁员或最终审查人”的并集，
// 各页面需按当前账号进一步拆分职责；缺少归属字段的旧数据/Mock 保持原行为。
function rawTaskOf(row) {
  if (!row || typeof row !== 'object') return null
  return row.raw && typeof row.raw === 'object' ? row.raw : row
}

function hasAccountId(value) {
  return value != null && String(value).trim() !== ''
}

export function isOwnArbiter(row, accountId) {
  const raw = rawTaskOf(row)
  if (!raw) return false
  if (!hasAccountId(raw.arbiterId)) return true
  return String(raw.arbiterId) === String(accountId ?? '')
}

export function isOwnFinalReviewer(row, accountId) {
  const raw = rawTaskOf(row)
  if (!raw) return false
  const reviewerId = hasAccountId(raw.finalReviewerId) ? raw.finalReviewerId : raw.arbiterId
  if (!hasAccountId(reviewerId)) return true
  return String(reviewerId) === String(accountId ?? '')
}

export function isManagerActiveRow(row) {
  return !!row && MANAGER_ACTIVE_STATUSES.includes(row.status)
}

export function isManagerTodoRow(row) {
  if (!row) return false
  if (row.status === 'DRAFT') return true
  if (row.overdue && MANAGER_ACTIVE_STATUSES.includes(row.status)) return true
  return MANAGER_PENDING_STATUSES.includes(row.status)
}

export function isManagerConfirmedRow(row) {
  return !!row && row.status === 'CONFIRMED'
}

export function isWithdrawnRow(row) {
  return !!row && (row.status === 'WITHDRAWN' || row.phase === 'WITHDRAWN')
}

// TaskProgressView 选择任务列表支持的工作台语义筛选（通过 ?preset=... 传入）
export const PROGRESS_PRESETS = Object.freeze({
  'annotator-todo': { label: '待标注任务', match: isAnnotatorTodoRow },
  'annotator-submitted': { label: '已提交，等待处理', match: isAnnotatorSubmittedWaitingRow },
  'annotator-confirmed': { label: '已完成（已确认）任务', match: isConfirmedRow },
  'annotator-overdue': { label: '已逾期任务', match: isAnnotatorOverdueRow },
  'arbiter-todo': { label: '待我处理（待裁定 / 待图示审查 / 待最终确认）', match: isArbiterTodoRow },
  'arbiter-waiting': { label: '未结项任务（等待标注员提交）', match: isArbiterWaitingRow },
  'arbiter-confirmed': { label: '已确认任务', match: isConfirmedRow },
  'manager-active': { label: '进行中任务', match: isManagerActiveRow },
  'manager-todo': { label: '待办任务（草稿 / 逾期 / 待处理）', match: isManagerTodoRow },
  'manager-confirmed': { label: '已确认任务', match: isManagerConfirmedRow },
  'manager-withdrawn': { label: '已撤回任务', match: isWithdrawnRow }
})

// TaskListView 支持的工作台语义筛选（?preset=...）
export const TASK_LIST_PRESETS = Object.freeze({
  'manager-active': PROGRESS_PRESETS['manager-active'],
  'manager-todo': PROGRESS_PRESETS['manager-todo'],
  'manager-confirmed': PROGRESS_PRESETS['manager-confirmed'],
  'manager-withdrawn': PROGRESS_PRESETS['manager-withdrawn']
})
