# 任务细粒度状态、可见性、导航与交互问题修复设计（2026-12-16）

## 0. 背景与目标

本轮一次性解决以下问题，并统一各角色、各页面的任务状态与可见性口径：

1. 仲裁员“打回/退回修改”只应发生在裁定前，补后端接口与裁定页入口。
2. 查看指南弹窗太小、指南表格严重挤压；放大弹窗并改善长文档/宽表格阅读。
3. 裁定页左侧原文面板宽度/高度偏小；拉宽并贴到视口底部留少量边距。
4. 裁定表操作列文案混乱、已裁定/未裁定区分不明显；重做操作列为“未裁定只有一个裁定按钮；已裁定黑字已裁定+红字修改裁定+信息”。
5. 导航栏各角色功能重复、按钮/开关多余；统一导航信息架构并加“我的通知”。
6. 已撤回任务仲裁员仍可见甚至可操作；统一隐藏与后端拒绝。
7. 任务状态粒度过粗导致“最终确认/图示审查/待裁定/我的任务”各处列表不一致、“全部任务”看不出准确状态。
8. 通知跳转目标角色不可达/不在导航；通知文案和任务进度页状态/“下一步”/“我的提交情况”混乱。

原则：
- 后端是任务状态与可见性的唯一事实来源：持久化 `TaskStatus` 保持不变以兼容历史数据，新增后端派生细粒度 `TaskPhase` 与布尔标志，统一输出到任务列表、详情、进度接口。
- 前端所有页面消费同一套 phase/flags 与统一 presenter，不再各自按粗状态猜。
- 不破坏已有：裁定提交/冻结/撤回、专家回复简化、群聊/原文引用/疑难问题、多标注员嵌套框等。

---

## 1. 后端细粒度任务状态（TaskPhase）契约

### 1.1 枚举

新增 `backend/legal-common/src/main/java/com/seii/legal/common/enums/TaskPhase.java`：

```java
public enum TaskPhase {
    DRAFT("草稿"),
    CUTTING_ANNOTATING("切分标注中"),
    CUTTING_ARBITRATING("切分待裁定"),
    STRUCTURED_ANNOTATING("结构化标注中"),
    STRUCTURED_ARBITRATING("结构化待裁定"),
    DIAGRAM_REVIEW_PENDING("待图示审查"),
    FINAL_CONFIRM_PENDING("待最终确认"),
    CONFIRMED("已确认"),
    WITHDRAWN("已撤回");
    private final String label;
    ...
}
```

### 1.2 统一派生器

新增 `backend/legal-function/src/main/java/com/seii/legal/function/support/TaskStateResolver.java`（Spring `@Component`），依赖 `TaskRepository`, `AnnotationRepository`, `AdjudicationRepository`, `RoundPolicy`。

输出 `TaskStateSnapshot` 记录（或等价类），字段：

- `TaskPhase phase`
- `String phaseLabel`（动态标签规则见下）
- `boolean reopened`
- `boolean returned`
- `boolean annotatorsSubmitted`
- `boolean roundSubmitted`
- `boolean pendingArbitration`
- `boolean pendingDiagramReview`
- `boolean pendingFinalConfirm`

规则：

1. `DRAFT -> DRAFT`；`WITHDRAWN -> WITHDRAWN`；`CONFIRMED -> CONFIRMED`。
2. 取 `roundPolicy.currentRounds(taskRepository, task)`，当前轮为第一个（单文书）。判断当前轮 type（`CUTTING` / `STRUCTURED`；若 rounds 为空，`PUBLISHED` 且 `workflow.cuttingRequired==false` 视为 STRUCTURED，其余按 `workflow.cuttingRequired` 推导）。
3. `annotatorsSubmitted`：当前轮必须存在且未关闭；task 的全部非空去重 `annotatorIds` 都在该轮有 active submission（`RoundPolicy.active`）。不满足即 false。
4. `returned`：当前轮不存在 active 提交，但存在最新状态为 `RETURNED` 的提交（即本轮有被退回待重交的提交）。
5. `roundSubmitted`：当前轮存在且未关闭且 `taskRepository.isRoundSubmitted(roundId)`；否则 false。（当前轮已关闭的确认任务由 CONFIRMED 短路。）
6. phase 判定：
   - 当前轮 type=CUTTING：
     - `annotatorsSubmitted && !roundSubmitted` -> `CUTTING_ARBITRATING`
     - 否则 -> `CUTTING_ANNOTATING`
   - 当前轮 type=STRUCTURED：
     - `annotatorsSubmitted && !roundSubmitted` -> `STRUCTURED_ARBITRATING`
     - `roundSubmitted && annotatorsSubmitted`：
       - 若 `workflow.diagramReviewRequired()`：取该任务/文书 `findDiagramReviews`，只看 `roundId` 等于当前轮或 roundId 为 null 的兼容记录，取最新一条；`passed`（结果“通过”）-> `FINAL_CONFIRM_PENDING`，否则 -> `DIAGRAM_REVIEW_PENDING`
       - 若不需要图示审查 -> `FINAL_CONFIRM_PENDING`
     - 否则（含 structured 轮被退回后 roundSubmitted 仍为 true 但 annotatorsSubmitted=false 的情况）-> `STRUCTURED_ANNOTATING`
   - rounds 为空时按 status/workflow 兜底，不得抛异常。
   - `reopened = task.status() == REOPENED`
   - 动态 `phaseLabel`：
     - `CUTTING_ANNOTATING` 且 `returned` -> `切分已退回待重交`
     - `STRUCTURED_ANNOTATING` 且 `returned` -> `标注已退回待重交`
     - 其他 annotating/arbitrating 且 `reopened` -> 基础 label + `（重开）`
     - 其余用 `phase.label()`
   - flags：
     - `pendingArbitration = phase == CUTTING_ARBITRATING || phase == STRUCTURED_ARBITRATING`
     - `pendingDiagramReview = phase == DIAGRAM_REVIEW_PENDING`
     - `pendingFinalConfirm = phase == FINAL_CONFIRM_PENDING`

