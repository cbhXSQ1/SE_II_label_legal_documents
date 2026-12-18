// 各身份对应的导航信息架构：首项统一为工作台，均包含“我的通知”。
const HOME_NAV = { path: '/', title: '工作台' }
const NOTIFICATIONS_NAV = { path: '/notifications', title: '我的通知' }

// 所有身份共享的公共资料目录（AI供应商仅 ADMIN 导航显示，路由保持）
const LIBRARY_NAV = [
  { path: '/library/guides', title: '资料阅读' },
  { path: '/library/faqs', title: '疑难问题文档' },
  { path: '/ai/conversations', title: 'AI对话记录' }
]
const ADMIN_AI_NAV = { path: '/ai/providers', title: 'AI供应商' }

// 各身份对应的侧边导航
export function navFor(identity) {
  let items = []
  let includeAdminAi = false
  switch (identity) {
    case 'ADMIN':
      items = [
        HOME_NAV,
        { path: '/admin/apply', title: '账号申请' },
        { path: '/admin/unit-applications', title: '新单位申请' },
        { path: '/admin/units', title: '单位管理' },
        { path: '/admin/accounts', title: '账号列表' },
        { path: '/admin/guide', title: '标注指南' },
        { path: '/admin/overview', title: '总体情况' },
        { path: '/analytics', title: '分析中心' },
        NOTIFICATIONS_NAV
      ]
      includeAdminAi = true
      break
    case 'UNIT_ADMIN':
      items = [
        HOME_NAV,
        { path: '/unit-admin/applications', title: '账号审批' },
        { path: '/unit-admin/members', title: '单位成员' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'TEACHING_ADMIN':
      items = [
        HOME_NAV,
        { path: '/teaching-admin/apply', title: '账号审批' },
        { path: '/teaching-admin/import', title: '导入班级名单' },
        { path: '/teaching-admin/classes', title: '班级管理' },
        { path: '/teaching-admin/accounts', title: '账号管理' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'TASK_MANAGER':
      items = [
        HOME_NAV,
        { path: '/task/list', title: '全部任务' },
        { path: '/task/documents', title: '文书列表' },
        { path: '/export', title: '导出' },
        { path: '/analytics', title: '分析中心' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'ANNOTATOR':
      items = [
        HOME_NAV,
        { path: '/annotate', title: '标注任务' },
        { path: '/analytics', title: '分析中心' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'ARBITER':
      items = [
        HOME_NAV,
        { path: '/arbiter/decide', title: '裁定任务' },
        { path: '/arbiter/review', title: '图示审查' },
        { path: '/arbiter/final', title: '最终确认' },
        { path: '/analytics', title: '分析中心' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'EXPERT':
      items = [
        HOME_NAV,
        { path: '/expert/questions', title: '专家问题' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'TEACHER':
      items = [
        HOME_NAV,
        { path: '/teacher/documents', title: '上传文书' },
        { path: '/teacher/points', title: '知识点' },
        { path: '/teacher/materials', title: '学习材料' },
        { path: '/teacher/exercises', title: '练习任务' },
        { path: '/teacher/class-learning', title: '班级学习情况' },
        { path: '/teacher/targeted', title: '针对性练习' },
        { path: '/teacher/feedback', title: '教师反馈' },
        { path: '/analytics', title: '分析中心' },
        NOTIFICATIONS_NAV
      ]
      break
    case 'STUDENT':
      items = [
        HOME_NAV,
        { path: '/student/materials', title: '学习材料' },
        { path: '/student/exercises', title: '练习任务' },
        { path: '/student/records', title: '作答记录' },
        { path: '/student/learning', title: '学习情况' },
        NOTIFICATIONS_NAV
      ]
      break
    default:
      items = []
  }
  return [...items, ...LIBRARY_NAV, ...(includeAdminAi ? [ADMIN_AI_NAV] : [])]
}

// 各身份可访问的路由前缀（用于路由鉴权）
export function modulePrefixes(identity) {
  const map = {
    ADMIN: ['/admin', '/analytics', '/arbiter/review', '/library', '/ai'],
    UNIT_ADMIN: ['/unit-admin', '/library', '/ai'],
    TEACHING_ADMIN: ['/teaching-admin', '/library', '/ai'],
    TASK_MANAGER: ['/task', '/export', '/analytics', '/arbiter/review', '/library', '/ai'],
    ANNOTATOR: ['/annotate', '/task/progress', '/analytics', '/arbiter/review', '/library', '/ai'],
    ARBITER: ['/arbiter', '/task/progress', '/analytics', '/library', '/ai'],
    EXPERT: ['/expert', '/library', '/ai'],
    TEACHER: ['/teacher', '/analytics', '/library', '/ai'],
    STUDENT: ['/student', '/library', '/ai']
  }
  return map[identity] || []
}

const PUBLIC_ACCESS_PATHS = new Set(['/', '/notifications', '/profile'])

// 登录/选择身份后校验 redirect 是否属于当前身份可访问范围，避免旧页面或上一个账号的 redirect
// 带着新登录身份跳到无权页面并弹出“当前身份无权访问该页面”。
export function canAccessPath(identity, target) {
  if (!identity || typeof target !== 'string') return false
  if (!target.startsWith('/') || target.startsWith('//')) return false
  let path = '/'
  try {
    path = new URL(target, 'http://local.invalid').pathname || '/'
  } catch (e) {
    path = target.split(/[?#]/)[0] || '/'
  }
  if (PUBLIC_ACCESS_PATHS.has(path)) return true
  return modulePrefixes(identity).some((prefix) => path === prefix || path.startsWith(prefix + '/'))
}
