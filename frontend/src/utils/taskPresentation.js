// 任务展示的统一 presenter：列表、首页、进度页都只消费这里的结果。
// 状态标签、阶段、当前轮次、我的提交、允许动作、倒计时开关只在这里推导，
// 页面不再各自根据 status/workflow 猜测轮次或按钮。
// 后端细粒度 phase/flags 是唯一事实来源；缺少 phase 的旧数据/Mock 走兼容回退。

import { TASK_PHASE } from './dict'
import { normalizeWorkflow } from './workflow'

export const ROUND_LABELS = {
  CUTTING: '切分',
  STRUCTURED: '标注'
}

// 与后端 TaskListItem.mySubmissionStatus / AnnotatorProgress 保持一致
export const MY_SUBMISSION = {
  SUBMITTED: '已提交',
  NOT_SUBMITTED: '未提交',
  RETURNED: '已退回',
  NO_ROUND: '无轮次'
}

const MY_SUBMISSION_TAG = {
  [MY_SUBMISSION.SUBMITTED]: 'success',
  [MY_SUBMISSION.NOT_SUBMITTED]: 'info',
  [MY_SUBMISSION.RETURNED]: 'danger',
  [MY_SUBMISSION.NO_ROUND]: 'info'
}

const ANNOTATING_PHASES = ['CUTTING_ANNOTATING', 'STRUCTURED_ANNOTATING']
const ARBITRATING_PHASES = ['CUTTING_ARBITRATING', 'STRUCTURED_ARBITRATING']

const STAGE_LABELS = {
  DRAFT: '准备发布',
  CUTTING_ANNOTATING: '切分阶段',
  CUTTING_ARBITRATING: '切分待裁定',
  STRUCTURED_ANNOTATING: '标注阶段',
  STRUCTURED_ARBITRATING: '标注待裁定',
  DIAGRAM_REVIEW_PENDING: '图示审查',
  FINAL_CONFIRM_PENDING: '待最终确认',
  CONFIRMED: '已确认',
  WITHDRAWN: '已撤回（历史只读）'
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
  resubmit: '重新提交',
  submissionReadOnly: '查看已提交',
  compare: '比对标注',
  decide: '去裁定',
  unifiedCut: '查看统一切分',
  final: '查看最终版本',
  export: '导出数据'
}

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
  const rawText = String(raw).trim()
  const text = rawText.toUpperCase()
  if (['SUBMITTED', 'LOCKED'].includes(text) || rawText === '已提交') return MY_SUBMISSION.SUBMITTED
  if (text === 'RETURNED' || rawText === '已退回') return MY_SUBMISSION.RETURNED
  if (['NOT_SUBMITTED', 'PENDING', 'DRAFT', 'REOPENED'].includes(text) || rawText === '未提交') {
    return MY_SUBMISSION.NOT_SUBMITTED
  }
  if (text === '无轮次' || text === 'NONE' || text === 'NO_ROUND') return MY_SUBMISSION.NO_ROUND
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

function normalizePhase(phase) {
  if (!phase) return ''
  const key = String(phase).trim().toUpperCase()
  return TASK_PHASE[key] ? key : ''
}

function dynamicPhaseLabel(phase, { returned = false, reopened = false } = {}) {
  if (phase === 'CUTTING_ANNOTATING' && returned) return '切分已退回待重交'
  if (phase === 'STRUCTURED_ANNOTATING' && returned) return '标注已退回待重交'
  const meta = TASK_PHASE[phase]
  const base = meta?.label || phase || '—'
  if (reopened && ['CUTTING_ANNOTATING', 'CUTTING_ARBITRATING', 'STRUCTURED_ANNOTATING', 'STRUCTURED_ARBITRATING'].includes(phase)) {
    return `${base}（重开）`
  }
  return base
}

