# 教学域 / 导出再导入 / 导入预览 / 统计 后端审计报告

- **审计范围**：教学域（教师/学生、知识点、学习材料、题目、练习、作答、批改、班级、针对性练习）、导出（EXP-01…03）、班级名单导入预览（TA-01/02）、学习统计与班级/知识点统计口径。
- **审计方式**：只读阅读 controller / service / dto / rule / repository / schema / 测试；只读查询 MySQL `legal_test`（`root`，未执行任何写操作）。**未修改任何源码与数据库数据**。
- **代码路径约定**：`function/...` = `backend/legal-function/src/main/java/com/seii/legal/function/...`；`rule/...` = `backend/legal-rule-impl/src/main/java/com/seii/legal/rule/impl/...`；`mysql/...` = `backend/legal-data-mysql/src/main/java/com/seii/legal/data/mysql/...`；`common/...` = `backend/legal-common/src/main/java/com/seii/legal/common/...`。
- **审计基线**：`HEAD = 22398d65120ebfe2b905e0ea455d48b8b87bf920` + 工作区未提交改动；审计期间另一个会话在 **18:36** 修改了 `TeacherAppService` / `ExportAppService` / `TaskAppService`（新增 `DocumentUsagePolicy`、文件上传者归属校验）。本报告结论均为 **18:40 之后按工作区当前内容复核**，行号对应当前工作区。审计中已把"审计期间刚修掉"的点单列为"已确认非问题/已修复"。
- **数据库快照**：`teaching_class=7`、`class_membership=11`、`knowledge_point=10`、`teaching_question=16`、`question_version=20`、`exercise=17`、`exercise_answer=16`、`exercise_answer_item=21`、`learning_material=3`、`learning_record=2`、`export_record=4`、`import_fingerprint=1`、`class_import=8`、`import_preview=0`。

---

## 0. 结论摘要

本域**未发现 P0**（没有发现可直接越权改分/删数据/绕过登录的入口；已知 SEC-12 型"归属校验短路"已在当前代码中改为正向判断）。但存在 **11 个 P1**（其中 EXP-02 在审计期间已部分修复），主要集中在四类：

1. **评分结果不可信**：教师最终评分只改"总分"，不改逐题分与知识点统计；同一作答的 `answer.score` 与逐题均值在真实库中 16 条有 4 条不一致；自动比对失败按 0 分进入统计；未知题型/非法标准答案静默判 0 且不进入"待批改"。
2. **统计口径分裂**：班级"平均分"按**提交次数**平均（重做会拉低），"练习次数"与"提交次数"是同一个数；知识点"最好成绩"在同一个页面同时使用"整卷分"与"单题分"两套口径；下架练习、待批改 0 分被计入薄弱判定。
3. **状态机/一致性断点**：删除题目后练习仍包含该题并继续判分；已发布练习可被换题/清空题目；撤回后重新发布沿用旧 `published_at` 且保留 `answers_published`（可能导致重新发布后学生无法提交）。
4. **导出/导入边界**：多文书任务只导出第一份文书的最终版本，但 manifest 声明全部文书；班级名单预览把"教师工号未匹配"的行标为可导入，实际导入后生成**无负责教师**的孤儿班级（真实库已存在 1 个）。

### 最严重 8 条（详见正文）

| # | 编号 | 级别 | 位置 | 一句话 |
|---|------|------|------|--------|
| 1 | TCH-02 | P1 | `function/service/StudentAppService.java:381-390` + `mysql/JdbcTeachingRepository.java:405-409` | 同一 `requestId` 重放会把**已批改的分数/逐题分/用时**覆盖成新算的自动分（教师成绩丢失） |
| 2 | TCH-03 | P1 | `function/service/TeacherAppService.java:1104-1110`、`:1151-1159`；`mysql/JdbcTeachingRepository.java:492-509` | 教师评分只写 `answer.score` 不写逐题分；逐题分/知识点统计永远停留在自动比对分 |
| 3 | TCH-01 | P1 | `function/service/TeacherAppService.java:516-545`；`function/service/StudentAppService.java:674-690` | "删除题目"只打 `DELETED` 标记，练习仍包含该题，学生继续作答并被判分（与前端"删除后任务不再包含此题"承诺相反） |
| 4 | STA-01 | P1 | `function/service/TeacherAppService.java:835-873`；`mysql/JdbcTeachingRepository.java:573-595` | 班级"平均分"按**提交次数**平均、`practiceCount` 与 `submittedCount` 重复统计；真实数据 11 次提交平均 77.3，按练习最好成绩平均 81.2 |
| 5 | STA-02 | P1 | `function/service/TeacherAppService.java:885-931`、`:1009-1064`；`mysql/JdbcTeachingRepository.java:492-509` | 知识点"最好成绩"在 `pointId` 过滤时用**整卷分**，不过滤时用**单题分**；自动比对失败的 0 分、下架练习的作答都进入薄弱判定 |
| 6 | TCH-04 | P1 | `rule/DefaultTeachingRule.java:90-94,117-142,435-448`；`function/service/TeacherAppService.java:393-403` | 未知题型直接返回 0 分且状态仍是"已提交"；`{"whatever":1}` 这类非法标准答案也能发布（真实库存在），判分时所有维度复用同一串 token |
| 7 | TCH-05 | P1 | `function/service/TeacherAppService.java:614-636,664-684` | 已发布练习可被替换/清空题目集合，无练习版本/快照；已提交作答的题目一旦被移除，教师端题目/标准答案变空 |
| 8 | EXP-01 | P1 | `function/service/ExportAppService.java:165-221,582-593`；`rule/DefaultExportRule.java:168-180` | 多文书任务只读取**第一份文书**的最终版本，但 manifest 写入全部文书与 `documentCount`；导出内容 ≠ 最终版本 |

补充 P1（位次 9-11）：
- **TIME-01**（学习时长可伪造）`function/service/StudentAppService.java:146-156` + `function/dto/student/MaterialReadCommand.java:15-18`：时长与 `readAt` 全由客户端上报，无上限、无服务端时间校验；`TeachingRule.studyDuration`（`rule/DefaultTeachingRule.java:287-321`）是死代码。并发两次上报还会丢一次累加。
- **IMP-01**（预览与导入口径不一致）`function/service/TeachingAdminAppService.java:624-636` + `:184-188`：教师工号未匹配的行仍 `validRows.add`，预览显示"可导入"，导入后新建班级 `teacher_id = NULL`（真实库存在 1 个这样的班级）。
- **EXP-02**（导入信任边界，部分修复）`function/service/ExportAppService.java:252-325`：已限制"只能导入自己上传的包"，但仍不校验 manifest 中 `documentIds/annotatorIds/arbiterId` 的存在性与角色，指纹可改 manifest 绕过。

---

## 1. P1 详细发现

### TCH-01（P1）删除题目不解除练习引用，学生仍被要求作答并按旧标准判分

- **位置**：
  - `function/service/TeacherAppService.java:516-545`（`deleteQuestion`）：只生成新版本、`status="DELETED"`，**没有**从 `exercise.question_ids` 移除。
  - `function/service/StudentAppService.java:674-690`（`loadQuestions`）、`:218-230`（`exerciseDetail`）、`:336-358`（`submit`）：只按 id 查题，完全不过滤 `status`。
  - `function/service/TeacherAppService.java:712-723`（`firstForeignQuestion`）与 `mysql/JdbcTeachingRepository.java:379-382` 也不过滤 `DELETED`，被删题目还能被新练习继续引用。
  - 前端承诺：`frontend/src/views/teacher/ExercisesView.vue:422` "删除后这些任务中将不再包含此题"。
