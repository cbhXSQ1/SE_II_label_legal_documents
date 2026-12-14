# 后端审计报告 · 认证 / 账号审批 / 角色 / 管理员 / 指南版本 / 公共查询 / 文件

- **审计对象**：`label_legal_document/backend`（Spring Boot 3.5.7 + JdbcTemplate + 自研 `AuthActionTemplate`）
- **审计方式**：**只读**。逐文件阅读 controller / service / support / rule-impl / Jdbc repository + 单元测试；只读查询 `legal_test`（root，仅 SELECT）核对数据事实。**未修改任何源码或数据库数据**。
- **审计时间**：2026-12-14
- **负责范围**：认证与会话、账号/申请/审批、角色权限、管理员端、指南版本目录/导入/删除、公共查询、文件上传下载与安全策略
- **证据等级**：`静态` = 代码阅读确认；`DB` = 只读 SQL 确认；`未复现` = 需运行期进一步验证（本轮未启动服务）

## 结论摘要

| 严重度 | 数量 | 说明 |
|---|---|---|
| P0 | 2 | 全库文书枚举 + 借"自建任务"绕过文书对象级授权（读/改/归档他人文书） |
| P1 | 6 | 重复案号信息泄露、fileId 跨租户复用、导出包越权导入、凭据体系缺陷、自助申请管理员、指南删除引用完整性 |
| P2 | 18 | 枚举/输入校验、分页与会话语义、并发/幂等、事务边界、N+1、错误回显 |
| 冗余/架构 | 8 组 | 6 套并行的鉴权实现、3 套 ADMIN 判定、`AdminAppService` 707 行混合 5 个用例域、指南"可用版本"语义分散、DTO 兼容层、空实现死代码 |

---

## 一、P0

### P0-1 文书列表未做数据范围过滤：任何任务管理者可枚举全库文书（标题 + 案号 + 类型）

| 项 | 内容 |
|---|---|
| 位置 | `legal-data-mysql/src/main/java/com/seii/legal/data/mysql/JdbcDocumentRepository.java:105-115`（`search`）；`legal-function/src/main/java/com/seii/legal/function/service/DocumentAppService.java:285-315`（`list`）；权限集合 `DocumentAppService.java:42-49` |
| 问题 | `search(keyword, system, page, size)` 只有 `source_system` 与关键字条件，**没有 uploader/参与任务/班级等任何范围条件**；`DocumentAppService.list` 对 `TASK_MANAGER` 直接把请求参数 `system` 透传（默认 `null` = 不过滤系统），对 `TEACHER` 硬编码 `TEACHING` 但同样不按上传者过滤。 |
| 触发条件 | 以任一 `TASK_MANAGER` 登录 → `GET /app/document/list?page=1&size=100`（不带 `system`）；以任一 `TEACHER` 登录 → `GET /app/document/list` 可看到全部教学系统文书（含其他班级/其他教师上传）。 |
| 影响 | 泄漏全部文书的 `documentId`、标题、案号、文书类型。`documentId` 是 P0-2 的入口；案号/标题本身即案件敏感信息。 |
| 证据 | `静态` + `DB`：`legal_document` 共 35 篇，上传者来自 u8 与 10 个不同账号，其中 1 篇为 `TEACHING`、24 篇为 u8——列表接口对 u8 之外的 10 个上传者的文书同样可见。 |
| 建议修复 | 1) `search` 增加 `AND uploader_id = ?`（教师）+ `OR EXISTS(参与任务)`（标注员/仲裁员）；2) 管理端另开 `ADMIN` 全量接口，与业务列表分离；3) 列表 DTO 不返回案号或按需返回；4) 为 `legal_document` 增加明确的 `owner_scope`（ANNOTATION 任务管理者归属 / TEACHING 班级归属）以便统一判权。 |

### P0-2 建任务/建题目不校验文书归属 → 借"自己新建的引用"反向获得他人文书的读、写、归档权（对象级授权被自引用击穿）

