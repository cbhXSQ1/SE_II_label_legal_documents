import request from './request'

// ==================== 登录与身份 ====================
export const authApi = {
  login: (account, password) => request.post('/auth/login', { account, password }),
  select: (system, identity) => request.post('/auth/select', { system, identity }),
  logout: () => request.post('/auth/logout'),
  apply: (form) => request.post('/auth/apply', form),
  applicationStatus: (params) => request.get('/auth/application', { params }),
  units: () => request.get('/auth/units', { silent: true }),
  options: (config) => request.get('/auth/options', config || {})
}

export const profileApi = {
  get: () => request.get('/profile'),
  update: (payload) => request.put('/profile', payload),
  changePassword: (payload) => request.post('/profile/password', payload)
}

// ==================== 管理后台 ====================
export const adminApi = {
  applications: (params) => request.get('/admin/applications', { params }),
  review: (payload) => request.post('/admin/applications/review', payload),
  accounts: (params, config) => request.get('/admin/accounts', { params, ...(config || {}) }),
  updateRoles: (payload) => request.post('/admin/accounts/roles', payload),
  parseGuide: (payload) => request.post('/admin/guide/parse', payload),
  importGuide: (payload) => request.post('/admin/guide/import', payload),
  guide: () => request.get('/admin/guide'),
  guideDetail: (version) => request.get(`/admin/guide/${encodeURIComponent(version)}`),
  deleteGuide: (version) => request.delete(`/admin/guide/${encodeURIComponent(version)}`),
  overview: (params, config) => request.get('/admin/overview', { params, ...(config || {}) })
}

// ==================== 单位治理（单位管理员 / 总管理员） ====================
export const governanceApi = {
  // 单位管理员：本单位已有单位申请与成员
  unitApplications: (params) => request.get('/unit-admin/applications', { params }),
  reviewUnitApplication: (applicationId, payload) => request.post(`/unit-admin/applications/${encodeURIComponent(applicationId)}/review`, payload),
  unitMembers: (params) => request.get('/unit-admin/members', { params }),
  // 总管理员：新单位申请、单位管理与管理员任命
  newUnitApplications: (params) => request.get('/admin/unit-applications', { params }),
  reviewNewUnitApplication: (applicationId, payload) => request.post(`/admin/unit-applications/${encodeURIComponent(applicationId)}/review`, payload),
  units: (params) => request.get('/admin/units', { params }),
  updateUnitStatus: (unitId, status) => request.post(`/admin/units/${encodeURIComponent(unitId)}/status`, { status }),
  transferUnitAdmin: (unitId, payload) => request.post(`/admin/units/${encodeURIComponent(unitId)}/admin`, payload)
}

// ==================== 文书 ====================
export const documentApi = {
  list: (params, config) => request.get('/document/list', { params, ...(config || {}) }),
  upload: (payload) => request.post('/document/upload', payload),
  detail: (documentId, config) => request.get(`/document/${documentId}`, config || {}),
  saveCaseInfo: (documentId, payload) => request.post(`/document/${documentId}/case-info`, payload),
  updateReasonText: (documentId, payload) => request.post(`/document/${documentId}/reason-text`, payload),
  // 统一删除：未引用文书物理删除，已引用文书由后端归档并保留历史
  remove: (documentId, payload = {}) => request.post(`/document/${documentId}/delete`, payload)
}

// ==================== 用户 / 指南（公共查询） ====================
export const userApi = {
  list: (params) => request.get('/user/list', { params })
}
export const guideApi = {
  list: () => request.get('/guide/list'),
  content: (version, config = {}) => request.get(`/guide/${encodeURIComponent(version)}`, { silent: true, ...config })
}
export const referenceApi = {
  guides: () => request.get('/guide/list'),
  guide: (version, config = {}) => request.get(`/guide/${encodeURIComponent(version)}`, { silent: true, ...config }),
  guideDocument: (version, config = {}) => request.get(`/guide/${encodeURIComponent(version)}/document`, { silent: true, ...config }),
  guideThumbnail: (version, config = {}) => request.get(`/guide/${encodeURIComponent(version)}/thumbnail`, { silent: true, ...config }),
  guideFile: (version, config = {}) => request.get(`/guide/${encodeURIComponent(version)}/document/file`, { responseType: 'blob', silent: true, ...config }),
  faqs: (params, config = {}) => request.get('/reference/faqs', { params, ...config }),
  faq: (faqId, config = {}) => request.get(`/reference/faqs/${encodeURIComponent(faqId)}`, config),
  createFaq: (payload) => request.post('/reference/admin/faqs', payload),
  updateFaq: (faqId, payload) => request.put(`/reference/admin/faqs/${encodeURIComponent(faqId)}`, payload),
  deleteFaq: (faqId) => request.delete(`/reference/admin/faqs/${encodeURIComponent(faqId)}`)
}