// 无 phase 的旧数据/Mock 回退推导；新后端始终直接消费 phase。
function deriveLegacyPhase(task, state) {
  const { status, workflow, roundType, pendingArbitration, pendingDiagramReview, pendingFinalConfirm, roundSubmitted, annotatorsSubmitted } = state
  switch (status) {
    case 'DRAFT':
    case 'WITHDRAWN':
    case 'CONFIRMED':
      return status
    case 'PUBLISHED':
      return workflow.cuttingRequired ? 'CUTTING_ANNOTATING' : 'STRUCTURED_ANNOTATING'
    case 'CUTTING_PENDING':
      return pendingArbitration ? 'CUTTING_ARBITRATING' : 'CUTTING_ANNOTATING'
    case 'CUTTING_CONFIRMED':
      return 'STRUCTURED_ANNOTATING'
    case 'STRUCTURED_PENDING': {
      if (roundSubmitted) {
        if (annotatorsSubmitted === false) return 'STRUCTURED_ANNOTATING'
        if (pendingDiagramReview === true) return 'DIAGRAM_REVIEW_PENDING'
        if (pendingFinalConfirm === true) return 'FINAL_CONFIRM_PENDING'
        // 旧后端无图示审查/最终确认标志时，按原口径视为进入待确认
        return 'FINAL_CONFIRM_PENDING'
      }
      if (annotatorsSubmitted === true) return 'STRUCTURED_ARBITRATING'
      return pendingArbitration ? 'STRUCTURED_ARBITRATING' : 'STRUCTURED_ANNOTATING'
    }
    case 'REOPENED':
      return roundType === 'STRUCTURED' ? 'STRUCTURED_ANNOTATING' : 'CUTTING_ANNOTATING'
    default:
      return workflow.cuttingRequired ? 'CUTTING_ANNOTATING' : 'STRUCTURED_ANNOTATING'
  }
}

function resolveTaskState(task) {
  const workflow = normalizeWorkflow(task.workflow)
  const documents = documentsOf(task)
  const roundType = resolveRoundType(task)
  const status = task.status || ''
  const backendPhase = normalizePhase(task.phase)
  const hasBackendPhase = !!backendPhase
  const mySubmissionStatus = normalizeSubmissionStatus(task.mySubmissionStatus)
  const reopened = typeof task.reopened === 'boolean'
    ? task.reopened
    : (status === 'REOPENED' || /（重开）/.test(String(task.phaseLabel || '')))
  const returned = typeof task.returned === 'boolean'
    ? task.returned
    : (mySubmissionStatus === MY_SUBMISSION.RETURNED || /已退回/.test(String(task.phaseLabel || '')))
  const explicitPendingDiagram = typeof task.pendingDiagramReview === 'boolean'
  const explicitPendingFinal = typeof task.pendingFinalConfirm === 'boolean'

  let pendingArbitration
  let pendingDiagramReview
  let pendingFinalConfirm
  let phase

  if (hasBackendPhase) {
    phase = backendPhase
    pendingArbitration = typeof task.pendingArbitration === 'boolean'
      ? task.pendingArbitration
      : ARBITRATING_PHASES.includes(phase)
    pendingDiagramReview = explicitPendingDiagram
      ? task.pendingDiagramReview
      : phase === 'DIAGRAM_REVIEW_PENDING'
    pendingFinalConfirm = explicitPendingFinal
      ? task.pendingFinalConfirm
      : phase === 'FINAL_CONFIRM_PENDING'
  } else {
    pendingArbitration = typeof task.pendingArbitration === 'boolean'
      ? task.pendingArbitration
      : ['CUTTING_PENDING', 'STRUCTURED_PENDING'].includes(status)
    pendingDiagramReview = explicitPendingDiagram ? task.pendingDiagramReview : false
    pendingFinalConfirm = explicitPendingFinal ? task.pendingFinalConfirm : false
    phase = deriveLegacyPhase(task, {
      status,
      workflow,
      roundType,
      pendingArbitration,
      pendingDiagramReview,
      pendingFinalConfirm,
      roundSubmitted: task.roundSubmitted === true,
      annotatorsSubmitted: task.annotatorsSubmitted
    })
    if (!explicitPendingDiagram && phase === 'DIAGRAM_REVIEW_PENDING') pendingDiagramReview = true
    if (!explicitPendingFinal && phase === 'FINAL_CONFIRM_PENDING') pendingFinalConfirm = true
  }

  const annotatorsSubmitted = typeof task.annotatorsSubmitted === 'boolean'
    ? task.annotatorsSubmitted
    : (hasBackendPhase
        ? ['CUTTING_ARBITRATING', 'STRUCTURED_ARBITRATING', 'DIAGRAM_REVIEW_PENDING', 'FINAL_CONFIRM_PENDING', 'CONFIRMED'].includes(phase)
        : false)
  const roundSubmitted = typeof task.roundSubmitted === 'boolean'
    ? task.roundSubmitted
    : (hasBackendPhase
        ? ['DIAGRAM_REVIEW_PENDING', 'FINAL_CONFIRM_PENDING', 'CONFIRMED'].includes(phase)
        : false)

  const phaseMeta = TASK_PHASE[phase] || { label: phase, tag: 'info' }
  let phaseLabel
  let statusTag = phaseMeta.tag || 'info'
  if (hasBackendPhase) {
    phaseLabel = task.phaseLabel || dynamicPhaseLabel(phase, { returned, reopened })
  } else {
    phaseLabel = dynamicPhaseLabel(phase, { returned, reopened })
    // 兼容原单测/旧后端的提交状态文案：已提交本轮但尚未进入下一状态的旧口径
    if (task.roundSubmitted === true && !returned && ['STRUCTURED_PENDING', 'CUTTING_PENDING'].includes(status)) {
      phaseLabel = status === 'STRUCTURED_PENDING' ? '标注已提交' : '切分已提交'
      statusTag = 'success'
    }
  }
  const stageLabel = STAGE_LABELS[phase] || '—'

  return {
    workflow,
    documents,
    roundType,
    status,
    hasBackendPhase,
    phase,
    phaseLabel,
    statusTag,
    stageLabel,
    reopened,
    returned,
    annotatorsSubmitted,
    roundSubmitted,
    pendingArbitration,
    pendingDiagramReview,
    pendingFinalConfirm,
    mySubmissionStatus,
    myReturnReason: task.myReturnReason || task.returnReason || ''
  }
}