- **触发条件**：教师删除一个已被练习引用的题目（前端恰好会先调用 `/teacher/questions/usage` 并提示"被 N 个任务使用"，确认后删除）。
- **影响**：
  - 学生端练习详情仍显示该题，提交时照旧计分；教师以为"已删"，实际仍在考。
  - 教师端题库列表隐藏该题（`withoutDeletedQuestions`，`TeacherAppService.java:371-376`），但练习/作答里仍可见 → 无法从题库修正。
  - 真实库证据：`teaching_question.status='DELETED'` 的 `ba172693…` 仍被 `exercise ca606eaa…` 引用，且该练习已有学生提交 `b328a173…`（SQL 结果 `exercise_refs_deleted_question = 1`）。
- **建议修复**：
  1. 删除前若 `usageCount > 0`，二选一：拒绝删除，或同事务从所有相关 `exercise.question_ids` 移除并给练习生成"新版本/快照"，同时保留历史作答的题目版本快照；
  2. `loadQuestions` / `firstForeignQuestion` 过滤 `DELETED`（历史练习需保留已提交题目的可读性时可允许读取，但不能用于新练习/新作答）；
  3. 前端文案与实现对齐。

### TCH-02（P1）同一 `requestId` 重放会覆盖已批改成绩（幂等分支"重写"而非"返回"）

- **位置**：
  - `mysql/JdbcTeachingRepository.java:385-410`：`INSERT` 撞 `uq_answer_request(student_id,request_id)` 后返回**历史** `answer_id`，不区分 `replay`。
  - `function/service/StudentAppService.java:381-390`：拿到 `answerId` 后无条件执行 `updateAnswerScore`、`saveDifference`、`saveAnswerItems`、`saveAnswerTiming`、`deleteAnswerDraft`。
  - `exercise_answer` 只有 `uq_answer_request(student_id, request_id)`，没有 `(student_id, exercise_id, request_id)` 维度。
- **触发条件**：客户端因超时/双击重试同一个 `requestId`（前端 `'req-' + Date.now()` 在快速重试时可能相同）；或恶意学生重放旧 `requestId`。若此前教师已 `feedback`（`status='GRADED'`、教师分已写），重放仍会执行。
- **影响**：
  - 已批改的 `answer.score` 被重新计算的自动分覆盖；`exercise_answer_item.score/differences/question_version` 被重写；`answer_timing` 被覆盖；状态仍是 `GRADED`。**教师成绩被静默回滚**，且页面显示"已批改"。
  - 如果期间题目已升版，重放还会把逐题分改成"新版标准"的判定结果，与作答时版本不一致。
  - 复用 `requestId` 跨练习时，历史作答会被写入另一练习的逐题行（`exercise_answer_item.question_id` 来自新练习），污染知识点统计（`findPointScoreRows` 用 item.question_id 关联）。
- **建议修复**：
  - `saveAnswer` 返回 `inserted/existing` 标记；`existing` 时**只读返回**已有作答（或明确返回"重复提交"），绝不改写分数/逐题/用时；
  - 若要求"可重试覆盖"，必须校验 `status != GRADED` 且 `teacher_feedback` 不存在；
  - 唯一键加 `exercise_id`，并禁止跨练习复用 `requestId`；
  - 前端用 `crypto.randomUUID()` 生成请求标识。
- **交叉引用**：`data-arch/REPORT.md` D-10 已记录"幂等分支重写旧记录"；本条补充"已批改成绩被覆盖"的升级影响与状态机处置。

### TCH-03（P1）教师评分不写逐题分/知识点统计，总分与逐题分长期不一致

- **位置**：
  - `function/service/TeacherAppService.java:1067-1122`（`feedback`）：只 `updateAnswerScore` + `updateAnswerStatus(GRADED)`，**没有**更新 `exercise_answer_item`。
  - `function/service/TeacherAppService.java:1125-1162`（`score`）：更新逐题分，但**不更新状态**、不重算/校验汇总；`updateAnswerItemScore` 对不在该作答中的 `questionId` 是 0 行更新，静默忽略。
  - 统计来源：`mysql/JdbcTeachingRepository.java:492-509`（知识点逐题行，`i.score`）与 `:573-595`（`MAX(a.score)` / 最新 `a.score`）。
  - 前端只调用 `/teacher/feedback`（`frontend/src/views/teacher/FeedbackView.vue:158-163`），不调用 `/teacher/score`。
- **触发条件**：任何一次教师"保存反馈/评分"。
- **影响**：
  - `answer.score`（教师分）与 `exercise_answer_item.score`（自动分）永久分叉：
    - 班级行 `bestScore/recentScore` 用教师分（`findLearningStat`），`weakPoints` 用自动逐题分（`findPointScoreRows`）；
    - 学生在"作答详情"看到教师总分 100，但逐题分仍是 0/100；知识点薄弱判定不随教师改分变化；针对性练习推荐基于错误分数。
  - `TeachingRule.summarize`（`rule/DefaultTeachingRule.java:198-231`）本应承担"按逐题分更新知识点统计"（需求《对函数层》），但**生产代码从未调用**，改分路径也没有等价实现。
  - 真实库证据：16 条作答中 **4 条** `answer.score != ROUND(AVG(item.score),1)`，例如 `993212cd…` 总分 100、逐题 100/0；`a05ccd8f…` 总分 100、逐题 0；`9602e8ba…` 总分 88、逐题 0。
- **建议修复**：
  1. 统一评分入口：`feedback` 在写总分时，若逐题分存在则按逐题分重算/校验总分，或明确"教师分覆盖整卷分、逐题分保持自动分"并在所有统计中统一使用同一字段；
  2. 若保留 `/teacher/score`，则写逐题分后同步重算 `answer.score`、置 `GRADED`、刷新知识点统计（或改为计算列/视图）；
  3. 前端评分弹窗接入逐题分录入（当前只有整卷分输入），否则删掉未使用的 `/teacher/score`。

### STA-01（P1）班级"平均分"按提交次数平均，重做会拉低；练习次数/提交次数重复

- **位置**：
  - `function/service/TeacherAppService.java:835-873`：`submittedAnswers` 收集该生在该班**所有已发布练习的所有提交**；`averageScore = average(每次提交的 answer.score)`；`submittedCount = submittedAnswers.size()`；`practiceCount` 来自 `findLearningStat` 的 `COUNT(*)`（也是提交次数）。
  - `mysql/JdbcTeachingRepository.java:573-595`：`attempts = COUNT(*) OVER ()`，`best = MAX(a.score)`，`latest = 最新一条`。
- **触发条件**：`allowRedo=true` 的学生重做（真实库存在同一练习 4 次提交：100,100,0,100）。
- **影响**：
  - "平均分"越练越低；同一学生真实数据：
    - 按提交次数平均 **77.3**（11 次）；
    - 按每练习最好一次平均 **81.2**（8 个练习）。
  - `StudentLearningView` 同时返回 `practiceCount` 与 `submittedCount`，无 `pointId/exerciseId` 过滤时二者是同一个数（UI 显示"练习 11 次 · 提交 11 次"）。
  - 统计还包含**已下架练习**的作答（`findLearningStat` 无 `exercise.status` 过滤），但 `exercisesTotal/exercisesCompleted` 只统计已发布，分子分母不同源。
  - 自动比对失败（`PENDING_REVIEW`）的作答以 `score=0` 入库，`scoreOrNull` 在 `averageScore` 中被排除，但 `findLearningStat.bestScore` 用的是 `MAX(a.score)`，0 分被计入 best/薄弱判定。