### 1.3 DTO 字段扩展

在以下 DTO **末尾追加**以下字段（保持原字段名不变；为旧调用保留兼容构造器/或更新全部调用点）：

- `TaskListItem`
- `TaskDetailView`
- `TaskProgressView`

追加字段：

```java
String phase,                 // TaskPhase.name()
String phaseLabel,            // 动态中文标签
boolean reopened,
boolean returned,
boolean annotatorsSubmitted,
boolean roundSubmitted,
boolean pendingArbitration,
boolean pendingDiagramReview,
boolean pendingFinalConfirm
```

此外：
- `TaskListItem` 追加 `String myReturnReason`（无则 null）。
- `TaskProgressView` 的 `AnnotatorProgress` 追加 `String returnReason`（无则 null）；`mySubmissionStatus` 取值新增 `RETURNED`：如果当前轮该标注员没有 active 提交且存在最近 RETURNED 提交，则 `mySubmissionStatus = "RETURNED"` 并填 `myReturnReason`；否则沿用 SUBMITTED/NOT_SUBMITTED。
- `TaskAppService` 中 `toListItem`、`detail`、`progress` 全部改用 `TaskStateResolver.resolve(task)` 输出 phase/flags；不再各自重复推导 `mySubmission` 返回状态：`mySubmission` 返回状态需能区分 `RETURNED`。
- `TaskAppService` 构造函数注入 `TaskStateResolver`（更新 `TaskAppServiceTest` 等构造点）。
- 现有 `TaskProgressView` 16 参旧构造器保留并默认返回 false/null phase，避免大量旧测试构造失败。

### 1.4 可见性矩阵与撤回任务保护

- 持久化查询（`JdbcTaskRepository`）：
  - `findByArbiter`（两个重载）：`WHERE arbiter_id=? AND status NOT IN ('DRAFT','WITHDRAWN')`
  - `findByAnnotator`（两个重载）：`WHERE ... AND status NOT IN ('DRAFT','WITHDRAWN')`
  - `findByManager` / `findAll` 不变（管理者/管理员可见已撤回做管理，含全部状态）。
- 后端裁定写操作统一拒绝 WITHDRAWN：
  - `AdjudicationAppService.arbiterTask(...)` 若 `task.status() == WITHDRAWN` 返回错误 `任务已撤回，不能继续裁定`。这会覆盖 decide/submitRound/withdrawRound/askExpert/reviewDiagram/unifiedCut/finalConfirm* 等。
  - `replyExpert` 中 task 存在且 WITHDRAWN -> 返回 `任务已撤回，不能回复专家问题`。
  - 读接口中 DecideView 使用的 `intervalConflicts` 等如因 arbiterTask 拒绝即可。
- 前端兜底：对于 ARBITER/ANNOTATOR 列表过滤 WITHDRAWN（即使旧 mock/旧后端返回）；深链打开已撤回任务显示只读/错误提示，不显示可操作按钮（TaskProgress 已撤回只显示只读提示）。

### 1.5 退回修改（裁定前打回）后端

按需求 `FR-SUBMIT-04/05`、`UC-14 6b`、`UC-20 5d/5e`：退回只在裁定前；退回后标注员重交替换旧提交并保留审计记录；裁定后锁定，只能任务管理者重开或新建任务。

新增 DTO `backend/legal-function/src/main/java/com/seii/legal/function/dto/adjudication/RoundReturnCommand.java`：

```java
public record RoundReturnCommand(
    String taskId,
    String documentId,
    RoundType round,
    List<String> annotatorIds,
    String reason
) {}
```

新增接口：
- Controller: `POST /app/adjudication/round-return`，body `RoundReturnCommand`，调用 `AdjudicationAppService.returnRoundSubmissions`。
- 前端 API：`adjudicationApi.roundReturn(payload)`。

服务行为 `AdjudicationAppService.returnRoundSubmissions(String credential, RoundReturnCommand command)`：

1. 仲裁员认证 + `arbiterTask(taskId, accountId)`；task 为 WITHDRAWN/CONFIRMED 拒绝：
   - WITHDRAWN：`任务已撤回，不能退回提交`
   - CONFIRMED：`任务已确认，只读状态不能退回提交`
2. 参数校验：documentId、round、annotatorIds 非空；reason 去空格非空（提示 `请选择要退回的标注员` / `退回原因不能为空` / `缺少退回参数`）。
3. 取当前轮：`currentRound(task, documentId, round)`；若 round 为 null 或 `closedAt != null` -> `当前轮次不存在或已关闭，不能退回`。
4. 若 `roundFrozen(task, round)` 或 `taskRepository.isRoundSubmitted(roundId)` -> `本轮裁定已提交，请先撤回本轮提交后再退回`。
5. 若 round.type==CUTTING 且该轮已有 cut version（`findCutVersionByRound(roundId, null)` 存在且属于统一切分场景）-> 拒绝 `本轮已生成统一切分，不能直接退回，请由任务管理者重开本轮`。（避免半统一切分状态；structured 轮继承的 cut 不拦。）
6. 对每个 annotatorId（去重，必须属于 task.annotatorIds）：
   - 取该轮该标注员最新 active（SUBMITTED 或 LOCKED）提交；找不到则整体失败 `所选标注员本轮没有可退回的提交`。
   - 先做完全部校验，再调用 `annotationRepository.updateSubmissionStatus(submissionId, RETURNED, reason, "仲裁员退回修改")`。
