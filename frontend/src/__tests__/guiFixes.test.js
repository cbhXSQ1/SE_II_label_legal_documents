import { describe, expect, it } from 'vitest'
import { fmtDateTimeSeconds } from '@/utils/format'
import { isNotInClassMessage } from '@/utils/classEnrollment'
import { resolveUnifiedCutSourceName } from '@/utils/unifiedCutPresentation'

describe('GUI/UC 展示辅助函数', () => {
  it('填写时间统一格式化为 YYYY-MM-DD HH:mm:ss', () => {
    expect(fmtDateTimeSeconds('2026-12-15T07:30:31.668815')).toBe('2026-12-15 07:30:31')
    expect(fmtDateTimeSeconds('2026-12-15 07:30:31')).toBe('2026-12-15 07:30:31')
    expect(fmtDateTimeSeconds('2026-12-15T07:30')).toBe('2026-12-15 07:30:00')
    expect(fmtDateTimeSeconds(null)).toBe('')
    expect(fmtDateTimeSeconds('')).toBe('')
  })

  it('识别“学生尚未加入班级”业务状态', () => {
    expect(isNotInClassMessage('学生尚未加入班级')).toBe(true)
    expect(isNotInClassMessage(new Error('学生尚未加入班级'))).toBe(true)
    expect(isNotInClassMessage({ response: { data: { message: '学生尚未加入班级' } } })).toBe(true)
    expect(isNotInClassMessage('网络连接失败，请重试')).toBe(false)
    expect(isNotInClassMessage(new Error('请求超时，请重试'))).toBe(false)
    expect(isNotInClassMessage('')).toBe(false)
  })

  it('统一切分来源优先使用姓名，缺失时按标注员 ID 映射姓名', () => {
    const taskInfo = {
      annotatorIds: ['u3', 'u4'],
      annotators: ['刘标注', '陈标注']
    }
    expect(resolveUnifiedCutSourceName({ unifiedCutSourceName: '刘标注' }, taskInfo)).toBe('刘标注')
    expect(resolveUnifiedCutSourceName({ unifiedCutSourceAnnotatorId: 'u4' }, taskInfo)).toBe('陈标注')
    expect(resolveUnifiedCutSourceName({ unifiedCutSourceAnnotatorId: 'u8' }, taskInfo)).toBe('')
    expect(resolveUnifiedCutSourceName({ unifiedCutSourceAnnotatorId: 'u3' }, {})).toBe('')
    expect(resolveUnifiedCutSourceName(null, taskInfo)).toBe('')
  })
})
