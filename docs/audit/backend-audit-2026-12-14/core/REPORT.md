# 标注/轮次/裁定/最终确认 后端审计报告（core）

审计范围：标注任务、轮次、提交、切分、结构化标注、裁定、最终确认、图示、专家问题、通知相关的 controller / service / dto / support。
审计方式：只读阅读源码 + 只读查询 `legal_test` 真实数据；**未修改任何源码与数据库数据**。

模块明细（按模块拆分，含触发条件与修复建议）：

- [01-task-round-submission.md](./01-task-round-submission.md) — 任务生命周期、轮次、草稿/提交、切分与结构化校验
- [02-adjudication-final.md](./02-adjudication-final.md) — 比对/裁定/统一切分/最终确认/统计口径
- [03-diagram-expert-notification.md](./03-diagram-expert-notification.md) — 图示审查、专家问题、通知、权限边界
- [04-redundancy-architecture.md](./04-redundancy-architecture.md) — 冗余/死代码/职责混杂/兼容层清单

代码路径约定：`function/...` = `backend/legal-function/src/main/java/com/seii/legal/function/...`，`rule/...` = `backend/legal-rule-impl/...`，`mysql/...` = `backend/legal-data-mysql/...`。

---

## 0. 结论摘要

整条链路（DRAFT → PUBLISHED → CUTTING_PENDING → CUTTING_CONFIRMED → STRUCTURED_PENDING → CONFIRMED）**主路径能跑通**，`RoundPolicy` 的引入确实统一了大部分“当前轮次”判定。但审计发现 2 个 P0、11 个 P1 级真实缺陷，集中在：

1. **状态机闭环有断点**：图示审查退回后标注员无法重提；并发提交时任务状态可能永久停在 PUBLISHED（只能靠管理员重开轮次救）。
2. **`update` 接口绕过了 `create` 的全部校验**：可以把已发布任务的标注员砍到 1 人、把仲裁员换成无 ARBITER 角色的账号，直接击穿“仲裁必须双人”的业务前提。
3. **CONFIRMED 的只读边界不完整**：`saveArbiterDiagram` 在已确认任务上仍可继续写入权威图示；同时“确认后关闭轮次”只写在注释里，真实库里 19 个 CONFIRMED 任务全部残留 open 轮次，导致最终版本读取隐式依赖“轮次永不关闭”。
4. **裁定存在两套冲突编号体系**（`d1..dN` 与 `i-start-end`/`r-...`），`decide` 不校验 conflictId 归属，导致裁定记录可以被静默丢弃，甚至可以向统一切分注入任意切分点。真实库中已存在 4 条 `d1..d4` 的“孤儿裁定”。
5. **统计口径分裂**：一致度有两套算法（interval 长度加权 vs. 全文 token Dice），同页展示的 `agreement` 与门禁使用的 `>80%` 不是同一个数；`progress.confirmedCount` 与 `confirmedDocumentCount` 语义也不同源，`TaskProgressView` 注释还明确写“含义一致”，与实现相反。

### 最严重 8 条（详细见各模块文件）

编号规则：`<模块文件序号>-<级别>-<序号>`，例如 `03-P0-1` = `03-diagram-expert-notification.md` 里第 1 个 P0。

