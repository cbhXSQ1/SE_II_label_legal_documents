# 后端数据层审计报告（data-arch）

审计范围：`legal-data-api`（实体 + Repository 接口）、`legal-data-mysql`（Jdbc 实现 + RowMapper）、`legal-app/src/main/resources/db`（迁移脚本）、各模块 `pom.xml`、数据层测试；并只读核对 MySQL `legal_test` / `legal_annotation` 的真实 schema、索引、数据量与执行计划。

审计方式：**纯只读**。未修改任何源码、未写入任何数据库数据（仅 `SELECT` / `EXPLAIN` / `information_schema`）。

代码路径约定：
- `mysql/...` = `backend/legal-data-mysql/src/main/java/com/seii/legal/data/mysql/...`
- `data-api/...` = `backend/legal-data-api/src/main/java/com/seii/legal/data/...`
- `function/...` = `backend/legal-function/src/main/java/com/seii/legal/function/...`
- `db/...` = `backend/legal-data-mysql/src/main/resources/db/mysql/...`

---

## 0. 结论摘要

数据层整体结构是健康的：模块依赖方向单向（`legal-app → legal-function/legal-rule-impl/legal-data-mysql → legal-data-api → legal-common`），没有循环依赖；`JdbcRows.page` 的 count 与 records 复用同一 WHERE 片段，天然避免了"计数与列表口径不一致"；分页参数顺序 `LIMIT ? OFFSET ?` 正确；`SELECT *` 只出现在单表查询、未与 JOIN 混用（否则 RowMapper 必炸）；唯一键/幂等键的设计（`active_slot`、`open_slot`、`current_student`、`pending_conflict_key` 生成列）是本项目最扎实的部分。

但存在 **1 个 P0 与 10 个 P1**，集中在四类：

1. **迁移脚本根本没有接入应用**：全仓库没有 Flyway/Liquibase 依赖，`db/mysql/*.sql` 只有测试在用；而 `application.yml` 默认指向的 `legal_annotation` 库缺少 V017/V019 的 8 个列 → 默认配置下"提交标注"和"裁定"两条主链路必然 `Unknown column`。
2. **用 `closed_at IS NULL` 表达"当前"**：轮次一关，`findSubmissions` / `findDecisions` / `findFinalVersion` 立刻查不到历史（实测 91 条提交、37 条裁定、2 条结构化提交已经在"不可见"状态）。
3. **可测量的 N+1 与全表扫描**：`saveAnswerItems` 逐条 INSERT；教师端列表对每条材料 `SELECT` 一次 `LONGBLOB`；`login_session.expires_at`、`annotation_task.guide_version`、`annotator_ids`（JSON）均无索引。
4. **分页 total 在服务层被重新计算成"本页条数"**，前端翻页失效（`PublicQueryAppService:95`、`TeacherAppService:217/367/546`）。

### 最严重 8 条

| # | 级别 | 位置 | 一句话 |
|---|------|------|--------|
| 1 | **P0** | `legal-app/src/main/resources/application.yml:5` + `db/mysql/*.sql` + 全部 `pom.xml` | 迁移脚本未接线，默认库缺 `annotation_diagram.round_id/author_role/authoritative`、`adjudication_decision.conflict_kind/target_*/selected_*` → 默认配置下 `submit`/`decide` 必报 `Unknown column` |
| 2 | **P1** | `legal-app/src/test/java/com/seii/legal/BackendFlowIntegrationTest.java:37-54`、`mysql` 模块 `MysqlTestSchema.java:39-47` | 集成测试的迁移清单只到 V016，缺 V017/V019；`V018` 号段直接空缺 → 测试库 schema ≠ 代码 schema |
| 3 | **P1** | 6 个数据层测试类全部 `@EnabledIfEnvironmentVariable(LEGAL_TEST_JDBC_URL)`；surefire 报告 29 个用例 **Skipped** | 数据层 SQL 在常规构建中零执行覆盖，上面第 1、2 条因此长期无人发现 |
| 4 | **P1** | `mysql/JdbcAnnotationRepository.java:150`、`JdbcAdjudicationRepository.java:140,319` | `closed_at IS NULL` 过滤使关闭轮次中的 91 条提交 / 37 条裁定 / 2 条结构化提交对读接口完全不可见 |
| 5 | **P1** | `mysql/JdbcTaskRepository.java:292-293` | `findProgress` 的 `average_score` 用 `annotation_task.task_id = exercise_answer.exercise_id` 关联，两个 ID 空间不同；一旦存在 TEACHING 任务，均值必然错误/退化为全库平均 |
| 6 | **P1** | `mysql/JdbcTeachingRepository.java:466-481`、`function/TeacherAppService.java:206-217`、`function/AdjudicationAppService.java:2893` | 三处典型 N+1：逐题 INSERT；每条材料/练习 `fileRepository.find` 拉 `LONGBLOB`；`accountName()` 在循环里逐条查账号 |
| 7 | **P1** | `mysql/JdbcSessionRepository.java:76-78`、`JdbcGuideRepository.java:72-81`、`JdbcTaskRepository.java:219-221` | 实测全表扫描：`login_session`（388 行，定时任务每次全扫）、4 张表 `guide_version` 计数、`annotation_task.annotator_ids` JSON 匹配（91 行）；`annotation_draft.annotator_id`、`task_change_log.task_id` 亦无索引 |
| 8 | **P1** | `function/PublicQueryAppService.java:95`、`function/TeacherAppService.java:217,367,546`、`TeacherAppService.merge` | 分页 total 被写成 `records.size()`，且先分页后过滤 → 前端永远只有第 1 页、且 total 与实际总数不符 |

补充（同样真实，位次 9–11）：
- **P1** `mysql/JdbcAdjudicationRepository.java:119-134`：`updateDecision` 会改写 `conflict_id`，撞 `uq_decision_round_conflict` 时抛**未捕获**的 `DuplicateKeyException`（`saveDecision` 已映射，二者不一致）。
- **P1** `function/TeacherAppService.java:206-210,1326-1332`：先按班级各拉 `MAX_SIZE=10000` 行再在内存里二次分页，配合 `toMaterialView` 的逐条 blob 查询，单次请求可达"班级数 × 1 万行 + 同数量 LONGBLOB"。
- **P2** 前端 `requestId: 'req-' + Date.now()`（`frontend/src/.../AnnotateView.vue:914`、`ExportView.vue:167`）用毫秒时间戳当幂等键 → 同毫秒内的两个不同动作会互相吞掉，而真正的重试（隔了几百毫秒）反而拿到新键，幂等形同虚设。

