import { describe, expect, it } from 'vitest'
import {
  answerStatus,
  answerText,
  attachmentOf,
  completionStatus,
  differenceOf,
  differencesOf,
  durationText,
  exerciseStatus,
  materialStatus,
  remainingText,
  scoreText
} from '@/utils/teachingPresentation'

describe('teachingPresentation', () => {
  it('练习截止后统一显示已截止', () => {
    const future = { status: '已发布', deadline: '2030-01-01 10:00:00' }
    const past = { status: '已发布', deadline: '2020-01-01 10:00:00' }
    expect(exerciseStatus(future, Date.parse('2026-01-01T00:00:00')).label).toBe('已发布')
    expect(exerciseStatus(past, Date.parse('2026-01-01T00:00:00')).code).toBe('CLOSED')
    expect(exerciseStatus(past, Date.parse('2026-01-01T00:00:00')).label).toBe('已截止')
    expect(exerciseStatus({ statusCode: 'CLOSED', statusLabel: '已截止' }).tag).toBe('danger')
    expect(exerciseStatus({ status: '已撤回' }).label).toBe('已撤回')
  })

  it('作答状态与后端 code 对齐', () => {
    expect(answerStatus({ statusCode: 'PENDING_REVIEW' }).label).toBe('待教师批改')
    expect(answerStatus({ status: '已批改' }).code).toBe('GRADED')
    expect(answerStatus({ status: '已提交' }).code).toBe('SUBMITTED')
    expect(answerStatus({ status: 'DRAFT' }).code).toBe('IN_PROGRESS')
  })

  it('完成状态包含截止未提交', () => {
    expect(completionStatus({ completionCode: 'CLOSED' }).label).toBe('已截止未提交')
    expect(completionStatus({ completionStatus: '学习中' }).label).toBe('学习中')
    expect(completionStatus({ completionStatus: '未开始' }).code).toBe('NOT_STARTED')
  })

  it('材料下架显示已下架而不是已撤回', () => {
    expect(materialStatus({ status: '已下架' }).label).toBe('已下架')
    expect(materialStatus({ statusCode: 'PUBLISHED' }).code).toBe('PUBLISHED')
  })

  it('分数无值显示破折号，0 分是真实分数', () => {
    expect(scoreText(null)).toBe('—')
    expect(scoreText(undefined)).toBe('—')
    expect(scoreText(0)).toBe('0')
    expect(scoreText(80.04)).toBe('80')
    expect(scoreText(70.55)).toBe('70.5')
  })

  it('用时与剩余时间按统一口径展示', () => {
    expect(durationText(null)).toBe('—')
    expect(durationText(0)).toBe('0 秒')
    expect(durationText(65)).toBe('1 分 5 秒')
    expect(durationText(3600)).toBe('1 小时 0 分')
    expect(durationText(90000)).toBe('1 天 1 小时')
    expect(remainingText({ remainingSeconds: 0 })).toBe('已截止')
    expect(remainingText({ remainingSeconds: 125 }, 0)).toBe('剩余 2 分 5 秒')
    expect(remainingText({ deadline: '2020-01-01 10:00:00' }, Date.parse('2026-01-01T00:00:00')))
      .toBe('已截止')
  })

  it('差异兼容新旧字段并逐条结构化', () => {
    const legacy = differenceOf({ type: '选项', object: '第1题', valueA: 'A', valueB: 'B', note: '不一致' })
    expect(legacy).toEqual({
      type: '选项',
      object: '第1题',
      standard: 'A',
      student: 'B',
      note: '不一致',
      startOffset: null,
      endOffset: null
    })
    const current = differenceOf({
      type: '要素',
      object: 'P1',
      standardValue: 'e1',
      studentValue: 'e2',
      note: '少选',
      startOffset: 3,
      endOffset: 8
    })
    expect(current.standard).toBe('e1')
    expect(current.student).toBe('e2')
    expect(current.startOffset).toBe(3)
    expect(current.endOffset).toBe(8)
    expect(differencesOf([{ type: 'a' }, null])).toHaveLength(1)
  })

  it('作答内容与附件字段兼容', () => {
    expect(answerText('{"cut":["1","2"],"relation":["S(P1,P2)"]}')).toContain('切分')
    expect(answerText('{"answer":"A"}')).toBe('A')
    expect(attachmentOf({ fileId: 'f1', fileName: '讲义.pdf', fileFormat: 'pdf' }))
      .toEqual({ fileId: 'f1', fileName: '讲义.pdf', fileFormat: 'pdf', label: '讲义.pdf' })
    expect(attachmentOf({ fileId: 'f2', fileFormat: 'docx' }).label).toBe('附件.docx')
  })
})
