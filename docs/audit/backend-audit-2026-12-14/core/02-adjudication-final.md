# 02 比对 / 裁定 / 统一切分 / 最终确认 / 统计口径

涉及文件：
- `function/service/AdjudicationAppService.java`（3136 行，本模块的绝大多数问题集中在这里）
- `function/support/FinalAnnotationComposer.java`、`DiagramComposer.java`、`IntervalAnnotationExtractor.java`
- `function/support/ConflictStatsProvider.java`
- `rule/impl/DefaultAdjudicationRule.java`、`DefaultIntervalRule.java`
- `mysql/JdbcAdjudicationRepository.java`

---

## 02-P1-1 最终确认不关闭轮次；而所有“最终版本/当前轮”读取都依赖 `closed_at IS NULL`

- **级别**：P1（状态机不一致 + 潜在 P0 回归）
- **位置**：`function/service/AdjudicationAppService.java:1801-1857`（`finalConfirmTask` 只调 `adjudicationRepository.confirmTask`，未调 `taskLifecycleService.closeAllRounds`）；`function/service/TaskLifecycleService.java:89-99`（注释明确写“撤回/最终确认：关闭全部 open 轮”）；`mysql/JdbcAdjudicationRepository.java:316-322`（`findFinalVersion` 带 `r.closed_at IS NULL`）；`mysql/JdbcTaskRepository.java:78-81`（`findCurrentRound` 只找 open 轮）
- **问题**：`closeAllRounds` 的唯一调用点是 `withdraw`（`TaskAppService.java:351`），确认路径没有调用，但其注释把“最终确认”也算进去。同时读取侧（`findCurrentRound`、`findFinalVersion`、`findAuthoritativeDiagram` 之外的轮次定位）全部以“open 轮”为前提。
- **真实数据证据**：`annotation_task` 中 19 个 `CONFIRMED` 任务，19 个都残留 1 个 `closed_at IS NULL` 的 `STRUCTURED` 轮（其 `CUTTING` 轮已关闭）。
- **影响**：
  1. `CONFIRMED` 的只读边界完全依赖各接口自己判状态，而不是“轮次已关闭”；`AnnotationAppService.load` 仍能把已确认任务当作“当前轮”读出来并返回提交内容。
  2. 只要有人按注释补上 `closeAllRounds`，`finalVersion()` 的两个分支（`findFinalVersionByRound` 之外还有 `findFinalVersion(taskId,documentId,...)`，后者要求 open 轮）就会全部失效，`CONFIRMED` 任务立刻“查不到最终版本”。这是一个“修一个注释就会炸”的隐式耦合。
  3. `reopen` 后旧轮关闭 → 旧 `final_version` 立即对所有接口不可见（`finalVersion` 报“最终版本不存在”），历史产物无法再查。
- **建议修复**：
  - `finalConfirmTask` 末尾显式 `taskLifecycleService.closeAllRounds(task)`；
  - 同时把读取侧改为“按 roundId 精确取”，或给 `findFinalVersion(task,doc)` 去掉 `closed_at IS NULL` 条件（改为取 `confirmed_at` 最新一条）；
  - 补测试：确认后 `submit/saveDraft/decide/askExpert/reviewDiagram/saveArbiterDiagram` 全部拒绝、`finalVersion` 仍可读。

---

## 02-P1-2 `saveArbiterDiagram` 缺少 CONFIRMED / 阶段校验，确认后仍可写入权威版本

- **级别**：P1（权限边界 / 数据污染）
- **位置**：`function/service/AdjudicationAppService.java:679-703`（对比同文件所有其它写接口：`decide` 715-717、`askExpert` 801-806、`reviewDiagram` 1065-1070、`unifiedCut` 1268-1273 都有 `CONFIRMED`/`inArbitrationStage` 守卫）
- **问题**：`saveArbiterDiagram` 只做 `authenticate(ARBITER)` + `arbiterTask` + `currentRound`，随后 `persistArbiterDiagram` 直接 `saveElements/saveRelations/saveDiagram(authoritative=true)`。
- **触发条件**：任务已 `CONFIRMED`，仲裁员调用 `POST /app/adjudication/arbiter-diagram`（`currentRound` 仍能返回那个未关闭的 STRUCTURED 轮，见 02-P1-1）。
- **影响**：
  - 违反 `SEC-07`（确认后只读）：确认后的任务还能被写入要素/关系/图示版本；
  - `findAuthoritativeDiagram(roundId)` 会返回这份新图示，`reviewDiagramData`/`resolvedDiagram` 展示的图示与 `final_version.diagram_id` 不一致；
  - 每次调用都会新建 `element_version + relation_version + annotation_diagram` 三行（`saveElements` 无幂等，`mysql/JdbcAnnotationRepository.java:225-239`），无上限增长。