---

## 1. 审计方法与真实数据核对

### 1.1 只读查询（`legal_test`）

```sql
-- 数据量（table_rows 估算）
annotation_task 91 / task_round 138 / annotation_submission 174 / adjudication_decision 60
user_account 82 / login_session 388 / stored_file 61 / teaching_question 16 / exercise 17

-- 关键：状态分布
SELECT status, COUNT(*) FROM annotation_task GROUP BY status;
-- CONFIRMED 19 / PUBLISHED 28 / CUTTING_CONFIRMED 26 / CUTTING_PENDING 11
-- REOPENED 2 / DRAFT 2 / WITHDRAWN 2 / STRUCTURED_PENDING 1

-- 关键：非法/历史数据规模
SELECT r.round_type, r.closed_at IS NULL is_open, COUNT(*) FROM annotation_submission s
  JOIN task_round r ON r.round_id=s.round_id GROUP BY r.round_type, is_open;
-- CUTTING/closed 89, STRUCTURED/open 47, CUTTING/open 36, STRUCTURED/closed 2   ← 91 条在关闭轮次里

SELECT r.round_type, r.closed_at IS NULL is_open, COUNT(*) FROM adjudication_decision d
  JOIN task_round r ON r.round_id=d.round_id GROUP BY r.round_type, is_open;
-- STRUCTURED/open 8, CUTTING/open 15, CUTTING/closed 37                      ← 37 条在关闭轮次里

SELECT COUNT(*) FROM final_version f JOIN task_round r ON r.round_id=f.round_id
  WHERE r.closed_at IS NOT NULL;                                             -- 0（目前侥幸未暴露）

-- 死字段 / 死表证据
SELECT version, COUNT(*) FROM annotation_diagram GROUP BY version;           -- 1: 60  全部 version=1
SELECT author_role, authoritative, round_id IS NULL, COUNT(*) FROM annotation_diagram GROUP BY 1,2,3;
-- ANNOTATOR/0/round_id-NULL 40；ANNOTATOR/0/有 round 10；ARBITER/1 9；EXPERT/1 1
SELECT COUNT(*) FROM final_version f JOIN annotation_diagram d ON d.diagram_id=f.diagram_id
  WHERE d.authoritative=0;                                                   -- 13 个最终版本指向非权威图示
SELECT * FROM final_version WHERE cut_version_id IS NULL OR element_version_id IS NULL
  OR relation_version_id IS NULL;                                            -- 1 条：fv3 全为 NULL 且 status=CONFIRMED
SELECT SUM(question_id IS NULL), COUNT(*) FROM exercise_answer;               -- 15 / 16（旧单题列已废）
SELECT COUNT(*) FROM answer_draft;                                            -- 0（整表无数据）
SELECT COUNT(*) FROM import_preview;                                          -- 0（整表无数据）
SELECT COUNT(*) FROM document_range_log;                                      -- 0（整表无数据）
SELECT COUNT(*) FROM task_change_log;                                         -- 1（91 个任务只记了 1 条）
```

### 1.2 schema 漂移比对（`legal_test` vs 默认库 `legal_annotation`）

```
ONLY_TEST  adjudication_decision.conflict_kind / target_start / target_end
           / selected_annotator_id / selected_payload          (V017)
ONLY_TEST  annotation_diagram.round_id / author_role / authoritative (V019)
ONLY_PROD  （无）
```

`legal_annotation` 除 `user_account`(3 行) 外全部为空表，且 schema 停在 V016 —— 即"手工建库到 V016 就再没跟上过"。

### 1.3 迁移脚本清单

`db/mysql/` 共 17 个脚本：V001–V017、**V019**（**V018 号段空缺**）。全仓库 `grep flyway|Flyway|Liquibase` 只命中两个**测试**文件。

### 1.4 执行计划（`EXPLAIN`，`legal_test`）

```
DELETE FROM login_session WHERE expires_at<=now()            → type=ALL rows=388        （无索引）
SELECT COUNT(*) FROM annotation_task WHERE guide_version=?   → type=ALL rows=91         （无索引）
SELECT * FROM annotation_task WHERE JSON_CONTAINS(annotator_ids,...) ORDER BY published_at
                                                             → Table scan + filesort    （无索引）
SELECT * FROM annotation_draft WHERE annotator_id=?          → type=ALL rows=36         （无索引）
SELECT * FROM annotation_task WHERE publisher_id=? ORDER BY published_at DESC
                                                             → ref + Using filesort     （排序无索引）
```

---

## 2. 发现明细

### D-01　【P0】迁移脚本未接入应用，默认库 schema 落后于代码

- **位置**：`backend/legal-app/src/main/resources/application.yml:4-7`；`backend/legal-data-mysql/src/main/resources/db/mysql/*.sql`（17 个文件）；`backend/pom.xml`、`legal-app/pom.xml`、`legal-data-mysql/pom.xml`（无 flyway/liquibase）
- **问题**：迁移脚本只被 `MysqlTestSchema` / `BackendFlowIntegrationTest` 用 `ResourceDatabasePopulator` 手动执行，**生产启动路径完全没有 schema 管理**。而默认 `spring.datasource.url` 指向的 `legal_annotation` 库缺少 V017/V019 的 8 个列（见 §1.2）。
- **触发条件**：按仓库默认配置启动后端（不覆写 `LEGAL_JDBC_URL`），然后执行「标注员提交」或「仲裁员裁定」。`JdbcAnnotationRepository.saveDiagram:308-335` 会写 `round_id/author_role/authoritative`；`JdbcAdjudicationRepository.saveDecision:95-110` 会写 `conflict_kind/target_start/target_end/selected_annotator_id/selected_payload`。
- **影响**：`SQLSyntaxErrorException: Unknown column` → 提交/裁定全部 500；新环境无法通过代码自动建库/升级；任何人手工改库都会再次制造漂移。
- **建议修复**：引入 `flyway-core`（不需 JPA），`spring.flyway.locations=classpath:db/mysql`、`baseline-on-migrate=true`，把 `db/mysql` 作为唯一 schema 来源；启动时校验 `flyway_schema_history` 与脚本一致；`application.yml` 默认库改为与迁移一致的库名，或明确要求 `LEGAL_JDBC_URL` 必填。