7. 清空本轮旧裁定与权威图示：`adjudicationRepository.deleteDecisionsByRound(round.roundId())`（新接口 + Jdbc 实现 `DELETE FROM adjudication_decision WHERE round_id=?`），`annotationRepository.invalidateAuthoritativeDiagrams(round.roundId())`。
8. 任务状态若为 `CUTTING_PENDING` 或 `STRUCTURED_PENDING`：`taskRepository.updateStatus(taskId, TaskStatus.REOPENED, accountId, now)`。若已是 REOPENED 保持。
9. 通知被退回标注员（`DomainNotificationEvent`, type `TASK_RETURNED`, subject `提交被退回修改`）：
   `任务《X》的{切分轮/标注轮}提交被退回修改，请修改后重新提交。原因：{reason}。定位：/annotate?taskId={taskId}&documentId={documentId}`
10. 返回 `AppResult.ok(null, List.of("查看标注进度"))`。

同时加强裁定前置校验：
- 新增 helper `allAnnotatorsSubmitted(AnnotationTask task, TaskRound round)`（task.annotatorIds 全部非空去重均有 active submission；否则 false）。
- `decide`、`submitRound`、`askExpert` 在取到当前轮后若 `!allAnnotatorsSubmitted` -> 拒绝：
  - decide/askExpert：`本轮尚有标注员未提交或提交已被退回，暂不能裁定`
  - submitRound：`本轮尚有标注员未提交或提交已被退回，暂不能提交`
- 注意保持 `roundFrozen` 检查顺序合理：已冻结轮次仍返回“本轮裁定已提交，当前不可修改”等原提示优先。
- `submitRound` 对切分历史修复等现有行为保留。

### 1.6 通知与文案（后端）

- `TaskAppService.notifyPublished`：文案 `任务《X》已发布，请查看当前轮次任务。定位：/task/progress?taskId=...&documentId=...`
- `notifyReopened`：`任务《X》已重开本轮，请修改后重新提交。{reason} 定位：/task/progress?taskId=...&documentId=...`
- `AdjudicationAppService` 中通知统一带 `taskId` 与 `documentId` 查询参数：
  - `DIAGRAM_RETURNED` 定位 `/annotate?taskId=...&documentId=...`
  - `TASK_CONFIRMED` 定位 `/task/progress?taskId=...&documentId=...`
  - `EXPERT_REPLY` 定位 `/arbiter/decide?taskId=...&documentId=...&round=...`（已有，补 documentId）
- 更新/补充测试涉及的通知断言（保留核心关键字）。

### 1.7 后端测试

- 更新因构造函数/DTO 变化受影响的测试。
- 新增单测：
  - TaskPhase 派生：direct structured 发布后为 STRUCTURED_ANNOTATING；结构化全部提交未提交裁定为 STRUCTURED_ARBITRATING；提交裁定后无图示审查为 DIAGRAM_REVIEW_PENDING；审查通过为 FINAL_CONFIRM_PENDING；退回后 returned=true 且 phase=STRUCTURED_ANNOTATING。
  - `returnRoundSubmissions` 成功：提交变 RETURNED、记录退回原因、清空裁定、任务 REOPENED、通知发出；已提交冻结轮次拒绝；CONFIRMED/WITHDRAWN 拒绝；理由必填；未提交标注员拒绝。
  - WITHDRAWN：arbiterTask 保护/列表查询排除（如可测）。
  - `decide`/`submitRound` 在存在退回未重交时拒绝。

---

## 2. 前端契约与公共状态展示（子智能体 B2）

### 2.1 `utils/dict.js`

新增：

```js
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
```

保留旧 `TASK_STATUS/TASK_STATUS_TAG` 兼容 mock/旧数据。

### 2.2 `utils/taskPresentation.js`

- `presentTask(task, options)`：
  - 读取后端 `phase/phaseLabel/reopened/returned/annotatorsSubmitted/roundSubmitted/pendingArbitration/pendingDiagramReview/pendingFinalConfirm`。
  - 无 phase 的旧数据/Mock 使用回退推导：DRAFT/WITHDRAWN/CONFIRMED 直接；PUBLISHED + cuttingRequired -> CUTTING_ANNOTATING，否则 STRUCTURED_ANNOTATING；CUTTING_PENDING -> pendingArbitration ? CUTTING_ARBITRATING : CUTTING_ANNOTATING；CUTTING_CONFIRMED/STRUCTURED_PENDING 按 roundType 与 plan/roundSubmitted 推导；保证现有 taskPresentation.test.js 的 `CUTTING_PENDING` 仲裁员 entry=/arbiter/decide 等测试仍通过。
  - 返回字段新增：`phase`, `phaseLabel`, `statusLabel` 优先取 phaseLabel，`statusTag` 按 phase tag，`reopened`, `returned`, `annotatorsSubmitted`, `roundSubmitted`, `pendingArbitration`, `pendingDiagramReview`, `pendingFinalConfirm`。
  - `stageLabel` 可按 phase 给阶段名（切分阶段/标注阶段/图示审查/最终确认/已确认/已撤回等）。
  - `entryOf` 与 `nextStepOf` 按 phase：
    - ANNOTATOR：
      - 处于 CUTTING_ANNOTATING/STRUCTURED_ANNOTATING（含 returned/reopened）且本人未提交/已退回：`进入标注/继续标注/重新提交` -> `/annotate`；本人已提交：`查看已提交` -> `/annotate`；
      - DIAGRAM_REVIEW_PENDING/FINAL_CONFIRM_PENDING：`查看提交` -> `/annotate`（只读）；
      - CONFIRMED：`查看最终版本` -> `/annotate`；
      - 仲裁阶段（他人处理中）：`查看进度` -> `/task/progress` 或 `/annotate`。
    - ARBITER：
      - CUTTING_ARBITRATING/STRUCTURED_ARBITRATING -> `去裁定` `/arbiter/decide`
      - DIAGRAM_REVIEW_PENDING -> `去审查` `/arbiter/review`
      - FINAL_CONFIRM_PENDING -> `去确认` `/arbiter/final`
      - annotating -> `查看进度` `/task/progress`
      - CONFIRMED -> `查看最终版本` `/arbiter/final`
    - TASK_MANAGER：DRAFT->发布；CONFIRMED->导出/查看；其余->查看进度。
  - `presentProgress` 传递 phase/flags 与 `workflow`（如需）。保留旧字段。
  - `mySubmissionStatus` 支持 `RETURNED`（显示“已退回”，tag danger）与 `myReturnReason`。
