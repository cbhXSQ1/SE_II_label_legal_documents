# 03 图示审查 / 专家问题 / 通知 / 只读权限边界

涉及文件：
- `function/service/AdjudicationAppService.java`（图示审查、专家问答、通知）
- `function/support/ExpertQuestionDraftFactory.java`、`ExpertQuestionReadModel.java`
- `function/service/NotificationAppService.java`、`function/event/NotificationEventListener.java`
- `function/support/AllowedActionResolver.java`、`AuthActionTemplate.java`
- `rule/impl/DefaultNotificationService.java`

---

## 03-P0-1 图示审查“不通过”之后没有任何可执行回退路径

- **级别**：P0（主流程功能断裂）
- **位置**：`function/service/AdjudicationAppService.java:1103-1132`（审查不通过只发通知）；`function/service/AnnotationAppService.java:199-203`（`saveDraft` 被“本轮已经提交”挡住）、`331-349`（`submit` 撞 `uq_current_submission`）；`legal-data-api/.../AnnotationRepository.java:77` + `mysql/JdbcAnnotationRepository.java:164-180`（`updateSubmissionStatus` 生产零调用）
- **问题**：`reviewDiagram` 判 `passed=false` 时只做两件事：写 `diagram_review`、发 `DIAGRAM_RETURNED` 通知（文案里直接给 `/annotate?taskId=...` 让标注员去改）。但数据层没有把提交置为“已退回”：
  - `SubmissionStatus` 只有 `SUBMITTED` 被写入过（全库 174 条全是 SUBMITTED），`RETURNED/REOPENED/DRAFT` 从未写入；
  - `annotation_submission.uq_current_submission(round_id, annotator_id, active_slot)` 生成列 `active_slot = status in ('SUBMITTED','LOCKED')`，所以同一轮同一人只有一条有效提交；
  - 因此标注员点开通知进入标注页后：`saveDraft` → “本轮已经提交”；`submit` → 唯一键冲突 → “本轮已经提交”。
- **触发条件**：仲裁员对任一结构化轮的图示点“不通过”（这是 `FR-DIAG-11` 的正常业务动作）。
- **影响**：标注员“改不了”，仲裁员“不能再审出通过以外的结论”，任务无法最终确认。唯一出路是 manager 在任务列表点“重开本轮”，而这会关闭整轮、要求**所有**标注员重做，且旧轮的切分/裁定成果全部降级为历史。验收时一旦演示“图示退回”，流程就地卡死。
- **建议修复**：
  1. `reviewDiagram(passed=false)` 时，把该轮所有有效提交 `updateSubmissionStatus(..., RETURNED, reason, "图示审查退回")`，解除 `active_slot`；
  2. 任务状态增加/复用 `REOPENED`（或新增 `DIAGRAM_REJECTED`），允许 `saveDraft/submit` 覆盖；
  3. `advanceIfAllSubmitted` 与 `progress` 把 `RETURNED` 视为未提交；
  4. `load` 在 `RETURNED` 时把 `submitted` 置 false 并回显 `return_reason`；
  5. 补一条 e2e：提交 → 审查不通过 → 修改 → 重新提交 → 审查通过 → 最终确认。

---

## 03-P1-1 图示审查记录不按轮次/不按最终产物绑定，重开后旧“通过”仍然放行

- **级别**：P1（门禁绕过）
- **位置**：`function/service/AdjudicationAppService.java:1943-1953`（`documentReadiness` 用 `findDiagramReviews(taskId, documentId)` + `latestReview`）、`2085-2096`（`latestReview` 按 `reviewedAt` 取全任务最新）、`mysql/JdbcAdjudicationRepository.java:272-286`（`findDiagramReviews` 只有 task+document 条件，无 round 条件）
- **问题**：
  1. 审查记录不带 `round_id`，`latestReview` 取的是“该任务该文书历史上最后一条审查”，与当前轮无关；
  2. `reviewDiagram` 审查的是**当前轮里某个 diagramId**（可能是标注员自己提交的图示，`resolveDiagramByRound` 回退到任意一张），而 `saveFinalVersion` 会用 `FinalAnnotationComposer` **重新生成**一张图示（`AdjudicationAppService.java:2184-2194`），这张新图示从未被审查。
- **触发条件**：
  - 场景 A：审查通过 → manager `reopen` 结构化轮 → 标注员重新提交（图示已变）→ 不做新审查 → `final-readiness` 仍显示“图示审查通过”，可直接最终确认；
  - 场景 B：审查通过的是标注员 A 的图示，最终版本采用合成图示，二者节点/边不同。
- **影响**：“图示审查通过”这一门禁无法保证最终产物被审查过；`FR-DIAG` 的验收点在重开场景下失效。
- **建议修复**：`diagram_review` 增加 `round_id`（并回填历史数据），`documentReadiness` 只认当前轮的审查；`saveFinalVersion` 生成图示后重新登记一次“审查对象”，或在最终确认时强制校验“被审查的 diagram_id == final_version.diagram_id”。