### D-02　【P1】测试的迁移清单缺 V017/V019，且 V018 号段空缺

- **位置**：`backend/legal-app/src/test/java/com/seii/legal/BackendFlowIntegrationTest.java:37-54`；`backend/legal-data-mysql/src/test/java/com/seii/legal/data/mysql/MysqlTestSchema.java:39-47`
- **问题**：两处硬编码脚本清单，都只列到 `V016__expert_question_lifecycle.sql`，然后直接跳 `V019`。`BackendFlowIntegrationTest` 的清单**连 V019 都没有**。
- **触发条件**：设置 `LEGAL_TEST_JDBC_URL` 让测试真正执行。
- **影响**：集成测试库缺 `annotation_diagram.round_id` 等列 → 任何"提交标注"用例在 `saveDiagram` 处 `Unknown column`；两个引导类的清单还会随新迁移继续漂移（`V018` 空洞说明历史上已经发生过一次"脚本被删/漏提交"）。
- **建议修复**：删掉硬编码清单，改为 `PathMatchingResourcePatternResolver("classpath:db/mysql/V*.sql")` 排序执行；补上 V018 的去向说明（若为废弃迁移，需在 README 记录，避免 Flyway 校验失败）。

### D-03　【P1】数据层测试全部条件跳过，SQL 零执行覆盖

- **位置**：`RepositoryWorkflowTest.java:18`、`RoundSubmissionTest.java:33`、`TeachingWorkflowTest.java`、`GuideFileTest.java`、`TaskExportWorkflowTest.java`、`BackendFlowIntegrationTest.java:34`（均 `@EnabledIfEnvironmentVariable(named="LEGAL_TEST_JDBC_URL")`）
- **证据**：`legal-data-mysql/target/surefire-reports/*.txt`：`RepositoryWorkflowTest 9 skipped`、`RoundSubmissionTest 9 skipped`、`GuideFileTest 6 skipped`、`TaskExportWorkflowTest 3 skipped`、`TeachingWorkflowTest 2 skipped`、`BackendFlowIntegrationTest 1 skipped`（合计 **29 个用例被静默跳过**）。
- **触发条件**：默认 `mvn test`。
- **影响**：D-01/D-02 这类"schema 与代码不一致"的问题永远不会在 CI 暴露；`Jdbc*Repository` 的 SQL（含 `JSON_TABLE`、生成列、`ON DUPLICATE KEY`）实际上没有被验证过。
- **建议修复**：CI 增加 MySQL service（或 Testcontainers `mysql:8.0`），去掉环境变量前提；至少让 `RepositoryWorkflowTest` 常跑。

### D-04　【P1】`closed_at IS NULL` 把历史提交/裁定/最终版本变成不可见

- **位置**：
  - `mysql/JdbcAnnotationRepository.java:149-153`（`findSubmissions`：`AND r.closed_at IS NULL`）
  - `mysql/JdbcAdjudicationRepository.java:137-142`（`findDecisions`：`AND r.closed_at IS NULL`）
  - `mysql/JdbcAdjudicationRepository.java:316-321`（`findFinalVersion`：`AND r.closed_at IS NULL`）
- **问题**：把"轮次是否关闭"当成"这条数据是不是当前数据"来用。关闭轮次是正常生命周期动作（切分→结构化推进、`withdraw`→`closeAllRounds`、`reopen`）。
- **触发条件**：任一轮次被关闭后再读这些数据。实测已发生：91 条提交、37 条裁定、2 条 STRUCTURED 提交位于 `closed_at IS NOT NULL` 的轮次。
- **影响**：`findFinalVersion(taskId, documentId)` 在轮次关闭后返回空 → `AdjudicationAppService.finalVersion:1187-1199` 回退链断掉、页面显示"最终版本不存在"；导出/复核拿到空集合；`findDecisions` 是死方法（见 D-17）所以暂未爆，但一旦被启用就会静默少数据。
- **建议修复**：读模型不要用 `closed_at` 表达"当前"，改为"按 `round_id`（或该文书当前轮次 id）查询"；如需历史，提供 `includeClosed=true` 的重载；`findFinalVersion` 应只按 `(task_id, document_id, version_type)` 取 `confirmed_at` 最新一条。

### D-05　【P1】`findProgress.average_score` 关联了错误的 ID 空间

- **位置**：`mysql/JdbcTaskRepository.java:272-300`，关键行 `292-293`
  ```sql
  (SELECT COALESCE(ROUND(AVG(a.score),1),0) FROM exercise_answer a JOIN task t
     ON t.task_id = a.exercise_id AND t.source_system='TEACHING') AS average_score
  ```
- **问题**：`exercise_answer.exercise_id` 指向 `exercise.exercise_id`，与 `annotation_task.task_id` 是两个独立 ID 空间。该 JOIN 只在"教学任务的 task_id 恰好等于 exercise_id"时成立；更糟的是 `task` CTE 只有 1 行，`JOIN` 实际等价于"全库所有作答的平均分"，与当前任务无关。
- **触发条件**：存在 `source_system='TEACHING'` 的 `annotation_task`（当前 `legal_test` 全为 ANNOTATION，所以恒返回 0，问题被掩盖）。
- **影响**：教学任务进度页的"平均分"是不可信数字；即使 ID 碰巧相等，也会把全班所有学生的所有作答都平均进去。
- **建议修复**：在任务上显式保存 `exercise_id`（或加映射表），按 `exercise_id` 过滤且限定本任务学生；否则直接删除该字段，由教学端单独统计。

### D-06　【P1】分页 `total` 在服务层被改写成"本页条数"，且先分页后过滤

