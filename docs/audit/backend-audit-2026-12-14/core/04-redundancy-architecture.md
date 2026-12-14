# 04 冗余 / 架构混乱 / 兼容层盘点

本文件只记录**不改行为**的清理项，但其中两项已经导致真实缺陷（已在括号内标注关联问题）。

---

## A. 死代码（生产代码零调用，有定义无使用）

| 位置 | 内容 | 证据 |
|------|------|------|
| `function/service/AdjudicationAppService.java:2098-2109` | `private int conflictCount(List<Submission>, TaskRound)` | 全仓无调用（只有 `TaskProgress.conflictCount` 等同名字段） |
| `function/service/AdjudicationAppService.java:2077-2083` | `private static boolean expertSuspended(...)` | 无调用；与 `rule/impl/DefaultAdjudicationRule.java:183-189` 完全重复 |
| `function/service/AdjudicationAppService.java:2123-2144` | `decisionWinner()` 按姓名投票 | 仅被 legacy 路径 `saveFinalVersionLegacy` 使用（关联 02-P2-4） |
| `function/service/AdjudicationAppService.java:2205-2288` | `saveFinalVersionLegacy` 整段 | 只有 `saveFinalVersion` 的兜底分支调用；产物不变量与主路径不同（关联 02-P2-4） |
| `legal-data-api/.../AnnotationRepository.java:77` / `mysql/JdbcAnnotationRepository.java:164-180` | `updateSubmissionStatus` | 生产零调用（仅 `RoundSubmissionTest` 调用）→ 退回状态机未实现（关联 03-P0-1） |
| `legal-common/.../SubmissionStatus.java` | `DRAFT / RETURNED / REOPENED` | 全库 174 条提交全部是 `SUBMITTED`，三值从未写入 |
| `rule/.../TaskRule.java:24,64` + `DefaultTaskRule.java:194-197` | `TaskAction.RETURN` | 无任何调用方构造 RETURN |
| `rule/.../AdjudicationRule.java:18,20,22` + `DefaultAdjudicationRule.java:70-119` | `fourPrinciples / checkFinalVersion / singleAnnotator` | 零调用；最终确认门禁逻辑被复制到 `AdjudicationAppService.documentReadiness` |
| `rule/.../SegmentationRule.java:11,13,17` + `DefaultSegmentationRule.java:83-182` | `numberParagraphs / renumber / compareCut` | 零调用；段落编号在 `AnnotationVersionChainBuilder` 里重写了一遍 |
| `rule/.../ElementRule.java:8,10,12,14,18` + `DefaultElementRule.java:76-274` | `classifyNonProposition / classifyProposition / classifyPropositionSubType / isPropositionCandidate / compareElements` | 零调用（元素分类完全由前端 + 存储的 type 决定） |
| `rule/.../RelationRule.java:11,13,15,17,25` + `DefaultRelationRule.java:61-116,268-320` | `nextStep / sortComposite / matchDirection / attackDirection / compareRelations` | 零调用 |
| `legal-data-api/.../TaskWorkflow.java:54-56` | `finalConfirmRequired()` | 零调用 |
| `function/support/TaskQueryDispatcher.java:23-26` | 4 参 `dispatch` 重载 | 生产零调用（`TaskAppService.myTasks` 走 5 参重载，4 参仅测试使用） |
| `function/service/TaskAppService.java:575-578` | `conflictStatsProvider == null` 的兜底分支 | Spring 下 `ConflictStatsProvider` 恒被注入；兜底分支不可达 |
| `function/dto/task/TaskProgressView.java:33-37` | 6 参兼容构造器 | 全仓零调用（连测试也没用），且把 `conflictCount` 同时当成 `due`/`confirmedCount` 传，语义错误（关联 02-P2-4） |

> 结论：`legal-rule-api` 里约 1/3 的方法是“声明了但没人用”。这些方法的存在让读者以为业务校验发生在规则层，实际上全在 service 里手写，后续维护极易改错地方。

---

## B. 同一算法/逻辑的多份实现（真正的维护风险）