function allowedActionKeys(task, identity) {
  const table = ACTIONS_BY_STATUS[task?.status]
  if (!table) return []
  return table[identity] || []
}

function buildQuery(task, documents, withDocument = true) {
  const documentId = documents[0]?.id || task.documentId || ''
  return {
    taskId: task.id,
    ...(withDocument && documentId ? { documentId } : {})
  }
}

function entryOf(task, identity, state) {
  const { phase, documents, mySubmissionStatus, reopened, returned } = state
  const annotateQuery = buildQuery(task, documents, true)
  const docQuery = buildQuery(task, documents, true)
  const progressQuery = buildQuery(task, documents, false)
  const isAnnotating = ANNOTATING_PHASES.includes(phase)
  const isArbitrating = ARBITRATING_PHASES.includes(phase)

  if (identity === 'ANNOTATOR') {
    if (isAnnotating) {
      if (mySubmissionStatus === MY_SUBMISSION.RETURNED) {
        return { label: ACTION_LABELS.resubmit, path: '/annotate', query: annotateQuery }
      }
      if (mySubmissionStatus === MY_SUBMISSION.SUBMITTED) {
        return { label: ACTION_LABELS.submissionReadOnly, path: '/annotate', query: annotateQuery }
      }
      if (reopened) {
        return { label: ACTION_LABELS.continueAnnotate, path: '/annotate', query: annotateQuery }
      }
      if (returned) {
        return { label: ACTION_LABELS.resubmit, path: '/annotate', query: annotateQuery }
      }
      return { label: ACTION_LABELS.annotate, path: '/annotate', query: annotateQuery }
    }
    if (phase === 'DIAGRAM_REVIEW_PENDING' || phase === 'FINAL_CONFIRM_PENDING') {
      return { label: '查看提交', path: '/annotate', query: annotateQuery }
    }
    if (phase === 'CONFIRMED') {
      return { label: ACTION_LABELS.final, path: '/annotate', query: annotateQuery }
    }
    if (isArbitrating) {
      return { label: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
    }
    return { label: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
  }

  if (identity === 'ARBITER') {
    if (isArbitrating) return { label: ACTION_LABELS.decide, path: '/arbiter/decide', query: docQuery }
    if (phase === 'DIAGRAM_REVIEW_PENDING') return { label: '去审查', path: '/arbiter/review', query: docQuery }
    if (phase === 'FINAL_CONFIRM_PENDING') return { label: '去确认', path: '/arbiter/final', query: docQuery }
    if (phase === 'CONFIRMED') return { label: ACTION_LABELS.final, path: '/arbiter/final', query: docQuery }
    return { label: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
  }

  if (identity === 'TASK_MANAGER') {
    if (phase === 'DRAFT') return { label: '去发布', path: '/task/list', query: { taskId: task.id } }
    if (phase === 'CONFIRMED') return { label: ACTION_LABELS.export, path: '/export', query: {} }
    return { label: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
  }

  if (phase === 'CONFIRMED') {
    return { label: ACTION_LABELS.final, path: '/task/progress', query: progressQuery }
  }
  return { label: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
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
  const state = resolveTaskState(task)
  const {
    workflow,
    documents,
    roundType,
    phase,
    phaseLabel,
    statusTag,
    stageLabel,
    reopened,
    returned,
    annotatorsSubmitted,
    roundSubmitted,
    pendingArbitration,
    pendingDiagramReview,
    pendingFinalConfirm,
    mySubmissionStatus: submissionStatus,
    myReturnReason
  } = state
  const status = task.status
  const roundSequence = task.currentRoundSequence ?? null
  // 后端未返回提交字段且没有任何轮次信息（旧数据/Mock）时显示占位符，避免误报“无轮次”
  const submissionKnown = task.mySubmissionStatus != null
    || task.currentRoundId != null
    || task.currentRoundType != null
  const submissionLabel = submissionKnown ? submissionStatus : '—'
  const showMySubmission = identity === 'ANNOTATOR'
  const actions = allowedActionKeys(task, identity)

  return {
    raw: task,
    id: task.id,
    name: task.name || '未命名任务',
    guide: task.guide || task.guideVersion || '',
    deadline: task.deadline || task.due || '',
    overdue: isPastDeadline(task.deadline || task.due),
    remainingText: remainingText(task.deadline || task.due, now),
    // 撤回/已确认任务不再显示倒计时
    showCountdown: !['WITHDRAWN', 'CONFIRMED'].includes(phase) && !['WITHDRAWN', 'CONFIRMED'].includes(status),
    status,
    phase,
    phaseLabel,
    statusLabel: phaseLabel,
    statusTag,
    stageLabel,
    reopened,
    returned,
    annotatorsSubmitted,
    roundSubmitted,
    pendingArbitration,
    pendingDiagramReview,
    pendingFinalConfirm,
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
    myReturnReason,
    showMySubmission,
    actions,
    hasAction: (key) => actions.includes(key),
    nextStep: nextStepOf(task, identity),
    entry: entryOf(task, identity, state)
  }
}

export function presentTasks(tasks, options = {}) {
  const identity = options.identity || ''
  const hideWithdrawn = ['ARBITER', 'ANNOTATOR'].includes(identity)
  return (Array.isArray(tasks) ? tasks : [])
    .filter((task) => !(hideWithdrawn && task?.status === 'WITHDRAWN'))
    .map((task) => presentTask(task, options))
}

/**
 * 当前角色在这条任务上的“当前待办/建议入口”。
 * 只做展示与跳转建议，不改变后端状态判断；任务详情/工作台统一消费。
 * @returns {{text: string, actionLabel: string, path: string, query: object}|null}
 */
export function nextStepOf(task, identity = '') {
  if (!task) return null
  const state = resolveTaskState(task)
  const {
    workflow,
    documents,
    roundType,
    status,
    phase,
    reopened,
    returned,
    annotatorsSubmitted,
    mySubmissionStatus,
    myReturnReason
  } = state
  const annotateQuery = buildQuery(task, documents, true)
  const docQuery = buildQuery(task, documents, true)
  const progressQuery = buildQuery(task, documents, false)
  const isAnnotating = ANNOTATING_PHASES.includes(phase)
  const isArbitrating = ARBITRATING_PHASES.includes(phase)
  const phaseRoundName = phase === 'STRUCTURED_ANNOTATING' || phase === 'STRUCTURED_ARBITRATING'
    ? '标注'
    : (phase === 'CUTTING_ANNOTATING' || phase === 'CUTTING_ARBITRATING' ? '切分' : (roundType === 'STRUCTURED' ? '标注' : '切分'))
  const reasonSuffix = myReturnReason ? `（退回原因：${myReturnReason}）` : ''
  const progressStep = (text) => ({
    text,
    actionLabel: ACTION_LABELS.progress,
    path: '/task/progress',
    query: progressQuery
  })

  if (identity === 'ANNOTATOR') {
    if (phase === 'WITHDRAWN') {
      return { text: '任务已撤回，无需继续标注', actionLabel: '查看任务', path: '/task/progress', query: progressQuery }
    }
    if (phase === 'DRAFT') return progressStep('任务尚未开放标注，请稍后再看')
    if (isAnnotating) {
      if (mySubmissionStatus === MY_SUBMISSION.RETURNED) {
        return {
          text: `你的提交已被退回修改，请按退回原因修改后重新提交${reasonSuffix}`,
          actionLabel: ACTION_LABELS.resubmit,
          path: '/annotate',
          query: annotateQuery
        }
      }
      if (mySubmissionStatus === MY_SUBMISSION.SUBMITTED) {
        return {
          text: '本轮已提交，等待其他标注员或仲裁员处理',
          actionLabel: ACTION_LABELS.submissionReadOnly,
          path: '/annotate',
          query: annotateQuery
        }
      }
      if (reopened) {
        return {
          text: '本轮已重开，请继续完成标注并重新提交',
          actionLabel: ACTION_LABELS.continueAnnotate,
          path: '/annotate',
          query: annotateQuery
        }
      }
      if (returned) {
        return {
          text: `你的提交已被退回修改，请按退回原因修改后重新提交${reasonSuffix}`,
          actionLabel: ACTION_LABELS.resubmit,
          path: '/annotate',
          query: annotateQuery
        }
      }
      if (status === 'CUTTING_CONFIRMED' && workflow.cuttingRequired) {
        return {
          text: '切分已统一，请按统一切分提交标注和图示',
          actionLabel: ACTION_LABELS.annotate,
          path: '/annotate',
          query: annotateQuery
        }
      }
      return {
        text: `${phaseRoundName}轮待你提交，请完成标注后提交`,
        actionLabel: ACTION_LABELS.annotate,
        path: '/annotate',
        query: annotateQuery
      }
    }
    if (isArbitrating) {
      return {
        text: '本轮已提交，等待仲裁员处理，当前只读',
        actionLabel: ACTION_LABELS.progress,
        path: '/task/progress',
        query: progressQuery
      }
    }
    if (phase === 'DIAGRAM_REVIEW_PENDING') {
      return { text: '提交已进入图示审查阶段，可查看已提交内容', actionLabel: '查看提交', path: '/annotate', query: annotateQuery }
    }
    if (phase === 'FINAL_CONFIRM_PENDING') {
      return { text: '前序流程已完成，等待最终确认，可查看已提交内容', actionLabel: '查看提交', path: '/annotate', query: annotateQuery }
    }
    if (phase === 'CONFIRMED') {
      return { text: '任务已确认，可查看最终版本', actionLabel: ACTION_LABELS.final, path: '/annotate', query: annotateQuery }
    }
    return progressStep('任务尚未开放标注，请稍后再看')
  }

  if (identity === 'ARBITER') {
    if (phase === 'WITHDRAWN') {
      return { text: '任务已撤回，无需继续裁定', actionLabel: '查看任务', path: '/task/progress', query: progressQuery }
    }
    if (isArbitrating) {
      return {
        text: `${phaseRoundName}轮所有标注员已提交，存在待处理冲突，请逐条裁定`,
        actionLabel: ACTION_LABELS.decide,
        path: '/arbiter/decide',
        query: docQuery
      }
    }
    if (phase === 'DIAGRAM_REVIEW_PENDING') {
      return {
        text: '本轮标注与图示已提交，待图示审查',
        actionLabel: '去审查',
        path: '/arbiter/review',
        query: docQuery
      }
    }
    if (phase === 'FINAL_CONFIRM_PENDING') {
      return {
        text: '标注轮裁定已提交，可进行最终确认',
        actionLabel: '去确认',
        path: '/arbiter/final',
        query: docQuery
      }
    }
    if (phase === 'CONFIRMED') {
      return {
        text: '任务已确认，可查看最终版本与审查记录',
        actionLabel: ACTION_LABELS.final,
        path: '/arbiter/final',
        query: docQuery
      }
    }
    if (isAnnotating) {
      if (status === 'CUTTING_CONFIRMED' && workflow.cuttingRequired) {
        return { text: '切分已统一，等待标注员提交标注和图示', actionLabel: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
      }
      if (returned) {
        return { text: '本轮有提交被退回，等待标注员重新提交，属于未结项任务', actionLabel: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
      }
      if (task.annotatorsSubmitted === false || annotatorsSubmitted === false) {
        return { text: '当前轮次标注员尚未全部提交，属于未结项任务，等待标注完成', actionLabel: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
      }
      return { text: '当前轮次尚未进入裁定阶段，属于未结项任务，等待标注完成', actionLabel: ACTION_LABELS.progress, path: '/task/progress', query: progressQuery }
    }
    return progressStep('任务尚未进入裁定阶段')
  }

  if (identity === 'TASK_MANAGER') {
    if (phase === 'DRAFT') {
      return { text: '任务仍是草稿，发布后标注员才能看到', actionLabel: '去发布', path: '/task/list', query: { taskId: task.id } }
    }
    if (phase === 'WITHDRAWN') {
      return { text: '任务已撤回，可重新发布开启新一轮', actionLabel: '去任务列表', path: '/task/list', query: { taskId: task.id } }
    }
    if (phase === 'CONFIRMED') {
      return { text: '任务已确认，可以导出标注结果', actionLabel: ACTION_LABELS.export, path: '/export', query: {} }
    }
    if (phase === 'CUTTING_ANNOTATING') {
      if (returned) return progressStep('标注员提交被退回，等待重新提交')
      if (status === 'PUBLISHED') return progressStep('任务已发布，等待标注员提交本轮标注')
      return progressStep('切分标注进行中，等待标注员提交')
    }
    if (phase === 'CUTTING_ARBITRATING') {
      return progressStep('标注员已提交切分，等待仲裁员处理冲突或生成统一切分')
    }
    if (phase === 'STRUCTURED_ANNOTATING') {
      if (returned) return progressStep('标注员提交被退回，等待重新提交')
      if (status === 'PUBLISHED') return progressStep('任务已发布，等待标注员提交本轮标注')
      if (status === 'CUTTING_CONFIRMED' && workflow.cuttingRequired) return progressStep('切分已统一，等待标注员提交标注和图示')
      if (status === 'REOPENED') return progressStep('任务已重开，请按当前轮次继续提交或等待仲裁员处理')
      return progressStep('结构化标注进行中，等待标注员提交标注和图示')
    }
    if (phase === 'STRUCTURED_ARBITRATING') {
      return progressStep('标注员已提交标注和图示，等待仲裁员处理裁定')
    }
    if (phase === 'DIAGRAM_REVIEW_PENDING') {
      return progressStep('标注和图示已提交，等待仲裁员图示审查')
    }
    if (phase === 'FINAL_CONFIRM_PENDING') {
      return progressStep('标注和图示已提交，等待仲裁员审查并最终确认')
    }
    return progressStep('暂无待办，可查看任务进度')
  }

  return progressStep('暂无待办，可查看任务进度')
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
  const boolOrUndefined = (value) => (typeof value === 'boolean' ? value : undefined)
  const mySubmission = progress.mySubmissionStatus != null
    ? normalizeSubmissionStatus(progress.mySubmissionStatus)
    : undefined
  return {
    raw: progress,
    status: progress.status || null,
    phase: progress.phase || null,
    phaseLabel: progress.phaseLabel || '',
    reopened: boolOrUndefined(progress.reopened),
    returned: boolOrUndefined(progress.returned),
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
    annotatorsSubmitted: boolOrUndefined(progress.annotatorsSubmitted),
    roundSubmitted: boolOrUndefined(progress.roundSubmitted),
    pendingArbitration: boolOrUndefined(progress.pendingArbitration),
    pendingDiagramReview: boolOrUndefined(progress.pendingDiagramReview),
    pendingFinalConfirm: boolOrUndefined(progress.pendingFinalConfirm),
    mySubmissionStatus: mySubmission,
    myReturnReason: progress.myReturnReason || '',
    workflow: progress.workflow || null,
    annotators: progress.annotators || [],
    documents: documentsOf(progress)
  }
}
