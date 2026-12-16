-- 本轮裁定提交状态：结构化轮提交后冻结裁定（切分轮提交由轮次关闭与任务状态推进体现）
CREATE TABLE IF NOT EXISTS round_submission (
    round_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) NOT NULL,
    round_type VARCHAR(20) NOT NULL,
    submitted_by VARCHAR(64) NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    KEY ix_round_submission_task (task_id, document_id, round_type)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

-- 手工填写的疑难问题记录
CREATE TABLE IF NOT EXISTS task_difficult_question (
    question_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) NOT NULL,
    source_start INT,
    source_end INT,
    source_text LONGTEXT,
    description LONGTEXT NOT NULL,
    handling_method LONGTEXT,
    created_by VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_by VARCHAR(64),
    updated_at DATETIME(6),
    KEY ix_difficult_task_doc (task_id, document_id, created_at)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

-- 任务讨论群聊消息
CREATE TABLE IF NOT EXISTS task_chat_message (
    message_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    sender_id VARCHAR(64) NOT NULL,
    content LONGTEXT,
    quote_document_id VARCHAR(64),
    quote_start INT,
    quote_end INT,
    quote_text LONGTEXT,
    created_at DATETIME(6) NOT NULL,
    KEY ix_task_chat_task (task_id, created_at)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

-- 任务讨论附件（图片/文件直接存库，单文件限制在服务端校验）
CREATE TABLE IF NOT EXISTS task_chat_attachment (
    attachment_id VARCHAR(64) PRIMARY KEY,
    message_id VARCHAR(64) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(120),
    file_size BIGINT,
    data LONGBLOB NOT NULL,
    created_at DATETIME(6) NOT NULL,
    KEY ix_chat_attach_message (message_id),
    CONSTRAINT fk_chat_attach_message FOREIGN KEY (message_id) REFERENCES task_chat_message(message_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
