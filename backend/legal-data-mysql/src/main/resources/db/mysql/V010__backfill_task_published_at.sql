-- D11：修复历史数据中已发布/流转过的任务缺少发布时间的问题。
-- 仅补齐非草稿任务的 published_at，不改变其它字段。
UPDATE annotation_task
SET published_at = COALESCE(updated_at, assigned_at, NOW(6))
WHERE published_at IS NULL
  AND status IS NOT NULL
  AND status <> 'DRAFT';
