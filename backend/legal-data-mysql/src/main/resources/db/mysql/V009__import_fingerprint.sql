-- 导出包再导入去重：同一导出包（manifest 指纹）只能生成一次任务草稿。
-- 指纹由规则层对 manifest 核心字段（taskId/taskName/guideVersion/documentId/exportedAt）做 SHA-256 得到。
CREATE TABLE IF NOT EXISTS import_fingerprint (
    fingerprint VARCHAR(64) NOT NULL,
    task_id VARCHAR(64),
    imported_by VARCHAR(64),
    source_file_id VARCHAR(64),
    imported_at DATETIME(6),
    PRIMARY KEY (fingerprint),
    KEY ix_import_fingerprint_task (task_id),
    KEY ix_import_fingerprint_source (source_file_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