### B1 “切分点 ↔ 段落” 共 4 份实现，且口径已经分叉
1. `function/service/AnnotationAppService.java:549-583`（`segmentsFromCut`）+ `602-612`（`cutOffset`）
2. `function/service/AdjudicationAppService.java:1660-1697`（`segmentsFromUnifiedCut`）+ `1699-1709`（`cutOffset`）
3. `function/support/FinalAnnotationComposer.java:186-210`（`segments`）+ `285-292`（`offset`）
4. `function/service/AdjudicationAppService.java:2850-2891`（`cutFromSubmission`，从提交反推切分点）

其中 (1) 的 `cutPoints()`（`AnnotationAppService.java:787-795`）用“段落文本长度累加”，其余三处用 `start/end` → 已产生真实口径差异（见 01-P2-2 漏切绕过）。

### B2 “冲突数” 4 套定义
- `rule/impl/DefaultTaskRule.java:214-252`：按 `content` 字符串集合是否 >1
- `function/service/TaskAppService.java:610-639`（`countConflictingRounds`）：同上，但只看 SUBMITTED/LOCKED
- `function/service/AdjudicationAppService.java:1991-2018`（`documentStats`）：按区间冲突集合 `i-*/r-*`
- `function/service/AdjudicationAppService.java:2098-2109`（`conflictCount`，死代码）：按 `classify()` 的 diff 条数

四套定义分别被不同页面使用，正是 02-P2-4 / 02-P2-1 的根因。

### B3 “当前轮是什么” 4 套实现
1. `function/support/RoundPolicy.java`（Java 版唯一入口，已较完整）
2. `function/service/AdjudicationAppService.java:2386-2398`（`currentRound`，另一份 requested→open→current 回退）
3. `mysql/JdbcAnnotationRepository.java:427-435`（`findDraft` 子查询里的 `CASE WHEN t.status IN ('CUTTING_CONFIRMED','STRUCTURED_PENDING','CONFIRMED') THEN 'STRUCTURED' ELSE 'CUTTING'`）
4. `mysql/JdbcTaskRepository.java:277-283`（`findProgress` 的 `ROW_NUMBER() OVER (PARTITION BY document_id ORDER BY ...)`）

(3)(4) 是 `RoundPolicy.roundOrder` 的 SQL 拷贝，`RoundPolicy` 新增状态时必然会漏改（例如 01-P2-5 的 REOPENED 就没同步）。

### B4 “裁定是否生效” 3 份
`AdjudicationAppService.effectiveDecision`(1791-1799)、`FinalAnnotationComposer.effective`(269-275)、`DefaultAdjudicationRule.expertSuspended`(183-189)，判空方式与“专家”关键字匹配范围略有差异（关联 02-P2-5）。

### B5 权限判定 5 份
`TaskAppService.canView`(648-659)、`AnnotationAppService.load`(112-126)、`AdjudicationAppService.reviewDiagramData`(558-565)、`diagramReviews`(1151-1162)、`involvedInTask`(2814-2821)，主体集合互不相同（关联 03-P1-3）。

### B6 低层工具重复
- `documentText()` + `firstNonBlank()`：`AnnotationAppService.java:585-597` 与 `AdjudicationAppService.java:2954-2965`
- `intOf()`：`AnnotationAppService:776`、`AdjudicationAppService:2967`、`AnnotationVersionChainBuilder:199`、`IntervalAnnotationExtractor:132`
- `isBlank()/stringOf()`：至少 6 个类各写一份
- `DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")`：`TaskAppService:62`、`AnnotationAppService:55`，而 `support/TimeFormats.java` 已存在

建议：把这批纯函数收进 `legal-common`（如 `Texts`, `Times`, `CutPoints`），`RoundPolicy` 增加 `toSegments(cut, text)` 供 4 处调用。

---

## C. 职责混杂

