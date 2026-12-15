# 后端整体审计 · 汇总与修复记录（2026-12-14）

- **范围**：`label_legal_document/backend` 全部模块（common / data-api / data-mysql / rule-api / rule-impl / function / app）。
- **方式**：四组并行只读审计（核心标注与裁定、权限与账号、教学与导出、数据层与架构）+ 主会话逐条复核 + 真实 MySQL（`legal_test`）只读核对 + 真实后端 HTTP 复现。
- **子报告**（保留全部证据、行号、触发条件）：
  - [core/REPORT.md](./core/REPORT.md)
  - [auth-admin/REPORT.md](./auth-admin/REPORT.md)
  - [teaching-export/REPORT.md](./teaching-export/REPORT.md)
  - [data-arch/REPORT.md](./data-arch/REPORT.md)
- **本轮修复**：11 条（含 4 条 P0、6 条 P1、1 条数据一致性）。修复后后端 `478` 项、前端 `64` 项、生产构建全部通过。

## 1. 发现总量

| 域 | P0 | P1 | P2 | 冗余/架构 |
|---|---:|---:|---:|---:|
| 核心标注 / 裁定 | 2 | 11 | 21 | 10+ 组 |
| 认证 / 权限 / 管理员 / 指南 | 2 | 6 | 18 | 8 组 |
| 教学 / 导出 / 导入 | 0 | 11 | 18 | 6+ 组 |
| 数据层 / 架构 / 部署 | 1 | 10 | 10 | 10+ 组 |
| **合计（去重前）** | **5** | **38** | **67** | **30+ 组** |

多数跨域问题是同几个根因的不同表现：

1. **对象级授权靠“引用反推”**：先允许任意引用，再由引用授予读/写权。
2. **“当前轮/当前提交”用 `closed_at IS NULL`、`active_slot` 两套隐式语义**，关闭轮次后历史数据集体不可见。
3. **状态机存在单向门禁**：图示退回、跨标注员并发提交、最终确认后关闭轮次，都没有反向路径。
4. **统计与分页口径分散**：一致度、冲突数、平均分、`total` 各有 2–4 套实现。
5. **部署不可复现**：迁移脚本未接入应用启动，默认库与代码 schema 漂移。
6. **多个巨型服务**（`AdjudicationAppService` 3136 行、`AdminAppService` 707 行）承担 5–10 类用例。

## 2. 本轮已修复（真实后端/数据已验证）

| # | 级别 | 问题 | 修复 | 验证 |
|---|---|---|---|---|
| A1 | P0 | 文书列表不做范围过滤，任一任务管理者可枚举全库文书 | `DocumentRepository.searchVisible`：只返回自己上传 + 自己任务已引用 + 自己班级题目已引用的文书；`DocumentAppService.list` 改用它 | 真实接口：`qian` 从 35 篇降到 25 篇（24 篇自有 + 1 篇历史任务引用），`zhao` 仅 1 篇 |
| A2 | P0 | 建任务/建题目不校验文书归属，可先伪造引用再读取/篡改/归档他人文书 | 新增 `DocumentUsagePolicy`，`TaskAppService.create/update` 与 `TeacherAppService.saveQuestion` 统一校验；修改任务只校验新增文书 | 真实接口：`qian` 用他人文书建任务返回“只能使用自己上传或自己任务已引用的文书”；自有文书建任务/删除成功 |
| A3 | P1 | 上传重复案号回吐他人文书标题、理由、完整案件信息 | 重复时先走对象级读权限；无权时只返回 `duplicated=true` 与案号 | 真实接口：重复上传返回 `duplicated=true`，`title/caseInfo=null` |
| A4 | P1 | `fileId` 可跨账号复用，把他人文件挂到自己的文书/材料/导入包 | 文书上传、学习材料、导出导入均校验 `stored_file.uploader_id == 当前账号` | 真实接口：复用他人文件返回“只能使用自己上传的文件”；导入返回“只能导入自己上传的导出包” |
| A5 | P1 | 指南版本删除漏算 `guide_reference` / `guide_reading` 外键，误报通用数据库错误 | 删除时在同一事务清理版本自身的引用/阅读元数据，外键冲突转为业务提示 | 真实数据：构造仅有 reference+reading 的临时版本，删除成功且三张表记录清零 |
| A6 | P1 | 存量明文口令可被直接读取，且无迁移路径 | 登录成功后立即把明文口令改写为 PBKDF2；保留一次性兼容读取 | 真实库：`admin/qian/zhao` 登录后 `password_hash` 已变为 `pbkdf2-sha256$...` |
| A7 | P1 | 任何人可自助申请 `ADMIN`，管理员一次点击即建管理员号 | 公开申请接口拒绝 `ADMIN/TEACHING_ADMIN`；登录页申请表单不再提供这两个身份 | 后端单测 + 前端构建通过 |
| A8 | P0 | `update` 绕过 `create` 的人员校验，可把双人仲裁改成单人、换成无角色仲裁员 | `update` 复用标注员数量/角色与仲裁员角色校验 | 后端单测（含新增断言） |
| A9 | P0 | 图示审查“不通过”只发通知，提交仍占唯一槽位，标注员无法改也无法重提 | 退回时把对应提交置为 `RETURNED`；`saveDraft` 忽略已退回提交；`submitStatus` 允许 `STRUCTURED_PENDING/CUTTING_PENDING` 重新提交 | 后端单测：退回后提交状态为 `RETURNED`；仅有 `RETURNED` 时可保存草稿 |
| A10 | P1 | 学生作答 `requestId` 重放会覆盖教师已批改分数、逐题分与用时 | 提交前按 `studentId + requestId` 查已落库作答，命中则原样返回，不再重算/覆盖 | 新增单测：重放返回原 `answerId/score`，未触发任何写入 |
| A11 | P1 | 修改任务/新增文书时仍可用任意历史文书扩大访问 | 与 A2 同一策略；已存在文书保留兼容，新增文书必须通过归属校验 | 后端单测 + 真实接口 |

