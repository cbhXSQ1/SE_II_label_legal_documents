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

---

## 四、整体架构优化与安全加固

在不破坏现有前后端接口与页面交互的前提下，按“分步实施 + 每步回归”完成两阶段架构优化：

### 1. 第一阶段（零接口破坏优化）
- **前端构建分包（`frontend/vite.config.js`）**：配置 `build.rollupOptions.output.manualChunks`，将 `vue-vendor`（`vue`/`vue-router`/`pinia`/`axios`，174.70 kB）与 `element-plus`（1,097.52 kB）独立拆包，业务主入口 `index` 降至 105.39 kB。
- **后端鉴权异常规范化**：将 `AuthActionTemplate`、`AuthAppService`、`NotificationAppService`、`TeachingAdminAppService` 中的鉴权失效/账号缺失异常统一改抛 `AuthException`，并在 `AnnotationAppService` 中由字符串比对改为精确捕获 `AuthException`；同步更新 `AuthActionTemplateTest` 与 `TaskAppServiceTest` 断言。
- **过期 Session 定时清理**：在 `SessionRepository` 新增默认方法 `deleteExpired()`，在 `JdbcSessionRepository` 实现 `DELETE FROM login_session WHERE expires_at<=CURRENT_TIMESTAMP(6)`；新增 `SessionCleanupScheduler` 并在 `LegalApplication` 启用 `@EnableScheduling`（默认每小时清理一次，支持 `legal.session.cleanup-interval-ms` 配置）。

### 2. 第二阶段（安全边界与状态码规范）
- **文件上传接口鉴权加固（`FileController`）**：`POST /app/file/upload` 接入 `Authorization` 请求头与 `AuthActionTemplate.executeAuthenticated(...)` 登录态校验，上传人取自已认证会话 `accountId`，不再信任外部传入的 `uploaderId` / `X-Account-Id`。为兼容 `ExportView.vue` 原生 `<a href>` 导出下载，`GET /app/file/{fileId}` 保持不变。新增 `FileControllerTest` 覆盖鉴权拦截与账号归属验证。
- **鉴权失效统一返回 HTTP 401（`GlobalExceptionHandler`）**：`AuthException` 与缺失 `Authorization` 请求头统一返回 HTTP 401（`HttpStatus.UNAUTHORIZED`）及 `AppResult.fail(...)`，与前端 `request.js` 的 401 失效跳转逻辑对齐；业务异常继续保持 HTTP 200。新增 `GlobalExceptionHandlerTest`（MockMvc）验证状态码与返回体。

### 3. 本阶段回归验证结果
- `mvn -f backend/pom.xml -pl legal-function -am test -q`：全部通过（含新增 `FileControllerTest`、`GlobalExceptionHandlerTest`）。
- `mvn -f backend/pom.xml -pl legal-rule-impl -am test -q`：全部通过。
- `mvn -f backend/pom.xml test-compile -q`：全后端测试编译通过。
- `npm --prefix frontend run build`：前端生产构建通过。
- *(注：依赖本地 MySQL 的 `legal-data-mysql` / `legal-app` 集成测试未在本次环境运行。)*
---

## 五、合并前 review 补充修复

- **导入只按学号匹配**：`teachingAdminImport` 原先按「学号或姓名」查找账号，`2026001 / 张三` 会复用已有账号 `u5`，导致该学号未进入班级名单。现改为只匹配 `account === studentNo`，姓名不再参与匹配；成员按 `classId + studentNo` 去重或更新。
- **非法指南文件不再卡在上传中**：`GuideView` 恢复 `options.onError`（包在 try/catch 中），让上传组件正常结束状态，同时不产生未捕获异常。
- **文书标题先校验再上传**：`DocumentListView` 将标题非空校验移到 `fileApi.upload` 之前，避免空标题时留下孤儿文件。

验证：Mock 模式下导入后新增 `2026001`、`2026002` 两个账号与班级成员，班级人数包含原有学生为 3；`npm run build` 通过。

---

## 六、角色页面审查修复（2026-12-10）

按 7 个身份（标注员、仲裁员、领域专家、任务管理者、教师、学生、管理员/教学管理员）做了一轮只读审查，共 48 条发现；随后按模块拆成 6 条独立分支并行修复，最后统一测试。

