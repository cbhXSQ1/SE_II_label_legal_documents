-- K3：专家问题生命周期与可定位读模型。
-- 1) 补齐提问时的上下文快照，避免问题只带 taskId/conflictId 后无法还原任务、文书与原文区间；
-- 2) 同一轮次同一冲突只允许一个 PENDING 问题。用生成列 + 唯一索引实现：
--    PENDING 时生成 round_id/conflict_id，其余状态（以及历史缺少 round_id 的数据）为 NULL，
--    MySQL 唯一索引允许多个 NULL，因此已回复问题可以保留多条历史记录。
ALTER TABLE expert_question
    ADD COLUMN round_id VARCHAR(64),
    ADD COLUMN conflict_start INT,
    ADD COLUMN conflict_end INT,
    ADD COLUMN conflict_text LONGTEXT,
    ADD COLUMN task_name_snapshot VARCHAR(255),
    ADD COLUMN document_title_snapshot VARCHAR(255),
    ADD COLUMN guide_clause LONGTEXT,
    ADD COLUMN pending_conflict_key VARCHAR(160)
        GENERATED ALWAYS AS (
            IF(status = 'PENDING' AND round_id IS NOT NULL AND conflict_id IS NOT NULL,
               CONCAT(round_id, '/', conflict_id),
               NULL)
        ) STORED,
    ADD UNIQUE KEY uk_expert_question_pending (pending_conflict_key),
    ADD KEY ix_expert_question_round (round_id, conflict_id),
    ADD KEY ix_expert_question_task_document (task_id, document_id, conflict_id),
    ADD CONSTRAINT fk_expert_question_round
        FOREIGN KEY (round_id) REFERENCES task_round(round_id);