// ==================== 任务 ====================
export const taskApi = {
  create: (payload) => request.post('/task/create', payload),
  publish: (taskId) => request.post(`/task/${taskId}/publish`),
  update: (taskId, payload) => request.post(`/task/${taskId}/update`, payload),
  withdraw: (taskId, payload) => request.post(`/task/${taskId}/withdraw`, payload),
  reopen: (taskId, payload) => request.post(`/task/${taskId}/reopen`, payload),
  myTasks: (params, config) => request.get('/task/my', { params, ...(config || {}) }),
  detail: (taskId, config) => request.get(`/task/${taskId}`, config),
  progress: (taskId, config = {}) => request.get(`/task/${taskId}/progress`, config),
  // 仅草稿可删除
  remove: (taskId) => request.post(`/task/${taskId}/delete`, {})
}

// ==================== 标注 ====================
export const annotationApi = {
  guide: (taskId, config) => request.get('/annotation/guide', { params: { taskId }, ...(config || {}) }),
  confirmGuide: (payload) => request.post('/annotation/confirm-guide', payload),
  load: (taskId, documentId, config) => request.get('/annotation/load', { params: { taskId, documentId }, ...(config || {}) }),
  saveDraft: (payload) => request.post('/annotation/draft', payload),
  submit: (payload) => request.post('/annotation/submit', payload)
}

// ==================== 裁定 ====================
export const adjudicationApi = {
  intervalConflicts: (params, config) => request.get('/adjudication/interval-conflicts', { params, ...(config || {}) }),
  resolvedDiagram: (params, config) => request.get('/adjudication/resolved-diagram', { params, ...(config || {}) }),
  submissionDiagrams: (params, config) => request.get('/adjudication/submission-diagrams', { params, ...(config || {}) }),
  reviewDiagram: (params, config) => request.get('/adjudication/review-diagram', { params, ...(config || {}) }),
  saveArbiterDiagram: (payload) => request.post('/adjudication/arbiter-diagram', payload),
  decide: (payload) => request.post('/adjudication/decide', payload),
  roundSubmit: (payload) => request.post('/adjudication/round-submit', payload),
  roundReturn: (payload) => request.post('/adjudication/round-return', payload),
  returnToRound: (payload) => request.post('/adjudication/return-to-round', payload),
  finalResult: (params, config) => request.get('/adjudication/final-result', { params, ...(config || {}) }),
  expertQuestion: (payload) => request.post('/adjudication/expert-question', payload),
  expertQuestions: (params) => request.get('/adjudication/expert-questions', { params }),
  // 仲裁员按任务查询专家问题与回复
  expertQuestionsOfTask: (taskId, config) => request.get('/adjudication/task-expert-questions', {
    params: { taskId },
    ...(config || {})
  }),
  expertReply: (payload) => request.post('/adjudication/expert-reply', payload),
  diagramReview: (payload) => request.post('/adjudication/diagram-review', payload),
  diagramReviews: (params, config) => request.get('/adjudication/diagram-reviews', { params, ...(config || {}) }),
  finalReadiness: (params, config) => request.get('/adjudication/final-readiness', { params, ...(config || {}) }),
  unifiedCut: (payload) => request.post('/adjudication/unified-cut', payload),
  final: (params, config) => request.get('/adjudication/final', { params, ...(config || {}) }),
  finalConfirm: (payload) => request.post('/adjudication/final-confirm', payload),
  finalConfirmTask: (payload) => request.post('/adjudication/final-confirm-task', payload)
}