- **建议修复**：补 `if (status == CONFIRMED) fail(CONFIRMED_READONLY)` 与 `inArbitrationStage` 校验；`persistArbiterDiagram` 改为“同一轮只保留一份”的 upsert（或先 `invalidate` 再写，并对相同内容做哈希幂等）。

---

## 02-P1-3 `decide` 不校验 conflictId 归属，两套冲突编号并存导致“裁定被静默丢弃 / 切分点可被注入”

- **级别**：P1
- **位置**：
  - `function/service/AdjudicationAppService.java:706-789`（`decide`：只校验 `conflictId` 非空，没有 `conflictBelongsToRound` 之类的校验；对比 `askExpert` 在 827-829 有该校验）
  - `function/service/AdjudicationAppService.java:1403-1469`（`mergedCutPoints` 直接解析 `conflictId.split("-")` 的 `i-<start>-<end>` 与 `result` 里的 `[s,e)`）
  - 两套编号产生点：`function/service/AdjudicationAppService.java:223-225`（`compare` 产出 `d1..dN`）、`277-299`（`conflicts` 产出 `d1..dN`）、`384-428`（`intervalConflicts` 产出 `i-start-end`）、`2531-2532`（关系行 `r-start-end-hash`）
- **问题**：
  1. `compare`/`conflicts`（旧通道，仍挂在 `AdjudicationController.java:47-64`，前端 `api/index.js` 也还导出）使用 `d1..dN` 作为冲突 id；门禁（`currentConflictIds`）与统一切分（`mergedCutPoints`）只认 `i-*/r-*`。用旧通道裁定产生的 `adjudication_decision` **永远不会被算作“已裁定”**，也不会参与最终版本合成（`FinalAnnotationComposer.kindOf` 对 `d*` 默认 ELEMENT，但 `targetStart/End` 为空 → `overlaps()` 恒 false）。
  2. `decide` 接受任意字符串：`conflictId="i-0-999999"` + `result="[0,999999)"` 会在 `mergedCutPoints` 里 `points.put(0)/put(999999)`，即**任意注入统一切分点**（`chosenEnd > max` 会被过滤，但 `chosenStart/chosenEnd` 在文档长度内的任意值都会被接受）。
- **真实数据证据**：`adjudication_decision` 中 `conflict_id` 分布：`i` 前缀 56 条，`d1..d4` 各 1 条；这 4 条的 `conflict_kind` 为 `NULL`，对区间门禁完全不可见。
- **影响**：仲裁员在某个入口点了“已裁定”，另一个入口仍显示未裁定，任务卡在 `CUTTING_PENDING`；最终版本漏掉这些裁定；统一切分可能被非冲突编号污染，后续所有标注员被迫使用错误的切分骨架。
- **建议修复**：
  - `decide` 增加 `conflictBelongsToRound(command.conflictId())` 硬校验（并且 `currentConflictIds` 无法计算时应拒绝而不是放行——`conflictBelongsToRound` 当前 `conflicts.isEmpty() || contains(...)` 的“空集放行”要给 `decide` 换成严格版）；
  - 下线 `compare`/`conflicts` 两个旧接口（或让它们内部改用 `intervalConflicts` 的 id），并对历史 `d*` 记录做一次性迁移/标记；
  - `mergedCutPoints` 只信任服务端计算出的冲突区间，不解析客户端可写的 `result` 文本。

---

## 02-P1-4 专家问题的 PENDING 匹配忽略 `roundId`，旧轮问题会永久阻塞新轮确认

- **级别**：P1
- **位置**：`function/service/AdjudicationAppService.java:2054-2074`（`pendingExpertConflictIds`：注释明确写“历史数据可能把 documentId 记成首篇文书，因此仅按冲突编号匹配”）；使用点 `2037-2050`（`arbitrationCheck`）、`2005-2013`（`documentStats`）
- **问题**：`findExpertQuestionsByTask(taskId, PENDING)` 返回该任务**所有轮次**的待回复问题，随后只按 `conflictId` 聚合。冲突编号是“区间坐标”形式（`i-0-5`），不同轮次/不同文书高度重复。于是：
  - 旧轮（已关闭）遗留的 PENDING 问题会命中当前轮同编号冲突 → `arbitrationCheck` 判 `expertPending>0` → `arbitrationReady=false` → `finalConfirmTask` 报“存在未裁定冲突 / 专家问题尚未回复”；
  - `replyExpert` 又被 `question.status()==PENDING` + `task.status()` 阶段校验限制（`945-968`），若该问题所属任务处于 `DRAFT/PUBLISHED`，**永远无法回复**（`replyExpert` 报“任务尚未进入裁定阶段”）。
