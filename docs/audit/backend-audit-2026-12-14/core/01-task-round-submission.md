# 01 任务 / 轮次 / 提交 / 切分与结构化标注

涉及文件：
- `function/service/TaskAppService.java`
- `function/service/TaskLifecycleService.java`
- `function/service/AnnotationAppService.java`
- `function/support/RoundPolicy.java`
- `function/support/AllowedActionResolver.java`
- `rule/impl/DefaultTaskRule.java`
- `mysql/JdbcTaskRepository.java` / `mysql/JdbcAnnotationRepository.java`

---

## 01-P0-1 `update` 完全绕过 `create` 的人员/角色/仲裁校验

- **级别**：P0
- **位置**：`function/service/TaskAppService.java:236-320`（重点 276-312）；对照 `create` 的校验 `TaskAppService.java:131-149`
- **问题**：`create` 校验了 `hasEnoughAnnotators(annotatorIds, arbitrationRequired)`、`hasSingleArbiter`、标注员是否真有 `ANNOTATOR` 角色、仲裁员是否真有 `ARBITER` 角色；`update` 一个都没有。`taskRepository.saveAssignment`（`mysql/JdbcTaskRepository.java:170-173`）也只是无条件覆盖 `annotator_ids/arbiter_id` 两个 JSON 字段，没有任何校验。
- **触发条件**（已发布任务，manager 是 publisher，API 直调，不依赖前端）：
  ```
  POST /app/task/{id}/update  {"annotatorIds":["u3"]}            // 仲裁要求仍为 true
  POST /app/task/{id}/update  {"arbiterId":"某个学生账号或不存在账号"}
  POST /app/task/{id}/update  {"annotatorIds":[]}
  ```
  （`DefaultTaskRule.nextStatus(UPDATE)` 明确允许 `PUBLISHED` 状态下修改，见 `rule/impl/DefaultTaskRule.java:184-187`。）
- **影响**：
  1. **击穿“仲裁必须双人”**：把 annotatorIds 改成 1 人后，`intervalConflicts` 只剩 1 份提交 → `IntervalRule.analyze` 走 `annotators.size()<2` 分支返回 `agreement=0, blocks=[]` → `currentConflictIds` 因 `submissions.size()<2` 返回空集 → `tryAdvanceToStructured` 认为“无未裁定冲突”直接放行（`AdjudicationAppService.java:1598-1611`）。即 `arbitrationRequired=true` 的任务在只有 1 人标注时照样能走到 `CUTTING_CONFIRMED`，仲裁形同虚设。
  2. **任务永久不可裁定**：`arbiterTask()` 用 `accountId.equals(task.arbiterId())` 判定（`AdjudicationAppService.java:2371-2380`）。把 arbiterId 改成无角色/不存在账号后，没有任何人能通过裁定接口；同时 `notifyPublished/notifyReopened` 仍会往这个 id 发通知。
  3. **状态机卡住**：`annotatorIds` 置空后 `advanceIfAllSubmitted` 第一行 `if (annotatorIds == null || annotatorIds.isEmpty()) return;`（`AnnotationAppService.java:386-389`）永不推进，任务停在初始状态。
  4. 与“修改任务”语义不符：本应只允许改名称/描述/截止时间/人员，却被允许在 PUBLISHED 阶段改人员而不重置轮次与提交。
- **建议修复**：
  - `update` 内对 `annotatorIds/arbiterId/workflow/documentIds` 复用同一套校验函数（抽出 `validateAssignment(task, annotatorIds, arbiterId, workflow)` 供 create/update 共用）；
  - 非 DRAFT 状态只允许改 `name/description/deadline`（以及“追加截止时间”这类不改变轮次结构的操作）；
  - `saveAssignment` 增加 `WHERE status IN ('DRAFT')` 之类的守卫，或改为“分配变更必须伴随轮次重置”。

---

## 01-P1-1 `submit` 事务内 catch 数据冲突后 normal return → 半提交

