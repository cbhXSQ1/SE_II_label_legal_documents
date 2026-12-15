-- 练习模式与 AI 点评策略
ALTER TABLE exercise
    ADD COLUMN mode VARCHAR(32) NOT NULL DEFAULT 'HOMEWORK' AFTER status,
    ADD COLUMN ai_review_enabled BOOLEAN NOT NULL DEFAULT TRUE AFTER mode,
    ADD COLUMN ai_review_timing VARCHAR(32) NOT NULL DEFAULT 'AFTER_SUBMIT' AFTER ai_review_enabled;

-- AI 供应商目录：owner_account_id 为 NULL 表示管理员全局配置；否则为账号个人配置
CREATE TABLE ai_provider (
    provider_id VARCHAR(64) NOT NULL,
    owner_account_id VARCHAR(64) NULL,
    name VARCHAR(128) NOT NULL,
    adapter_type VARCHAR(32) NOT NULL,
    base_url VARCHAR(512) NOT NULL,
    api_key_enc LONGTEXT NULL,
    api_key_mask VARCHAR(64) NULL,
    models_json JSON NULL,
    default_model VARCHAR(128) NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    is_global_default BOOLEAN NOT NULL DEFAULT FALSE,
    extra_config_json LONGTEXT NULL,
    created_by VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (provider_id),
    KEY idx_ai_provider_owner (owner_account_id, enabled),
    KEY idx_ai_provider_global (owner_account_id, is_global_default)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 用户选择的默认供应商/模型；管理员全局默认由 ai_provider.is_global_default 表示
CREATE TABLE ai_user_preference (
    account_id VARCHAR(64) NOT NULL,
    provider_id VARCHAR(64) NULL,
    model VARCHAR(128) NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (account_id),
    KEY idx_ai_pref_provider (provider_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- AI 对话：按账号 + 身份 + 上下文（任务/练习）归属
CREATE TABLE ai_conversation (
    conversation_id VARCHAR(64) NOT NULL,
    account_id VARCHAR(64) NOT NULL,
    identity VARCHAR(32) NOT NULL,
    scope_type VARCHAR(32) NOT NULL,
    scope_id VARCHAR(64) NOT NULL DEFAULT '',
    title VARCHAR(255) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    last_message_at DATETIME(6) NULL,
    PRIMARY KEY (conversation_id),
    KEY idx_ai_conv_scope (account_id, identity, scope_type, scope_id, updated_at),
    KEY idx_ai_conv_account (account_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE ai_message (
    message_id VARCHAR(64) NOT NULL,
    conversation_id VARCHAR(64) NOT NULL,
    seq INT NOT NULL,
    role VARCHAR(16) NOT NULL,
    content LONGTEXT NULL,
    action VARCHAR(64) NULL,
    context_manifest_json LONGTEXT NULL,
    tool_calls_json LONGTEXT NULL,
    tool_call_id VARCHAR(128) NULL,
    reasoning_content LONGTEXT NULL,
    model VARCHAR(128) NULL,
    provider_id VARCHAR(64) NULL,
    prompt_version VARCHAR(32) NULL,
    usage_json JSON NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (message_id),
    UNIQUE KEY uq_ai_msg_seq (conversation_id, seq),
    KEY idx_ai_msg_conv (conversation_id, seq),
    CONSTRAINT fk_ai_msg_conv FOREIGN KEY (conversation_id)
        REFERENCES ai_conversation(conversation_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- AI 标注栏工作区草稿：切分/结构化按轮次分开，独立于人工栏和对话
CREATE TABLE ai_workspace_draft (
    account_id VARCHAR(64) NOT NULL,
    identity VARCHAR(32) NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) NOT NULL,
    round_type VARCHAR(32) NOT NULL,
    content_json LONGTEXT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (account_id, identity, task_id, document_id, round_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