| 项 | 内容 |
|---|---|
| 位置 | `legal-function/.../service/TaskAppService.java:150-156`（`documentAdapter.normalize` 后直接使用）、`:178-187`（落库）、`:236-320`（`update` 同样可用任意 `documentIds`）；`legal-function/.../support/TaskDocumentAdapter.java:12-27`（只做去重/去空）；`legal-rule-impl/.../DefaultTaskRule.java:145-166`（`checkPublish` 仅判"非空"）；授权判定 `DocumentAppService.java:346-373`（`writeDeniedReason`）、`:379-413`（`readDeniedReason`）；`legal-data-mysql/.../JdbcDocumentRepository.java:215-221`（`findReferencingTasks` 不区分任务归属/状态）；文件侧 `legal-function/.../support/FileAccessPolicy.java:61-67` + `JdbcTaskRepository.java:255-269` |
| 问题 | 三处判定都把"存在一个把该文书列为 `document_ids` 的任务，且我是该任务的 publisher/annotator/arbiter"当作合法依据。但**建任务时既不校验文书存在，也不校验我是否有权使用该文书**，因此攻击者可以先伪造引用、再由引用导出权限。教师侧同构：`TeacherAppService.java:371-451` 的 `saveQuestion` 接受任意 `documentId`，之后 `JdbcDocumentRepository.java:223-233` 的 `isTeachingDocumentOwnedBy(documentId, teacherId)` 因"题目属于我的班级"而变真。 |
| 触发条件 | ①（任务管理者）`GET /app/document/list` 拿到他人 `documentId` → `GET /app/user/list?identity=ANNOTATOR` 与 `?identity=ARBITER` 取两个账号 → `POST /app/task/create {name, guideVersion(存在的版本), documentIds:[victimDocId], annotatorIds, arbiterId, deadline, draft:true}` → 之后 `GET /app/document/{victimDocId}`（全量正文 + `CaseInfoView`：法院/案由/裁判要点/裁判要旨/关联法条）、`POST /app/document/{victimDocId}/case-info`（篡改）、`POST /app/document/{victimDocId}/delete`（归档删除）。②（教师）`POST /app/teacher/question`（`questionType` 任意）携带他人教学文书 `documentId` → 同样获得 `GET/POST /app/document/{id}` 读写权。 |
| 影响 | 跨任务管理者、跨班级、跨系统的**任意文书正文读取 + 案件信息篡改 + 归档删除**；同一根因还会让 `FileAccessPolicy` 对已知 `fileId` 放行下载（见 P1-2）。属于最严重的水平越权。 |
| 证据 | `静态`（完整调用链已逐行核对；`checkPublish` 仅校验 `guideVersion/documentIds/annotator/arbiter/deadline`，无归属校验）。 |
| 建议修复 | 1) `create/update/saveQuestion` 落库前统一调用一个 `DocumentAccessPolicy.assertUsable(account, documentId)`：仅允许 (a) `uploader_id == 我` 或 (b) 我已参与的历史任务引用，或 (c) 管理员；2) `readDeniedReason/writeDeniedReason` 改为"引用任务必须在我参与之前已存在"不可行，应改为**文书维度的 owner 表**（`document_owner`）而不是"由引用反推"；3) 归档状态（`isArchived`）在读写判定中一律拒绝；4) 管理端另行授权，不参与业务判权。 |

---

## 二、P1

### P1-1 重复案号检测未做归属校验，泄漏他人文书详情

| 项 | 内容 |
|---|---|
| 位置 | `DocumentAppService.java:130-138`（`findByCaseNo` → `duplicateResult`）、`:317-327`（`duplicateResult` 返回 `title/reasonText/CaseInfoView`）；`JdbcDocumentRepository.java:58-82`（唯一键冲突时抛出带整条记录的 `DuplicateDocumentException`） |
| 问题 | 上传文书时若解析出的 `caseNo` 与库中已有文书相同，接口**直接返回该已有文书的 id、标题、裁判理由片段和完整结构化案件信息**，没有任何 `uploader/participant` 校验。 |
| 触发条件 | 任务管理者或教师 `POST /app/document/upload {content: "...（2023）京01民终123号...", ...}`（案号可来自 P0-1 的列表）。 |
| 影响 | 未授权读取他人案件的裁判理由正文片段与 15 个案件字段；同时构成"案号存在性"预言机。 |
| 建议修复 | 重复时仅返回 `duplicated=true` 与"案号已存在"，不返回任何既有文书字段；若前端确需跳转，先按 P0 修正后的对象级授权校验归属，通过后才回 `documentId`。 |
| 证据 | `静态` |

### P1-2 `fileId` 复用无归属校验：可把任意存储文件"重新发布"给他人/全班学生，且文书正文与原件可分离

| 项 | 内容 |
|---|---|
| 位置 | `DocumentAppService.java:86-115`（`fileId` → `fileRepository.find` 无归属校验；`bytes` 取存储文件、`content` 取请求体，两者可不同）；`TeacherAppService.java:259-269`（材料 `fileId` 仅做格式校验）；`FileController.java:46-77`（任一已登录身份均可上传，无身份限制、无配额）；授权后果 `FileAccessPolicy.java:69-84`（文件一旦被材料引用，班级任课教师与在册学生即获下载权） |
| 问题 | 所有"引用已有文件"的入口都信任客户端给的 `fileId`，不校验上传者/所属对象。 |
| 触发条件 | 已知某 `fileId`（来自导出包返回的 `/app/file/{fileId}`、前端缓存、日志、他人分享）时：教师 `POST /app/teacher/material {fileId, classId(自己的班), publish:true}` → 该文件立刻对其班级全体学生可下载；任务管理者 `POST /app/document/upload {fileId, content:"任意文本"}` → 生成一篇"原件是他人的、正文是我编的"文书，破坏标注可追溯性。 |
| 影响 | 跨租户文件再分发（学生可下载标注系统的原始文书）、数据完整性破坏（原件与正文不一致）、存储放大（无配额）。 |
| 建议修复 | 引用文件时校验 `stored_file.uploader_id == 当前账号` 或 `账号属于该文件的既有授权域`；`file_type` 作为服务端受控字段而非客户端传值；文书上传不允许"fileId + 自定义 content"并存；上传接口按身份/容量限流。 |
| 证据 | `静态` |

### P1-3 导出包导入不校验归属，可解析他人导出包并借新建任务扩大访问