- **级别**：P1（当前触发概率低，但后果不可恢复：属于事务边界设计缺陷）
- **位置**：`function/service/AnnotationAppService.java:331-372`
- **问题**：`submit` 是 `@Transactional`。代码先 `saveSubmission(...)`（331-349），随后再写 `cut_version / element_version / relation_version / diagram`（354-369）。后三个调用抛出的 `DataConflictException` 被 catch 住并 `return AppResult.fail(...)`（370-372）。由于是正常返回（不是抛异常），**Spring 会提交事务**，submission 留下，而版本链缺失。
- **触发条件**：`submit` 在 `saveSubmission` 成功之后还有 4 次写入，任何一次抛 `DataConflictException` 都会进入该 catch：`saveCutVersion` 插入 0 行（`mysql/JdbcAnnotationRepository.java:183-199`，insert-select 匹配不到 `task_round` 行）、`saveElements/saveRelations` 的 `inserted == 0`（找不到父版本，234-237 / 267-273）。当前代码里这条链路的“接力”是完整的（round 刚校验过、cut id 是新 UUID），所以**触发概率低**；但只要后续给 `saveCutVersion` 补上 `closed_at` 校验、或运维/清理脚本删除 `cut_version`，就会立刻变成“半提交且幂等重试无法自愈”。
- **影响**：
  1. 该标注员被系统视为“已提交”（`uq_current_submission` 已占用、`progress` 计入 submitted、`advanceIfAllSubmitted` 认为齐了），但 `findCutVersionByRound` 为空 → 仲裁页 `unifiedCut` 报“本轮没有可用于统一切分的提交或切分版本”，最终确认被 “统一切分尚未确认” 永久阻塞。
  2. 客户端用同一 `requestId` 重试时，`findSubmissionByRequest` 命中，走幂等分支（307-321）**直接返回成功**（且 `cutVersionId/elementVersionId/diagramId` 均为 null），再也不会补写版本链。数据因此永久残缺。
- **建议修复**：
  - 失败分支改为抛 `BusinessException`/`DataConflictException`（让事务回滚），或在 `submit` 内用 `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()`；
  - 更彻底的做法：把“写 submission + 写版本链”放进 repository 层的单个方法（同一事务内自然回滚），并让幂等分支能检测“版本链缺失并补齐”。

---

## 01-P1-2 并发提交时任务状态可能永远不推进（死锁）

- **级别**：P1
- **位置**：`function/service/AnnotationAppService.java:373-417`（`advanceIfAllSubmitted`）
- **问题**：每个 `submit` 事务在插入自己的 submission 后，立即查询“本轮所有标注员是否都已提交”。MySQL 默认隔离级别下另一事务未提交的插入不可见，因此两名标注员近乎同时提交时，**双方都只看到自己这一条**，都不满足推进条件，两个事务都提交，状态停留在 `PUBLISHED`。
- **触发条件**：2 名标注员在同一时刻（提交耗时窗口内）提交同一任务；不需要真并发，只要 B 的检查发生在 A 提交之前。
- **影响**：任务停在 `PUBLISHED` 但两人都已提交：
  - `unifiedCut`：`inArbitrationStage(PUBLISHED)=false` → “任务尚未进入裁定阶段”；
  - 再 `submit`：`uq_current_submission` 冲突 → “本轮已经提交”；
  - `manager` 只能 `reopen`（开新一轮、要求两人重做）才能救，数据上留下两轮重复提交。
- **建议修复**：
  - 把推进判定改为“以数据库为锁”的方式：在 `submit` 事务里 `SELECT ... FROM task_round WHERE round_id=? FOR UPDATE` 锁轮次行（参考 `JdbcAdjudicationRepository.requireOpenRound`），再统计；或
  - 提交后发布域事件，由 `AFTER_COMMIT` 的监听器再做一次推进（可重复执行、幂等）；或
  - 增加“补推进”接口/定时任务（`progress` 调用时尝试推进），保证可自愈。
  - 同时给 `updateStatus` 加 CAS 条件（见 01-P2-8）。

---

## 01-P1-3 已发布任务可通过 API 换文书，轮次不同步 → 任务锁死

- **级别**：P1
- **位置**：`function/service/TaskAppService.java:290-307`
- **问题**：`update` 接受 `command.documentIds()`，只在 `documentIds.size()!=1` 时拒绝，随后无条件 `taskRepository.update(...)` 覆盖 `document_ids`。而 `lifecycle.syncDraftRounds(...)` 只在 `task.status()==DRAFT` 且文书或 `cuttingRequired` 变化时调用（303-307）。
- **触发条件**：`POST /app/task/{id}/update {"documentIds":["另一个文书"]}`，任务处于 `PUBLISHED`（或 `CUTTING_CONFIRMED` 之后不可能，因为 UPDATE 只允许 DRAFT/PUBLISHED/WITHDRAWN）。
- **影响**：
  1. 新文书没有任何轮次；`RoundPolicy.currentRounds` 按 `task.documentIds()` 遍历 → 返回空 → `mySubmission` 返回 `NO_ROUND`、`load` 返回“当前轮次不存在”、`progress` 的 `documentCount = rounds.size()` 变成 0/1 并低估 `due`；
  2. 旧文书的 `cut_version / submission / decision / final_version` 全部指向旧文书，任务详情里却显示新文书，导出/统计口径错位；
  3. 没有恢复入口：`publish` 不允许从 PUBLISHED 触发 `ensureRounds`，只能先 `withdraw` 再 `republish`（且 `hasSubmissions` 会阻止删除）。