- **位置**：
  - `function/PublicQueryAppService.java:93-95`：`new UserListResult(users, users.size(), found.page(), found.size())` —— 丢弃 `found.total()`，且 `:90` 先 `.filter(status==ENABLED)` 后计数。
  - `function/TeacherAppService.java:213-218`（`toMaterialViews`）、`:360-367`、`:540-546`：`new PageResult<>(views, views.size(), ...)`。
  - `function/TeacherAppService.java:206-210` + `merge()`：按班级各取一页再在内存里 `subList` 二次分页。
- **问题**：`PageResult.total` 语义是"过滤后的总行数"，这里被替换成"本页行数"；叠加"先 SQL 分页、再 Java 过滤"，第 2 页起的 `from/to` 会在已被截断的集合上计算。
- **触发条件**：人员名单/材料/练习/作答超过一页，或页内存在被过滤掉的行（停用账号、无权限可见项）。
- **影响**：前端只显示第 1 页（`total == size`）；`merge` 场景下第 2 页会把第 1 页的内容再取一遍（重复/漏项）；`MAX_SIZE=10000` 时还会把"最多 1 万行 × 班级数"全量拉进内存。
- **建议修复**：**过滤与分页下推到 SQL**（例如 `searchTeaching` 直接在 `user_account` 上按 `roles`/`class_membership` 过滤后 `LIMIT`），`total` 一律取 `COUNT(*)` 结果；多班级列表改为一条 `class_id IN (...)` 查询 + 一次 `COUNT`。

### D-07　【P1】可测量的 N+1（写 1 处、读 3 处）

| 位置 | 形态 | 量级 |
|------|------|------|
| `mysql/JdbcTeachingRepository.java:461-482` `saveAnswerItems` | `for (item : items) jdbc.update(INSERT...)` | 每份练习 = 题目数条 INSERT（10 题 10 次往返） |
| `mysql/JdbcTeachingRepository.java:157-167` `removePointLinks` | `SELECT ... FOR UPDATE` + 每行一次 `UPDATE` | 删除 1 个知识点 = 引用材料数 + 引用题目数 次 UPDATE，且 `JSON_CONTAINS` 全表扫 + 行锁保留到事务结束 |
| `function/TeacherAppService.java:206-217`（另 `:360`、`:540` 同构） | `.map(this::toMaterialView)` 内 `fileRepository.find(material.fileId())` | 每行材料/练习/题目 1 次 `SELECT ... content LONGBLOB`（只为取文件名） |
| `function/AdjudicationAppService.java:2893-2901` `accountName` + `:2133`、`:1522`、`:1925` | 循环内 `accountRepository.findById` | `decisionWinner` = 裁定数 × 标注员数 次；`documentReadiness` = 文书数 × 相关人数 次 |
| `function/StudentAppService.loadDocuments` | 每个 distinct `documentId` 一次 `findById` | 每份作答 1~N 次，每次带 `LONGTEXT content` |

- **触发条件**：常规业务操作即可触发。
- **影响**：数据库往返数随数据量线性增长；`LONGBLOB`/`LONGTEXT` 被反复读出又丢弃，是当前最容易被放大的性能点。
- **建议修复**：`saveAnswerItems` 用 `jdbc.batchUpdate`；列表接口改用 `JOIN stored_file` 只取 `file_name`（或加 `fileName` 冗余列，避免读 blob）；`accountName` 批量预取（`findByIds`）或加请求级缓存；`findQuestions`/`loadDocuments` 改为一次 `IN` 查询；`removePointLinks` 改成一条 `UPDATE ... WHERE JSON_CONTAINS(...)` 或在写入时维护关联表。

### D-08　【P1】索引缺失导致的全表扫描（全部实测）

| 表.列 | 无索引的调用点 | 实测 |
|-------|----------------|------|
| `login_session.expires_at` | `mysql/JdbcSessionRepository.java:76-78` `deleteExpired()`；由 `function/support/SessionCleanupScheduler:25-33` 每 `legal.session.cleanup-interval-ms`（默认 1 小时）触发 | `type=ALL rows=388`，会话表是增长最快的表之一，等于每小时全表扫一次 |
| `annotation_task.guide_version` | `mysql/JdbcGuideRepository.java:72-81` `countReferences`（4 个 `SELECT COUNT(*)`） | 每次删指南扫 4 张表 ×91 行 |
| `learning_material/exercise/teaching_question.guide_version` | 同上 | 3 次全表 COUNT |
| `annotation_task.annotator_ids`（JSON） | `mysql/JdbcTaskRepository.java:218-235`、`:256-269`、`JdbcDocumentRepository.java:216-221` | `Table scan + filesort` |
| `annotation_draft.annotator_id` | `mysql/JdbcAnnotationRepository.java:427-434` `findDraft` | `type=ALL rows=36` |
| `task_change_log.task_id` | `mysql/JdbcTaskRepository.java:164` `DELETE ... WHERE task_id=?` | 全表条件 |
| `annotation_task.published_at` | 5 个列表查询 `ORDER BY published_at DESC` | `Using filesort` |

- **建议修复**：
  - `ALTER TABLE login_session ADD KEY ix_session_expiry (expires_at);`
  - 指南引用统一走已存在的 `guide_reference(object_type,object_id,version)`，删掉对 4 张业务表的 `COUNT`；
  - 对 `annotator_ids`/`document_ids` 采用本项目已有的生成列模式（参考 `class_membership.current_student`、`annotation_submission.active_slot`）：加 `annotator_keys JSON` 或关联表 `task_annotator(task_id, account_id)`，`findByAnnotator` 改为走关联表；
  - `annotation_draft` 补 `KEY ix_draft_annotator(annotator_id, round_id)`；
  - `task_change_log` 补 `KEY ix_task_log(task_id, changed_at)`；
  - `annotation_task` 补 `KEY ix_task_feed(publisher_id, published_at)` / `(arbiter_id, published_at)` 以消掉 filesort。

### D-09　【P2】`JdbcRows.page` 的分页契约与全项目"单页上限"不一致