| # | 编号 | 级别 | 位置 | 一句话 |
|---|------|------|------|--------|
| 1 | 03-P0-1 | P0 | `function/service/AdjudicationAppService.java:1125-1132` + `function/service/AnnotationAppService.java:199-203,232-378` | 图示审查“不通过”后标注员无路可走：submit 被唯一键挡住、saveDraft 被“本轮已经提交”挡住，`SubmissionStatus.RETURNED/REOPENED` 全链路未实现 |
| 2 | 01-P0-1 | P0 | `function/service/TaskAppService.java:276-317` | `update` 不复用 `create` 的校验：可把 annotatorIds 砍到 1（仍 `arbitrationRequired=true`）、把 arbiterId 改成无角色/不存在账号，任务从此无法裁定 |
| 3 | 01-P1-1 | P1 | `function/service/AnnotationAppService.java:344-372` | `submit` 在已写入 submission 后 catch `DataConflictException` 并 `return AppResult.fail(...)`，事务照样提交 → “有提交、无切分/要素/图示”的半成品；同 requestId 重试还会走幂等分支直接返回成功（当前触发概率低，但一旦发生不可恢复） |
| 4 | 01-P1-2 | P1 | `function/service/AnnotationAppService.java:384-417` | 两名标注员并发提交时各自只看得到自己的提交，`advanceIfAllSubmitted` 都不推进 → 任务停在 PUBLISHED；之后 unifiedCut 报“尚未进入裁定阶段”、再提交报“本轮已经提交”，形成死锁 |
| 5 | 02-P1-1 | P1 | `function/service/AdjudicationAppService.java:1801-1857`（未调用 `TaskLifecycleService.closeAllRounds`）；`mysql/JdbcAdjudicationRepository.java:316-322` | 最终确认后不关闭 open 轮次（真实库 19/19 CONFIRMED 任务残留 open STRUCTURED 轮），而 `findFinalVersion`/`finalVersion`/`resolvedDiagram` 又都靠 `closed_at IS NULL` 定位当前轮 → 一旦按注释关闭轮次，最终版本读取立刻全挂 |
| 6 | 02-P1-2 | P1 | `function/service/AdjudicationAppService.java:679-703` | `saveArbiterDiagram` 没有 CONFIRMED / 阶段校验，已确认任务仍可写入新的权威图示与要素/关系版本（破坏 SEC-07 只读边界，且与 final_version 指向的图示不一致） |
| 7 | 02-P1-3 | P1 | `function/service/AdjudicationAppService.java:706-789, 1345-1357, 1403-1469` | `decide` 不校验 conflictId 属于当前轮次的冲突集合：用旧 `/compare` 页的 `d1..dN` 裁定永远不满足门禁（库里已有 4 条），伪造 `i-0-999999` 还能通过 `mergedCutPoints` 往统一切分里插任意切分点 |
| 8 | 02-P1-4 | P1 | `function/service/AdjudicationAppService.java:2054-2074` | `pendingExpertConflictIds` 只按 `conflictId` 匹配、忽略 `roundId`（库里已有 2 条 `round_id IS NULL` 的历史问题），旧轮/未进入裁定阶段任务的 PENDING 问题会把同一编号的新冲突**永久**阻塞在最终确认 |

补充（同样严重，位次 9-10）：
- `02-P1-5`（一致度双口径）`function/service/AdjudicationAppService.java:2005-2013` + `DefaultIntervalRule`：只有 1 份提交时 `agreement=0`、`blocks=[]`，页面显示“一致度 0% / 无冲突”，与门禁结论相反。
- `01-P1-3`（换文书）`function/service/TaskAppService.java:290-306`：已发布任务可通过 API 换文书（`documentIds`），但只在 DRAFT 时 `syncDraftRounds`；换完后任务没有任何轮次，所有参与者被锁死，且旧提交/裁定仍指向旧文书。

---

## 1. 审计方法与真实数据核对

只读查询（`mysql -uroot -D legal_test`，未写入）：

```sql
SELECT status, COUNT(*) FROM annotation_task GROUP BY status;
-- CONFIRMED 19 / PUBLISHED 28 / CUTTING_CONFIRMED 26 / CUTTING_PENDING 11 / REOPENED 2 / DRAFT 2 / WITHDRAWN 2

SELECT t.task_id, r.round_type, r.closed_at IS NULL openr, ...
FROM annotation_task t JOIN task_round r ON r.task_id=t.task_id WHERE t.status='CONFIRMED';
-- 19/19：CUTTING 轮已关闭，STRUCTURED 轮 closed_at IS NULL（确认后轮次未关闭）

SELECT SUBSTRING_INDEX(conflict_id,'-',1) kind, COUNT(*) FROM adjudication_decision GROUP BY kind;
-- i:56 / d1:1 / d2:1 / d3:1 / d4:1   ← 两套编号体系并存，4 条 d* 裁定对门禁不可见

SELECT conflict_kind, COUNT(*) FROM adjudication_decision GROUP BY conflict_kind;
-- ELEMENT 40 / CUTTING 16 / NULL 4（NULL 即 d* 旧记录）

SELECT question_id, round_id, conflict_id, status FROM expert_question;
-- 9 条中有 2 条 round_id IS NULL、2 条挂在 DRAFT/PUBLISHED 任务上（永远无法回复）

SELECT f.final_version_id, d.author_role, d.authoritative FROM final_version f
JOIN annotation_diagram d ON d.diagram_id=f.diagram_id WHERE d.authoritative=0;
-- 10+ 条：最终版本引用的图示仍是 ANNOTATOR 角色且 authoritative=0（legacy 生成路径）
```