- **建议修复**：
  - 明确"平均分"口径：建议按 `(student_id, exercise_id)` 取最后一次或最高一次再平均，并改字段名（`avgOfAttempts` / `avgOfBest`）；
  - `practiceCount` 与 `submittedCount` 合并或改名；
  - `findLearningStat` 增加 `e.status='已发布'` 与 `a.status IN ('SUBMITTED','GRADED')` 过滤；
  - 前端在表头标注口径，避免把"练习次数"当"练习个数"。

### STA-02（P1）知识点"最好成绩/薄弱"存在两套口径，且待批改 0 分/下架练习参与判定

- **位置**：
  - `function/service/TeacherAppService.java:894-901`（有 `pointId` 过滤）：直接拿 `stat.bestScore()`（**整卷最高分**）作为该知识点的"最好成绩"。
  - `function/service/TeacherAppService.java:903-930`（无过滤）：按 `PointScoreRow.score`（**单题分**）取 `max`。
  - `function/service/TeacherAppService.java:1009-1064`（班级薄弱）：`bestByStudent` 取每个学生单题最高分的平均；没有逐题行时回退 `findLearningStat(...).bestScore()`（**整卷分**）。
  - `mysql/JdbcTeachingRepository.java:492-509`：`findPointScoreRows` 只按学生/班级/练习/时间过滤，不过滤练习状态、作答状态；`PENDING_REVIEW` 的逐题分在提交时被写成 0（`StudentAppService.java:360-368`）。
  - `function/dto/student/PointStatView.java:6-13` 的 `practiceCount` 实际是**逐题行数**（`StudentAppService.java:551-562` 用 `rows.size()`），不是练习次数。
- **触发条件**：多题练习、含多知识点的题、自动比对失败、知识点筛选、学生转班后旧班级作答、练习下架后再次查看统计。
- **影响**：
  - 同一页面可能显示"该生最好成绩 100"同时把某知识点列为薄弱（best=0），教师无法解释；
  - 自动比对失败被系统当成"0 分薄弱"，把题目推荐到针对性练习；
  - 下架/撤回练习的旧作答仍影响薄弱判定与推荐；
  - 学生"学习情况"的知识点"练习次数"把一次作答中同一知识点的多道题算多次。
- **建议修复**：
  - 统一口径：知识点统计一律用**逐题行**（一题关联多知识点时全额计入，符合《对函数层》），或一律用整卷分；禁止两套混用；
  - 过滤 `a.status IN ('SUBMITTED','GRADED')`（排除 PENDING_REVIEW 的 0 分）与 `e.status='已发布'`；
  - `PointStatView.practiceCount` 改为 distinct `answer_id` 计数；
  - 在 `TeacherAppService.targeted` 与 `saveExercise(targeted)` 中复用同一个"薄弱点计算"函数并加单元测试。

### TCH-04（P1）未知题型/非法标准答案静默判 0，且不进入待批改

- **位置**：
  - `rule/DefaultTeachingRule.java:117-142`：`case UNKNOWN -> new Score(0.0, List.of())`，不抛异常。
  - `rule/DefaultTeachingRule.java:73-103`：`checkQuestion` 对 `UNKNOWN` 只校验"标准答案非空"；对结构题使用 `hasSection`（`:442-448`）——只要 `raw` 非空就认为**所有**必需章节都存在。
  - `rule/DefaultTeachingRule.java:435-440`：非显式标准答案时 `dimensionTokens` 把**整段 raw token** 返回给每一个维度（切分/要素/关系/图示复用同一份 token）。
  - `function/service/TeacherAppService.java:393-403`：题型是自由字符串，只要选/判断/多选满足选项数，其他任意字符串均可保存。
  - `function/service/StudentAppService.java:346-368`：只有抛 `RuntimeException` 才进入 `PENDING_REVIEW`；`Score(0)` 不会触发。
- **触发条件**：教师创建"简答/填空/随便题型"或提交非结构化标准答案（API/旧客户端；前端对非标注题没有标准答案输入框，但后端不限制题型）。
- **影响**：
  - 所有学生该题 0 分，整卷平均被拉低，状态仍显示"已提交"（非"待批改"），教师不会收到批改提醒；
  - 非法/退化标准答案（如 `{"whatever":1}`）可发布，评分时切分/要素/关系三个维度都拿同一串 token 比对，可能全 100 或全 0，评分无意义；
  - 真实库证据：`question 4d32c4ad…`，`type='随便题型'`，`standard_json='{"whatever":1}'`，`status='PUBLISHED'`；另有 `question 0685d59d…` 为**单选**但 `answer='AB'`（UI 是 radio，学生永远无法选中 "AB"），后端未校验"答案必须来自选项"。
- **建议修复**：
  - 题型白名单（单选/多选/判断/切割/要素/关系/综合），未知题型直接拒绝；
  - `checkQuestion` 对结构题要求"显式 JSON 且每个 required section 非空"，移除 `hasSection` 的 raw 兜底；对单选/判断校验答案属于选项集合；多选题拒绝 `"AB"` 这类无分隔符写法或显式拆分字符；
  - `score` 返回 `Optional`/抛业务异常，调用方统一置 `PENDING_REVIEW` 且不写 0 分。

### TCH-05（P1）已发布练习可替换/清空题目集合，作答明细与统计随之断裂

- **位置**：`function/service/TeacherAppService.java:614-636`（`questionIds` 总是取请求值）、`:664-684`（只有 `status/deadline/publishedAt` 受 `keepPublished` 保护）。
- **触发条件**：教师编辑已发布练习（前端"保存修改"）时增删题目；或 API 直接 `POST /teacher/exercises` 传 `id + questionIds:[]`（`keepPublished=true` 时不会触发 `:623-630` 的"至少一道题"校验）。
- **影响**：
  - 已提交作答的 `exercise_answer_item` 仍指向旧题，教师 `answerDetail` 用当前 `exercise.questionIds` 反查题目（`TeacherAppService.java:1184-1192`），被移除的题显示为空题干/题型/标准答案；
  - 未提交学生看到的是新题集合，`answer.score` 的分母/题量前后不一致；
  - 清空题目后练习仍"已发布"，学生可进入但无题可做（提交空卷 = 0 分）。
- **建议修复**：
  - 练习引入版本/题目快照（或"已有作答后禁止修改题目集合"，仅允许新建练习）；
  - 若允许改题，至少禁止移除已被作答的题目，并在作答复用旧题集合；
  - 校验 `questionIds` 去重、非空，与班级一致。

### TIME-01（P1）学习时长/开始时间完全由客户端上报，可伪造且并发丢累加

- **位置**：
  - `function/dto/student/MaterialReadCommand.java:15-18`：`durationSeconds` / `duration` 直接取值，`Math.max(0, value)`；`readAt` 由客户端传。
  - `function/service/StudentAppService.java:146-156`：`duration = existing.durationSeconds() + command.resolvedDuration()`（先读后写），无上限、无服务端时间差校验。
  - `mysql/JdbcTeachingRepository.java:342-355`：`ON DUPLICATE KEY UPDATE duration_seconds=VALUES(...)`，并发两次上报会丢失一次累加。
  - `function/service/StudentAppService.java:385-389`：作答用时 `durationSeconds` 或 `now - startedAt`（`startedAt` 也是客户端值），可任意拉长。
  - `rule/DefaultTeachingRule.java:287-321` 的 `studyDuration`（按首次/最后/离开时间计算）是死代码。
- **触发条件**：学生修改请求；或页面重复上报/并发上报。
- **影响**：
  - 班级学习时长/学生用时统计可被任意刷高或压低；"本次用时"报表不可信；
  - `readAt` 可伪造为未来/过去，绕过 `learning?from=&to=` 的时间区间筛选；
  - 并发点击"确认已读"会丢一次时长（真实库 `learning_record.duration_seconds=120` 来自测试上报，后端无法验证）。