| 类 | 行数 | 现在承担的职责 | 建议拆分 |
|----|------|----------------|----------|
| `AdjudicationAppService` | 3136 | 鉴权、轮次解析、区间算法编排、关系冲突聚类、图示合成、最终版本生成、专家问答、通知、状态推进、JSON 解析、DTO 拼装 | `ConflictQueryService`（compare/conflicts/interval） / `DiagramReviewService` / `FinalVersionService` / `ExpertQaService` / `TaskStageAdvancer` |
| `AnnotationAppService` | 804 | 提交/草稿/载入 + 分段校验 + **关系结构规则校验**（675-734） + 默认段落切分（471-525） | 关系校验移入 `RelationRule`（`DefaultRelationRule.validNesting` 已有同族逻辑，现在是两份）；默认段落生成移入 `SegmentationRule` |
| `TaskAppService` | 816 | 任务 CRUD + 进度统计 + 冲突统计聚合 + 通知 + 视图拼装 | 进度统计独立为 `TaskProgressService`（顺便统一 B2 的四套口径） |

具体越界证据：
- `AnnotationAppService.relationStructureProblems`（675-734）校验“S/M/A 需 2 个操作数、J/I ≥2、嵌套类型、A 首操作数必须是命题”，这套规则与 `DefaultRelationRule.validNesting`（`DefaultRelationRule.java:206-226`）是同一业务规则的两种写法，后者只覆盖表达式字符串、前者只覆盖成员数组，两边规则会各自漂移。
- 同函数里 `if ("A".equals(type) && index == 0) addProblem("关系 A 的第一个操作数必须是命题")`（725-727）是**不可达分支**：`child == null` 时已经在 709-711 `continue`，能走到 725 说明该成员是一个关系，而上一段 713-724 已经因为 `nestedAllowed=false` 报错。属于“看起来在防、其实没防”。

---

## D. DTO 兼容构造器清单（字段迁移期遗留）

| DTO | 兼容构造器 | 说明 |
|-----|-----------|------|
| `DecideCommand` | 12 参版（25-40） | 无 `conflictKind/targetStart/targetEnd/selectedAnnotatorId/selectedPayload` |
| `ExpertQuestionCommand` | 2 个（24, 37） | 缺 documentId / 缺图示 |
| `IntervalConflict` | 2 个（32, 49） | 缺专家状态 / 缺裁定人信息 |
| `IntervalValue` | 1 个（28） | 缺 covered/区间 |
| `SubmitView` | 1 个（15） | 只带 submissionId |
| `LoadAnnotationView` | 1 个（17） | 缺 diagramId |
| `TaskListView` | 1 个（11） | 缺 total/page/size |
| `CreateTaskCommand` | 2 个（18, 33） | 单文书 / 默认流程 |
| `UpdateTaskCommand` | 3 个（18, 33, 47） | 单文书 / 默认流程 / 四字段 |
| `ReopenTaskCommand` | 1 个（11） | 缺 documentId |
| `ConflictQuery` | 1 个（13） | 缺 annotatorA/B |
| `FinalConfirmTaskCommand` | 1 个（9） | 缺 diagram |
| `TaskProgressView` | 1 个（33-37） | **语义错位**：把 `conflictCount` 当 `due`/`confirmedCount` 传 |
| `AnnotationTask` | 1 个（25-39） | 缺 workflow |
| `AdminDtos` | 7 个兼容 getter（63,139,148,180,185,190,206,211） | 前后端字段名双写 |

建议：契约冻结后统一删除；若确实需要兼容前端字段名，用 Jackson `@JsonAlias` / `@JsonProperty`，不要把“旧字段组合”固化成构造器（`TaskProgressView` 已经因此产生错误语义）。

---

## E. `support/` 里的历史兼容层（逐条判断留/删）

