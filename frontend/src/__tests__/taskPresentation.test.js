import { describe, expect, it } from 'vitest'
import {
  MY_SUBMISSION,
  documentsOf,
  nextStepOf,
  normalizeSubmissionStatus,
  presentProgress,
  presentTask,
  presentTasks,
  resolveRoundType,
  roundLabel
} from '@/utils/taskPresentation'
import { isHiddenForRole } from '@/utils/tasks'

const baseTask = {
  id: 't1',
  name: '合同标注',
  status: 'PUBLISHED',
  deadline: '2030-01-01 10:00:00',
  workflow: {
    template: 'FULL',
    cuttingRequired: true,
    structuredRequired: true,
    diagramReviewRequired: true,
    arbitrationRequired: true
  },
  documents: [
    { id: 'd1', title: '借款合同判决书', caseNo: '（2026）京0101民初1号' },
    { id: 'd2', title: '买卖合同判决书', caseNo: '（2026）京0101民初2号' }
  ]
}

describe('taskPresentation', () => {
  it('优先使用后端推导的当前轮次字段', () => {
    const view = presentTask({
      ...baseTask,
      status: 'STRUCTURED_PENDING',
      currentRoundType: 'STRUCTURED',
      currentRoundSequence: 2
    }, { identity: 'ANNOTATOR' })

    expect(view.currentRoundType).toBe('STRUCTURED')
    expect(view.currentRoundLabel).toBe('标注第 2 轮')
    expect(view.documents).toHaveLength(2)
    expect(view.documentText).toBe('借款合同判决书、买卖合同判决书')
  })

  it('旧数据缺少轮次字段时按状态与流程回退', () => {
    expect(resolveRoundType({ status: 'PUBLISHED', workflow: baseTask.workflow })).toBe('CUTTING')
    expect(resolveRoundType({ status: 'CUTTING_CONFIRMED', workflow: baseTask.workflow })).toBe('STRUCTURED')
    expect(resolveRoundType({
      status: 'PUBLISHED',
      workflow: { ...baseTask.workflow, cuttingRequired: false }
    })).toBe('STRUCTURED')
    expect(roundLabel('CUTTING', 1)).toBe('切分第 1 轮')
    expect(roundLabel(null, null)).toBe('—')
  })

  it('撤回后提供重新发布/修改/删除入口且不显示倒计时', () => {
    const view = presentTask({ ...baseTask, status: 'WITHDRAWN' }, { identity: 'TASK_MANAGER' })

    expect(view.actions).toEqual(['republish', 'edit', 'delete', 'withdrawReason'])
    expect(view.showCountdown).toBe(false)
    expect(view.stageLabel).toContain('已撤回')
  })

  it('已确认任务只保留查看/导出且不显示倒计时', () => {
    const manager = presentTask({ ...baseTask, status: 'CONFIRMED' }, { identity: 'TASK_MANAGER' })
    const annotator = presentTask({ ...baseTask, status: 'CONFIRMED' }, { identity: 'ANNOTATOR' })

    expect(manager.actions).toEqual(['final', 'export'])
    expect(annotator.actions).toEqual(['final'])
    expect(manager.showCountdown).toBe(false)
  })

  it('我的提交只对标注员展示，并兼容后端中文/布尔值', () => {
    expect(normalizeSubmissionStatus(MY_SUBMISSION.SUBMITTED)).toBe('已提交')
    expect(normalizeSubmissionStatus('SUBMITTED')).toBe('已提交')
    expect(normalizeSubmissionStatus(true)).toBe('已提交')
    expect(normalizeSubmissionStatus('无轮次')).toBe('无轮次')
    expect(normalizeSubmissionStatus(undefined)).toBe('无轮次')

    const annotator = presentTask({
      ...baseTask,
      mySubmissionStatus: '已提交',
      mySubmissionAt: '2026-09-28 14:20:00'
    }, { identity: 'ANNOTATOR' })
    expect(annotator.showMySubmission).toBe(true)
    expect(annotator.mySubmissionLabel).toBe('已提交')
    expect(annotator.mySubmissionTag).toBe('success')

    const manager = presentTask({ ...baseTask, mySubmissionStatus: '已提交' }, { identity: 'TASK_MANAGER' })
    expect(manager.showMySubmission).toBe(false)
  })

  it('文书字段缺失时回退到 documentIds', () => {
    expect(documentsOf({ documentIds: ['d1', 'd2'] })).toEqual([
      { id: 'd1', title: 'd1', caseNo: '' },
      { id: 'd2', title: 'd2', caseNo: '' }
    ])
    expect(documentsOf({ documentId: 'd9' })).toEqual([{ id: 'd9', title: 'd9', caseNo: '' }])
    expect(documentsOf({})).toEqual([])
  })

  it('仲裁员只在存在可裁定轮次时进入裁定页', () => {
    const pending = presentTask({ ...baseTask, status: 'CUTTING_PENDING' }, { identity: 'ARBITER' })
    expect(pending.entry.path).toBe('/arbiter/decide')
    expect(pending.entry.query.documentId).toBe('d1')

    const published = presentTask({ ...baseTask, status: 'PUBLISHED' }, { identity: 'ARBITER' })
    expect(published.entry.path).toBe('/task/progress')
  })

  it('标注员在重开任务上可继续提交', () => {
    const view = presentTask({
      ...baseTask,
      status: 'REOPENED',
      currentRoundType: 'CUTTING',
      currentRoundSequence: 2
    }, { identity: 'ANNOTATOR' })

    expect(view.actions).toEqual(['annotate'])
    expect(view.entry.label).toBe('继续标注')
    expect(view.entry.path).toBe('/annotate')
  })

  it('进度按文书×标注员统计并兼容旧字段', () => {
    const stats = presentProgress({
      annotatorCount: 2,
      documentCount: 2,
      due: 4,
      submissionCount: 3,
      unsubmitted: 1,
      confirmedDocumentCount: 1,
      currentRoundType: 'CUTTING',
      currentRoundSequence: 1,
      pendingConflicts: 2,
      adjudicatedConflicts: 1,
      annotators: [{ id: 'liu', status: '已提交' }, { id: 'chen', status: '未提交' }],
      documents: [{ id: 'd1', title: '借款合同判决书', caseNo: '1号' }]
    })
    expect(stats.currentRoundLabel).toBe('切分第 1 轮')
    expect(stats.due).toBe(4)
    expect(stats.submissionCount).toBe(3)
    expect(stats.confirmedDocumentCount).toBe(1)
    expect(stats.documents[0].title).toBe('借款合同判决书')

    // Mock/旧后端只有 due/submitted 时不会显示全 0
    const legacy = presentProgress({ due: 2, submitted: 1, unsubmitted: 1, annotators: [{}, {}] })
    expect(legacy.annotatorCount).toBe(2)
    expect(legacy.submissionCount).toBe(1)
    expect(legacy.documentCount).toBe(1)
  })

  it('按角色推导下一步：只把可操作入口给对应角色', () => {
    const annotatorTodo = nextStepOf({ ...baseTask, status: 'PUBLISHED' }, 'ANNOTATOR')
    expect(annotatorTodo.path).toBe('/annotate')
    expect(annotatorTodo.actionLabel).toBe('进入标注')

    const annotatorSubmitted = nextStepOf({
      ...baseTask,
      status: 'PUBLISHED',
      mySubmissionStatus: 'SUBMITTED'
    }, 'ANNOTATOR')
    expect(annotatorSubmitted.path).toBe('/annotate')
    expect(annotatorSubmitted.actionLabel).toBe('查看已提交')

    const annotatorStructured = nextStepOf({
      ...baseTask,
      status: 'CUTTING_CONFIRMED'
    }, 'ANNOTATOR')
    expect(annotatorStructured.path).toBe('/annotate')
    expect(annotatorStructured.text).toContain('统一切分')

    const arbiter = nextStepOf({ ...baseTask, status: 'CUTTING_PENDING' }, 'ARBITER')
    expect(arbiter.path).toBe('/arbiter/decide')
    expect(arbiter.actionLabel).toBe('去裁定')

    const managerDraft = nextStepOf({ ...baseTask, status: 'DRAFT' }, 'TASK_MANAGER')
    expect(managerDraft.path).toBe('/task/list')
    expect(managerDraft.actionLabel).toBe('去发布')

    const managerConfirmed = nextStepOf({ ...baseTask, status: 'CONFIRMED' }, 'TASK_MANAGER')
    expect(managerConfirmed.path).toBe('/export')

    const annotatorConfirmed = nextStepOf({ ...baseTask, status: 'CONFIRMED' }, 'ANNOTATOR')
    expect(annotatorConfirmed.path).toBe('/annotate')

    // 未知身份退化为查看进度，不返回空入口
    const fallback = nextStepOf({ ...baseTask, status: 'PUBLISHED' }, 'UNKNOWN')
    expect(fallback.path).toBe('/task/progress')
    expect(nextStepOf(null, 'ANNOTATOR')).toBeNull()
  })

  it('presentTask 自带下一步，页面不再各自猜', () => {
    const view = presentTask({ ...baseTask, status: 'STRUCTURED_PENDING' }, { identity: 'ARBITER' })
    expect(view.nextStep.actionLabel).toBe('去裁定')
    expect(view.nextStep.query).toEqual({ taskId: 't1', documentId: 'd1' })
  })

  it('只有本轮全员已提交且未提交裁定的任务才算待裁定', () => {
    const notAllSubmitted = presentTask({
      ...baseTask,
      status: 'CUTTING_PENDING',
      annotatorsSubmitted: false,
      roundSubmitted: false,
      pendingArbitration: false
    }, { identity: 'ARBITER' })
    expect(notAllSubmitted.pendingArbitration).toBe(false)
    expect(notAllSubmitted.entry.path).toBe('/task/progress')
    expect(notAllSubmitted.nextStep.path).toBe('/task/progress')
    expect(notAllSubmitted.nextStep.text).toContain('未结项')

    const ready = presentTask({
      ...baseTask,
      status: 'CUTTING_PENDING',
      annotatorsSubmitted: true,
      roundSubmitted: false,
      pendingArbitration: true
    }, { identity: 'ARBITER' })
    expect(ready.pendingArbitration).toBe(true)
    expect(ready.entry.path).toBe('/arbiter/decide')
    expect(ready.nextStep.actionLabel).toBe('去裁定')
  })

  it('标注轮裁定提交后转入待最终确认，不再显示为待裁定', () => {
    const submitted = presentTask({
      ...baseTask,
      status: 'STRUCTURED_PENDING',
      annotatorsSubmitted: true,
      roundSubmitted: true,
      pendingArbitration: false
    }, { identity: 'ARBITER' })

    expect(submitted.pendingArbitration).toBe(false)
    expect(submitted.statusLabel).toBe('标注已提交')
    expect(submitted.statusTag).toBe('success')
    expect(submitted.stageLabel).toBe('待最终确认')
    expect(submitted.entry.path).toBe('/arbiter/final')
    expect(submitted.entry.label).toBe('去确认')
    expect(submitted.nextStep.path).toBe('/arbiter/final')
  })

  it('优先消费后端 phase/flags：直接标注任务发布后显示结构化标注中', () => {
    const directWorkflow = {
      ...baseTask.workflow,
      template: 'DIRECT_STRUCTURED',
      cuttingRequired: false,
      diagramReviewRequired: true
    }
    const view = presentTask({
      ...baseTask,
      status: 'PUBLISHED',
      workflow: directWorkflow,
      phase: 'STRUCTURED_ANNOTATING',
      phaseLabel: '结构化标注中',
      reopened: false,
      returned: false,
      annotatorsSubmitted: false,
      roundSubmitted: false,
      pendingArbitration: false,
      pendingDiagramReview: false,
      pendingFinalConfirm: false
    }, { identity: 'ANNOTATOR' })

    expect(view.phase).toBe('STRUCTURED_ANNOTATING')
    expect(view.phaseLabel).toBe('结构化标注中')
    expect(view.statusLabel).toBe('结构化标注中')
    expect(view.statusTag).toBe('primary')
    expect(view.stageLabel).toBe('标注阶段')
    expect(view.entry.path).toBe('/annotate')
    expect(view.entry.label).toBe('进入标注')
    expect(view.nextStep.path).toBe('/annotate')
    expect(view.nextStep.text).toContain('标注轮')
    expect(view.nextStep.text).not.toContain('切分')

    // 直接标注任务发布后后端状态可能是 CUTTING_CONFIRMED，但不能再说“切分已统一”
    const legacyDirect = presentTask({
      ...baseTask,
      status: 'CUTTING_CONFIRMED',
      workflow: directWorkflow,
      currentRoundType: 'STRUCTURED'
    }, { identity: 'ANNOTATOR' })
    expect(legacyDirect.phase).toBe('STRUCTURED_ANNOTATING')
    expect(legacyDirect.phaseLabel).toBe('结构化标注中')
    expect(legacyDirect.nextStep.path).toBe('/annotate')
    expect(legacyDirect.nextStep.text).not.toContain('统一切分')
    expect(legacyDirect.nextStep.text).not.toContain('切分')
  })

  it('退回修改：展示已退回状态、退回原因与重新提交入口', () => {
    expect(normalizeSubmissionStatus('RETURNED')).toBe('已退回')
    expect(normalizeSubmissionStatus('已退回')).toBe('已退回')

    const view = presentTask({
      ...baseTask,
      status: 'REOPENED',
      phase: 'STRUCTURED_ANNOTATING',
      phaseLabel: '标注已退回待重交',
      reopened: true,
      returned: true,
      annotatorsSubmitted: false,
      roundSubmitted: false,
      pendingArbitration: false,
      pendingDiagramReview: false,
      pendingFinalConfirm: false,
      mySubmissionStatus: 'RETURNED',
      myReturnReason: '图示缺少依据',
      mySubmissionAt: '2026-12-15 10:00:00'
    }, { identity: 'ANNOTATOR' })

    expect(view.phase).toBe('STRUCTURED_ANNOTATING')
    expect(view.phaseLabel).toBe('标注已退回待重交')
    expect(view.returned).toBe(true)
    expect(view.mySubmissionStatus).toBe('已退回')
    expect(view.mySubmissionLabel).toBe('已退回')
    expect(view.mySubmissionTag).toBe('danger')
    expect(view.myReturnReason).toBe('图示缺少依据')
    expect(view.entry.label).toBe('重新提交')
    expect(view.entry.path).toBe('/annotate')
    expect(view.nextStep.actionLabel).toBe('重新提交')
    expect(view.nextStep.text).toContain('图示缺少依据')
  })

  it('仲裁员按 phase 分别进入裁定/图示审查/最终确认/进度', () => {
    const base = {
      ...baseTask,
      status: 'STRUCTURED_PENDING',
      annotatorsSubmitted: true,
      roundSubmitted: false,
      pendingArbitration: true,
      pendingDiagramReview: false,
      pendingFinalConfirm: false
    }
    const decide = presentTask({
      ...base,
      phase: 'STRUCTURED_ARBITRATING',
      phaseLabel: '结构化待裁定'
    }, { identity: 'ARBITER' })
    expect(decide.entry.path).toBe('/arbiter/decide')
    expect(decide.entry.label).toBe('去裁定')
    expect(decide.nextStep.actionLabel).toBe('去裁定')
    expect(decide.nextStep.query).toEqual({ taskId: 't1', documentId: 'd1' })

    const review = presentTask({
      ...base,
      phase: 'DIAGRAM_REVIEW_PENDING',
      phaseLabel: '待图示审查',
      roundSubmitted: true,
      pendingArbitration: false,
      pendingDiagramReview: true
    }, { identity: 'ARBITER' })
    expect(review.entry.path).toBe('/arbiter/review')
    expect(review.entry.label).toBe('去审查')
    expect(review.nextStep.path).toBe('/arbiter/review')
    expect(review.nextStep.actionLabel).toBe('去审查')

    const final = presentTask({
      ...base,
      phase: 'FINAL_CONFIRM_PENDING',
      phaseLabel: '待最终确认',
      roundSubmitted: true,
      pendingArbitration: false,
      pendingFinalConfirm: true
    }, { identity: 'ARBITER' })
    expect(final.entry.path).toBe('/arbiter/final')
    expect(final.entry.label).toBe('去确认')
    expect(final.nextStep.path).toBe('/arbiter/final')
    expect(final.nextStep.actionLabel).toBe('去确认')

    const waiting = presentTask({
      ...base,
      phase: 'STRUCTURED_ANNOTATING',
      phaseLabel: '结构化标注中',
      annotatorsSubmitted: false,
      pendingArbitration: false
    }, { identity: 'ARBITER' })
    expect(waiting.entry.path).toBe('/task/progress')
    expect(waiting.nextStep.path).toBe('/task/progress')
    expect(waiting.nextStep.text).toContain('未结项')

    const confirmed = presentTask({
      ...base,
      status: 'CONFIRMED',
      phase: 'CONFIRMED',
      phaseLabel: '已确认',
      pendingArbitration: false
    }, { identity: 'ARBITER' })
    expect(confirmed.entry.path).toBe('/arbiter/final')
    expect(confirmed.entry.label).toBe('查看最终版本')
    expect(confirmed.nextStep.path).toBe('/arbiter/final')
  })

  it('旧数据重开标注轮按 phase 回退并提示继续标注', () => {
    const reopened = presentTask({
      ...baseTask,
      status: 'REOPENED',
      currentRoundType: 'STRUCTURED'
    }, { identity: 'ANNOTATOR' })
    expect(reopened.phase).toBe('STRUCTURED_ANNOTATING')
    expect(reopened.reopened).toBe(true)
    expect(reopened.phaseLabel).toBe('结构化标注中（重开）')
    expect(reopened.entry.path).toBe('/annotate')
    expect(reopened.entry.label).toBe('继续标注')
  })

  it('presentProgress 传递 phase/flags、退回信息与工作流', () => {
    const stats = presentProgress({
      status: 'REOPENED',
      phase: 'STRUCTURED_ANNOTATING',
      phaseLabel: '标注已退回待重交',
      reopened: true,
      returned: true,
      annotatorsSubmitted: false,
      roundSubmitted: false,
      pendingArbitration: false,
      pendingDiagramReview: false,
      pendingFinalConfirm: false,
      mySubmissionStatus: 'RETURNED',
      myReturnReason: '图示缺失',
      due: 2,
      submitted: 0,
      unsubmitted: 2,
      annotatorCount: 2,
      documentCount: 1,
      submissionCount: 0,
      currentRoundType: 'STRUCTURED',
      currentRoundSequence: 1,
      annotators: [{ id: 'liu', name: '刘标注', status: 'RETURNED', submittedAt: '2026-12-15 10:00:00', returnReason: '图示缺失' }]
    })
    expect(stats.phase).toBe('STRUCTURED_ANNOTATING')
    expect(stats.phaseLabel).toBe('标注已退回待重交')
    expect(stats.reopened).toBe(true)
    expect(stats.returned).toBe(true)
    expect(stats.annotatorsSubmitted).toBe(false)
    expect(stats.pendingArbitration).toBe(false)
    expect(stats.pendingDiagramReview).toBe(false)
    expect(stats.pendingFinalConfirm).toBe(false)
    expect(stats.mySubmissionStatus).toBe('已退回')
    expect(stats.myReturnReason).toBe('图示缺失')
    expect(stats.annotators[0].returnReason).toBe('图示缺失')
  })

  it('已撤回任务对仲裁员/标注员隐藏，管理者仍可见', () => {
    const tasks = [
      { ...baseTask, id: 'withdrawn-task', status: 'WITHDRAWN' },
      { ...baseTask, id: 'published-task', status: 'PUBLISHED' }
    ]
    expect(presentTasks(tasks, { identity: 'ARBITER' }).map((row) => row.id)).toEqual(['published-task'])
    expect(presentTasks(tasks, { identity: 'ANNOTATOR' }).map((row) => row.id)).toEqual(['published-task'])
    expect(presentTasks(tasks, { identity: 'TASK_MANAGER' }).map((row) => row.id)).toEqual(['withdrawn-task', 'published-task'])
    expect(isHiddenForRole(tasks[0], 'ARBITER')).toBe(true)
    expect(isHiddenForRole(tasks[0], 'ANNOTATOR')).toBe(true)
    expect(isHiddenForRole(tasks[0], 'TASK_MANAGER')).toBe(false)
    expect(isHiddenForRole(tasks[0], 'ADMIN')).toBe(false)
  })
})