- **位置**：`mysql/JdbcRows.java:17-25`；`legal-common/.../PageResult.java:8-28`；`function/StudentAppService.java:78`；`function/TeacherAppService.java:84`
- **问题**：
  1. `JdbcRows.page` 只校验 `page<1 || size<1`，**不做上限收敛**；`PageResult.MAX_SIZE=100` 的约定靠调用方自觉。
  2. `StudentAppService.PAGE_SIZE = Integer.MAX_VALUE` → 产生 `LIMIT 2147483647`，等价"全表拉取"，绕过上限。
  3. `TeacherAppService.MAX_SIZE = 10000` 又定义了第三个上限（100 / 10000 / `Integer.MAX_VALUE` 三套并存）。
  4. `page` 超界时返回空 `records` 但 `total` 非 0，`totalPages()` 用 `Math.ceil((double) total / size)`，total 达 `Long.MAX_VALUE` 时 double 精度不足。
- **影响**：单个请求可拉全表；不同入口分页行为不一致；上限约定形同注释。
- **建议修复**：`JdbcRows.page` 内部强制 `size = Math.min(size, PageResult.MAX_SIZE)`；删除 `TeacherAppService.MAX_SIZE` 与 `StudentAppService.PAGE_SIZE`，统一走 `PageResult.normalizeSize`；对"确实要全量"的场景提供显式 `findAllXxx()` 并加注释与限流。

### D-10　【P2】幂等键作用域过大 + 仓库层幂等分支会污染旧记录

- **位置**：`mysql/JdbcTeachingRepository.java:385-410`（`saveAnswer` 冲突后返回**旧** `answer_id`）；`function/StudentAppService.java:381-390`（拿到 `answerId` 后继续 `updateAnswerScore` / `saveDifference` / `saveAnswerItems` / `saveAnswerTiming` / `deleteAnswerDraft`）；`mysql/JdbcAnnotationRepository.java:132-145`（`findReceipt`）
- **问题**：
  1. `uq_answer_request(student_id, request_id)` 是**全局**唯一键（不含 exercise/round）。客户端复用 requestId 时 `saveAnswer` 直接返回历史 `answer_id`，调用方不区分"新插入"与"命中旧记录"，于是把本次的分数/逐题结果/timing **覆盖写入上一次作答**，而 `exercise_answer.submitted_at/content` 仍是旧的 → 一次作答行里混着两个版本的数据。
  2. `uq_submission_request(annotator_id, request_id)` 同理：跨轮复用时 `findReceipt` 因 `roundId` 不同抛"同一请求标识携带了不同的提交内容"，语义误导。
  3. 触发条件被前端放大：`frontend/src/.../AnnotateView.vue:914`、`ExportView.vue:167` 用 `'req-' + Date.now()` 当幂等键 —— 同毫秒双击 → 撞键（第二个动作被吞），隔 1 秒重试 → 新键（幂等失效）。
- **影响**：重做练习时旧记录被静默改写；导出/标注的"防重复提交"实际不生效。
- **建议修复**：`saveAnswer` 增加返回值区分 `inserted/replayed`（或让调用方在 `replay` 时直接返回而不继续写子表）；唯一键改为 `(student_id, exercise_id, request_id)`；前端改用 `crypto.randomUUID()` 并在"重试"时复用同一 id（幂等键的正确用法）。

### D-11　【P2】`updateDecision` 的重复键未映射，与 `saveDecision` 不一致

- **位置**：`mysql/JdbcAdjudicationRepository.java:119-134`
- **问题**：`UPDATE ... SET conflict_id=? WHERE round_id=? AND decision_id=?` 允许把 `conflict_id` 改成已存在的值，直接撞 `uq_decision_round_conflict(round_id, conflict_id)`；此处**没有** `catch (DuplicateKeyException)`，而同一文件的 `saveDecision:111-113` 有。
- **触发条件**：两个冲突被先后裁定后，仲裁员把其中一条改成另一条的 `conflictId`（前端"修改裁定"）。
- **影响**：`GlobalExceptionHandler.handleDataIntegrity` 回一句通用"数据保存失败，请刷新后重试"，用户无法知道原因；日志里是 `Duplicate entry`，排查成本高。
- **建议修复**：加 `catch (DuplicateKeyException) → DataConflictException("该冲突已经裁定")`；同时校验 `conflict_id` 不可变（或禁止跨冲突修改）。

### D-12　【P2】用异常做控制流 + 失败后二次查询（含 `LONGTEXT` 等值与 `FOR SHARE`）

- **位置**：`mysql/JdbcDocumentRepository.java:74-81`
- **问题**：`INSERT` 抛 `DuplicateKeyException` 后执行
  ```sql
  SELECT * FROM legal_document WHERE case_no=? OR (? IS NULL AND case_no IS NULL AND title=?)
  LIMIT 1 FOR SHARE
  ```
  `title` 是 `LONGTEXT`，等值比较无法走索引；`FOR SHARE` 在异常路径上再加共享锁，与并发插入形成额外死锁窗口（唯一键冲突本身已经会等锁）。
- **触发条件**：并发/重复上传同一案号或同标题（`name_key` 生成列）的文书。
- **影响**：冲突路径比正常路径慢且可能死锁；错误信息依赖一次额外查询，查不到时退化成"文书标识已存在"。
- **建议修复**：先按 `case_no` / `name_key` 做一次**主键/索引**查询（`name_key` 上是唯一索引，可用 `UNHEX(SHA2(?,256))` 直接命中），命中就抛 `DuplicateDocumentException`；`INSERT` 的异常只做兜底，不再在 catch 里做宽表扫描。

### D-13　【P2】`import_preview` 表设计错误，且整条链路是死代码

- **位置**：`db/V004__teaching_tasks_and_exports.sql`（`import_preview` 的 `PRIMARY KEY (task_id)` + `UNIQUE (import_id)`）；`mysql/JdbcExportRepository.java:89-111`
- **问题**：注释语义是"一次导入预览"，却把 `task_id` 设为主键、`import_id` 设为唯一；`saveImportPreview` 冲突分支直接 `UPDATE ... SET import_id=<新 UUID> WHERE task_id=?`，**静默改写主键候选值**（`import_id` 是唯一键），返回的 `id` 与库中原值可能不同。
- **补充证据**：`SELECT COUNT(*) FROM import_preview` = 0；`saveImportPreview`/`findImportPreview`/`deleteImportPreview` 在 `src/main` 中**无任何调用方**（仅测试 stub 实现）。
- **建议修复**：要么删除该表 + 3 个方法 + `ImportPreviewRecord`；要么改为 `PRIMARY KEY (import_id)`、`task_id` 上普通索引，并把"同任务覆盖"写成显式语义。

