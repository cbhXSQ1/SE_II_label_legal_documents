-- 题目模型重构：
-- 1) teaching_question 只保留题库条目与当前版本指针；
-- 2) teaching_question_version 保存不可变内容快照，PK(question_id, version)；
-- 3) exercise_question 保存练习引用的题目版本，练习不再直接存 question_ids JSON。
-- 说明：本项目没有需要保留的旧生产数据，本迁移按干净模型重建，并把现有演示数据搬过去。

CREATE TABLE teaching_question_version (
    question_id VARCHAR(64) NOT NULL,
    version INT NOT NULL,
    type VARCHAR(255) NULL,
    stem LONGTEXT NULL,
    document_id VARCHAR(64) NULL,
    difficulty LONGTEXT NULL,
    point_ids JSON NULL,
    standard_json LONGTEXT NULL,
    options JSON NULL,
    answer LONGTEXT NULL,
    guide_version VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL,
    created_by VARCHAR(64) NULL,
    PRIMARY KEY (question_id, version),
    CONSTRAINT fk_qv_question FOREIGN KEY (question_id)
        REFERENCES teaching_question(question_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 当前内容作为最新版本快照
INSERT INTO teaching_question_version
    (question_id, version, type, stem, document_id, difficulty, point_ids,
     standard_json, options, answer, guide_version, created_at, created_by)
SELECT question_id, COALESCE(version, 1), type, stem, document_id, difficulty, point_ids,
       standard_json, options, answer, guide_version, NOW(), teacher_id
FROM teaching_question;

-- 历史作答引用过的版本若没有快照，用当前题面和旧版标准答案补一份
INSERT IGNORE INTO teaching_question_version
    (question_id, version, type, stem, document_id, difficulty, point_ids,
     standard_json, options, answer, guide_version, created_at, created_by)
SELECT a.question_id, a.question_version, q.type, q.stem, q.document_id, q.difficulty,
       q.point_ids, COALESCE(qv.standard_answer, q.standard_json), q.options, q.answer,
       COALESCE(qv.guide_version, q.guide_version), NOW(), q.teacher_id
FROM (SELECT DISTINCT question_id, question_version
      FROM exercise_answer_item
      WHERE question_version > 0) a
JOIN teaching_question q ON q.question_id = a.question_id
LEFT JOIN question_version qv
       ON qv.question_id = a.question_id AND qv.version = a.question_version;

ALTER TABLE teaching_question
    ADD COLUMN latest_version INT NULL AFTER status,
    ADD COLUMN created_at DATETIME(6) NULL AFTER latest_version,
    ADD COLUMN removed_at DATETIME(6) NULL AFTER created_at;

UPDATE teaching_question
SET latest_version = COALESCE(version, 1),
    created_at = COALESCE(created_at, NOW());

ALTER TABLE teaching_question
    MODIFY COLUMN latest_version INT NOT NULL;

CREATE TABLE exercise_question (
    exercise_id VARCHAR(64) NOT NULL,
    sort_no INT NOT NULL,
    question_id VARCHAR(64) NOT NULL,
    question_version INT NOT NULL,
    PRIMARY KEY (exercise_id, sort_no),
    UNIQUE KEY uq_exercise_question (exercise_id, question_id),
    KEY idx_eq_question (question_id, question_version),
    CONSTRAINT fk_eq_exercise FOREIGN KEY (exercise_id)
        REFERENCES exercise(exercise_id) ON DELETE CASCADE,
    CONSTRAINT fk_eq_version FOREIGN KEY (question_id, question_version)
        REFERENCES teaching_question_version(question_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 把练习的 question_ids JSON 回填为“当前版本”的绑定；重复题只保留首次出现
INSERT INTO exercise_question (exercise_id, sort_no, question_id, question_version)
SELECT e.exercise_id, MIN(jt.ord), jt.qid, q.latest_version
FROM exercise e
JOIN JSON_TABLE(e.question_ids, '$[*]'
     COLUMNS(ord FOR ORDINALITY, qid VARCHAR(64) PATH '$')) jt
JOIN teaching_question q ON q.question_id = jt.qid
GROUP BY e.exercise_id, jt.qid;

-- 读取兼容视图：题库列表/当前内容统一从这里取
CREATE VIEW teaching_question_current AS
SELECT q.question_id, q.class_id, q.teacher_id, q.status,
       v.version, v.type, v.stem, v.document_id, v.difficulty, v.point_ids,
       v.standard_json, v.options, v.answer, v.guide_version, v.created_at
FROM teaching_question q
JOIN teaching_question_version v
  ON v.question_id = q.question_id AND v.version = q.latest_version;

-- 旧列与旧表不再保留，避免两个真值源
ALTER TABLE exercise DROP COLUMN question_ids;
ALTER TABLE teaching_question
    DROP COLUMN type,
    DROP COLUMN stem,
    DROP COLUMN document_id,
    DROP COLUMN difficulty,
    DROP COLUMN point_ids,
    DROP COLUMN standard_json,
    DROP COLUMN options,
    DROP COLUMN answer,
    DROP COLUMN guide_version,
    DROP COLUMN version;
DROP TABLE question_version;