- **建议修复**：文书只在 DRAFT 可改；非 DRAFT 一律拒绝（或实现“换文书 = 关闭旧轮 + 为新文书建轮 + 旧数据归档”的显式事务）。

---

## 01-P2-1 `segmentTextProblems` 可被绕过，段落文字可被篡改

- **级别**：P2（数据完整性 / 校验绕过）
- **位置**：`function/service/AnnotationAppService.java:756-774`（对应校验目的注释在 755）
- **问题**：段落的 `start/end` 非法时直接 `continue`（766-768），完全跳过“段落文本 == 原文切片”的比对。而 `AnnotationVersionChainBuilder.build`（`function/support/AnnotationVersionChainBuilder.java:51-81`）对同样的非法区间会回退为“`rowStart=offset` / `rowEnd=rowStart+text.length()`”，照常落库。
- **触发条件**：提交时对任意段落传 `start:-1`（或 `end<start`、`end>len`）并随意改写 `text`。
- **影响**：`legal_document` 原文与 `element_version` 落库内容不一致，且所有基于 offset 的比对（区间一致度、裁定期望值、最终版本合成）都会与原文错位；`IntervalAnnotationExtractor` 还会用错的 text 去原文里 indexOf，进一步放大偏差。
- **建议修复**：非法区间应作为硬错误拒绝（加入 `textProblems`），或在 build 时统一 clamp 并记录告警；`text` 一律以原文切片为准，丢弃客户端传入的 text。

## 01-P2-2 切分完整性校验用的是“拼接长度”，漏切可绕过

- **级别**：P2
- **位置**：`function/service/AnnotationAppService.java:787-795`（`cutPoints(content)`）、`614-636`（`unfinished` 里 `segmentationRule.findUncut`）
- **问题**：`cutPoints()` 用 `segments[i].text.length()` 累加得到切分点，而不是使用 `start/end`。若客户端提交的段落只覆盖原文一部分（例如首段 start=100，最后一段 end=200，原文长 1000），拼接文本短于原文，`findUncut` 在拼接文本上找不到缺失的 `。；` → 判定“已切分”。
- **触发条件**：构造 `segments` 使每段 `text` 与自身 `[start,end)` 一致（通过 01-P2-1 之外的正常校验），但整体不覆盖全文。
- **影响**：`cut_version` 记录的切分点与原文语义错位；统一切分/最终版本的段落分段与原文不连续，后续区间比对、图示节点都建立在错误骨架上。真实库现有提交都是 0..len 完整覆盖，因此属于潜在缺陷。
- **建议修复**：以 `start/end` 计算切分点，并显式校验“第 1 段 start==0、最后一段 end==原文长度、相邻段 end==start”。

## 01-P2-3 图示审查退回后无法重提（与 03-P0-1 同源，提交侧证据）

- **级别**：P0（汇总见总报告第 1 条；此处记录提交侧代码证据）
- **位置**：`function/service/AnnotationAppService.java:199-203`（`saveDraft` 的 `if (!existing.isEmpty()) return fail("本轮已经提交")`）、`331-349`（`submit` 依赖 `uq_current_submission`）、`mysql/JdbcAnnotationRepository.java:73-120`
- **说明**：`AnnotationRepository.updateSubmissionStatus`（`legal-data-api/.../AnnotationRepository.java:77`）在生产代码中**零调用**（只有测试调用），`SubmissionStatus.RETURNED/REOPENED/DRAFT` 从未被写入。因此“退回”只发生在 `AdjudicationAppService.reviewDiagram` 里发一条 `DIAGRAM_RETURNED` 通知（1125-1132），数据层仍是 `SUBMITTED`：
  - `submit` 再提交 → `uq_current_submission(round_id, annotator_id, active_slot=1)` 冲突 → “本轮已经提交”；
  - `saveDraft` → `existing` 非空 → “本轮已经提交”。