### D-14　【P2】重复索引

- **位置**：`db/V005`（`KEY ix_decision_round (round_id, conflict_id)`）+ `db/V011`（`UNIQUE KEY uq_decision_round_conflict (round_id, conflict_id)`）
- **证据**：`information_schema.statistics` 中两条同时存在，列顺序与基数完全一致。
- **影响**：每次裁定插入多维护一棵 B+ 树；优化器选择不稳定。
- **建议修复**：`ALTER TABLE adjudication_decision DROP INDEX ix_decision_round;`

### D-15　【P2】可空列 + 强类型枚举/基本类型的映射陷阱

- **位置与问题**：
  1. `mysql/JdbcTaskRepository.java:44`、`JdbcDocumentRepository.java:47`：`TaskStatus.valueOf(rs.getString("status"))`，而 `annotation_task.status` 在 schema 中是**可空**（`information_schema` 显示 `YES`）。任何一行 `status IS NULL` 会让**整个分页查询**抛 NPE（`Enum.valueOf(null)`），即一条坏数据打挂整页。
  2. `rs.getDouble("score")`（`AnswerRecord`/`AnswerItem`/`PointScoreRow`）对 SQL NULL 返回 `0.0`：`mysql/JdbcTeachingRepository.java:492-509` 的 `findPointScoreRows` 把**未批改**的 `i.score IS NULL` 当成 0 分参与薄弱知识点统计。（当前 21 条 item 无 NULL，属潜在口径污染。）
  3. `JsonLists.decode`（`mysql/JsonLists.java:23-29`）对 SQL NULL 返回 **null**，而 `GuideJson.decodeTypes:43-47` 对空返回 **`List.of()`** —— 两套契约并存。绝大多数调用方已判空，但 `readSnapshot`（`JdbcAnnotationRepository.java:296-299`）在"JSON 列内容为字面量 `null`"时会 NPE（已用 JDK 实测：对含 null 元素的流调用 `findFirst()` 抛 `NullPointerException`）。
- **建议修复**：`annotation_task.status` 加 `NOT NULL` 或在 mapper 里给默认值；分数列改用 `Double`（保留 null 语义）或显式 `COALESCE` 并区分"未评分"；`JsonLists.decode` 统一返回 `List.of()`（空列即空集合），把"是否缺失"交给业务判断。

### D-16　【P2】并发下"先算后写"版本号/序号

- **位置**：`function/TeacherAppService.java:426,449`（`base.version() + 1` 后 `saveQuestion` + `saveQuestionVersion`）；`function/support/RoundPolicy.java:118-125`（`max(sequence)+1`）；`mysql/JdbcTaskRepository.java:56-69`（`saveRound` 把 `DuplicateKeyException` 翻译成复合文案）
- **问题**：版本号/轮次序号都在应用层"先读后算"，写侧依赖唯一键兜底；兜底异常又被翻译成**模糊文案**（"轮次标识或序号重复，或同类型轮次尚未关闭"三种原因合一）。
- **影响**：并发双击保存同一道题 → 一次请求失败，错误信息无法指导用户；并发 `advanceStage` → 同样。
- **建议修复**：版本号改为 `INSERT ... SELECT COALESCE(MAX(version),0)+1`（同事务内加锁）或直接用 `AUTO_INCREMENT`；`saveRound` 按唯一键名区分异常并给出精确提示。

### D-17　【P2】`delete`/`update` 静默无操作与顺序依赖

- **位置**：
  - `mysql/JdbcTaskRepository.java:148-155`（`updateStatus` 不检查影响行数）、`:160-167`（`delete` 先删 `annotation_draft`、`task_round`、`task_change_log`、`guide_reference`、`annotation_task`）
  - `mysql/JdbcTeachingRepository.java:311-314`、`:323-326`、`:329-333`、`:528-531`（`updateXxxStatus` 全部不检查影响行数）
  - `mysql/JdbcDocumentRepository.java:209-213`（`delete` 不删 `document_archive`）
- **问题**：`updateStatus`/`updateMaterialStatus`/`updateExerciseStatus` 对不存在的 id 静默成功；`JdbcTaskRepository.delete` 未处理 `annotation_submission → task_round` 的外键（靠 `TaskAppService.delete` 的 `hasSubmissions` 守卫，守卫一改就会 1451 外键错误）；`document_archive` 有 `legal_document` 外键但删除顺序里没有它 → 归档过的文书在"解除引用后删除"时外键报错。
- **影响**：调用方误判成功；删除操作的实际可用性依赖上层守卫，属于"隐式契约"。
- **建议修复**：`update*` 统一 `if (changed == 0) throw new DataConflictException(...)`；`delete` 按外键拓扑补全（或给 `document_archive` 加 `ON DELETE CASCADE`），并在仓库层直接拒绝有子记录的任务删除。

### D-18　【P2】`saveDraft`/`saveSubmission` 的锁语义依赖调用方事务

- **位置**：`mysql/JdbcAnnotationRepository.java:73-120`（`saveSubmission`，无 `@Transactional`，内部 `SELECT ... FOR UPDATE` + 2 次写）；`:396-424`（`saveDraft`，**有** `@Transactional`）；`mysql/JdbcTeachingRepository.java:385-410`（`saveAnswer`，无 `@Transactional`，catch 分支 `FOR SHARE`）
- **问题**：同一仓库里"读锁 + 多写"的方法有的带 `@Transactional`、有的不带。不带时，`FOR UPDATE` 在 autocommit 下查完即释放，锁完全无效；多写也不原子。
- **触发条件**：任何不经过 `@Transactional` 服务方法的调用（现有 `AnnotationAppService.submit:232` 恰好带事务，所以生产暂未暴露；`RoundSubmissionTest` 直接调用即依赖"锁无效也能过"）。
- **影响**：契约脆弱，新增调用方即引入竞态；`saveSubmission` 的 `submission_status_log` 与主表可能不同步。附带发现：`AnnotationAppService.submit:344-372` 在写入 submission 之后 `catch` 并 `return AppResult.fail(...)`，**正常返回会提交事务**，留下"有提交、无切分/要素/图示"的半成品（与 core 报告 #3 是同一缺陷，此处补充数据层成因）。
- **建议修复**：给 `saveSubmission`/`saveAnswer` 补 `@Transactional`（或明确文档化"必须在事务中调用"并在类注释里写清）；`submit` 的 catch 分支改为抛异常让事务回滚，或用 `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()`。

