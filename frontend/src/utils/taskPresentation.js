// 任务展示的统一 presenter：列表、首页、进度页都只消费这里的结果。
// 状态标签、阶段、当前轮次、我的提交、允许动作、倒计时开关只在这里推导，
// 页面不再各自根据 status/workflow 猜测轮次或按钮。

import { TASK_STATUS, TASK_STATUS_TAG } from './dict'
import { normalizeWorkflow } from './workflow'

export const ROUND_LABELS = {
  CUTTING: '切分',
  STRUCTURED: '结构化'
}

// 与后端 TaskAppService 的 mySubmissionStatus 保持一致
export const MY_SUBMISSION = {
  SUBMITTED: '已提交',
  NOT_SUBMITTED: '未提交',
  NO_ROUND: '无轮次'
}

const MY_SUBMISSION_TAG = {
  [MY_SUBMISSION.SUBMITTED]: 'success',
  [MY_SUBMISSION.NOT_SUBMITTED]: 'info',
  [MY_SUBMISSION.NO_ROUND]: 'info'
}

// 允许动作：与后端 AllowedActionResolver 对齐，前端只负责展示。
// 返回动作 key，页面按 key 渲染按钮，避免各页重复写状态判断。
const ACTIONS_BY_STATUS = {
  DRAFT: {
    TASK_MANAGER: ['publish', 'edit', 'delete']
  },
  PUBLISHED: {
    TASK_MANAGER: ['edit', 'progress', 'withdraw'],
    ANNOTATOR: ['annotate'],
    ARBITER: ['progress']
  },
  CUTTING_PENDING: {
    TASK_MANAGER: ['progress', 'reopen'],
    ANNOTATOR: ['submissionReadOnly'],
    ARBITER: ['compare', 'decide']
  },
  CUTTING_CONFIRMED: {
    TASK_MANAGER: ['progress', 'reopen'],
    ANNOTATOR: ['annotate'],
    ARBITER: ['unifiedCut', 'progress']
  },
  STRUCTURED_PENDING: {
    TASK_MANAGER: ['progress', 'reopen'],
    ANNOTATOR: ['submissionReadOnly'],
    ARBITER: ['compare', 'decide', 'final']
  },
  REOPENED: {
    TASK_MANAGER: ['progress'],
    ANNOTATOR: ['annotate'],
    ARBITER: ['decide']
  },
  CONFIRMED: {
    TASK_MANAGER: ['final', 'export'],
    ANNOTATOR: ['final'],
    ARBITER: ['final']
  },
  // 撤回后可以重新发布：重新发布会开启新轮，旧提交只读。
  WITHDRAWN: {
    TASK_MANAGER: ['republish', 'edit', 'delete', 'withdrawReason']
  }
}

export const ACTION_LABELS = {
  publish: '发布',
  republish: '重新发布',
  withdraw: '撤回',
  withdrawReason: '查看撤回原因',
  edit: '修改任务',
  delete: '删除',
  progress: '查看进度',
  reopen: '重开本轮',
  annotate: '进入标注',
  continueAnnotate: '继续标注',
  submissionReadOnly: '查看已提交',
  compare: '比对标注',
  decide: '去裁定',
  unifiedCut: '查看统一切分',
  final: '查看最终版本',
  export: '导出数据'
}

// 仲裁员只有存在待裁定轮次时才直接进入裁定页
const ARBITER_ACTIONABLE_STATUSES = ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED']

function parseTime(value) {
  if (value == null || value === '') return null
  if (typeof value === 'number') return Number.isFinite(value) ? value : null
  const text = String(value).trim()
  if (!text) return null
  const parsed = new Date(text.replace(' ', 'T'))
  if (!Number.isNaN(parsed.getTime())) return parsed.getTime()
  const fallback = new Date(text)
  return Number.isNaN(fallback.getTime()) ? null : fallback.getTime()
}

function isPastDeadline(deadline) {
  const at = parseTime(deadline)
  return at != null && Date.now() > at
}

function remainingText(deadline, now = Date.now()) {
  const at = parseTime(deadline)
  if (at == null) return '未设置截止时间'
  const diff = at - now
  const totalMinutes = Math.max(0, Math.floor(Math.abs(diff) / 60000))
  const days = Math.floor(totalMinutes / 1440)
  const hours = Math.floor((totalMinutes % 1440) / 60)
  const minutes = totalMinutes % 60
  const span = days > 0
    ? `${days} 天 ${hours} 小时`
    : (hours > 0 ? `${hours} 小时 ${minutes} 分` : `${minutes} 分`)
  return diff >= 0 ? `剩余 ${span}` : `已逾期 ${span}`
}

