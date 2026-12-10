import { describe, expect, it } from 'vitest'
import {
  buildWorkflow,
  minAnnotators,
  normalizeWorkflow,
  workflowLabel
} from '@/utils/workflow'

describe('workflow utils', () => {
  it('按模板生成固定流程配置，仲裁独立', () => {
    expect(buildWorkflow('FULL', false)).toMatchObject({
      template: 'FULL',
      cuttingRequired: true,
      structuredRequired: true,
      diagramReviewRequired: true,
      arbitrationRequired: false
    })
    expect(buildWorkflow('DIRECT_STRUCTURED', true)).toMatchObject({
      template: 'DIRECT_STRUCTURED',
      cuttingRequired: false,
      structuredRequired: true,
      diagramReviewRequired: true,
      arbitrationRequired: true
    })
    expect(buildWorkflow('LIGHT', true)).toMatchObject({
      template: 'LIGHT',
      cuttingRequired: true,
      diagramReviewRequired: false
    })
  })

  it('旧任务缺少配置时按开关推断模板', () => {
    expect(normalizeWorkflow({ cuttingRequired: false })).toMatchObject({
      template: 'DIRECT_STRUCTURED',
      cuttingRequired: false
    })
    expect(normalizeWorkflow({ cuttingRequired: true, diagramReviewRequired: false }))
      .toMatchObject({ template: 'LIGHT', diagramReviewRequired: false })
    expect(normalizeWorkflow(null)).toMatchObject({ template: 'FULL' })
  })

  it('仲裁开关决定最少标注员', () => {
    expect(minAnnotators(buildWorkflow('FULL', true))).toBe(2)
    expect(minAnnotators(buildWorkflow('FULL', false))).toBe(1)
    expect(minAnnotators(null)).toBe(2)
  })

  it('流程标签可读', () => {
    expect(workflowLabel(buildWorkflow('DIRECT_STRUCTURED', true))).toBe('直接结构化')
  })
})