- `utils/tasks.js`：`fetchAllMyTasks` 可按 identity 可选过滤？保持函数签名；在 presenter/各页面过滤 WITHDRAWN（arbiter/annotator）。可新增 helper `isHiddenForRole(task, identity)`（ARBITER/ANNOTATOR 隐藏 WITHDRAWN）。

### 2.3 导航信息架构（`utils/nav.js` + `layouts/AppLayout.vue`）

统一第一项为“工作台”(`/`)，所有角色增加“我的通知”(`/notifications`)；公共资源统一为“资料阅读 / 疑难问题文档 / AI对话记录”，`AI供应商`仅 ADMIN 导航显示（路由保持）。各角色导航：

- ADMIN: 工作台 `/`；账号申请 `/admin/apply`；新单位申请 `/admin/unit-applications`；单位管理 `/admin/units`；账号列表 `/admin/accounts`；标注指南 `/admin/guide`；总体情况 `/admin/overview`；我的通知；公共资源 + AI供应商。
- UNIT_ADMIN: 工作台；账号审批 `/unit-admin/applications`；单位成员 `/unit-admin/members`；我的通知；公共资源（无 AI供应商）。
- TEACHING_ADMIN: 工作台；账号审批 `/teaching-admin/apply`；导入班级名单 `/teaching-admin/import`；班级管理 `/teaching-admin/classes`；账号管理 `/teaching-admin/accounts`；我的通知；公共资源。
- TASK_MANAGER: 工作台；**全部任务** `/task/list`；文书列表 `/task/documents`；导出 `/export`；我的通知；公共资源。去掉独立“任务进度”导航（路由保留，由任务/通知/工作台带 taskId 进入）。
- ANNOTATOR: 工作台；**标注任务** `/annotate`；我的通知；公共资源。（去掉重复的“我的任务/标注工作台”双入口叫法）
- ARBITER: 工作台；**裁定任务** `/arbiter/decide`；**图示审查** `/arbiter/review`；**最终确认** `/arbiter/final`；我的通知；公共资源。
- EXPERT: 工作台；专家问题 `/expert/questions`；我的通知；公共资源。
- TEACHER: 工作台；上传文书；知识点；学习材料；练习任务；班级学习情况；针对性练习；教师反馈；我的通知；公共资源。
- STUDENT: 工作台；学习材料；练习任务；作答记录；学习情况；我的通知；公共资源。

`AppLayout.vue`：ICONS 补全新增标题（工作台、我的通知、全部任务、标注任务、裁定任务、专家问题等），保持折叠 tooltip/active 正常；顶部右上角通知铃铛保留。
`router/index.js` 可更新 `/task/list` meta title 为“全部任务”、`/arbiter/decide` 为“裁定任务”（可选，与导航一致）。`modulePrefixes` 保持权限不扩大。

### 2.4 去掉无意义滑钮

- `DecideView.vue`、`AnnotateView.vue`、`ReviewView.vue` 中的历史列表 `el-switch` 全部替换为普通文字/链接按钮，例如：
  `展开未结项/历史任务（n）` / `收起历史任务`（`el-button text` 或 `<button class="history-toggle-btn">`），不再使用开关样式。
- 表单配置类开关（`需要仲裁`、`保存为草稿`、`允许重做`、`AI点评`、`启用`、指南箭头等）属于明确布尔设置，保留。

### 2.5 通知工具、通知页面与铃铛

`utils/notification.js`：
- `NOTIFICATION_TYPES` 补全：`TASK_REOPENED: 任务重开`、`DIAGRAM_RETURNED: 图示退回`、`TASK_RETURNED: 退回修改`、`SUBMISSION_RETURNED: 提交退回`、`TASK_CONFIRMED: 最终确认` 等。
- 新增 role-aware `resolveNotificationTarget(item, identity)`：
  - 从内容 `定位：(\/[^\s]+)` 提取 path + query（taskId/documentId/round 等），但**不直接跳原始链接**，按身份和类型重定向到当前角色可访问且导航可达的页面：
    - 任务类通知（TASK_PUBLISHED / TASK_REOPENED / TASK_RETURNED / SUBMISSION_RETURNED / DIAGRAM_RETURNED）：
      - ANNOTATOR：有 taskId+documentId -> `/annotate?taskId=...&documentId=...`；缺 documentId -> `/annotate`（或仅 taskId 时 `/annotate?taskId=...`，需确保 AnnotateView 可解析或退回 `/annotate` 列表）；
      - ARBITER：有 taskId+documentId -> `/arbiter/decide?taskId=...&documentId=...`（若类型 DIAGRAM_RETURNED 不需要 arbiter 操作则 `/arbiter/review`？通常退回通知给标注员）；无完整参数 -> `/arbiter/decide`；
      - TASK_MANAGER：`/task/list?taskId=...`（TaskListView 支持 query taskId 自动打开详情）或 `/task/list`；
      - 其他身份：按模块前缀允许时回退到安全入口。
    - EXPERT_REPLY：ARBITER -> `/arbiter/decide?...`（提取 taskId/docId/round）；其他身份 -> `/notifications` 或首页。
    - TASK_CONFIRMED：ARBITER -> `/arbiter/final?taskId&documentId`；ANNOTATOR -> `/annotate?taskId&documentId`；TASK_MANAGER -> `/task/list?taskId=...`。
    - TEACHER_FEEDBACK -> 学生 `/student/records`，教师 `/teacher/feedback`；
    - AUTO_COMPARE_FAILED -> `/teacher/feedback`；
    - 审批类：ADMIN -> `/admin/apply`；UNIT_ADMIN -> `/unit-admin/applications`；TEACHING_ADMIN -> `/teaching-admin/apply`。
    - 通用兜底：仅当解析出的原始 path 在 `modulePrefixes(identity)` 内才允许，否则返回 `/notifications`（label 查看通知），避免跳到无权/导航不可达页面。
  - 返回 `{ path, query?, label }`（query 可放 path 内或独立对象；Ensure callers push `{path, query}`）。