Schema 关键约束（决定了很多并发/幂等行为）：

- `annotation_submission.uq_current_submission(round_id, annotator_id, active_slot)`，`active_slot` 是 `status in ('SUBMITTED','LOCKED')` 的生成列 → 同一轮同人只能有一条有效提交。
- `task_round.uq_round_open(task_id, document_id, round_type, open_slot)` → 同一 (任务,文书,类型) 只能有一个 open 轮。
- `adjudication_decision.uq_decision_round_conflict(round_id, conflict_id)`。
- `expert_question.uk_expert_question_pending = round_id/conflict_id (仅 PENDING)`。
- `final_version` 唯一键 `(round_id, version_type)`。

测试覆盖情况：`AdjudicationAppServiceTest` / `AnnotationAppServiceTest` / `TaskAppServiceTest` 覆盖了顺序执行的主路径与大部分“重复裁定/已确认只读/幂等”分支，但**没有任何测试覆盖**：并发提交、确认后轮次状态、图示退回后重提、`update` 的入参校验、两套 conflictId 的互操作。

---

## 2. 状态机现状（供对照）

`TaskStatus` 实际可达迁移（`DefaultTaskRule.nextStatus` + `submitStatus`）：

```
DRAFT --publish--> PUBLISHED / CUTTING_CONFIRMED(DIRECT_STRUCTURED)
PUBLISHED --submit(CUTTING)--> CUTTING_PENDING
CUTTING_PENDING --decide+unifiedCut(全裁定/免仲裁)--> CUTTING_CONFIRMED   [advanceStage 同时开 STRUCTURED 轮]
CUTTING_CONFIRMED --submit(STRUCTURED)--> STRUCTURED_PENDING
STRUCTURED_PENDING --finalConfirmTask--> CONFIRMED
{PUBLISHED, CUTTING_PENDING, CUTTING_CONFIRMED, STRUCTURED_PENDING} --reopen--> REOPENED
REOPENED --submit(按轮次类型)--> CUTTING_PENDING | STRUCTURED_PENDING
PUBLISHED --withdraw--> WITHDRAWN --publish--> PUBLISHED
```

与实现不一致的 3 处：

1. `CONFIRMED` 没有任何“收尾”动作（不开/关轮次、不锁提交），只靠各接口各自判断状态。
2. `REOPENED` 只在 `reopen` 里设置，`DefaultTaskRule.RETURN`（→ REOPENED）与 `SubmissionStatus.RETURNED/REOPENED/DRAFT` 从未被生产代码写入。
3. `TaskLifecycleService.closeAllRounds` 的注释写“撤回/最终确认：关闭全部 open 轮”，实际只有 `withdraw` 调用（`TaskAppService.java:351`），确认路径未调用。

---

## 3. 建议的修复优先级

1. 先修 `03-P0-1`（图示退回闭环）与 `01-P0-1`（`update` 校验），它们直接决定验收流程能否走完。
2. 再修 `01-P1-1` / `01-P1-2`（submit 事务边界 + 并发推进），这两条会制造不可恢复的脏状态，且现场很难解释。
3. 然后收敛裁定编号（`02-P1-3`）与专家问题匹配（`02-P1-4`），这两条是“裁定做了但系统不认”的根因。
4. 最后做一次“确认=收尾”的统一改造（`02-P1-1` / `02-P1-2`）：`finalConfirmTask` 里补 `closeAllRounds` + 把 `findFinalVersion*` 改为按 roundId 精确读取，可一并消掉 `authoritative`/`closed_at` 的隐式依赖。