// ==================== 导出 ====================
export const exportApi = {
  tasks: () => request.get('/export/tasks'),
  create: (payload) => request.post('/export/create', payload),
  import: (payload, config = {}) => request.post('/export/import', payload, config)
}

// ==================== 教师 ====================
export const teacherApi = {
  classes: (config = {}) => request.get('/teacher/classes', config),
  points: (params, config) => request.get('/teacher/points', { params, ...(config || {}) }),
  savePoint: (payload) => request.post('/teacher/points', payload),
  deletePoint: (payload) => request.post('/teacher/points/delete', payload),
  materials: (params, config) => request.get('/teacher/materials', { params, ...(config || {}) }),
  saveMaterial: (payload) => request.post('/teacher/materials', payload),
  materialStatus: (payload) => request.post('/teacher/materials/status', payload),
  questions: (params, config) => request.get('/teacher/questions', { params, ...(config || {}) }),
  saveQuestion: (payload) => request.post('/teacher/questions', payload),
  // 删除题目：{ id } / { questionId }，与知识点删除保持同一风格
  deleteQuestion: (payload) => request.post('/teacher/questions/delete', payload, { silent: true }),
  // 题目被练习任务引用情况：{ questionId }，修改/删除前提示“已被 N 个任务使用”
  questionUsage: (questionId, config) => request.get('/teacher/questions/usage', {
    params: { questionId },
    silent: true,
    ...(config || {})
  }),
  exercises: (params, config) => request.get('/teacher/exercises', { params, ...(config || {}) }),
  saveExercise: (payload) => request.post('/teacher/exercises', payload),
  // 撤回/下架、重新发布：{ id（或 exerciseId）, status }，与材料状态接口保持同一风格
  exerciseStatus: (payload) => request.post('/teacher/exercises/withdraw', {
    exerciseId: payload.exerciseId || payload.id,
    reason: payload.reason || '教师撤回练习'
  }, { silent: true }),
  publishAnswers: (payload) => request.post('/teacher/exercises/answers', payload),
  classLearning: (params, config) => request.get('/teacher/class-learning', { params, ...(config || {}) }),
  saveThreshold: (payload) => request.post('/teacher/threshold', payload),
  targeted: (params, config) => request.get('/teacher/targeted', { params, ...(config || {}) }),
  score: (payload) => request.post('/teacher/score', payload),
  feedback: (payload) => request.post('/teacher/feedback', payload),
  answers: (params) => request.get('/teacher/answers', { params }),
  answerDetail: (answerId) => request.get(`/teacher/answer/${answerId}`)
}

// ==================== 学生 ====================
export const studentApi = {
  materials: (config = {}) => request.get('/student/materials', config),
  confirmMaterialRead: (payload) => request.post('/student/material/read', payload),
  exercises: (config = {}) => request.get('/student/exercises', config),
  exerciseDetail: (exerciseId) => request.get(`/student/exercise/${exerciseId}`),
  answerDraft: (exerciseId) => request.get('/student/answer/draft', { params: { exerciseId } }),
  answerDraftSave: (payload) => request.post('/student/answer/draft', payload),
  answerSubmit: (payload) => request.post('/student/answer/submit', payload),
  answers: (params, config = {}) => request.get('/student/answers', { params, ...config }),
  answerDetail: (answerId) => request.get(`/student/answer/${answerId}`),
  learning: (params, config) => request.get('/student/learning', { params, ...(config || {}) })
}

// ==================== 教学管理 ====================
export const teachingAdminApi = {
  import: (payload) => request.post('/teaching-admin/import', payload),
  preview: (payload) => request.post('/teaching-admin/import/preview', payload),
  template: () => request.get('/teaching-admin/import/template', { responseType: 'blob' }),
  importResult: (importId) => request.get(`/teaching-admin/import/${importId}/result`),
  classes: (params) => request.get('/teaching-admin/classes', { params }),
  classMembers: (classId, params) => request.get(`/teaching-admin/classes/${classId}/members`, { params }),
  accounts: (params, config) => request.get('/teaching-admin/accounts', { params, ...(config || {}) }),
  resetPassword: (payload) => request.post('/teaching-admin/accounts/reset-password', payload),
  applications: (params) => request.get('/teaching-admin/applications', { params }),
  review: (payload) => request.post('/teaching-admin/applications/review', payload)
}