---

## 03-P1-2 `reviewDiagramData` 在未选择身份的多身份会话下 NPE（500）

- **级别**：P1（可用性/健壮性）
- **位置**：`function/service/AdjudicationAppService.java:550-568`（第 562-565 行 `auth.actor().user().identity().name()`）
- **问题**：`authenticate(credential, null, null)` 允许 `identity == null`（多身份账号登录后未 `select` 时 `LoginUser.identity` 为 null，见 `AuthAppService.java:81-84`）。参与方判定链是 `publisher || arbiter || annotator || "ADMIN".equals(identity.name()) || ...`，前三个都不满足时直接解引用 null → `NullPointerException` → `GlobalExceptionHandler` 兜底成“系统繁忙”。
- **触发条件**：一个拥有多种身份（如 TASK_MANAGER + TEACHER + ADMIN）的账号登录后不选身份，直接访问 `/app/adjudication/review-diagram?taskId=...`（非本人任务）。
- **影响**：返回 500 语义错误，而不是“请先选择身份”；日志里是无意义的空指针。
- **建议修复**：`identity` 为空时统一返回“请先选择进入身份”；把参与方判定抽成 `TaskAccessPolicy` 统一实现并做空安全。

---

## 03-P1-3 只读权限矩阵在“允许动作”与“实际接口”之间不一致

- **级别**：P1（越权/漏权）
- **位置**：
  - `function/support/AllowedActionResolver.java:51-55`：`CONFIRMED` 下 `TASK_MANAGER/ANNOTATOR/ARBITER/ADMIN` 都拿到“查看最终版本”
  - `function/service/AdjudicationAppService.java:1184-1186` + `2814-2821`：`finalVersion` 只允许 ARBITER/TASK_MANAGER/ANNOTATOR（`involvedInTask` 的 `default -> false`），**ADMIN 与 EXPERT 被拒**
  - `function/service/AdjudicationAppService.java:1136-1171`：`diagramReviews` 允许 ADMIN，但**不允许 EXPERT**（而 EXPERT 在 `reviewDiagramData` 里是被允许的）
  - `function/service/AdjudicationAppService.java:485-545`（`resolvedDiagram`）与 `605-641`（`submissionDiagrams`）：只允许 ARBITER，任务管理者无法查看合成图示
  - `function/service/AnnotationAppService.java:118-126`：`load` 允许 ADMIN 只读所有任务
- **问题**：同一批数据（最终版本、合成图示、审查记录）在 5 个接口上有 5 套不同的主体集合，`allowedActions` 还把 ADMIN 明确告知“可以查看最终版本”。
- **触发条件**：ADMIN 按 `allowedActions` 指引打开最终版本 → “当前身份不能查看最终版本”；EXPERT 在专家问题里点进图示 → 403；任务管理者想复核合成图示 → 403。
- **影响**：功能对外承诺与实际行为不符；同时 `reviewDiagramData` 对 ADMIN 放行、`diagramReviews` 不放行 EXPERT，形成“看得到图、看不到审查结论”的割裂。
- **建议修复**：抽出统一的 `TaskDataAccessPolicy.canRead(task, account, identity, dataKind)`，`allowedActions` 由同一策略生成，避免两处各写一份。

---

## 03-P2-1 `askExpert` 在保存问题前就写入仲裁图示（写放大 + 静默改权威图示）

- **级别**：P2
- **位置**：`function/service/AdjudicationAppService.java:836-852`（先 `persistArbiterDiagram`，再 `saveExpertQuestion`）、`643-677`（`persistArbiterDiagram` 每次新建 element+relation+diagram，authoritative=true，不 invalidate 旧记录）
- **问题**：
  1. 幂等命中（已有 PENDING 问题，831-835）时**不会**走到写图示，但首次提交会因为并发/唯一键失败而重试时，图示已经被写过一次；
  2. `saveDiagram` 直接置 `authoritative=1` 而不把同轮旧记录置 0，导致同轮多条 authoritative（真实库中 `round_id='r2'` 有 5 条 authoritative=1），`findAuthoritativeDiagram` 靠 `version DESC, created_at DESC` 取最新，语义上“谁是权威”只能靠时间猜。
- **影响**：版本链膨胀；最终版本/专家页看到的图示可能不是某次审查/裁定对应的那份。
- **建议修复**：`persistArbiterDiagram` 与 `decide` 里统一“先 `invalidateAuthoritativeDiagrams(round)` 再保存”的顺序（当前 `decide` 是保存裁定后 invalidate，`askExpert` 完全不 invalidate）；对相同 `layout` 做哈希幂等。

## 03-P2-2 `replyExpert` 的专家图示可能被静默丢弃