- **建议修复**：
  - 服务端记录首次/上次读取时间与离开事件，按 `TeachingRule.studyDuration` 计算；单次上报以"距上次心跳的墙钟时间"为上限；
  - 使用 `duration_seconds = duration_seconds + ?` 原子累加 + `LEAST` 上限；
  - `startedAt` 改由服务端在打开练习时签发（或校验不早于 `exercise.publishedAt`/草稿创建时间）。

### EXP-01（P1）多文书任务导出只取第一份文书最终版本，manifest 却声明全部文书

- **位置**：
  - `function/service/ExportAppService.java:582-593`（`findFinalVersion` 只取 `task.documentIds().get(0)`）。
  - `function/service/ExportAppService.java:165-221`：`version` 只来自第一份文书，`cut/elements/relations/diagram/submissions` 全部来自该 version。
  - `rule/DefaultExportRule.java:168-180`：`documentCount = documentIds(context).size()`（全部文书），`documents` 数组写入全部文书 id，但标题用同一份 `documentTitle`。
  - `rule/DefaultExportRule.java:270-288`、`:436-505`：annotations.json/TSV 也只有这一份文书的版本与提交。
  - 任务级最终确认会为每份文书各生成一个 FINAL 版本：`function/service/AdjudicationAppService.java:1840-1844`。
- **触发条件**：任务含多份文书。正常 `create` 限制单文书（`TaskAppService.java:158-162`），但**再导入可以生成多文书草稿**（`ExportAppService.java:288-321` 直接使用 manifest 的 `documentIds`，且发布不校验文书数）；历史/测试数据也可能多文书（核心报告记录过"多文书"任务）。
- **影响**：
  - 导出包缺失第 2..N 份文书的最终标注/提交/图示，却写着 `documentCount=N`，再导入后生成一个"有 N 份文书但没有数据"的任务；
  - 审计"导出内容 = 最终版本"被破坏；多文书任务的导出不可用于验收/归档。
- **建议修复**：
  - 按 `task.documentIds()` 逐份读取 FINAL 版本并合并输出（manifest 的 `documents[]` 携带各自 title/version/文件名）；
  - 或在 `create` 中明确拒绝多文书任务并返回可解释错误，同时禁止导入生成多文书草稿；
  - 为多文书导出补一条集成测试（当前 `ExportAppServiceTest` 全部是单文书）。

### IMP-01（P1）名单导入预览把"教师工号未匹配"标为可导入，导入后班级无负责教师

- **位置**：
  - `function/service/TeachingAdminAppService.java:624-636`：教师未匹配只加入 `unmatchedTeacherRows`，**仍执行 `validRows.add(row)`**，因此 `previewImport`（`:141-145`）的 `valid=!reasons.containsKey(rowNo)` 仍为 `true`。
  - `function/service/TeachingAdminAppService.java:184-188`：新建班级时 `teacherId.orElse(null)`；未匹配 → `teacher_id = NULL`。
  - `function/service/TeachingAdminAppService.java:217-218`：导入结果的 `missingRows` 不含未匹配教师行，页面"跳过行"统计也不含。
- **触发条件**：Excel 中教师工号为空/不存在/不是 TEACHER+TEACHING 角色；或新建班级的第一行教师工号写错。
- **影响**：
  - 预览页显示"可导入学生 N、跳过 0"，教师确认导入后得到一个没有负责教师的班级；该班级在教师端不可见（`findClasses(null, teacherId)`），学生登录后没有材料/练习入口，只能靠改库或重新导入修复。
  - 真实库证据：`teaching_class.teacher_id IS NULL` 的班级 1 个（`语义审计B-B-1201-C7`，1 名学生），来自 `class_import`（`operator_id=u1`）。
  - 预览与导入对同一行的判定不一致，用户无法在导入前发现。
- **建议修复**：
  - 未匹配教师行直接标记为不可导入（`valid=false` + reason），或要求前端显式勾选"允许创建无教师班级"；
  - 新建班级必须要求 `teacherId` 非空；已有班级保留原教师时也要在预览中显示"沿用原教师"；
  - 导入结果的"跳过行"合并 `unmatchedTeacherRows`。

### EXP-02（P1，部分修复）再导入只校验"上传者"，仍不校验文书/标注员/仲裁员存在与角色

- **位置**：`function/service/ExportAppService.java:252-325`。
  - 已加：`:264-266` 只允许导入自己上传的包（审计期间 18:36 新增）。
  - 仍缺：`documentIds`（`:288-291`）直接来自 manifest，不校验存在/归属/系统；`annotatorIds`（`:282`）只对"账号不存在"加 warning；`arbiterId` 只 warning；不校验 ANNOTATOR/ARBITER 角色；不校验 `documentCount` 与真实数据一致。
  - `rule/DefaultExportRule.java:1346-1357`：指纹只取 manifest 的 `taskId/taskName/guideVersion/documentId/exportedAt`，不校验 manifest 自带的 `fingerprint` 字段，也不对文件内容做哈希。
- **触发条件**：手工构造/改写 ZIP 的 manifest（改 taskName/exportedAt 即可重算指纹绕过"已导入"）。
- **影响**：
  - 任务管理者可创建引用任意 `documentId`、任意账号为标注员/仲裁员的草稿；发布后这些账号获得该任务的可见性/文档访问（对象级授权依赖任务绑定）；
  - 不存在的 ID 会生成"悬空任务"，后续轮次/提交/导出全部不可用；
  - 修改 manifest 可重复导入同一包（去重指纹可绕过）。
- **建议修复**：解析后校验 `documentIds` 均存在且属于导入者可见范围（或要求重新上传文书）；校验 annotator/arbiter 角色；拒绝未知 ID；指纹改为对 ZIP 内不可变内容（export_record.export_id + 文件摘要）计算并验证 manifest 指纹。
- **交叉引用**：`auth-admin/REPORT.md` P1-3 已记录同一入口的信任边界问题；本条补充 18:36 后的部分修复状态与多文书/角色校验缺口。

---

## 2. P2 发现

### TCH-06（P2）`publish` 省略即视为发布；撤回后重新发布沿用旧 `published_at` 与 `answers_published`

- **位置**：`function/service/TeacherAppService.java:592`（`publish = command.publish()==null || command.publish()`）、`:664-684`。
- **触发/影响**：
  - 旧客户端/API 更新**草稿**练习时省略 `publish` → 直接发布（未准备好的练习进入学生端）；更新已撤回练习时省略 `publish` → 重新发布；
  - 重新发布沿用旧 `publishedAt`（可能是几个月前），列表按发布时间排序会错位；
  - 若撤回前已发布答案，`answersPublished` 保持 `true`（`:684`），重新发布后 `submit` 走 `StudentAppService.java:322-324` 拒绝一切提交 → "已发布但没人能交"。
  - 前端撤回后再发布传旧 `deadline`（`ExercisesView.vue:265-275`），若已过期，后端 `:627-629` 必定失败，用户必须绕到编辑弹窗才能改截止时间。
- **建议**：`publish` 缺省=保持原状态（新建时默认 false）；重新发布时 `publishedAt=now` 且 `answersPublished=false`；重新发布接口显式接收新 deadline。

### TCH-07（P2）练习"幂等"字段 `requestId` 是死代码，120 秒同名启发式反而拒绝正常重名