| 项 | 内容 |
|---|---|
| 位置 | `legal-function/.../service/ExportAppService.java:251-322`（`importFile`：`fileRepository.find(command.fileId())` 后直接 `exportRule.parseImport`）、`:289-322`（用包内 `documentIds` 建 DRAFT 任务）；鉴权 `:560-577`（仅要求 `TASK_MANAGER`） |
| 问题 | 导入只看"是不是任务管理者"，不看"这个导出包是不是我导出的"。而导出包内含任务名、文书 id/标题、标注员 id/姓名、仲裁员、导出时间、指南版本，并被用于创建新任务（从而再次触发 P0-2 的引用授权）。 |
| 触发条件 | 已知他人导出包的 `fileId`（P1-2 的同一泄漏面）→ `POST /app/export/import {fileId}`。 |
| 影响 | 跨任务管理者读取导出元数据 + 通过新建任务获得对包内文书的读写权；`import_fingerprint` 还会把该包"占用"，导致原主人无法再导入同一包（拒绝服务）。 |
| 建议修复 | 导入前校验 `export_record.exporter_id == 当前账号`（或显式共享授权）；指纹归属与导入者绑定；对 `documentIds/annotatorIds` 走 P0-2 的可用性校验。 |
| 证据 | `静态` |

### P1-4 凭据体系：明文口令兼容分支 + 8 个演示账号明文 `123456` + 无自助改密 + 登录零限速

| 项 | 内容 |
|---|---|
| 位置 | `legal-common/src/main/java/com/seii/legal/common/security/AccountPasswords.java:52-54`（非 `pbkdf2` 前缀的存量口令回退为**明文 `equals` 比较**）；`AuthAppService.java:58-101`（登录无失败计数/锁定/退避）；`TeachingAdminAppService.java:332-354`（唯一的口令重置，且只允许重置学生）；`AuthController.java` 全部端点无速率限制；部署脚本 `start-local.ps1:75` 公开演示口令 |
| 问题 | ① 数据库里确实存在明文口令账号；② 代码为兼容这些账号长期保留明文比较路径；③ 除"教学管理员重置学生密码"外**全系统没有任何改密入口**（教师/标注员/仲裁员/专家/管理员的口令永久不变）；④ 登录可无限次尝试。 |
| 触发条件 | `DB` 只读确认：`user_account` 中 8 行 `password_hash = '123456'`，账号为 `u1..u8`（`admin / zhao / liu / chen / zhangsan / wang / sun / qian`），其中 `u1` 同时持有 `ADMIN` + `TEACHING_ADMIN`。直接 `POST /app/auth/login {"account":"admin","password":"123456"}` 即可接管最高权限。 |
| 影响 | 离线拖库即得管理员口令；在线爆破无障碍；口令不可轮换意味着一旦泄漏永久有效；`AccountPasswords.matches` 的明文分支使"PBKDF2 + 盐"的安全承诺对存量账号失效。 |
| 建议修复 | 1) 迁移脚本：对非 `pbkdf2` 存量口令立即重写为随机临时口令并置 `must_change_password`，删除明文比较分支（只保留"格式非法 → 失败"）；2) 增加登录失败计数（账号 + IP 双维度）+ 指数退避/锁定；3) 提供自助改密与"首次登录强制改密"；4) 演示环境口令改为启动时随机生成并只在控制台打印一次。 |
| 证据 | `静态` + `DB` |

### P1-5 任何人可自助申请 `ADMIN` 身份，管理员"一次点击"即创建管理员账号

| 项 | 内容 |
|---|---|
| 位置 | `AuthAppService.java:187-195`（仅校验 `identity.belongsTo(system)`，`ADMIN/ADMIN` 合法）；`AdminAppService.java:152-191`（`APPROVE` 直接按申请身份建号并授 `ADMIN`，无二次确认、无双人复核、无角色差异化提示） |
| 问题 | 审批入口把"申请人自选的身份"当作最终授权角色；`request.roles()` 虽可覆盖，但默认就是 `List.of(app.identity())`。对比 `TeachingAdminAppService.java:438-450` 明确拦截了教学管理员/系统管理员身份，系统管理员侧没有对应防线。 |
| 触发条件 | 匿名 `POST /app/auth/apply {system:"ADMIN", identity:"ADMIN", name, unit, account:"newadmin", note:"..."}` → 管理员在待审批列表点"通过" → 新管理员账号生成，初始口令为一次性随机串（比旧版固定 `123456` 好，但仍只需一次误点）。 |
| 影响 | 结合 P1-4（无改密、无限速），一条公开申请 + 一次误审批即可获得不可撤销的管理员权限；审批界面缺少"这将创建一个管理员"的高危提示。 |
| 建议修复 | 1) 禁止自助申请 `ADMIN`（该身份只能由既有管理员在账号管理里显式授予）；2) 审批管理类身份要求输入确认短语/二次审批人；3) 审批响应与审计日志标注"高危授权"。 |
| 证据 | `静态`（`DB`：`account_application` 现有 41 条 `ANNOTATION`、30 条 `TEACHING`、0 条 `ADMIN`，尚未被利用） |

### P1-6 指南版本删除：引用统计不完整 + "先统计后删除"存在 TOCTOU，且外键会让接口报通用错误

