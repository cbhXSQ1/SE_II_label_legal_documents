-- 图示角色：标注员提交参考图示，仲裁员/专家提交本轮权威图示。
ALTER TABLE annotation_diagram
    ADD COLUMN round_id VARCHAR(64) NULL AFTER relation_version_id,
    ADD COLUMN author_role VARCHAR(16) NOT NULL DEFAULT 'ANNOTATOR' AFTER created_by,
    ADD COLUMN authoritative TINYINT NOT NULL DEFAULT 0 AFTER author_role;

CREATE INDEX idx_annotation_diagram_round_authoritative
    ON annotation_diagram (round_id, authoritative, version);