## 3. 仍然开放的高优先级问题（按建议修复顺序）

### P0

1. **迁移脚本未接入启动（data-arch P0）**
   - `application.yml` 默认库 `legal_annotation` 缺 `annotation_diagram.round_id/author_role/authoritative`、`adjudication_decision.conflict_kind/target_*/selected_*` 等列，默认配置下提交标注/裁定直接 `Unknown column`。
   - 建议：接入 Flyway（`flyway-core` + `flyway-mysql`，`locations=classpath:db/mysql`），已有库 `baseline-on-migrate` + `baseline-version=019`；把 `MysqlTestSchema`/集成测试的硬编码清单改为通配；修复 V018 源文件缺失（仅 `target/classes` 残留）。

### P1（核心状态机）

2. **最终确认不关闭轮次**：`closeAllRounds` 注释写“撤回/最终确认”，实际只有撤回调用；19/19 CONFIRMED 任务残留 open STRUCTURED 轮。读取侧全部依赖 open 轮，一旦按注释关闭，`finalVersion/finalVersionExists/resolvedDiagram` 立刻不可见。需要同时改写入与读取口径。
3. **并发提交死锁**：两名标注员同时提交时，各自只见自己的提交，`advanceIfAllSubmitted` 双方都不推进，任务停在 PUBLISHED。需要行锁/重试或在同一事务内加锁重算。
4. **`submit` 半提交**：submission 先落库，后续切分/要素/关系/图示失败时 `return AppResult.fail` 仍提交事务；同 `requestId` 重试命中幂等分支直接成功，永不补写。已定位，未改。
5. **`saveArbiterDiagram` 无 CONFIRMED/阶段守卫**：已确认任务仍可写入权威图示，破坏只读边界。
6. **`decide` 不校验 `conflictId` 归属**：两套冲突编号并存（`d1..dN` 与 `i-*`），旧通道裁定永不算已裁定；伪造 `i-0-999999` 可注入切分点。
7. **专家 PENDING 问题按 `conflictId` 全局匹配**：忽略 `roundId`，历史问题会永久阻塞新轮确认。

### P1（教学/导出）

8. **教师评分不写逐题分**，知识点统计仍用自动比对分；真实库 16 条中 4 条总分 ≠ 逐题均分。
9. **删除题目只打 `DELETED`**，练习仍包含该题，学生继续按旧标准判分；真实库已存在 1 例。
10. **班级平均分按提交次数平均**，重做会拉低；下架练习/待批改 0 分也计入。
11. **知识点“最好成绩”双口径**：过滤 `pointId` 时用整卷分、不过滤时用单题分。
12. **多文书任务只导出第一份文书的最终版本**，manifest 却声明全部文书。
13. **学习时长/开始时间完全由客户端上报**，可任意刷时长。
14. **名单导入把“教师工号未匹配”标为可导入**，生成 `teacher_id=NULL` 的孤儿班级（真实库已有 1 个）。