| 项 | 内容 |
|---|---|
| 位置 | `AdminAppService.java:508-523`（`countReferences` → `deleteVersion`，无锁、无 `SELECT ... FOR UPDATE`）；`legal-data-mysql/.../JdbcGuideRepository.java:71-81`（只统计 `annotation_task / learning_material / exercise / teaching_question`）、`:84-86`（直接 `DELETE FROM guide_version`） |
| 问题 | ① 引用真值实际有 6 处：上述 4 张表 + `guide_reference` + `guide_reading`，后两者对 `guide_version` 有 **RESTRICT 外键**（`DB` 确认 `guide_reference_ibfk_1`、`guide_reading_ibfk_1`，`DELETE_RULE=NO ACTION`），但未统计；② `annotation_task.guide_version` 是纯文本、**没有外键**，因此并发窗口内新建/修改任务可以插入一个即将被删除的版本号，删除照样成功，留下悬挂引用（后续 `AnnotationGuideAppService.taskGuide` 只能返回空标签）；③ 统计与删除之间无事务隔离/行锁。 |
| 触发条件 | ① 某版本只有 `guide_reading`（标注员已确认阅读）或只有 `guide_reference` 记录时，`DELETE /app/admin/guide/{version}` 通过前置检查 → `DELETE` 触发外键错误 → 返回 `数据保存失败：关联数据不存在或违反唯一约束，请刷新后重试`（`GlobalExceptionHandler.java:91-96`），而不是"被引用不能删除"；② 并发：`DELETE` 与 `TaskAppService.create:185 saveReference` 交错。 |
| 影响 | 删除守卫被绕过（引用完整性依赖外键兜底而非业务检查）、错误提示误导运维、可能产生"任务绑定了不存在的指南版本"的持久脏数据。 |
| 建议修复 | 1) `countReferences` 用一条 SQL 覆盖 `guide_reference`、`guide_reading`（并考虑 `guide_version.file_id` 反向引用）；2) 删除在同一事务内 `SELECT ... FOR UPDATE` 锁定版本行，并对 `annotation_task` 的 `guide_version` 增加外键或迁移为 `guide_reference` 单一真值；3) 捕获外键冲突并转换为业务提示。 |
| 证据 | `静态` + `DB`（外键与 `DELETE_RULE` 已核对） |

---

## 三、P2

### P2-1 `GuideVersionRegistry.available()` 返回全部版本（含 `ARCHIVED`），与自身文档语义矛盾；`findAvailable()` 成为死代码
- 位置：`legal-function/.../support/GuideVersionRegistry.java:17-24`（文档：ARCHIVED 不可再被引用）、`:36-39`（实现 `return all()`）、`:41-45`；`legal-data-mysql/.../JdbcGuideRepository.java:41-45`（真正过滤 `ACTIVE/AVAILABLE` 的 `findAvailable`）；消费方 `PublicQueryAppService.java:104`。
- 触发：`GET /app/guide/list` 返回已归档版本；前端把首个元素当"最新版本"（`GuideView.vue:13`），管理员/教师据此为新任务/材料选到归档版本。
- 影响：已下架版本仍被新对象引用，版本治理语义失效；`DB` 中确实存在 1 个 `ARCHIVED` 版本。
- 修复：`available()` 改调 `findAvailable()`；同时把"当前生效版本"判定收敛到注册表一处。

### P2-2 `/app/user/list` 分页与过滤语义错误、管理类身份未被排除
- 位置：`PublicQueryAppService.java:82-95`（`total = users.size()`，与 `found.total()` 不一致；先分页后过滤 `ENABLED`）、`:74-84`（`identity == null` 时走 `accountRepository.search(keyword, page, size)`，**无身份过滤**）、`:31-37`（`ALL_PEOPLE` 注释称"管理类身份不作为被选人"）。
- 触发：`ADMIN` 带 `identity` 为空查询 → 结果集中出现 `ADMIN/TEACHING_ADMIN/TASK_MANAGER` 账号（与注释相反）；分页大小 20、其中 3 个禁用账号 → 前端拿到 17 条但 `total=17`，翻页错位/提前终止。
- 影响：人员选择器出现不可选的人；分页总数抖动导致漏人；`DB` 中 1 个禁用账号 + 8 个演示账号即会命中。
- 修复：SQL 层过滤 `status='ENABLED'` 与允许身份集合，`total` 用 `found.total()`。

### P2-3 公共查询：任意已登录身份可读任意指南版本；`operator` 泄露管理员 accountId
- 位置：`PublicQueryAppService.java:114-132`（注释声称"学生只能按练习/题目绑定版本查看"，实际无任何绑定校验）、`:98-112`（`operatorId` 直接作为 `operator` 返回）。
- 影响：指南内容外泄面扩大（低敏）、内部账号标识外泄。
- 修复：按 `guide_reference`/任务绑定校验版本可见性；对外只回展示名。

### P2-4 匿名申请查询与申请接口仍是账号/申请枚举预言机，且无限速
- 位置：`AuthAppService.java:145-158`（`applicationStatus` 按 `account` 返回最新申请，失败/成功可区分）、`:219-227`（`apply` 的"已有待审批申请"分支与"账号不可用"分支可区分登录名状态）、`AuthController.java:47-57`。
- 影响：可批量探测某登录名是否已注册/是否有待审批申请（姓名/账号虽已掩码，状态与系统/身份未掩码）。
- 修复：加验证码/限速；统一为"已受理，请留意通知"，不区分分支。