- `NotificationBell.vue`：点击通知先标已读，再使用 resolver 跳转（支持 query）；保留“查看全部”链接 `/notifications`。
- `views/notification/NotificationsView.vue`：去掉 raw link 优先跳转；点击通知正文/按钮统一走 resolver（先标已读后跳转）；按钮文案用 resolver.label，不再只有“去处理”；保留未读筛选/全部已读/分页。
- 后端通知文案不再出现莫名其妙的“下一步”；页面 `TaskProgressView` 不再使用“下一步”字样（见下）。

### 2.6 TaskProgressView.vue（任务进度）

- 使用后端 `phase/phaseLabel` 与 flags 驱动展示：
  - 标题状态使用 `stats.phaseLabel || phase fallback`（修复 DIRECT_STRUCTURED 任务顶部显示“切分已确认”的错误）；已撤回只读提示保留。
  - `canArbitrate`：仅当 `stats.pendingArbitration === true`（或旧数据回退 ARBITER+PENDING 状态且非 WITHDRAWN）；WITHDRAWN 绝不显示。
  - 新增 `canReview`：ARBITER && `stats.pendingDiagramReview === true` -> 按钮“去图示审查”跳 `/arbiter/review?taskId&documentId`。
  - 新增 `canFinalConfirm`：ARBITER && `stats.pendingFinalConfirm === true` -> 按钮“去最终确认”跳 `/arbiter/final?taskId&documentId`。
  - `nextStepOf` 传入 `taskDetail.workflow`、当前轮次、phase/flags；不要用 `progress.workflow`（不存在）。
  - 将“下一步：...”提示改为“当前待办：...”或“当前阶段：{phaseLabel} · {nextStep.text}”，文案清晰；DIRECT_STRUCTURED 发布后应显示结构化标注待办（不再说切分已统一）。
  - “我的提交情况”表格：
    - 仅标注员显示自己；状态支持 `已提交 / 未提交 / 已退回`，已退回用 warning/danger tag，并展示退回原因（progress 的 AnnotatorProgress.returnReason 或提示）。
    - 标注员已提交且等待审理时仍可显示自己的提交状态，不误显示为未提交；确保 `mySubmissionStatus` 与后端一致。
  - 未结项/已撤回/已确认等状态下的按钮显隐与只读一致。

### 2.7 TaskListView.vue（全部任务）

- 页面标题/导航统一“全部任务”。
- 状态筛选改为 phase：`statusFilter` 使用 `TASK_PHASE`（兼容旧状态？只列当前 phase 集合即可），过滤条件 `row.phase === statusFilter`；下拉展示 phase 中文。
- 状态列使用 `row.phaseLabel` + phase tag（例如：切分标注中/切分待裁定/结构化标注中/结构化待裁定/待图示审查/待最终确认/已确认/已撤回/草稿）；子行展示当前轮次；确保每个任务状态都能看出。
- 操作菜单：保持发布/撤回/重开/导出/删除等；WITHDRAWN 行可见（管理者），显示已撤回标签与重新发布/查看撤回原因/删除(无提交时)等。
- 支持 `route.query.taskId`：加载完成后自动打开对应任务详情弹窗（便于通知跳转 `/task/list?taskId=...`），无匹配则忽略；路由 query 变化时响应。
- 工作流标签等保留。

### 2.8 Workbenches

- `AnnotatorWorkbench.vue`：
  - todoRows：phase 为 annotating（含 returned/reopened）且（mySubmissionStatus 非 SUBMITTED 或 returned）的本人任务；显示 phaseLabel/“已退回”状态；点击进入 `/annotate?taskId&documentId`。
  - submittedRows：mySubmissionStatus=SUBMITTED 且 phase 为 arbitrating/diagram/final；已确认/已退回分类正确。
  - stats 文案与 phase 对应，使用 phaseLabel。
- `ArbiterWorkbench.vue`：
  - pendingArbitrationRows：`row.pendingArbitration === true`（phase CUTTING_ARBITRATING/STRUCTURED_ARBITRATING）；
  - pendingDiagramReviewRows：`row.pendingDiagramReview === true`；
  - pendingFinalRows：`row.pendingFinalConfirm === true`；
  - waitingRows（未结项）：其余 annotating 阶段（CUTTING_ANNOTATING/STRUCTURED_ANNOTATING）+ PUBLISHED/CUTTING_CONFIRMED 等非终态且不在上述三类；
  - stats：待裁定、待图示审查、待最终确认、未结项、已确认（可合并待图示审查/待最终确认到待我处理；不要重复统计）；待我处理待办列表包含裁定/审查/确认三类入口分别跳对应页面；已撤回不再计入（后端已过滤，前端兜底过滤 WITHDRAWN）。
  - 冲突数加载仅对 pendingArbitrationRows，使用其 currentRoundType。