---

## 3. 冗余 / 架构问题

### 3.1 死代码（生产 `src/main` 无调用方，仅测试或被接口默认实现引用）

> 判定方法：抽取 13 个 Repository 接口的全部方法名，在 `legal-function`/`legal-app`/`legal-rule-impl`/`legal-data-api` 的 `src/main` 中统计调用点（排除接口自身与 `legal-data-mysql`）。

| 接口方法 | 唯一去处 | 连带死资产 |
|----------|----------|------------|
| `DocumentRepository.saveRangeChange` | `RepositoryWorkflowTest:170` | `JdbcDocumentRepository:166-176`、`document_range_log` 整表（0 行） |
| `ExportRepository.saveImportPreview` / `findImportPreview` / `deleteImportPreview` | 测试 stub | `import_preview` 整表（0 行）、`ImportPreviewRecord`、`JdbcExportRepository:89-128` |
| `AnnotationRepository.updateSubmissionStatus` | `RoundSubmissionTest:162,166,184` | **`RETURNED/REOPENED` 状态流转在生产代码中从未被调用** → 与 core 报告 #1（退回后无路可走）是同一个设计缺口的证据 |
| `AnnotationRepository.findElements` / `findRelations` | 无 | 实际只用 `findElementsByVersion` / `findRelationsByVersion`，两个按父版本"取最新"的方法重复 |
| `AnnotationRepository.findDraftByRound` | 无 | `findDraft` 已覆盖 |
| `AdjudicationRepository.findDecisions` | 无 | 只有 `findDecisionsByRound` 在用（顺带掩盖了 D-04） |
| `DocumentRepository.isArchived` | 无 | 归档过滤写在 `search` 的 `NOT EXISTS` 子查询里 |
| `ApplicationRepository.findPending` | 无 | `findApplications(PENDING)` 已覆盖 |
| `AccountRepository.findRoles` | 无 | `findById(id).map(Account::roles)` 已覆盖 |
| `GuideRepository.findAvailable` | 无 | 只有 `findAll` 在用（`WHERE status IN ('ACTIVE','AVAILABLE')` 的分支成为死 SQL） |

### 3.2 重复实现 / 复制粘贴

| 重复项 | 位置 | 说明 |
|--------|------|------|
| `AnnotationTask` RowMapper | `mysql/JdbcTaskRepository.java:38-47` 与 `mysql/JdbcDocumentRepository.java:41-50` | 逐字段完全一致（14 个字段），任一处加字段漏改即产生"某些接口读出来是 null"的隐蔽 bug |
| `PageResult.normalizePage/normalizeSize` | `legal-common/PageResult.java:20-28` → `function/support/FunctionHelpers.java:15-21`（纯转发）→ `TaskAppService:770-776`、`TeacherAppService:1450-1456`（再包一层） | 3 层转发，实际只需 1 层 |
| 分页上限常量 | `PageResult.MAX_SIZE=100`、`TeacherAppService.MAX_SIZE=10000`、`StudentAppService.PAGE_SIZE=Integer.MAX_VALUE` | 三套并存（D-09） |
| 默认阈值 60 | `mysql/JdbcTeachingRepository.java:604-607`（`orElse(60)`）与 `TeacherAppService.DEFAULT_THRESHOLD=60` | 业务默认值散落在数据层 |
| JSON 编解码 | `mysql/JsonLists`（encode/decode List）、`mysql/GuideJson`（结构化指南 + 兼容旧字符串）、`mysql/TaskWorkflowJson`、`mysql/JdbcTeachingRepository` 内联 `TypeReference` ×2、`function/support/AnnotationPayloadAdapter` | 5 处各自持有 `ObjectMapper` 实例 |
| 轮次"当前"的判定 | `RoundPolicy.currentRound/openRound/latestRound` 与 `mysql/JdbcTaskRepository.findProgress` 的 `ROW_NUMBER()` 窗口、`mysql/JdbcAnnotationRepository.findDraft` 的 `ORDER BY (round_type=...) DESC` | 三处各写一套"哪个轮次算当前"，口径已经出现差异（`findProgress` 用 status 推导类型，`findDraft` 用另一套 CASE） |

### 3.3 兼容层 / 面向测试的反向依赖

- **`AccountRepository` 接口里的 default 实现**（`legal-data-api/.../AccountRepository.java:26-49,65-68`）：
  - `search(keyword, AccountStatus, page, size)` 默认实现**直接忽略 status 过滤**（`return search(keyword,page,size)`）——静默错误语义；
  - `searchTeaching(...)` 默认实现"取 100 条再内存过滤分页"，注释却写"保证 total 为真实总数"（>100 条即不成立）；
  - `updatePassword(...)` 默认实现 `throw new UnsupportedOperationException`。
  - 注释明说"默认实现供测试替身使用"——生产接口为测试让步，新实现漏覆写就静默降级。
- **`Diagram` 的 9 参"legacy 构造器"**（`data-api/.../Diagram.java:21-27`）固定写 `roundId=null, authorRole="ANNOTATOR", authoritative=false`。`AdjudicationAppService.saveFinalVersionLegacy:2264` 正在使用它 → 实测 40 条 `annotation_diagram.round_id IS NULL`、13 个 `final_version` 指向 `authoritative=0` 的标注员图示（V019 引入的权威图示机制被兼容路径绕过）。
- **`exercise_answer` 的单题模型残留**：`question_id`（实测 15/16 为 NULL）、`answer`（现在存整份答案的 JSON，而非单题答案）、`differences`（与 `exercise_answer_item.differences` 双写）；`answer_draft` 整表复制 `exercise_answer` 的列（`score/feedback/teacher_id/status` 在草稿场景无意义），整表 0 行。
- **`final_version.status`**（V005）：代码永远写 `"CONFIRMED"`，全仓库无任何过滤/校验，只在 `AdjudicationAppService:1213` 透传给前端 → 纯粹的历史字段。
- **`annotation_diagram.review_status`**（V004）：调用方全部传 `null`，只在导出时原样输出；真正的审查状态在 `diagram_review` 表 → 死字段。
- **`annotation_diagram.version`**（V004）：每次保存都是新 UUID + `version=1`（实测 60/60 行都是 1），`ORDER BY version DESC` 完全退化为 `created_at` 排序 → 死字段。