### P2-5 会话生命周期：无空闲/绝对双层过期、无并发会话上限、无"撤销其他会话"、身份选择不换 token
- 位置：`AuthAppService.java:34`（固定 8h）、`:81-87`（每次登录新增一行）、`:117-123`（`select` 复用同一 token 且不延长有效期）；`JdbcSessionRepository.java:26-54`；`SessionCleanupScheduler.java:23-30`；`login_session` 表无 `created_at/last_used_at`（`DB` 确认）。
- 影响：token 泄漏后 8h 内持续可用；用户无法感知/踢掉其他设备；`DB` 中 8 个账号累积 388 条会话（说明长期多端登录）。注：token 为 122 位随机、库内只存 SHA-256，风险被显著缓解，故列 P2。
- 修复：`last_used_at` + 空闲超时；登录时可按策略收敛旧会话；`select` 时轮换 token；提供会话列表/登出全部。

### P2-6 审批链路的并发与幂等：待审批申请无唯一约束，重复申请会永久卡死
- 位置：`AuthAppService.java:223-227`（`findPendingByAccount` 先查后插，无唯一键）；`DB`：`account_application` 仅有 `(status, system_type, applied_at)` 索引；`AdminAppService.java:179-181`（批准时"账号已存在"直接失败）。
- 触发：并发两次 `apply` 同一登录名 → 两条 `PENDING`；第一条批准建号后，第二条永远停在 `PENDING`（批准报"账号已经存在，无法批准该申请"，无自动合并/关闭）。
- 修复：加 `UNIQUE(status, login_name)`（或部分唯一索引）并在审批时把同登录名的其他 pending 自动置 `REJECTED`。

### P2-7 `updateAccountRoles` 绕过"教师/学生账号由教学管理员审批"的策略，且丢弃审计原因
- 位置：`AdminAppService.java:302-343`（只做 `checkRoleCombination`，无 `TEACHER/STUDENT` 拦截；对比 `:169-174`）；`AdminDtos.java:69-75` 的 `reason` 字段从未使用（`saveChangeLog` 无原因）。
- 影响：系统管理员可给任意账号加 `STUDENT/TEACHER` 而不建 `class_membership`（产生半残学生账号）；角色变更审计缺少原因，事后无法追责。
- 修复：与审批路径共用同一策略校验；`reason` 落库/写日志。

### P2-8 任务更新/撤回缺乐观锁；`update` 不校验角色，发布后改文书不补轮次
- 位置：`TaskAppService.java:276-312`（新增 `annotatorIds/arbiterId` 未校验 `ANNOTATOR/ARBITER` 角色，`create` 在 `:138-145` 有校验）；`:290-307`（仅 `DRAFT` 才 `syncDraftRounds`，`PUBLISHED/WITHDRAWN` 改 `documentIds` 不补轮次）；`JdbcTaskRepository.java:134-145`（`WHERE status <> 'CONFIRMED'`，不校验当前状态）、`:147-156`；`withdraw:322-354` 先 `update` 再 `updateStatus` 双写。
- 影响：并发 `publish`/`withdraw` 互相覆盖，轮次与状态可能不一致；发布后换文书导致新文书无轮次、标注员无法提交；非标注员账号可被指派为标注员。
- 修复：`UPDATE ... WHERE status = ?` 乐观锁；`update` 校验角色；任何 `documentIds` 变化都走 `syncDraftRounds`/`reopen`；`withdraw` 合并为一条 SQL。

### P2-9 `create`/`importFile` 输入校验缺口：`guideVersion` 不存在、`command == null` 直接 NPE
- 位置：`TaskAppService.java:146-166`（未校验 `guideVersion` 存在性，靠 `guide_reference` 外键兜底 → `saveReference` 抛 `DataIntegrityViolationException`，用户看到"数据保存失败"）、`:124-130`（`command` 未判空）；`ExportAppService.java:149-154`（`command.taskId()` 直接解引用）；`TeacherAppService.java:648-674`（`saveExercise` 同样不校验版本存在性）。
- 修复：统一 `GuideVersionRegistry.resolve()` 前置校验；service 入口对 request 判空并返回业务提示。

### P2-10 导出创建：重复 `requestId` 时返回旧记录却写入孤立的 `stored_file`；文件名唯一性靠先查后插
- 位置：`ExportAppService.java:169-180`（`fileNameExists` 先查）、`:225-248`（先 `fileRepository.save`，再 `saveRecord` 命中 `DuplicateKeyException` 回退旧 id → 新建的文件无人引用）；`JdbcExportRepository.java:37-65`。
- 影响：每次幂等重试泄漏一个最大 50MB 的存储文件；并发同名导出可同时成功。
- 修复：把生成包放在 `saveRecord` 成功之后；`export_record.exporter_id + request_id` 已有唯一约束（好），文件名唯一性用唯一索引。

### P2-11 文书删除 TOCTOU 且"归档"语义未被消费：删除后仍可按 id 读取
- 位置：`DocumentAppService.java:239-262`（`isReferenced` 与 `archive/delete` 之间无锁；删除不清理 `stored_file`）；`JdbcDocumentRepository.java:179-194`（`isReferenced`/`isArchived`）；`:188-194` 的 `isArchived` **无任何生产调用**（grep 仅接口/实现）；`detail/caseInfo/saveCaseInfo` 不检查归档。
- 影响：并发建任务时可能物理删除被引用文书；"已删除"文书内容仍可读，删除承诺不成立。
- 修复：删除前 `SELECT ... FOR UPDATE`；读写判定统一拒绝 `document_archive` 命中项。