/** 后端未返回 currentRoundType 时的唯一回退点（兼容旧数据 / Mock）。 */
export function resolveRoundType(task) {
  if (!task) return null
  const explicit = String(task.currentRoundType || task.roundType || task.myRoundType || '').toUpperCase()
  if (explicit.includes('STRUCTURED')) return 'STRUCTURED'
  if (explicit.includes('CUTTING') || explicit === 'CUT') return 'CUTTING'
  const workflow = normalizeWorkflow(task.workflow)
  const status = task.status
  if (!workflow.cuttingRequired) return 'STRUCTURED'
  switch (status) {
    case 'CUTTING_CONFIRMED':
    case 'STRUCTURED_PENDING':
    case 'CONFIRMED':
      return 'STRUCTURED'
    case 'CUTTING_PENDING':
    case 'PUBLISHED':
      return 'CUTTING'
    case 'REOPENED':
      return task.reopenRoundType === 'STRUCTURED' ? 'STRUCTURED' : 'CUTTING'
    case 'WITHDRAWN':
    case 'DRAFT':
    default:
      return 'CUTTING'
  }
}

export function roundLabel(type, sequence) {
  if (!type) return '—'
  const label = ROUND_LABELS[type] || type
  return sequence ? `${label}第 ${sequence} 轮` : `${label}轮`
}

export function normalizeSubmissionStatus(raw) {
  if (raw === true) return MY_SUBMISSION.SUBMITTED
  if (raw === false) return MY_SUBMISSION.NOT_SUBMITTED
  if (raw == null || raw === '') return MY_SUBMISSION.NO_ROUND
  const text = String(raw).toUpperCase()
  if (['SUBMITTED', 'LOCKED'].includes(text)) return MY_SUBMISSION.SUBMITTED
  if (['NOT_SUBMITTED', 'PENDING', 'DRAFT', 'REOPENED', 'RETURNED'].includes(text)) {
    return MY_SUBMISSION.NOT_SUBMITTED
  }
  if (text === '无轮次' || text === 'NONE' || text === 'NO_ROUND') return MY_SUBMISSION.NO_ROUND
  if (text === '已提交') return MY_SUBMISSION.SUBMITTED
  if (text === '未提交') return MY_SUBMISSION.NOT_SUBMITTED
  return MY_SUBMISSION.NO_ROUND
}

export function documentsOf(task) {
  if (!task) return []
  const list = Array.isArray(task.documents) ? task.documents : []
  if (list.length) {
    return list.map((doc) => {
      if (typeof doc === 'string') return { id: doc, title: doc, caseNo: '' }
      return {
        id: doc.id || doc.documentId || '',
        title: doc.title || doc.name || doc.documentId || doc.id || '',
        caseNo: doc.caseNo || ''
      }
    }).filter((doc) => doc.id)
  }
  const ids = Array.isArray(task.documentIds) && task.documentIds.length
    ? task.documentIds
    : (task.documentId ? [task.documentId] : [])
  return ids.filter(Boolean).map((id) => ({ id, title: id, caseNo: '' }))
}

function statusLabelOf(task, workflow) {
  const status = task?.status
  const base = TASK_STATUS[status] || status || '—'
  // 直接结构化任务没有切分轮，CUTTING_CONFIRMED 不应显示成“切分已确认”
  if (!workflow.cuttingRequired && (status === 'CUTTING_CONFIRMED' || status === 'CUTTING_PENDING')) {
    return '结构化标注中'
  }
  return base
}

function statusTagOf(task, workflow) {
  const status = task?.status
  if (!workflow.cuttingRequired && (status === 'CUTTING_CONFIRMED' || status === 'CUTTING_PENDING')) {
    return 'warning'
  }
  return TASK_STATUS_TAG[status] || 'info'
}

function stageLabelOf(status, workflow) {
  switch (status) {
    case 'DRAFT': return '准备发布'
    case 'PUBLISHED': return workflow.cuttingRequired ? '切分阶段' : '结构化阶段'
    case 'CUTTING_PENDING': return '切分待裁定'
    case 'CUTTING_CONFIRMED': return workflow.cuttingRequired ? '结构化阶段' : '结构化标注中'
    case 'STRUCTURED_PENDING': return '结构化待裁定'
    case 'REOPENED': return '新一轮进行中'
    case 'WITHDRAWN': return '已撤回（历史只读）'
    case 'CONFIRMED': return '已完成'
    default: return '—'
  }
}

function allowedActionKeys(task, identity) {
  const table = ACTIONS_BY_STATUS[task?.status]
  if (!table) return []
  return table[identity] || []
}