### P1（数据层/部署）

15. 数据层 29 个 SQL 测试因 `@EnabledIfEnvironmentVariable` 长期 **Skipped**，迁移与 SQL 零执行覆盖。
16. `closed_at IS NULL` 让 91 条提交 / 37 条裁定 / 2 条结构化提交在关闭轮次后不可见。
17. 分页 `total` 多处写成 `records.size()`（`PublicQueryAppService:95`、`TeacherAppService:217/367/546`），前端永远只有第 1 页。
18. `findProgress.average_score` 用 `annotation_task.task_id = exercise_answer.exercise_id` 关联，两个 ID 空间不同，恒为 0。
19. 全表扫描/缺索引：`login_session.expires_at`、`guide_version` 计数、`annotation_task.annotator_ids` JSON 匹配、`task_change_log.task_id`。
20. 导入指纹作用域过大导致旧答案被覆盖；`updateDecision` 未捕获唯一键。

## 4. 冗余与架构（择要）

- **鉴权有 6 套并行实现**，失败状态码 401/200 混杂；ADMIN 判定 3 套。
- **`AdjudicationAppService` 3136 行 / 10 类职责**；切分点↔段落 4 份实现且已分叉，冲突数 4 套定义，当前轮 4 套实现。
- **`support/` 历史兼容层**：`RoundPolicy.documents()` 注释与实现矛盾；`saveFinalVersionLegacy`、`resolveDiagramByRound` 等只服务旧数据。
- **DTO 兼容构造器**散落（`ImportPreview` 旧构造、`OverviewTaskItem.averageScore()` 等），容易让错误字段长期存活。
- **生产零调用方法**：`saveRangeChange`、`import_preview` 三件套、`updateSubmissionStatus`（本轮已启用）、`GuideRepository.findAvailable`。
- **`GuideVersionRegistry` 注释仍描述 ACTIVE/ARCHIVED**，实际等价 `all()`，`findAvailable()` 已是死代码。

## 5. 结论

- 本轮把“任一任务管理者可枚举/接管全库文书”这条最严重水平越权链完整关闭，并补上了图示退回与作答重放两个会造成数据不可恢复的路径。
- 剩余 P0 是部署问题（迁移未接入），不影响当前 `legal_test` 实例，但会让新环境默认配置直接不可用。
- 剩余 P1 集中在状态机与统计口径，建议按第 3 节顺序逐项处理，每项都补“真实数据 + 接口”复现，不再只靠单测。

## 6. 第二轮修复（同日）

第二轮已继续关闭：

- 提交事务半提交、并发提交不推进、已发布任务换文书；
- 最终确认关轮次 + 最终版本读取不再依赖 open 轮；
- 确认后仍可写仲裁图示、裁定 `conflictId` 伪造、专家问题跨轮阻塞；
- 一致度展示与门禁统一为区间逐对算法；
- 图示审查绑定轮次（V021）；
- 最终版本/合成图示/审查记录统一读取权限；
- 删除题目解除练习引用、教师逐题评分、平均分口径、已发布练习禁止换题、题型/答案校验；
- 学习时长服务端计时与封顶、名单导入教师校验、多文书导出拒绝；
- Flyway 接入（全新库 20 个迁移一次成功）、缺失索引（V020）、分页 total；
- 登录失败锁定、明文口令迁移、指南版本存在性校验；
- 文档/练习/材料列表删除重复的 `taskId/exerciseId/materialId` 字段。

逐条记录、验证方式和剩余项见 `BUGFIX_LOG.md` 的“后端审计第二轮修复”。仍需继续处理的主要是：数据层 N+1 与 `average_score`、旧 `compare/conflicts` 通道下线、多文书导出合并、完整自助改密。

## 7. 第三轮修复（同日）

- **题目模型重构（V022）**：`teaching_question` 只保留题库归属/状态/当前版本；`teaching_question_version` 以 `(question_id, version)` 为主键保存不可变内容；`exercise_question` 保存练习→题目版本绑定。练习不再存 `question_ids` JSON。
- **删除语义**：删除题目只移出题库，不动已有练习；`purgeQuestionIfUnreferenced` 检查题库、练习、历史作答三重引用，全部无引用才物理删除。
- **个人资料与修改密码**：头像下拉进入个人资料页，可查看账号/角色/当前身份、修改显示名/单位；改密后撤销全部会话，前端提示“请重新登录”并跳登录页。
- **N+1**：材料列表改为一次批量读取文件元数据，不再逐行加载 LONGBLOB；裁定/进度循环账号名改为 `findByIds` 批量查询。