### P2-12 上传面：无身份/配额限制；二进制格式仅校验魔数；内容整块进内存/BLOB
- 位置：`FileController.java:46-77`（`executeAuthenticated`，不限制身份）、`:58-74`（整块 `getBytes()` 后写 BLOB）；`FileUploadValidator.java:81-103`（扩展名 + 首 4-8 字节魔数；`docx/zip` 共用 `isZip`，`doc/xls` 共用 OLE）；`legal-app/src/main/resources/application.yml:14-17`（`max-file-size/max-request-size = 50MB`）。
- 影响：任意学生可上传 50MB 文件并长期占用库空间；伪装扩展名的压缩炸弹/宏文档可通过；大文件整块驻留内存。
- 修复：按身份限制上传类型/配额；DOCX 深度校验（解包条目白名单，复用 `SafeZipReader`）；流式存储。

### P2-13 异常处理回显内部消息；业务失败一律 HTTP 200
- 位置：`GlobalExceptionHandler.java:47-55`（`IllegalStateException/IllegalArgumentException` 原样回显）、`:98-102`（兜底"系统繁忙"但状态码 200）；`AppResult.java` 无状态码；仅 `AuthException` 为 401。
- 影响：前端/监控无法区分成功与失败；`parseTime`、`AccountPasswords` 等内部提示外泄；对自动化探测不友好。
- 修复：业务失败使用 4xx（或统一 `code` 字段），内部异常只记日志。

### P2-14 管理员总览/指南列表的 N+1 与全量扫描
- 位置：`AdminAppService.java:525-593`（遍历全部任务，每任务 `findProgress`、每文书 `pendingConflictCount` 内多查询、再有 `conflictStatsProvider` 逐文书循环；分页在内存完成）、`:488-506`（每个版本一次 4 表 UNION COUNT）、`:595-644`（`latestRound` 每文书 2 次 `findCurrentRound`）。
- 影响：任务量上千时，一次 `GET /app/admin/overview` 可触发上万次查询；指南列表页随版本数线性放大。
- 修复：改成 SQL 聚合 + 分页下推；引用计数用 `GROUP BY` 一次取回。

### P2-15 教学管理员导入：结果下载指向源文件、模板接口无鉴权、规则返回值被丢弃、重复导入覆盖班级信息
- 位置：`TeachingAdminAppService.java:217-218`（`ImportRecord(fileId, resultFileId)` 两处都塞 `command.fileId()`）、`:240-243`（`downloadUrl` 即源 Excel）；`:116-118` + `TeachingAdminController.java:60-71`（`/import/template` 无 Authorization）；`:178-180`、`:206-213`（`classAction`/`studentClass` 返回值未使用，属"计算了不执行"）；`:182-189` + `JdbcTeachingAdminRepository.java:66-73`（存在同 `class_code` 时覆盖 `name/teacher_id/term`）。
- 影响：导入结果页下载的是原始名单（误导）；模板公开（低）；空白班级编号/转班判定失效；误导入会静默改掉班级名称/任课教师/学期。
- 修复：生成真正的结果文件；模板接口加鉴权；用规则返回值做分支或删除该方法；班级更新需显式确认或只补空字段。

### P2-16 文件访问策略每次都做 N+1 查询，且多材料时逐条查班级成员
- 位置：`FileAccessPolicy.java:69-99`（每个引用材料一次 `findClass` + 一次 `findClassMembers`；成员列表全量加载后在内存 `anyMatch`）。
- 影响：高频下载放大 DB 压力；班级成员上千时单次下载 O(n)。
- 修复：`EXISTS` 子查询一条 SQL 判定"是否任课教师/在册学生"。

### P2-17 `AdminDtos` 兼容层与前端契约脱节
- 位置：`AdminDtos.java:35-41`（`ApplicationItem` 11 参重载）、`:63-66`（`AccountItem.accountId()`）、`:139-142`（`GuideVersionItem.operatorName()`）、`:148-151`（`GuideListResponse.list()`）、`:168-173`、`:175-193`（`OverviewTaskItem` 11 参重载 + `taskId/publisherName/averageScore/adjudicatedConflicts`）、`:202-214`（`OverviewResponse` 重载 + `totalTasks/totalConflicts`）。
- 问题：这些别名方法不是 record 组件，Jackson 不会序列化，前端实际使用的是 `id/operator/versions/taskCount/conflictCount`（已核对 `frontend/src/views/admin/*.vue`、`AccountsView.vue`）——即"兼容层"从未生效，只是 Java 侧的第二套真相。
- 修复：删除别名与重载，或真正在 JSON 层做别名（`@JsonProperty`）并补契约测试。