### 1. 后端流程与门禁
- 切分冲突全部裁定且存在统一切分后，自动关闭切分轮、创建结构化轮并进入 `CUTTING_CONFIRMED`；结构化轮继承统一切分。
- `REOPENED` 可继续保存/提交，并按轮次回到 `CUTTING_PENDING` 或 `STRUCTURED_PENDING`；撤回任务可重新发布。
- 最终确认门禁改为按“当前冲突集合”逐项核对，不再用裁定条数估算；“提交专家”不算已裁定，单条裁定不能放行剩余冲突。
- 最终确认必须在 `STRUCTURED_PENDING`，不会跳过结构化轮。
- 图示节点 ID 前端改为关系 ID（`R1`），修复结构化提交必然“图示不一致”的问题。
- 专家提问闭环：仲裁员可按任务查看问题与回复，回复后写入通知，专家挂起冲突可重新裁定；图示审查以最新一条为准，退回后不再算通过。
- 导出按 `content` 选择标注数据/图示，按 `diagramFormat` 生成 SVG/PNG/JPG；导入结果返回新建学生账号的一次性初始密码。
- 新增：班级成员查询、文书删除（未引用物理删除，已引用归档并保留历史）、任务草稿删除、多文书 `documentIds`、教师题目删除/练习撤回、教学账号重置密码、学生练习截止/学习中状态、材料 `fileId`、学习统计口径。

### 2. 前端交互
- 标注：截止倒计时、逾期只读、重开可提交、多文书切换、直接结构化隐藏切分。
- 仲裁：提交专家不再写入裁定、专家回复展示与重新裁定、最新审查结论、最终确认新增结构化/专家/图示阻塞项。
- 教师：题目修改/删除、选项 2–6 增删、按班级过滤题目、已发布练习撤回、材料保留关联与附件、针对性练习显示知识点名称、班级学习统计补列。
- 学生：材料附件预览/下载、多选草稿恢复、离开提醒、真实题号、截止倒计时、学习中状态。
- 任务/管理：多文书创建、草稿删除、草稿态改流程、导出文件名带时间戳、班级成员查看、账号重置密码、统计标签修正。

### 3. Mock 对齐
- 鉴权：标注员/仲裁员/学生归属、教师接口角色、停用账号与撤权、通知已读归属。
- 状态机：提交推进、统一切分/裁定推进、结构化与专家门禁、最新图示审查。
- 导入导出：真实 XLSX 解析（DecompressionStream + DOMParser）、ZIP 再导入校验、ZIP64（含 Zip64 EOCD/额外字段）。
- 其他：班级 `classId`、材料 `pointIds/content/fileId`、指南按版本、区间按 `taskId:documentId:round` 隔离、通知筛选分页、练习草稿状态、真实评分与用时。

### 4. 验证结果
- 后端全量：**526 项通过**（data 33、rule 130、function 364、app 1；1 项按环境变量跳过）。
- 前端 `npm run build`：通过，0 error。
- 前端单元测试：`npm run test:run`，2 个文件 10 项通过（工作流规则、Mock 鉴权/申请查询/班级字段/文书作废）。
- 真实库启动冒烟：新建 `legal_annotation`，应用 V001–V015，复制演示账号后用新 jar 在 18080 启动，`login/select/options` 均 200。
- 新增接口与后端 Controller / Mock 路由逐条静态核对一致。
- 已知限制：文书删除对已引用文书自动归档（`document_archive`）并保留历史；前端尚无浏览器级 E2E 脚本（当前为单元测试 + 构建 + 真实接口冒烟）。

---

## 七、体验逻辑与安全重构（2026-12-11）

在真实后端 + 真实前端下做了 4 个角色的黑盒体验审查（禁止审查代理读源码），共 34 条用户可见问题；代码定位代理归为 6 个根因簇，然后按簇重构，而不是逐条打补丁。

### 1. 根因簇重构
- **K1 任务/轮次生命周期**：新增 `RoundPolicy` + `TaskLifecycleService`；每篇文书独立轮次；创建/发布/撤回/重发/重开/导入统一 `ensureRounds` 与轮转；列表/详情/进度统一读模型（当前轮次、我的提交、文书标题、单位明确的计数）。
- **K2 标注产物与裁定版本链**：提交时原子落 `cut_version/element_version/relation_version/annotation_diagram`；`load` 返回持久化 `diagramId`；图示审查、统一切分来源、区间跨行默认值、专家 `replyId` 全部走版本链。
- **K3 专家问题生命周期**：V016 增加 round/document/区间/原文/快照字段与“同轮同冲突唯一 PENDING”约束；专家收件箱默认待回复，冲突行显示等待/已回复，通知带任务/文书/区间/定位串。
- **K4 指南版本生命周期**：`GuideVersionRegistry` 唯一 current；新增 `GET /guide/current`；登录/后台/教师端统一；解析零标签/缺段/重复 code 直接失败，不再回退默认标签。
- **K5 教学学习/作答/反馈读模型**：`TeachingStatus` 统一状态；分数 null、知识点名称、用时拆分、材料文件名、作答原文、系统反馈/教师反馈分离、差异逐条结构化。
- **K6/K8/K9**：申请查询补账号/中文身份/登录方式；教学审批支持历史；班级成员账号/中文状态/时间；导入错误分级与“（导入）”后缀；针对性练习防重复发布；改题引用提示；学生首页摘要。
- **K7 前端加载/错误态**：`useLoadState` + `LoadError` 组件接入 13 个主要页面；首次失败不再显示“暂无数据”，刷新失败保留旧数据，操作成功后的刷新失败不再覆盖成功提示。