- **影响**：`FR-DIAG-11`（图示不通过通知标注员修改）没有可执行路径，标注员只能找管理员 `reopen` 重开轮次（全员重做）。
- **建议修复**：实现退回闭环——`reviewDiagram` 不通过时把该轮相关提交置为 `RETURNED`（`updateSubmissionStatus` 已有实现，缺的是调用点与状态机），解除 `active_slot`，允许 `saveDraft/submit` 覆盖；同时 `advanceIfAllSubmitted` 与 `progress` 需要把 `RETURNED` 视为“未提交”。

## 01-P2-4 进度/“我的提交”统计口径不一致

- **级别**：P2（统计口径错误）
- **位置**：`function/service/TaskAppService.java:512-590`、`678-710`；`function/dto/task/TaskProgressView.java:10-13,33-37`；`rule/impl/DefaultTaskRule.java:214-252`
- **问题**（四处口径互相矛盾）：
  1. `confirmedCount` 取自 `taskRepository.findProgress` = `final_version` 行数（`mysql/JdbcTaskRepository.java:290-291`），而 `confirmedDocumentCount` 是“全部标注员都提交的文书数”；`TaskProgressView` 注释却写“`confirmedCount` 保留兼容，含义与新的 pair 统计保持一致”——与实现相反。前端 `tasks.js` 还会用 `confirmedDocumentCount ?? confirmedCount` 互相兜底，把两个语义混用。
  2. `due = documentCount * annotatorCount`，而 `documentCount = rounds.isEmpty()? max(1, documentIds.size()) : rounds.size()`（520-523）——用“有当前轮的文书数”当文书数；文书缺轮（见 01-P1-3）时 `due` 直接低估。
  3. `detail`/`toListItem` 只返回 `rounds.get(0)`（678-681），多文书任务只显示第一篇文书的轮次与轮次号。
  4. `mySubmission`（687-710）多文书时对“缺轮次的文书”静默跳过，只按已有轮次判断 `allSubmitted`，会把“只交了 1 篇”显示成“已提交”。
  5. `DefaultTaskRule.progress()` 的 `expected = 最近提交的标注员去重数`（222-228），因此 `unsubmitted` 恒为 0、`conflicts` 用 `content` 字符串精确比较（237-249）——这套实现已被 `ConflictStatsProvider` 取代，属于残留口径。
- **影响**：管理端/仲裁端看到的“应交/已交/未交/冲突/已确认”数字在不同页面互相打架，直接影响验收与导出说明。
- **建议修复**：明确唯一定义（建议 `due = 任务文书数 × 当前分配标注员数`、`confirmedCount` 与 `confirmedDocumentCount` 二选一），删掉 `DefaultTaskRule.progress` 与 `TaskProgressView` 的兼容构造器，让 `findProgress` 只提供 `TaskProgress` 中真正被使用且口径一致的字段。

## 01-P2-5 `RoundPolicy.stageRoundType` 对 REOPENED/REOPENED 后的阶段判断错误

- **级别**：P2
- **位置**：`function/support/RoundPolicy.java:36-45`；使用点 `function/service/AdjudicationAppService.java:1884,1907-1914`
- **问题**：`stageRoundType` 只映射了 `CUTTING_CONFIRMED/STRUCTURED_PENDING/CONFIRMED → STRUCTURED`，其余（含 `REOPENED`、`CUTTING_PENDING`、`PUBLISHED`）统统 `default -> initialRoundType(workflow)`。因此重开中的**结构化**轮会被判为 `CUTTING` 阶段，`documentReadiness` 里 `structuredRequired` 分支得到 `structuredReady=false`、blocker 加“标注尚未完成”，`final-readiness` 在重开期间显示“未完成/阶段=切分”。
- **触发条件**：`manager` 对 `STRUCTURED_PENDING` 任务 `reopen`，仲裁员查看 `final-readiness`。
- **影响**：只影响就绪页展示（真正确认被 `status != STRUCTURED_PENDING` 拦住），但会误导仲裁员与测试用例判断。
- **建议修复**：`stageRoundType` 对 `REOPENED` 返回“当前 open 轮的类型”（可直接查 `RoundPolicy.currentRound`），而不是回退到流程首轮；同时把注释里“未知状态回退”的兜底限制成历史数据。

## 01-P2-6 `reopen` 的 `round` 参数按“序号”跨类型查找，可能重开错类型轮次