### P2-18 默认部署配置：数据库默认 `root/root`、默认监听全地址、JDBC 无 TLS 参数
- 位置：`legal-app/src/main/resources/application.yml:1-10`（`server.port` 未绑定 `address`；`username: root` / `password: root` 作为兜底；`jdbc:mysql://localhost:3306/legal_annotation` 无 `sslMode`）。
- 影响：忘记设置 `LEGAL_DB_*` 环境变量时以最高权限账号连库；按 README 的默认行为对外可达；库口令在网络中以明文传输（若跨主机）。
- 修复：默认值改为必填（启动即失败）、最小权限账号、显式 `server.address=127.0.0.1` 与 `sslMode=VERIFY_IDENTITY`。


---

## 四、冗余 / 架构混乱

1. **六套并行的鉴权实现，语义已漂移**
   - `AuthActionTemplate`（`support/AuthActionTemplate.java:41-70`）
   - `TeachingAdminAppService.authorize`（`:560-577`）
   - `TeacherAppService.authenticate`（`:1357-1377`）
   - `StudentAppService.withAuthenticatedStudent`（`:604-625`）
   - `ExportAppService.authenticate`（`:560-577`）
   - `AdjudicationAppService.authenticate`（`:2352-2369`）
   - `PublicQueryAppService.authenticate`（`:148-161`）
   差异：前两者"会话身份 + 角色"双校验；`AuthActionTemplate` 只在传入 `allowedIdentities` 时才查角色，传 null 时调用方各自补查（`TaskAppService:443`、`DocumentAppService:428-431`）；失败返回有 `AuthException`（HTTP 401）与 `AppResult.fail`（HTTP 200）两种。**同一"未登录/无权限"在不同接口返回不同状态码**，前端只能靠 `success` 判断。

2. **ADMIN 判定三套，同一动作在不同入口结论相反**
   - `FileAccessPolicy.java:56-59`：`user.identity()==ADMIN` → 任意文件；
   - `DocumentAppService.java:352-355/385-388`：`scope==ALL_TASKS && identity==ADMIN`；
   - `TaskAppService.java:648-651`：`identityRule.hasRole(account, ADMIN)`（角色而非会话身份，与同方法内 `PROGRESS_IDENTITIES` 的会话身份判断并存）；
   - `AdjudicationAppService.java:2814-2821`：`involvedInTask` 的 `default -> false`，**ADMIN 被拒绝**，而 `AllowedActionResolver.java:51-54` 明确给 ADMIN 下发"查看最终版本"按钮 → 点了必失败。

3. **`AdminAppService` 过大且职责混杂**（707 行）：申请列表/审批建号、账号检索/角色与状态变更、指南解析/导入/列表/详情/删除、全系统总览统计、事件发布、N+1 统计、"版本引用计数"全部在一个类。建议拆分：`ApplicationReviewService`、`AccountAdminService`、`GuideVersionAdminService`、`AdminOverviewQuery`、`AdminNotificationPort`。

4. **指南"目录/版本可用性"语义分散在 5 处**
   - `GuideVersionRegistry.available()==all()`（`:36-39`）
   - `GuideRepository.findAvailable()`（真正的状态过滤，生产未调用）
   - `AdminAppService.importGuide` 硬编码 `STATUS_AVAILABLE`（`:398`）
   - `GuideCatalog` 作为"默认标签字典"被 `DefaultGuideRule`/`GuideJson` 在解析与**解码**时悄悄补 `name/group`（`GuideJson.java:67-73,100-109`）
   - `AnnotationGuideAppService.taskGuide` 用 `findReference or task.guideVersion` 双来源兜底（`:58-59`）
   结果：`available()`、`findAvailable()`、`importGuide`、`taskGuide`、`AdminAppService.listGuides` 各自定义"什么版本能选/能读"。

5. **引用登记三处写、五处读，真值不唯一**：`TaskAppService:185`、`TeacherAppService:312,673` 写 `guide_reference`；`AnnotationGuideAppService:58`、`ExportAppService:182-184`、`AdminAppService:471-472` 直接读 `guide_version.file_id`/`task.guide_version`；`JdbcGuideRepository.countReferences` 又只认 4 张表的文本列。同一"版本被谁引用"的问题有 3 套答案。

6. **DTO 兼容层是死代码**：见 P2-17；另有 `FunctionHelpers`（`support/FunctionHelpers.java:15-21`）只是 `PageResult` 的转发包装；`TeacherAppService.MAX_SIZE=10000`（`:84`）绕过全站 `PageResult.MAX_SIZE=100` 的统一上限。

7. **空实现 / 死代码 / 无效参数**
   - `DefaultGuideRule.ensureReadOnly`、`registerReference`（`:539-545`）为空实现，`AdminAppService.java:405` 的调用是安慰剂；接口承诺"只读不可变"实际无行为。
   - `DefaultTeachingAdminRule.studentAccount`（`:122-131`）死代码，且返回 `Account(password=学号)` 的明文口令模型，一旦被复用即事故。
   - `DocumentRepository.isArchived` 无生产调用（见 P2-11）。
   - `DefaultAccountRule.atLeastOneRole(roles, removed)` 的 `removed` 永远传 `null`（`AdminAppService.java:324`）。
   - `TaskQueryStrategy` 的 `system` 参数被 3 个策略实现全部忽略（`ManagerTaskQueryStrategy:25-33` 等），跨系统边界只靠调用方身份兜底。
   - `UpdateAccountRolesRequest.reason` 被忽略（P2-7）。