- 其他 Workbench 可保持，但依赖 presenter phaseLabel 后自动更准确；检查 `TaskManagerWorkbench` 不把已撤回/已确认算错。

---

## 3. 前端仲裁/标注/指南 UI（子智能体 B1）

### 3.1 查看指南弹窗放大与长文档排版

- `GuideReferenceDialog.vue`：
  - 弹窗宽 `min(1360px, 96vw)`，`top="4vh"`，class `guide-dialog`，`append-to-body` 可选；高度约 `92vh`；标题栏紧凑；body flex column；tabs 占满剩余高度。
  - 完整指南 tab：外层滚动容器占满可用高度（约 `calc(92vh - 210px)`，最小 520px），不再 `max-height:420px`。
  - 其他要素/关系/图示规则 tab 表格使用该高度（`max-height` 尽量 `calc(92vh - 280px)` 或 CSS 撑满，避免 320px 小框）；表格列宽舒适、说明列宽足。
  - 提示语照旧或优化；底部关闭按钮。
- `GuideDocumentPreview.vue`：
  - 新增 prop `fill`（Boolean，默认 false）或 `mode="dialog"`：在 GuideReferenceDialog 中传入 `fill`，组件及 `.guide-doc-content` 填满父容器高度并自身滚动（`flex:1; min-height:0; max-height:none`）；默认模式保持原样供资料阅读页使用。
  - 指南表格排版修复：`.guide-doc-content :deep(table) { width: 100%; min-width: 1000px; table-layout: auto; border-collapse: collapse; }`（在窄容器可横向滚动，不再把“GM-I/法律解释”等挤成竖排）；`th, td` 设置合理 `min-width`（如 72–90px）与 `word-break: normal; overflow-wrap: break-word;`；`.guide-doc-content` 保持 `overflow:auto`；标题/段落字号舒适。
- `AnnotateView.vue` 顶部“指南 vX（已确认）”按钮当前打开的是自己内联的 820px 小弹窗（截图1）：改为复用 `GuideReferenceDialog`（扩展其支持 `confirmable`/`confirmed` 与 `@confirm` 事件，保留“我已阅读并理解 + 确认理解”调用 `annotationApi.confirmGuide` 的逻辑），或至少把内联弹窗与 GuideReferenceDialog 完全同样放大并接入 fill 预览。优先复用同一组件，避免两套 UI。

### 3.2 原文面板（SourceDocumentPanel）尺寸

- `SourceDocumentPanel.vue`：
  - `--source-expanded` 从 `clamp(290px, 28vw, 430px)` 调整为 `clamp(360px, 34vw, 560px)`；
  - `.paper-sheet` padding 适度缩小左右内边距（如 `26px clamp(18px, 3vw, 34px) 22px`），让正文更宽、减少频繁换行；
  - 保证内部 `.pdf-scroll` 填满高度并滚动。
- `DecideView.vue`：
  - `.decide-layout :deep(.source-shell)`：贴顶到底部留小边距：`position: sticky; top: 8px; height: calc(100vh - 104px); min-height: 520px;`（考虑 AppLayout header 64 + main 上 padding 26 + 底部约 14px 边距；实测校准至底边约 12–16px；`@media max-width:1100px` 仍退化为纵向 auto 高度）。
  - 确保视口 1440×900 下原文面板底部离视口底部仅约 12–16px，并随滚动保持可见；页面布局右侧内容正常滚动。
- `FinalView.vue` 同样将原文面板放大：`height: calc(100vh - 112px); top: 8px;`（宽屏布局；原 `calc(100vh - 230px)` 过小）。
- `ExpertQuestionsView.vue` 弹窗中 `SourceDocumentPanel embedded` 高度可按弹窗主体自适应（已有覆盖保持可用；若太小可调整到 `min(72vh, 760px)`，具体实测）。
- 确保非全屏/窄屏不横向溢出。

### 3.3 裁定表操作列重做（`IntervalDiffTable.vue`）

当前列为“裁定结果 / 操作”。替换渲染规则：

- **未裁定行**：
  - 只显示一个按钮：`裁定`（primary small；`readonly` 时只显示“未裁定”或不可操作文本/隐藏按钮？设计：非只读且 showAction 显示唯一“裁定”按钮；只读显示“未裁定”；若 `expertWaiting(row)` 则按钮 disabled 且 `title="等待专家回复"`，不额外显示“提交专家/等待专家”等文案选项；`showExpert` 的表格内链接移除，提交专家仍通过裁定弹窗里的“处理方式”单选完成）。
  - 不显示“采用”“修改裁定”“提交专家”等其它文案。
- **已裁定行**：
  - 第一行：左侧黑色粗体文字 `已裁定`；右侧红色链接按钮 `修改裁定`（仅 `!readonly && showAction` 时可点；触发 onDecide）。红色使用明确 danger 色（如 `#d03050` / var(--danger)）。
  - 下面依次给出信息（带清晰标签，去掉含糊的“采用 X”）：
    - `裁定结果：{{ row.selectedValue || '—' }}`（可保留小 tag 但标签明确）
    - `裁定方式：{{ row.method }}`（如有）
    - `裁定人：{{ row.decidedByName }}`
    - `裁定时间：{{ fmtDateTime(row.decidedAt) }}`
    - `理由：{{ row.reason }}`（如有）
  - 不再显示“采用 ...”。不需要在操作列显示 expert 状态 chip？可保留轻量 expert 状态提示（如“专家已回复”）放在信息上方/下方不干扰主文案；但未裁定单元格必须只有“裁定”按钮（可用 tooltip 解释等待专家）。
