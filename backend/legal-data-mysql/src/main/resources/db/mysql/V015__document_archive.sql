-- 文书软删除（作废）：保留历史标注与任务引用，只在列表中隐藏。
CREATE TABLE document_archive (
    document_id VARCHAR(64) NOT NULL,
    archived_by VARCHAR(64),
    archived_at DATETIME(6) NOT NULL,
    reason LONGTEXT,
    PRIMARY KEY (document_id),
    CONSTRAINT fk_document_archive_document
        FOREIGN KEY (document_id) REFERENCES legal_document(document_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
