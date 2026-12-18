import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getCredential } from '@/utils/session'
import { authApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { modulePrefixes } from '@/utils/nav'

const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { public: true, title: '登录' }
  },
  {
    path: '/select',
    name: 'select',
    component: () => import('@/views/select/SelectView.vue'),
    meta: { title: '选择系统与身份' }
  },
  {
    path: '/',
    component: () => import('@/layouts/AppLayout.vue'),
    children: [
      { path: '', name: 'home', component: () => import('@/views/home/HomeView.vue'), meta: { title: '工作台' } },
      { path: 'notifications', name: 'notifications', component: () => import('@/views/notification/NotificationsView.vue'), meta: { title: '我的通知' } },
      { path: 'profile', name: 'profile', component: () => import('@/views/profile/ProfileView.vue'), meta: { title: '个人资料' } },
      // —— 公共资料（所有身份可读） ——
      { path: 'library', redirect: '/library/guides' },
      { path: 'library/guides', name: 'library-guides', component: () => import('@/views/library/GuideLibraryView.vue'), meta: { title: '资料阅读' } },
      { path: 'library/faqs', name: 'library-faqs', component: () => import('@/views/library/FaqDocumentsView.vue'), meta: { title: '疑难问题文档' } },
      { path: 'ai/providers', name: 'ai-providers', component: () => import('@/views/ai/AiProvidersView.vue'), meta: { title: 'AI供应商' } },
      { path: 'ai/conversations', name: 'ai-conversations', component: () => import('@/views/ai/AiConversationsView.vue'), meta: { title: 'AI对话记录' } },
      { path: 'annotate', name: 'annotate', component: () => import('@/views/annotate/AnnotateView.vue'), meta: { title: '标注任务' } },

      // —— 分析中心（教师 / 仲裁员 / 任务管理者 / 总管理员 / 标注员） ——
      { path: 'analytics', name: 'analytics', component: () => import('@/views/analytics/AnalyticsView.vue'), meta: { title: '分析中心' } },

      // —— 管理后台 ——
      { path: 'admin/unit-applications', name: 'admin-unit-applications', component: () => import('@/views/admin/UnitApplicationsView.vue'), meta: { title: '新单位申请' } },
      { path: 'admin/units', name: 'admin-units', component: () => import('@/views/admin/UnitsView.vue'), meta: { title: '单位管理' } },
      { path: 'admin/apply', name: 'admin-apply', component: () => import('@/views/admin/ApplyView.vue'), meta: { title: '账号申请' } },
      { path: 'admin/accounts', name: 'admin-accounts', component: () => import('@/views/admin/AccountsView.vue'), meta: { title: '账号列表' } },
      { path: 'admin/guide', name: 'admin-guide', component: () => import('@/views/admin/GuideView.vue'), meta: { title: '标注指南' } },
      { path: 'admin/overview', name: 'admin-overview', component: () => import('@/views/admin/OverviewView.vue'), meta: { title: '总体情况' } },

      // —— 任务管理 ——
      { path: 'task/documents', name: 'task-documents', component: () => import('@/views/task/DocumentListView.vue'), meta: { title: '文书列表' } },
      { path: 'task/list', name: 'task-list', component: () => import('@/views/task/TaskListView.vue'), meta: { title: '全部任务' } },
      { path: 'task/progress', name: 'task-progress', component: () => import('@/views/task/TaskProgressView.vue'), meta: { title: '任务进度' } },
      { path: 'export', name: 'export', component: () => import('@/views/export/ExportView.vue'), meta: { title: '导出' } },

      // —— 查看与裁定 ——
      { path: 'arbiter/compare', redirect: (to) => ({ path: '/arbiter/decide', query: to.query }) },
      { path: 'arbiter/decide', name: 'arbiter-decide', component: () => import('@/views/arbiter/DecideView.vue'), meta: { title: '裁定任务' } },
      { path: 'arbiter/review', name: 'arbiter-review', component: () => import('@/views/arbiter/ReviewView.vue'), meta: { title: '图示审查' } },
      { path: 'arbiter/final', name: 'arbiter-final', component: () => import('@/views/arbiter/FinalView.vue'), meta: { title: '最终确认' } },
      { path: 'expert/questions', name: 'expert-questions', component: () => import('@/views/arbiter/ExpertQuestionsView.vue'), meta: { title: '专家问题' } },

      // —— 教师 ——
      { path: 'teacher/documents', name: 'teacher-documents', component: () => import('@/views/teacher/TeacherDocumentsView.vue'), meta: { title: '上传文书' } },
      { path: 'teacher/points', name: 'teacher-points', component: () => import('@/views/teacher/PointsView.vue'), meta: { title: '知识点' } },
      { path: 'teacher/materials', name: 'teacher-materials', component: () => import('@/views/teacher/MaterialsView.vue'), meta: { title: '学习材料' } },
      { path: 'teacher/exercises', name: 'teacher-exercises', component: () => import('@/views/teacher/ExercisesView.vue'), meta: { title: '练习任务' } },
      { path: 'teacher/class-learning', name: 'teacher-class-learning', component: () => import('@/views/teacher/ClassLearningView.vue'), meta: { title: '班级学习情况' } },
      { path: 'teacher/targeted', name: 'teacher-targeted', component: () => import('@/views/teacher/TargetedView.vue'), meta: { title: '针对性练习' } },
      { path: 'teacher/feedback', name: 'teacher-feedback', component: () => import('@/views/teacher/FeedbackView.vue'), meta: { title: '教师反馈' } },

      // —— 学生 ——
      { path: 'student/materials', name: 'student-materials', component: () => import('@/views/student/StudentMaterialsView.vue'), meta: { title: '学习材料' } },
      { path: 'student/exercises', name: 'student-exercises', component: () => import('@/views/student/StudentExercisesView.vue'), meta: { title: '练习任务' } },
      { path: 'student/answer', name: 'student-answer', component: () => import('@/views/student/AnswerView.vue'), meta: { title: '作答' } },
      { path: 'student/records', name: 'student-records', component: () => import('@/views/student/RecordsView.vue'), meta: { title: '作答记录' } },
      { path: 'student/learning', name: 'student-learning', component: () => import('@/views/student/LearningView.vue'), meta: { title: '学习情况' } },

      // —— 单位管理员 ——
      { path: 'unit-admin/applications', name: 'unit-admin-applications', component: () => import('@/views/unitAdmin/UnitApplicationsView.vue'), meta: { title: '本单位账号审批' } },
      { path: 'unit-admin/members', name: 'unit-admin-members', component: () => import('@/views/unitAdmin/UnitMembersView.vue'), meta: { title: '单位成员' } },

      // —— 教学系统管理员 ——
      { path: 'teaching-admin/apply', name: 'teaching-admin-apply', component: () => import('@/views/teachingAdmin/TeachingApplyView.vue'), meta: { title: '账号申请' } },
      { path: 'teaching-admin/import', name: 'teaching-admin-import', component: () => import('@/views/teachingAdmin/ImportView.vue'), meta: { title: '导入班级和学生名单' } },
      { path: 'teaching-admin/classes', name: 'teaching-admin-classes', component: () => import('@/views/teachingAdmin/ClassesView.vue'), meta: { title: '班级管理' } },
      { path: 'teaching-admin/accounts', name: 'teaching-admin-accounts', component: () => import('@/views/teachingAdmin/TeachingAccountsView.vue'), meta: { title: '账号管理' } },

      // 未匹配路由给出明确 404，而不是静默回首页。
      { path: ':pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue'), meta: { title: '页面不存在' } }
    ]
  },
  { path: '/apply', redirect: '/login' }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(async (to) => {
  const cred = getCredential()
  if (!to.meta.public && !cred) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  const auth = useAuthStore()
  // 已登录但未选身份，只能去选择页
  if (!to.meta.public && to.name !== 'select' && !auth.identity) {
    return { name: 'select', query: to.fullPath !== '/' ? { redirect: to.fullPath } : {} }
  }
  // 角色鉴权：路径必须在当前身份可访问的模块内（公开页、选择系统/身份页、通知页除外）
  if (auth.identity && !to.meta.public && to.name !== 'select'
      && to.name !== 'notifications' && to.name !== 'profile'
      && to.name !== 'not-found' && to.path !== '/') {
    const allowed = modulePrefixes(auth.identity).some((p) => to.path.startsWith(p))
    if (!allowed) {
      const deepLink = to.query.taskId || to.query.documentId || to.query.exerciseId
      if (deepLink) {
        // 深链可能属于另一个身份：若账号确实有可用身份，先让用户切换；
        // 若没有，明确说明原因，避免只弹一句“无权访问”。
        try {
          const payload = await authApi.options()
          const options = payload?.options || []
          const switchable = options.some((option) =>
            modulePrefixes(option.identity).some((prefix) => to.path.startsWith(prefix)))
          if (switchable) {
            ElMessage.info('当前身份无权访问，请切换到有权限的身份')
            return { path: '/select', query: { redirect: to.fullPath } }
          }
        } catch (e) {
          // 读取身份列表失败时走下面的明确提示
        }
        ElMessage.warning('该链接需要其他身份，当前账号没有访问权限')
        return { path: '/' }
      }
      ElMessage.warning('当前身份无权访问该页面')
      return { path: '/' }
    }
  }
  return true
})

router.afterEach((to) => {
  document.title = (to.meta.title ? to.meta.title + ' · ' : '') + '法律论证标注与教学支持系统'
})

export default router