- **真实数据证据**：`expert_question` 9 条中 2 条 `round_id IS NULL`，其中 `482071c4…`（`i-0-5`）属于 `DRAFT` 任务、`e26ece9c…`（`i-0-5`）属于 `PUBLISHED` 任务——这两条按现有逻辑既不能在专家收件箱看到（`findExpertQuestions` 用任务状态过滤），也不能被回复，但只要它们所属任务后续产生同编号冲突，就会成为永久阻塞项。
- **影响**：任务不可确认且没有操作入口（只能改库）。
- **建议修复**：`pendingExpertConflictIds` 必须带 `roundId`（`round.roundId()`）过滤，历史 `round_id IS NULL` 记录不再参与门禁；对历史问题提供“作废/撤回问题”接口（`QuestionStatus` 增加 `WITHDRAWN` 或复用 `UNANSWERABLE`）。

---

## 02-P1-5 一致度两套口径，页面展示值与门禁判定值不是同一个数

- **级别**：P1（口径错误 → 误导判断/流程阻断）
- **位置**：
  - 展示/区间口径：`function/service/AdjudicationAppService.java:443-455`（`result.agreement()` 来自 `DefaultIntervalRule`，按原子区间长度加权）
  - 门禁口径：`function/service/AdjudicationAppService.java:1339-1357`（`unifiedCut` 的 `highAgreement` 用 `pairAgreements()` → `AdjudicationRule.difference()`，即 `DefaultAdjudicationRule.difference()` 把整份提交 JSON 打平成 token 集合做 Dice 相似度，`rule/impl/DefaultAdjudicationRule.java:40-52`）
  - 另有一处 `maxAgreement`（437-440、452-454）只用于展示
- **问题**：
  1. 两个算法的输入粒度完全不同：区间算法按“原文区间 × 类型 × 边界”算；token 算法把 `segments/relations/diagram` 的所有字符串（含节点坐标、临时 id、`type` 空串）打平后做集合相似度。二者在真实数据上必然不同，且 token 算法会被图示坐标/临时 id 大幅拉低。
  2. `IntervalConflictList.agreement` 与 `allPairsAboveEighty` 同页展示，但 `unifiedCut` 会**重新计算** `pairAgreements(validSubmissions)`；如果 `intervalConflicts` 传了 `annotatorIds` 过滤（`selectSubmissions`），两边的“对集合”不同，页面说“全部 >80%”，`unifiedCut` 可能说“还有未裁定冲突”。
  3. 只有 1 份提交时 `DefaultIntervalRule.analyze` 返回 `agreement=0, difference=0, blocks=[]`，页面显示“一致度 0%、无冲突”，而 `unifiedCut` 的 `highAgreement=false` 且冲突集为空 → 直接放行——同页三个结论互相矛盾。
- **影响**：仲裁员无法根据页面数字判断“能否一键确认统一切分”；测试与验收也无法给出稳定预期。
- **建议修复**：统一为一种算法（建议区间口径，且 token 口径只保留给“差异明细”）；`IntervalConflictList` 直接复用服务端算好的 pair 集合与门禁结果，不再让前端/另一个接口重算；1 份提交时明确返回 `null`/`N/A` 而不是 0。

---

## 02-P2-1 `conflicts`（旧通道）口径与门禁不一致

- **级别**：P2
- **位置**：`function/service/AdjudicationAppService.java:243-310`
- **问题**：
  1. 没有 `inArbitrationStage` 校验（`compare` 在 194-196 有，`conflicts` 没有）；
  2. 用 `findSubmissionsByRound(roundId, null)` 的**原始列表**（含任何状态）取前两条，而门禁 `currentConflictIds` 用 `validSubmissions()` 过滤 `SUBMITTED/LOCKED`；
  3. `findByAnnotator`（2428-2436）返回列表中的第一条，而不是按 `submitted_at` 取最新。
- **影响**：同一任务在 `conflicts` 与 `intervalConflicts` 两个页面上“冲突数/已裁定数”不同；历史 `RETURNED` 记录会参与比对。
- **建议修复**：随 02-P1-3 一起下线该通道；若必须保留，统一改用 `validSubmissions` + 最新提交。

## 02-P2-2 `finalConfirm(command.documentId)` 忽略文书，实际是“任务级确认”

- **级别**：P2（语义/权限）
- **位置**：`function/service/AdjudicationAppService.java:1217-1233`
- **问题**：`FinalConfirmCommand` 带 `documentId`，但 `finalConfirm` 直接转调 `finalConfirmTask(new FinalConfirmTaskCommand(taskId))`，把任务下**所有**文书一起确认。
- **影响**：多文书任务（教学场景）中，仲裁员以为只确认了当前文书，实际 `CONFIRMED` 了整任务；`FinalView` 若按 documentId 展示会立刻“已确认”。
- **建议修复**：要么 `finalConfirm` 里校验 `documentId` 必须等于唯一文书（单文书任务），要么实现真正的逐文书确认（任务状态在全部文书完成后才 CONFIRMED）。

