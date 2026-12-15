-- 指南完整文档：资料阅读直接展示原文网页预览，不再假设指南只有固定字段。
CREATE TABLE guide_document (
    version VARCHAR(128) NOT NULL,
    file_name VARCHAR(255) NULL,
    format VARCHAR(32) NULL,
    html_content LONGTEXT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (version),
    CONSTRAINT fk_guide_document_version FOREIGN KEY (version)
        REFERENCES guide_version(version) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 旧版 v1.2 未关联原件，从已上传的指南文件中补齐第一个匹配原件；
-- 其余已关联原件的版本无需处理。
UPDATE guide_version g
SET g.file_id = (
    SELECT sf.file_id
    FROM stored_file sf
    WHERE sf.file_type = 'GUIDE'
      AND sf.file_name LIKE CONCAT(g.version, '%')
    ORDER BY sf.uploaded_at DESC
    LIMIT 1
)
WHERE g.file_id IS NULL
  AND g.version = 'v1.2';
