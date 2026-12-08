-- 裁定理由：仲裁员对每条冲突必须填写裁定理由，便于复核和导出追溯。
ALTER TABLE adjudication_decision
    ADD COLUMN reason LONGTEXT NULL AFTER outcome;