// ==================== 文件 / 通知（公共） ====================
export const fileApi = {
  upload: (formData, config = {}) => request.post('/file/upload', formData,
    { headers: { 'Content-Type': 'multipart/form-data' }, ...config }),
  // 下载/预览附件：GET /file/{fileId}，返回二进制流（blob）
  download: (fileId, config = {}) => request.get(`/file/${encodeURIComponent(fileId)}`,
    { responseType: 'blob', silent: true, ...config })
}
export const aiApi = {
  providers: () => request.get('/ai/providers'),
  saveProvider: (payload) => request.post('/ai/providers/save', payload),
  deleteProvider: (providerId) => request.delete(`/ai/providers/${encodeURIComponent(providerId)}`),
  testProvider: (providerId) => request.post('/ai/providers/test', { providerId }),
  savePreference: (payload) => request.post('/ai/preference', payload),
  conversations: (params, config = {}) => request.get('/ai/conversations', { params, ...config }),
  conversation: (conversationId) => request.get(`/ai/conversations/${encodeURIComponent(conversationId)}`),
  exportConversation: (conversationId) => request.get(`/ai/conversations/${encodeURIComponent(conversationId)}/export`, { responseType: 'blob', silent: true }),
  chat: (payload) => request.post('/ai/chat', payload, { timeout: 180000 }),
  toolResult: (payload) => request.post('/ai/chat/tool-result', payload, { timeout: 180000 }),
  workspace: (params) => request.get('/ai/workspace', { params, silent: true }),
  saveWorkspace: (payload) => request.post('/ai/workspace', payload),
  exercisePolicy: (exerciseId) => request.get('/ai/exercise-policy', { params: { exerciseId }, silent: true }),
  // 标注工作台 AI 建议埋点（批次登记 + 应用事件），config 可传 { silent: true } 避免失败提示
  saveAnnotationBatch: (payload, config = {}) => request.post('/ai/annotation-batches', payload, config),
  logAnnotationEvent: (payload, config = {}) => request.post('/ai/annotation-events', payload, config)
}

// ==================== 任务协作（手工疑难问题 / 任务讨论） ====================
export const collabApi = {
  difficultQuestions: (params, config) => request.get('/collab/difficult-questions', { params, ...(config || {}) }),
  createDifficultQuestion: (payload) => request.post('/collab/difficult-questions', payload),
  updateDifficultQuestion: (questionId, payload) => request.put(`/collab/difficult-questions/${encodeURIComponent(questionId)}`, payload),
  deleteDifficultQuestion: (questionId) => request.delete(`/collab/difficult-questions/${encodeURIComponent(questionId)}`),
  chatGroups: (config = {}) => request.get('/collab/chat/groups', { silent: true, ...config }),
  chatMessages: (params, config) => request.get('/collab/chat/messages', { params, ...(config || {}) }),
  sendChatMessage: (formData, config = {}) => request.post('/collab/chat/messages', formData, { timeout: 60000, ...config }),
  chatAttachment: (attachmentId, config = {}) => request.get(`/collab/chat/attachments/${encodeURIComponent(attachmentId)}`,
    { responseType: 'blob', silent: true, ...config })
}

export const notificationApi = {
  // config 可传 { silent: true }，用于轮询等不希望弹出错误提示的场景
  list: (params, config = {}) => request.get('/notification', { params, ...config }),
  read: (notificationId, config = {}) => request.post('/notification/read', { notificationId }, config)
}

// ==================== 分析中心 ====================
export const analyticsApi = {
  teaching: (params, config = {}) => request.get('/analytics/teaching', { params, ...config }),
  annotation: (params, config = {}) => request.get('/analytics/annotation', { params, ...config }),
  annotationMe: (config = {}) => request.get('/analytics/annotation/me', { ...config })
}