- **级别**：P2
- **位置**：`function/service/AdjudicationAppService.java:986, 996-1013`
- **问题**：`saveExpertDiagram` 只在“当前轮已存在 authoritative 图示且其 `relationVersionId` 非空”时才保存专家图示；否则直接 return，接口仍返回成功。专家在弹窗里画的图可能完全没落库。
- **影响**：专家以为提交了图示，最终版本仍用仲裁员图示；事后无法追溯。
- **建议修复**：无法保存时返回明确提示（或先由服务端基于当前提交合成一份基准图示再叠加专家修改）；保存后同样做 authoritative 切换。

## 03-P2-3 专家问题/收件箱的状态与阶段不一致

- **级别**：P2
- **位置**：`mysql/JdbcAdjudicationRepository.java:181-194`（收件箱按任务状态过滤，包含 `CONFIRMED`）；`function/service/AdjudicationAppService.java:945-968`（`replyExpert` 对 `CONFIRMED` 与“非裁定阶段”直接拒绝）
- **问题**：`CONFIRMED` 任务的 PENDING 问题会出现在专家收件箱里，但点进去回复必然失败；`DRAFT/PUBLISHED` 任务的 PENDING 问题则既不显示也无法回复（见 02-P1-4 的真实数据）。
- **影响**：专家端出现“永远处理不掉的待办”，且没有撤回/作废入口。
- **建议修复**：收件箱过滤条件与 `replyExpert` 的可回复条件保持同一函数；增加“撤回问题/作废问题”动作。

## 03-P2-4 `askExpert` 的冲突归属校验在“无法计算冲突”时放行

- **级别**：P2
- **位置**：`function/service/AdjudicationAppService.java:867-879`（`conflictBelongsToRound`：`conflicts.isEmpty() || conflicts.contains(id)`）
- **问题**：当本轮提交不足 2 份、或区间解析抛异常时 `conflicts` 为空，任何 `conflictId` 都被接受，于是可以给不存在的冲突建 PENDING 问题（进而占用 `uk_expert_question_pending` 的唯一槽位）。
- **建议修复**：区分“无法计算”与“无冲突”：无法计算时拒绝提问并提示“本轮标注尚未完成”；只有确实计算成功且集合为空时才允许（或干脆要求至少 2 份有效提交）。

## 03-P2-5 通知链路：AFTER_COMMIT 与事务内直写混用；邮件是假实现

- **级别**：P2
- **位置**：`function/event/NotificationEventListener.java:25-49`（`@TransactionalEventListener(AFTER_COMMIT)`，异常吞掉）；`function/service/AdjudicationAppService.java:1015-1053`（`notifyExpertReply` 在事务内直接 `notificationService.sendInApp`）；`rule/impl/DefaultNotificationService.java:24-27`（`sendMail` 直接 `return receiver != null && !receiver.isBlank()`）；`function/event/DomainNotificationEvent.java`（所有调用点 `sendMail=false`）
- **问题**：
  1. 绝大多数通知走事件（提交后派发、失败只记日志），只有“专家回复”走事务内直写：若该通知插入失败被 catch，事务照常提交（通知丢失）；若事务回滚，通知也一起回滚（与事件语义相反）。两种失败模型并存，难以推理。
  2. `sendMail` 永远返回 true 且不发送任何邮件；本模块内 4 个 `DomainNotificationEvent` 调用点全部传 `sendMail=false`（`TaskAppService.java:795,807`、`AdjudicationAppService.java:1851,3127`），只有 `AdminAppService.java:203` 传 `true` → 审批结果通知会“声明要发邮件”，实际被这个假实现吞掉，日志/测试都显示成功。邮件能力整体是死代码且会误导。
  3. `notifyPublished` 的接收者列表未去重（`TaskAppService.java:788-799`），同一账号既是标注员又是仲裁员时会收到两条相同通知。
- **建议修复**：统一走 `DomainNotificationEvent`（含专家回复），事件内不再直接写库；`sendMail` 未实现就显式返回 false 或抛 `UnsupportedOperationException` 并从配置层关闭；接收者 `distinct()`。

## 03-P2-6 `markRead` 之外没有任何“未读数/批量已读”，通知无深链字段

- **级别**：P2（功能残缺/文案耦合）
- **位置**：`function/service/NotificationAppService.java:28-52`；多处通知文案里拼 `定位：/arbiter/decide?taskId=...`（如 `AdjudicationAppService.java:1042-1047`、`TaskAppService.java:797-806`）
- **问题**：通知只有 `id/receiver/content/type/read`，没有 `taskId/roundId/conflictId` 结构化字段，深链靠中文文案 + 正则解析；`list` 也不返回未读数。
- **影响**：前端只能解析字符串；文案一改深链失效；通知页无法做“全部已读/按任务聚合”。
- **建议修复**：`inbox_notification` 增加 `biz_type/biz_id/params(JSON)`，前端按结构化字段跳转。