- **位置**：`function/dto/teacher/ExerciseCommand.java:24`（`requestId` 声明且注释承诺"复用首次创建"）；`function/service/TeacherAppService.java:592` 起从未读取 `command.requestId()`；`:652-657`、`:695-710` 用同名 120 秒扫描代替。
- **触发/影响**：两个并发同名创建都能通过（先查后写，无唯一约束）；合法地新建同名练习（如"单元测验"）会被拒绝，提示"刚刚已创建"；`DocumentDuplicate` 扫描每次全量读取该班所有练习。
- **建议**：按 `(teacher, class, requestId)` 落库唯一键并真正复用/返回首次结果；删除 120 秒启发式；`exercise.name` 建索引/唯一约束按需求。

### TCH-08（P2）`publishAnswers` / `updateMaterialStatus` 缺少状态机与发布条件校验

- **位置**：`function/service/TeacherAppService.java:758-779`（`publishAnswers` 只校验 teacherId，不校验练习状态/是否有提交/是否截止）；`:325-340`（`updateMaterialStatus` 接受任意 `command.status()`，不校验 `checkMaterialPublish`，不维护 `published_at`）。
- **触发/影响**：可对草稿/已撤回练习发布答案（真实库存在 `status='已撤回' && answers_published=1` 的练习 1 个）；可把材料状态改成 `PUBLISHED`/任意字符串——学生端 SQL 只认中文 `"已发布"`（`StudentAppService.java:76,120-121`），会出现"教师已发布、学生看不到"。
- **建议**：状态白名单 + 转换表；发布答案要求练习已发布/已截止；状态变更同步 `published_at`；学生端筛选用 `TeachingStatus` 归一化后的 code。

### TCH-09（P2）学生草稿不受状态/截止/答案发布约束

- **位置**：`function/service/StudentAppService.java:279-303`（`saveDraft` 只校验班级归属）。
- **触发/影响**：已撤回/草稿/已截止/答案已发布的练习仍可保存草稿；截止后学生可以继续修改草稿但无法提交，草稿内容不会进入批改；重新发布后旧草稿又出现。
- **建议**：与 `submit` 共用"可作答"判定（已发布 + 未截止 + 答案未发布）。

### TCH-10（P2）罗列接口跨班合并后不全局排序，且按班 10000 条静默截断

- **位置**：`function/service/TeacherAppService.java:205-215`、`:348-375`、`:548-563`；`merge()` `:1426-1431`。
- **触发/影响**：多班教师按每班 `created_at DESC` 取 1 万条后在内存拼接，第 1 页不是全局最新；超过 1 万条的班级被静默丢弃（无 `total` 提示）。前端 `TeacherAppService.MAX_SIZE=10000` 与 `PageResult.MAX_SIZE=100` 两套上限并存（见 `data-arch` D-09）。
- **建议**：仓储层用 `class_id IN (:teacherClasses)` + 全局 `ORDER BY ... LIMIT/OFFSET` + 精确 `COUNT`；删除 10000 兜底。

### TCH-11（P2）学生/教师分页接口全量加载 + N+1 + `page*size` 整型溢出

- **位置**：`function/service/TeacherAppService.java:1295-1347`（`answers` 三重循环 + 每行查学生名/计时）；`:816-846`（`classLearning` 每生每材料/每练习各查一次）；`:1426-1431`、`:1344-1345`（`(page-1)*size` 为 `int`，`page` 未封顶）；`function/service/StudentAppService.java:78`（`PAGE_SIZE=Integer.MAX_VALUE`）、`:674-690`（每次详情全量加载本班题目）。
- **触发/影响**：大班/多练习时一次列表请求产生数千条 SQL；`page` 极大时整型溢出为负数 → `subList` 抛 `IndexOutOfBoundsException`（500"系统繁忙"）。
- **建议**：列表 SQL 分页 + `JOIN` 名称/计时；`page` 上限；`long` 计算 offset；删除 `PAGE_SIZE=MAX_VALUE`。
- **交叉引用**：`data-arch/REPORT.md` D-07/D-09 已给出同类清单。

### STA-03（P2）完成状态直接回显数据库原始状态，且草稿/截止未参与班级视图

- **位置**：`function/service/TeacherAppService.java:869`（`stat.completionStatus()` 来自 `mysql/JdbcTeachingRepository.java:590-591` 的原始 `a.status`）；`:820-823`（无作答时 `未开始`）。
- **触发/影响**：新数据的 `status` 是英文 `SUBMITTED/GRADED`，班级学习情况/学生"学习情况"的完成状态列会直接显示英文；只有草稿的学生在教师视图显示"未开始"（学生视图是"学习中"）；截止后未提交显示"未开始"而不是"已截止未提交"（与 `TeachingStatus.completion` 口径不一致）。
- **建议**：统一走 `TeachingStatus.completion`（需要把草稿/截止传入），或至少把原始状态归一化为 code+中文 label 再返回。

### TCH-12（P2）知识点删除会静默改写历史归属，且不校验引用

- **位置**：`function/service/TeacherAppService.java:188-203`（无引用检查）；`mysql/JdbcTeachingRepository.java:136-146` + `:157-167`（删除时从 `learning_material/teaching_question.point_ids` 移除，但不升题目版本）。
- **触发/影响**：删除知识点后，历史作答的逐题行因为 JOIN 当前 `teaching_question.point_ids` 而不再归属该知识点 → 历史"知识点最好成绩/薄弱"回退；题目版本号不变但内容被改（与"版本=不可变"语义冲突）。
- **建议**：删除前提示引用数；历史统计改为按作答时的知识点快照（answer_item 存 point_ids 或用 question_version 关联）而不是当前题目。

### TCH-13（P2）题目/材料未校验知识点归属、指南版本存在性；题目指南引用未登记

- **位置**：`function/service/TeacherAppService.java:390-392,428-431,442-463`（`pointIds`/`guideVersion` 直接写入；不调用 `guideRepository.saveReference("QUESTION",...)`）；`:291-292`（材料指南版本同样不校验存在性）。
- **触发/影响**：跨教师引用知识点（学生端显示"未知知识点"）；`guideVersion` 可指向不存在的版本（题目无 FK），材料/练习在 `saveReference` 时才因 FK 抛 `DataIntegrityViolation` → 用户看到"系统繁忙"；`question_version.guide_version` 历史版本不在 `countReferences` 统计内（`mysql/JdbcGuideRepository.java:72-81`），删除旧指南版本后历史题目版本悬空。
- **建议**：保存前校验 `pointIds` 属于当前教师、`guideVersion` 存在；题目也登记 `guide_reference`（或把 `question_version` 纳入引用计数）；题库/材料编辑做统一 `checkGuide`。

### TCH-14（P2）`saveQuestion` 每次保存都升版本（含无改动/作废），版本号膨胀且语义弱

- **位置**：`function/service/TeacherAppService.java:439-463`；`mysql/JdbcTeachingRepository.java:363-371`。
- **触发/影响**：前端每次"保存"（哪怕只改题干/难度）都会 `version+1` 并插入 `question_version`；真实库 `q2` v1/v2 标准完全相同；`deleteQuestion` 又生成一个同标准新版本。历史表快速膨胀，版本号不再表示"标准答案变化"。
- **建议**：仅在 `type/stem/standard/options/answer/guideVersion` 实际变化时升版；作废用独立状态字段/审计记录，不占版本号。

### TCH-15（P2）修改题目所属班级会让旧班级练习无法加载

- **位置**：`function/service/TeacherAppService.java:414-421,447-461`（允许改 `classId`）；`function/service/StudentAppService.java:674-690`（按练习所在班级加载题目，任一 id 缺失即 `return null`）。
- **触发/影响**：API 带 `classId` 修改题目后，旧班级练习的 `question_ids` 仍指向该题，但 `findQuestions(旧班级)` 查不到 → 学生端"题目不存在"、提交/详情全挂。
- **建议**：禁止修改已被练习引用的题目的 `classId`（或同步迁移练习）；`loadQuestions` 对缺失题按版本快照降级而不是整体失败。

