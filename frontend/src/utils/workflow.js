// 任务流程模板（与后端 TaskWorkflow 冻结配置保持一致）
// 最终确认始终需要，不提供关闭项。

export const WORKFLOW_TEMPLATES = [
  {
    value: 'FULL',
    label: '完整',
    description: '切分 → 标注和图示 → 图示审查 → 最终确认',
    cuttingRequired: true,
    structuredRequired: true,
    diagramReviewRequired: true
  },
  {
    value: 'DIRECT_STRUCTURED',
    label: '直接标注',
    description: '标注和图示 → 图示审查 → 最终确认（跳过统一切分）',
    cuttingRequired: false,
    structuredRequired: true,
    diagramReviewRequired: true
  },
  {
    value: 'LIGHT',
    label: '无图示审查',
    description: '切分 → 标注和图示 → 最终确认（不做图示审查）',
    cuttingRequired: true,
    structuredRequired: true,
    diagramReviewRequired: false
  }
]

export const WORKFLOW_TEMPLATE_MAP = Object.fromEntries(
  WORKFLOW_TEMPLATES.map((t) => [t.value, t])
)

export const DEFAULT_WORKFLOW_TEMPLATE = 'FULL'

export function templateLabel(template) {
  return WORKFLOW_TEMPLATE_MAP[template]?.label || ''
}

export function templateDescription(template) {
  return WORKFLOW_TEMPLATE_MAP[template]?.description || ''
}

// 生成创建任务 body 中的 workflow 对象：模板决定切分/结构化/图示审查，仲裁开关独立。
export function buildWorkflow(template = DEFAULT_WORKFLOW_TEMPLATE, arbitrationRequired = true) {
  const preset = WORKFLOW_TEMPLATE_MAP[template] || WORKFLOW_TEMPLATE_MAP[DEFAULT_WORKFLOW_TEMPLATE]
  return {
    template: preset.value,
    cuttingRequired: preset.cuttingRequired,
    structuredRequired: preset.structuredRequired,
    diagramReviewRequired: preset.diagramReviewRequired,
    arbitrationRequired: !!arbitrationRequired
  }
}

// 兼容后端缺省/旧任务：按模板补齐缺失的布尔项，模板也缺失时按各开关推断。
export function normalizeWorkflow(workflow) {
  if (!workflow) return buildWorkflow(DEFAULT_WORKFLOW_TEMPLATE, true)
  const template = workflow.template && WORKFLOW_TEMPLATE_MAP[workflow.template]
    ? workflow.template
    : (workflow.cuttingRequired === false ? 'DIRECT_STRUCTURED'
      : (workflow.diagramReviewRequired === false ? 'LIGHT' : DEFAULT_WORKFLOW_TEMPLATE))
  const base = buildWorkflow(template, workflow.arbitrationRequired !== false)
  return {
    ...base,
    cuttingRequired: workflow.cuttingRequired != null ? !!workflow.cuttingRequired : base.cuttingRequired,
    structuredRequired: workflow.structuredRequired != null ? !!workflow.structuredRequired : base.structuredRequired,
    diagramReviewRequired: workflow.diagramReviewRequired != null
      ? !!workflow.diagramReviewRequired
      : base.diagramReviewRequired,
    arbitrationRequired: workflow.arbitrationRequired != null
      ? !!workflow.arbitrationRequired
      : base.arbitrationRequired
  }
}

export function workflowLabel(workflow) {
  if (!workflow) return ''
  const wf = normalizeWorkflow(workflow)
  return templateLabel(wf.template) || '自定义'
}

export function arbitrationLabel(workflow) {
  if (!workflow) return ''
  return normalizeWorkflow(workflow).arbitrationRequired ? '需仲裁' : '免仲裁'
}

// 仲裁开关决定最少标注员：需仲裁（多人比对）至少 2 人，免仲裁至少 1 人。
export function minAnnotators(workflow) {
  return normalizeWorkflow(workflow).arbitrationRequired ? 2 : 1
}
