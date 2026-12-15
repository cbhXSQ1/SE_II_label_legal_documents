-- 疑难问题文档：全局资料，记录按指南处理分歧时遇到的问题与解决办法。
CREATE TABLE guide_faq_document (
    faq_id VARCHAR(64) NOT NULL,
    title VARCHAR(255) NOT NULL,
    guide_version VARCHAR(128) NULL,
    problem LONGTEXT NOT NULL,
    resolution LONGTEXT NOT NULL,
    tags JSON NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PUBLISHED',
    author_id VARCHAR(64) NULL,
    updated_by VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (faq_id),
    KEY idx_faq_status_updated (status, updated_at),
    KEY idx_faq_guide (guide_version),
    CONSTRAINT fk_faq_guide_version FOREIGN KEY (guide_version)
        REFERENCES guide_version(version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