### TCH-16（P2）`saveThreshold` 接受任意整数，`findWeakThreshold` 的 `Optional` 永远有值

- **位置**：`function/service/TeacherAppService.java:947-960`；`mysql/JdbcTeachingRepository.java:604-607`（未设置也 `Optional.of(60)`）。
- **触发/影响**：阈值 0/-1 被规则层当 60，阈值 1000 让所有知识点都"薄弱"；调用方 `.orElse(60)` 是死分支，接口语义（Optional）与实现不符。
- **建议**：校验 1..100；未设置返回 `Optional.empty()`；统一默认值常量。

### IMP-02（P2）名单导入无预览持久化/无幂等，重复导入会覆盖班级归属，结果文件=源文件

- **位置**：`function/service/TeachingAdminAppService.java:151-224`（每次重新 `parseRows/analyze`，无 fingerprint/requestId）；`:217-218`（`ImportRecord(fileId, resultFileId)` 都是 `command.fileId()`）；`mysql/JdbcTeachingAdminRepository.java:55-74`（同 `class_code` 覆盖 `name/teacher_id/term`）。
- **触发/影响**：同一 Excel 可无限重复导入；第二次导入把班级教师改成表格里的工号（可能把班级从原教师名下"偷走"）；`importResult.downloadUrl` 实际下载用户上传的源 Excel（"导入结果"不是失败报告）；`import_preview` 表 0 行（功能未落地）。另外 `studentCount` 是处理行数，不是去重学生数。
- **建议**：导入前落 `import_preview` 并让导入只接受该预览 id；按文件哈希做幂等；生成真正的失败行结果文件；重复导入时对教师变更给出显式确认。
- **交叉引用**：`auth-admin/REPORT.md` P2-15 已记录"结果文件=源文件/模板无鉴权/规则返回值未使用/班级覆盖"。

### EXP-03（P2）导出文件名查重与 `requestId` 幂等互相打架；重试产生孤儿文件

- **位置**：`function/service/ExportAppService.java:172-178`（先查重名）→ `:238`（后才按 requestId 判重）；`:225`（每次先生成并保存新 `stored_file`）→ `:246`（`saveFile` 因记录已有 `file_id` 直接返回，新文件成为孤儿）。
- **触发/影响**：同一 requestId 的网络重试若同名 → 返回"文件名已经存在"（`EXP-02` 规范要求返回第一次的 `exportId`）；若改名重试 → 新文件落库但不被引用，响应 URL 指向孤儿文件；并发同名导出无 DB 唯一约束，仍可能双写。
- **建议**：先按 `(exporter_id, request_id)` 查已有导出并直接返回；文件名唯一性放 DB 唯一键（或按任务+名查重后再生成）；重试时复用原 `file_id`。

### EXP-04（P2）可导出任务列表硬编码 1000 条、指纹可绕过、`import_preview` 死代码

- **位置**：`function/service/ExportAppService.java:104`（`findByManager(managerId, 1, 1000)`，无翻页）；`rule/DefaultExportRule.java:1346-1357`（指纹字段可编辑）；`mysql/JdbcExportRepository.java:88-121` + `function/service/ExportAppService.java:252-325`（`saveImportPreview/findImportPreview/deleteImportPreview` 无生产调用，真实库 `import_preview=0`）。
- **触发/影响**：拥有 >1000 个任务的经理看不到后面的可导出任务；改 manifest 的 `taskName/exportedAt` 可重复导入同一包；"重新打开导入草稿/放弃导入草稿"无法实现。
- **建议**：循环分页（或用 `COUNT` 直接分页）；指纹改为导出记录/文件内容哈希；导入时落 `import_preview` 并在放弃草稿时删除。

### EXP-05（P2）导出把 ZIP/图示渲染放在数据库事务内；导入解析同样在事务内

- **位置**：`function/service/ExportAppService.java:148-249`（`@Transactional` 内含 `toPackage`、ZIP、PNG/SVG 渲染、文件 BLOB 写入）；`:252-325`（解析 ZIP/XLSX 也在事务内）。
- **触发/影响**：大任务导出会长时间占用连接/行锁；渲染失败虽回滚，但锁持有时间与失败率放大；并发导出互相阻塞。
- **建议**：事务外生成字节，事务内只写记录；或拆成"生成临时文件 → 短事务落库"。

### STA-04（P2）其他口径/展示问题

- `TargetedPointView.bestScore` 是未四舍五入的 double（`TeacherAppService.java:1044-1052`），与"百分比保留 1 位"约定不符（前端会再四舍五入，但 API 契约不一致）。
- `LearningStat` 直接作为学生 `LearningView.stats` 返回（`function/service/StudentAppService.java:534-543`），暴露存储状态英文（同 STA-03）。
- `findLearningStat` 的 `bestScore` 是 `MAX(a.score)`（整卷），而 `PointStatView.bestScore` 是单题分（同 STA-02）。
- 班级视图 `materialsCompleted` 只统计当前"已发布"材料（`TeacherAppService.java:796-834`），学生已学但后来下架的材料不计入完成数。

### TCH-17（P2）学生转班后历史作答详情丢失题目信息；统计也按新班级重算

- **位置**：`function/service/StudentAppService.java:627-637`（`findOwnedExercise` 要求当前班级=练习班级）、`:433-478`（`exerciseDetail/answerDetail`）。
- **触发/影响**：名单导入/转班后，学生查看旧班作答时 `exercise=null` → 题目/标准答案为空，差异隐藏；`learning` 统计只按新班 `classId`，但 `answers` 列表仍包含旧班作答，列表与统计不一致。
- **建议**：作答详情按 `answer.exercise_id` 读取题目快照并只校验"本人作答"；统计为学生跨班聚合或显式按班级筛选。

---

## 3. 冗余 / 架构混乱

### 3.1 Service 体量与职责

| 文件 | 行数/大小 | 问题 |
|---|---|---|
| `function/service/TeacherAppService.java` | 1517 行 / 74 KB | 认证、班级归属、参数校验、统计聚合、薄弱点计算、DTO 映射、跨班分页合并、通知全在一个类；注入 11 个依赖（含 `FileRepository`/`GuideRepository`/`TeachingAdminRepository`） |
| `function/service/StudentAppService.java` | 949 行 / 46 KB | 同上；含材料/练习/草稿/提交/评分调用/统计/文档加载/标准答案展示 |
| `function/service/TeachingAdminAppService.java` | 781 行 / 37 KB | 账号审批 + 名单导入 + 班级/账号查询 + 密码重置；`analyze()` 在 service 内实现规则层职责 |
| `function/service/ExportAppService.java` | 597 行 / 28 KB | 导出/导入/预览/权限/文件名/指纹混合 |
| `rule/DefaultExportRule.java` | 1452 行 / 63 KB | 既是规则层又负责 ZIP/XLSX/PNG 生成、文件命名、manifest 版本 |

### 3.2 重复鉴权，绕过统一模板

- `AuthActionTemplate` 已存在（`function/support/AuthActionTemplate.java:35-70`），但教学域全部手写：
  - `TeacherAppService.authenticate`（`:1371-1397`）+ 私有 `Auth` record；
  - `StudentAppService.withAuthenticatedStudent/withClassStudent/withAnswerStudent`（`:573-625`）；
  - `TeachingAdminAppService.authorize`（`:560-577`）+ 私有 `AuthOutcome`。
