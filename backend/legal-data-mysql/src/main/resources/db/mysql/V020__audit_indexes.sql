-- 审计发现的缺失索引：只补高频过滤/排序列，不改数据。
CREATE INDEX idx_draft_annotator ON annotation_draft (annotator_id);
CREATE INDEX idx_change_log_task ON task_change_log (task_id);
CREATE INDEX idx_task_published_at ON annotation_task (published_at);
CREATE INDEX idx_session_expires_at ON login_session (expires_at);