## 02-P2-3 `documentReadiness` 的无条件阻塞项与 `finalVersionExists` 回退

- **级别**：P2
- **位置**：`function/service/AdjudicationAppService.java:1896-1957`、`2111-2120`
- **问题**：
  1. `if (submissions.isEmpty()) blockers.add("本轮没有提交")`（1902-1904）对任何 workflow 都无条件加；对 `structuredRequired=false` 的流程（当前模板均不产生，但 `TaskWorkflow` 允许字段存在）会永久阻塞。
  2. `finalVersionExists` 在按 round 查不到时会回退到“该任务该文书任意 open 轮的 FINAL”——重开后新轮会因旧轮产物被判为“已有最终版本”，`finalVersionReady` 失去意义（虽然该 blocker 被 `prerequisiteBlockers` 过滤，不影响放行，但展示误导）。
  3. `prerequisiteBlockers` 用中文常量字符串匹配过滤（1984-1988），与 blocker 文本强耦合，改文案即失效。
- **建议修复**：blocker 改为枚举/错误码；`finalVersionExists` 严格按当前 roundId 判断。

## 02-P2-4 最终版本有两条生成路径，产物不变量不同（真实数据已分裂）

- **级别**：P2
- **位置**：`function/service/AdjudicationAppService.java:2150-2203`（`saveFinalVersion`：`FinalAnnotationComposer` 合成，图示 author_role=ARBITER/authoritative=true）、`2205-2288`（`saveFinalVersionLegacy`：可能直接引用某标注员的 diagram，authoritative=false）
- **问题**：`compose` 返回 null 时静默降级到 legacy；legacy 里 `decisionWinner()` 靠 `method.contains(标注员姓名)` 数票（2123-2144），姓名重复/改名即失效。两条路径产出的 `final_version` 语义不同（是否重新生成 element/relation/diagram、图示是否权威）。
- **真实数据证据**：`final_version` join `annotation_diagram` 后，19 条中有多条 `author_role='ANNOTATOR' AND authoritative=0`，即最终版本引用的是标注员原始图示而非合成结果。
- **影响**：同样的“已确认”任务，最终数据有的来自合成、有的来自“整份复制某人”；导出与图示对比时无法解释差异。
- **建议修复**：删除 legacy 路径（或改为“显式失败 + 提示数据异常”），`decisionWinner` 改为基于 `selectedAnnotatorId` 而不是姓名字符串。

## 02-P2-5 `decide` 用自由文本判定“是否生效”

- **级别**：P2（脆弱设计，可能造成永久阻塞）
- **位置**：`function/service/AdjudicationAppService.java:1791-1799`（`effectiveDecision`：`method.contains("专家") || result.contains("专家")` 即视为“未裁定”）；重复实现于 `FinalAnnotationComposer.effective`（`FinalAnnotationComposer.java:269-275`）与 `DefaultAdjudicationRule.expertSuspended`（`DefaultAdjudicationRule.java:183-189`）
- **问题**：仲裁员在“裁定方式/结果”里写“参考专家意见”之类文本，会被判定为“挂起未裁定”，`arbitrationCheck` 永远 `undecided>0` → 任务无法确认；三处实现细节还不完全一致（一处看 `result()==null`、一处看 `isBlank`），存在漂移风险。
- **建议修复**：用结构化字段（`conflict_kind`/`status` 或新增 `suspended` 列）表达“挂起待专家”，自由文本只用于展示；三处重复实现收敛到 `DefaultAdjudicationRule` 一处。

## 02-P2-6 `progress` 每次请求都全量重算区间比对（性能与口径耦合）

- **级别**：P2
- **位置**：`function/service/TaskAppService.java:567-578` → `AdjudicationAppService.documentStats`（1991-2018）→ `currentConflictIds`（1725-1763）→ `DefaultIntervalRule.analyze` + `relationConflicts`
- **问题**：任务进度页每刷新一次，都会对**每篇文书**重建原子区间、逐区间做 O(n²) 两两匹配，再额外算关系冲突；没有任何缓存或持久化。
- **影响**：文书长/标注员多时进度页面明显变慢；同一份数据在不同时间点因“提交是否已落库”不同而给出不同冲突数（与 01-P1-2 的竞态叠加）。
- **建议修复**：把冲突集落库（按 round + 提交版本号缓存），或至少在 `progress` 里复用 `final-readiness` 的同一份计算结果。