- 后果：同样的"会话/账号/停用/角色/Scope"逻辑三份实现；教学域鉴权失败返回 `success=false`+HTTP 200，而任务/管理域抛 `AuthException` → 401（`GlobalExceptionHandler.java:31-35`），前端拦截器行为不一致；`DataScope` 计算后仍靠手写 `ownsClass`，容易漏（SEC-09 根因）。

### 3.3 通知未走事件模型

- 规范（`接口文档/后端/功能层/功能层内部设计与实现规范.md:43,298`）要求业务 Service 只发布 `DomainNotificationEvent`，由监听器在主事务提交后投递。
- 实际：`TaskAppService`/`AdminAppService`/`AdjudicationAppService` 已用 `eventPublisher`，但 `TeacherAppService.feedback`（`:1120`）与 `StudentAppService.submit`（`:391-394`）直接 `notificationService.sendInApp(...)`。
- 后果：通知写库并入业务事务，通知失败会回滚"批改/提交"；通知在事务提交前发出，事务回滚后会出现"幽灵通知"；与全站事件模型不一致。

### 3.4 规则层被绕过/死代码

| 位置 | 问题 |
|---|---|
| `rule/DefaultTeachingRule.java:157-195` `completion` | 生产未调用，`TeachingStatus.completion` 另写一套（文案/状态码不同） |
| `rule/DefaultTeachingRule.java:198-231` `summarize` | 生产未调用；且实现把**所有作答**的分数套到每个知识点（不按知识点过滤），与真实 SQL 口径不同 |
| `rule/DefaultTeachingRule.java:287-321` `studyDuration` | 生产未调用（学习时长改用客户端上报） |
| `rule/DefaultTeachingAdminRule.java:23-36,53-72` | `classAction`/`studentClass` 返回值被 `TeachingAdminAppService`（`:180,207`）忽略，"规则判定"实际由 repository 的 `findClassByStudentId` 决定 |
| `rule/ExportRule.assemble` | `ExportAppService.create`（`:180`）调用但**丢弃返回值**；实际内容选择在 `toPackage`/`fileNames` 里又算了两遍 |
| `function/service/TeacherAppService.java:1472` `round1` | 与 `TeachingStatus.round1` 重复且未使用 |
| `function/service/TeacherAppService.java:1272-1276` 6 参 `answers` | 无调用方（控制器/测试用 7 参） |
| `function/service/TeacherAppService.java:343-346` 4 参 `questions` | 无调用方（控制器用 5 参） |
| `function/service/TeacherAppService.java:1184` | `exercise == null ? ...` 分支在 `:1174-1177` 已保证非空，死分支 |
| `mysql/JdbcExportRepository.java:88-121` | `saveImportPreview/findImportPreview/deleteImportPreview` 无生产调用（`import_preview` 0 行） |
| `function/dto/teacher/ExerciseCommand.java:24` `requestId` | 注释承诺幂等，生产未使用 |
| `legal-data-api/.../KnowledgePoint.java:9` `parentId` | 无任何 API 可写入；`deleteKnowledgePoint` 的 `parent_id=NULL` 逻辑只服务历史数据 |

### 3.5 DTO 兼容层与"一值双字段"

以下记录存在**两个字段填同一个值**，字段漂移难以发现（建议序列化层做 `@Deprecated` 或删除）：

- `TeacherAnswerItem`（`dto/teacher/TeacherAnswerItem.java:9-24`）：`id`=`answerId`、`exercise`=`task`=练习名（`TeacherAppService.java:1320-1327` 两次传 `exercise.name()`）、`status`=`statusLabel`（`:1330-1332`）；还有 13 参兼容构造器。
- `TeacherMaterialView`（`:10-27`）：`id`=`materialId`（`TeacherAppService.java:229-230`）。
- `TeacherExerciseView`（`:9-25`）：`id`=`exerciseId`。
- `ExerciseView`（`dto/student/ExerciseView.java:9-25`）：`completionStatus`=`completionLabel`（`StudentAppService.java:195-197`）。
- `QuestionResult`（`:7-11`）：兼容构造器把 `usageCount` 置 0。
- `ExerciseCommand`（`:27-36`）、`Exercise`（`entity/Exercise.java:22-28`）、`ExportRule.ExportPackageContext`（`:52-71`）、`ImportResult`（`:15-17`）、`TaskProgressView`、`ExpertQuestionView`（4 个构造器）、`IntervalConflict`（2 个）、`UpdateTaskCommand`（3 个）、`CreateTaskCommand`（2 个）等。
- `AdminDtos` 大量 "兼容旧调用方" 访问器（`:63,139,148,180,185,190,206,211`）。

### 3.6 分页/全量混用（教学域）

| 入口 | 行为 |
|---|---|
| `TeacherAppService.MAX_SIZE=10000`（`:85`） | 20 处按班上/按教师全量拉取（题目、练习、材料、知识点），再内存合并/分页 |
| `StudentAppService.PAGE_SIZE=Integer.MAX_VALUE`（`:78`） | `LIMIT 2147483647` 等价全表；`loadQuestions` 每次详情全量加载本班题目 |
| `PageResult.MAX_SIZE=100`（`common/page/PageResult.java:10`） | 教师接口 `normalizeSize` 上限 100；前端 `teacherApi.points({size:200})`/`exercises({size:200})` 被静默截到 100 |
| 前端默认不传 size | `ExercisesView`/`MaterialsView` 不传分页参数 → 后端默认 20，页面按全量消费且无分页控件；超过 20 条题目/练习/材料后**不可见** |
| `AdminAppService.overview`（`:526-591`） | 唯一"全量循环分页"：按 100 条循环，终止条件正确（无死循环），但每任务一次 `findProgress`、每文书一次冲突统计，且循环期间新增任务会造成偏移重复/漏项 |

### 3.7 重复查询 / N+1（教学域）

- `TeacherAppService.materials`（`:205-222`）+ `toMaterialView`（`:224-247`）：每行一次 `fileRepository.find`，读取 `LONGBLOB` 只为拿文件名/格式。
- `TeacherAppService.classLearning`（`:816-873`）：每个学生 × 每材料查 `learning_record`，每个学生 × 每练习查 `answers`，每条作答查 `answer_timing`；再每生查 `account`、逐知识点查统计。
- `TeacherAppService.answers`（`:1295-1339`）：每班 × 每练习 × 每学生查 `answers`，每条作答查 `account` + `answer_timing`；先全量再 `subList`。
- `TeacherAppService.questionUsage`/`questionUsageCount`（`:489-513`）：同一请求内两次全量扫描该班所有练习（`saveQuestion` 后还要再扫一次统计 usage）。
- `StudentAppService.loadDocuments`（`:738-751`）：每道题的 `documentId` 单独 `findById`，每次读全文。
- `ExportAppService.exportableTasks`（`:98-146`）：每任务查 final version、cut、elements、relations、submissions、records，每文书查标题。
- `TeachingAdminAppService.listClasses`（`:246-264`）：每班查一次成员列表。

### 3.8 状态词表/默认值散落

- `TeachingStatus` 已能归一化中英文状态，但多处 SQL/过滤仍硬编码中文：
  - `StudentAppService.PUBLISHED="已发布"`（`:76`）用于 `findMaterials/findExercises` 与 `confirmMaterialRead` 校验；
  - `TeacherAppService.classLearning` 手写 `PUBLISHED.equals(status) || "PUBLISHED".equals(status)`（`:798-804`）；
  - `isPublished` 在 `TeacherAppService:725` 与 `StudentAppService:639` 各一份。
