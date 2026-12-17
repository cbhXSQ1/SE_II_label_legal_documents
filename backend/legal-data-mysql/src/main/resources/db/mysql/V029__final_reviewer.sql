-- 最终审核人：负责图示审查、最终确认及最终确认阶段的退回；默认沿用仲裁员。
ALTER TABLE annotation_task ADD COLUMN final_reviewer_id VARCHAR(64) NULL AFTER arbiter_id;
UPDATE annotation_task SET final_reviewer_id = arbiter_id WHERE final_reviewer_id IS NULL;
CREATE INDEX idx_task_final_reviewer ON annotation_task (final_reviewer_id);