### 2. 安全修复（对应 `docs/security/渗透测试报告-2026-12-11.md`）
- 审批建号不再固定 `123456`，改为一次性随机临时密码，只在审批成功响应返回。
- `GET /app/file/{id}` 强制登录 + `FileAccessPolicy` 归属校验；导出下载改带凭证 blob。
- 移除 SVG 上传/预览；文件响应 `nosniff` + `attachment`。
- 申请查询 PII 掩码；`/app/user/list` 按角色收敛；分页统一上限 100。
- 安全响应头：`nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy`、基础 CSP。
- 文书读写对象级授权（上传者/任务管理者/教师班级/ADMIN scope）；单文书 `final-confirm` 不再绕过任务级门禁；教师班级归属。
- CSV/TSV/Excel 公式注入清洗；未知路由 404、方法不允许 405。
- 图示审查 `diagramId` 必须属于当前任务/文书/轮次；ZIP/XLSX/DOCX 解包上限（100MB/200MB/2000 条目/200:1）；登录失败路径耗时收敛。

### 3. 最终验证
- 后端全量：**470 项通过**（function 470、data/rule 全绿；1 项按环境变量跳过）。
- 前端：`npm run test:run` 6 个文件 57 项通过；`npm run build` 成功。
- 真实环境 UI 冒烟（Edge/Playwright，真实后端 + 真实前端，无 Mock）：任务管理者、标注员、仲裁员、教师、管理员、学生共 19 个页面全部正常，无“系统繁忙”、无控制台错误。
- 完整真实 E2E（`e2e/clean-full-flow.mjs`，干净 `legal_e2e` 库）：真实申请/审批创建 6 类账号 → 上传真实 v1.2 指南 → 上传文书 → 建任务 → 2 人切分（真实冲突）→ 逐条裁定 → 统一切分 → 结构化 → 持久化图示审查 → 最终确认 → CONFIRMED → 导出；连续两次 PASS（各 55 项检查）。
- Mock 仅保留给前端单元测试/离线调试（`npm run test:run`，6 个文件 57 项）；交付验收不跑 Mock，也不使用 `legal_test` 的演示任务。
- 真实 E2E 发现并修复：真实 v1.2 指南的“类别/示例”表被误读、同一代码名称细化被误判为重复，`DefaultGuideRule` 已修正。
- 安全接口冒烟：未登录文件下载 401；学生调 `/app/user/list` 拒绝；申请查询已掩码；SVG 上传拒绝；单文书 `final-confirm` 被任务级门禁拦截。
- 迁移：V015（文书归档）、V016（专家问题生命周期）已应用到 `legal_test`；新环境必须按 V001–V016 顺序应用。
- 仍保留：v1.1 指南源文件在仓库/课件目录中未找到（只有 v1.2 修订版），需提供文件或产品决策；安全 Low/Info（登录限速、验证码、HSTS、默认 root 配置）未做；Mock 不持久化版本链、compare 明细为简化数据。

---

## 八、主干 `035a75b` 全量原型检测与缺陷修复（`debug/mote-ink`，2026-12-12）

拉取远端最新 `main`（`035a75b`，含暖纸风 UI、8 角色待办工作台、多文书切换与统一切分改造）后，对全部 7 个账号 / 8 类身份进行浏览器端到端交互巡检与源码对照复核，定位并修复以下 6 项问题：

### 1. 已修复缺陷清单