- **行视觉区分**：
  - `rowClassName` 增加 `row-undecided` / `row-decided`（同时保留 active-row）。
  - `.row-undecided td.el-table__cell` 使用淡暖色背景（如 `#fffaf0`）或操作列左侧橙色提示；`.row-decided` 正常/淡绿；确保一眼区分未裁定 vs 已裁定，同时不破坏选中高亮 active-row。
  - 操作列 min-width 适当加宽（如 180-200px）容纳信息；小屏保持内部滚动。
- `DecideView.vue`、`IntervalDiffTable` 相关调用不变；确保 `修改裁定` 仍触发 `@decide` 且 `@click.stop`。

### 3.4 DecideView.vue

- 接入后端 phase/flags（`taskApi.detail` 返回）：
  - `phase = taskInfo.phase`；`pendingArbitration = taskInfo.pendingArbitration === true`；`phaseLabel = taskInfo.phaseLabel`；`returned`、`annotatorsSubmitted`、`roundSubmitted`。
  - 深链加载后：
    - phase WITHDRAWN：显示只读/错误提示“任务已撤回，不能继续裁定”（后端也可能直接报错）；
    - CONFIRMED：保留只读展示；
    - phase 非 CUTTING_ARBITRATING/STRUCTURED_ARBITRATING（例如 annotating/returned、DIAGRAM_REVIEW_PENDING、FINAL_CONFIRM_PENDING）：在裁定主区域显示等待/状态提示，例如“当前阶段：{phaseLabel}。{annotatorsSubmitted ? '本轮裁定已提交，请等待后续处理' : '需等待当前轮所有标注员提交（或重新提交被退回的标注）后再裁定'}”，不显示裁定/提交按钮；原文面板仍可查看（如需）。确保“待裁定任务”口径与列表一致。
    - CUTTING_ARBITRATING/STRUCTURED_ARBITRATING：正常裁定流程。
  - 轮次切换/只读逻辑保留；`availableRounds` 等保留；对结构化已提交冻结轮次：提示和按钮按 phase：`DIAGRAM_REVIEW_PENDING` 显示“去图示审查”+“撤回本轮提交”，`FINAL_CONFIRM_PENDING` 显示“进入最终结果确认”+“撤回本轮提交”；撤回后刷新。
  - picker：
    - 待裁定任务只接受 `pendingArbitration === true`（后端 flags），不再只按粗 status；
    - 其他任务折叠按钮（用文字按钮，不用 el-switch）包含未结项/待图示审查/待最终确认/已确认，行操作按 phase：DIAGRAM_REVIEW_PENDING -> “去图示审查” `/arbiter/review`；FINAL_CONFIRM_PENDING/CONFIRMED -> “去最终确认” `/arbiter/final`；其他 -> “查看进度” `/task/progress`；显示 phaseLabel 标签。
    - 文案保持“只列当前轮所有标注员均已提交、且尚未提交裁定的任务；未结项与历史任务在下方查看”。
    - 防御性过滤 WITHDRAWN/DRAFT。
  - 裁定页“退回修改”：
    - 在裁定表格底部提交栏旁（或卡片 header）增加“退回修改”按钮：仅当 `stageReady && !readOnly && !roundFrozen && taskInfo.pendingArbitration` 且后端 phase 属于 ARBITRATING 时显示；若 `roundFrozen` 不显示（可提示先撤回提交）。
    - 弹窗（inline `el-dialog`）：说明“退回只在裁定前；退回后标注员修改重交，本轮已保存的裁定将被清空”；列出当前轮已提交标注员（来自 `data.annotators`；名字/ID）+ 复选框（默认全选或允许勾选）；退回原因必填 textarea；确认调用 `adjudicationApi.roundReturn({ taskId, documentId, round, annotatorIds, reason })`；成功后关闭、提示“已退回标注员修改，等待重新提交”、刷新任务与冲突（页面进入等待状态）；错误由拦截器提示。
    - 后端拒绝条件由服务保证；前端按钮在 phase/roundFrozen 变化后即时隐藏。
  - 指南弹窗使用放大的 `GuideReferenceDialog`（组件共享自动生效）。
  - 历史切换 el-switch 替换为文字按钮。
  - 裁定弹窗：文案可保留；确保“提交领域专家”选项仍可用；未裁定行表格不再有提交专家链接。Dialog 标题未裁定用“裁定区间差异”，已裁定“修改裁定”。
  - SourceDocumentPanel 尺寸按 3.2 调整。
  - AI/聊天/疑难问题/引用功能保持。

### 3.5 FinalView.vue

- picker 任务筛选改为基于 phase/flags，不再用粗状态集合：
  - “待最终确认”列表：`pendingFinalConfirm === true`（或 phase === FINAL_CONFIRM_PENDING）；可按任务/文书显示；
  - “已确认（历史）”列表：phase === CONFIRMED（可折叠/下方显示）；
  - 不显示 CUTTING_CONFIRMED / STRUCTURED_ANNOTATING / STRUCTURED_ARBITRATING / DIAGRAM_REVIEW_PENDING / WITHDRAWN 等不可确认任务（除非已确认历史）。
  - 标题/提示清楚，列状态用 phaseLabel；点击进入后保留现有 gate 检查（readiness.ready 等）。
- 任务详情/最终确认页原文面板放大（3.2）。
- 其余展示（切分与要素/关系/论证图示/裁定与疑难/底部两按钮/返回/确认）保持不变。

### 3.6 ReviewView.vue（图示审查）

