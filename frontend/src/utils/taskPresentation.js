// 任务展示的统一 presenter：列表、首页、进度页都只消费这里的结果。
// 状态标签、阶段、当前轮次、我的提交、允许动作、倒计时开关只在这里推导，
// 页面不再各自根据 status/workflow 猜测轮次或按钮。

import { TASK_STATUS, TASK_STATUS_TAG } from './dict'
import { normalizeWorkflow } from './workflow'

export const ROUND_LABELS = {
  CUTTING: '切分',
  STRUCTURED: '标注'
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
  const roundSubmitted = task?.roundSubmitted === true
  if (roundSubmitted && status === 'STRUCTURED_PENDING') return '标注已提交'
  if (roundSubmitted && status === 'CUTTING_PENDING') return '切分已提交'
  const base = TASK_STATUS[status] || status || '—'
  // 直接标注任务没有切分轮，CUTTING_CONFIRMED 不应显示成“切分已确认”
  if (!workflow.cuttingRequired && (status === 'CUTTING_CONFIRMED' || status === 'CUTTING_PENDING')) {
    return '标注中'
  }
  return base
}

function statusTagOf(task, workflow) {
  const status = task?.status
  if (task?.roundSubmitted === true && (status === 'STRUCTURED_PENDING' || status === 'CUTTING_PENDING')) {
    return 'success'
  }
  if (!workflow.cuttingRequired && (status === 'CUTTING_CONFIRMED' || status === 'CUTTING_PENDING')) {
    return 'warning'
  }
  return TASK_STATUS_TAG[status] || 'info'
}

function stageLabelOf(status, workflow, roundSubmitted = false) {
  switch (status) {
    case 'DRAFT': return '准备发布'
    case 'PUBLISHED': return workflow.cuttingRequired ? '切分阶段' : '标注阶段'
    case 'CUTTING_PENDING': return roundSubmitted ? '待标注' : '切分待裁定'
    case 'CUTTING_CONFIRMED': return workflow.cuttingRequired ? '标注阶段' : '标注中'
    case 'STRUCTURED_PENDING': return roundSubmitted ? '待最终确认' : '标注待裁定'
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
    if (task.status === 'CONFIRMED') return { label: ACTION_LABELS.final, path: '/annotate', query }
    return { label: ACTION_LABELS.progress, path: '/task/progress', query: { taskId: task.id } }
  }
  if (identity === 'ARBITER') {
    if (task.status === 'CONFIRMED') return { label: ACTION_LABELS.final, path: '/arbiter/final', query }
    if (task.status === 'STRUCTURED_PENDING' && task.roundSubmitted === true) {
      return { label: '去确认', path: '/arbiter/final', query }
    }
    // 新后端显式下发 pendingArbitration：仅当前轮全员已提交且本轮裁定未提交时为待裁定。
    if (typeof task.pendingArbitration === 'boolean') {
      if (task.pendingArbitration) {
        return { label: ACTION_LABELS.decide, path: '/arbiter/decide', query }
      }
      return { label: ACTION_LABELS.progress, path: '/task/progress', query: { taskId: task.id } }
    }
    // 兼容旧后端/Mock：只有存在可裁定/可处理轮次时才给裁定入口
    if (ARBITER_ACTIONABLE_STATUSES.includes(task.status) && roundType) {
      return { label: ACTION_LABELS.decide, path: '/arbiter/decide', query }
    }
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
  const roundSubmitted = task.roundSubmitted === true
  const annotatorsSubmitted = task.annotatorsSubmitted === true
  const pendingArbitration = typeof task.pendingArbitration === 'boolean'
    ? task.pendingArbitration
    : ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED'].includes(task.status)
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
    stageLabel: stageLabelOf(status, workflow, roundSubmitted),
    roundSubmitted,
    annotatorsSubmitted,
    pendingArbitration,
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
    nextStep: nextStepOf(task, identity),
    entry: entryOf(task, identity, roundType, documents)
  }
}

export function presentTasks(tasks, options = {}) {
  return (Array.isArray(tasks) ? tasks : []).map((task) => presentTask(task, options))
}

/**
 * 当前角色在这条任务上的“下一步”。
 * 只做展示与跳转建议，不改变后端状态判断；任务详情/工作台统一消费。
 * @returns {{text: string, actionLabel: string, path: string, query: object}|null}
 */