8. **职责交叉的"功能层"边界**：`FileController` 自己做文件名规范化、扩展名推断、`MediaType` 映射、上传校验编排（`:110-165`），而同样的规范化在 `FileUploadValidator.extensionOf` 里已有一份；`TeachingAdminAppService` 同时承担 XLSX 解析、鉴权、规则调用、建号、通知、密码重置；`AdminAppService` 直接 `eventPublisher.publishEvent` 而非经端口。这些让"同一规则只实现一次"的约定失效。

---

## 五、最严重的 8 条（汇总）

1. **P0-1 全库文书枚举**：`GET /app/document/list` 无数据范围过滤，任何任务管理者（教师为全部教学文书）可拿到全库 `documentId/标题/案号`（`JdbcDocumentRepository.java:105-115` + `DocumentAppService.java:285-315`）。
2. **P0-2 对象级授权被"自建引用"击穿**：`POST /app/task/create`（或教师 `saveQuestion`）不校验文书归属 → 随后可 **读取他人文书全文与案件信息、篡改案件信息、归档删除**（`TaskAppService.java:150-187`、`DocumentAppService.java:346-413`）。
3. **P1 重复案号泄漏**：上传一个已存在的案号即返回他人文书的 id/标题/裁判理由片段/完整案件信息（`DocumentAppService.java:130-138,317-327`）。
4. **P1 `fileId` 跨租户复用**：教师把任意已存在的文件挂到自己班级材料后，全班学生即可下载；文书上传还允许"原件 A + 正文 B"分离（`TeacherAppService.java:259-269`、`DocumentAppService.java:86-115`、`FileAccessPolicy.java:69-84`）。
5. **P1 导出包越权导入**：任何任务管理者可解析他人导出包（任务名/文书/标注员/时间），并借新建任务扩大对文书的访问，同时用 fingerprint 阻断原主人再导入（`ExportAppService.java:251-322`）。
6. **P1 凭据体系缺陷**：8 个演示账号（含 `admin`）库内明文 `123456`，`AccountPasswords` 保留明文比较分支，除"重置学生密码"外**无任何改密入口**，登录零限速（`AccountPasswords.java:52-54`、`AuthAppService.java:58-101`、`DB` 确认）。
7. **P1 自助申请管理员**：`POST /app/auth/apply` 允许 `system=ADMIN, identity=ADMIN`，管理员一次误点即创建新管理员（`AuthAppService.java:187-195`、`AdminAppService.java:152-191`）。
8. **P1 指南版本删除守卫不完整 + TOCTOU**：`countReferences` 漏掉 `guide_reference`/`guide_reading`（二者对 `guide_version` 为 RESTRICT 外键），删除会抛通用 DB 错误；且统计与删除无锁，`task.guide_version` 无外键可产生悬挂引用（`AdminAppService.java:508-523`、`JdbcGuideRepository.java:71-86`、`DB` 外键核对）。

---

## 附录 A：只读验证记录

```sql
-- 只读；数据库 legal_test（root）
SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
FROM information_schema.REFERENTIAL_CONSTRAINTS
WHERE CONSTRAINT_SCHEMA='legal_test';                       -- guide_reference/guide_reading -> guide_version, NO ACTION

SELECT account_id, login_name, status, roles FROM user_account
WHERE password_hash NOT LIKE 'pbkdf2%';                     -- 8 行明文 '123456'（u1..u8，含 ADMIN）

SELECT uploader_id, source_system, COUNT(*) FROM legal_document GROUP BY uploader_id, source_system;
                                                            -- 35 篇，来自 u8 与 10 个其他账号（P0-1 可枚举面）

SELECT version, status, ... FROM guide_version;              -- 3 版：v1.3 ACTIVE / v1.2 AVAILABLE / 1 版 ARCHIVED
SELECT COUNT(*) FROM login_session;                          -- 388 行 / 8 个账号（无会话上限）
SELECT COUNT(*) FROM account_application WHERE status='PENDING';  -- 4 条待审批
```

未执行任何写操作；未启动服务做动态验证（P0-1/P0-2 的调用链为逐行静态确认，接口可达性依据 controller 映射与前端调用点）。

## 附录 B：测试覆盖缺口（与本报告结论直接相关）

| 缺口 | 现状 | 建议 |
|---|---|---|
| 文书列表数据范围 | `DocumentAppServiceTest` 未覆盖"列出他人文书" | 增加"manager A 看不到 manager B 文书"的断言 |
| 建任务时的文书归属 | `TaskAppServiceTest` 无此用例 | 增加"引用未授权 documentId 必须失败" |
| 重复案号响应 | 无 | 断言重复时不含 `title/reasonText/caseInfo` |
| 文件 `fileId` 复用 | `FileAccessPolicyTest` 只测下载，不测挂载 | 增加"引用他人 fileId 必须失败" |
| 指南删除引用完整性 | `AdminAppServiceTest` 仅 mock `countReferences` | 增加 `guide_reference/guide_reading` 命中即拒绝 |
| 草稿/发布后改文书 | 无 | 断言轮次随文书变化同步 |
| 明文口令 | `AuthAppServiceTest` 用明文假库（`FakeAccountRepository`）反证了兼容分支 | 增加"非 PBKDF2 存储必须登录失败" |
| 并发审批 | 无 | 并发两次 `reviewApplication`，断言仅建一个号 |
