-- 同一轮次内同一冲突只允许一条裁定记录，作为重复点击/并发提交的最后一道防线。
ALTER TABLE adjudication_decision
    ADD UNIQUE KEY uq_decision_round_conflict (round_id, conflict_id);
