// 账号角色组合规则（与后端 AccountRule.checkRoleCombination 保持一致）
const ADMIN = 'ADMIN'
const TEACHING_ADMIN = 'TEACHING_ADMIN'
const TEACHING_BUSINESS = ['TEACHER', 'STUDENT']

export const ROLE_CONFLICT_MESSAGES = {
  ADMIN: '管理员不能与学生、教师、标注员等业务身份同时授予',
  TEACHING_ADMIN: '教学系统管理员不能与教师或学生身份同时授予'
}

// 返回空字符串表示组合合法；否则返回可直接展示的业务错误信息。
export function roleCombinationError(roles = []) {
  const selected = new Set((roles || []).filter(Boolean))
  if (selected.has(ADMIN)) {
    const hasBusinessRole = [...selected].some((role) => role !== ADMIN && role !== TEACHING_ADMIN)
    if (hasBusinessRole) return ROLE_CONFLICT_MESSAGES.ADMIN
  }
  if (selected.has(TEACHING_ADMIN) && TEACHING_BUSINESS.some((role) => selected.has(role))) {
    return ROLE_CONFLICT_MESSAGES.TEACHING_ADMIN
  }
  return ''
}

// 复选框是否应禁用：已选中永远可取消，未选中则判断加入后是否会冲突。
export function roleDisabled(role, selectedRoles = []) {
  const selected = (selectedRoles || []).filter(Boolean)
  if (selected.includes(role)) return false
  return Boolean(roleCombinationError([...selected, role]))
}