- **级别**：P2（API 级；当前前端未传该参数）
- **位置**：`function/service/TaskLifecycleService.java:106-126`、`181-186`；入口 `function/service/TaskAppService.java:394-427`
- **问题**：`findRoundBySequence(taskId, documentId, sequence)` 只按 `sequence_no` 匹配（`ORDER BY sequence_no, opened_at`），而序号是“按类型独立递增”的（`RoundPolicy.nextSequence`）。一个文书在结构化阶段同时存在 `CUTTING seq=1` 与 `STRUCTURED seq=1`，传 `round=1` 会命中 **CUTTING**。随后 `closeOpenRounds` 并新开一个 **CUTTING** 轮，任务状态被置为 `REOPENED`，标注员再提交就走回切分阶段（`submitStatus(REOPENED, CUTTING)=CUTTING_PENDING`），结构化成果被绕过。
- **触发条件**：`POST /app/task/{id}/reopen {"round":1,"documentId":"..."}`（当前 `TaskListView.vue` 不传 `round`，所以是潜在缺陷）。
- **影响**：阶段回退 + 旧结构化提交变成只读历史，任务状态与用户预期不符。
- **建议修复**：`ReopenTaskCommand` 增加 `RoundType`（或改传 `roundId`），按 `(taskId, documentId, roundType, sequence)` 精确定位；找不到时报错而不是回退到其他类型。

## 01-P2-7 `load` 对仲裁员/管理者返回“任意一位标注员”的内容且无标注员标识

- **级别**：P2
- **位置**：`function/service/AnnotationAppService.java:130-163`
- **问题**：`submissions = findSubmissionsByRound(roundId, annotator ? accountId : null)`，随后 `submission = submissions.get(size-1)`（按 `submitted_at` 排序的最后一条）。`LoadAnnotationView` 只有 `content/submitted/round/diagramId`，没有 `annotatorId`。
- **触发条件**：仲裁员/任务创建者/管理员打开 `/annotation/load`。
- **影响**：页面会以“当前用户自己的标注”呈现，但其实是最后提交的那个人的内容；一旦前端在只读页做“对照/审查”，容易误判；也让 `diagramId` 与“谁的图示”脱钩。
- **建议修复**：`LoadAnnotationView` 增加 `annotatorId/annotatorName`，并对非标注员返回按标注员分组的列表（或显式拒绝，走 `submission-diagrams` 接口）。

## 01-P2-8 `updateStatus` / `confirmTask` 没有状态守卫（lost update）

- **级别**：P2（并发窗口窄，但后果是一致性破坏）
- **位置**：`mysql/JdbcTaskRepository.java:148-156`；`mysql/JdbcAdjudicationRepository.java:331-334`
- **问题**：`UPDATE annotation_task SET status=? ... WHERE task_id=?` 与 `... SET status='CONFIRMED' WHERE task_id=?` 都没有 `AND status IN (...)` 的 CAS 条件。`TaskAppService.update` 还会把“读到的旧状态”写回（`changes.status()=next`，next 在 PUBLISHED 下等于当前状态），构成经典的 lost update：manager 改截止时间（读到 PUBLISHED）与标注员提交（写入 CUTTING_PENDING）交错时，结果可能被重置回 PUBLISHED。
- **触发条件**：`update`/`withdraw`/`finalConfirmTask` 与标注提交/裁定并发。
- **影响**：状态回退或越权覆盖（例如确认与撤回交错，最终 `CONFIRMED` 的任务带一条撤回原因）。
- **建议修复**：所有状态写入改为 CAS（`WHERE status=?`，期望值由调用方传入并校验 `changed==1`）；`update` 不再写 `status` 字段。

## 01-P2-9 `create` 未校验指南版本存在

- **级别**：P2
- **位置**：`function/service/TaskAppService.java:185`（`guideRepository.saveReference(TASK_REFERENCE, taskId, command.guideVersion())`）；校验只在 `DefaultTaskRule.checkPublish` 里判空（`rule/impl/DefaultTaskRule.java:151`）
- **问题**：只要字符串非空就能发布，不校验 `guide_version` 是否存在/可用。`AnnotationGuideAppService.confirmGuide` 会在标注员确认时才发现“版本不存在，请联系管理员”（`function/service/AnnotationGuideAppService.java:93-103`），把配置错误延后到标注员身上。
- **建议修复**：`create/publish` 阶段调用 `guideVersionRegistry.resolve(version)` 并在失败时返回明确错误。
