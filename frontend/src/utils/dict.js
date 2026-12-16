// 领域字典：系统、身份、标签、关系类型 —— 与《指南 v1.2》及《需求规格说明》一致

export const SYSTEMS = {
  ADMIN: '管理后台',
  ANNOTATION: '普通标注系统',
  TEACHING: '教学系统'
}

export const IDENTITIES = {
  ADMIN: '总管理员',
  UNIT_ADMIN: '单位管理员',
  TEACHING_ADMIN: '教学系统管理员',
  TASK_MANAGER: '任务管理者',
  TEACHER: '教师',
  ANNOTATOR: '标注员',
  STUDENT: '学生',
  ARBITER: '仲裁员',
  EXPERT: '领域专家'
}

// 身份所属系统
export const IDENTITY_SYSTEM = {
  ADMIN: 'ADMIN',
  UNIT_ADMIN: 'ADMIN',
  TEACHING_ADMIN: 'TEACHING',
  TASK_MANAGER: 'ANNOTATION',
  ANNOTATOR: 'ANNOTATION',
  ARBITER: 'ANNOTATION',
  EXPERT: 'ANNOTATION',
  TEACHER: 'TEACHING',
  STUDENT: 'TEACHING'
}

export const IDENTITY_DESC = {
  ADMIN: '审批新单位申请、管理单位与单位管理员、总览全局任务与配置',
  UNIT_ADMIN: '审批本单位账号申请、管理本单位成员与任务',
  TEACHING_ADMIN: '审批教师/学生账号、导入班级名单、查看教学系统账号与班级',
  TASK_MANAGER: '上传文书、创建发布标注任务、查看进度、导出与再导入',
  ANNOTATOR: '阅读指南、切分文本、标注要素与关系、生成论证图示',
  ARBITER: '比对多人标注、裁定冲突、审查图示、确认最终版本',
  EXPERT: '回复仲裁员提交的领域专家问题',
  TEACHER: '知识点、学习材料、练习任务、班级学习情况、教师反馈',
  STUDENT: '学习材料、练习作答、查看差异与反馈、学习情况'
}

// 非命题要素类型（六类）
export const NON_PROP_TYPES = [
  { code: 'IS', name: '争议焦点' },
  { code: 'AS', name: '态度声明' },
  { code: 'SS', name: '总结性陈述' },
  { code: 'JG', name: '判决依据' },
  { code: 'JD', name: '判决结果' },
  { code: 'Non-O', name: '其他非论证成分' }
]
export const PROP_MARK = '命题'

// 命题基本类型 + 子类型
export const PROP_TYPES = [
  { code: 'SF', name: '个别事实判断' },
  { code: 'GF', name: '一般事实判断' },
  { code: 'SM', name: '个别规范判断' },
  { code: 'GM', name: '一般规范判断' }
]
export const GM_SUBTYPES = ['GM-L', 'GM-I', 'GM-U', 'GM-M', 'GM-O']
export const SM_SUBTYPES = ['SM', 'SM-C']
export const SUBTYPE_NAME = {
  'GM-L': '法律条文',
  'GM-I': '法律解释',
  'GM-U': '习惯与行业惯例',
  'GM-M': '道德与价值观念',
  'GM-O': '其他规范判断',
  'SM': '普通个别规范判断',
  'SM-C': '合同及合同解释'
}

// 关系类型
export const REL_TYPES = [
  { code: 'S', name: '支持关系', formal: 'S(pi, pj)' },
  { code: 'A', name: '反对关系', formal: 'A(po, pc)' },
  { code: 'J', name: '组合关系', formal: 'J(p1, p2, …, pn)' },
  { code: 'M', name: '匹配关系', formal: 'M(ps, pg)' },
  { code: 'I', name: '同一关系', formal: 'I(p1, p2, …, pn)' }
]

// 题型（契约统一使用中文枚举）
export const QUESTION_TYPES = [
  { code: '切割', name: '切割题' },
  { code: '要素标注', name: '要素标注题' },
  { code: '关系标注', name: '关系标注题' },
  { code: '综合标注', name: '综合标注题' },
  { code: '单选', name: '单选题' },
  { code: '多选', name: '多选题' },
  { code: '判断', name: '判断题' }
]

export function identityName(v) { return IDENTITIES[v] || v }
export function systemName(v) { return SYSTEMS[v] || v }

// 账号申请状态
export const APPLICATION_STATUS = {
  PENDING: '待审批',
  APPROVED: '已通过',
  RETURNED: '已退回',
  REJECTED: '已拒绝'
}

export const APPLICATION_STATUS_TAG = {
  PENDING: 'warning',
  APPROVED: 'success',
  RETURNED: 'info',
  REJECTED: 'danger'
}

// 任务状态（与 SRS 3.2.0 表一致）
export const TASK_STATUS = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  CUTTING_PENDING: '切分待裁定',
  CUTTING_CONFIRMED: '切分已确认',
  STRUCTURED_PENDING: '标注待裁定',
  CONFIRMED: '已确认',
  WITHDRAWN: '已撤回',
  REOPENED: '重开中'
}
export const TASK_STATUS_TAG = {
  DRAFT: 'info',
  PUBLISHED: 'primary',
  CUTTING_PENDING: 'warning',
  CUTTING_CONFIRMED: 'success',
  STRUCTURED_PENDING: 'warning',
  CONFIRMED: 'success',
  WITHDRAWN: 'danger',
  REOPENED: 'warning'
}

// 细粒度任务阶段（与后端 TaskPhase 枚举一致；前端展示统一消费它）
export const TASK_PHASE = {
  DRAFT: { label: '草稿', tag: 'info' },
  CUTTING_ANNOTATING: { label: '切分标注中', tag: 'primary' },
  CUTTING_ARBITRATING: { label: '切分待裁定', tag: 'warning' },
  STRUCTURED_ANNOTATING: { label: '结构化标注中', tag: 'primary' },
  STRUCTURED_ARBITRATING: { label: '结构化待裁定', tag: 'warning' },
  DIAGRAM_REVIEW_PENDING: { label: '待图示审查', tag: 'warning' },
  FINAL_CONFIRM_PENDING: { label: '待最终确认', tag: 'primary' },
  CONFIRMED: { label: '已确认', tag: 'success' },
  WITHDRAWN: { label: '已撤回', tag: 'danger' }
}