- picker 待审查任务基于 `pendingDiagramReview === true`（phase DIAGRAM_REVIEW_PENDING）；其他折叠为历史/未结项（文字按钮，不用 el-switch），显示 phaseLabel。
- 任务状态/只读判断保留：WITHDRAWN/CONFIRMED 只读禁用按钮，并显示明确阶段提示；`canReview` 仅 ARBITER 且非只读且有图示。
- “退回修改”仍调用 reviewDiagram(passed=false) 并填错误说明；保留现有审查记录显示。
- 指南弹窗共享组件自动放大；原文 panel 如有使用也适配。

### 3.7 AnnotateView.vue

- 历史任务切换 el-switch 换成文字按钮。
- 查看指南弹窗复用/放大（3.1），保留确认理解检查。
- 处理“已退回”任务：当任务 phase 标注中且 `returned` / `mySubmissionStatus === RETURNED` 时，顶部提示“你的提交已被退回修改，请按退回原因修改后重新提交”；若任务数据/草稿加载支持，显示退回原因（若 progress/detail 提供；至少不阻塞重交）。提交逻辑后端已支持 RETURNED 后重交；不破坏切分/要素/关系/图示/引用/聊天/疑难问题。
- 撤回任务不再在列表显示（后端过滤）；深链 if WITHDRAWN 只读/提示。

### 3.8 ExpertQuestionsView.vue

- 指南弹窗使用放大的共享组件生效；ExpertQuestions 列表/弹窗原有简化回复保持不变。如果任务已撤回/已确认，专家问题仍按后端规则拒绝（后端 guard）。

---

## 4. 文件所有权（避免并行冲突）

### 子智能体 A（后端）
修改/新增 `backend/**`：
- 新增 `legal-common/.../enums/TaskPhase.java`
- 新增 `legal-function/.../support/TaskStateResolver.java`
- 修改 `TaskAppService.java`, `TaskListItem.java`, `TaskDetailView.java`, `TaskProgressView.java`, `AnnotatorProgress.java`, `JdbcTaskRepository.java`, `AdjudicationAppService.java`, `AdjudicationController.java`, 新 `RoundReturnCommand.java`, `AdjudicationRepository.java`, `JdbcAdjudicationRepository.java`, 通知相关；测试更新/新增。
- 不改前端。

### 子智能体 B1（前端仲裁/标注/指南 UI）
修改 `frontend/src`：
- `api/index.js`（新增 `roundReturn`）
- `components/GuideReferenceDialog.vue`, `GuideDocumentPreview.vue`, `SourceDocumentPanel.vue`, `IntervalDiffTable.vue`
- `views/arbiter/DecideView.vue`, `FinalView.vue`, `ReviewView.vue`
- `views/annotate/AnnotateView.vue`
- 需要时 `views/arbiter/ExpertQuestionsView.vue` 仅限小调整（一般不修改）
- 不修改 `utils/taskPresentation.js`, `utils/dict.js`, `utils/nav.js`, `utils/notification.js`, `layouts/AppLayout.vue`, `views/task/TaskProgressView.vue`, `TaskListView.vue`, `NotificationBell.vue`, `NotificationsView.vue`, `workbench/*.vue`（B2 负责）。
- 可运行 `npm run build` 验证自己改动（若 B2 同时写文件可能有编译中间态，失败需区分）。

### 子智能体 B2（前端任务状态/导航/通知/进度/列表/工作台）
修改 `frontend/src`：
- `utils/taskPresentation.js`, `utils/dict.js`, `utils/tasks.js`, `utils/notification.js`
- `layouts/AppLayout.vue`, `utils/nav.js`, `router/index.js`（仅 meta title 若需要）
- `components/NotificationBell.vue`, `views/notification/NotificationsView.vue`
- `views/task/TaskProgressView.vue`, `views/task/TaskListView.vue`
- `views/home/workbench/ArbiterWorkbench.vue`, `AnnotatorWorkbench.vue`, 必要时 `TaskManagerWorkbench.vue`
- `__tests__/taskPresentation.test.js` 更新/新增测试，必要时新增 `__tests__/notification.test.js`
- 不改 B1 文件。

---

## 5. 验收流程（主智能体完成实现后亲自用浏览器操作）

1. 后端全量 `mvn -q test` 通过；打包重启 8080，迁移/V028 正常。
2. 前端 `npm run build`、`npm test -- --run` 通过。
3. 真实浏览器（Playwright）按角色操作完整流程（不使用纯 API 代替 UI 验收）：
   - 用 qian 创建并发布一个 FULL 新任务（或复用合适任务），测试直标 DIRECT_STRUCTURED 状态文案。
   - liu 与 chen 登录标注工作台：查看指南弹窗放大与表格排版；做切分并提交。
   - wang 登录：确认“待我处理/裁定任务”仅在所有标注员提交后出现；打开裁定页验证原文面板高度/宽度贴底；验证未裁定行只有“裁定”按钮，裁定后显示黑字“已裁定”+红字“修改裁定”+信息；在裁定前点“退回修改”填写原因退回一位标注员；验证被退回标注员收到通知、任务变为已退回待重交、撤回后不可裁定；liu 重新提交；wang 完成裁定并提交切分轮；验证阶段进入结构化标注中。
   - liu/chen 做结构化标注（要素/关系/图示）并提交；wang 处理标注裁定/提交标注轮；验证图示审查列表出现且最终确认 picker 只列真正的待确认任务；完成图示审查通过、最终确认。
   - 验证通知中心导航项、通知跳转各角色可达且文案清楚；任务进度页状态/当前待办/我的提交情况正确；全部任务页状态列显示细粒度 phase 且支持按 phase 筛选；已撤回任务在仲裁员/标注员列表不可见且后端拒绝操作；各角色导航无重复、无“显示历史”滑钮。
4. 检查窄屏 900/1440 无横向溢出；截图核对关键页面。
