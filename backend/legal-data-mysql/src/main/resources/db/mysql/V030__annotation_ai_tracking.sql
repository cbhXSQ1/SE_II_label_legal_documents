-- AI 标注建议追踪：批次、建议单元与生命周期事件（口径见 docs/design/ai-annotation-suggestion-metrics.md v1.2）
CREATE TABLE annotation_ai_batch (
    batch_id VARCHAR(64) NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) NOT NULL,
    round_id VARCHAR(64) NULL,
    round_type VARCHAR(20) NOT NULL,
    account_id VARCHAR(64) NOT NULL,
    identity VARCHAR(32) NULL,
    action VARCHAR(32) NOT NULL,
    provider_id VARCHAR(64) NULL,
    model VARCHAR(128) NULL,
    prompt_version VARCHAR(32) NULL,
    usage_json JSON NULL,
    item_count INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    generated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (batch_id),
    KEY idx_ai_batch_scope (task_id, document_id, round_type, account_id, action, status),
    KEY idx_ai_batch_account (account_id, generated_at),
    KEY idx_ai_batch_status (status, generated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE annotation_ai_suggestion (
    suggestion_id VARCHAR(64) NOT NULL,
    batch_id VARCHAR(64) NOT NULL,
    action VARCHAR(32) NOT NULL,
    ordinal INT NOT NULL DEFAULT 0,
    core_key VARCHAR(512) NOT NULL,
    core_key_version INT NOT NULL DEFAULT 1,
    content_json LONGTEXT NULL,
    applied TINYINT NOT NULL DEFAULT 0,
    removed TINYINT NOT NULL DEFAULT 0,
    final_outcome VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    coincidental_match TINYINT NOT NULL DEFAULT 0,
    matched_submission_item LONGTEXT NULL,
    created_at DATETIME(6) NOT NULL,
    evaluated_at DATETIME(6) NULL,
    PRIMARY KEY (suggestion_id),
    KEY idx_ai_suggestion_batch (batch_id, ordinal),
    KEY idx_ai_suggestion_core (core_key),
    KEY idx_ai_suggestion_outcome (final_outcome),
    CONSTRAINT fk_ai_suggestion_batch FOREIGN KEY (batch_id)
        REFERENCES annotation_ai_batch(batch_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE annotation_ai_event (
    event_id VARCHAR(64) NOT NULL,
    suggestion_id VARCHAR(64) NULL,
    batch_id VARCHAR(64) NULL,
    task_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) NOT NULL,
    round_type VARCHAR(20) NULL,
    account_id VARCHAR(64) NOT NULL,
    action VARCHAR(32) NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    before_key VARCHAR(512) NULL,
    after_key VARCHAR(512) NULL,
    metadata_json LONGTEXT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (event_id),
    KEY idx_ai_event_batch (batch_id),
    KEY idx_ai_event_suggestion (suggestion_id, created_at),
    KEY idx_ai_event_task_doc (task_id, document_id, created_at),
    KEY idx_ai_event_account (account_id, created_at),
    KEY idx_ai_event_action_type (action, event_type),
    CONSTRAINT fk_ai_event_suggestion FOREIGN KEY (suggestion_id)
        REFERENCES annotation_ai_suggestion(suggestion_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