### 3.4 未使用的实体字段 / 表列

| 表.列 | 状态 |
|-------|------|
| `document_case.judge` / `parties` / `filing_date` / `extra` | **完全未被读写**：`CaseInfo` 记录、`CASE_INFO` RowMapper（`JdbcDocumentRepository:32-39`）、`saveCaseInfo` 的 INSERT 均不含 → 若解析器产出这些字段会被静默丢弃 |
| `document_case.case_no` / `case_name` | 与 `legal_document.case_no` / `title` 重复存储；`saveCaseInfo` 同时写两处，`save()` 只写 `legal_document` → 两个真相源，`findCaseInfo` 读的是可能过期的那份 |
| `annotation_draft.task_id` / `document_id` | 与 `round_id` 派生值重复（实测 0 条不一致），但 `findDraft` 只用 `round_id` 子查询，这两个列纯粹是冗余快照 |
| `import_preview.*` | 整表死（§3.1） |
| `document_range_log.*` | 整表死（§3.1） |
| `answer_draft.score/feedback/teacher_id/status` | 草稿流程不产生这些语义，整表 0 行 |

### 3.5 模块依赖方向

**结论：健康，无循环依赖。**

```
legal-app  ──► legal-function ──► legal-data-api ──► legal-common
    │              └──────────► legal-rule-api  ──► legal-data-api
    ├──► legal-rule-impl ──► legal-rule-api / legal-data-api
    └──► legal-data-mysql ──► legal-data-api / legal-common
```

- `legal-function` / `legal-rule-impl` **没有**依赖 `legal-data-mysql`，`grep "import com.seii.legal.data.mysql"` 在非 mysql 模块中 0 命中 → 接口与实现分离落实到位。
- 需要注意的两点：
  1. `legal-data-api` 依赖 `legal-common` 的 `AccountPasswords`（业务密码策略）→ 数据层 API 承载了安全实现，理想情况下应下沉为 `PasswordHasher` 接口由实现注入。
  2. `legal-data-mysql` 的 `pom` 同时声明 `spring-boot-starter-jdbc` 与 `mysql-connector-j`，导致任何引入 `legal-data-mysql` 的模块都被绑定到 MySQL 驱动；测试/其他实现方无法替换（当前可接受，但限制了多数据源扩展）。

### 3.6 审计日志覆盖不足（数据层视角）

`task_change_log` 只在 `TaskAppService:314`（撤回）写入，实测 91 个任务只有 **1 条**日志；`publish/confirm/reopen/update` 均未记录。`submission_status_log` 有 168 条（提交与状态变更都写），是全库最完整的审计表 —— 两套日志的覆盖度差异巨大，`task_change_log` 目前基本是死功能。

---

## 4. 建议的修复顺序

| 批次 | 内容 | 理由 |
|------|------|------|
| 第 1 批（阻断级） | D-01 接入 Flyway + 同步默认库；D-02 测试迁移清单改为通配；D-03 CI 起 MySQL | 不做这三条，后续任何 SQL 修复都无法被验证 |
| 第 2 批（数据正确性） | D-04 去掉 `closed_at` 过滤；D-05 修 `average_score`；D-10 幂等分支返回 `replayed`；D-11 补异常映射 | 都是"读出来的数据是错的"，影响业务判断 |
| 第 3 批（性能） | D-07 N+1（batchUpdate / JOIN 取文件名 / 批量账号）；D-08 索引；D-06 分页下推 | 均为可测量、可回归验证的改动 |
| 第 4 批（收敛） | D-09/D-13/D-14/D-15/D-16/D-17/D-18 + §3 全部冗余 | 降低后续维护成本；删死代码前先用 D-03 的 CI 兜底 |

---

## 5. 附录：复核用只读 SQL

```sql
-- 1) 默认库与测试库的列漂移
SELECT 'ONLY_TEST', table_name, column_name FROM information_schema.columns
WHERE table_schema='legal_test'
  AND (table_name,column_name) NOT IN (SELECT table_name,column_name FROM information_schema.columns
                                       WHERE table_schema='legal_annotation');

-- 2) 关闭轮次中"不可见"的数据量
SELECT (SELECT COUNT(*) FROM annotation_submission s JOIN task_round r ON r.round_id=s.round_id
          WHERE r.closed_at IS NOT NULL) subs,
       (SELECT COUNT(*) FROM adjudication_decision d JOIN task_round r ON r.round_id=d.round_id
          WHERE r.closed_at IS NOT NULL) decisions,
       (SELECT COUNT(*) FROM final_version f JOIN task_round r ON r.round_id=f.round_id
          WHERE r.closed_at IS NOT NULL) finals;

-- 3) 重复索引
SELECT table_name, index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) cols
FROM information_schema.statistics WHERE table_schema='legal_test'
  AND table_name='adjudication_decision' AND index_name<>'PRIMARY' GROUP BY table_name,index_name;

-- 4) 死字段
SELECT version, COUNT(*) FROM annotation_diagram GROUP BY version;            -- 全为 1
SELECT SUM(question_id IS NULL), COUNT(*) FROM exercise_answer;                -- 旧单题列已废
SELECT COUNT(*) FROM answer_draft; SELECT COUNT(*) FROM import_preview;
SELECT COUNT(*) FROM document_range_log; SELECT COUNT(*) FROM task_change_log;

-- 5) 全表扫描证据
EXPLAIN DELETE FROM login_session WHERE expires_at<=CURRENT_TIMESTAMP(6);      -- type=ALL
EXPLAIN SELECT COUNT(*) FROM annotation_task WHERE guide_version='g';          -- type=ALL
EXPLAIN SELECT * FROM annotation_task
  WHERE JSON_CONTAINS(annotator_ids, JSON_QUOTE('x')) ORDER BY published_at DESC LIMIT 20;
EXPLAIN SELECT * FROM annotation_draft WHERE annotator_id='x';                 -- type=ALL
```
