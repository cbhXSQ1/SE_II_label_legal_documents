-- 统一裁定冲突编号：旧比对接口产生的 d1/d2... 迁移为区间冲突 i-start-end。
-- 只迁移 difference_object 能解析成 "start:end" 的历史记录；其余保留原样供审计。
UPDATE adjudication_decision
SET conflict_id = CONCAT('i-', SUBSTRING_INDEX(difference_object, ':', 1), '-',
                         SUBSTRING_INDEX(difference_object, ':', -1)),
    conflict_kind = 'ELEMENT',
    target_start = CAST(SUBSTRING_INDEX(difference_object, ':', 1) AS UNSIGNED),
    target_end = CAST(SUBSTRING_INDEX(difference_object, ':', -1) AS UNSIGNED)
WHERE conflict_id REGEXP '^d[0-9]+$'
  AND difference_object REGEXP '^[0-9]+:[0-9]+$';