| 兼容层 | 位置 | 现状 | 建议 |
|--------|------|------|------|
| `RoundPolicy.roundOrder` 的“互相回退以兼容历史数据” | `RoundPolicy.java:47-59` | 有用（历史任务确实需要） | 保留，但注释改成“兼容 2025 前数据”，并加单测锁定 |
| `RoundPolicy.currentRounds` 的 `latestRound` 回退 | `RoundPolicy.java:93-105` | 混用“open 轮”和“最新已关闭轮”，导致进度/我的提交把已关闭轮的提交当当前轮（关联 02-P1-1） | 只在“任务已确认/已撤回”时启用，其它状态返回空并由调用方提示 |
| `RoundPolicy.documents()` 的“旧任务只有 documentId 时回退” | `RoundPolicy.java:165-177` | **注释与实现矛盾**：`AnnotationTask` 根本没有单 `documentId` 字段（`legal-data-api/.../AnnotationTask.java`），`documentIds` 为空时直接返回 `List.of()` | 删除该注释；或真正实现回退并补测试 |
| `JdbcAnnotationRepository.findDraft` 的 SQL CASE | `mysql/JdbcAnnotationRepository.java:427-435` | 是 `RoundPolicy` 的第二份实现 | 改成先由 Java 算出 roundId 再传参（`findDraftByRound` 已存在） |
| `JdbcTaskRepository.findProgress` 的窗口函数 | `mysql/JdbcTaskRepository.java:272-301` | 同上；且它是“按文书取一个轮次”的另一份实现（`ROW_NUMBER() ... ORDER BY (closed_at IS NULL) DESC, (round_type 匹配状态) DESC`） | 迁移到 Java（`TaskProgressService`），SQL 只取原始行 |
| `pendingQuestion` 的“roundId 为空时回退到任务+冲突” | `AdjudicationAppService.java:856-865` | 与 02-P1-4 的全局匹配叠加后会造成永久阻塞 | 保留查询但**不得参与门禁**（门禁必须带 roundId） |
| `resolveDiagramByRound` 的“没有按提交落图示时回退版本链” | `AdjudicationAppService.java:2404-2426` | 有用（历史数据） | 保留，加注释标注“仅历史数据” |
| `saveFinalVersionLegacy` | `AdjudicationAppService.java:2205-2288` | 与主路径不变量不同（关联 02-P2-4） | 删；或改为显式报错，让运维拿数据修 |
| `validSubmissions` 允许 `status == null` | `AdjudicationAppService.java:2309-2319` | 为兼容旧行/测试桩 | 保留但记录原因 |
| `AnnotationPayloadAdapter.merge(nested, flat)` + `toStorageJson(nested, null)` | `function/support/AnnotationPayloadAdapter.java:98-108,34-40` | `merge` 实际是“nested 优先、nested 为空才用 flat”；`toStorageJson` 的 `flat` 参数所有调用点都传 `null` | 删除 `flat` 参数与 `merge` 的伪合并语义，改名 `normalize` |
| `AnnotationPayloadAdapter.fromDraftJson`（4 个 JSON 列拆存） | 同上 86-96 | 草稿是 4 列 JSON、提交是 1 列 JSON，两套模型 | 长期统一为单列；短期至少集中转换 |
| `TaskDocumentAdapter.normalize(documentId, documentIds)` | `function/support/TaskDocumentAdapter.java` | 单/多文书双字段兼容 | 保留（前端仍在用 `documentId`），但 `create/update` 已强制单文书，可以只保留校验 |
| `AllowedActionResolver` 被 3 个 service 手动 `new` | `AnnotationAppService.java:60`、`TaskAppService.java:82`、`AdjudicationAppService.java:122` | 同时是 `@Component`，Spring 里另有一份实例；当前无状态所以没炸 | 改为构造注入或改 `static` 工具方法 |
| `TeachingStatus` / `TimeFormats` / `FunctionHelpers` | `function/support/` | 通用工具，与本模块无冲突 | 保留；但 `TIME_FORMAT` 常量应与 `TimeFormats` 合并 |

---

## F. 建议的收敛顺序（低风险 → 高收益）

1. 删死代码（A 表）——纯删除，编译器即可验证。
2. 把 B1（切分点互转）、B6（工具函数）收敛到 `support`/`common`，同时修掉 01-P2-2。
3. 把 B2 的四套冲突统计合并成 `ConflictStatsProvider` 的唯一定义，让 `progress`/`readiness`/`admin overview` 共用。
4. 把 B3 的 SQL 拷贝改回 `RoundPolicy`（`findDraft`/`findProgress`），消除“新增状态漏改 SQL”的隐患。
5. 拆 `AdjudicationAppService`（C 表），顺带把 `relationStructureProblems` 移进规则层，消灭双份关系规则。
6. 最后清理 D 表兼容构造器（需要前端契约冻结）。
