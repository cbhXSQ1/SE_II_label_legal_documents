-- 裁定结果的结构化定位：最终版本不再只按“整位标注员”复制。
ALTER TABLE adjudication_decision
    ADD COLUMN conflict_kind VARCHAR(32) NULL AFTER conflict_id,
    ADD COLUMN target_start INT NULL AFTER conflict_kind,
    ADD COLUMN target_end INT NULL AFTER target_start,
    ADD COLUMN selected_annotator_id VARCHAR(64) NULL AFTER target_end,
    ADD COLUMN selected_payload TEXT NULL AFTER selected_annotator_id;
