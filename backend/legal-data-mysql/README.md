# 标注系统数据层

`legal-data-mysql` 实现 `legal-data-api` 的全部 13 个 Repository、144 个方法。使用 Java 17、Spring JDBC 和 MySQL 8.0，接口及实体见[功能层需求](../../接口文档/后端/功能层/对数据层.md)。

## 接入

空库依次执行 [V001 轮次与提交](src/main/resources/db/mysql/V001__rounds_and_submissions.sql)、[V002 文件与指南](src/main/resources/db/mysql/V002__files_and_guides.sql)、[V003 标注版本](src/main/resources/db/mysql/V003__annotation_versions.sql)、[V004 教学、任务与导出](src/main/resources/db/mysql/V004__teaching_tasks_and_exports.sql) 和 [V005 账号、文书、裁定与班级](src/main/resources/db/mysql/V005__identity_documents_adjudication.sql)，各一次。已有业务库从下一个未执行的脚本开始升级。

在 `backend` 目录运行 `mvn -pl legal-data-mysql -am package` 构建数据模块及其契约依赖。Spring Boot 应用引入本模块后，将 `com.seii.legal.data.mysql` 纳入组件扫描，并配置 MySQL 数据源。Service 通过构造器注入所需的 Repository 接口。跨 Repository 的操作共用 Service 的 `@Transactional` 事务。

## 读写约定

- 新建轮次传打开时间和序号，状态可传 `OPEN`，关闭时记录时间并返回 `CLOSED` 状态。空记录标识由数据层生成。任务、文书和类型相同的轮次最多一个处于打开状态。
- 默认提交查询只返回当前打开轮次的有效提交。按轮次实例查询可读取该轮的记录及状态。关闭轮次后不能新增或修改提交，原请求重试仍能取回原标识。
- 正式提交的请求标识在该标注员的正式提交操作内唯一。重试须使用相同的轮次、指南版本及原始内容字符串。提交时间不参与内容比较。一个轮次内同一人最多有一份有效提交，已退回后可持新请求标识重新提交。
- MySQL 唯一约束处理并发写入。提交记录本身保存请求标识，状态变更和审计记录共同提交。角色权限、内容校验和任务流程由调用方决定。
- 指南按版本号唯一保存。非命题类型、命题类型和关系类型分别以 JSON 保存，原 `tags` 列保留但不再读写。可用列表兼容管理功能导入时写入的 `ACTIVE` 和公共查询用例中的 `AVAILABLE`，按导入时间降序、同一时间按版本号升序返回。任务和学习材料等对象各自绑定一个指南版本。
- 阅读记录按 `ReadingRecord(userId, version, readAt, confirmedAt, confirmed)` 保存。同一用户对同一版本保留最近阅读时间，确认时间取较晚值，确认结果一旦为真不再回退。
- 文件以原始字节保存，读取结果使用 `StoredFile.content()`。已绑定指南的原件受外键保护，删除时抛出 `DataConflictException`。
- 按任务、文书、轮次类型和标注员查询切分时，返回当前打开轮次中该标注员保存时间最新的一版。同一保存时间按入库顺序取最后一版。可按轮次实例或版本标识回读历史。
- 功能层的裁定服务调用 `findCutVersionByRound(roundId, null)` 查统一切分。现有 `CutVersion` 缺少单独的统一版本标志，本实现约定统一切分以空 `annotatorId` 保存，个人切分使用实际标注员标识。裁定方需按这一约定写入。
- 每次保存要素或关系会生成一个版本标识，空列表也是一版。按上一级版本查列表时取最新写入的一版，按返回的标识可取回当时的列表及顺序。条目的归属由本次保存的上一级版本决定。

- 标注草稿按轮次实例和标注员覆盖保存。关闭轮次后可按轮次实例查历史草稿，工作台默认查询按任务状态选取当前轮次。
- 学生作答和导出分别按学生或导出人及请求标识判重。导出记录保存内容类型、数据格式、图示格式和文件标识，导出的文件标识可直接交给 `FileRepository.find`。功能层可在同一事务内创建任务草稿并调用 `saveImportPreview`。
- 教师修改题目时，用同一事务保存题目及新版本的标准答案。知识点删除会同时清理材料和题目的引用。班级未配置薄弱阈值时，读取值为 60。
- 题目级作答通过 `AnswerRecord.questionId` 关联差异。整份练习提交时，当前功能层将多题差异合并，`DifferenceItem` 缺少题目标识，这种记录只能按整份作答读取。按知识点查询整份作答的统计时，只要练习含该知识点的题目即计入，分数使用整份练习成绩。

- 账号使用带盐的 PBKDF2 校验值。登录凭证仅保存摘要，停用账号会撤销已有会话。导入学生时仅在首次创建账号时返回随机初始密码，设置密码链接交由提供该页面的模块生成。
- 文书优先按案号查重，缺少案号时按案例标题查重。文书与原件在同一事务内上传，重复上传会返回已有文书并回滚本次新增原件。文书的理由正文和标注范围分别保存在 `reason_text`、`annotation_range`；案件信息的 `filledBy`/`filledAt` 复用 `document_case.operator_id`/`updated_at`。
- 任务进度按各文书当前轮次统计，所有轮次关闭后取最近一轮。已提交人数按分配名单和有效提交去重。冲突数统计已持久化裁定中的不同冲突项，已确认数统计最终版本；尚未写入数据层的比对差异只有规则层可见。教学任务按同标识练习的作答求平均分，无对应成绩时返回 0。
- 班级编号重复时更新已有班级，转班保留原成员的移出时间。重复审批通过数据库条件更新判定，审批状态与审批历史由调用方事务一起提交。

## 验证

集成测试需要一个新的空 MySQL 8 测试库。设置 `LEGAL_TEST_JDBC_URL`、`LEGAL_TEST_DB_USER`、`LEGAL_TEST_DB_PASSWORD` 后，在 `backend` 目录执行 `mvn -pl legal-data-mysql -am test`。测试会创建表并写入数据。未设置测试连接时跳过这些用例。
