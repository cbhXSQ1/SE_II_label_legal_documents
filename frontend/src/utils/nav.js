// 所有身份共享的公共资料目录
const LIBRARY_NAV = [
  { path: '/library/guides', title: '资料阅读' },
  { path: '/library/faqs', title: '疑难问题文档' },
  { path: '/ai/providers', title: 'AI供应商' },
  { path: '/ai/conversations', title: 'AI对话记录' }
]

// 各身份对应的侧边导航
export function navFor(identity) {
  let items = []
  switch (identity) {
    case 'ADMIN':
      items = [
        { path: '/admin/unit-applications', title: '新单位审批' },
        { path: '/admin/units', title: '单位管理' },
        { path: '/admin/accounts', title: '账号列表' },
        { path: '/admin/guide', title: '标注指南' },
        { path: '/admin/overview', title: '总体情况' }
      ]
      break
    case 'UNIT_ADMIN':
      items = [
        { path: '/unit-admin/applications', title: '账号审批' },
        { path: '/unit-admin/members', title: '单位成员' }
      ]
      break
    case 'TEACHING_ADMIN':
      items = [
        { path: '/teaching-admin/apply', title: '账号申请' },
        { path: '/teaching-admin/import', title: '导入班级名单' },
        { path: '/teaching-admin/classes', title: '班级管理' },
        { path: '/teaching-admin/accounts', title: '账号管理' }
      ]
      break
    case 'TASK_MANAGER':
      items = [
        { path: '/', title: '任务总览' },
        { path: '/task/documents', title: '文书列表' },
        { path: '/task/list', title: '任务列表' },
        { path: '/task/progress', title: '任务进度' },
        { path: '/export', title: '导出' }
      ]
      break
    case 'ANNOTATOR':
      items = [
        { path: '/', title: '我的任务' },
        { path: '/annotate', title: '标注工作台' }
      ]
      break
    case 'ARBITER':
      // 图示审查与最终版本都收敛到“最终确认”页内的子项入口，不再单独占菜单
      items = [
        { path: '/', title: '我的任务' },
        { path: '/arbiter/decide', title: '比对与裁定' },
        { path: '/arbiter/final', title: '最终确认' }
      ]
      break
    case 'EXPERT':
      items = [{ path: '/expert/questions', title: '待回复问题' }]
      break
    case 'TEACHER':
      items = [
        { path: '/teacher/documents', title: '上传文书' },
        { path: '/teacher/points', title: '知识点' },
        { path: '/teacher/materials', title: '学习材料' },
        { path: '/teacher/exercises', title: '练习任务' },
        { path: '/teacher/class-learning', title: '班级学习情况' },
        { path: '/teacher/targeted', title: '针对性练习' },
        { path: '/teacher/feedback', title: '教师反馈' }
      ]
      break
    case 'STUDENT':
      items = [
        { path: '/student/materials', title: '学习材料' },
        { path: '/student/exercises', title: '练习任务' },
        { path: '/student/records', title: '作答记录' },
        { path: '/student/learning', title: '学习情况' }
      ]
      break
    default:
      items = []
  }
  return [...items, ...LIBRARY_NAV]
}

// 各身份可访问的路由前缀（用于路由鉴权）
export function modulePrefixes(identity) {
  const map = {
    ADMIN: ['/admin', '/arbiter/review', '/library', '/ai'],
    UNIT_ADMIN: ['/unit-admin', '/library', '/ai'],
    TEACHING_ADMIN: ['/teaching-admin', '/library', '/ai'],
    TASK_MANAGER: ['/task', '/export', '/arbiter/review', '/library', '/ai'],
    ANNOTATOR: ['/annotate', '/task/progress', '/arbiter/review', '/library', '/ai'],
    ARBITER: ['/arbiter', '/task/progress', '/library', '/ai'],
    EXPERT: ['/expert', '/library', '/ai'],
    TEACHER: ['/teacher', '/library', '/ai'],
    STUDENT: ['/student', '/library', '/ai']
  }
  return map[identity] || []
}
