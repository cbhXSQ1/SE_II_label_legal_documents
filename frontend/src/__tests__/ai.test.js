import { afterEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import {
  AI_FIELD_LIMITS,
  actionLabel,
  actionPendingText,
  checkFieldLimit,
  clampText,
  collectFieldLimitErrors,
  compactContext,
  conversationDisplayTitle,
  notifyTruncated,
  readableErrorMessage,
  takeBoundedText,
  toolLabel
} from '@/utils/ai'

afterEach(() => {
  vi.restoreAllMocks()
})

describe('AI 动作与工具名称映射', () => {
  it('已知动作编码映射为中文，不直接暴露内部编码', () => {
    expect(actionLabel('CUTTING_ANNOTATE')).toBe('切分 AI 标注')
    expect(actionLabel('ELEMENT_ANNOTATE')).toBe('要素 AI 标注')
    expect(actionLabel('STRUCTURED_ANNOTATE')).toBe('结构化 AI 标注')
    expect(actionLabel('RELATION_ANNOTATE')).toBe('关系 AI 标注')
    expect(actionLabel('ARBITRATION_REASON')).toBe('AI 裁定理由')
    expect(actionLabel('EXPERT_REPORT')).toBe('专家问题报告')
    expect(actionLabel('STUDENT_CUT_REVIEW')).toBe('AI 切分点评')
    expect(actionLabel('UNKNOWN_INTERNAL_ACTION')).toBe('AI 助手')
    expect(actionLabel('')).toBe('')
  })

  it('等待文案区分拆分后的要素/关系动作', () => {
    expect(actionPendingText('ELEMENT_ANNOTATE')).toContain('统一切分生成要素标注')
    expect(actionPendingText('RELATION_ANNOTATE')).toContain('关系标注')
    expect(actionPendingText('NO_SUCH_ACTION')).toBe('正在结合当前页面上下文思考…')
  })

  it('工具名称映射为中文并可兜底', () => {
    expect(toolLabel('set_ai_element_column')).toBe('AI 要素标注')
    expect(toolLabel('fill_decision_draft')).toBe('裁定理由草稿')
    expect(toolLabel('some_internal_tool')).toBe('AI 工具')
    expect(toolLabel('普通工具')).toBe('普通工具')
  })
})

describe('AI 字段截断与提示', () => {
  it('clampText 按上限截断并保留原长度', () => {
    const long = 'a'.repeat(310)
    const result = clampText(long, AI_FIELD_LIMITS.reason)
    expect(result.text).toHaveLength(300)
    expect(result.truncated).toBe(true)
    expect(result.originalLength).toBe(310)
    expect(clampText('短理由', 300)).toMatchObject({ text: '短理由', truncated: false })
    expect(clampText(null, 10).text).toBe('')
  })

  it('takeBoundedText 收集截断字段标签，未超限时不提示', () => {
    const labels = []
    const text = takeBoundedText('x'.repeat(520), AI_FIELD_LIMITS.cutReason, '切分理由', labels)
    expect(text).toHaveLength(500)
    expect(labels).toHaveLength(1)
    expect(labels[0]).toContain('切分理由')
    expect(labels[0]).toContain('500')

    const noLabels = []
    takeBoundedText('正常内容', 500, '切分理由', noLabels)
    expect(noLabels).toEqual([])
  })

  it('notifyTruncated 只在有截断字段时调用 ElMessage 提示', () => {
    const spy = vi.spyOn(ElMessage, 'warning').mockImplementation(() => {})
    notifyTruncated([])
    expect(spy).not.toHaveBeenCalled()
    notifyTruncated(['裁定理由（上限 300 字，原 463 字）'])
    expect(spy).toHaveBeenCalledTimes(1)
    expect(String(spy.mock.calls[0][0])).toContain('已自动截断')
  })

  it('checkFieldLimit 按 trim 后字符数校验并返回实际长度', () => {
    expect(checkFieldLimit('a'.repeat(300), AI_FIELD_LIMITS.reason)).toMatchObject({
      exceeded: false, actualLength: 300, maxLength: 300, remaining: 0
    })
    const over = checkFieldLimit('  ' + 'a'.repeat(301) + '  ', AI_FIELD_LIMITS.reason)
    expect(over).toMatchObject({ exceeded: true, actualLength: 301, maxLength: 300, remaining: 0 })
    expect(checkFieldLimit(null, 10)).toMatchObject({ exceeded: false, actualLength: 0 })
  })

  it('collectFieldLimitErrors 汇总超限字段并返回可回传给模型的错误结果', () => {
    const ok = collectFieldLimitErrors([
      { field: 'reason', label: '裁定理由', value: 'a'.repeat(300), maxLength: 300 }
    ])
    expect(ok.ok).toBe(true)
    expect(ok.error).toBe('')

    const bad = collectFieldLimitErrors([
      { field: 'reason', label: '裁定理由', value: 'a'.repeat(318), maxLength: 300 },
      { field: 'note', label: '备注', value: '正常', maxLength: 2000 }
    ])
    expect(bad.ok).toBe(false)
    expect(bad.violations).toEqual([
      { field: 'reason', label: '裁定理由', actualLength: 318, maxLength: 300 }
    ])
    expect(bad.summary).toContain('318/300')
    expect(bad.error).toContain('裁定理由[reason]')
    expect(bad.error).toContain('超出字数上限')
    expect(bad.error).toContain('重新调用工具')
  })
})

describe('上下文与对话标题兜底', () => {
  it('compactContext 去除空值但保留 false/0', () => {
    expect(compactContext({
      a: 1, b: '', c: null, d: undefined, e: false, f: 0, nested: { x: 1 }
    })).toEqual({ a: 1, e: false, f: 0, nested: { x: 1 } })
  })

  it('conversationDisplayTitle 不显示原始 aiconv_ 编号', () => {
    expect(conversationDisplayTitle({ conversationId: 'aiconv_123', title: 'aiconv_123' }, '当前对话')).toBe('当前对话')
    expect(conversationDisplayTitle({ conversationId: 'aiconv_123', title: 'aiconv_xxx' }, '当前对话')).toBe('当前对话')
    expect(conversationDisplayTitle({ conversationId: 'aiconv_123', title: '真实标题' }, '当前对话')).toBe('真实标题')
    expect(conversationDisplayTitle(null, '当前对话')).toBe('当前对话')
  })

  it('readableErrorMessage 保留中文业务信息并把英文/网络错误转为中文', () => {
    expect(readableErrorMessage(new Error('无权访问该对话'), '加载失败')).toBe('无权访问该对话')
    expect(readableErrorMessage({ message: 'Network Error' }, '加载失败')).toContain('网络连接失败')
    expect(readableErrorMessage({ message: 'timeout of 10000ms exceeded' }, '加载失败')).toBe('请求超时，请重试')
    expect(readableErrorMessage({ response: { status: 500, data: {} } }, '加载失败')).toContain('服务暂时不可用')
    expect(readableErrorMessage({ response: { status: 404, data: {} } }, '加载失败')).toContain('接口不存在')
    expect(readableErrorMessage({ message: 'Request failed with status code 400' }, '加载失败')).toBe('加载失败')
  })
})