- 默认薄弱阈值 60 出现在 `TeacherAppService.DEFAULT_THRESHOLD`、`DefaultTeachingRule.DEFAULT_WEAK_THRESHOLD`、`JdbcTeachingRepository.findWeakThreshold.orElse(60)` 三处；`findWeakThreshold` 又永远返回 60（`:604-607`），实际"未设置"不可区分。
- 结果：任何一处写入 `"PUBLISHED"`/自定义状态，学生端 SQL 过滤直接漏数据（当前库混合了中文/英文状态，见 `findLearningStat` 原始状态回显问题）。

### 3.9 事务边界与文件/DB 一致性

- `ExportAppService.create`/`importFile` 在 `@Transactional` 内做 ZIP/图片生成/解包（`:148-249`、`:252-325`）。
- `feedback`/`submit` 在事务内同步写通知（见 3.3）。
- 导出先 `fileRepository.save`（`:225`）再由 `saveFile`（`:246`）检查已有 `file_id` 后 no-op：两步职责重叠；重试时新文件成为孤儿（EXP-03）。
- `saveExercise` 的"120 秒同名"、`saveQuestion` 的"读版本再 +1"都没有数据库唯一键兜底（`exercise` 无 `(class_id,name)` 唯一约束；`question_version` 有主键兜底，但会退化为冲突异常）。
- `importFile` 的指纹 claim 在任务写入前（`:296-303`），同事务失败会回滚，事务边界本身正确；但 `import_preview` 未落库（EXP-04），"放弃导入草稿"无法实现。

### 3.10 规则层/功能层职责交叉小结

- 统计聚合（`classLearning`、`weakBestScores`、`learning`）应在规则层（`TeachingRule`），实际在 service 内手写，规则层同名方法（`summarize`）却是死代码；
- 状态派生（`TeachingStatus`，function/support）与 `TeachingRule.completion` 重复；
- 名单导入的"班级/学号/教师/单班级"判定分散在 `DefaultTeachingAdminRule`（返回字符串但被忽略）、`TeachingAdminAppService.analyze`、`JdbcTeachingAdminRepository`（SQL/异常）三层；
- 导出选择（`assemble`）、文件名（`zipFileName`）、manifest/文件列表（`fileNames`）三处各算一次，规则层返回被丢弃。

---

## 4. 已确认非问题 / 审计期间已修复（避免误报）

1. **SEC-12 型教师归属短路已修复**：`feedback`（`TeacherAppService.java:1076-1085`）、`score`（`:1137-1146`）、`answerDetail`（`:1174-1183`）均改为"练习不存在/无班级 → 拒绝"的正向判断，不再"跳过校验"。
2. **学生标准答案提前泄露已修复**：`StudentAppService.toItemViews`（`:785-821`）用 `showStandard` 同时控制标准答案与差异；`exerciseDetail`（`:225-226`）按 `answersPublished || 已截止` 显示，符合 e2e 约定。
3. **文件/文书归属（审计期间 18:36 新增）**：`saveMaterial` 增加上传者校验（`TeacherAppService.java:268-271`），`saveQuestion` 增加 `DocumentUsagePolicy`（`:422-427`）；`ExportAppService.importFile` 增加上传者校验（`:264-266`）。这些在旧版本中不存在，审计结论已按新代码复核。
4. **ZIP 炸弹/公式注入**：`SafeZipReader` 有单条 100MB/总量 200MB/条目 2000/压缩比 200 上限；`DefaultExportRule.safeCell`（`:1298-1307`）对 TSV/XLSX 统一加 `'` 前缀。
5. **Excel 导入事务**：`importClasses` 全部写入在同一 `@Transactional`，`saveImportRecord` 失败会整体回滚（符合"不做部分导入"）；预览为只读。
6. **会话/口令**：`createStudentAccount`/`resetStudentPassword` 均生成随机临时口令并经 `AccountPasswords.encode` 哈希（`mysql/JdbcAccountRepository.java:96-100`）；审计期间 `AuthAppService` 还补了历史明文口令登录后迁移（工作区未提交）。

---

## 5. 真实数据核对（只读 SQL 摘要）

```sql
-- 1) 删除题仍被练习引用，且该练习有学生提交
SELECT COUNT(*) FROM exercise e
JOIN teaching_question q ON JSON_CONTAINS(e.question_ids, JSON_QUOTE(q.question_id))
WHERE q.status='DELETED';
-- = 1  (q=ba172693…, e=ca606eaa…)

-- 2) 总分 ≠ 逐题均分
SELECT COUNT(*) FROM (
  SELECT a.answer_id FROM exercise_answer a
  JOIN exercise_answer_item i ON i.answer_id=a.answer_id
  GROUP BY a.answer_id, a.score
  HAVING a.score <> ROUND(AVG(i.score),1)
) x;
-- = 4 / 16

-- 3) 同一学生：按提交次数平均 vs 按每练习最好一次平均（仅已发布练习）
-- 838afc32… ：77.3（11 次） vs 81.2（8 个练习）

-- 4) 导入产生无教师班级
SELECT class_id,class_code,teacher_id FROM teaching_class WHERE teacher_id IS NULL;
-- = 1 行（语义审计B-B-1201-C7，1 名成员）；class_import.result_file_id = file_id（8/8）

-- 5) 撤回但已发布答案
SELECT COUNT(*) FROM exercise WHERE status='已撤回' AND answers_published=1;
-- = 1

-- 6) 非法/未知题型
SELECT question_id,type,answer,standard_json,status FROM teaching_question
WHERE type='随便题型' OR (type='单选' AND CHAR_LENGTH(answer)>1);
-- 4d32c4ad… type=随便题型 standard_json={"whatever":1} status=PUBLISHED
-- 0685d59d… type=单选 answer=AB

-- 7) import_preview 从未落库
SELECT COUNT(*) FROM import_preview;  -- = 0
```

---

## 6. 建议修复顺序

1. **先堵数据破坏**：TCH-02（重放覆盖已批改成绩）→ TCH-01（删除题仍在考）→ TCH-05（已发布练习换题）。
2. **再统一评分/统计口径**：TCH-03、STA-01、STA-02、TCH-04（未知题型/非法标准）。建议先定一个"评分事实表"（逐题分 + 整卷分 + 教师分 + 状态 + 版本）再改所有读写。
3. **导出/导入可信**：EXP-01（多文书逐份导出）、IMP-01（未匹配教师阻断）、EXP-02（ID/角色校验 + 指纹）、EXP-03/04（幂等/预览持久化）。
4. **状态机与事务边界**：TCH-06/07/08/09、TIME-01、EXP-05。
5. **架构收敛**：把教学域鉴权接入 `AuthActionTemplate`、通知接入 `DomainNotificationEvent`、统计下沉到 `TeachingRule`、统一分页上限与状态词表；清理 3.4/3.5 的死代码与"一值双字段"。

---

## 7. 审计边界与残余风险

- 未做动态并发压测；并发相关结论（TCH-02/TCH-06/EXP-03/EXP-04）为代码级推断 + 唯一键分析，未在生产实例上触发。
- 审计期间工作区被其他会话修改（`TeacherAppService`/`ExportAppService`/`TaskAppService` 18:36），若后续继续改动，行号与"仍缺校验"结论需复核。
- 前端分页消费问题（只显示前 20/100 条）横跨前后端；本报告在 3.6 给出后端契约视角，未修改前端。
- 文件下载鉴权、文书对象级授权、登录限速等跨域问题见 `auth-admin/REPORT.md`；任务/轮次/裁定/最终确认见 `core/REPORT.md`；分页/N+1/索引/事务横切见 `data-arch/REPORT.md`。本报告不重复其全部细节，只列与教学/导出/导入/统计直接相关的部分。
