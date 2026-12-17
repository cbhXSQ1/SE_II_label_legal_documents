import { describe, expect, it } from 'vitest'
import { MY_SUBMISSION } from '@/utils/taskPresentation'
import {
  isAnnotatorTodoRow,
  isAnnotatorSubmittedWaitingRow,
  isAnnotatorOverdueRow,
  isConfirmedRow,
  isArbiterTodoRow,
  isArbiterWaitingRow,
  isManagerActiveRow,
  isManagerTodoRow,
  PROGRESS_PRESETS,
  TASK_LIST_PRESETS
} from '@/utils/workbenchFilters'

describe('工作台语义筛选', () => {
  it('标注员待标注 / 已提交等待 / 已完成 / 逾期判定与工作台口径一致', () => {
    const todoPending = { phase: 'CUTTING_ANNOTATING', mySubmissionStatus: MY_SUBMISSION.NOT_SUBMITTED }
    const todoReturned = { phase: 'STRUCTURED_ANNOTATING', mySubmissionStatus: MY_SUBMISSION.RETURNED, returned: true }
    const todoSubmitted = { phase: 'CUTTING_ANNOTATING', mySubmissionStatus: MY_SUBMISSION.SUBMITTED }
    const waiting = { phase: 'CUTTING_ARBITRATING', mySubmissionStatus: MY_SUBMISSION.SUBMITTED }
    const confirmed = { phase: 'CONFIRMED', mySubmissionStatus: MY_SUBMISSION.SUBMITTED }
    expect(isAnnotatorTodoRow(todoPending)).toBe(true)
    expect(isAnnotatorTodoRow(todoReturned)).toBe(true)
    expect(isAnnotatorTodoRow(todoSubmitted)).toBe(false)
    expect(isAnnotatorSubmittedWaitingRow(waiting)).toBe(true)
    expect(isAnnotatorSubmittedWaitingRow(confirmed)).toBe(false)
    expect(isConfirmedRow(confirmed)).toBe(true)
    expect(isAnnotatorOverdueRow({ overdue: true, phase: 'STRUCTURED_ANNOTATING' })).toBe(true)
    expect(isAnnotatorOverdueRow({ overdue: true, phase: 'CONFIRMED' })).toBe(false)
  })

  it('仲裁员与任务管理者筛选能覆盖关键语义分组', () => {
    expect(isArbiterTodoRow({ pendingArbitration: true })).toBe(true)
    expect(isArbiterTodoRow({ pendingDiagramReview: true })).toBe(true)
    expect(isArbiterWaitingRow({ phase: 'STRUCTURED_ANNOTATING', status: 'PUBLISHED' })).toBe(true)
    expect(isArbiterWaitingRow({ phase: 'CONFIRMED', status: 'CONFIRMED' })).toBe(false)
    expect(isManagerActiveRow({ status: 'STRUCTURED_PENDING' })).toBe(true)
    expect(isManagerActiveRow({ status: 'CONFIRMED' })).toBe(false)
    expect(isManagerTodoRow({ status: 'DRAFT' })).toBe(true)
    expect(isManagerTodoRow({ status: 'CUTTING_PENDING' })).toBe(true)
    expect(isManagerTodoRow({ status: 'CONFIRMED' })).toBe(false)
  })

  it('预设注册表按 URL 参数返回对应筛选器', () => {
    expect(PROGRESS_PRESETS['annotator-todo'].label).toContain('待标注')
    expect(PROGRESS_PRESETS['annotator-submitted'].match({ phase: 'FINAL_CONFIRM_PENDING', mySubmissionStatus: MY_SUBMISSION.SUBMITTED })).toBe(true)
    expect(PROGRESS_PRESETS['annotator-confirmed'].match({ phase: 'CONFIRMED' })).toBe(true)
    expect(PROGRESS_PRESETS['arbiter-waiting'].match({ phase: 'CUTTING_ANNOTATING', status: 'PUBLISHED' })).toBe(true)
    expect(TASK_LIST_PRESETS['manager-active'].match({ status: 'PUBLISHED' })).toBe(true)
  })
})
