-- 图示审查记录绑定轮次：重开后旧轮次的“通过”不能再放行新轮。
ALTER TABLE diagram_review ADD COLUMN round_id VARCHAR(64) NULL AFTER document_id;
CREATE INDEX idx_diagram_review_round ON diagram_review (round_id, diagram_id);
