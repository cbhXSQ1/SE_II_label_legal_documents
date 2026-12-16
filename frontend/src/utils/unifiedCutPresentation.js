// 解析最终确认页展示的统一切分来源标注员姓名。
// 后端 DocumentReadinessView 正常返回 unifiedCutSourceName；旧字段缺失时
// 用 unifiedCutSourceAnnotatorId 在任务标注员列表里按同位置映射姓名，
// 避免把内部账号 ID 直接展示给用户。
export function resolveUnifiedCutSourceName(doc, taskInfo) {
  if (!doc || typeof doc !== 'object') return ''
  const named = String(doc.unifiedCutSourceName || '').trim()
  if (named) return named
  const sourceId = String(doc.unifiedCutSourceAnnotatorId || '').trim()
  if (!sourceId) return ''
  const ids = Array.isArray(taskInfo?.annotatorIds) ? taskInfo.annotatorIds : []
  const names = Array.isArray(taskInfo?.annotators) ? taskInfo.annotators : []
  const index = ids.findIndex((id) => String(id || '') === sourceId)
  if (index >= 0) {
    const name = String(names[index] || '').trim()
    if (name && name !== sourceId) return name
  }
  return ''
}
