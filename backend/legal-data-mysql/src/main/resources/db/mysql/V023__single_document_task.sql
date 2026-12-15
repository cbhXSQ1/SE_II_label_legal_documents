-- 单文书模型：任务只绑定一份文书；清理旧多文书通道产生的 orphan d* 裁定。
ALTER TABLE annotation_task ADD COLUMN document_id VARCHAR(64) NULL AFTER guide_version;
UPDATE annotation_task
SET document_id = JSON_UNQUOTE(JSON_EXTRACT(document_ids, '$[0]'));
ALTER TABLE annotation_task MODIFY COLUMN document_id VARCHAR(64) NOT NULL;
ALTER TABLE annotation_task DROP COLUMN document_ids;
CREATE INDEX idx_task_document ON annotation_task (document_id);

DELETE FROM adjudication_decision WHERE conflict_id REGEXP '^d[0-9]+$';