function entryOf(task, identity, roundType, documents) {
  const documentId = documents[0]?.id || task.documentId || ''
  const query = { taskId: task.id, ...(documentId ? { documentId } : {}) }
  if (identity === 'ANNOTATOR') {
    if (['PUBLISHED', 'CUTTING_CONFIRMED', 'REOPENED'].includes(task.status)) {
      return {
        label: task.status === 'REOPENED' ? ACTION_LABELS.continueAnnotate : ACTION_LABELS.annotate,
        path: '/annotate',
        query
      }
    }
    if (task.status === 'CONFIRMED') return { label: ACTION_LABELS.final, path: '/task/progress', query: { taskId: task.id } }
    return { label: ACTION_LABELS.progress, path: '/task/progress', query: { taskId: task.id } }
  }
  if (identity === 'ARBITER') {
    // 只有存在可裁定/可处理轮次时才给裁定入口
    if (ARBITER_ACTIONABLE_STATUSES.includes(task.status) && roundType) {
      return { label: ACTION_LABELS.decide, path: '/arbiter/decide', query }
    }
    if (task.status === 'CONFIRMED') return { label: ACTION_LABELS.final, path: '/arbiter/final', query }
    return { label: ACTION_LABELS.progress, path: '/task/progress', query: { taskId: task.id } }
  }
  if (task.status === 'CONFIRMED') return { label: ACTION_LABELS.final, path: '/task/progress', query: { taskId: task.id } }
  return { label: ACTION_LABELS.progress, path: '/task/progress', query: { taskId: task.id } }
}

/**
 * 输入后端任务 DTO（列表行或详情），输出页面直接使用的展示模型。
 * @param {object} task 后端 DTO
 * @param {{identity?: string, now?: number}} options
 */
export function presentTask(task, options = {}) {
  if (!task) return null
  const identity = options.identity || ''
  const now = options.now || Date.now()
  const workflow = normalizeWorkflow(task.workflow)
  const documents = documentsOf(task)
  const roundType = resolveRoundType(task)
  const roundSequence = task.currentRoundSequence ?? null
  const submissionStatus = normalizeSubmissionStatus(task.mySubmissionStatus)
  // 后端未返回提交字段且没有任何轮次信息（旧数据/Mock）时显示占位符，避免误报“无轮次”
  const submissionKnown = task.mySubmissionStatus != null
    || task.currentRoundId != null
    || task.currentRoundType != null
  const submissionLabel = submissionKnown ? submissionStatus : '—'
  const showMySubmission = identity === 'ANNOTATOR'
  const actions = allowedActionKeys(task, identity)
  const status = task.status

  return {
    raw: task,
    id: task.id,
    name: task.name || '未命名任务',
    guide: task.guide || task.guideVersion || '',
    deadline: task.deadline || task.due || '',
    overdue: isPastDeadline(task.deadline || task.due),
    remainingText: remainingText(task.deadline || task.due, now),
    // 撤回/已确认任务不再显示倒计时
    showCountdown: !['WITHDRAWN', 'CONFIRMED'].includes(status),
    status,
    statusLabel: statusLabelOf(task, workflow),
    statusTag: statusTagOf(task, workflow),
    stageLabel: stageLabelOf(status, workflow),
    workflow,
    documents,
    documentText: documents.map((doc) => doc.title).filter(Boolean).join('、') || '—',
    documentCount: documents.length || 0,
    currentRoundType: roundType,
    currentRoundSequence: roundSequence,
    currentRoundId: task.currentRoundId || null,
    currentRoundLabel: roundLabel(roundType, roundSequence),
    mySubmissionStatus: submissionStatus,
    mySubmissionAt: task.mySubmissionAt || '',
    mySubmissionLabel: submissionLabel,
    mySubmissionTag: MY_SUBMISSION_TAG[submissionStatus] || 'info',
    showMySubmission,
    actions,
    hasAction: (key) => actions.includes(key),
    entry: entryOf(task, identity, roundType, documents)
  }
}

export function presentTasks(tasks, options = {}) {
  return (Array.isArray(tasks) ? tasks : []).map((task) => presentTask(task, options))
}

/**
 * 进度读模型：统一统计单位（文书 × 标注员），并兼容旧字段。
 */
export function presentProgress(progress) {
  if (!progress) return null
  const annotatorCount = progress.annotatorCount ?? (progress.annotators?.length || 0)
  const documentCount = progress.documentCount ?? 1
  const due = progress.due ?? documentCount * annotatorCount
  const submissionCount = progress.submissionCount ?? progress.submitted ?? 0
  const unsubmitted = progress.unsubmitted ?? Math.max(0, due - submissionCount)
  return {
    raw: progress,
    status: progress.status || null,
    currentRoundType: progress.currentRoundType || null,
    currentRoundSequence: progress.currentRoundSequence ?? null,
    currentRoundLabel: roundLabel(progress.currentRoundType, progress.currentRoundSequence),
    annotatorCount,
    documentCount,
    due,
    submissionCount,
    unsubmitted,
    confirmedDocumentCount: progress.confirmedDocumentCount ?? progress.confirmedCount ?? 0,
    pendingConflicts: progress.pendingConflicts ?? 0,
    adjudicatedConflicts: progress.adjudicatedConflicts ?? progress.conflictCount ?? 0,
    annotators: progress.annotators || [],
    documents: documentsOf(progress)
  }
}