export function nextStepOf(task, identity = '') {
  if (!task) return null
  const status = task.status
  const workflow = normalizeWorkflow(task.workflow)
  const documents = documentsOf(task)
  const documentId = documents[0]?.id || task.documentId || ''
  const query = { taskId: task.id, ...(documentId ? { documentId } : {}) }
  const roundType = resolveRoundType(task)
  const roundName = roundType === 'STRUCTURED' ? '标注' : '切分'
  const submission = normalizeSubmissionStatus(task.mySubmissionStatus)
  const progress = { actionLabel: ACTION_LABELS.progress, path: '/task/progress', query: { taskId: task.id } }

  if (identity === 'ANNOTATOR') {
    if (status === 'REOPENED') {
      return {
        text: '本轮已重开，请继续完成标注并重新提交',
        actionLabel: ACTION_LABELS.continueAnnotate,
        path: '/annotate',
        query
      }
    }
    if (['PUBLISHED', 'CUTTING_CONFIRMED'].includes(status) && submission !== MY_SUBMISSION.SUBMITTED) {
      return {
        text: status === 'CUTTING_CONFIRMED' && workflow.cuttingRequired
          ? '切分已统一，请按统一切分提交标注和图示'
          : `${roundName}轮待你提交，请完成标注后提交`,
        actionLabel: ACTION_LABELS.annotate,
        path: '/annotate',
        query
      }
    }
    if (['PUBLISHED', 'CUTTING_CONFIRMED'].includes(status) && submission === MY_SUBMISSION.SUBMITTED) {
      return { text: '本轮已提交，等待其他标注员或仲裁员处理', actionLabel: ACTION_LABELS.submissionReadOnly, path: '/annotate', query }
    }
    if (status === 'CONFIRMED') {
      return { text: '任务已确认，可查看最终版本', actionLabel: ACTION_LABELS.final, path: '/annotate', query }
    }
    if (['CUTTING_PENDING', 'STRUCTURED_PENDING'].includes(status)) {
      return { text: '本轮已提交，等待仲裁员处理，当前只读', actionLabel: ACTION_LABELS.submissionReadOnly, path: '/annotate', query }
    }
    if (status === 'WITHDRAWN') {
      return { text: '任务已撤回，无需继续标注', actionLabel: '查看任务', path: '/task/progress', query: { taskId: task.id } }
    }
    return { text: '任务尚未开放标注，请稍后再看', ...progress }
  }

  if (identity === 'ARBITER') {
    const pendingKnown = typeof task.pendingArbitration === 'boolean'
    const pendingArbitration = pendingKnown
      ? task.pendingArbitration
      : ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED'].includes(status)
    if (status === 'STRUCTURED_PENDING' && task.roundSubmitted === true) {
      return {
        text: '标注轮裁定已提交，可进行图示审查并确认最终版本',
        actionLabel: '去确认',
        path: '/arbiter/final',
        query
      }
    }
    if (pendingArbitration) {
      return { text: `${roundName}轮所有标注员已提交，存在待处理冲突，请逐条裁定`, actionLabel: ACTION_LABELS.decide, path: '/arbiter/decide', query }
    }
    if (pendingKnown && ['CUTTING_PENDING', 'STRUCTURED_PENDING', 'REOPENED'].includes(status)) {
      return { text: '当前轮次标注员尚未全部提交，属于未结项任务，等待标注完成', ...progress }
    }
    if (status === 'CUTTING_CONFIRMED') {
      return { text: '切分已统一，等待标注员提交标注和图示', ...progress }
    }
    if (status === 'CONFIRMED') {
      return { text: '任务已确认，可查看最终版本与审查记录', actionLabel: ACTION_LABELS.final, path: '/arbiter/final', query }
    }
    return { text: '任务尚未进入裁定阶段', ...progress }
  }

  if (identity === 'TASK_MANAGER') {
    if (status === 'DRAFT') {
      return { text: '任务仍是草稿，发布后标注员才能看到', actionLabel: '去发布', path: '/task/list', query: { taskId: task.id } }
    }
    if (status === 'PUBLISHED') {
      return { text: '任务已发布，等待标注员提交本轮标注' }
    }
    if (status === 'REOPENED') {
      return { text: '任务已重开，请按当前轮次继续提交或等待仲裁员处理' }
    }
    if (status === 'CUTTING_PENDING') {
      return { text: '标注员已提交切分，等待仲裁员处理冲突或生成统一切分' }
    }
    if (status === 'CUTTING_CONFIRMED') {
      return { text: '切分已统一，等待标注员提交标注和图示' }
    }
    if (status === 'STRUCTURED_PENDING') {
      return { text: '标注和图示已提交，等待仲裁员审查并最终确认' }
    }
    if (status === 'CONFIRMED') {
      return { text: '任务已确认，可以导出标注结果', actionLabel: ACTION_LABELS.export, path: '/export', query: {} }
    }
    if (status === 'WITHDRAWN') {
      return { text: '任务已撤回，可重新发布开启新一轮', actionLabel: '去任务列表', path: '/task/list', query: { taskId: task.id } }
    }
  }

  return { text: '暂无待办，可查看任务进度', ...progress }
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
    annotatorsSubmitted: progress.annotatorsSubmitted,
    roundSubmitted: progress.roundSubmitted,
    pendingArbitration: progress.pendingArbitration,
    annotators: progress.annotators || [],
    documents: documentsOf(progress)
  }
}