第三轮后，N+1 与“自助改密”两项已关闭；仍剩 `average_score`、旧 `compare/conflicts` 通道、多文书导出合并。

## 8. 第四轮清理（2026-12-15）

核对指南 v1.2 无多文书要求，按单文书模型清理：

- 删除无意义的 `TaskProgress.averageScore` 与管理员 `avgScore`；
- 删除旧 `compare`/`conflicts` 接口、服务、前端 API、mock 与测试，V023 清理 4 条 `d*` 孤儿裁定；
- V023 将 `annotation_task.document_ids` JSON 改为单列 `document_id`，任务/导出/导入统一单文书，前端创建任务改为单选文书。

至此审计遗留的 `average_score`、旧裁定通道、多文书功能全部关闭。

## 9. 第五轮：对照指南 v1.2 实测补齐（2026-12-15）

按指南 v1.2 的要素/关系/图示规则逐项真实执行，发现并关闭：

- 管理员指南目录 `GET /app/admin/guide` 因引用计数仍查已删除的 `teaching_question.guide_version` 而 500；改查 `teaching_question_version.guide_version`，真实页面列表/详情/导入/删除恢复，MySQL `GuideFileTest` 7 项通过；
- `ArgumentDiagram` 硬编码棕/黑主题覆盖指南 `diagramRules`，图示颜色、填充、关系节点、箭头与图例不符合 v1.2；改为按指南规则渲染，真实浏览器核对节点矩形/浅色/`#409eff`，S/A `#303133`，J/M `#409eff`，I `#606266`；
- 标注员、仲裁员、学生指南弹窗缺少“图示规则”页；统一补 `GuideDiagramRulesPanel`，管理员指南详情补颜色列；
- `GuideCatalog` 兜底 I 关系 `lineStyle` 从 `none` 改回 `solid`；`DecideView` 图示改为读取任务绑定指南规则。

仍可继续关注：指南定义 M（匹配关系）为“个别判断与一般判断之间的有序对”，当前前后端只校验操作数个数与嵌套，未按判断类型做强制校验；专家端图示复用前端 v1.2 默认规则（专家无任务指南读取权限）。

第五轮验证：后端 `464` 项、前端 `64` 项、生产构建通过；MySQL `GuideFileTest` 7 项通过；真实页面复核管理员指南页、标注指南弹窗与五类关系图示。

## 10. 第六轮：公共资料、专家指南、M 校验与图示拖拽（2026-12-15）

- **公共资料**：所有身份侧边栏新增“资料阅读”与“疑难问题文档”；资料阅读只读展示全部指南版本及四类规则；V024 新增 `guide_faq_document` 与管理员 CRUD，支持草稿/已发布、关联指南版本、标签检索，详见 `docs/design/reference-library.md`；
- **专家任务指南**：`EXPERT` 可读取任务绑定指南；专家问题页自动加载任务指南版本/图示规则并可在弹窗查看完整指南；
- **M 关系校验**：后端提交与前端添加同时校验 M 必须从个别判断指向一般判断；
- **图示拖拽**：`ArgumentDiagram` 改为响应式本地副本 + `change` 回传，标注/裁定/专家回复页支持拖拽并随保存持久化，只读审查页禁用拖拽。

第六轮验证：后端 `466` 项、前端 `64` 项、生产构建通过；MySQL `GuideFileTest` 8 项通过；全新库 23 个迁移、51 张表至 v024；真实页面/接口复核公共资料、专家任务指南、M 校验与拖拽持久化。

## 11. 第七轮：指南完整文档网页预览（2026-12-15）

- V025 新增 `guide_document`（原件元数据 + 网页预览 HTML）；导入时生成预览缓存，旧版本首次访问自动从原件转换；
- 通用 DOCX 转 HTML（标题、段落、表格、图片内嵌、行内样式），HTML 清洗、TXT/MD 转段落，PDF/图片内嵌预览，其他格式降级下载；
- `GET /app/guide/{version}/document` 与 `/document/file` 对所有登录身份开放；资料阅读默认“指南全文”，保留四类速查；各角色指南弹窗增加“完整指南”页；
- 真实 v1.2 预览含完整摘要、8 个二级标题、13 个表格、14 张图片；全新库 24 个迁移、52 张表。

