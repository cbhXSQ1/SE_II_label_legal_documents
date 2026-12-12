-- 裁定结果的结构化定位：最终版本不再只按“整位标注员”复制。
ALTER TABLE adjudication_decision
    ADD COLUMN conflict_kind VARCHAR(32) NULL AFTER conflict_id,
    ADD COLUMN target_start INT NULL AFTER conflict_kind,
    ADD COLUMN target_end INT NULL AFTER target_start,
    ADD COLUMN selected_annotator_id VARCHAR(64) NULL AFTER target_end,
    ADD COLUMN selected_payload TEXT NULL AFTER selected_annotator_id;

-- 历史数据：区间冲突可从 conflict_id (i-/r-) 解析范围，选择结果暂按 outcome 保存。
UPDATE adjudication_decision
SET conflict_kind = CASE
        WHEN conflict_id LIKE 'r-%' THEN 'RELATION'
        WHEN conflict_id LIKE 'i-%' THEN 'ELEMENT'
        ELSE NULL
    END,
    target_start = CASE
        WHEN conflict_id REGEXP '^[ir]-[0-9]+-[0-9]+' THEN
            CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(conflict_id, '-', 2), '-', -1) AS UNSIGNED)
        ELSE NULL
    END,
    target_end = CASE
        WHEN conflict_id REGEXP '^[ir]-[0-9]+-[0-9]+' THEN
            CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(conflict_id, '-', 3), '-', -1) AS UNSIGNED)
        ELSE NULL
    END,
    selected_payload = CASE
        WHEN outcome IS NULL OR outcome = '' THEN NULL
        ELSE outcome
    END
WHERE conflict_id IS NOT NULL;