| 编号 | 级别 | 模块与位置 | 问题现象与根因 | 修复内容 |
| --- | :---: | --- | --- | --- |
| **F8-1** | **P0** | `AnnotationAppService.java`<br>`AnnotateView.vue` | `0df4649` 在 `submit()` 中对所有 `STRUCTURED` 轮强制查询当前 `roundId` 的统一切分：① **免切分直标（`DIRECT_STRUCTURED`）** 无切分轮且前端隐藏了切分 Tab，导致初始无段落且提交必报“统一切分尚未生成”；② **重开后的标注轮（`REOPENED`）** 新建了无 `cut_version` 的新 `roundId`，`submit()` 未像 `load()` 一样调用 `findSeedCut()` 回退查找历史统一切分，导致重开后无法提交。 | `submit()` 按 `workflow.cuttingRequired()` 区分校验，并改用 `findSeedCut()` 回退读取历史轮次统一切分；`structuredSeed()` 与 `AnnotateView.vue` 对免切分任务自动按句生成确定性初始段落，修正免切分提示文案。 |
| **F8-2** | **P0（原型）** | `frontend/src/mock/handlers.js` | `e8fffe1` 在真实后端放开了 `TASK_MANAGER` 与 `ADMIN` 只读查看图示审查，但 Mock `ROLE_MAP`、`loadAnnotation` 未放行且缺失 `GET /adjudication/diagram-reviews` 路由，导致 `qian` / `admin` 点击「查看图示审查」报 `当前身份无权访问该接口`。 | 在 Mock `ROLE_MAP` 与 `loadAnnotation` 同步放行 `TASK_MANAGER`（本任务管理者）与 `ADMIN` 只读访问，补齐 `GET /adjudication/diagram-reviews` 处理函数。 |
| **F8-3** | **P1** | `frontend/src/views/arbiter/ReviewView.vue` | 非仲裁员通过分享链接或任务进度进入 `/arbiter/review` 加载异常时，点击「返回任务列表」硬编码跳转 `/arbiter/review`（仲裁待审列表）。 | 按当前登录身份动态展示返回文案并分流跳转（仲裁员 `/arbiter/review`、任务管理者 `/task/list`、标注员 `/annotate`、管理员 `/`）。 |
| **F8-4** | **P1** | `utils/notification.js`<br>`NotificationBell.vue`<br>`NotificationsView.vue` | 通知点击直达仅覆盖了专家回复、教师反馈、待批改 3 类，管理员点击待审批通知（`审批` / `APPLICATION_PENDING`）或标注员点击任务通知无跳转反应。 | 抽离统一的 `resolveNotificationTarget(item, identity)`，补齐系统/教学审批直达（`/admin/apply`、`/teaching-admin/apply`）及任务发布/退回直达（`/annotate`、`/task/list`）。 |
| **F8-5** | **P2** | `MaterialView.java`<br>`StudentAppService.java`<br>`StudentMaterialsView.vue`<br>`TeacherDocumentsView.vue`<br>`RecordsView.vue` / `AnswerView.vue` | ① 学生打开学习材料详情弹窗显示原始 ID `知识点：kp1` 而非名称 `命题要素`；② 教师文书页仍提示“去任务管理操作”并写死禁用按钮“后端暂未提供删除接口”；③ 学生作答页与记录页标准答案提示语（“发布后显示” vs “截止后显示”）不一致。 | ① 后端 `MaterialView` 与 Mock `studentMaterials` 新增 `pointNames` 名称映射并在前端优先展示；② `TeacherDocumentsView.vue` 修正教学端说明文案并接入 `documentApi.remove` 删除/归档；③ 标准答案提示统一为 `截止或发布答案后显示`（对齐后端 `showStandard` 规则）。 |
| **F8-6** | **安全/配置** | `start-local.ps1`<br>`e2e/setup-clean-db.ps1`<br>`e2e/README.md` | 本地启动脚本与 E2E 脚本默认参数硬编码了提交者个人明文数据库密码及本地绝对路径，存在凭据泄露与跨机器启动失败风险。 | 改为优先读取环境变量 `$env:LEGAL_DB_USER` / `$env:LEGAL_DB_PASSWORD` 并回退默认值 `root`，清理文档中的硬编码明文密码与个人盘符路径。 |

### 2. 回归测试与验证结果
- **后端单测**：`AnnotationAppServiceTest`（新增免切分直标加载/提交与重开标注轮回退统一切分用例）、`StudentAppServiceTest`（新增学习材料 `pointNames` 映射断言）及 `legal-function` / `legal-rule-impl` 全量单元测试通过。
- **前端单测与双模式构建**：`npm --prefix frontend run test:run`（6 个文件 62 项用例全部通过）、`npm --prefix frontend run build` 与 `npm --prefix frontend run build:mock` 均 0 错误通过。
- **浏览器端到端复测**：在 `http://localhost:5173/`（`npm run dev:mock`）逐项复测 `qian` / `admin` 只读图示审查、`admin` 待审批通知点击直达 `/admin/apply`、`zhao` 教师文书管理、`zhangsan` 学习材料知识点名称与标准答案文案，全部验证通过且 0 报错。