第七轮验证：后端 `466` 项、前端 `64` 项、生产构建通过；MySQL `GuideFileTest` 9 项通过；`legal_test` 升至 v025；真实页面/接口复核完整预览、原件下载与导入即时转换。

补充：资料阅读默认以卡片网格展示全部指南缩略预览（`GET /app/guide/{version}/thumbnail` 返回文档开头安全 HTML，前端按比例缩小为首页预览；无原件版本显示文件类型封面），点击卡片后才进入完整文档预览；保留返回列表与 `?version=` 深链。

## 12. AI 助手（2026-12-15）

- V026 增加 AI 供应商/偏好、对话/消息、AI 标注工作区，以及练习模式与 AI 点评策略；
- 支持 DeepSeek 官方、OpenAI 兼容、OpenCode Go 兼容层；个人供应商优先于全局默认，不互相覆盖；
- 右侧统一 AI 对话栏：任务/练习+身份隔离，按钮注入上下文，首次注入完整指南，工具填写 AI 标注栏/裁定理由/专家问题报告；对话记录支持身份筛选和 JSON 下载；
- 切分/结构化 AI 独立栏：切分支持局部覆盖成残片、圆勾选合并与理由直接拼接；结构化拖拽必须整卡带入类型+理由；AI 图示不单独生成；
- 学生按考试/作业/自由练习策略使用 AI 点评，教师端可配置开关与时机。

第八轮验证：DeepSeek/OpenCode 真实连接与对话、切分工具调用、学生点评均通过；后端 `466` 项、前端 `64` 项、生产构建通过；MySQL `GuideFileTest` 9 项通过；全新库 25 个迁移、57 张表至 v026。

## 13. 单位制两级审批与标注工作台升级（2026-12-15）

- V027 新增 `unit`、账号序号序列、账号组织归属/组织角色与申请审批扩展字段；旧账号归入默认单位，已有管理员时创建默认单位管理员 `unitadmin`；
- 账号申请不再自选登录账号，单位必填（目录 + 其他）；已有单位由单位管理员审批，其他由总管理员审批并创建单位、任命首位申请人为单位管理员；账号由后端序号统一生成；
- 查询申请结果使用申请编号 + 姓名核对，审批通过后直接展示登录账号与加密存储的初始密码，改密后清除；
- 标注工作台：PDF 风格原文纸张视图与向左收起动画、原文拖选直接设为独立段落、切分初稿空状态与说明重做、AI 标注独立整高右栏且自适应布局；
- AI 要素/关系卡片取消拖拽，改为“应用到 P×”“添加关系”显式操作并限制只作用于对应段落；
- 论证图示放大节点与画布、紧致自适应 viewBox、点阵画布与卡片样式重做，旧布局自动缩放迁移。

第九轮验证：后端 `467` 项、前端 `64` 项、生产构建通过；全新库 26 个迁移、59 张表至 v027；MySQL `GuideFileTest` 9 项通过；真实接口与浏览器验证两级审批、查询凭证、拖选切分、AI 标注与图示渲染。


第九轮补充（切分交互简化）：按句号/分号切分按钮移至原文上方，点击时才切分（已有段落先确认覆盖）；用户在原文中拖选文字后立即把选区切分为独立段落，移除多余底部选区确认条与步骤说明；每个切分段落新增“删除”按钮，删除该切分并合并回相邻段落以便重新选择切分；段落列表统一只保留圆形勾选框作为选择/合并标记，移除行点击变色与重复 mergeSelected 状态。


第九轮补充 2（切分确认与排版）：原文拖选后先显示选区与“确认切分 / 取消”按钮，点击确认才切分；切分卡片改为统一网格排版（原文、理由输入、删除按钮分列对齐，小屏自动换行），删除按钮右对齐。


第九轮补充 3（切分片段独立与圆角底色提示）：原文拖选确认切分时只新增选中片段，不再自动生成前后残段；选区与已有切分重叠时移除被覆盖旧切分并仅保留新选区；删除切分直接移除该片段；所有切分按原文起始位置排序并重新编号 P1、P2…；原文中已切分片段用圆角暖色底纹标出，便于识别（提交时若仍有未切分原文给出明确提示）。
