import { describe, expect, it } from 'vitest'
import { isOwnArbiter, isOwnFinalReviewer } from '@/utils/workbenchFilters'

describe('最终审查人流程：任务归属拆分', () => {
  it('按 arbiterId 判定仲裁员归属，缺少字段的旧数据保持可见', () => {
    expect(isOwnArbiter({ raw: { arbiterId: 'u6', finalReviewerId: 'u9' } }, 'u6')).toBe(true)
    expect(isOwnArbiter({ raw: { arbiterId: 'u6', finalReviewerId: 'u9' } }, 'u9')).toBe(false)
    expect(isOwnArbiter({ arbiterId: 'u6' }, 'u6')).toBe(true)
    expect(isOwnArbiter({ arbiterId: 'u6' }, 'u9')).toBe(false)
    // 旧数据 / Mock 缺少 arbiterId 时不误隐藏
    expect(isOwnArbiter({ raw: {} }, 'u9')).toBe(true)
    expect(isOwnArbiter({ phase: 'CUTTING_ARBITRATING' }, 'u9')).toBe(true)
    expect(isOwnArbiter(null, 'u6')).toBe(false)
  })

  it('最终审查人优先取 finalReviewerId，未设置时默认同仲裁员', () => {
    const distinct = { raw: { arbiterId: 'u6', finalReviewerId: 'u9' } }
    expect(isOwnFinalReviewer(distinct, 'u9')).toBe(true)
    expect(isOwnFinalReviewer(distinct, 'u6')).toBe(false)

    const defaulted = { raw: { arbiterId: 'u6', finalReviewerId: 'u9' } }
    delete defaulted.raw.finalReviewerId
    expect(isOwnFinalReviewer(defaulted, 'u6')).toBe(true)
    expect(isOwnFinalReviewer(defaulted, 'u9')).toBe(false)
    expect(isOwnFinalReviewer({ arbiterId: 'u6', finalReviewerId: '' }, 'u6')).toBe(true)
    expect(isOwnFinalReviewer({ arbiterId: 'u6', finalReviewerId: 'u9' }, 'u9')).toBe(true)
  })

  it('缺少归属字段时保持原行为，缺少当前账号且存在归属字段时不匹配', () => {
    expect(isOwnFinalReviewer({ raw: {} }, 'u9')).toBe(true)
    expect(isOwnFinalReviewer({ phase: 'FINAL_CONFIRM_PENDING' }, 'u9')).toBe(true)
    expect(isOwnFinalReviewer(null, 'u9')).toBe(false)
    expect(isOwnArbiter({ arbiterId: 'u6' }, null)).toBe(false)
    expect(isOwnFinalReviewer({ finalReviewerId: 'u9' }, undefined)).toBe(false)
  })
})
