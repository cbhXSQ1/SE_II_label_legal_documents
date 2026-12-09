# 前端深度交互测试与 Bug 修复记录（`debug/mote-ink`）

- **测试基线**：`main` 分支 `9ab642d`（含 `0507aac` Mock 导出增强与全部前后端 7 模块）
- **测试方式**：在前端 Mock 模式（`http://localhost:5173`，`VITE_USE_MOCK=true`）下，覆盖 `qian`、`liu`、`wang`、`sun`、`zhao`、`zhangsan`、`admin`（管理员 + 教学管理）全部 7 个账号的表单提交、编辑保存与跨角色联动闭环。

---

## 一、已定位并修复的 P0 功能断裂 Bug（4 项）

### P0-1：`/task/documents` 保存编辑案件信息报 `接口不存在`
- **现象**：`qian` 在文书列表点「查看」→「编辑案件信息」→「保存」报错 `接口不存在：POST /document/D1/case-info`，修改无法保存。
- **根因**：`frontend/src/mock/handlers.js` 缺失 `POST /document/:id/case-info` 路由与处理函数。
- **修复**：在 `handlers.js` 新增 `documentSaveCaseInfo`、注册路由与 `ROLE_MAP` 权限，并同步更新 `doc.caseInfo` 与 `D1.caseInfo`。
- **复测**：修改 `法院层级` 与 `相关法条` 后提示「案件信息已保存」，关闭重开「查看」确认已持久化。

### P0-2：`/export` 导出 ZIP 无实际下载（`0507aac` 异步化回归）
- **现象**：`qian` 在 `/export` 选 `论证图示` + `PNG` 点「导出」提示成功，但未触发浏览器下载。
- **根因**：`0507aac` 将 `exportCreate` 改为 `async` 函数以异步渲染 PNG/JPG，但 `frontend/src/mock/adapter.js` 调用 `handler(ctx)` 时未 `await`，导致返回了未解析的 `Promise`。
- **修复**：将 `mock/adapter.js` 回调改为 `async` 并 `await handler(ctx)`。
- **复测**：`论证图示` + `PNG` 成功触发 `application/zip` 真实下载（11,265 B，0 报错）。

### P0-3：教师反馈与学生作答差异明细联动断裂
- **现象**：
  1. `zhao` 在 `/teacher/feedback` 保存评分与评语后，`zhangsan` 在 `/student/records` 看到分数更新但「教师反馈」仍显示「教师还没有填写反馈」；
  2. 学生端「差异明细」渲染出残缺占位 `：P4（标准  / 学生 ）类型不一致`；
  3. 教师弹窗内题目明细表显示 `暂无数据`。
- **根因**：`teacherFeedback` 写入字段名为 `text`，而 `RecordsView.vue` 读取 `content`；种子数据差异项使用 `dimension/standard/student`，而前端读取 `type/valueA/valueB`；种子作答记录缺少 `items` 题目列表。
- **修复**：在 `handlers.js` 的 `teacherFeedback` 同时写入 `content`/`text` 并使用动态时间；在 `studentAnswerDetail` 统一归一化差异项字段并按练习题目回填 `items`；`RecordsView.vue` 兼容 `content || text`。
- **复测**：教师弹窗题目明细正常显示；学生端正确展示「教师反馈：论证严谨，继续保持」及「差异明细：标签选择：P4（标准 SM / 学生 SF）类型不一致」。

### P0-4：`/teaching-admin/import` 导入班级学生未持久化
- **现象**：`admin`（教学系统管理员）导入 `.xlsx` 提示「班级数 1、学生数 2」，但 `/teaching-admin/classes` 人数仍为 `1`，`/teaching-admin/accounts` 查不到新导入学生 `李四`。
- **根因**：`teachingAdminImport` 仅返回静态对象，未写入 `db.classes`、`db.classMembers` 与 `db.accounts`。
- **修复**：在 `handlers.js` 实现导入入库逻辑并重算班级 `studentCount`，同时让 `teachingAdminAccounts` 按 `classMembers` 读取真实所属班级。
- **复测**：导入后 `LAW-2501` 人数更新为 `2`，`/teaching-admin/accounts` 出现 `2026002 · 李四 · 学生 · 法学2501班 · 启用`。

---

## 二、已定位并修复的 P1 逻辑与校验缺陷（8 项）

| 编号 | 模块与位置 | 问题描述 | 修复方式 | 复测状态 |
| --- | --- | --- | --- | :---: |
| **P1-1** | `views/task/DocumentListView.vue` | 上传文书允许空标题并保存为「未命名文书」 | 保存前校验 `uploadForm.title.trim()` 非空 | 通过 |
| **P1-2** | `views/task/TaskListView.vue` | 新建/修改任务按 `Enter` 触发原生表单刷新丢数据，弹窗偏低 | `<el-form @submit.prevent>` + 弹窗 `top="4vh"` | 通过 |
| **P1-3** | `views/arbiter/ExpertQuestionsView.vue` | 专家回复后「回复内容」重复拼接两遍 | `replyText()` 优先返回 `row.replyContent` 不再重复拼接 `conclusion`/`reason` | 通过 |
| **P1-4** | `views/teacher/PointsView.vue` | 删除知识点提示成功但未从表格移除 | `onDelete` 传 `row.pointId \|\| row.id` 并 `await load()` | 通过 |
| **P1-5** | `mock/handlers.js` | 学生新提交作答时间写死 `2026-09-22 20:18` | `studentAnswerSubmit`/`Draft` 改为 `now()` 并写入 `items` | 通过 |
| **P1-6** | `views/admin/ApplyView.vue` & `views/teachingAdmin/TeachingApplyView.vue` | 「退回补充」缺少退回原因输入与非空校验 | 补充 `note` 文本域，退回时强制校验非空 | 通过 |
| **P1-7** | `views/admin/GuideView.vue` | 非法文件向控制台抛错；上传 `.docx` 按钮文案变成 `上传文件.pdf` | 优先保留原文件名 `options.file.name`，校验失败仅弹窗提示 | 通过 |
| **P1-8** | `views/teacher/ExercisesView.vue` | 题目池新建选择题只有 2 个固定选项 | 新增 `+ 添加选项`（最多 6 项）与删除按钮 | 通过 |

---

## 三、回归验证汇总

- **生产构建**：`npm --prefix frontend run build` 通过（9.63s，0 错误）。
- **端到端复测**：上述 4 个 P0 与核心 P1 在 `http://localhost:5173/` 全量复测 **8/8 通过**，0 JS/API 报错。
